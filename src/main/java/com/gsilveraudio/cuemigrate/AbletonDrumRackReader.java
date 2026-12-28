// Sample paths and ReceivingNote values are ported from SitalaConverter:
// Source/AbletonDeviceGroupReader.cpp
// (isCompressed, getSamples, processElements, readRelativePathFromElement, isSampleEncrypted)
// Original: https://github.com/decomposer/SitalaConverter
// Copyright (C) Scott Wheeler. Java port Copyright (C) 2026 Greg Silver, GSILVER Audio.
// Upstream commit 215f1d24070a148bd4ac2646dc5ee3ce294e999d
//
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.
// This file is also available under the GNU General Public License version 3 or later,
// the secondary license permitted by MPL-2.0 section 3.3. The upstream sources are not
// marked Incompatible With Secondary Licenses.
// SPDX-License-Identifier: MPL-2.0 OR GPL-3.0-or-later
//
// The upstream reader pairs SampleRef and ReceivingNote in document order and sorts by
// 128 - ReceivingNote. That difference is the MIDI note. This port keeps the pairing,
// converts the note the same way, and sorts each sample with its note. Pad position is
// the MIDI note minus the lowest MIDI note, so the gaps stay. There is no transpose
// onto C1. Layers, instruments, effects and sound parameters are not in this reader.

package com.gsilveraudio.cuemigrate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

final class AbletonDrumRackReader
{
    private final SamplePathResolver samples = new SamplePathResolver();

    KitModel read(Path file, Path library) throws IOException
    {
        try
        {
            byte[] content = text(Files.readAllBytes(file));
            Element root = document(content);
            List<String> references = new ArrayList<>();
            List<Integer> notes = new ArrayList<>();
            collect(root, "SampleRef", element -> {
                String path = relativePath(element);
                if (path != null)
                    references.add(path);
            });
            collect(root, "ReceivingNote", element -> notes.add(intValue(element)));
            return map(file, library, references, notes);
        }
        catch (RuntimeException | IOException ex)
        {
            return failed(file, ex);
        }
        catch (Exception ex)
        {
            return failed(file, ex);
        }
    }

    /** MIDI note used by SitalaConverter: the map key is 128 - ReceivingNote. */
    static int midiNote(int receiving)
    {
        return 128 - receiving;
    }

    /** Pad index of one MIDI note once the lowest occupied MIDI note is known. */
    static int padIndex(int note, int lowest)
    {
        return note - lowest;
    }

    private KitModel map(Path file, Path library, List<String> references, List<Integer> notes)
    {
        KitModel kit = new KitModel(strip(file.getFileName().toString()), file.toString());
        kit.limitation = "The drum-rack reader supplies the sample path and ReceivingNote. "
            + "The MIDI note is 128 minus ReceivingNote. The sample and the note stay together and are sorted by that note. "
            + "The pad position is that MIDI note minus the lowest used MIDI note. "
            + "There is no transposition onto C1. "
            + "Layers, instruments, effects, level, pan, tune, envelope, choke, reverse, and trim "
            + "are not read. This is not a full sound transfer.";
        if (references.isEmpty() && notes.isEmpty())
        {
            kit.notes.add("Read error: no SampleRef and no ReceivingNote. This reader does not support this rack.");
            return kit;
        }
        if (references.size() != notes.size())
        {
            kit.unsupportedInstrument = true;
            kit.zones = Math.max(references.size(), notes.size());
            kit.skipped = kit.zones;
            kit.notes.add("Not supported: " + references.size() + " SampleRef and " + notes.size()
                + " ReceivingNote values. This reader pairs only equal-length lists in document order. No kit was written.");
            return kit;
        }
        int paired = references.size();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < paired; i++)
            order.add(i);
        order.sort(Comparator.comparingInt((Integer i) -> midiNote(notes.get(i))).thenComparingInt(i -> i));

        int lowest = Integer.MAX_VALUE;
        for (int i : order)
        {
            int note = midiNote(notes.get(i));
            if (note >= 0 && note <= 127 && note < lowest)
                lowest = note;
        }
        boolean[] used = new boolean[CueKitWriter.PADS];
        int[] resolvedBy = new int[4];
        int identicalCopies = 0;
        for (int i : order)
        {
            kit.zones++;
            int receiving = notes.get(i);
            int note = midiNote(receiving);
            String reference = references.get(i);
            if (note < 0 || note > 127)
            {
                kit.droppedOther++;
                kit.omit("ReceivingNote " + receiving + " becomes MIDI " + note
                    + " and is outside 0–127. Pad left out.");
                continue;
            }
            int index = padIndex(note, lowest);
            int padNumber = index + 1;
            if (index < 0 || index >= CueKitWriter.PADS)
            {
                kit.droppedOther++;
                kit.omit("Pad " + padNumber + ": distance of MIDI note " + note
                    + " from the lowest note " + lowest + " is outside 1–128.");
                continue;
            }
            if (used[index])
            {
                kit.droppedOther++;
                kit.omit("Pad " + padNumber + ": another SampleRef on MIDI note " + note
                    + ". This reader does not read layers.");
                continue;
            }
            if (reference == null || reference.isBlank())
            {
                kit.unresolved++;
                kit.omit("Pad " + padNumber + ": empty sample path. Sample left out.");
                used[index] = true;
                continue;
            }
            SamplePathResolver.Result located = samples.locate(reference, library, file.getParent());
            if (located.ambiguous())
            {
                kit.unresolved++;
                kit.omit("Pad " + padNumber + ": File name " + located.fileName()
                    + " appears " + located.matches() + " times and the files differ. Not assigned.");
                used[index] = true;
                continue;
            }
            if (located.path() == null)
            {
                kit.unresolved++;
                String extension = extensionOf(reference);
                if (!extension.isBlank() && !supported(extension))
                    kit.unsupportedUnresolved++;
                kit.omit("Pad " + padNumber + ": no single match in the library for "
                    + located.fileName() + ". Sample left out.");
                used[index] = true;
                continue;
            }
            if (sampleEncrypted(located.path()))
            {
                kit.droppedOther++;
                kit.unsupportedUnresolved++;
                kit.omit("Pad " + padNumber + ": the sample is encrypted. Left out.");
                used[index] = true;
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
            used[index] = true;
            kit.cells++;
            KitModel.Pad pad = new KitModel.Pad(index, note);
            pad.noteFromSource = true;
            kit.readNotes++;
            KitModel.Layer layer = new KitModel.Layer();
            layer.path = located.path().toString();
            layer.extension = extensionOf(layer.path);
            if (!layer.extension.isBlank() && !supported(layer.extension))
            {
                kit.unsupportedExported++;
                kit.notes.add("Sample format ." + layer.extension + " is not supported by cueDRUM: " + layer.path);
            }
            if (!Files.isRegularFile(located.path()))
            {
                layer.missing = true;
                kit.missingSamples++;
            }
            pad.layers.add(layer);
            kit.placedLayers++;
            kit.pads.add(pad);
        }
        if (resolvedBy[3] > 0)
            kit.notes.add(resolvedBy[3] + " sample paths assigned from the stored or relative path.");
        if (resolvedBy[0] > 0)
            kit.notes.add(resolvedBy[0] + " sample paths assigned from the reconstructed folder path.");
        if (resolvedBy[1] > 0)
            kit.notes.add(resolvedBy[1] + " sample paths assigned from the rack folder.");
        if (resolvedBy[2] > 0)
            kit.notes.add(resolvedBy[2] + " sample paths assigned by exact file name in the library.");
        if (identicalCopies > 0)
            kit.notes.add(identicalCopies + " sample paths assigned from identical copies.");
        if (kit.placedLayers == 0)
            kit.notes.add("No sample reference could be resolved to a file. No kit was written.");
        return kit;
    }

    private static byte[] text(byte[] content) throws IOException
    {
        if (content.length >= 2 && (content[0] & 0xff) == 0x1f && (content[1] & 0xff) == 0x8b)
        {
            try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(content)))
            {
                return in.readAllBytes();
            }
        }
        return content;
    }

    private static Element document(byte[] content) throws Exception
    {
        int start = 0;
        if (content.length >= 3 && (content[0] & 0xff) == 0xef && (content[1] & 0xff) == 0xbb && (content[2] & 0xff) == 0xbf)
            start = 3;
        while (start < content.length && (content[start] == ' ' || content[start] == '\n' || content[start] == '\r' || content[start] == '\t'))
            start++;
        if (start >= content.length || content[start] != '<')
            throw new IOException("No XML. This reader only reads a gzip or XML rack.");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        factory.setExpandEntityReferences(false);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Element root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(content, start, content.length - start)).getDocumentElement();
        if (root == null)
            throw new IOException("No XML root element");
        return root;
    }

    private static void collect(Element parent, String tag, java.util.function.Consumer<Element> processor)
    {
        if (parent == null)
            return;
        if (tag.equals(parent.getTagName()))
        {
            processor.accept(parent);
            return;
        }
        Node child = parent.getFirstChild();
        while (child != null)
        {
            if (child instanceof Element element)
                collect(element, tag, processor);
            child = child.getNextSibling();
        }
    }

    /** Relative path exactly as readRelativePathFromElement. Null when FileRef or RelativePath is absent. */
    private static String relativePath(Element sampleRef)
    {
        Element fileRef = child(sampleRef, "FileRef");
        if (fileRef == null)
            return null;
        Element relative = child(fileRef, "RelativePath");
        if (relative == null)
            return null;
        String path = "";
        String value = attribute(relative, "Value");
        if (value != null && !value.isEmpty())
            path = value;
        else
        {
            Node child = relative.getFirstChild();
            while (child != null)
            {
                if (child instanceof Element crumb && "RelativePathElement".equals(crumb.getTagName()))
                {
                    String dir = attribute(crumb, "Dir");
                    if (dir != null)
                        path += dir.isEmpty() ? "../" : dir + "/";
                }
                child = child.getNextSibling();
            }
        }
        Element name = child(fileRef, "Name");
        if (name != null)
        {
            String fileName = attribute(name, "Value");
            if (fileName != null)
                path += fileName;
        }
        return path;
    }

    static boolean sampleEncrypted(Path file)
    {
        try (InputStream in = Files.newInputStream(file))
        {
            long pending = 24;
            while (pending > 0)
            {
                long skipped = in.skip(pending);
                if (skipped <= 0)
                    return false;
                pending -= skipped;
            }
            byte[] buffer = in.readNBytes(4);
            return buffer.length == 4 && buffer[0] == 'a' && buffer[1] == 'b' && buffer[2] == 'l' && buffer[3] == 'e';
        }
        catch (IOException ex)
        {
            return false;
        }
    }

    private static Element child(Element parent, String name)
    {
        Node child = parent.getFirstChild();
        while (child != null)
        {
            if (child instanceof Element element && name.equals(element.getTagName()))
                return element;
            child = child.getNextSibling();
        }
        return null;
    }

    private static String attribute(Element element, String name)
    {
        return element.hasAttribute(name) ? element.getAttribute(name) : null;
    }

    /** JUCE getIntAttribute: leading integer, otherwise 0. */
    private static int intValue(Element element)
    {
        String raw = attribute(element, "Value");
        if (raw == null)
            return 0;
        raw = raw.trim();
        int end = 0;
        if (!raw.isEmpty() && (raw.charAt(0) == '-' || raw.charAt(0) == '+'))
            end = 1;
        int digits = end;
        while (digits < raw.length() && Character.isDigit(raw.charAt(digits)))
            digits++;
        if (digits == end)
            return 0;
        try
        {
            return Integer.parseInt(raw.substring(0, digits));
        }
        catch (NumberFormatException ex)
        {
            return 0;
        }
    }

    private static KitModel failed(Path file, Exception ex)
    {
        KitModel kit = new KitModel(strip(file.getFileName().toString()), file.toString());
        kit.notes.add("Read error: " + (ex.getMessage() == null ? ex.toString() : ex.getMessage()));
        return kit;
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
}
