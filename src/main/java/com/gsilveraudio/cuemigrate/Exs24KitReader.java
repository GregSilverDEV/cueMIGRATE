// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import de.mossgrabers.convertwithmoss.core.IMultisampleSource;
import de.mossgrabers.convertwithmoss.core.INotifier;
import de.mossgrabers.convertwithmoss.core.model.IAudioMetadata;
import de.mossgrabers.convertwithmoss.core.model.IEnvelope;
import de.mossgrabers.convertwithmoss.core.model.IEnvelopeModulator;
import de.mossgrabers.convertwithmoss.core.model.IFileBasedSampleData;
import de.mossgrabers.convertwithmoss.core.model.IFilter;
import de.mossgrabers.convertwithmoss.core.model.IGroup;
import de.mossgrabers.convertwithmoss.core.model.ISampleData;
import de.mossgrabers.convertwithmoss.core.model.ISampleZone;
import de.mossgrabers.convertwithmoss.core.model.enumeration.PlayLogic;
import de.mossgrabers.convertwithmoss.core.model.enumeration.TriggerType;
import de.mossgrabers.convertwithmoss.format.exs.EXS24Detector;

/**
 * Reads one Logic EXS24 instrument through the public ConvertWithMoss detector.
 * The EXS container itself is not inspected here.
 */
final class Exs24KitReader implements INotifier
{
    /** Highest directory-search height the EXS24 detector offers. */
    private static final int SEARCH_HEIGHT = 6;

    private final EXS24Detector detector = new EXS24Detector(this);
    private final SamplePathResolver samples = new SamplePathResolver();
    private final List<String> messages = new ArrayList<>();

    Exs24KitReader()
    {
        Map<String, String> parameters = new HashMap<>();
        parameters.put("EXS24DirectorySearch", Integer.toString(SEARCH_HEIGHT));
        detector.getSettings().checkSettingsCLI(this, parameters);
    }

    KitModel read(Path file, Path library) throws IOException
    {
        messages.clear();
        File source = file.toFile();
        Optional<IMultisampleSource> found = detector.readSource(source.getParentFile(), source, 0, false);
        if (found.isEmpty())
        {
            KitModel failed = new KitModel(strip(file.getFileName().toString()), file.toString());
            failed.notes.add("Read error: ConvertWithMoss returned no instrument.");
            for (String message : messages)
                if (!message.isBlank())
                    failed.notes.add(message.trim());
            return failed;
        }
        return map(file, library, found.get());
    }

    private KitModel map(Path file, Path library, IMultisampleSource source)
    {
        String name = source.getName() == null || source.getName().isBlank()
            ? strip(file.getFileName().toString()) : source.getName().strip();
        KitModel kit = new KitModel(name, file.toString());
        kit.limitation = "EXS24 has no pad position separate from the key. "
            + "The pad position is the MIDI note minus the lowest used note. "
            + "A zone with a key range is a melodic multisample, not a drum pad. "
            + "When the reader finds the sample file, that path is used. Otherwise the usual path search is used. "
            + "Filter, LFO, pitch envelope, and sample loop are left out. "
            + "The 3 ms category envelope is not used.";
        List<Zone> playable = new ArrayList<>();
        int wide = 0;
        int single = 0;
        boolean rootDiffers = false;
        for (IGroup group : source.getGroups())
        {
            List<ISampleZone> zones = group.getSampleZones();
            if (zones == null)
                continue;
            for (ISampleZone zone : zones)
            {
                kit.zones++;
                int low = zone.getKeyLow();
                int high = zone.getKeyHigh();
                if (high > low)
                {
                    wide++;
                    kit.skipped++;
                    kit.omit("Key range " + low + "–" + high
                        + ": melodic zone, not a single drum pad. Left out.");
                    continue;
                }
                single++;
                if (low < 0 || low > 127)
                {
                    kit.droppedOther++;
                    kit.omit("Note " + low + " is outside 0–127. Pad left out.");
                    continue;
                }
                if (zone.getTrigger() != TriggerType.ATTACK)
                {
                    kit.skipped++;
                    kit.omit("Note " + low + ": Trigger " + zone.getTrigger() + ". Only note-on is used.");
                    continue;
                }
                if (group.getKeySwitch() >= 0)
                {
                    kit.skipped++;
                    kit.omit("Note " + low + ": Keyswitch " + group.getKeySwitch()
                        + ". Articulations are not used as pads.");
                    continue;
                }
                if (zone.getKeyRoot() != low)
                    rootDiffers = true;
                playable.add(new Zone(low, group, zone));
            }
        }
        if (single == 0 && wide > 0)
        {
            kit.unsupportedInstrument = true;
            kit.notes.add("Not convertible: melodic multisample, " + wide
                + " zones with key ranges and no single drum key. No kit was written.");
            kit.omissions.clear();
            return kit;
        }
        if (playable.isEmpty())
        {
            kit.notes.add("No zone could be used as a drum pad. No kit was written.");
            for (String message : messages)
                if (message.contains("Sample"))
                    kit.notes.add(message.trim());
            return kit;
        }
        int lowest = playable.stream().mapToInt(zone -> zone.note).min().orElse(0);
        List<String> withheldLoops = new ArrayList<>();
        List<String> withheldFilters = new ArrayList<>();
        @SuppressWarnings("unchecked")
        List<Zone>[] layers = new List[CueKitWriter.PADS];
        for (Zone zone : playable)
        {
            int index = zone.note - lowest;
            int padNumber = index + 1;
            if (index < 0 || index >= CueKitWriter.PADS)
            {
                kit.droppedOther++;
                kit.omit("Pad " + padNumber + ": distance of note " + zone.note
                    + " from the lowest note " + lowest + " is outside 1–128.");
                continue;
            }
            if (layers[index] == null)
                layers[index] = new ArrayList<>();
            if (layers[index].size() >= KitModel.MAX_LAYERS_PER_PAD)
            {
                kit.droppedForLimit++;
                kit.omit("Pad " + padNumber + ": more than " + KitModel.MAX_LAYERS_PER_PAD
                    + " layers. Extra layers were left out.");
                continue;
            }
            layers[index].add(zone);
        }
        int[] resolvedBy = new int[4];
        int[] identicalCopies = new int[1];
        for (int index = 0; index < layers.length; index++)
        {
            if (layers[index] == null || layers[index].isEmpty())
                continue;
            List<Zone> stack = layers[index];
            stack.sort(Comparator.comparingInt((Zone zone) -> rank(zone.zone.getPlayLogic()))
                .thenComparingInt(zone -> zone.zone.getVelocityLow())
                .thenComparingInt(zone -> zone.zone.getSequencePosition()));
            int padNumber = index + 1;
            KitModel.Pad pad = new KitModel.Pad(index, stack.get(0).note);
            pad.noteFromSource = true;
            kit.readNotes++;
            boolean roundRobin = false;
            boolean random = false;
            boolean velocity = false;
            boolean gateSet = false;
            boolean gate = false;
            boolean mixedGate = false;
            for (Zone zone : stack)
            {
                KitModel.Layer layer = layerFrom(kit, zone, padNumber, library, file.getParent(), resolvedBy, identicalCopies);
                if (layer == null)
                    continue;
                PlayLogic logic = zone.zone.getPlayLogic();
                roundRobin |= logic == PlayLogic.ROUND_ROBIN;
                random |= logic == PlayLogic.RANDOM;
                if (layer.velLow != 1 || layer.velHigh != 127)
                    velocity = true;
                pad.layers.add(layer);
                kit.placedLayers++;
                boolean oneShot = zone.zone.isOneShot();
                if (!gateSet)
                {
                    gate = !oneShot;
                    gateSet = true;
                }
                else if (gate == oneShot)
                    mixedGate = true;
                if (!zone.zone.getLoops().isEmpty())
                    withheldLoops.add("Pad " + padNumber);
                if (filtered(zone.zone))
                    withheldFilters.add("Pad " + padNumber);
            }
            if (pad.layers.isEmpty())
                continue;
            kit.cells++;
            applyPad(kit, pad, stack.get(0), roundRobin, random, velocity, gate, gateSet, mixedGate);
            kit.pads.add(pad);
        }
        withhold(kit, "Sample loop", withheldLoops);
        withhold(kit, "Filter", withheldFilters);
        if (rootDiffers)
            kit.notes.add("On at least one zone the root note differs from the key. The MIDI note stays the key.");
        if (resolvedBy[0] > 0)
            kit.notes.add(resolvedBy[0] + " sample paths assigned from the reconstructed folder path.");
        if (resolvedBy[1] > 0)
            kit.notes.add(resolvedBy[1] + " sample paths assigned from the instrument folder.");
        if (resolvedBy[2] > 0)
            kit.notes.add(resolvedBy[2] + " sample paths assigned by exact file name in the library.");
        if (resolvedBy[3] > 0)
            kit.notes.add(resolvedBy[3] + " sample paths assigned from the stored or relative path.");
        if (identicalCopies[0] > 0)
            kit.notes.add(identicalCopies[0] + " sample paths assigned from identical copies.");
        if (kit.placedLayers == 0 && !kit.unsupportedInstrument)
            kit.notes.add("No sample reference could be resolved to a file. No kit was written.");
        return kit;
    }

    private KitModel.Layer layerFrom(KitModel kit, Zone zone, int padNumber, Path library, Path groupDir,
        int[] resolvedBy, int[] identicalCopies)
    {
        ISampleData data = zone.zone.getSampleData().orElse(null);
        String fromReader = data == null ? "" : absoluteSample(data);
        String fileName = "";
        if (data instanceof IFileBasedSampleData named && named.getFilename() != null)
            fileName = named.getFilename();
        boolean readerFile = !fromReader.isBlank() && Files.isRegularFile(Path.of(fromReader));
        String reference = readerFile ? fromReader : fileName.isBlank() ? fromReader : fileName;
        SamplePathResolver.Result located = samples.locate(reference, library, groupDir);
        Path chosen = located.path();
        String strategy = located.strategy();
        boolean identical = located.identicalCopy();
        if (!readerFile && located.ambiguous())
        {
            kit.unresolved++;
            kit.omit("Pad " + padNumber + ": File name " + located.fileName()
                + " appears " + located.matches() + " times and the files differ. Not assigned.");
            return null;
        }
        if (chosen == null && readerFile)
        {
            chosen = Path.of(fromReader);
            strategy = "stored";
        }
        if (chosen == null)
        {
            kit.unresolved++;
            String extension = extensionOf(reference);
            if (!extension.isBlank() && !supported(extension))
                kit.unsupportedUnresolved++;
            kit.omit("Pad " + padNumber + ": no single match in the library for "
                + (fileName.isBlank() ? reference : fileName) + ". Sample left out.");
            return null;
        }
        switch (strategy == null ? "" : strategy)
        {
            case "reconstructed" -> resolvedBy[0]++;
            case "kit" -> resolvedBy[1]++;
            case "filename" -> resolvedBy[2]++;
            default -> resolvedBy[3]++;
        }
        if (identical)
            identicalCopies[0]++;
        KitModel.Layer layer = new KitModel.Layer();
        layer.path = chosen.toString();
        layer.extension = extensionOf(layer.path);
        if (!layer.extension.isBlank() && !supported(layer.extension))
        {
            kit.unsupportedExported++;
            kit.notes.add("Sample format ." + layer.extension + " is not supported by cueDRUM: " + layer.path);
        }
        double levelOffset = zone.zone.getGain() - zone.group.getGain();
        layer.volume = Math.abs(levelOffset) < 0.01 ? 0 : clamp(levelOffset, -60, 12);
        layer.pan = clamp(zone.zone.getPanning() * 100.0, -100, 100);
        layer.pitch = clamp(zone.group.getTuning() + zone.zone.getTuning(), -36, 36);
        layer.velLow = clampInt(zone.zone.getVelocityLow(), 1, 127);
        layer.velHigh = clampInt(zone.zone.getVelocityHigh(), layer.velLow, 127);
        layer.reverse = zone.zone.isReversed();
        applyEnvelope(layer, zone.zone.getAmplitudeEnvelopeModulator());
        applyTrim(kit, layer, zone.zone);
        return layer;
    }

    private static void applyPad(KitModel kit, KitModel.Pad pad, Zone first, boolean roundRobin, boolean random,
        boolean velocity, boolean gate, boolean gateSet, boolean mixedGate)
    {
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
            kit.notes.add("Pad " + (pad.index + 1) + ": round-robin and velocity together. Played as cycle.");
        double groupGain = first.group.getGain();
        pad.volume = clamp(groupGain, -60, 12);
        pad.volumeFromSource = true;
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
            kit.notes.add("Pad " + (pad.index + 1) + ": one-shot and gate are mixed. Gate follows the first layer.");
        int choke = Math.max(0, first.zone.getExclusiveGroup());
        if (choke >= 1 && choke <= 8)
        {
            pad.choke = choke;
            pad.chokeFromSource = true;
            kit.readChokes++;
        }
        else if (choke > 8)
            kit.notes.add("Pad " + (pad.index + 1) + ": Choke group " + choke + " is above 8 and was not set.");
        if (top.trimFromSource)
            kit.readTrims++;
        if (top.reverse)
            kit.readReverses++;
        for (int i = 1; i < pad.layers.size(); i++)
        {
            KitModel.Layer layer = pad.layers.get(i);
            if (layer.pitch != 0)
                kit.readTunes++;
            if (layer.trimFromSource)
                kit.readTrims++;
            if (layer.reverse)
                kit.readReverses++;
            if (layer.envelopeFromSource)
                kit.readEnvelopes++;
        }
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
                return;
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

    private static boolean filtered(ISampleZone zone)
    {
        Optional<IFilter> filter = zone.getFilter();
        return filter.isPresent();
    }

    private static void withhold(KitModel kit, String parameter, List<String> pads)
    {
        if (pads.isEmpty())
            return;
        kit.withheld.add(parameter + " not transferred: " + String.join(", ", pads.stream().distinct().toList()) + ".");
    }

    private static String absoluteSample(ISampleData data)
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

    private static String strip(String name)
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
    }

    @Override
    public void logError(String messageID, Throwable throwable)
    {
        messages.add(messageID + ": " + throwable);
    }

    @Override
    public void logError(Throwable throwable)
    {
        messages.add(String.valueOf(throwable));
    }

    @Override
    public void logError(Throwable throwable, boolean logExceptionStack)
    {
        logError(throwable);
    }

    @Override
    public void logText(String text)
    {
        if (text != null && !text.isBlank())
            messages.add(text.trim());
    }

    @Override
    public void updateButtonStates(boolean canClose)
    {
    }

    @Override
    public void finished(boolean cancelled)
    {
    }

    private static String text(String messageID, String... replaceStrings)
    {
        String message = messageID == null ? "" : messageID;
        if (replaceStrings != null)
            for (String replacement : replaceStrings)
                if (replacement != null && !replacement.isBlank())
                    message = message.isBlank() ? replacement : message + " " + replacement;
        return message;
    }

    private record Zone(int note, IGroup group, ISampleZone zone)
    {
    }
}
