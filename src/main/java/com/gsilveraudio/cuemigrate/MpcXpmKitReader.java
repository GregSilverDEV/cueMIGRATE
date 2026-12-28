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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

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
import de.mossgrabers.convertwithmoss.format.akai.mpc.MPCKeygroupTag;
import de.mossgrabers.convertwithmoss.format.akai.mpc.MPCModernDetector;

/**
 * Reads one modern Akai MPC drum program through {@code MPCModernDetector}.
 * The XPM container is not decoded here. The pad number is the one the
 * detector uses before it replaces that number with the MIDI note.
 */
final class MpcXpmKitReader implements INotifier
{
    private final MPCModernDetector detector = new MPCModernDetector(this);
    private final SamplePathResolver samples = new SamplePathResolver();
    private final List<String> messages = new ArrayList<>();

    MpcXpmKitReader()
    {
        detector.getSettings().checkSettingsCLI(this, new HashMap<>());
    }

    KitModel read(Path file, Path library) throws IOException
    {
        messages.clear();
        KitModel kit = new KitModel(strip(file.getFileName().toString()), file.toString());
        DrumMap drum = drumMap(file);
        if (drum.error != null)
        {
            kit.notes.add("Read error: " + drum.error);
            return kit;
        }
        if (!drum.drum)
        {
            kit.unsupportedInstrument = true;
            kit.limitation = "Only sample-based drum programs are supported. The type is "
                + (drum.type.isBlank() ? "unknown" : drum.type) + ".";
            return kit;
        }
        File source = file.toFile();
        Optional<IMultisampleSource> found = detector.readSource(source.getParentFile(), source, 0, false);
        if (found.isEmpty())
        {
            kit.notes.add("Read error: ConvertWithMoss returned no program.");
            for (String message : messages)
                if (!message.isBlank())
                    kit.notes.add(message.trim());
            return kit;
        }
        return map(file, library, kit, found.get(), drum);
    }

    private KitModel map(Path file, Path library, KitModel kit, IMultisampleSource source, DrumMap drum)
    {
        if (source.getName() != null && !source.getName().isBlank())
            kit = new KitModel(source.getName().strip(), file.toString());
        kit.limitation = "Modern MPC drum programs. The pad position is the pad number, and the MIDI note is the note read for that pad. "
            + "Projects, tracks, and patterns are not read. Keygroup programs are not drum kits. "
            + "Mute groups, filter, LFO, pitch envelope, and sample loop are left out. "
            + "A one-shot with hold and sustain 0 keeps the neutral envelope, because cueDRUM has no hold. "
            + "The 3 ms category envelope is not used.";
        Map<Integer, KitModel.Pad> pads = new LinkedHashMap<>();
        Map<Integer, PadSound> sounds = new HashMap<>();
        List<String> neutralPads = new ArrayList<>();
        List<String> filterPads = new ArrayList<>();
        List<String> lfoPads = new ArrayList<>();
        List<String> pitchPads = new ArrayList<>();
        List<String> loopPads = new ArrayList<>();
        for (IGroup group : source.getGroups())
        {
            if (group.getSampleZones() == null)
                continue;
            for (ISampleZone zone : group.getSampleZones())
            {
                kit.zones++;
                int low = zone.getKeyLow();
                int high = zone.getKeyHigh();
                if (high > low)
                {
                    kit.skipped++;
                    kit.omit("Key range " + low + "–" + high + ": not a single drum pad. Left out.");
                    continue;
                }
                if (low < 0 || low > 127)
                {
                    kit.droppedOther++;
                    kit.omit("Note " + low + " is outside 0–127. Pad left out.");
                    continue;
                }
                if (drum.sharedNotes.contains(low))
                {
                    kit.droppedOther++;
                    kit.omit("Note " + low + " is on more than one pad. Not assigned.");
                    continue;
                }
                Integer padIndex = drum.padByNote.get(low);
                if (padIndex == null || padIndex < 0 || padIndex > 127)
                {
                    kit.droppedOther++;
                    kit.omit("Note " + low + " has no pad number. Left out.");
                    continue;
                }
                if (zone.getTrigger() != TriggerType.ATTACK)
                {
                    kit.skipped++;
                    kit.omit("Pad " + (padIndex + 1) + ": Trigger " + zone.getTrigger() + ". Only note-on is used.");
                    continue;
                }
                KitModel.Pad pad = pads.computeIfAbsent(padIndex, index -> new KitModel.Pad(index, low));
                int padNumber = padIndex + 1;
                if (pad.layers.size() >= KitModel.MAX_LAYERS_PER_PAD)
                {
                    kit.droppedForLimit++;
                    kit.omit("Pad " + padNumber + ": more than " + KitModel.MAX_LAYERS_PER_PAD
                        + " layers. Extra layers were left out.");
                    continue;
                }
                if (oneShotHeldUntilEnd(zone))
                    neutralPads.add("Pad " + padNumber);
                KitModel.Layer layer = layerFrom(kit, padNumber, file, library, zone, !neutralPads.contains("Pad " + padNumber));
                if (layer == null)
                    continue;
                pad.layers.add(layer);
                kit.placedLayers++;
                sounds.computeIfAbsent(padIndex, index -> new PadSound()).observe(zone, layer);
                if (zone.getFilter().isPresent())
                    filterPads.add("Pad " + padNumber);
                if (modulated(zone.getPitchLfoModulator()) || modulated(zone.getAmplitudeLfoModulator()))
                    lfoPads.add("Pad " + padNumber);
                if (modulated(zone.getPitchEnvelopeModulator()))
                    pitchPads.add("Pad " + padNumber);
                if (!zone.getLoops().isEmpty())
                    loopPads.add("Pad " + padNumber);
            }
        }
        for (KitModel.Pad pad : pads.values())
        {
            if (!pad.layers.isEmpty())
            {
                applyPad(kit, pad, sounds.get(pad.index));
                kit.pads.add(pad);
            }
        }
        withhold(kit, "Filter", filterPads);
        withhold(kit, "LFO", lfoPads);
        withhold(kit, "Pitch envelope", pitchPads);
        withhold(kit, "Sample loop", loopPads);
        withhold(kit, "Amp envelope held to the end. Neutral envelope kept", neutralPads);
        return kit;
    }

    private KitModel.Layer layerFrom(KitModel kit, int padNumber, Path file, Path library, ISampleZone zone, boolean writeEnvelope)
    {
        String fromReader = "";
        ISampleData data = zone.getSampleData().orElse(null);
        if (data != null)
            fromReader = absoluteSample(data);
        boolean readerFile = !fromReader.isBlank() && Files.isRegularFile(Path.of(fromReader));
        String fileName = zone.getName() == null ? "" : zone.getName().strip();
        if (!fileName.isBlank() && !fileName.toLowerCase(Locale.ROOT).endsWith(".wav"))
            fileName = fileName + ".wav";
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
        layer.volume = clamp(zone.getGain(), -60, 12);
        layer.pan = clamp(zone.getPanning() * 100.0, -100, 100);
        layer.pitch = clamp(zone.getTuning(), -36, 36);
        layer.velLow = clampInt(zone.getVelocityLow(), 1, 127);
        layer.velHigh = clampInt(zone.getVelocityHigh(), layer.velLow, 127);
        if (writeEnvelope)
            applyEnvelope(layer, zone.getAmplitudeEnvelopeModulator());
        applyTrim(kit, layer, zone);
        return layer;
    }

    private static void applyPad(KitModel kit, KitModel.Pad pad, PadSound sound)
    {
        pad.noteFromSource = true;
        kit.readNotes++;
        boolean roundRobin = sound.logic == PlayLogic.ROUND_ROBIN;
        boolean random = sound.logic == PlayLogic.RANDOM;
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
        else if (sound.velocity)
        {
            pad.playMode = 3;
            pad.playModeFromSource = true;
            kit.readPlayModes++;
        }
        if (roundRobin && sound.velocity)
            kit.notes.add("Pad " + (pad.index + 1) + ": round-robin and velocity together. Played as cycle.");
        pad.volume = 0;
        pad.volumeFromSource = true;
        kit.readGains++;
        KitModel.Layer top = pad.layers.get(0);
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
        for (KitModel.Layer layer : pad.layers)
        {
            if (layer != top && layer.pitch != 0)
                kit.readTunes++;
            if (layer.trimFromSource)
                kit.readTrims++;
            if (layer != top && layer.envelopeFromSource)
                kit.readEnvelopes++;
        }
        pad.gate = sound.gate;
        pad.gateFromSource = sound.gateSet && sound.gate;
        if (pad.gateFromSource)
            kit.readGates++;
        if (sound.mixedGate)
            kit.notes.add("Pad " + (pad.index + 1) + ": one-shot and note-on are mixed. Gate follows the first layer.");
    }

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

    private static boolean modulated(IEnvelopeModulator modulator)
    {
        return modulator != null && modulator.getDepth() != 0;
    }

    private static boolean modulated(ILfoModulator modulator)
    {
        return modulator != null && modulator.getDepth() != 0;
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
        if (start <= 0 && stop <= 0)
            return;
        try
        {
            ISampleData data = zone.getSampleData().orElse(null);
            IAudioMetadata metadata = data == null ? null : data.getAudioMetadata();
            int frames = metadata == null ? 0 : metadata.getNumberOfSamples();
            if (frames <= 0)
                return;
            if (start > 0)
                layer.start = clamp(start / (double) frames, 0, 1);
            if (stop > 0)
                layer.end = clamp((stop + 1) / (double) frames, layer.start, 1);
            layer.trimFromSource = layer.start > 0.0001 || layer.end < 0.9999;
        }
        catch (IOException | RuntimeException ex)
        {
            kit.notes.add("Could not read the sample start and end (" + message(ex) + "): " + layer.path);
        }
    }

    private DrumMap drumMap(Path file)
    {
        DrumMap drum = new DrumMap();
        try
        {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Element root = factory.newDocumentBuilder().parse(file.toFile()).getDocumentElement();
            Element program = child(root, MPCKeygroupTag.ROOT_PROGRAM);
            if (program == null)
            {
                drum.error = "ConvertWithMoss returned no program.";
                return drum;
            }
            drum.type = program.getAttribute(MPCKeygroupTag.PROGRAM_TYPE);
            drum.drum = MPCKeygroupTag.TYPE_DRUM.equals(drum.type);
            if (!drum.drum)
                return drum;
            Element map = child(program, MPCKeygroupTag.PROGRAM_PAD_NOTE_MAP);
            if (map == null)
            {
                drum.error = "ConvertWithMoss found no pad notes.";
                return drum;
            }
            NodeList pads = map.getElementsByTagName(MPCKeygroupTag.PAD_NOTE_MAP_PAD_NOTE);
            for (int i = 0; i < pads.getLength(); i++)
            {
                if (!(pads.item(i) instanceof Element pad))
                    continue;
                int number = integer(pad.getAttribute(MPCKeygroupTag.PAD_NOTE_NUMBER), -1);
                int note = integer(text(child(pad, MPCKeygroupTag.PAD_NOTE_NOTE)), -1);
                if (number < 1 || number > 128 || note < 0 || note > 127)
                    continue;
                Integer previous = drum.padByNote.put(note, number - 1);
                if (previous != null && previous != number - 1)
                    drum.sharedNotes.add(note);
            }
        }
        catch (RuntimeException | IOException | org.xml.sax.SAXException | javax.xml.parsers.ParserConfigurationException ex)
        {
            drum.error = "ConvertWithMoss could not read this XPM (" + message(ex) + ").";
        }
        return drum;
    }

    private static Element child(Element parent, String name)
    {
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++)
        {
            Node node = nodes.item(i);
            if (node instanceof Element element && name.equals(element.getTagName()))
                return element;
        }
        return null;
    }

    private static String text(Element element)
    {
        return element == null || element.getTextContent() == null ? "" : element.getTextContent().trim();
    }

    private static int integer(String text, int fallback)
    {
        try
        {
            return Integer.parseInt(text.trim());
        }
        catch (RuntimeException ex)
        {
            return fallback;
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

    private static final class PadSound
    {
        PlayLogic logic = PlayLogic.ALWAYS;
        boolean gate;
        boolean gateSet;
        boolean mixedGate;
        boolean velocity;
        Integer low;
        Integer high;

        void observe(ISampleZone zone, KitModel.Layer layer)
        {
            if (zone.getPlayLogic() == PlayLogic.ROUND_ROBIN)
                logic = PlayLogic.ROUND_ROBIN;
            else if (logic != PlayLogic.ROUND_ROBIN && zone.getPlayLogic() == PlayLogic.RANDOM)
                logic = PlayLogic.RANDOM;
            if (low != null && (layer.velLow != low || layer.velHigh != high))
                velocity = true;
            low = layer.velLow;
            high = layer.velHigh;
            boolean sampleGate = !zone.isOneShot();
            if (!gateSet)
            {
                gate = sampleGate;
                gateSet = true;
            }
            else if (gate != sampleGate)
                mixedGate = true;
        }
    }

    private static final class DrumMap
    {
        boolean drum;
        String type = "";
        String error;
        final Map<Integer, Integer> padByNote = new HashMap<>();
        final java.util.Set<Integer> sharedNotes = new java.util.HashSet<>();
    }
}
