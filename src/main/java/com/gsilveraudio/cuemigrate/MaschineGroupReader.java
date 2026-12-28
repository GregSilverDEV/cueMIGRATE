// Projection and path resolution ported from NITools:
// src/formats/maschine.py (parse_maschine, project, sample_references)
// src/formats/sample_paths.py (reference_root, resolve_sample_path)
// Original: NITools, https://github.com/joanroig/nitools
// Copyright (C) Moai Beats (Joan Roig). Java port Copyright (C) 2026 Greg Silver, GSILVER Audio.
// SPDX-License-Identifier: GPL-3.0-only
// Upstream commit c4a88f81a5d31d1826bd67d2bab0464cfc236b62
//
// Zone parameters stay undecoded, matching format_details.zone_parameters = not_decoded.
// MIDI, gain, pan, tune, envelope, choke, reverse, trim and play mode are not invented.

package com.gsilveraudio.cuemigrate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class MaschineGroupReader
{
    private final SamplePathResolver samples = new SamplePathResolver();

    KitModel read(Path file) throws IOException
    {
        try
        {
            Project project = parse(Files.readAllBytes(file));
            return map(file, project);
        }
        catch (NiFormatException | RuntimeException ex)
        {
            KitModel failed = new KitModel(strip(file.getFileName().toString()), file.toString());
            failed.notes.add("Read error: " + (ex.getMessage() == null ? ex.toString() : ex.getMessage()));
            return failed;
        }
    }

    private KitModel map(Path file, Project project)
    {
        String name = project.group.isBlank() ? strip(file.getFileName().toString()) : project.group.strip();
        KitModel kit = new KitModel(name, file.toString());
        Path root = referenceRoot(file);
        int instruments = 0;
        int sampleRefs = 0;
        int[] resolvedBy = new int[4];
        int identicalCopies = 0;
        boolean stacked = false;
        List<String> layerLimit = new ArrayList<>();
        kit.limitation = "MIDI, level, pan, tune, envelope, choke, reverse, and trim "
            + "are not read. Play mode and velocity are not read either. These values stay at the cueDRUM defaults. The note is the pad default.";
        if (!project.expansion.isBlank())
            kit.notes.add("Expansion: " + project.expansion);

        for (Sound sound : project.sounds)
        {
            int index = sound.pad - 1;
            if (index < 0 || index >= CueKitWriter.PADS)
            {
                kit.droppedOther += Math.max(1, sound.refs.size());
                kit.zones += sound.refs.size();
                kit.omit("Pad " + sound.pad + " is outside 1–128 and was left out.");
                continue;
            }
            if (sound.refs.isEmpty())
            {
                if (sound.module != null)
                {
                    instruments++;
                    String cause = "PluginHost".equals(sound.module) ? "PluginHost" : "Synthesizer " + sound.module;
                    kit.omit("Pad " + sound.pad + ": " + cause + ", no sample reference. Pad left out.");
                }
                continue;
            }
            sampleRefs += sound.refs.size();
            kit.cells++;
            KitModel.Pad pad = new KitModel.Pad(index, Math.floorMod(36 + index, CueKitWriter.PADS));
            int resolvedOnPad = 0;
            int droppedOnPad = 0;
            for (SampleRef ref : sound.refs)
            {
                kit.zones++;
                if (ref.path == null || ref.path.isBlank())
                {
                    kit.unresolved++;
                    kit.omit("Pad " + sound.pad + ": empty sample reference. Sample left out.");
                    continue;
                }
                SamplePathResolver.Result located = samples.locate(ref.path, root, file.getParent());
                if (located.ambiguous())
                {
                    kit.unresolved++;
                    kit.omit("Pad " + sound.pad + ": File name " + located.fileName()
                        + " appears " + located.matches() + " times and the files differ. Not assigned.");
                    continue;
                }
                if (located.path() == null)
                {
                    kit.unresolved++;
                    String extension = extensionOf(ref.path);
                    if (!extension.isBlank() && !supported(extension))
                        kit.unsupportedUnresolved++;
                    kit.omit("Pad " + sound.pad + ": no single match in the library for "
                        + located.fileName() + ". Sample left out.");
                    continue;
                }
                switch (located.strategy())
                {
                    case "reconstructed" -> resolvedBy[0]++;
                    case "kit" -> resolvedBy[1]++;
                    case "filename" -> resolvedBy[2]++;
                    default -> resolvedBy[3]++;
                }
                if (located.identicalCopy())
                    identicalCopies++;
                resolvedOnPad++;
                if (pad.layers.size() >= KitModel.MAX_LAYERS_PER_PAD)
                {
                    kit.droppedForLimit++;
                    droppedOnPad++;
                    continue;
                }
                KitModel.Layer layer = new KitModel.Layer();
                layer.path = located.path().toString();
                layer.extension = extensionOf(layer.path);
                if (!layer.extension.isBlank() && !supported(layer.extension))
                {
                    kit.unsupportedExported++;
                    kit.notes.add("Sample format ." + layer.extension + " is not supported by cueDRUM: " + layer.path);
                }
                pad.layers.add(layer);
                kit.placedLayers++;
            }
            if (droppedOnPad > 0)
            {
                layerLimit.add("Pad " + sound.pad + " " + resolvedOnPad + " zones, " + droppedOnPad + " left out");
                kit.omit("Pad " + sound.pad + ": " + resolvedOnPad + " zones, " + droppedOnPad
                    + " left out above the limit of " + KitModel.MAX_LAYERS_PER_PAD + ".");
            }
            if (pad.layers.size() > 1)
                stacked = true;
            if (!pad.layers.isEmpty())
                kit.pads.add(pad);
        }
        if (sampleRefs == 0 && instruments > 0)
        {
            kit.unsupportedInstrument = true;
            kit.notes.add("Not convertible: synthesizer or PluginHost instruments only, no sample reference. "
                + "No plugin hosting and no audio rendering.");
        }
        if (!layerLimit.isEmpty())
            kit.notes.add("Layer limit: " + String.join("; ", layerLimit) + ".");
        if (resolvedBy[0] > 0)
            kit.notes.add(resolvedBy[0] + " sample paths assigned from the reconstructed folder path.");
        if (resolvedBy[1] > 0)
            kit.notes.add(resolvedBy[1] + " sample paths assigned from the group folder.");
        if (resolvedBy[2] > 0)
            kit.notes.add(resolvedBy[2] + " sample paths assigned by exact file name in the library.");
        if (identicalCopies > 0)
            kit.notes.add(identicalCopies + " sample paths assigned from identical copies.");
        if (stacked)
            kit.notes.add("Several zones on one pad are stacked. This reader does not supply velocity or round-robin.");
        if (kit.placedLayers == 0 && !kit.unsupportedInstrument)
            kit.notes.add("No sample reference could be resolved to a file. No kit was written.");
        return kit;
    }

    private static Project parse(byte[] file) throws NiFormatException
    {
        MaschineArchive archive = new MaschineArchive(NiContainer.maschineArchive(file));
        PortableArchive.Node root = archive.obj("Group");
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) root.value;
        Object content = unbox(data.get("content"));
        String expansion = "";
        if (content instanceof Object[] values && values.length > 0 && values[0] instanceof String text)
            expansion = text;
        Object soundsValue = ((PortableArchive.Node) data.get("sounds")).value;
        List<?> sounds = (List<?>) soundsValue;
        List<Sound> parsed = new ArrayList<>();
        int pad = 1;
        for (Object sharedObject : sounds)
        {
            PortableArchive.Node shared = (PortableArchive.Node) sharedObject;
            Object mixing = unbox(shared.value);
            @SuppressWarnings("unchecked")
            Map<String, Object> layer = (Map<String, Object>) mixing;
            String name = String.valueOf(unbox(layer.get("name")));
            Object chain = unbox(layer.get("chain"));
            List<?> slots = chain instanceof List<?> list ? list : List.of();
            PortableArchive.Node module = slots.isEmpty() ? null : moduleOf(slots.get(0));
            List<SampleRef> refs = new ArrayList<>();
            String moduleName = null;
            if (module != null && ("Sampler".equals(module.type) || "AudioModule".equals(module.type)))
                refs = references(module);
            else if (module != null)
                moduleName = module.type;
            if (module != null && refs.isEmpty())
                moduleName = module.type;
            parsed.add(new Sound(pad, "null".equals(name) ? "" : name, refs, moduleName));
            pad++;
        }
        String group = String.valueOf(unbox(unbox(data.get("group")) instanceof Map<?, ?> map ? map.get("name") : ""));
        if ("null".equals(group))
            group = "";
        return new Project(group, expansion, parsed);
    }

    private static PortableArchive.Node moduleOf(Object sharedSlot)
    {
        PortableArchive.Node slot = (PortableArchive.Node) ((PortableArchive.Node) sharedSlot).value;
        PortableArchive.Node sharedModule = (PortableArchive.Node) slot.value;
        return (PortableArchive.Node) sharedModule.value;
    }

    private static List<SampleRef> references(PortableArchive.Node module)
    {
        PortableArchive.Node locations = (PortableArchive.Node) module.value;
        List<PortableArchive.Node> locationNodes = new ArrayList<>();
        if ("FileLocation".equals(locations.type))
            locationNodes.add(locations);
        else
        {
            for (Object shared : (List<?>) locations.value)
            {
                PortableArchive.Node zone = (PortableArchive.Node) ((PortableArchive.Node) shared).value;
                locationNodes.add((PortableArchive.Node) zone.value);
            }
        }
        List<SampleRef> refs = new ArrayList<>();
        for (PortableArchive.Node location : locationNodes)
        {
            Object[] value = (Object[]) location.value;
            long kind = (Long) value[0];
            String path = (String) value[1];
            String libraryRoot = "";
            String library = "";
            if (value[2] instanceof PortableArchive.Node alias && alias.value instanceof Object[] names)
            {
                libraryRoot = names[0] instanceof String text ? text : "";
                library = names.length > 1 && names[1] instanceof String text ? text : "";
            }
            refs.add(new SampleRef(path, (int) kind, libraryRoot, library));
        }
        return refs;
    }

    private static Object unbox(Object node)
    {
        while (node instanceof PortableArchive.Node current)
            node = current.value;
        return node;
    }

    /** Library root used by NITools: the nearest parent that contains Samples. */
    private static Path referenceRoot(Path source)
    {
        Path cursor = source.toAbsolutePath().getParent();
        while (cursor != null)
        {
            if (Files.isDirectory(cursor.resolve("Samples")))
                return cursor;
            cursor = cursor.getParent();
        }
        Path parent = source.toAbsolutePath().getParent();
        return parent == null ? source.toAbsolutePath() : parent;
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

    private record Project(String group, String expansion, List<Sound> sounds)
    {
    }

    private record Sound(int pad, String name, List<SampleRef> refs, String module)
    {
    }

    private record SampleRef(String path, int kind, String libraryRoot, String library)
    {
    }
}
