// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import de.mossgrabers.convertwithmoss.core.IMultisampleSource;
import de.mossgrabers.convertwithmoss.core.INotifier;
import de.mossgrabers.convertwithmoss.core.algorithm.MathUtils;
import de.mossgrabers.convertwithmoss.core.detector.AbstractDetector;
import de.mossgrabers.convertwithmoss.core.model.IAudioMetadata;
import de.mossgrabers.convertwithmoss.core.model.IEnvelope;
import de.mossgrabers.convertwithmoss.core.model.IEnvelopeModulator;
import de.mossgrabers.convertwithmoss.core.model.IFileBasedSampleData;
import de.mossgrabers.convertwithmoss.core.model.IGroup;
import de.mossgrabers.convertwithmoss.core.model.ISampleData;
import de.mossgrabers.convertwithmoss.core.model.ISampleZone;
import de.mossgrabers.convertwithmoss.format.akai.mpc1000.AkaiMPC1000Detector;
import de.mossgrabers.convertwithmoss.format.akai.mpc1000.AkaiMPC1000Pad;
import de.mossgrabers.convertwithmoss.format.akai.mpc1000.AkaiMPC1000Program;
import de.mossgrabers.convertwithmoss.format.akai.mpc1000.AkaiMPC1000Sample;

/**
 * Reads one Akai MPC500, MPC1000, or MPC2500 drum program through the
 * ConvertWithMoss program reader and detector. The PGM container is not
 * parsed here.
 */
final class MpcKitReader implements INotifier
{
    private final AkaiMPC1000Detector detector = new AkaiMPC1000Detector(this);
    private final SamplePathResolver samples = new SamplePathResolver();
    private final List<String> messages = new ArrayList<>();

    MpcKitReader()
    {
        detector.getSettings().checkSettingsCLI(this, new HashMap<>());
    }

    KitModel read(Path file, Path library) throws IOException
    {
        messages.clear();
        AkaiMPC1000Program program;
        try (FileInputStream input = new FileInputStream(file.toFile()))
        {
            program = new AkaiMPC1000Program(input);
        }
        catch (IOException ex)
        {
            KitModel failed = new KitModel(strip(file.getFileName().toString()), file.toString());
            failed.notes.add("Read error: ConvertWithMoss could not read this PGM (" + message(ex) + ").");
            return failed;
        }
        return map(file, library, program, zones(file));
    }

    private List<ISampleZone> zones(Path file)
    {
        File source = file.toFile();
        Optional<IMultisampleSource> found = detector.readSource(source.getParentFile(), source, 0, false);
        List<ISampleZone> zones = new ArrayList<>();
        if (found.isEmpty())
            return zones;
        for (IGroup group : found.get().getGroups())
        {
            if (group.getSampleZones() != null)
                zones.addAll(group.getSampleZones());
        }
        return zones;
    }

    private KitModel map(Path file, Path library, AkaiMPC1000Program program, List<ISampleZone> zones)
    {
        KitModel kit = new KitModel(strip(file.getFileName().toString()), file.toString());
        kit.limitation = "MPC500, MPC1000, and MPC2500 share this reader. "
            + "The pad position is the reader's pad index. The MIDI note stays the note that was read. "
            + "This format supplies at most 64 pads and 4 layers. "
            + "Filter, LFO, velocity-to-level, filter 2, voice overlap, output, FX, slider, and sample loop are left out. "
            + "Mute groups above 8 are not set as choke groups. "
            + "Decay mode End holds the level and fades only at the end of the sample. cueDRUM has no hold for that. "
            + "For a one-shot that shape is not written as sustain 0, or the sample would cut off. "
            + "The neutral envelope stays: attack 0, decay 170, sustain 100, release 90. "
            + "The 3 ms category envelope is not used.";
        byte[] notes = program.getMidiNotes();
        int cursor = 0;
        List<String> velocityPads = new ArrayList<>();
        List<String> filterPads = new ArrayList<>();
        List<String> lfoPads = new ArrayList<>();
        List<String> loopPads = new ArrayList<>();
        List<String> neutralPads = new ArrayList<>();
        for (int index = 0; index < program.getPads().size() && index < 128; index++)
        {
            AkaiMPC1000Pad sourcePad = program.getPads().get(index);
            List<AkaiMPC1000Sample> named = named(sourcePad);
            if (named.isEmpty())
                continue;
            int note = index < notes.length ? Byte.toUnsignedInt(notes[index]) : -1;
            int padNumber = index + 1;
            if (note < 0 || note > 127)
            {
                for (int ignored = 0; ignored < named.size(); ignored++)
                {
                    kit.zones++;
                    kit.droppedOther++;
                }
                kit.omit("Pad " + padNumber + ": MIDI note " + note + " is outside 0–127. Pad left out.");
                cursor = skipFound(file, named, zones, cursor);
                continue;
            }
            KitModel.Pad pad = new KitModel.Pad(index, note);
            pad.noteFromSource = true;
            kit.readNotes++;
            int placed = 0;
            boolean velocity = false;
            Integer low = null;
            Integer high = null;
            boolean gate = false;
            boolean gateSet = false;
            boolean mixedGate = false;
            boolean oneShot = false;
            for (AkaiMPC1000Sample sample : named)
            {
                kit.zones++;
                if (placed >= KitModel.MAX_LAYERS_PER_PAD)
                {
                    kit.droppedForLimit++;
                    kit.omit("Pad " + padNumber + ": more than " + KitModel.MAX_LAYERS_PER_PAD
                        + " layers. Extra layers were left out.");
                    cursor = skipOne(file, sample, zones, cursor);
                    continue;
                }
                ISampleZone zone = takeZone(file, sample, zones, cursor);
                if (zone != null)
                    cursor++;
                KitModel.Layer layer = layerFrom(kit, padNumber, file, library, sourcePad, sample, zone, neutralPads);
                if (layer == null)
                    continue;
                if (low != null && (layer.velLow != low || layer.velHigh != high))
                    velocity = true;
                low = layer.velLow;
                high = layer.velHigh;
                boolean sampleGate = zone != null ? !zone.isOneShot() : sample.getPlayMode() != 0;
                if (!gateSet)
                {
                    gate = sampleGate;
                    oneShot = !sampleGate;
                    gateSet = true;
                }
                else if (gate != sampleGate)
                    mixedGate = true;
                if (zone != null && !zone.getLoops().isEmpty())
                    loopPads.add("Pad " + padNumber);
                pad.layers.add(layer);
                placed++;
                kit.placedLayers++;
            }
            if (pad.layers.isEmpty())
                continue;
            applyPad(kit, pad, sourcePad, velocity, gate, gateSet, mixedGate, oneShot);
            if (sourcePad.getVelocityToLevel() != 0)
                velocityPads.add("Pad " + padNumber);
            if (sourcePad.getFilter1Type() != 0)
                filterPads.add("Pad " + padNumber);
            if (sourcePad.getLfoRate() > 0)
                lfoPads.add("Pad " + padNumber);
            kit.pads.add(pad);
        }
        withhold(kit, "Velocity-to-Level", velocityPads);
        withhold(kit, "Filter", filterPads);
        withhold(kit, "LFO", lfoPads);
        withhold(kit, "Sample loop", loopPads);
        withhold(kit, "Amp envelope, decay mode End, neutral envelope kept", neutralPads);
        return kit;
    }

    private KitModel.Layer layerFrom(KitModel kit, int padNumber, Path file, Path library, AkaiMPC1000Pad sourcePad,
        AkaiMPC1000Sample sample, ISampleZone zone, List<String> neutralPads)
    {
        String fileName = sample.getName() + ".wav";
        String fromReader = "";
        if (zone != null)
        {
            ISampleData data = zone.getSampleData().orElse(null);
            if (data != null)
                fromReader = absoluteSample(data);
        }
        boolean readerFile = !fromReader.isBlank() && Files.isRegularFile(Path.of(fromReader));
        if (!readerFile)
        {
            File beside = AbstractDetector.findFileIgnoreCase(file.getParent().toFile(), fileName);
            if (beside.isFile())
            {
                fromReader = beside.getAbsolutePath();
                readerFile = true;
            }
        }
        String reference = readerFile ? fromReader : fileName;
        SamplePathResolver.Result located = samples.locate(reference, library, file.getParent());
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
            kit.omit("Pad " + padNumber + ": no single match in the library for " + fileName + ". Sample left out.");
            return null;
        }
        KitModel.Layer layer = new KitModel.Layer();
        layer.path = chosen.toString();
        layer.extension = extensionOf(layer.path);
        if (!Files.isRegularFile(chosen))
        {
            layer.missing = true;
            kit.missingSamples++;
        }
        if (!layer.extension.isBlank() && !supported(layer.extension))
        {
            kit.unsupportedExported++;
            kit.notes.add("Sample format ." + layer.extension + " is not supported by cueDRUM: " + layer.path);
        }
        double combined = zone != null
            ? zone.getGain()
            : MathUtils.valueToDb((sourcePad.getMixerLevel() + sample.getLevel()) / 200.0);
        double padLevel = MathUtils.valueToDb(sourcePad.getMixerLevel() / 100.0);
        double offset = combined - padLevel;
        layer.volume = Math.abs(offset) < 0.01 ? 0 : clamp(offset, -60, 12);
        double pan = zone != null ? zone.getPanning() : (sourcePad.getMixerPan() - 50) / 50.0;
        layer.pan = clamp(pan * 100.0, -100, 100);
        double tuning = zone != null ? zone.getTuning() : sample.getTuning() / 100.0;
        layer.pitch = clamp(tuning, -36, 36);
        int velLow = zone != null ? zone.getVelocityLow() : sample.getVelocityRangeLower();
        int velHigh = zone != null ? zone.getVelocityHigh() : sample.getVelocityRangeUpper();
        layer.velLow = clampInt(velLow, 1, 127);
        layer.velHigh = clampInt(velHigh, layer.velLow, 127);
        if (zone != null)
        {
            if (oneShotHeldUntilEnd(zone))
                neutralPads.add("Pad " + padNumber);
            else
                applyEnvelope(layer, zone.getAmplitudeEnvelopeModulator());
            applyTrim(kit, layer, zone);
        }
        return layer;
    }

    private static void applyPad(KitModel kit, KitModel.Pad pad, AkaiMPC1000Pad source, boolean velocity,
        boolean gate, boolean gateSet, boolean mixedGate, boolean oneShot)
    {
        if (velocity)
        {
            pad.playMode = 3;
            pad.playModeFromSource = true;
            kit.readPlayModes++;
        }
        double padLevel = MathUtils.valueToDb(source.getMixerLevel() / 100.0);
        pad.volume = clamp(padLevel, -60, 12);
        pad.volumeFromSource = true;
        kit.readGains++;
        pad.pan = clamp((source.getMixerPan() - 50) / 50.0 * 100.0, -100, 100);
        pad.panFromSource = source.getMixerPan() != 50;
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
        if (oneShot && !gate)
            pad.gate = false;
        if (mixedGate)
            kit.notes.add("Pad " + (pad.index + 1) + ": one-shot and note-on are mixed. Gate follows the first layer.");
        int choke = Math.max(0, source.getMuteGroup());
        if (choke >= 1 && choke <= 8)
        {
            pad.choke = choke;
            pad.chokeFromSource = true;
            kit.readChokes++;
        }
        else if (choke > 8)
            kit.notes.add("Pad " + (pad.index + 1) + ": Mute group " + choke + " is above 8 and was not set.");
        if (top.trimFromSource)
            kit.readTrims++;
        for (int i = 1; i < pad.layers.size(); i++)
        {
            KitModel.Layer layer = pad.layers.get(i);
            if (layer.pitch != 0)
                kit.readTunes++;
            if (layer.trimFromSource)
                kit.readTrims++;
            if (layer.envelopeFromSource)
                kit.readEnvelopes++;
        }
    }

    private static ISampleZone takeZone(Path file, AkaiMPC1000Sample sample, List<ISampleZone> zones, int cursor)
    {
        if (!beside(file, sample) || cursor >= zones.size())
            return null;
        ISampleZone zone = zones.get(cursor);
        String expected = sample.getName() == null ? "" : sample.getName();
        String actual = zone.getName() == null ? "" : zone.getName();
        if (!expected.equalsIgnoreCase(actual))
            return null;
        return zone;
    }

    private static int skipFound(Path file, List<AkaiMPC1000Sample> named, List<ISampleZone> zones, int cursor)
    {
        for (AkaiMPC1000Sample sample : named)
            cursor = skipOne(file, sample, zones, cursor);
        return cursor;
    }

    private static int skipOne(Path file, AkaiMPC1000Sample sample, List<ISampleZone> zones, int cursor)
    {
        return takeZone(file, sample, zones, cursor) == null ? cursor : cursor + 1;
    }

    private static boolean beside(Path file, AkaiMPC1000Sample sample)
    {
        if (sample.getName() == null || sample.getName().isBlank() || file.getParent() == null)
            return false;
        return AbstractDetector.findFileIgnoreCase(file.getParent().toFile(), sample.getName() + ".wav").isFile();
    }

    private static List<AkaiMPC1000Sample> named(AkaiMPC1000Pad pad)
    {
        List<AkaiMPC1000Sample> named = new ArrayList<>();
        for (AkaiMPC1000Sample sample : pad.getSamples())
            if (sample.getName() != null && !sample.getName().isBlank())
                named.add(sample);
        return named;
    }

    /**
     * Decay mode End keeps full level until the sample end, then fades.
     * The detector stores that wait as hold time and sustain 0. cueDRUM has
     * no hold, so the same numbers fade out straight after the attack.
     */
    private static boolean oneShotHeldUntilEnd(ISampleZone zone)
    {
        if (!zone.isOneShot())
            return false;
        IEnvelopeModulator modulator = zone.getAmplitudeEnvelopeModulator();
        if (modulator == null || modulator.getDepth() == 0)
            return false;
        IEnvelope envelope = modulator.getSource();
        return envelope != null && envelope.getHoldTime() > 0.0005 && envelope.getSustainLevel() <= 0.001;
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
                if (value instanceof File sampleFile)
                    return Path.of(sampleFile.getAbsolutePath()).normalize().toString();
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
}
