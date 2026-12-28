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

/**
 * Converts a queue with the same readers and the same written kit as the CLI.
 * An output file that already exists is left untouched and reported as skipped.
 * Names are not given a numeric suffix.
 */
public final class GuiBatch
{
    private GuiBatch()
    {
    }

    public enum UiStatus
    {
        PENDING,
        CONVERTING,
        CONVERTED,
        WARNING,
        FAILED,
        NOT_CONVERTIBLE,
        SKIPPED
    }

    public record Request(Path root, Path file)
    {
    }

    public record Outcome(UiStatus status, boolean countsKnown, int pads, int layers, String detail)
    {
    }

    public interface Progress
    {
        void item(Request request, Outcome outcome);

        void finished(Path report);
    }

    static boolean outputTaken(Path destination, Set<Path> claimed) throws IOException
    {
        return Files.exists(destination) || claimed.contains(destination);
    }

    public static void convert(List<Request> requests, Path output, Progress progress) throws IOException
    {
        Files.createDirectories(output);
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
        Set<Path> claimed = new HashSet<>();
        int converted = 0;
        int warnings = 0;
        int failed = 0;
        int skipped = 0;
        int notConvertible = 0;
        try
        {
            for (Request request : requests)
            {
                progress.item(request, new Outcome(UiStatus.CONVERTING, false, 0, 0, ""));
                Outcome outcome = one(request, output, claimed, batteryReader, maschineReader, abletonReader,
                    exsReader, mpcReader, xpmReader, sfzReader, lines, issueBlocks, formatNotes);
                switch (outcome.status)
                {
                    case CONVERTED -> converted++;
                    case WARNING -> warnings++;
                    case FAILED -> failed++;
                    case SKIPPED -> skipped++;
                    case NOT_CONVERTIBLE -> notConvertible++;
                    default ->
                    {
                    }
                }
                progress.item(request, outcome);
            }
        }
        finally
        {
            batteryReader.close();
        }
        if (skipped > 0)
            formatNotes.computeIfAbsent("", key -> new LinkedHashSet<>())
                .add("Existing output files were left unchanged. No extra name was added.");
        Path reportFile = output.resolve("Conversion_Report.txt");
        Files.writeString(reportFile, Main.document(converted, warnings, failed, notConvertible, skipped,
            lines, issueBlocks, formatNotes));
        progress.finished(reportFile);
    }

    private static Outcome one(Request request, Path output, Set<Path> claimed, BatteryKitReader batteryReader,
        MaschineGroupReader maschineReader, AbletonDrumRackReader abletonReader, Exs24KitReader exsReader,
        MpcKitReader mpcReader, MpcXpmKitReader xpmReader, SfzKitReader sfzReader, List<String> lines,
        List<String> issueBlocks, Map<String, LinkedHashSet<String>> formatNotes)
    {
        Path destination = OutputLayout.destination(output, request.root, request.file);
        String name = request.file.getFileName().toString();
        try
        {
            if (outputTaken(destination, claimed))
            {
                String detail = "The output file already exists and was not overwritten.";
                lines.add(name + "  ·  " + Main.formatLabel(request.file) + "  ·  — pads  ·  — layers  ·  Skipped");
                issueBlocks.add(Main.issueBlock(name, Main.formatLabel(request.file), List.of(detail)));
                return new Outcome(UiStatus.SKIPPED, false, 0, 0, detail);
            }
        }
        catch (IOException ex)
        {
            return fail(request, lines, issueBlocks, ex.getMessage());
        }
        KitModel kit;
        try
        {
            kit = Main.readKit(request.file, request.root, batteryReader, maschineReader, abletonReader,
                exsReader, mpcReader, xpmReader, sfzReader);
        }
        catch (Exception ex)
        {
            String message = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            return fail(request, lines, issueBlocks, message);
        }
        boolean readError = kit.notes.stream().anyMatch(note -> note.startsWith("Read error"));
        boolean instrumentOnly = kit.unsupportedInstrument && kit.placedLayers == 0 && !readError;
        boolean readable = kit.placedLayers > 0 && !readError;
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
        else
        {
            claimed.add(destination);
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
            status = Main.status(kit, written, errors);
        }
        Main.Job job = new Main.Job(request.root, request.file);
        lines.add(Main.kitLine(job, kit, status));
        List<String> found = Main.issues(kit, errors);
        String block = Main.issueBlock(kit.name, Main.formatLabel(request.file), Main.reportIssues(found));
        if (!block.isEmpty())
            issueBlocks.add(block);
        Main.rememberFormatNotes(formatNotes, Main.formatLabel(request.file), kit, found);
        String detail = found.isEmpty() ? status : String.join("\n", found);
        return new Outcome(ui(status), true, kit.pads.size(), kit.placedLayers, detail);
    }

    private static Outcome fail(Request request, List<String> lines, List<String> issueBlocks, String message)
    {
        String name = request.file.getFileName().toString();
        lines.add(name + "  ·  " + Main.formatLabel(request.file) + "  ·  — pads  ·  — layers  ·  Failed");
        issueBlocks.add(Main.issueBlock(name, Main.formatLabel(request.file),
            List.of(message == null ? "Not written" : message)));
        return new Outcome(UiStatus.FAILED, false, 0, 0, message == null ? "Not written" : message);
    }

    private static UiStatus ui(String status)
    {
        return switch (status)
        {
            case "Converted" -> UiStatus.CONVERTED;
            case "Warning" -> UiStatus.WARNING;
            case "Not convertible" -> UiStatus.NOT_CONVERTIBLE;
            default -> UiStatus.FAILED;
        };
    }
}
