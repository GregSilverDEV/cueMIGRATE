// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Headless kit to .cuekit converter.
 * Battery 4 is tested. Battery 1 and 2 are wired and UNTESTED. Battery 3 is not accepted.
 * Maschine Groups (.mxgrp) use the Java port of the NITools reader.
 * Ableton Drum Racks (.adg) use the Java port of the SitalaConverter reader.
 * Logic EXS24 (.exs) uses the ConvertWithMoss EXS24 detector.
 * Akai MPC500/1000/2500 programs (.pgm) use the ConvertWithMoss MPC1000 reader.
 * Modern Akai MPC drum programs (.xpm) use the ConvertWithMoss MPC detector.
 * SFZ drum kits (.sfz) use the ConvertWithMoss SFZ detector.
 *
 * <p>Usage: cuemigrate --output DIR KIT|DIRECTORY...
 */
public final class Main
{
    private Main()
    {
    }

    public static void main(String[] args)
    {
        int status = 0;
        try
        {
            status = run(args);
        }
        catch (Exception ex)
        {
            System.err.println(ex.getMessage() == null ? ex.toString() : ex.getMessage());
            status = 1;
        }
        System.exit(status);
    }

    private static int run(String[] args) throws Exception
    {
        Path output = null;
        List<Path> inputs = new ArrayList<>();
        for (int i = 0; i < args.length; i++)
        {
            if ("--output".equals(args[i]) && i + 1 < args.length)
                output = Path.of(args[++i]);
            else if ("--help".equals(args[i]) || "-h".equals(args[i]))
            {
                System.out.println("Usage: " + Product.CLI + " --output DIRECTORY KIT|DIRECTORY ...");
                System.out.println("Battery 4 .nbkt. Battery 2 .kt2 and Battery 1 .kit are wired and UNTESTED.");
                System.out.println("Maschine groups .mxgrp. Ableton drum racks .adg. Logic EXS24 .exs.");
                System.out.println("Akai MPC500/1000/2500 .pgm. Modern MPC drum programs .xpm. SFZ .sfz.");
                System.out.println("Battery 3 .kt3 is not accepted.");
                return 0;
            }
            else
                inputs.add(Path.of(args[i]));
        }
        if (output == null || inputs.isEmpty())
        {
            System.err.println("Usage: " + Product.CLI + " --output DIRECTORY KIT|DIRECTORY ...");
            return 2;
        }

        List<Job> jobs = new ArrayList<>();
        for (Path input : inputs)
        {
            if (!Files.exists(input))
                throw new IOException("Input not found: " + input);
            if (Files.isDirectory(input))
            {
                try (Stream<Path> walk = Files.walk(input))
                {
                    walk.filter(Main::supportedKit)
                        .sorted()
                        .forEach(path -> jobs.add(new Job(input, path)));
                }
            }
            else if (supportedKit(input))
                jobs.add(new Job(input.getParent(), input));
            else
                throw new IOException("Not a supported kit: " + input);
        }

        BatteryKitReader.initMessages();
        BatteryKitReader batteryReader = new BatteryKitReader();
        MaschineGroupReader maschineReader = new MaschineGroupReader();
        AbletonDrumRackReader abletonReader = new AbletonDrumRackReader();
        Exs24KitReader exsReader = new Exs24KitReader();
        MpcKitReader mpcReader = new MpcKitReader();
        MpcXpmKitReader xpmReader = new MpcXpmKitReader();
        SfzKitReader sfzReader = new SfzKitReader();
        List<String> lines = new ArrayList<>();
        List<String> issueBlocks = new ArrayList<>();
        Map<String, LinkedHashSet<String>> formatNotes = new LinkedHashMap<>();
        Totals totals = new Totals();
        Set<Path> writtenPaths = new HashSet<>();
        try
        {
            for (Job job : jobs)
            {
                KitModel kit;
                try
                {
                    kit = readKit(job.file, job.root, batteryReader, maschineReader, abletonReader,
                        exsReader, mpcReader, xpmReader, sfzReader);
                }
                catch (Exception ex)
                {
                    String message = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                    String name = job.file.getFileName().toString();
                    totals.kits++;
                    totals.failed++;
                    lines.add(name + "  ·  " + formatLabel(job.file) + "  ·  — pads  ·  — layers  ·  Failed");
                    issueBlocks.add(issueBlock(name, formatLabel(job.file),
                        List.of(message == null ? "Not written" : message)));
                    continue;
                }
                boolean readError = kit.notes.stream().anyMatch(note -> note.startsWith("Read error"));
                boolean instrumentOnly = kit.unsupportedInstrument && kit.placedLayers == 0 && !readError;
                boolean readable = kit.placedLayers > 0 && !readError;
                Path destination = OutputLayout.destination(output, job.root, job.file);
                if (readable && !instrumentOnly)
                    destination = reserve(destination, job.file, writtenPaths);
                List<String> errors = List.of();
                boolean written = false;
                String status;
                if (instrumentOnly)
                    status = "Not convertible";
                else if (!readable)
                {
                    errors = List.of("Not written");
                    status = "Failed";
                }
                else if (Files.exists(destination))
                {
                    errors = List.of("The output file already exists and was not overwritten.");
                    status = "Skipped";
                }
                else
                {
                    try
                    {
                        CueKitWriter.write(destination, kit);
                        errors = CueKitWriter.validate(destination);
                        written = errors.isEmpty();
                    }
                    catch (IOException ex)
                    {
                        kit.notes.add(ex.getMessage());
                        errors = List.of(ex.getMessage());
                    }
                    status = status(kit, written, errors);
                }
                totals.add(job, kit, status);
                lines.add(kitLine(job, kit, status));
                List<String> found = issues(kit, errors);
                String block = issueBlock(kit.name, formatLabel(job.file), reportIssues(found));
                if (!block.isEmpty())
                    issueBlocks.add(block);
                rememberFormatNotes(formatNotes, formatLabel(job.file), kit, found);
            }
        }
        finally
        {
            batteryReader.close();
        }

        String report = document(totals.complete, totals.warnings, totals.failed, totals.notConvertible,
            totals.skippedKits, lines, issueBlocks, formatNotes);
        Files.createDirectories(output);
        Path reportFile = output.resolve("Conversion_Report.txt");
        Files.writeString(reportFile, report);
        System.out.print(counts(totals.complete, totals.warnings, totals.failed, totals.notConvertible,
            totals.skippedKits));
        System.out.println("Report: " + reportFile);
        return totals.failed == 0 ? 0 : 1;
    }

    static KitModel readKit(Path file, Path root, BatteryKitReader batteryReader,
        MaschineGroupReader maschineReader, AbletonDrumRackReader abletonReader, Exs24KitReader exsReader,
        MpcKitReader mpcReader, MpcXpmKitReader xpmReader, SfzKitReader sfzReader) throws IOException
    {
        if (maschineGroup(file))
            return maschineReader.read(file);
        if (abletonRack(file))
            return abletonReader.read(file, root);
        if (exsInstrument(file))
            return exsReader.read(file, root);
        if (xpmProgram(file))
            return xpmReader.read(file, root);
        if (mpcProgram(file))
            return mpcReader.read(file, root);
        if (sfzInstrument(file))
            return sfzReader.read(file, root);
        return batteryReader.read(file);
    }

    private static Path reserve(Path destination, Path source, Set<Path> used)
    {
        Path chosen = destination;
        if (used.contains(chosen))
        {
            chosen = OutputLayout.disambiguate(destination, source);
            int n = 2;
            while (used.contains(chosen))
                chosen = destination.resolveSibling(strip(destination.getFileName()) + " — " + n++ + ".cuekit");
        }
        used.add(chosen);
        return chosen;
    }

    static boolean supportedKit(Path path)
    {
        return batteryKit(path) || maschineGroup(path) || abletonRack(path) || exsInstrument(path)
            || mpcProgram(path) || xpmProgram(path) || sfzInstrument(path);
    }

    private static boolean maschineGroup(Path path)
    {
        return path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".mxgrp");
    }

    private static boolean abletonRack(Path path)
    {
        return path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".adg");
    }

    private static boolean exsInstrument(Path path)
    {
        return path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".exs");
    }

    private static boolean mpcProgram(Path path)
    {
        return path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".pgm");
    }

    private static boolean xpmProgram(Path path)
    {
        return path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".xpm");
    }

    private static boolean sfzInstrument(Path path)
    {
        return path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".sfz");
    }

    private static boolean batteryKit(Path path)
    {
        String name = path.getFileName().toString().toLowerCase();
        return name.endsWith(".nbkt") || name.endsWith(".kt2") || name.endsWith(".kit");
    }

    private static String batteryVersion(Path file)
    {
        String name = file.getFileName().toString().toLowerCase();
        if (name.endsWith(".nbkt"))
            return "4";
        if (name.endsWith(".kt2"))
            return "2";
        if (name.endsWith(".kit"))
            return "1";
        return "?";
    }

    static String status(KitModel kit, boolean written, List<String> errors)
    {
        if (!written || !errors.isEmpty())
            return "Failed";
        boolean warning = kit.missingSamples > 0 || kit.unsupportedExported > 0 || kit.unsupportedUnresolved > 0
            || kit.droppedForLimit > 0 || kit.droppedOther > 0 || kit.unresolved > 0 || kit.skipped > 0
            || !kit.omissions.isEmpty();
        return warning ? "Warning" : "Converted";
    }

    static String formatLabel(Path file)
    {
        if (maschineGroup(file))
            return "Maschine";
        if (abletonRack(file))
            return "Ableton Live";
        if (exsInstrument(file))
            return "EXS24";
        if (mpcProgram(file))
            return "Akai MPC";
        if (xpmProgram(file))
            return "Akai MPC";
        if (sfzInstrument(file))
            return "SFZ";
        return "Battery " + batteryVersion(file);
    }

    static String kitLine(Job job, KitModel kit, String status)
    {
        return kit.name + "  ·  " + formatLabel(job.file) + "  ·  " + kit.pads.size()
            + " pads  ·  " + kit.placedLayers + " layers  ·  " + status;
    }

    static String issueBlock(String name, String format, List<String> lines)
    {
        if (lines.isEmpty())
            return "";
        StringBuilder text = new StringBuilder(name);
        if (format != null && !format.isBlank())
            text.append("  ·  ").append(format);
        text.append('\n');
        for (String line : lines)
            text.append("- ").append(line.strip()).append('\n');
        text.append('\n');
        return text.toString();
    }

    /** Report text only. Status and the stored kit notes stay as the readers left them. */
    static List<String> reportIssues(List<String> lines)
    {
        boolean layerDetail = false;
        for (String line : lines)
        {
            if (line.contains("left out above the limit of " + KitModel.MAX_LAYERS_PER_PAD)
                || line.contains("more than " + KitModel.MAX_LAYERS_PER_PAD + " layers"))
                layerDetail = true;
        }
        List<String> kept = new ArrayList<>();
        for (String line : lines)
        {
            if (batteryKeyRange(line))
                continue;
            if (layerDetail && line.startsWith("Layer limit:"))
                continue;
            kept.add(line);
        }
        return kept;
    }

    static void rememberFormatNotes(Map<String, LinkedHashSet<String>> notes, String format, KitModel kit,
        List<String> issueLines)
    {
        LinkedHashSet<String> added = new LinkedHashSet<>(formatNotes(kit));
        for (String line : issueLines)
        {
            if (batteryKeyRange(line))
            {
                added.add("A key range from 0 up to a note below 127 uses that upper note. "
                    + "The lower key only extends the range and is not the cell note.");
                break;
            }
        }
        if (added.isEmpty())
            return;
        notes.computeIfAbsent(format, key -> new LinkedHashSet<>()).addAll(added);
    }

    private static boolean batteryKeyRange(String line)
    {
        return line.startsWith("Cell ") && line.contains("Key-Range ")
            && line.contains("The lower key only extends the range and is not the cell note.");
    }

    static List<String> issues(KitModel kit, List<String> errors)
    {
        List<String> lines = new ArrayList<>();
        for (String error : errors)
            if (error != null && !error.isBlank())
                lines.add(error.strip());
        for (String omission : kit.omissions)
            lines.add(omission.strip());
        for (String withheld : kit.withheld)
            lines.add(withheld.strip());
        for (String note : kit.notes)
            if (perKit(note))
                lines.add(note.strip());
        return lines.stream().filter(line -> !line.isBlank()).distinct().toList();
    }

    static Set<String> formatNotes(KitModel kit)
    {
        Set<String> notes = new LinkedHashSet<>();
        if (!kit.limitation.isBlank())
            notes.add(kit.limitation.strip());
        for (String note : kit.notes)
        {
            String line = note.strip();
            if (!line.isBlank() && !perKit(line) && !line.contains("sample paths assigned"))
                notes.add(line);
        }
        return notes;
    }

    private static boolean perKit(String note)
    {
        String line = note.strip();
        if (line.startsWith("Read error") || line.startsWith("Not convertible") || line.contains("No kit was written"))
            return true;
        if (line.contains("sample paths assigned"))
            return false;
        return line.contains("Pad ") || line.contains("Note ") || line.contains("Cell ")
            || line.contains("/") || line.contains("\\");
    }

    static String counts(int converted, int warnings, int failed, int notConvertible, int skipped)
    {
        int kits = converted + warnings + failed + notConvertible + skipped;
        int exported = converted + warnings;
        return Product.NAME + " – Conversion Report\n"
            + "Kits: " + kits + "\n"
            + "Exported: " + exported + "\n"
            + "Converted: " + converted + "\n"
            + "Warnings: " + warnings + "\n"
            + "Failed: " + failed + "\n"
            + "Not convertible: " + notConvertible + "\n"
            + "Skipped: " + skipped + "\n";
    }

    static String document(int converted, int warnings, int failed, int notConvertible, int skipped,
        List<String> lines, List<String> issueBlocks, Map<String, LinkedHashSet<String>> formatNotes)
    {
        StringBuilder text = new StringBuilder(counts(converted, warnings, failed, notConvertible, skipped));
        text.append('\n');
        for (String line : lines)
            text.append(line).append('\n');
        if (!issueBlocks.isEmpty())
        {
            text.append("\nIssues\n\n");
            for (String block : issueBlocks)
                text.append(block);
        }
        if (formatNotes.values().stream().anyMatch(notes -> !notes.isEmpty()))
        {
            text.append("\nFormat Notes\n\n");
            appendNotes(text, formatNotes.get(""));
            for (Map.Entry<String, LinkedHashSet<String>> entry : formatNotes.entrySet())
            {
                if (entry.getKey().isEmpty() || entry.getValue().isEmpty())
                    continue;
                text.append(entry.getKey()).append("\n\n");
                appendNotes(text, entry.getValue());
            }
        }
        return text.toString();
    }

    private static void appendNotes(StringBuilder text, Set<String> notes)
    {
        if (notes == null)
            return;
        for (String note : notes)
            text.append(note.strip()).append("\n\n");
    }

    private static String strip(Path file)
    {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    record Job(Path root, Path file)
    {
    }

    private static final class Totals
    {
        int kits;
        int complete;
        int warnings;
        int failed;
        int zones;
        int layers;
        int pads;
        int droppedForLimit;
        int droppedOther;
        int unresolved;
        int skipped;
        int skippedKits;
        int missing;
        int unsupportedExported;
        int unsupportedUnresolved;
        final int[] byVersion = new int[5];
        int maschine;
        int ableton;
        int exs;
        int mpc;
        int xpm;
        int sfz;
        int notConvertible;

        void add(Job job, KitModel kit, String status)
        {
            kits++;
            switch (status)
            {
                case "Converted" -> complete++;
                case "Warning" -> warnings++;
                case "Not convertible" -> notConvertible++;
                case "Skipped" -> skippedKits++;
                default -> failed++;
            }
            zones += kit.zones;
            layers += kit.placedLayers;
            pads += kit.pads.size();
            droppedForLimit += kit.droppedForLimit;
            droppedOther += kit.droppedOther;
            unresolved += kit.unresolved;
            skipped += kit.skipped;
            missing += kit.missingSamples;
            unsupportedExported += kit.unsupportedExported;
            unsupportedUnresolved += kit.unsupportedUnresolved;
            if (maschineGroup(job.file))
                maschine++;
            else if (abletonRack(job.file))
                ableton++;
            else if (exsInstrument(job.file))
                exs++;
            else if (mpcProgram(job.file))
                mpc++;
            else if (xpmProgram(job.file))
                xpm++;
            else if (sfzInstrument(job.file))
                sfz++;
            else
            {
                String version = batteryVersion(job.file);
                if (version.length() == 1 && version.charAt(0) >= '1' && version.charAt(0) <= '4')
                    byVersion[version.charAt(0) - '0']++;
            }
        }

    }
}
