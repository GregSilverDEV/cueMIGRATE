// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Writes one tree per detected source format, then one folder per library.
 * Library names come from the directory that contains the kit. No product
 * name is special-cased.
 */
final class OutputLayout
{
    private OutputLayout()
    {
    }

    static Path destination(Path output, Path inputRoot, Path file)
    {
        return output.resolve(formatName(file)).resolve(libraryName(inputRoot, file)).resolve(strip(file) + ".cuekit");
    }

    static String formatName(Path file)
    {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".mxgrp"))
            return "Maschine";
        if (name.endsWith(".adg"))
            return "Ableton";
        if (name.endsWith(".exs"))
            return "EXS24";
        if (name.endsWith(".pgm") || name.endsWith(".xpm"))
            return "MPC";
        if (name.endsWith(".sfz"))
            return "SFZ";
        return "Battery";
    }

    /**
     * Nearest ancestor named "{name} Library", otherwise a directory name that
     * occurs twice between the kit and the input root, otherwise the kit's
     * parent directory.
     */
    static String libraryName(Path inputRoot, Path file)
    {
        Path root = inputRoot.toAbsolutePath().normalize();
        Path cursor = file.toAbsolutePath().normalize().getParent();
        List<String> names = new ArrayList<>();
        while (cursor != null)
        {
            Path name = cursor.getFileName();
            names.add(name == null ? "" : name.toString());
            if (cursor.equals(root))
                break;
            cursor = cursor.getParent();
        }
        for (String name : names)
        {
            String stripped = librarySuffix(name);
            if (!stripped.isEmpty())
                return stripped;
        }
        Map<String, Integer> count = new HashMap<>();
        for (String name : names)
            count.merge(name, 1, Integer::sum);
        for (String name : names)
            if (!name.isBlank() && count.getOrDefault(name, 0) > 1)
                return name;
        for (String name : names)
            if (!name.isBlank())
                return name;
        Path rootName = root.getFileName();
        return rootName == null ? "Library" : rootName.toString();
    }

    static Path disambiguate(Path destination, Path source)
    {
        Path parent = source.toAbsolutePath().normalize().getParent();
        String mark = parent == null || parent.getFileName() == null ? "2" : parent.getFileName().toString();
        return destination.resolveSibling(strip(destination.getFileName()) + " — " + mark + ".cuekit");
    }

    private static String librarySuffix(String name)
    {
        String suffix = " Library";
        if (name == null || !name.endsWith(suffix) || name.length() == suffix.length())
            return "";
        return name.substring(0, name.length() - suffix.length()).strip();
    }

    private static String strip(Path file)
    {
        return strip(file.getFileName().toString());
    }

    private static String strip(String name)
    {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
