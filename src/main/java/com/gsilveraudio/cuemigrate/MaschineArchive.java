// Ported from NITools src/formats/maschine_schema.py.
// Field order and version branches are unchanged. Unknown schemas fail closed.
// Effects are consumed so the stream stays aligned. Their DSP is not implemented.
// The projection stops after the Group name, as in the original reader.
// Original: NITools, https://github.com/joanroig/nitools
// Copyright (C) Moai Beats (Joan Roig). Java port Copyright (C) 2026 Greg Silver, GSILVER Audio.
// SPDX-License-Identifier: GPL-3.0-only
// Upstream commit c4a88f81a5d31d1826bd67d2bab0464cfc236b62

package com.gsilveraudio.cuemigrate;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class MaschineArchive extends PortableArchive
{
    private static final Map<String, String[]> SIMPLE = new HashMap<>();
    private static final Map<String, int[]> VERSIONS = new HashMap<>();
    private static final Map<String, String[]> PARAMETERS = new HashMap<>();

    static
    {
        simple("AudioInputModule", "Module", "Float");
        simple("EQ", prefixed("Module", "Float", 11));
        simple("Chorus", prefixed("Module", "Float", 3));
        simple("TransientDesigner", join(prefixed("Module", "Float", 3), "Bool"));
        simple("Metaverb", prefixed("Module", "Float", 5));
        simple("Maximizer", "Module", "Float", "Float", "Bool", "SideChainFilter");
        simple("Saturator", join(new String[] {"Module", "Enum"}, repeat("Float", 11), "Bool", "Bool"));
        simple("Filter", join(new String[] {"Module", "Enum"}, repeat("Float", 3), "Enum", repeat("Float", 6), "SideChainFilter"));
        simple("GrainDelay", join(prefixed("Module", "Float", 3), "Bool", repeat("Float", 5)));
        simple("Reverb", join(new String[] {"Module", "Enum"}, repeat("Float", 6), "Bool"));
        simple("SideChainFilter", "SideChainInput", "Float", "Float", "Float", "Bool");
        simple("Iceverb", prefixed("Module", "Float", 4));
        simple("Reflex", prefixed("Module", "Float", 4));
        simple("FM", prefixed("Module", "Float", 4));
        simple("LoFi", prefixed("Module", "Float", 5));
        simple("FreqShifter", join(prefixed("Module", "Float", 4), "Bool", "Float"));
        simple("CabinetEmulation", "Module", "Enum", "Enum", "Float", "Float");
        simple("Gate", join(prefixed("Module", "Float", 5), "SideChainFilter"));
        simple("Phaser", join(new String[] {"Module", "Float", "Float", "Enum"}, repeat("Float", 4), "Bool", "Float"));
        simple("PolySynth", new String[] {
            "Module", "Float", "Float", "Bool", "Bool", "Bool", "Int", "Bool", "Bool", "Float", "Bool", "Int",
            "Float", "Bool", "Bool", "Bool", "Float", "Bool", "Bool", "Float", "Float", "Float", "Float", "Float",
            "Float", "Float", "Float", "Bool", "Float", "Float", "Float", "Float", "Enum", "Float", "Bool", "Bool",
            "Bool", "Float", "Float", "Bool", "Bool", "Bool", "Bool", "Bool", "Float", "Float", "Float", "Float",
            "Float", "Bool", "Bool", "Bool", "Bool", "Enum", "Float", "Float", "Float", "Int", "Enum", "Enum"
        });
        simple("Cymbal", join(new String[] {"Module", "Enum"}, repeat("Float", 7), "Enum", repeat("Float", 4)));
        simple("GrainStretch", "Module", "Bool", "Float", "Enum", "Float", "Bool", "Float", "Float");
        simple("Resochord", join(new String[] {"Module", "Enum", "Enum", "Enum", "Float", "Int"}, repeat("Float", 4)));

        versions("Group", 1, 2, 4, 9, 13, 14, 15, 16, 18, 19, 20, 22, 23);
        versions("Sound", 0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
        versions("Parameter", 0, 1);
        versions("MixingLayer", 0, 1);
        versions("Track", 0, 1);
        versions("Sampler", 0, 1, 2);
        versions("Zone", 0, 1, 2);
        versions("Take", 0, 1, 2);
        versions("AudioModule", 0, 1, 2, 3, 4, 5, 6, 7);
        versions("EventInput", 0, 1, 2);
        versions("AudioInput", 0, 1, 2);
        versions("AudioOutput", 0, 1, 2);
        versions("EventOutput", 0, 1, 2);
        versions("SideChainInput", 0, 1, 2);
        versions("AudioInputValue", 0, 1, 2, 3);
        versions("AudioOutputValue", 0, 1, 2, 3);
        versions("EventOutputValue", 0, 1, 2, 3);
        versions("SideChainInputValue", 0, 1, 2);
        versions("TimedEvents", 0, 1, 2, 3);
        versions("AudioEvent", 0, 1);
        versions("PluginHost", 0, 1);
        versions("PluginParameter", 0, 1);
        versions("BassSynth", 0, 1);
        versions("Kick", 0, 1, 2);
        versions("Hihat", 0, 1, 2);
        versions("Snare", 0, 1);
        versions("Tom", 0, 1);
        versions("Perc", 0, 1);
        versions("Flanger", 0, 1);
        versions("MullhollandDrive", 0, 1);
        versions("Compressor", 0, 1);
        versions("Limiter", 0, 1);
        versions("PlateReverb", 0, 1);

        for (String[] pair : new String[][] {
            {"UInt", "_K"}, {"Bool", "_N"}, {"Float", "M"}, {"String", "S"}, {"Int", "H"}, {"Double", "N"}
        })
        {
            for (String layer : new String[] {"", "Value", "Numeric"})
                PARAMETERS.put(layer + pair[0], new String[] {pair[0], pair[1], layer});
        }
    }

    MaschineArchive(byte[] data) throws NiFormatException
    {
        super(data);
    }

    @Override
    void validateVersion(String name, int schema) throws NiFormatException
    {
        int[] allowed = name.startsWith("Shared") ? new int[] {0, 1} : VERSIONS.getOrDefault(name, new int[] {0});
        for (int value : allowed)
            if (value == schema)
                return;
        fail("Unsupported " + name + " schema version " + schema);
    }

    @Override
    Object body(String name, int v) throws NiFormatException
    {
        return switch (name)
        {
            case "BassSynth" -> fields("Module", "Float", "Int", "Float", "Float", "Float", "Float", "Float",
                v == 0 ? "Bool" : "Int", "Float");
            case "Kick" -> fields(join(new String[] {"Module", "Enum"}, repeat("Float", 6), "Enum", repeat("Float", 11),
                new String[] {"Enum", "Float", "Float", "Enum", "Float", "Float", "Enum", "Float", "Float"},
                v > 1 ? new String[] {"Bool", "Float", "Float"} : new String[0]));
            case "Hihat" -> fields(join(new String[] {"Module", "Enum"}, repeat("Float", 3), "Bool", repeat("Float", 6),
                "Enum", "Float", v > 1 ? repeat("Float", 5) : new String[0]));
            case "Snare" -> fields(join(new String[] {"Module", "Enum"}, repeat("Float", 5), "Enum", repeat("Float", 4),
                "Enum", repeat("Float", 5), "Bool", repeat("Float", 4)));
            case "Tom" -> fields(join(new String[] {"Module", "Enum"}, repeat("Float", 9), "Enum", repeat("Float", 12)));
            case "Perc" -> fields(join(new String[] {"Module", "Enum"}, repeat("Float", 4), "Enum", repeat("Float", 8),
                new String[] {"Bool", "Enum", "Float"},
                v != 0 ? new String[] {"Float", "Enum", "Enum", "Float", "Float", "Enum", "Float", "Enum"} : new String[0],
                repeat("Float", 4)));
            case "Flanger" -> fields(join("Module", "Float", v != 0 ? new String[] {"Enum"} : new String[0],
                repeat("Float", 5), "Bool", "Float"));
            case "MullhollandDrive" -> fields(join("Module",
                v != 0 ? new String[] {"Enum", "Float", "Float", "Float", "Bool", "Float", "Float"} : new String[0],
                repeat("Float", 5), "Bool", "Float", "Float"));
            case "PluginHost" -> pluginHost(v);
            case "PluginParameters" -> fields("ObjectsPluginPage", "SideChainFilter");
            case "PluginPage" -> pluginPage();
            case "PluginArray" -> pluginArray();
            case "PluginParameter" -> pluginParameter(v);
            case "Track" -> track();
            case "LegacyRouting" -> legacyRouting(v);
            case "Compressor" -> fields(join("Module", v != 0 ? new String[] {"Enum"} : new String[0],
                repeat("Float", 6), "SideChainFilter"));
            case "Limiter" -> fields(join(new String[] {"Module", "Float", "SideChainFilter"},
                v != 0 ? new String[] {"Enum", "Float", "Float"} : new String[0]));
            case "Modulator" -> dynamic();
            case "AudioOutputValue", "AudioInputValue" -> audioOutputValue(v);
            case "ValueAudioOutput", "ValueAudioInput", "ValueEventOutput", "ValueSideChainInput" -> valueAudio(name);
            case "SideChainInputValue" -> sideChain(v);
            case "EventOutputValue" -> eventOutputValue(v);
            case "ParameterEvent" -> obj("Event");
            case "MidiEvent" -> midiEvent();
            case "AudioEvent" -> audioEvent(v);
            case "TimedEvent" -> timedEvent();
            case "Event" -> integer(1);
            case "LengthEvent" -> lengthEvent();
            case "NoteEvent" -> noteEvent();
            case "Sequence" -> sequence();
            case "EventVersion", "EventNode" -> null;
            case "TimedEvents" -> timedEvents(v);
            case "SnapshotsManager" -> fields("ObjectMapSnapshot", "Bool", "Enum", "Enum", "Enum", "UInt", "UInt");
            case "ObjectMapSnapshot" -> objectMapSnapshot();
            case "MapSnapshot" -> mapSnapshot();
            case "MidiAutomator" -> fields("Enum", "UInt");
            case "Sequences" -> body("ObjectsSequence", v);
            case "MacroPage" -> macroPage();
            case "ParameterPage" -> obj("String");
            case "ForwardArray" -> forwardArray();
            case "ForwardParameter" -> forwardParameter();
            case "Chain" -> chain();
            case "QuickBrowse", "SoundInfo2", "PluginChunk", "PluginWindowHandler" -> take((int) integer(4));
            case "Slot" -> slot();
            case "SharedModule" -> dynamic();
            case "Module" -> null;
            case "BeatDelay" -> fields("Module", "Enum", "Enum", "Float", "Float", "Float", "Float", "Float", "Float", "Enum");
            case "PlateReverb" -> plate(v);
            case "QuantizedFloat" -> obj("Float");
            case "Take" -> readTake(v);
            case "AudioModule" -> audioModule(v);
            case "Sampler" -> sampler(v);
            case "AHDSR" -> floats(9);
            case "LFO" -> fields("Enum", "Float", "Float", "Enum", "Float", "Float", "Float", "Float");
            case "Zone" -> zone(v);
            case "FileLocation" -> fileLocation();
            case "AliasPath" -> new Object[] {text(), text()};
            case "Range" -> fields("MaschineParameter", "RangeHelper", "RangeHelper");
            case "RangeHelper" -> rangeHelper();
            case "Group" -> group(v);
            case "Sound" -> sound(v);
            case "MidiMacro" -> ints(130);
            case "MixingLayer" -> mixing(v);
            case "Color" -> new Object[] {integer(), integer(1)};
            case "Sounds" -> body("ObjectsSound", v);
            case "VectorSound" -> vectorSound();
            case "SharedSound" -> pointer("Sound");
            case "ScopedContent" -> pointer("Content");
            case "Content" -> content();
            case "EventInput", "AudioInput", "AudioOutput", "EventOutput", "SideChainInput" -> eventInput(name, v);
            case "Parameter" -> v != 0 ? text() : null;
            case "MaschineParameter" -> null;
            case "Enum" -> obj("UInt");
            default -> family(name, v);
        };
    }

    private Object pluginHost(int v) throws NiFormatException
    {
        skip("Module", "Bool", "Bool", "Bool", "Bool");
        String identity = text();
        String preset = text();
        Node chunk = obj("PluginChunk");
        if (v != 0)
            integer(4);
        obj("PluginParameters");
        obj("PluginWindowHandler");
        return new Object[] {identity, preset, chunk};
    }

    private Object pluginPage() throws NiFormatException
    {
        obj("ParameterPage");
        return obj("PluginArray");
    }

    private List<Object> pluginArray() throws NiFormatException
    {
        int count = (int) integer();
        if (count < 0 || count > 8)
            fail("Invalid collection or object schema");
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < count; i++)
            values.add(obj("SharedPluginParameter"));
        return values;
    }

    private Object pluginParameter(int v) throws NiFormatException
    {
        obj("Float");
        long index = integer(4);
        String label = text();
        if (v != 0)
            integer(1);
        return new Object[] {index, label, text()};
    }

    private Node track() throws NiFormatException
    {
        skip("AudioOutput", "Bool", "Float", "Float", "Bool", "AudioOutput", "Float", "Enum",
            "AudioOutput", "Float", "Enum", "Color");
        return obj("MixingLayer");
    }

    private Object legacyRouting(int v) throws NiFormatException
    {
        skip("AudioOutput", "Bool", "Float", "Float", "Bool", "AudioOutput", "Float");
        obj(v != 0 ? "Enum" : "Bool");
        obj("AudioOutput");
        obj("Float");
        obj(v != 0 ? "Enum" : "Bool");
        obj("Color");
        return null;
    }

    private Object[] audioOutputValue(int v) throws NiFormatException
    {
        long kind = integer(4);
        long index = integer();
        if (v < 2)
        {
            pointer("Group");
            pointer("Sound");
            pointer("Slot");
            integer();
        }
        else if (v == 2)
            skip("WeakGroup", "WeakSound", "WeakSlot");
        else
        {
            pointer("Sound");
            pointer("Slot");
        }
        return new Object[] {kind, index};
    }

    private Node valueAudio(String name) throws NiFormatException
    {
        obj("Parameter");
        return obj(name.substring(5) + "Value");
    }

    private long sideChain(int v) throws NiFormatException
    {
        long kind = integer(4);
        if (v == 1)
            skip("WeakGroup", "WeakSound");
        else
        {
            pointer("Group");
            pointer("Sound");
        }
        return kind;
    }

    private Object[] eventOutputValue(int v) throws NiFormatException
    {
        long kind = integer(4);
        String label = text();
        if (v < 2)
            pointer("Group");
        if (v == 2)
            skip("WeakSound", "WeakSlot");
        else
        {
            pointer("Sound");
            pointer("Slot");
        }
        return new Object[] {kind, label};
    }

    private Object[] midiEvent() throws NiFormatException
    {
        obj("Event");
        return new Object[] {integer(4), integer(), integer()};
    }

    private Node audioEvent(int v) throws NiFormatException
    {
        obj("LengthEvent");
        return v != 0 ? pointer("Take") : null;
    }

    private Object[] timedEvent() throws NiFormatException
    {
        return new Object[] {integer(), pointer("Event")};
    }

    private long lengthEvent() throws NiFormatException
    {
        obj("Event");
        return integer();
    }

    private Object[] noteEvent() throws NiFormatException
    {
        obj("LengthEvent");
        return new Object[] {integer(), integer()};
    }

    private Node sequence() throws NiFormatException
    {
        Node events = obj("TimedEvents");
        pointer("Event");
        return events;
    }

    private Object timedEvents(int v) throws NiFormatException
    {
        int count = count();
        if (v >= 2)
            obj("EventVersion");
        for (int i = 0; i < count; i++)
        {
            obj("TimedEvent");
            obj("EventNode");
        }
        obj("EventNode");
        if (pointer("EventNode") != null)
            fail("Unsupported nonempty event ordering tree");
        return null;
    }

    private Object objectMapSnapshot() throws NiFormatException
    {
        Object value = obj("MapSnapshot");
        pointer("Snapshot");
        return value;
    }

    private List<Object> mapSnapshot() throws NiFormatException
    {
        long count = integer();
        integer();
        if (count != 0)
            fail("Unsupported nonempty snapshot map");
        return List.of();
    }

    private Node macroPage() throws NiFormatException
    {
        obj("ParameterPage");
        return obj("ForwardArray");
    }

    private List<Object> forwardArray() throws NiFormatException
    {
        int count = (int) integer();
        if (count < 0 || count > 8)
            fail("Invalid collection or object schema");
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < count; i++)
            values.add(obj("SharedForwardParameter"));
        return values;
    }

    private Object[] forwardParameter() throws NiFormatException
    {
        obj("MaschineParameter");
        Node ref = dynamic();
        return new Object[] {ref, text(), text()};
    }

    private Node chain() throws NiFormatException
    {
        Node slots = obj("ObjectsSlot");
        for (Object ignored : asList(slots.value))
            obj("QuickBrowse");
        return slots;
    }

    private Node slot() throws NiFormatException
    {
        obj("Bool");
        Node module = obj("SharedModule");
        obj("ScopedSoundInfo2");
        return module;
    }

    private Object plate(int v) throws NiFormatException
    {
        obj("Module");
        for (int i = 0; i < 5; i++)
            obj("Float");
        if (v != 0)
        {
            obj("Enum");
            for (int i = 0; i < 17; i++)
                obj("Float");
        }
        return null;
    }

    private Node readTake(int v) throws NiFormatException
    {
        Node location = obj("FileLocation");
        obj("QuantizedFloat");
        if (v != 0)
            skip("Range", "Range", "UInt", "UInt", "Double");
        if (v > 1)
            obj("QuickBrowse");
        return location;
    }

    private Object audioModule(int v) throws NiFormatException
    {
        obj("Module");
        Object locations;
        if (v >= 4)
            locations = obj("ObjectsTake");
        else
        {
            obj(v < 2 ? "Float" : "QuantizedFloat");
            locations = obj("FileLocation");
        }
        if (v != 0)
        {
            obj("Enum");
            obj("Float");
        }
        if (v > 2)
        {
            obj("Float");
            obj("Float");
        }
        if (v >= 5)
            obj("Enum");
        return locations;
    }

    private Node sampler(int v) throws NiFormatException
    {
        obj("Module");
        Node zones = obj("ObjectsZone");
        if (v != 0)
            obj("Enum");
        if (v > 1)
            obj("ObjectsTake");
        skip("Enum", "Float", "Float", "Enum", "Enum", "Bool");
        for (int i = 0; i < 6; i++)
            obj("Float");
        obj("Enum");
        for (int i = 0; i < 13; i++)
            obj("Float");
        skip("AHDSR", "AHDSR", "LFO");
        return zones;
    }

    private Node zone(int v) throws NiFormatException
    {
        Node location = obj("FileLocation");
        skip("Range", "Range", "Bool", "UInt", "UInt", "UInt", "UInt", "Range", "Range",
            "Float", "Float", "Float", "UInt", "Double", "Range");
        if (v != 0)
            obj("UInt");
        obj(v > 1 ? "QuickBrowse" : "ScopedQuickBrowse");
        return location;
    }

    private Object[] fileLocation() throws NiFormatException
    {
        long kind = integer(4);
        String path = text();
        return new Object[] {kind, path, kind != 0 ? obj("AliasPath") : null};
    }

    private List<Long> rangeHelper() throws NiFormatException
    {
        obj("NumericUInt");
        obj("MaschineParameter");
        List<Long> values = new ArrayList<>();
        for (int i = 0; i < 4; i++)
            values.add(integer());
        return values;
    }

    private Map<String, Object> group(int v) throws NiFormatException
    {
        Node content = obj("ScopedContent");
        obj("EventInput");
        if (v < 19)
            obj("Bool");
        obj("Enum");
        obj("UInt");
        if (v > 4)
            obj("Bool");
        if (v < 13)
            body("LegacyRouting", v);
        skip("Bool", "Bool", "Bool");
        if (v == 10 || v == 11)
            obj("Bool");
        obj("UInt");
        if (v < 13)
            obj("UInt");
        obj("UInt");
        if (v >= 4)
            obj("Enum");
        else if (v == 3)
            obj("UInt");
        Node sounds = obj("Sounds");
        groupProjection = true;
        Node group = obj(v < 13 ? "MixingLayer" : "Track");
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("content", content);
        value.put("sounds", sounds);
        value.put("group", group);
        return value;
    }

    private Node sound(int v) throws NiFormatException
    {
        obj("ScopedContent");
        obj("EventInput");
        obj(v >= 6 ? "EventInput" : "Bool");
        obj("Enum");
        if (v > 3)
            obj("Bool");
        skip("AudioInput", "Float", "AudioOutput", "Bool", "Float", "Float", "Bool", "Bool", "AudioOutput", "Float");
        obj(v != 0 ? "Enum" : "Bool");
        obj("AudioOutput");
        obj("Float");
        obj(v != 0 ? "Enum" : "Bool");
        skip("EventOutput", "Enum", "Int", "UInt", "Enum", "Enum", "Enum", "Enum", "Color", "UInt", "UInt", "Double");
        if (v > 6)
            obj("UInt");
        obj("Bool");
        if (v > 7)
            obj("MidiMacro");
        Node mixing = obj("MixingLayer");
        obj("Sequences");
        obj("ScopedSoundInfo2");
        return mixing;
    }

    private Map<String, Object> mixing(int v) throws NiFormatException
    {
        obj("UInt");
        obj("UInt");
        Node name = obj("String");
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("name", name);
        if (groupProjection)
        {
            value.put("chain", null);
            return value;
        }
        skip("Float", "Enum", "Bool", "Bool");
        value.put("chain", obj("Chain"));
        skip("ObjectsModulator", "ObjectsMacroPage", "ObjectsMidiAutomator");
        if (v != 0)
            obj("SnapshotsManager");
        return value;
    }

    private List<Node> vectorSound() throws NiFormatException
    {
        long count = integer();
        integer();
        if (count != 16)
            fail("Expected 16 Sounds, found " + count);
        List<Node> sounds = new ArrayList<>();
        for (int i = 0; i < 16; i++)
            sounds.add(obj("SharedSound"));
        return sounds;
    }

    private Object content() throws NiFormatException
    {
        if (integer(1) == 0)
            return null;
        return new Object[] {text(), text(), text(), integer(4)};
    }

    private Node eventInput(String name, int v) throws NiFormatException
    {
        boolean omit = v >= 2 ? integer(1) != 0 : v >= 1;
        if (!omit)
            obj("EventInput".equals(name) ? "ValueString" : "Value" + name);
        return obj("MaschineParameter");
    }

    private Object family(String name, int v) throws NiFormatException
    {
        String[] parameter = PARAMETERS.get(name);
        if (parameter != null)
            return typed(parameter[0], parameter[1], parameter[2]);
        String[] simple = SIMPLE.get(name);
        if (simple != null)
            return fields(simple);
        if (name.startsWith("Weak"))
            return obj("Shared" + name.substring(4));
        if (name.endsWith("ModulationEvent"))
        {
            String kind = name.substring(0, name.length() - 15);
            obj("ParameterEvent");
            pointer(kind);
            if ("Float".equals(kind) || "Double".equals(kind))
                return take("Float".equals(kind) ? 4 : 8);
            return integer();
        }
        if (name.startsWith("Scoped") && !"ScopedContent".equals(name))
            return pointer(name.substring(6));
        if (name.startsWith("Objects"))
        {
            String item = name.substring(7);
            Node values = obj("Vector" + item);
            pointer(item);
            obj("Set" + item);
            return values.value;
        }
        if (name.startsWith("Vector"))
        {
            String item = name.substring(6);
            long count = integer();
            integer();
            if (count < 0 || count >= 100_000)
                fail("Invalid collection or object schema");
            List<Node> values = new ArrayList<>();
            for (int i = 0; i < count; i++)
                values.add(obj("Shared" + item));
            return values;
        }
        if (name.startsWith("Set"))
        {
            String item = name.substring(3);
            long count = integer();
            integer();
            if (count < 0 || count >= 100_000)
                fail("Invalid collection or object schema");
            List<Node> values = new ArrayList<>();
            for (int i = 0; i < count; i++)
                values.add(pointer(item));
            return values;
        }
        if (name.startsWith("Shared"))
            return pointer(name.substring(6));
        throw new NiFormatException("Unsupported object schema " + name + " version " + v
            + " at archive offset 0x" + Integer.toHexString(pos));
    }

    private Object typed(String suffix, String kind, String layer) throws NiFormatException
    {
        if ("Value".equals(layer))
        {
            obj("Parameter");
            if ("M".equals(kind))
                return little(4);
            if ("N".equals(kind))
                return little(8);
            if ("S".equals(kind))
                return text();
            return integer("_N".equals(kind) ? 1 : 8);
        }
        if ("Numeric".equals(layer))
            return obj("Value" + suffix);
        Object value = obj(("S".equals(kind) ? "Value" : "Numeric") + suffix);
        obj("MaschineParameter");
        if ("M".equals(kind) || "N".equals(kind))
        {
            take("M".equals(kind) ? 8 : 16);
            integer(1);
            take("M".equals(kind) ? 4 : 8);
        }
        else if (!"S".equals(kind))
        {
            int width = "_N".equals(kind) ? 1 : 8;
            for (int i = 0; i < 4; i++)
                integer(width);
        }
        return value;
    }

    private double little(int size) throws NiFormatException
    {
        ByteBuffer buffer = ByteBuffer.wrap(take(size)).order(ByteOrder.LITTLE_ENDIAN);
        return size == 4 ? buffer.getFloat() : buffer.getDouble();
    }

    private List<Object> floats(int count) throws NiFormatException
    {
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < count; i++)
            values.add(obj("Float"));
        return values;
    }

    private List<Object> ints(int count) throws NiFormatException
    {
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < count; i++)
            values.add(obj("Int"));
        return values;
    }

    private List<Object> fields(String... names) throws NiFormatException
    {
        List<Object> values = new ArrayList<>();
        for (String name : names)
            values.add(obj(name));
        return values;
    }

    private void skip(String... names) throws NiFormatException
    {
        for (String name : names)
            obj(name);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object value)
    {
        return (List<Object>) value;
    }

    private static void simple(String name, String... fields)
    {
        SIMPLE.put(name, fields);
    }

    private static void versions(String name, int... allowed)
    {
        VERSIONS.put(name, allowed);
    }

    private static String[] prefixed(String first, String repeated, int times)
    {
        return join(first, repeat(repeated, times));
    }

    private static String[] repeat(String name, int times)
    {
        String[] values = new String[times];
        java.util.Arrays.fill(values, name);
        return values;
    }

    private static String[] join(Object... parts)
    {
        List<String> values = new ArrayList<>();
        for (Object part : parts)
        {
            if (part instanceof String text)
                values.add(text);
            else if (part instanceof String[] array)
            {
                for (String text : array)
                    values.add(text);
            }
        }
        return values.toArray(String[]::new);
    }
}
