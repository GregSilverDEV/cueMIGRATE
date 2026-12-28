// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Finds supported kit files. Recognition is the file extension used by the CLI. */
public final class SourceScan
{
    private SourceScan()
    {
    }

    public static boolean supported(Path file)
    {
        return Main.supportedKit(file);
    }

    public static List<Path> kits(Path directory) throws IOException
    {
        List<Path> found = new ArrayList<>();
        try (var walk = Files.walk(directory))
        {
            walk.filter(Main::supportedKit).sorted().forEach(found::add);
        }
        return found;
    }

    public static String kitName(Path file)
    {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    public static String displayFormat(Path file)
    {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".nbkt"))
            return "Battery 4";
        if (name.endsWith(".kt2"))
            return "Battery 2";
        if (name.endsWith(".kit"))
            return "Battery 1";
        if (name.endsWith(".mxgrp"))
            return "Maschine";
        if (name.endsWith(".adg"))
            return "Ableton Live";
        if (name.endsWith(".exs"))
            return "EXS24";
        if (name.endsWith(".pgm") || name.endsWith(".xpm"))
            return "Akai MPC";
        if (name.endsWith(".sfz"))
            return "SFZ";
        return "";
    }
}
