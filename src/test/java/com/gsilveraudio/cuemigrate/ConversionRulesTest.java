// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Synthetic checks for path resolution, pad placement and output folders.
 * External kit files are read only when CUEMIGRATE_MATRIX_KIT or CUEMIGRATE_UNKNOWN_KIT is set.
 */
final class ConversionRulesTest
{
    public static void main(String[] args) throws Exception
    {
        List<String> failures = new ArrayList<>();
        Path root = Files.createTempDirectory("cuemigrate-rules");
        try
        {
            paths(root, failures);
            pads(failures);
            sfzChokes(failures);
            layout(failures);
            queue(root, failures);
        }
        finally
        {
            delete(root);
        }
        if (!failures.isEmpty())
        {
            for (String failure : failures)
                System.err.println(failure);
            System.exit(1);
        }
        System.out.println("ConversionRulesTest: " + "ok");
    }

    private static void paths(Path root, List<String> failures) throws Exception
    {
        Path library = root.resolve("moved-library");
        Path group = library.resolve("groups");
        Path kitSamples = library.resolve("Kit Samples");
        Path otherSamples = library.resolve("Other Samples");
        Files.createDirectories(group);
        Files.createDirectories(kitSamples);
        Files.createDirectories(otherSamples);
        Files.createDirectories(library.resolve("Samples"));
        Files.writeString(kitSamples.resolve("same.wav"), "copy-a");
        Files.writeString(otherSamples.resolve("same.wav"), "copy-a");
        Files.writeString(kitSamples.resolve("unique.wav"), "only");
        Files.writeString(kitSamples.resolve("differ.wav"), "left");
        Files.writeString(otherSamples.resolve("differ.wav"), "right");
        Files.writeString(library.resolve("Samples").resolve("rel.wav"), "relative");
        Path outside = root.resolve("outside.wav");
        Files.writeString(outside, "stored");

        SamplePathResolver resolver = new SamplePathResolver();
        String stale = "/old/machine/Kit Samples/unique.wav";
        SamplePathResolver.Result reconstructed = resolver.locate(stale, library, group);
        check(failures, "reconstructed", reconstructed.path() != null
            && reconstructed.path().endsWith("Kit Samples/unique.wav")
            && "reconstructed".equals(reconstructed.strategy()));

        SamplePathResolver.Result relative = resolver.locate("Samples/rel.wav", library, group);
        check(failures, "relative", relative.path() != null && "relative".equals(relative.strategy()));

        SamplePathResolver.Result stored = resolver.locate(outside.toString(), library, group);
        check(failures, "stored", stored.path() != null && "stored".equals(stored.strategy()));

        SamplePathResolver.Result identical = resolver.locate("same.wav", library, group);
        check(failures, "identical", identical.path() != null && identical.identicalCopy() && !identical.ambiguous());

        SamplePathResolver.Result different = resolver.locate("differ.wav", library, group);
        check(failures, "different", different.path() == null && different.ambiguous());

        SamplePathResolver.Result byDirectory = resolver.locate("/old/Kit Samples/differ.wav", library, group);
        check(failures, "directory", byDirectory.path() != null
            && byDirectory.path().endsWith("Kit Samples/differ.wav")
            && !byDirectory.ambiguous());

        SamplePathResolver.Result missing = resolver.locate("absent.wav", library, group);
        check(failures, "missing", missing.path() == null && !missing.ambiguous());

        SamplePathResolver again = new SamplePathResolver();
        SamplePathResolver.Result second = again.locate(stale, library, group);
        check(failures, "repeat", second.path() != null && second.path().equals(reconstructed.path()));
    }

    private static void pads(List<String> failures)
    {
        int columns = PadPlacement.occupiedColumns(3);
        check(failures, "four columns", columns == 4);
        check(failures, "cell 0", PadPlacement.padIndex(0, columns) == 0);
        check(failures, "cell 16", PadPlacement.padIndex(16, columns) == 4);
        check(failures, "cell 51", PadPlacement.padIndex(51, columns) == 15);
        int wide = PadPlacement.occupiedColumns(11);
        int first = PadPlacement.padIndex(80, wide);
        int second = PadPlacement.padIndex(81, wide);
        check(failures, "same note stays apart", first != second && first == 60 && second == 61);
        check(failures, "outside stored matrix", PadPlacement.padIndex(80, 12, 5) == PadPlacement.OUTSIDE
            && PadPlacement.padIndex(16, 12, 5) == 12);
        check(failures, "empty column stays", PadPlacement.padIndex(2, PadPlacement.occupiedColumns(2)) == 2);
        check(failures, "note is not an argument", PadPlacement.padIndex(0, 4) == 0);
        check(failures, "lowest note is pad 0", AbletonDrumRackReader.padIndex(63, 63) == 0);
        check(failures, "note gap stays", AbletonDrumRackReader.padIndex(74, 63) - AbletonDrumRackReader.padIndex(72, 63) == 2);
        check(failures, "receiving 92 is midi 36", AbletonDrumRackReader.midiNote(92) == 36);
        check(failures, "receiving 77 is midi 51", AbletonDrumRackReader.midiNote(77) == 51);
        check(failures, "midi span keeps the gap", AbletonDrumRackReader.padIndex(51, 36) == 15);
        externalMatrix(failures);
    }

    /**
     * Optional files outside the repository. Set CUEMIGRATE_MATRIX_KIT to a Battery kit
     * whose matrix is 5 by 12, and CUEMIGRATE_UNKNOWN_KIT to a kit this schema does not read.
     */
    private static void externalMatrix(List<String> failures)
    {
        String known = System.getenv("CUEMIGRATE_MATRIX_KIT");
        String unread = System.getenv("CUEMIGRATE_UNKNOWN_KIT");
        if (known != null && !known.isBlank())
        {
            Path file = Path.of(known);
            check(failures, "matrix kit exists", Files.isRegularFile(file));
            if (Files.isRegularFile(file))
            {
                BatteryMatrix.Size size = BatteryMatrix.read(file);
                check(failures, "matrix size", size != null && size.rows() == 5 && size.columns() == 12);
            }
        }
        if (unread != null && !unread.isBlank())
        {
            Path file = Path.of(unread);
            check(failures, "unknown schema kit exists", Files.isRegularFile(file));
            if (Files.isRegularFile(file))
                check(failures, "unknown schema", BatteryMatrix.read(file) == null);
        }
    }

    private static void sfzChokes(List<String> failures)
    {
        int[] alone = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
        SfzChokes.Assignment single = SfzChokes.assign(alone);
        boolean none = true;
        for (int choke : single.chokeByPad())
            none &= choke == 0;
        check(failures, "singleton exclusive group is not choke", none && single.singletons() == 10 && single.omitted().isEmpty());

        int[] shared = {9, 9, 0, 4, 4};
        SfzChokes.Assignment pairs = SfzChokes.assign(shared);
        check(failures, "shared exclusive groups share a choke",
            pairs.chokeByPad()[3] == 1 && pairs.chokeByPad()[4] == 1
                && pairs.chokeByPad()[0] == 2 && pairs.chokeByPad()[1] == 2
                && pairs.chokeByPad()[2] == 0
                && pairs.chokeByPad()[0] != 9 && pairs.chokeByPad()[3] != 4);

        int[] many = new int[18];
        for (int group = 1; group <= 9; group++)
        {
            many[(group - 1) * 2] = group;
            many[(group - 1) * 2 + 1] = group;
        }
        SfzChokes.Assignment capped = SfzChokes.assign(many);
        check(failures, "ninth shared group is not a choke",
            capped.chokeByPad()[0] == 1 && capped.chokeByPad()[14] == 8
                && capped.chokeByPad()[16] == 0 && capped.chokeByPad()[17] == 0
                && capped.omitted().equals(List.of(9)));
    }

    private static void layout(List<String> failures)
    {
        Path input = Path.of("/libraries");
        Path ni = Path.of("/libraries/container/Northwind Library/Sounds/Kits/Alpha.nbkt");
        Path pack = Path.of("/libraries/Harbor/Battery/Harbor/Clean.nbkt");
        Path loose = Path.of("/libraries/container/Loose Folder/one.nbkt");
        Path group = Path.of("/libraries/container/Northwind Library/Groups/Kits/Alpha.mxgrp");
        Path rack = Path.of("/libraries/container/Northwind Library/Racks/Kit.adg");
        check(failures, "library suffix", "Northwind".equals(OutputLayout.libraryName(input, ni)));
        check(failures, "repeated folder", "Harbor".equals(OutputLayout.libraryName(input, pack)));
        check(failures, "parent folder", "Loose Folder".equals(OutputLayout.libraryName(input, loose)));
        Path battery = OutputLayout.destination(Path.of("/out"), input, ni);
        Path maschine = OutputLayout.destination(Path.of("/out"), input, group);
        Path ableton = OutputLayout.destination(Path.of("/out"), input, rack);
        check(failures, "format split", battery.endsWith("Battery/Northwind/Alpha.cuekit")
            && maschine.endsWith("Maschine/Northwind/Alpha.cuekit")
            && ableton.endsWith("Ableton/Northwind/Kit.cuekit")
            && !battery.equals(maschine));
        Path clash = OutputLayout.disambiguate(battery, ni);
        check(failures, "collision", !clash.equals(battery) && clash.getFileName().toString().startsWith("Alpha"));
    }

    private static void queue(Path root, List<String> failures) throws Exception
    {
        Path kit = root.resolve("house.sfz");
        Files.writeString(kit, "");
        check(failures, "format label", "SFZ".equals(SourceScan.displayFormat(kit))
            && "Akai MPC".equals(SourceScan.displayFormat(root.resolve("kit.xpm")))
            && "Battery 4".equals(SourceScan.displayFormat(root.resolve("kit.nbkt")))
            && SourceScan.supported(kit)
            && !SourceScan.supported(root.resolve("notes.txt")));
        Path output = root.resolve("out");
        Files.createDirectories(output);
        Path destination = OutputLayout.destination(output, root, kit);
        Files.createDirectories(destination.getParent());
        Files.writeString(destination, "existing");
        Set<Path> claimed = new HashSet<>();
        check(failures, "existing output is left alone", GuiBatch.outputTaken(destination, claimed));
        check(failures, "free output is not taken", !GuiBatch.outputTaken(destination.resolveSibling("other.cuekit"), claimed));
        claimed.add(destination.resolveSibling("other.cuekit"));
        check(failures, "claimed output is not renamed", GuiBatch.outputTaken(destination.resolveSibling("other.cuekit"), claimed));
    }

    private static void check(List<String> failures, String name, boolean ok)
    {
        if (!ok)
            failures.add(name);
    }

    private static void delete(Path root) throws Exception
    {
        try (var walk = Files.walk(root))
        {
            walk.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> {
                try
                {
                    Files.deleteIfExists(path);
                }
                catch (Exception ignored)
                {
                }
            });
        }
    }
}
