// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Resolves a sample reference inside one library. The search never leaves that
 * library and never uses a fuzzy name. One directory walk is cached per library
 * for the whole conversion run.
 *
 * <p>Order: existing stored path, relative path from the reader, longest
 * directory suffix of the stored path that exists in the library, exact file
 * name in the group directory, exact file name in the library. Several hits are
 * used only when every file has the same bytes. Differing files stay unresolved.
 */
final class SamplePathResolver
{
    private final Map<Path, List<Path>> libraries = new ConcurrentHashMap<>();
    private final Map<Path, String> digests = new ConcurrentHashMap<>();

    Result locate(String reference, Path library, Path groupDir)
    {
        String name = fileName(reference);
        Path stored = existingAbsolute(reference);
        if (stored != null)
            return Result.found(stored, "stored", false, 1);
        Path relative = relativeFile(reference, library, groupDir);
        if (relative != null)
            return Result.found(relative, "relative", false, 1);
        if (name.isEmpty())
            return Result.missing("");
        List<Path> files = files(library);
        List<Path> bySuffix = matchDirectorySuffix(reference, files);
        if (!bySuffix.isEmpty())
            return decide(bySuffix, name, "reconstructed");
        List<Path> inGroup = matchGroup(name, reference, files, groupDir);
        if (!inGroup.isEmpty())
            return decide(inGroup, name, "kit");
        List<Path> byName = new ArrayList<>();
        for (Path file : files)
            if (file.getFileName().toString().equals(name))
                byName.add(file);
        return decide(byName, name, "filename");
    }

    private Result decide(List<Path> hits, String name, String strategy)
    {
        if (hits.isEmpty())
            return Result.missing(name);
        if (hits.size() == 1)
            return Result.found(hits.get(0), strategy, false, 1);
        if (identical(hits))
            return Result.found(canonical(hits), strategy, true, hits.size());
        return Result.ambiguous(name, hits.size());
    }

    private static List<Path> matchDirectorySuffix(String reference, List<Path> files)
    {
        String[] parts = reference.replace('\\', '/').split("/", -1);
        int fileAt = parts.length - 1;
        if (fileAt < 1)
            return List.of();
        int first = 0;
        while (first < fileAt && parts[first].isEmpty())
            first++;
        for (int start = first; start < fileAt; start++)
        {
            if (parts[start].isEmpty())
                continue;
            StringBuilder suffix = new StringBuilder();
            for (int i = start; i < parts.length; i++)
            {
                if (suffix.length() > 0)
                    suffix.append('/');
                suffix.append(parts[i]);
            }
            if (suffix.indexOf("/") < 0)
                continue;
            String tail = suffix.toString();
            List<Path> hits = new ArrayList<>();
            for (Path file : files)
                if (endsWith(file, tail))
                    hits.add(file);
            if (!hits.isEmpty())
                return hits;
        }
        return List.of();
    }

    private static List<Path> matchGroup(String name, String reference, List<Path> files, Path groupDir)
    {
        if (groupDir == null)
            return List.of();
        Path group = groupDir.toAbsolutePath().normalize();
        String parent = parentName(reference);
        List<Path> hits = new ArrayList<>();
        for (Path file : files)
        {
            if (!file.getFileName().toString().equals(name) || !file.startsWith(group))
                continue;
            if (parent.isEmpty())
            {
                hits.add(file);
                continue;
            }
            Path directory = file.getParent();
            if (directory != null && parent.equals(directory.getFileName().toString()))
                hits.add(file);
        }
        return hits;
    }

    private boolean identical(List<Path> hits)
    {
        String first = digest(hits.get(0));
        if (first == null)
            return false;
        for (int i = 1; i < hits.size(); i++)
            if (!first.equals(digest(hits.get(i))))
                return false;
        return true;
    }

    private static Path canonical(List<Path> hits)
    {
        Path best = hits.get(0);
        for (int i = 1; i < hits.size(); i++)
            if (hits.get(i).toString().compareTo(best.toString()) < 0)
                best = hits.get(i);
        return best;
    }

    private String digest(Path file)
    {
        return digests.computeIfAbsent(file, SamplePathResolver::hash);
    }

    private static String hash(Path file)
    {
        try
        {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file))
            {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) >= 0)
                    digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        }
        catch (IOException | NoSuchAlgorithmException ex)
        {
            return null;
        }
    }

    private List<Path> files(Path library)
    {
        if (library == null || !Files.isDirectory(library))
            return List.of();
        Path root = library.toAbsolutePath().normalize();
        return libraries.computeIfAbsent(root, SamplePathResolver::walk);
    }

    private static List<Path> walk(Path root)
    {
        try (Stream<Path> walk = Files.walk(root))
        {
            return walk.filter(Files::isRegularFile).map(path -> path.toAbsolutePath().normalize()).toList();
        }
        catch (IOException ex)
        {
            return List.of();
        }
    }

    private static Path existingAbsolute(String reference)
    {
        if (reference == null || reference.indexOf('\0') >= 0 || isForeignAbsolute(reference))
            return null;
        try
        {
            Path path = Path.of(reference.replace('\\', java.io.File.separatorChar));
            if (path.isAbsolute() && Files.isRegularFile(path))
                return path.toAbsolutePath().normalize();
        }
        catch (InvalidPathException ex)
        {
            return null;
        }
        return null;
    }

    private static Path relativeFile(String reference, Path library, Path groupDir)
    {
        if (reference == null || reference.indexOf('\0') >= 0)
            return null;
        String stored = reference;
        if (stored.startsWith("//Samples/") || stored.startsWith("/Samples/"))
            stored = stored.replaceFirst("^/+", "");
        if (isForeignAbsolute(stored))
            return null;
        Path path;
        try
        {
            path = Path.of(stored.replace('\\', java.io.File.separatorChar));
        }
        catch (InvalidPathException ex)
        {
            return null;
        }
        if (path.isAbsolute())
            return Files.isRegularFile(path) ? path.toAbsolutePath().normalize() : null;
        if (library != null)
        {
            Path fromLibrary = library.resolve(path).normalize();
            if (Files.isRegularFile(fromLibrary))
                return fromLibrary.toAbsolutePath().normalize();
        }
        if (groupDir != null)
        {
            Path fromGroup = groupDir.resolve(path).normalize();
            if (Files.isRegularFile(fromGroup))
                return fromGroup.toAbsolutePath().normalize();
        }
        return null;
    }

    private static boolean endsWith(Path file, String suffix)
    {
        String normalized = file.toString().replace('\\', '/');
        return normalized.endsWith("/" + suffix) || normalized.equals(suffix);
    }

    private static String parentName(String reference)
    {
        String normalized = reference.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        if (slash <= 0)
            return "";
        int previous = normalized.lastIndexOf('/', slash - 1);
        String name = normalized.substring(previous + 1, slash);
        if (name.isBlank() || ".".equals(name) || "..".equals(name))
            return "";
        return name;
    }

    private static String fileName(String reference)
    {
        if (reference == null)
            return "";
        String normalized = reference.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String name = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        if (name.isBlank() || ".".equals(name) || "..".equals(name) || name.indexOf('\0') >= 0)
            return "";
        return name;
    }

    private static boolean isForeignAbsolute(String reference)
    {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        if (windows)
            return false;
        if (reference.startsWith("\\\\"))
            return true;
        return reference.length() >= 3 && Character.isLetter(reference.charAt(0)) && reference.charAt(1) == ':'
            && (reference.charAt(2) == '\\' || reference.charAt(2) == '/');
    }

    record Result(Path path, String strategy, boolean identicalCopy, boolean ambiguous, String fileName, int matches)
    {
        static Result found(Path path, String strategy, boolean identicalCopy, int matches)
        {
            return new Result(path, strategy, identicalCopy, false, path.getFileName().toString(), matches);
        }

        static Result missing(String fileName)
        {
            return new Result(null, "missing", false, false, fileName, 0);
        }

        static Result ambiguous(String fileName, int matches)
        {
            return new Result(null, "ambiguous", false, true, fileName, matches);
        }
    }
}
