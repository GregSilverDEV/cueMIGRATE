// Ported from NITools src/formats/ni_container.py (decompress_fastlz).
// Original: NITools, https://github.com/joanroig/nitools
// Copyright (C) Moai Beats (Joan Roig). Java port Copyright (C) 2026 Greg Silver, GSILVER Audio.
// SPDX-License-Identifier: GPL-3.0-only
// Upstream commit c4a88f81a5d31d1826bd67d2bab0464cfc236b62

package com.gsilveraudio.cuemigrate;

/** FastLZ levels 1 and 2, as implemented by NITools. */
final class FastLz
{
    private static final int LIMIT = 64 * 1024 * 1024;

    private FastLz()
    {
    }

    static byte[] decompress(byte[] source) throws NiFormatException
    {
        if (source.length == 0)
            throw new NiFormatException("Empty FastLZ stream");
        int level = (source[0] >> 5) + 1;
        if (level != 1 && level != 2)
            throw new NiFormatException("Unsupported FastLZ level: " + level);
        int cursor = 1;
        int control = source[0] & 31;
        byte[] output = new byte[256];
        int length = 0;
        while (true)
        {
            if (control < 32)
            {
                int count = control + 1;
                if (cursor + count > source.length)
                    throw new NiFormatException("Truncated FastLZ literal");
                output = append(output, length, source, cursor, count);
                length += count;
                cursor += count;
            }
            else
            {
                int count = (control >> 5) + 2;
                int high = (control & 31) << 8;
                if (count == 9)
                {
                    while (true)
                    {
                        int extra = read(source, cursor);
                        cursor++;
                        count += extra;
                        if (level == 1 || extra != 255)
                            break;
                    }
                }
                int low = read(source, cursor);
                cursor++;
                int distance = high + low + 1;
                if (level == 2 && high == 7936 && low == 255)
                {
                    int first = read(source, cursor);
                    cursor++;
                    int second = read(source, cursor);
                    cursor++;
                    distance = (first << 8) + second + 8192;
                }
                if (distance > length)
                    throw new NiFormatException("FastLZ back-reference precedes output");
                if (length + count > LIMIT)
                    throw new NiFormatException("FastLZ output limit exceeded");
                output = ensure(output, length + count);
                if (count <= distance)
                    System.arraycopy(output, length - distance, output, length, count);
                else
                {
                    for (int i = 0; i < count; i++)
                        output[length + i] = output[length - distance + i];
                }
                length += count;
            }
            if (cursor == source.length)
            {
                byte[] result = new byte[length];
                System.arraycopy(output, 0, result, 0, length);
                return result;
            }
            control = read(source, cursor);
            cursor++;
        }
    }

    private static int read(byte[] source, int cursor) throws NiFormatException
    {
        if (cursor >= source.length)
            throw new NiFormatException("Truncated FastLZ stream");
        return source[cursor] & 0xff;
    }

    private static byte[] append(byte[] output, int length, byte[] source, int offset, int count) throws NiFormatException
    {
        if (length + count > LIMIT)
            throw new NiFormatException("FastLZ output limit exceeded");
        output = ensure(output, length + count);
        System.arraycopy(source, offset, output, length, count);
        return output;
    }

    private static byte[] ensure(byte[] output, int needed)
    {
        if (needed <= output.length)
            return output;
        int size = output.length;
        while (size < needed)
            size = Math.min(size * 2, LIMIT);
        byte[] grown = new byte[Math.max(size, needed)];
        System.arraycopy(output, 0, grown, 0, output.length);
        return grown;
    }
}
