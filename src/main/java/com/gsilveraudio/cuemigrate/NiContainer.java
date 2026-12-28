// Ported from NITools src/formats/ni_container.py (read_container, ClassHeader, Object).
// FastLZ and the GUI are not part of this port. .mxgrp archives used here are uncompressed.
// Original: NITools, https://github.com/joanroig/nitools
// Copyright (C) Moai Beats (Joan Roig). Java port Copyright (C) 2026 Greg Silver, GSILVER Audio.
// SPDX-License-Identifier: GPL-3.0-only
// Upstream commit c4a88f81a5d31d1826bd67d2bab0464cfc236b62

package com.gsilveraudio.cuemigrate;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Bounded NI hsin object reader. Unknown class payloads stay opaque. */
final class NiContainer
{
    private NiContainer()
    {
    }

    /** Payload of the single DSIN/109 archive object, without its 16-byte size prefix. */
    static byte[] maschineArchive(byte[] data) throws NiFormatException
    {
        Obj root = read(data, 0, data.length, 0);
        if (root.size != data.length)
            throw new NiFormatException("Trailing bytes after NI object");
        List<ClassHeader> headers = new ArrayList<>();
        walk(root, headers, 109);
        if (headers.size() != 1)
            throw new NiFormatException("Expected one Maschine archive object");
        byte[] payload = headers.get(0).payload;
        if (payload.length < 32)
            throw new NiFormatException("Truncated Maschine archive object");
        ByteBuffer buffer = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        long version = Integer.toUnsignedLong(buffer.getInt(0));
        long storedSize = buffer.getLong(4);
        long archiveSize = Integer.toUnsignedLong(buffer.getInt(12));
        if (version != 1 || storedSize + 28 != payload.length || archiveSize + 4 != storedSize)
            throw new NiFormatException("Unsupported Maschine archive compression or length");
        int size = (int) archiveSize;
        return Arrays.copyOfRange(payload, 16, 16 + size);
    }

    static Obj open(byte[] data) throws NiFormatException
    {
        Obj root = read(data, 0, data.length, 0);
        if (root.size != data.length)
            throw new NiFormatException("Trailing bytes after NI object");
        return root;
    }

    static byte[] dsinPayload(Obj root, int typeId) throws NiFormatException
    {
        List<ClassHeader> headers = new ArrayList<>();
        walk(root, headers, typeId);
        if (headers.size() != 1)
            throw new NiFormatException("Expected one DSIN/" + typeId + " record, found " + headers.size());
        return headers.get(0).payload;
    }

    static boolean hasReference(Obj root, byte[] tag, int typeId)
    {
        if (root.referenceTag != null && root.referenceType == typeId && Arrays.equals(root.referenceTag, tag))
            return true;
        for (Obj child : root.children)
            if (hasReference(child, tag, typeId))
                return true;
        return false;
    }

    private static void walk(Obj obj, List<ClassHeader> headers, int typeId)
    {
        ClassHeader found = obj.header.find(new byte[] {'D', 'S', 'I', 'N'}, typeId);
        if (found != null)
            headers.add(found);
        for (Obj child : obj.children)
            walk(child, headers, typeId);
    }

    private static Obj read(byte[] data, int start, int bound, int depth) throws NiFormatException
    {
        if (depth > 64 || bound - start < 48)
            throw new NiFormatException("Truncated NI object at " + start);
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        long size = buffer.getLong(start);
        int version = buffer.getInt(start + 8);
        if (version != 1 || !regionEquals(data, start + 12, new byte[] {'h', 's', 'i', 'n'})
            || buffer.getInt(start + 16) != 1 || buffer.getInt(start + 20) != 0)
            throw new NiFormatException("Unsupported NI object header at " + start);
        if (size < 48 || start > bound || size > bound - start)
            throw new NiFormatException("Invalid NI object length at " + start);
        int end = start + (int) size;
        long headerSize = buffer.getLong(start + 40);
        if (headerSize < 0 || headerSize > end - (start + 48L))
            throw new NiFormatException("Invalid class length at " + start);
        int cursor = start + 48 + (int) headerSize;
        ClassHeader header = readClass(data, start + 48, cursor, 0);
        List<Obj> children = new ArrayList<>();
        while (cursor < end)
        {
            if (end - cursor < 12)
                throw new NiFormatException("Truncated object reference at " + cursor);
            byte[] referenceTag = Arrays.copyOfRange(data, cursor + 4, cursor + 8);
            int referenceType = buffer.getInt(cursor + 8);
            Obj child = read(data, cursor + 12, end, depth + 1);
            child.referenceTag = referenceTag;
            child.referenceType = referenceType;
            children.add(child);
            cursor += 12 + child.size;
        }
        return new Obj(header, children, (int) size);
    }

    private static ClassHeader readClass(byte[] data, int start, int end, int depth) throws NiFormatException
    {
        if (depth > 64 || end - start < 12)
            throw new NiFormatException("Invalid class header at " + start);
        byte[] tag = Arrays.copyOfRange(data, start, start + 4);
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int typeId = buffer.getInt(start + 4);
        int version = buffer.getInt(start + 8);
        if (version != 1)
            throw new NiFormatException("Unsupported class version " + version + " at " + start);
        if (Arrays.equals(tag, new byte[] {'D', 'S', 'I', 'N'}) && typeId == 1)
        {
            if (end - start != 24)
                throw new NiFormatException("Invalid base class size at " + start);
            return new ClassHeader(tag, typeId, Arrays.copyOfRange(data, start + 12, end), null);
        }
        if (end - start < 20)
            throw new NiFormatException("Truncated class at " + start);
        long baseSize = buffer.getLong(start + 12);
        if (baseSize <= 0 || baseSize > end - (start + 20L))
            throw new NiFormatException("Invalid base class length at " + start);
        int baseEnd = start + 20 + (int) baseSize;
        ClassHeader base = readClass(data, start + 20, baseEnd, depth + 1);
        return new ClassHeader(tag, typeId, Arrays.copyOfRange(data, baseEnd, end), base);
    }

    private static boolean regionEquals(byte[] data, int offset, byte[] expected)
    {
        if (offset < 0 || offset + expected.length > data.length)
            return false;
        for (int i = 0; i < expected.length; i++)
            if (data[offset + i] != expected[i])
                return false;
        return true;
    }

    private static final class ClassHeader
    {
        final byte[] tag;
        final int typeId;
        final byte[] payload;
        final ClassHeader base;

        ClassHeader(byte[] tag, int typeId, byte[] payload, ClassHeader base)
        {
            this.tag = tag;
            this.typeId = typeId;
            this.payload = payload;
            this.base = base;
        }

        ClassHeader find(byte[] tag, int typeId)
        {
            ClassHeader current = this;
            while (current != null)
            {
                if (current.typeId == typeId && Arrays.equals(current.tag, tag))
                    return current;
                current = current.base;
            }
            return null;
        }
    }

    static final class Obj
    {
        final ClassHeader header;
        final List<Obj> children;
        final int size;
        byte[] referenceTag;
        int referenceType;

        Obj(ClassHeader header, List<Obj> children, int size)
        {
            this.header = header;
            this.children = children;
            this.size = size;
        }
    }
}
