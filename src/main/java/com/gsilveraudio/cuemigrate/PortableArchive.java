// Ported from NITools src/formats/portable_archive.py.
// Original: NITools, https://github.com/joanroig/nitools
// Copyright (C) Moai Beats (Joan Roig). Java port Copyright (C) 2026 Greg Silver, GSILVER Audio.
// SPDX-License-Identifier: GPL-3.0-only
// Upstream commit c4a88f81a5d31d1826bd67d2bab0464cfc236b62

package com.gsilveraudio.cuemigrate;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded sequential reader for the portable Boost archive framing. */
class PortableArchive
{
    static final int MAX_OBJECTS = 2_000_000;
    static final int MAX_COLLECTION = 100_000;
    static final int MAX_DEPTH = 128;

    final byte[] data;
    int pos;
    final Map<String, ClassRec> classes = new LinkedHashMap<>();
    final List<String> classNames = new ArrayList<>();
    final List<Node> objects = new ArrayList<>();
    int depth;
    boolean groupProjection;

    PortableArchive(byte[] data) throws NiFormatException
    {
        this.data = data;
        if (!"serialization::archive".equals(text()))
            fail("Missing portable archive signature");
        int version = (int) integer(2);
        if (version < 10 || version > 19 || version == 11)
            fail("Unsupported Maschine archive version " + version);
        if (integer(1) != 0)
            fail("Unsupported portable archive flags");
        this.version = version;
    }

    final int version;

    void fail(String message) throws NiFormatException
    {
        throw new NiFormatException(message + " at archive offset 0x" + Integer.toHexString(pos));
    }

    byte[] take(int size) throws NiFormatException
    {
        if (size < 0 || size > data.length - pos)
            fail("Truncated archive field (" + size + " bytes)");
        int start = pos;
        pos += size;
        return Arrays.copyOfRange(data, start, pos);
    }

    long integer() throws NiFormatException
    {
        return integer(8);
    }

    /** Portable integer. Most values use zero or one byte. */
    long integer(int width) throws NiFormatException
    {
        if (pos >= data.length)
            fail("Truncated portable integer");
        int raw = data[pos] & 0xff;
        int size = raw < 128 ? raw : raw - 256;
        int length = Math.abs(size);
        if (length > width)
            fail("Portable integer exceeds " + width + " bytes");
        int end = pos + 1 + length;
        if (end > data.length)
            fail("Truncated portable integer");
        pos = end;
        if (length == 0)
            return 0;
        long magnitude = 0;
        for (int i = 0; i < length; i++)
            magnitude |= (data[pos - length + i] & 0xffL) << (8 * i);
        return size < 0 ? -magnitude : magnitude;
    }

    String text() throws NiFormatException
    {
        long size = integer();
        if (size < 0 || size > 1024 * 1024)
            fail("Invalid archive string length");
        try
        {
            return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(take((int) size)))
                .toString();
        }
        catch (CharacterCodingException ex)
        {
            throw new NiFormatException("Invalid archive UTF-8 at 0x" + Integer.toHexString(pos));
        }
    }

    int count() throws NiFormatException
    {
        return count(MAX_COLLECTION);
    }

    int count(int limit) throws NiFormatException
    {
        long count = integer();
        if (count < 0 || count > limit)
            fail("Invalid collection count " + count);
        return (int) count;
    }

    ClassRec register(String name) throws NiFormatException
    {
        ClassRec existing = classes.get(name);
        if (existing != null)
            return existing;
        if (classes.size() >= 4096)
            fail("Too many archive classes");
        ClassRec created = new ClassRec(classNames.size());
        classes.put(name, created);
        classNames.add(name);
        return created;
    }

    Node obj(String name) throws NiFormatException
    {
        int start = pos;
        ClassRec cls = classes.get(name);
        if (cls == null)
            cls = register(name);
        if (cls.tracking == null)
        {
            int tracking = (int) integer(1);
            int schema = (int) integer(4);
            if (tracking != 0 && tracking != 1)
                fail("Invalid tracking flag for " + name);
            validateVersion(name, schema);
            cls.tracking = tracking;
            cls.schema = schema;
        }
        Long ident = cls.tracking == 1 ? Long.valueOf(integer(4)) : null;
        if (ident != null)
        {
            if (ident < 0 || ident > objects.size())
                fail("Invalid " + name + " object reference " + ident);
            if (ident < objects.size())
            {
                Node result = objects.get(ident.intValue());
                if (!name.equals(result.type))
                    fail(name + " references a " + result.type + " object");
                return result;
            }
            if (objects.size() >= MAX_OBJECTS)
                fail("Too many tracked objects");
        }
        Node result = new Node(name, start, pos, cls.schema, ident == null ? null : ident.intValue());
        if (cls.tracking == 1)
            objects.add(result);
        if (depth >= MAX_DEPTH)
            fail("Archive nesting limit exceeded");
        depth++;
        try
        {
            result.value = body(name, cls.schema);
        }
        finally
        {
            depth--;
        }
        result.end = pos;
        return result;
    }

    Node pointer(String name) throws NiFormatException
    {
        register(name);
        return pointer();
    }

    Node dynamic() throws NiFormatException
    {
        return pointer();
    }

    private Node pointer() throws NiFormatException
    {
        int cls = (int) integer(2);
        if (cls == -1)
            return null;
        if (cls < 0 || cls > classNames.size())
            fail("Invalid class reference " + cls);
        String name;
        if (cls == classNames.size())
        {
            String exported = text();
            String prefix = "NI::MASCHINE::DATA::";
            if (!exported.startsWith(prefix))
                fail("Unsupported exported type '" + exported + "'");
            name = exported.substring(prefix.length());
            if (classes.containsKey(name))
                fail("Duplicate exported class " + name);
        }
        else
            name = classNames.get(cls);
        return obj(name);
    }

    void validateVersion(String name, int version) throws NiFormatException
    {
        throw new NiFormatException("validateVersion");
    }

    Object body(String name, int version) throws NiFormatException
    {
        throw new NiFormatException("body");
    }

    static final class ClassRec
    {
        final int index;
        Integer tracking;
        int schema;

        ClassRec(int index)
        {
            this.index = index;
        }
    }

    static final class Node
    {
        final String type;
        final int offset;
        final int bodyOffset;
        final int version;
        final Integer id;
        Object value;
        int end;

        Node(String type, int offset, int bodyOffset, int version, Integer id)
        {
            this.type = type;
            this.offset = offset;
            this.bodyOffset = bodyOffset;
            this.version = version;
            this.id = id;
        }
    }
}
