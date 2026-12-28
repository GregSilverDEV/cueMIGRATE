// Matrix size from NITools src/formats/battery.py (parse_battery, rows/columns only).
// The cell and zone tables are not parsed. Unsupported schema versions stay unread.
// Original: NITools, https://github.com/joanroig/nitools
// Copyright (C) Moai Beats (Joan Roig). Java port Copyright (C) 2026 Greg Silver, GSILVER Audio.
// SPDX-License-Identifier: GPL-3.0-only
// Upstream commit c4a88f81a5d31d1826bd67d2bab0464cfc236b62

package com.gsilveraudio.cuemigrate;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Visible Battery 4 matrix. ConvertWithMoss always returns the 8×16 storage
 * grid and does not expose the stored row and column counts.
 */
final class BatteryMatrix
{
    private static final Map<Integer, Integer> KIT_SCHEMAS = Map.of(
        163, 93, 164, 89, 168, 99, 171, 99, 174, 113, 175, 113, 178, 113);

    private BatteryMatrix()
    {
    }

    record Size(int rows, int columns)
    {
    }

    /** @return the stored matrix, or null when this NITools schema cannot read it */
    static Size read(Path file)
    {
        try
        {
            return read(Files.readAllBytes(file));
        }
        catch (IOException | NiFormatException ex)
        {
            return null;
        }
    }

    static Size read(byte[] data) throws NiFormatException
    {
        NiContainer.Obj outer = NiContainer.open(data);
        if (!NiContainer.hasReference(outer, new byte[] {'4', 'K', 'I', 'N'}, 3))
            throw new NiFormatException("Not a supported Battery 4 kit container");
        Cursor compressed = new Cursor(NiContainer.dsinPayload(outer, 115));
        if (compressed.u8() != 0)
            throw new NiFormatException("Unsupported Battery compression header");
        byte[] inflated = FastLz.decompress(compressed.take(compressed.u32()));
        compressed.take(8);
        compressed.finish();
        NiContainer.Obj document = NiContainer.open(inflated);
        Cursor legacy = legacy(new Cursor(NiContainer.dsinPayload(document, 109)));
        Map<Integer, Cursor> chunks = chunks(legacy);
        Cursor kit = only(chunks, 40);
        Common common = object(kit);
        Integer expected = KIT_SCHEMAS.get(common.tag);
        if (expected == null)
            throw new NiFormatException("Unsupported Battery common record " + common.tag);
        if (common.data.length != expected)
            throw new NiFormatException("Unsupported Battery grid-settings version");
        ByteBuffer grid = ByteBuffer.wrap(common.data).order(ByteOrder.LITTLE_ENDIAN);
        long rows = Integer.toUnsignedLong(grid.getInt(48));
        long columns = Integer.toUnsignedLong(grid.getInt(52));
        if (rows < 1 || rows > 8 || columns < 1 || columns > 16)
            throw new NiFormatException("Invalid Battery grid " + rows + " x " + columns);
        return new Size((int) rows, (int) columns);
    }

    private static Cursor legacy(Cursor payload) throws NiFormatException
    {
        if (payload.u32() != 1)
            throw new NiFormatException("Unsupported Battery document version");
        Cursor legacy = new Cursor(payload.take(payload.u64()));
        payload.take(16);
        payload.finish();
        return legacy;
    }

    private static Map<Integer, Cursor> chunks(Cursor reader) throws NiFormatException
    {
        Map<Integer, Cursor> result = new HashMap<>();
        java.util.Set<Integer> duplicated = new java.util.HashSet<>();
        while (reader.remaining() > 0)
        {
            int tag = reader.u16();
            Cursor payload = new Cursor(reader.take(reader.u32()));
            if (result.containsKey(tag))
                duplicated.add(tag);
            else
                result.put(tag, payload);
        }
        result.keySet().removeAll(duplicated);
        return result;
    }

    private static Cursor only(Map<Integer, Cursor> chunks, int tag) throws NiFormatException
    {
        Cursor chunk = chunks.get(tag);
        if (chunk == null)
            throw new NiFormatException("Expected one Battery chunk " + tag + ", found 0");
        return chunk;
    }

    private static Common object(Cursor reader) throws NiFormatException
    {
        if (reader.u8() != 1)
            throw new NiFormatException("Unsupported Battery object version");
        int tag = reader.u16();
        byte[] common = reader.take(reader.u32());
        if (!KIT_SCHEMAS.containsKey(tag))
            throw new NiFormatException("Unsupported Battery common record " + tag);
        reader.take(reader.u32());
        reader.take(reader.u32());
        return new Common(tag, common);
    }

    private record Common(int tag, byte[] data)
    {
    }

    private static final class Cursor
    {
        private final byte[] data;
        private int position;

        Cursor(byte[] data)
        {
            this.data = data;
        }

        int remaining()
        {
            return data.length - position;
        }

        byte[] take(int count) throws NiFormatException
        {
            if (count < 0 || position + count > data.length)
                throw new NiFormatException("Truncated Battery record");
            byte[] slice = new byte[count];
            System.arraycopy(data, position, slice, 0, count);
            position += count;
            return slice;
        }

        int u8() throws NiFormatException
        {
            return take(1)[0] & 0xff;
        }

        int u16() throws NiFormatException
        {
            byte[] bytes = take(2);
            return (bytes[0] & 0xff) | ((bytes[1] & 0xff) << 8);
        }

        int u32() throws NiFormatException
        {
            byte[] bytes = take(4);
            return (bytes[0] & 0xff) | ((bytes[1] & 0xff) << 8) | ((bytes[2] & 0xff) << 16) | ((bytes[3] & 0xff) << 24);
        }

        int u64() throws NiFormatException
        {
            long value = 0;
            byte[] bytes = take(8);
            for (int i = 7; i >= 0; i--)
                value = (value << 8) | (bytes[i] & 0xff);
            if (value > Integer.MAX_VALUE)
                throw new NiFormatException("Battery record is too large");
            return (int) value;
        }

        void finish() throws NiFormatException
        {
            if (position != data.length)
                throw new NiFormatException("Unexpected Battery data");
        }
    }
}
