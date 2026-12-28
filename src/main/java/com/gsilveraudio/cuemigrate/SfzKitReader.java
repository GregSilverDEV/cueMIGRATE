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
import de.mossgrabers.convertwithmoss.core.model.IGroup;
import de.mossgrabers.convertwithmoss.core.model.ILfoModulator;
import de.mossgrabers.convertwithmoss.core.model.ISampleData;
import de.mossgrabers.convertwithmoss.core.model.ISampleZone;
import de.mossgrabers.convertwithmoss.core.model.enumeration.PlayLogic;
import de.mossgrabers.convertwithmoss.core.model.enumeration.TriggerType;
import de.mossgrabers.convertwithmoss.format.sfz.SfzDetector;

/**
 * Reads one sample-based SFZ drum kit through {@code SfzDetector}.
 * Group and region inheritance stays inside that reader. The SFZ text is not
 * decoded here. There is no pad matrix: the pad position is the MIDI note
 * minus the lowest occupied note.
 */
final class SfzKitReader implements INotifier
{
    private final SfzDetector detector = new SfzDetector(this);
    private final SamplePathResolver samples = new SamplePathResolver();
    private final List<String> messages = new ArrayList<>();

    SfzKitReader()
    {
        Map<String, String> parameters = new HashMap<>();
        parameters.put("SFZLogSupportedOpcodes", "1");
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
        kit.limitation = "SFZ has no pad position separate from the key. "
            + "The pad position is the MIDI note minus the lowest used note. "
            + "The MIDI note is the key. The reader resolves global, master, group, and region. "
            + "A zone with a key range is not a drum pad. "
            + "When the reader finds the sample file, that path is used. Otherwise the usual path search is used. "
            + "This reader does not set random. An exclusive group is a choke group only when several pads share it. "
            + "The SFZ group number is not copied. This reader does not set asymmetric off_by. "
            + "Filter, LFO, pitch envelope, and sample loop are not written. "
            + "cueDRUM has no amp hold. A one-shot with hold and sustain 0 keeps the neutral envelope. "
            + "The 3 ms category envelope is not used.";
        List<Zone> playable = new ArrayList<>();
        int wide = 0;
        int single = 0;
        boolean rootWithoutTracking = false;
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
                    kit.omit("Key range " + low + "–" + high + ": not a single drum pad. Left out.");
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
                if (zone.getKeyRoot() >= 0 && zone.getKeyRoot() != low && zone.getKeyTracking() == 0)
                    rootWithoutTracking = true;
                playable.add(new Zone(low, zone));
            }
        }
        for (String message : messages)
            if (!message.isBlank())
                kit.notes.add(message.trim());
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
            return kit;
        }
        int lowest = playable.stream().mapToInt(zone -> zone.note).min().orElse(0);
        List<String> loops = new ArrayList<>();
        List<String> filters = new ArrayList<>();
        List<String> lfos = new ArrayList<>();
        List<String> pitchEnvelopes = new ArrayList<>();
        List<String> velocityLevels = new ArrayList<>();
        List<String> holds = new ArrayList<>();
        List<String> neutral = new ArrayList<>();
        Map<Integer, Integer> exclusiveByPad = new HashMap<>();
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
            boolean neutralEnvelope = false;
            int exclusiveGroup = 0;
            boolean exclusiveSet = false;
            boolean mixedExclusive = false;
            for (Zone zone : stack)
            {
                neutralEnvelope |= oneShotHeldUntilEnd(zone.zone);
                KitModel.Layer layer = layerFrom(kit, zone, padNumber, library, file.getParent(), !neutralEnvelope);
                if (layer == null)
                    continue;
                PlayLogic logic = zone.zone.getPlayLogic();
                roundRobin |= logic == PlayLogic.ROUND_ROBIN;
                random |= logic == PlayLogic.RANDOM;
                if (layer.velLow != 1 || layer.velHigh != 127)
                    velocity = true;
                pad.layers.add(layer);
                kit.placedLayers++;
                int zoneGroup = Math.max(0, zone.zone.getExclusiveGroup());
                if (!exclusiveSet)
                {
                    exclusiveGroup = zoneGroup;
                    exclusiveSet = true;
                }
                else if (exclusiveGroup != zoneGroup)
                    mixedExclusive = true;
                boolean oneShot = zone.zone.isOneShot();
                if (!gateSet)
                {
                    gate = !oneShot;
                    gateSet = true;
                }
                else if (gate == oneShot)
                    mixedGate = true;
                if (!zone.zone.getLoops().isEmpty())
                    loops.add("Pad " + padNumber);
                if (zone.zone.getFilter().isPresent())
                    filters.add("Pad " + padNumber);
                if (modulated(zone.zone.getPitchLfoModulator()) || modulated(zone.zone.getAmplitudeLfoModulator()))
                    lfos.add("Pad " + padNumber);
                if (modulated(zone.zone.getPitchEnvelopeModulator()))
                    pitchEnvelopes.add("Pad " + padNumber);
                if (velocityLevel(zone.zone))
                    velocityLevels.add("Pad " + padNumber);
                IEnvelope envelope = zone.zone.getAmplitudeEnvelopeModulator().getSource();
                if (envelope != null && envelope.getHoldTime() > 0.0005)
                    holds.add("Pad " + padNumber);
            }
            if (pad.layers.isEmpty())
                continue;
            if (neutralEnvelope)
                neutral.add("Pad " + padNumber);
            applyPad(kit, pad, roundRobin, random, velocity, gate, gateSet, mixedGate);
            if (mixedExclusive)
                kit.notes.add("Pad " + padNumber + ": layers are in different exclusive groups. No choke group.");
            else if (exclusiveGroup > 0)
                exclusiveByPad.put(pad.index, exclusiveGroup);
            kit.pads.add(pad);
        }
        applyChokes(kit, exclusiveByPad);
        withhold(kit, "Sample loop", loops);
        withhold(kit, "Filter", filters);
        withhold(kit, "LFO", lfos);
        withhold(kit, "Pitch envelope", pitchEnvelopes);
        withhold(kit, "Velocity-to-Level", velocityLevels);
        withhold(kit, "Amp-Hold", holds);
        withhold(kit, "Amp envelope held to the end. Neutral envelope kept", neutral);
        if (rootWithoutTracking)
            kit.notes.add("On at least one zone the root note differs from the key. "
                + "Pitch key tracking is 0, so the pitch stays at the reader's tune. The MIDI note stays the key.");
        if (kit.placedLayers == 0 && !kit.unsupportedInstrument)
            kit.notes.add("No sample reference could be resolved to a file. No kit was written.");
        return kit;
    }

    private KitModel.Layer layerFrom(KitModel kit, Zone zone, int padNumber, Path library, Path groupDir, boolean writeEnvelope)
    {
        ISampleData data = zone.zone.getSampleData().orElse(null);
        String fromReader = data == null ? "" : absoluteSample(data);
        String fileName = "";
        if (data instanceof IFileBasedSampleData named && named.getFilename() != null)
            fileName = named.getFilename();
        boolean readerFile = !fromReader.isBlank() && Files.isRegularFile(Path.of(fromReader));
        String reference = readerFile ? fromReader : fileName.isBlank() ? fromReader : fileName;
        SamplePathResolver.Result located = samples.locate(reference, library, groupDir);
        if (!readerFile && located.ambiguous())
        {
            kit.unresolved++;
            kit.omit("Pad " + padNumber + ": File name " + located.fileName()
                + " appears " + located.matches() + " times and the files differ. Not assigned.");
            return null;
        }
        Path chosen = located.path();
        if (chosen == null && readerFile)
            chosen = Path.of(fromReader);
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
        KitModel.Layer layer = new KitModel.Layer();
        layer.path = chosen.toString();
        layer.extension = extensionOf(layer.path);
        if (!layer.extension.isBlank() && !supported(layer.extension))
        {
            kit.unsupportedExported++;
            kit.notes.add("Sample format ." + layer.extension + " is not supported by cueDRUM: " + layer.path);
        }
        layer.volume = clamp(zone.zone.getGain(), -60, 12);
        layer.pan = clamp(zone.zone.getPanning() * 100.0, -100, 100);
        layer.pitch = clamp(pitch(zone.zone), -36, 36);
        layer.velLow = clampInt(zone.zone.getVelocityLow(), 1, 127);
        layer.velHigh = clampInt(zone.zone.getVelocityHigh(), layer.velLow, 127);
        layer.reverse = zone.zone.isReversed();
        if (writeEnvelope)
            applyEnvelope(layer, zone.zone.getAmplitudeEnvelopeModulator());
        applyTrim(kit, layer, zone.zone);
        return layer;
    }

    private static void applyChokes(KitModel kit, Map<Integer, Integer> exclusiveByPad)
    {
        int[] source = new int[CueKitWriter.PADS];
        for (Map.Entry<Integer, Integer> entry : exclusiveByPad.entrySet())
            if (entry.getKey() >= 0 && entry.getKey() < source.length)
                source[entry.getKey()] = entry.getValue();
        SfzChokes.Assignment assigned = SfzChokes.assign(source);
        for (KitModel.Pad pad : kit.pads)
        {
            int choke = assigned.chokeByPad()[pad.index];
            if (choke >= 1 && choke <= 8)
            {
                pad.choke = choke;
                pad.chokeFromSource = true;
                kit.readChokes++;
            }
        }
        if (assigned.singletons() > 0)
            kit.notes.add("An exclusive group with only one key cuts off only that key. "
                + "It is not written as a choke group.");
        if (!assigned.omitted().isEmpty())
            kit.notes.add("More than 8 shared exclusive groups. The rest are not set as choke groups.");
    }

    private static void applyPad(KitModel kit, KitModel.Pad pad, boolean roundRobin, boolean random,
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
        pad.volume = 0;
        pad.volumeFromSource = true;
        kit.readGains++;
        KitModel.Layer top = pad.layers.get(0);
        if (top.volume != 0)
            kit.readGains++;
        pad.pan = top.pan;
        pad.panFromSource = top.pan != 0;
        if (pad.panFromSource)
            kit.readPans++;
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
        if (top.trimFromSource)
            kit.readTrims++;
        if (top.reverse)
            kit.readReverses++;
        for (int i = 1; i < pad.layers.size(); i++)
        {
            KitModel.Layer layer = pad.layers.get(i);
            if (layer.pitch != 0)
                kit.readTunes++;
            if (layer.volume != 0)
                kit.readGains++;
            if (layer.trimFromSource)
                kit.readTrims++;
            if (layer.reverse)
                kit.readReverses++;
            if (layer.envelopeFromSource)
                kit.readEnvelopes++;
        }
    }

    private static double pitch(ISampleZone zone)
    {
        double value = zone.getTuning();
        int root = zone.getKeyRoot();
        if (root >= 0)
            value += (zone.getKeyLow() - root) * zone.getKeyTracking();
        return value;
    }

    /**
     * A one-shot whose envelope holds full level and then fades cannot be
     * placed: cueDRUM has no hold. Sustain 0 would fade immediately.
     */
    private static boolean oneShotHeldUntilEnd(ISampleZone zone)
    {
        if (!zone.isOneShot())
            return false;
        IEnvelopeModulator modulator = zone.getAmplitudeEnvelopeModulator();
        if (modulator == null || modulator.getDepth() == 0)
            return false;
        IEnvelope envelope = modulator.getSource();
        if (envelope == null || envelope.getHoldTime() <= 0.0005)
            return false;
        double sustain = envelope.getSustainLevel();
        return sustain >= 0 && sustain <= 0.001;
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
            kit.notes.add("Could not read the sample start and end (" + message(ex) + "): " + layer.path);
        }
    }

    private static boolean velocityLevel(ISampleZone zone)
    {
        return Math.abs(zone.getAmplitudeVelocityModulator().getDepth() - 1.0) > 0.001;
    }

    private static boolean modulated(IEnvelopeModulator modulator)
    {
        return modulator != null && modulator.getDepth() != 0;
    }

    private static boolean modulated(ILfoModulator modulator)
    {
        return modulator != null && modulator.getDepth() != 0;
    }

    private static void withhold(KitModel kit, String parameter, List<String> pads)
    {
        if (pads.isEmpty())
            return;
        kit.withheld.add(parameter + " not transferred: " + String.join(", ", pads.stream().distinct().toList()) + ".");
    }

    private static String absoluteSample(ISampleData data)
    {
        if (!(data instanceof IFileBasedSampleData))
            return "";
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

    private static String message(Exception ex)
    {
        return ex.getMessage() == null ? ex.toString() : ex.getMessage();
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
        if (messageID != null && messageID.startsWith("IDS_NOTIFY_ANALYZING"))
            return;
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

    private record Zone(int note, ISampleZone zone)
    {
    }
}
