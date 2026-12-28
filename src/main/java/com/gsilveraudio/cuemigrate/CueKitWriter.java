// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Writes a cueDRUM kit preset, schema state version 9. */
final class CueKitWriter
{
    static final int PADS = 128;
    static final int MAX_BYTES = 2_000_000;

    private static final String[] KEYS = {
        "vol", "pan", "pitch", "attack", "decay", "sustain", "release", "gate",
        "filter", "cutoff", "resonance", "drive", "drive_mix", "comp", "threshold", "ratio",
        "comp_atk", "comp_rel", "makeup", "eq", "low_freq", "low_gain", "mid_freq", "mid_gain",
        "mid_q", "high_freq", "high_gain", "note", "output", "mid2_freq", "mid2_gain", "mid2_q",
        "transient", "transient_attack", "transient_sustain", "transient_gain", "soft_clip",
        "distortion", "room", "room_size", "room_mix", "filter_poles"
    };

    private static final int[] PASTEL = {
        0x8eb3df, 0x9ad6e0, 0x93d5be, 0xb4d7a0, 0xd9e29a, 0xf2d58f, 0xedb686, 0xf39f92,
        0xed9fb6, 0xe5aacd, 0xcfaae4, 0xb6a9ed, 0xa1aee8, 0x92c5bb, 0xdab49a, 0xa9bccf
    };

    private CueKitWriter()
    {
    }

    static void write(Path destination, KitModel kit) throws IOException
    {
        Map<Integer, KitModel.Pad> byIndex = new TreeMap<>();
        for (KitModel.Pad pad : kit.pads)
            byIndex.put(pad.index, pad);

        StringBuilder xml = new StringBuilder(900_000);
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n\n");
        xml.append("<cueDRUMPreset kind=\"Kit\">\n  <DRUM1>\n");
        for (int pad = 0; pad < PADS; pad++)
        {
            KitModel.Pad filled = byIndex.get(pad);
            for (String key : KEYS)
            {
                xml.append("    <PARAM id=\"p").append(pad + 1).append('_').append(key)
                    .append("\" value=\"").append(number(value(filled, pad, key))).append("\"/>\n");
            }
        }
        xml.append("    <Session version=\"9\" padPalette=\"0\">\n");
        for (int pad = 0; pad < PADS; pad++)
        {
            KitModel.Pad filled = byIndex.get(pad);
            String source = filled == null || filled.layers.isEmpty() ? "" : filled.layers.get(0).path;
            int mode = filled == null ? 0 : filled.playMode;
            int choke = filled == null ? 0 : filled.choke;
            xml.append("      <Pad index=\"").append(pad).append("\" source=\"").append(escape(source))
                .append("\" playMode=\"").append(mode)
                .append("\" filterMode=\"1\" effectOrder=\"181896\" fxBypass=\"0\" chokeGroup=\"")
                .append(choke).append("\" padLock=\"0\" colour=\"").append(colour(pad))
                .append("\" customColour=\"0\"");
            if (filled == null || filled.layers.isEmpty())
            {
                xml.append("/>\n");
                continue;
            }
            xml.append(">\n");
            for (int layerIndex = 0; layerIndex < filled.layers.size(); layerIndex++)
            {
                KitModel.Layer layer = filled.layers.get(layerIndex);
                xml.append("        <Layer index=\"").append(layerIndex).append("\" source=\"")
                    .append(escape(layer.path)).append("\" volume=\"").append(number(layer.volume))
                    .append("\" pan=\"").append(number(layer.pan))
                    .append("\" pitch=\"").append(number(layer.pitch))
                    .append("\" attack=\"").append(number(layer.attack))
                    .append("\" decay=\"").append(number(layer.decay))
                    .append("\" sustain=\"").append(number(layer.sustain))
                    .append("\" release=\"").append(number(layer.release))
                    .append("\" filter=\"0\" cutoff=\"12000.0\" resonance=\"0.707\" reverse=\"")
                    .append(layer.reverse ? 1 : 0)
                    .append("\" mute=\"0\" solo=\"0\" velLow=\"").append(layer.velLow)
                    .append("\" velHigh=\"").append(layer.velHigh)
                    .append("\" start=\"").append(number(layer.start))
                    .append("\" end=\"").append(number(layer.end))
                    .append("\" fadeIn=\"0.0\" fadeOut=\"0.0\"/>\n");
            }
            xml.append("      </Pad>\n");
        }
        xml.append("    </Session>\n  </DRUM1>\n</cueDRUMPreset>\n");

        byte[] bytes = xml.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES)
            throw new IOException("Preset exceeds 2000000 bytes (" + bytes.length + ")");
        Files.createDirectories(destination.getParent());
        Files.write(destination, bytes);
    }

    static List<String> validate(Path file) throws IOException
    {
        List<String> errors = new java.util.ArrayList<>();
        if (Files.size(file) > MAX_BYTES)
            errors.add("File is larger than 2000000 bytes");
        Document document;
        try
        {
            var builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
            document = builder.parse(file.toFile());
        }
        catch (Exception ex)
        {
            errors.add("XML could not be read: " + ex.getMessage());
            return errors;
        }
        Element root = document.getDocumentElement();
        if (!"cueDRUMPreset".equals(root.getTagName()) || !"Kit".equals(root.getAttribute("kind")))
            errors.add("Root must be cueDRUMPreset kind=\"Kit\"");
        NodeList drums = root.getElementsByTagName("DRUM1");
        if (drums.getLength() != 1)
            errors.add("Expected exactly one DRUM1 element");
        NodeList sessions = root.getElementsByTagName("Session");
        if (sessions.getLength() != 1)
            errors.add("Expected exactly one Session");
        else
        {
            Element session = (Element) sessions.item(0);
            if (!"9".equals(session.getAttribute("version")))
                errors.add("Session version is not 9");
            NodeList pads = session.getElementsByTagName("Pad");
            if (pads.getLength() != PADS)
                errors.add("Session has " + pads.getLength() + " pads instead of 128");
            boolean[] seen = new boolean[PADS];
            for (int i = 0; i < pads.getLength(); i++)
            {
                Element pad = (Element) pads.item(i);
                if (!pad.hasAttribute("source") || !pad.hasAttribute("colour"))
                    errors.add("Pad is missing source or colour");
                int index = parseInt(pad.getAttribute("index"), -1);
                if (index < 0 || index >= PADS || seen[index])
                    errors.add("Pad index is invalid or duplicated: " + pad.getAttribute("index"));
                else
                    seen[index] = true;
                String source = pad.getAttribute("source");
                if (!source.isEmpty() && !Path.of(source).isAbsolute())
                    errors.add("Sample path is not absolute: " + source);
                NodeList layers = pad.getElementsByTagName("Layer");
                if (layers.getLength() > KitModel.MAX_LAYERS_PER_PAD)
                    errors.add("Pad " + index + " has more than " + KitModel.MAX_LAYERS_PER_PAD + " layers");
                for (int layerIndex = 0; layerIndex < layers.getLength(); layerIndex++)
                {
                    Element layer = (Element) layers.item(layerIndex);
                    if (!Path.of(layer.getAttribute("source")).isAbsolute())
                        errors.add("Layer path is not absolute");
                }
            }
        }
        NodeList params = root.getElementsByTagName("PARAM");
        if (params.getLength() != PADS * KEYS.length)
            errors.add("PARAM count is " + params.getLength() + " instead of " + (PADS * KEYS.length));
        Map<String, Integer> suffixes = new LinkedHashMap<>();
        for (int i = 0; i < params.getLength(); i++)
        {
            String id = ((Element) params.item(i)).getAttribute("id");
            int split = id.indexOf('_');
            if (split < 2 || id.charAt(0) != 'p')
                errors.add("PARAM id is invalid: " + id);
            else
                suffixes.merge(id.substring(split + 1), 1, Integer::sum);
        }
        if (suffixes.size() != KEYS.length)
            errors.add("Expected exactly the 42 kit parameters");
        for (String banned : List.of("len", "direction", "ratchets", "swing", "mute", "solo", "pulses", "rotation", "euclid"))
            if (suffixes.containsKey(banned))
                errors.add("Pattern parameter in the kit: " + banned);
        return errors;
    }

    private static double value(KitModel.Pad pad, int index, String key)
    {
        if (pad == null)
            return defaults(index).get(key);
        return switch (key)
        {
            case "vol" -> pad.volumeFromSource ? pad.volume : -5;
            case "pan" -> pad.pan;
            case "pitch" -> pad.pitch;
            case "attack" -> pad.attack;
            case "decay" -> pad.decay;
            case "sustain" -> pad.sustain;
            case "release" -> pad.release;
            case "gate" -> pad.gate ? 1 : 0;
            case "note" -> pad.note;
            default -> defaults(index).get(key);
        };
    }

    private static Map<String, Double> defaults(int pad)
    {
        Map<String, Double> values = new LinkedHashMap<>();
        values.put("vol", -5.0);
        values.put("pan", 0.0);
        values.put("pitch", 0.0);
        values.put("attack", 0.0);
        values.put("decay", 170.0);
        values.put("sustain", 100.0);
        values.put("release", 90.0);
        values.put("gate", 0.0);
        values.put("filter", 0.0);
        values.put("cutoff", 12000.0);
        values.put("resonance", 0.707);
        values.put("drive", 6.0);
        values.put("drive_mix", 0.0);
        values.put("comp", 0.0);
        values.put("threshold", -18.0);
        values.put("ratio", 4.0);
        values.put("comp_atk", 12.0);
        values.put("comp_rel", 100.0);
        values.put("makeup", 0.0);
        values.put("eq", 0.0);
        values.put("low_freq", 120.0);
        values.put("low_gain", 0.0);
        values.put("mid_freq", 1000.0);
        values.put("mid_gain", 0.0);
        values.put("mid_q", 1.0);
        values.put("high_freq", 6500.0);
        values.put("high_gain", 0.0);
        values.put("note", (double) Math.floorMod(36 + pad, 128));
        values.put("output", 1.0);
        values.put("mid2_freq", 3000.0);
        values.put("mid2_gain", 0.0);
        values.put("mid2_q", 1.0);
        values.put("transient", 0.0);
        values.put("transient_attack", 0.0);
        values.put("transient_sustain", 0.0);
        values.put("transient_gain", 0.0);
        values.put("soft_clip", 0.0);
        values.put("distortion", 0.0);
        values.put("room", 0.0);
        values.put("room_size", 25.0);
        values.put("room_mix", 20.0);
        values.put("filter_poles", 2.0);
        return values;
    }

    private static String colour(int pad)
    {
        int rgb = PASTEL[pad % PASTEL.length];
        double factor = Math.max(0.35, 1.0 - (pad / PASTEL.length) * 0.022);
        int red = (int) Math.round(((rgb >> 16) & 0xff) * factor);
        int green = (int) Math.round(((rgb >> 8) & 0xff) * factor);
        int blue = (int) Math.round((rgb & 0xff) * factor);
        return String.format(Locale.ROOT, "ff%02x%02x%02x", red, green, blue);
    }

    private static String number(double value)
    {
        if (Double.isFinite(value) && value == Math.rint(value) && Math.abs(value) < 1_000_000)
            return String.format(Locale.ROOT, "%.1f", value);
        return String.format(Locale.ROOT, "%.6f", value);
    }

    private static String escape(String value)
    {
        return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static int parseInt(String value, int fallback)
    {
        try
        {
            return Integer.parseInt(value);
        }
        catch (NumberFormatException ex)
        {
            return fallback;
        }
    }
}
