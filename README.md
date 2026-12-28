# cueMIGRATE

Convert drum kits from Battery, Maschine, Ableton Live, EXS24, Akai MPC and SFZ into kits for [cueDRUM](https://gsilveraudio.com/cuedrum/).

cueMIGRATE is a free desktop app by GSILVER Audio for macOS, Windows and Linux. Drop in one kit or a whole folder. You get a `.cuekit` file for each kit and a report that lists what could not be transferred.

![The cueMIGRATE window with a finished conversion queue](assets/screenshot.webp)

## Download

Get the finished app at **[gsilveraudio.com/cuemigrate](https://gsilveraudio.com/cuemigrate/)**. This repository contains the source code only.

| System | Requirement |
|---|---|
| macOS | macOS 12 or later, Apple Silicon |
| Windows | 64-bit (x64) |
| Linux | 64-bit (x86_64), AppImage |

Java is included. You do not need to install it.

You need cueDRUM to open the converted kits. The free demo opens them too and plays pads 1 to 32.

## How to use it

1. Drop your kits or folders into the window. Folders are searched including subfolders.
2. Choose an output directory.
3. Click **Convert Kits**.
4. Open the `.cuekit` files in cueDRUM.

The kits are sorted into folders by format and library. `Conversion_Report.txt` is in the output directory. Double-click a kit with a warning to see the details.

**Your samples stay where they are.** cueMIGRATE does not copy or change them. The new kit points to the original files, so do not move or delete them after the conversion.

Existing `.cuekit` files are not overwritten. The kit is skipped and listed in the report.

## Supported formats

| Source | File | Notes |
|---|---|---|
| Battery 4 | `.nbkt` | |
| Battery 2 | `.kt2` | Not tested yet |
| Battery 1 | `.kit` | Not tested yet |
| Maschine | `.mxgrp` | Groups with samples. Pads and samples only |
| Ableton Live | `.adg` | Drum Racks with one sample per pad |
| Logic Pro EXS24 | `.exs` | Drum kits, no melodic instruments |
| Akai MPC500, MPC1000, MPC2500 | `.pgm` | |
| Newer Akai MPC models | `.xpm` | Drum programs, no keygroups |
| SFZ | `.sfz` | Drum kits, no melodic instruments |

Battery 3 (`.kt3`) is not supported.

## What is transferred

Where the source format provides it: samples, pad positions, MIDI notes, layers with velocity ranges, round robin, level, pan, tuning, amplitude envelope, sample start and end, reverse and choke groups.

Not transferred:

- Effects, filters, LFOs and sample loops. These settings stay at the cueDRUM defaults, so a converted kit can sound different from the original.
- More than 16 layers per pad. Extra layers are left out.
- Choke groups above 8.
- Encrypted samples from Ableton packs.
- Instruments without samples, such as synthesizers and plug-ins in a Maschine Group.

Some formats give the converter less to work with:

- **Maschine:** only pad order and samples are read. MIDI notes, levels, tuning, envelopes and velocity ranges are not.
- **Ableton Live:** only samples and MIDI notes are read. A rack with several samples per pad is not converted.
- **EXS24 and SFZ:** these formats have no pads. The lowest note goes to pad 1, and the other notes keep their distance to it.
- **Akai `.xpm`:** mute groups are not read.
- **SFZ:** random playback is not read.

If a sample cannot be found, the report names it.

## Command line

The converter also runs from the command line. This needs a build from source, see [BUILDING.md](BUILDING.md).

```sh
tools/cuemigrate.sh --output DIR kit.nbkt
tools/cuemigrate.sh --output DIR folder-with-kits
```

## Build from source

cueMIGRATE is written in Java and needs JDK 25 and [ConvertWithMoss](https://github.com/git-moss/ConvertWithMoss) 22.1.0. The steps are in [BUILDING.md](BUILDING.md).

## Report a bug

Open an [issue](https://github.com/GregSilverDEV/cueMIGRATE/issues) with your system, the source format and the matching lines from `Conversion_Report.txt`. The report can contain folder names from your computer, so check it before you post it. Please do not upload commercial kits or samples.

## Thank you

cueMIGRATE wouldn't have been possible without the great work of these people:

- [ConvertWithMoss](https://github.com/git-moss/ConvertWithMoss) by Jürgen Moßgraber reads Battery, EXS24, Akai MPC and SFZ.
- [NITools](https://github.com/joanroig/nitools) by Joan Roig (Moai Beats) is the basis for reading Maschine Groups.
- [SitalaConverter](https://github.com/decomposer/SitalaConverter) by Scott Wheeler is the basis for reading Ableton Drum Racks.

The app also uses [Tabler Icons](https://github.com/tabler/tabler-icons) by Paweł Kuna and the [Inter](https://github.com/rsms/inter) typeface by Rasmus Andersson.

## License

Copyright (C) 2026 Greg Silver, GSILVER Audio.

cueMIGRATE is released under the GNU General Public License, version 3 only (GPL-3.0-only). See [LICENSE](LICENSE). `AbletonDrumRackReader.java` is also available under the Mozilla Public License 2.0.

Third-party components keep their own licenses, listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The name GSILVER Audio is reserved, see [BRAND_ASSETS_NOTICE.md](assets/BRAND_ASSETS_NOTICE.md).

cueDRUM is a separate commercial product and is not part of this repository. Battery, Maschine, Ableton Live, Logic Pro, EXS24, Akai and MPC are trademarks of their owners. GSILVER Audio is not affiliated with them.
