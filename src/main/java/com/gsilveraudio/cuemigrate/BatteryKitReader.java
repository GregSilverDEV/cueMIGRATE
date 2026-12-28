// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.PropertyResourceBundle;

import de.mossgrabers.convertwithmoss.core.IMultisampleSource;
import de.mossgrabers.convertwithmoss.core.INotifier;
import de.mossgrabers.convertwithmoss.core.model.IAudioMetadata;
import de.mossgrabers.convertwithmoss.core.model.IEnvelope;
import de.mossgrabers.convertwithmoss.core.model.IEnvelopeModulator;
import de.mossgrabers.convertwithmoss.core.model.IGroup;
import de.mossgrabers.convertwithmoss.core.model.ISampleData;
import de.mossgrabers.convertwithmoss.core.model.ISampleZone;
import de.mossgrabers.convertwithmoss.core.model.enumeration.PlayLogic;
import de.mossgrabers.convertwithmoss.core.model.enumeration.TriggerType;
import de.mossgrabers.convertwithmoss.core.model.IFileBasedSampleData;
import de.mossgrabers.convertwithmoss.format.ni.battery.BatteryDetector;
import de.mossgrabers.tools.ui.Functions;

/**
 * Reads one Battery kit through the public ConvertWithMoss detector.
 * The NI container itself is not inspected here.
 */
final class BatteryKitReader implements INotifier
{
    private static final int PADS = 128;

    private final BatteryDetector detector = new BatteryDetector(this);
    private final List<String> messages = new ArrayList<>();
    private final List<String> loggedFileNames = new ArrayList<>();

    static void initMessages()
    {
        try (InputStream in = BatteryDetector.class.getModule().getResourceAsStream("Strings.properties"))
        {
            if (in == null)
                return;
            Functions.init(new PropertyResourceBundle(new InputStreamReader(in, StandardCharsets.UTF_8)), null, 400, 500);
        }
        catch (IOException | RuntimeException ex)
        {
            System.err.println("ConvertWithMoss messages were left untranslated: " + ex.getMessage());
        }
    }

    void close()
    {
        detector.shutdown();
    }

    KitModel read(Path file) throws IOException
    {
        messages.clear();
        loggedFileNames.clear();
        File source = file.toFile();
        Optional<IMultisampleSource> found = detector.readSource(source.getParentFile(), source, 0, false);
        if (found.isEmpty())
        {
            KitModel failed = new KitModel(file.getFileName().toString(), file.toString());
            failed.notes.add("Read error: ConvertWithMoss returned no kit.");
            for (String message : messages)
                if (useful(message))
                    failed.notes.add(message.trim());
            return failed;
        }
        return map(file, found.get());
    }

    private KitModel map(Path file, IMultisampleSource source)
    {
        String name = source.getName() == null || source.getName().isBlank()
            ? stripExtension(file.getFileName().toString())
            : source.getName();
        KitModel kit = new KitModel(name, file.toString());
        kit.limitation = "Filter, drive, compressor, EQ, transient, room, "
            + "and output are not transferred. They stay at the cueDRUM defaults. The 3 ms category envelope is not used.";
        Slot[] slots = new Slot[PADS];
        List<IGroup> groups = source.getGroups();
        List<Pending> attack = new ArrayList<>();
        List<Integer> skippedCells = new ArrayList<>();
        List<String> skippedTriggers = new ArrayList<>();
        List<Integer> loopCells = new ArrayList<>();
        List<Integer> crossfadeCells = new ArrayList<>();
        List<Integer> trackingCells = new ArrayList<>();
        int maxColumn = 0;
        BatteryMatrix.Size matrix = BatteryMatrix.read(file);
        int hiddenCells = 0;

        for (int groupIndex = 0; groupIndex < groups.size(); groupIndex++)
        {
            IGroup group = groups.get(groupIndex);
            List<ISampleZone> zones = group.getSampleZones();
            if (zones == null || zones.isEmpty())
                continue;
            if (matrix != null && PadPlacement.padIndex(groupIndex, matrix.columns(), matrix.rows()) == PadPlacement.OUTSIDE)
            {
                hiddenCells++;
                continue;
            }
            kit.cells++;
            maxColumn = Math.max(maxColumn, groupIndex % 16);
            for (int zoneIndex = 0; zoneIndex < zones.size(); zoneIndex++)
            {
                ISampleZone zone = zones.get(zoneIndex);
                kit.zones++;
                if (zone.getTrigger() != TriggerType.ATTACK)
                {
                    kit.skipped++;
                    skippedCells.add(groupIndex);
                    skippedTriggers.add(String.valueOf(zone.getTrigger()));
                    continue;
                }
                if (!zone.getLoops().isEmpty())
                    loopCells.add(groupIndex);
                if (zone.getVelocityCrossfadeLow() != 0 || zone.getVelocityCrossfadeHigh() != 0)
                    crossfadeCells.add(groupIndex);
                if (zone.getKeyTracking() != 0 && zone.getKeyTracking() != 1
                    && zone.getKeyHigh() != zone.getKeyLow())
                    trackingCells.add(groupIndex);

                int low = zone.getKeyLow();
                int high = zone.getKeyHigh();
                if (low == 0 && high > 0 && high < 127)
                    kit.notes.add("Cell " + groupIndex + ": Key-Range " + low + "–" + high
                        + " uses note " + high + ". The lower key only extends the range and is not the cell note.");
                attack.add(new Pending(group, zone, groupIndex, zoneIndex));
            }
        }

        int rows;
        int columns;
        if (matrix != null)
        {
            rows = matrix.rows();
            columns = matrix.columns();
            String hidden = hiddenCells == 0 ? "" : " " + hiddenCells + " cells outside this matrix were left out.";
            kit.limitation += " Visible matrix " + rows + "×" + columns + "." + hidden;
        }
        else
        {
            rows = PadPlacement.STORAGE_ROWS;
            columns = PadPlacement.occupiedColumns(maxColumn);
            kit.limitation += " The matrix size is not available from the NITools schema. "
                + "Fallback: " + columns + " columns from the highest used cell, " + rows + " storage rows.";
        }
        disclose(kit, skippedCells, skippedTriggers, loopCells, crossfadeCells, trackingCells, columns, rows);
        boolean cellPadDiffers = false;
        for (Pending pending : attack)
        {
            int index = PadPlacement.padIndex(pending.groupIndex, columns, rows);
            if (index == PadPlacement.OUTSIDE)
                continue;
            boolean byCell = index >= 0;
            if (byCell)
            {
                if (pending.note != null && Math.floorMod(pending.note - 36, PADS) != index)
                    cellPadDiffers = true;
            }
            else if (pending.note != null)
                index = Math.floorMod(pending.note - 36, PADS);
            else
            {
                int preferred = pending.groupIndex >= 0 && pending.groupIndex < PADS ? pending.groupIndex : -1;
                index = preferred >= 0 && slots[preferred] == null ? preferred : firstFree(slots);
                if (index < 0)
                {
                    kit.droppedOther++;
                    kit.omit("Cell " + pending.groupIndex + ": left out, no MIDI note and all 128 pads are full.");
                    continue;
                }
                kit.notes.add("Cell " + pending.groupIndex
                    + " has no single MIDI note (range 0–127). Placed on pad " + (index + 1) + ".");
            }
            place(kit, slots, pending, index, byCell);
        }
        if (cellPadDiffers && matrix != null)
            kit.notes.add("Pad position comes from the read " + rows + "×" + columns
                + " matrix. The MIDI note is unchanged.");
        else if (cellPadDiffers)
            kit.notes.add("Pad position comes from " + columns
                + " used columns. The matrix size was not read. The MIDI note is unchanged.");

        for (int index = 0; index < PADS; index++)
        {
            if (slots[index] != null)
            {
                KitModel.Pad pad = finish(kit, slots[index], index);
                if (pad != null)
                    kit.pads.add(pad);
            }
        }
        if (kit.placedLayers == 0)
            kit.notes.add("No cell had a sample path that could be resolved. No kit was written.");
        return kit;
    }

    private static void place(KitModel kit, Slot[] slots, Pending pending, int index, boolean keepCell)
    {
        Slot slot = slots[index];
        if (slot == null)
        {
            slot = new Slot(pending.note);
            slots[index] = slot;
        }
        else if (!keepCell && pending.note != null && slot.note != null && !pending.note.equals(slot.note))
        {
            int free = firstFree(slots);
            if (free < 0)
            {
                kit.droppedOther++;
                kit.notes.add("Note " + pending.note + " left out: the pad is taken and no pad is free.");
                return;
            }
            kit.notes.add("Note " + pending.note + " collides and was placed on pad " + (free + 1) + ".");
            slot = slots[free] == null ? new Slot(pending.note) : slots[free];
            slots[free] = slot;
        }
        if (slot.layers.size() >= KitModel.MAX_LAYERS_PER_PAD)
        {
            kit.droppedForLimit++;
            kit.omit("Pad " + (padIndex(slots, slot) + 1) + ": more than " + KitModel.MAX_LAYERS_PER_PAD
                + " layers. Extra layers were left out.");
            return;
        }
        slot.layers.add(pending);
    }

    private static int firstFree(Slot[] slots)
    {
        for (int i = 0; i < slots.length; i++)
            if (slots[i] == null)
                return i;
        return -1;
    }

    private KitModel.Pad finish(KitModel kit, Slot slot, int index)
    {
        slot.layers.sort((a, b) -> {
            int logic = Integer.compare(rank(a.zone.getPlayLogic()), rank(b.zone.getPlayLogic()));
            if (logic != 0)
                return logic;
            int velocity = Integer.compare(a.zone.getVelocityLow(), b.zone.getVelocityLow());
            if (velocity != 0)
                return velocity;
            int sequence = Integer.compare(a.zone.getSequencePosition(), b.zone.getSequencePosition());
            return sequence != 0 ? sequence : Integer.compare(a.zoneIndex, b.zoneIndex);
        });

        int note = slot.note != null ? slot.note : Math.floorMod(36 + index, PADS);
        KitModel.Pad pad = new KitModel.Pad(index, note);
        pad.noteFromSource = slot.note != null;
        if (pad.noteFromSource)
            kit.readNotes++;

        boolean roundRobin = false;
        boolean random = false;
        boolean chokeSet = false;
        int choke = 0;
        boolean gateSet = false;
        boolean gate = false;
        boolean mixedGate = false;

        List<Pending> placed = new ArrayList<>();
        for (Pending pending : slot.layers)
        {
            KitModel.Layer layer = layerFrom(kit, pending, index + 1);
            if (layer == null)
                continue;
            PlayLogic logic = pending.zone.getPlayLogic();
            roundRobin |= logic == PlayLogic.ROUND_ROBIN;
            random |= logic == PlayLogic.RANDOM;
            placed.add(pending);
            pad.layers.add(layer);
            kit.placedLayers++;

            if (!chokeSet && layerChoke(pending.zone) > 0)
            {
                choke = layerChoke(pending.zone);
                chokeSet = true;
            }
            else if (chokeSet && layerChoke(pending.zone) > 0 && layerChoke(pending.zone) != choke)
                kit.notes.add("Pad " + (index + 1) + ": choke groups differ, the first group " + choke + " is kept.");

            boolean oneShot = pending.zone.isOneShot();
            if (!gateSet)
            {
                gate = !oneShot;
                gateSet = true;
            }
            else if (gate == oneShot)
                mixedGate = true;
        }
        if (placed.isEmpty())
            return null;
        boolean velocity = false;
        for (Pending pending : placed)
        {
            if (pending.zone.getVelocityLow() != 1 || pending.zone.getVelocityHigh() != 127)
                velocity = true;
        }
        if (roundRobin)
        {
            pad.playMode = 1;
            pad.playModeFromSource = true;
            kit.readPlayModes++;
        }
        else if (random)
        {
            pad.playMode = 2;
            pad.playModeFromSource = true;
            kit.readPlayModes++;
        }
        else if (velocity)
        {
            pad.playMode = 3;
            pad.playModeFromSource = true;
            kit.readPlayModes++;
        }
        if (roundRobin && velocity)
            kit.notes.add("Pad " + (index + 1) + ": round-robin and velocity together. Played as cycle.");

        Pending first = placed.get(0);
        double groupGain = first.group.getGain();
        pad.volume = clamp(groupGain, -60, 12);
        pad.volumeFromSource = groupGain != 0;
        if (pad.volumeFromSource)
            kit.readGains++;
        pad.pan = clamp(first.group.getPanning() * 100.0, -100, 100);
        pad.panFromSource = first.group.getPanning() != 0;
        if (pad.panFromSource)
            kit.readPans++;

        KitModel.Layer top = pad.layers.get(0);
        pad.pitch = top.pitch;
        pad.pitchFromSource = top.pitch != 0;
        if (pad.pitchFromSource)
            kit.readTunes++;
        pad.attack = top.attack;
        pad.decay = top.decay;
        pad.sustain = top.sustain;
        pad.release = top.release;
        pad.envelopeFromSource = top.envelopeFromSource;
        if (pad.envelopeFromSource)
            kit.readEnvelopes++;
        pad.gate = gate;
        pad.gateFromSource = gateSet && gate;
        if (pad.gateFromSource)
            kit.readGates++;
        if (mixedGate)
            kit.notes.add("Pad " + (index + 1) + ": one-shot and gate are mixed. Gate follows the first layer.");
        if (choke >= 1 && choke <= 8)
        {
            pad.choke = choke;
            pad.chokeFromSource = true;
            kit.readChokes++;
        }
        else if (choke > 8)
            kit.notes.add("Pad " + (index + 1) + ": Choke group " + choke + " is above 8 and was not set.");

        if (top.trimFromSource)
            kit.readTrims++;
        if (top.reverse)
            kit.readReverses++;
        if (top.missing)
            kit.missingSamples++;
        for (int i = 1; i < pad.layers.size(); i++)
        {
            KitModel.Layer layer = pad.layers.get(i);
            if (layer.pitch != 0)
                kit.readTunes++;
            if (layer.trimFromSource)
                kit.readTrims++;
            if (layer.reverse)
                kit.readReverses++;
            if (layer.missing)
                kit.missingSamples++;
            if (layer.envelopeFromSource)
                kit.readEnvelopes++;
        }
        return pad;
    }

    private static int padIndex(Slot[] slots, Slot slot)
    {
        for (int i = 0; i < slots.length; i++)
            if (slots[i] == slot)
                return i;
        return 0;
    }

    private static void disclose(KitModel kit, List<Integer> skippedCells, List<String> triggers,
        List<Integer> loops, List<Integer> crossfades, List<Integer> tracking, int columns, int rows)
    {
        for (int i = 0; i < skippedCells.size(); i++)
        {
            int pad = PadPlacement.padIndex(skippedCells.get(i), columns, rows);
            String where = pad >= 0 ? "Pad " + (pad + 1) : "Cell " + skippedCells.get(i);
            kit.omit(where + ": Trigger " + triggers.get(i) + ". Only note-on is used. Pad left out.");
        }
        withhold(kit, "Sample loop", loops, columns, rows);
        withhold(kit, "Velocity-Crossfade", crossfades, columns, rows);
        withhold(kit, "Key tracking across a key range", tracking, columns, rows);
    }

    private static void withhold(KitModel kit, String parameter, List<Integer> cells, int columns, int rows)
    {
        if (cells.isEmpty())
            return;
        Set<String> pads = new LinkedHashSet<>();
        for (int cell : cells)
        {
            int pad = PadPlacement.padIndex(cell, columns, rows);
            pads.add(pad >= 0 ? "Pad " + (pad + 1) : "Cell " + cell);
        }
        kit.withheld.add(parameter + " not transferred: " + String.join(", ", pads) + ".");
    }

    private KitModel.Layer layerFrom(KitModel kit, Pending pending, int padNumber)
    {
        ISampleZone zone = pending.zone;
        KitModel.Layer layer = new KitModel.Layer();
        ISampleData data = zone.getSampleData().orElse(null);
        layer.path = data == null ? "" : resolvePath(data);
        if (layer.path.isBlank() && data instanceof IFileBasedSampleData named && named.getFilename() != null)
            layer.path = named.getFilename();
        if (!Path.of(layer.path).isAbsolute())
        {
            kit.unresolved++;
            String reported = loggedFileName(zone.getName());
            String extension = extensionOf(reported);
            if (!extension.isBlank() && !supported(extension))
                kit.unsupportedUnresolved++;
            String label = reported.isBlank()
                ? (zone.getName() == null || zone.getName().isBlank() ? "unnamed" : zone.getName())
                : reported;
            kit.omit("Pad " + padNumber + ": no sample file (" + label + "). Sample left out.");
            return null;
        }
        layer.missing = !Files.exists(Path.of(layer.path));
        if (layer.missing)
            kit.notes.add("Sample file is missing: " + layer.path);
        layer.extension = extensionOf(layer.path);
        if (!layer.extension.isBlank() && !supported(layer.extension))
        {
            kit.unsupportedExported++;
            kit.notes.add("Sample format ." + layer.extension + " is not supported by cueDRUM: " + layer.path);
        }

        double levelOffset = zone.getGain() - pending.group.getGain();
        layer.volume = Math.abs(levelOffset) < 0.01 ? 0 : clamp(levelOffset, -60, 12);
        layer.pan = clamp(zone.getPanning() * 100.0, -100, 100);
        layer.pitch = clamp(pending.group.getTuning() + zone.getTuning(), -36, 36);
        layer.velLow = clampInt(zone.getVelocityLow(), 1, 127);
        layer.velHigh = clampInt(zone.getVelocityHigh(), layer.velLow, 127);
        layer.reverse = zone.isReversed();
        applyEnvelope(layer, zone.getAmplitudeEnvelopeModulator());
        if (!layer.missing)
            applyTrim(kit, layer, zone);
        return layer;
    }

    private static void applyEnvelope(KitModel.Layer layer, IEnvelopeModulator modulator)
    {
        if (modulator == null || modulator.getDepth() == 0)
            return;
        IEnvelope envelope = modulator.getSource();
        if (envelope == null)
            return;
        double attack = envelope.getAttackTime();
        double decay = envelope.getDecayTime();
        double sustain = envelope.getSustainLevel();
        double release = envelope.getReleaseTime();
        // ConvertWithMoss fills a 3 ms drum envelope after detection. That is not file data.
        boolean categoryDefault = attack < 0 && release < 0 && Math.abs(decay - 0.003) < 0.0001;
        if (categoryDefault || (attack < 0 && decay < 0 && release < 0))
            return;
        layer.envelopeFromSource = true;
        layer.attack = attack < 0 ? 0 : clamp(attack * 1000.0, 0, 2000);
        layer.decay = decay < 0 ? 170 : clamp(Math.max(1, decay * 1000.0), 1, 3000);
        layer.sustain = sustain < 0 ? 100 : clamp(sustain * 100.0, 0, 100);
        layer.release = release < 0 ? 90 : clamp(release * 1000.0, 0, 4000);
    }

    private static void applyTrim(KitModel kit, KitModel.Layer layer, ISampleZone zone)
    {
        int start = zone.getStart();
        int stop = zone.getStop();
        if (start < 0 && stop < 0)
            return;
        try
        {
            ISampleData data = zone.getSampleData().orElse(null);
            IAudioMetadata metadata = data == null ? null : data.getAudioMetadata();
            int frames = metadata == null ? 0 : metadata.getNumberOfSamples();
            if (frames <= 0)
            {
                kit.notes.add("Sample start and end ignored, no frame count: " + layer.path);
                return;
            }
            if (start >= 0)
                layer.start = clamp(start / (double) frames, 0, 1);
            if (stop >= 0)
                layer.end = clamp((stop + 1) / (double) frames, layer.start, 1);
            layer.trimFromSource = layer.start > 0.0001 || layer.end < 0.9999;
        }
        catch (IOException | RuntimeException ex)
        {
            kit.notes.add("Could not read the sample start and end (" + ex.getMessage() + "): " + layer.path);
        }
    }

    private static String resolvePath(ISampleData data)
    {
        for (Class<?> type = data.getClass(); type != null; type = type.getSuperclass())
        {
            try
            {
                Field field = type.getDeclaredField("sampleFile");
                field.setAccessible(true);
                Object value = field.get(data);
                if (value instanceof File file)
                    return Path.of(file.getAbsolutePath()).normalize().toString();
            }
            catch (NoSuchFieldException ignored)
            {
                // Continue toward the superclass that stores the resolved file.
            }
            catch (ReflectiveOperationException | RuntimeException ex)
            {
                return "";
            }
        }
        return "";
    }

    private static int layerChoke(ISampleZone zone)
    {
        return Math.max(0, zone.getExclusiveGroup());
    }

    private static int rank(PlayLogic logic)
    {
        return switch (logic)
        {
            case ROUND_ROBIN -> 0;
            case RANDOM -> 1;
            case ALWAYS -> 2;
        };
    }

    private static boolean supported(String extension)
    {
        return extension.equals("wav") || extension.equals("aif") || extension.equals("aiff")
            || extension.equals("flac") || extension.equals("ogg") || extension.equals("caf");
    }

    private static String stripExtension(String name)
    {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static double clamp(double value, double low, double high)
    {
        return Math.max(low, Math.min(high, value));
    }

    private static int clampInt(int value, int low, int high)
    {
        return Math.max(low, Math.min(high, value));
    }

    @Override
    public void log(String messageID, String... replaceStrings)
    {
        messages.add(text(messageID, replaceStrings));
    }

    @Override
    public void logError(String messageID, String... replaceStrings)
    {
        messages.add(text(messageID, replaceStrings));
        if (replaceStrings == null)
            return;
        for (String value : replaceStrings)
        {
            if (value != null && (value.startsWith("/") || value.indexOf('\\') >= 0))
                loggedFileNames.add(Path.of(value.trim()).getFileName().toString());
        }
    }

    /** File name from a reader message. The directory is not used and no path is invented. */
    private String loggedFileName(String zoneName)
    {
        if (zoneName == null || zoneName.isBlank())
            return "";
        String found = "";
        for (String name : loggedFileNames)
        {
            if (!stripExtension(name).equals(zoneName))
                continue;
            if (!found.isEmpty() && !found.equals(name))
                return "";
            found = name;
        }
        return found;
    }

    private static String extensionOf(String path)
    {
        int dot = path.lastIndexOf('.');
        if (dot < 0 || dot == path.length() - 1)
            return "";
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        if (dot < slash)
            return "";
        return path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    @Override
    public void logError(String messageID, Throwable throwable)
    {
        messages.add(text(messageID) + " " + (throwable.getMessage() == null ? throwable.toString() : throwable.getMessage()));
    }

    @Override
    public void logError(Throwable throwable)
    {
        messages.add(throwable.getMessage() == null ? throwable.toString() : throwable.getMessage());
    }

    @Override
    public void logError(Throwable throwable, boolean logExceptionStack)
    {
        logError(throwable);
    }

    @Override
    public void logText(String text)
    {
        messages.add(text);
    }

    @Override
    public void updateButtonStates(boolean canClose)
    {
    }

    @Override
    public void finished(boolean cancelled)
    {
    }

    private static boolean useful(String message)
    {
        if (message == null || message.isBlank())
            return false;
        String text = message.trim();
        return !text.startsWith("Analyzing:")
            && !text.startsWith("Looking for sample")
            && !text.startsWith("Detected Kontakt");
    }

    private static String text(String messageID, String... replaceStrings)
    {
        try
        {
            return Functions.getMessage(messageID, replaceStrings);
        }
        catch (RuntimeException ex)
        {
            return messageID;
        }
    }

    private static final class Slot
    {
        final Integer note;
        final List<Pending> layers = new ArrayList<>();

        Slot(Integer note)
        {
            this.note = note;
        }
    }

    private static final class Pending
    {
        final IGroup group;
        final ISampleZone zone;
        final int groupIndex;
        final int zoneIndex;
        final Integer note;

        Pending(IGroup group, ISampleZone zone, int groupIndex, int zoneIndex)
        {
            this.group = group;
            this.zone = zone;
            this.groupIndex = groupIndex;
            this.zoneIndex = zoneIndex;
            int low = zone.getKeyLow();
            int high = zone.getKeyHigh();
            if (low == 0 && high == 127)
                this.note = null;
            else if (low == high && low >= 0 && low <= 127)
                this.note = low;
            else if (low == 0 && high > 0 && high < 127)
                this.note = high;
            else if (high == 127 && low >= 0 && low < 127)
                this.note = low;
            else if (low >= 0 && low <= 127)
                this.note = low;
            else
                this.note = null;
        }
    }
}
