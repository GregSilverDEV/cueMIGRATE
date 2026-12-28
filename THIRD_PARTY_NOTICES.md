# Third-party notices

cueMIGRATE is Copyright (C) 2026 Greg Silver, GSILVER Audio, and is released under the GNU General Public License version 3 only (GPL-3.0-only). The program is the Java source in `src/`, the stylesheet in `src/main/resources/gui/cuemigrate.css`, and the scripts in `tools/`. They were written for this project.

The cueMIGRATE wordmark (`assets/cueMIGRATE Logo.svg`), the product symbol, and the application icon (`assets/cueMIGRATE-App-Icon.svg`) are part of this program and are released under the same GPL-3.0-only terms. The header shows the words GSILVER Audio as text. There is no separate GSILVER Audio logo file. See `assets/BRAND_ASSETS_NOTICE.md`.

The name GSILVER Audio is reserved. These notices do not grant a trademark license for that name.

Third-party components keep their own licenses. Those licenses are not narrowed here, and the components are not relicensed under the GPL-3.0.

cueDRUM is a separate proprietary program. None of its source is included here. `.cuekit` files are ordinary preset data.

This repository does not copy ConvertWithMoss. At build and run time it links the unmodified library built from the commit below. That library stays under the LGPL-3.0. A binary distribution of cueMIGRATE must ship the corresponding source of cueMIGRATE and of this linked library, and must keep these notices.

## ConvertWithMoss

- Project: ConvertWithMoss
- Repository: https://github.com/git-moss/ConvertWithMoss
- Commit: `0ee1223429db21a95653a8b2fa79d5e52da01d12` (version 22.1.0, 2026-12-10)
- License: GNU Lesser General Public License version 3
- Copyright: Jürgen Moßgraber, 2019–2026
- Use: unmodified. `BatteryDetector.readSource` supplies the Battery 4 kit, groups, zones, sample files, MIDI notes, gain, pan, tuning, velocity, play logic, one-shot, choke, reverse, trim, and envelope. `EXS24Detector.readSource` supplies Logic EXS24 groups and zones, key ranges, velocity, gain, pan, tuning, play logic, one-shot, reverse, trim, and the amplitude envelope. `AkaiMPC1000Program` and `AkaiMPC1000Detector.readSource` supply MPC500, MPC1000, and MPC2500 drum programs: 64 pads, the MIDI note of each pad, up to four samples, velocity, gain, pan, tuning, one-shot, mute group, and the amplitude envelope. `MPCModernDetector.readSource` supplies modern sample-based MPC drum programs (`.xpm`): layers, velocity, play logic, one-shot, gain, pan, tuning, amplitude envelope, and trim. The pad number is taken from the same pad-note map the detector applies before the public zone keeps only the MIDI note. This reader does not supply mute groups. cueMIGRATE does not pass `.xpj`, `.xty`, or pattern files to it. `SfzDetector.readSource` supplies sample-based SFZ files: groups and regions after inheritance, key ranges, velocity, round-robin, one-shot, exclusive group, gain, pan, tuning, reverse, trim, and the amplitude envelope. This reader does not supply random playback. cueMIGRATE does not change this code.
- Own changes: none inside the library. cueMIGRATE maps the public model onto `.cuekit` and ignores the category default envelope that ConvertWithMoss would otherwise apply. For an MPC one-shot, PGM or XPM, whose amplitude envelope uses a hold stage before the fade, that hold is not written as sustain 0. The same applies to an SFZ one-shot. cueDRUM has no hold stage, so the neutral cueDRUM envelope is kept and the sample is not cut short. Decay mode Start remains an ADSR with sustain 0. SFZ hold is otherwise not written. An SFZ exclusive group becomes a cueDRUM choke group only when at least two pads share it. Those shared groups are numbered from 1 in ascending reader id, at most 8. A group used by one note only cuts that note and is not written. The SFZ group number is not copied. An `off_by` that differs from `group` is not supplied by this reader and is not turned into a choke group.

The following libraries are loaded because ConvertWithMoss requires them. cueMIGRATE does not call them directly.

## uitools

- Project: uitools
- Coordinates: `de.mossgrabers:uitools:2.0.8`
- Repository: https://github.com/git-moss/uitools
- License: GNU Lesser General Public License version 3. The text is `distribution/licenses/LGPL-3.0.txt`.
- Copyright: Jürgen Moßgraber
- Use: unmodified transitive dependency. Message lookup only.
- Own changes: none

## java-vorbis-support

- Project: java-vorbis-support
- Coordinates: `com.github.trilarion:java-vorbis-support:1.2.1`
- Repository: https://github.com/Trilarion/java-vorbis-support
- License: GNU Lesser General Public License version 3. The text is `distribution/licenses/LGPL-3.0.txt`. Based on JOrbis, VorbisSPI, and Tritonus-Share, which were published under LGPL-2.1 or later. That text is `distribution/licenses/LGPL-2.1.txt`.
- Use: unmodified transitive audio dependency.
- Own changes: none

## flannel

- Project: com.io7m.flannel.core
- Coordinates: `com.io7m.flannel:com.io7m.flannel.core:1.0.0`
- Project page: https://www.io7m.com/software/flannel/
- License: the published POM for 1.0.0 names LGPL-2.1 and Apache-2.0. The texts are `distribution/licenses/LGPL-2.1.txt` (the file published at https://www.io7m.com/license/lgpl-2.1.txt) and `distribution/licenses/Apache-2.0.txt`.
- Use: unmodified transitive FLAC dependency. The jar contains the javaFlacEncoder classes under those project licenses.
- Own changes: none

## picocli

- Project: picocli
- Coordinates: `info.picocli:picocli:4.7.7`
- Repository: https://github.com/remkop/picocli
- License: Apache License 2.0. The text is `distribution/licenses/Apache-2.0.txt`.
- Use: unmodified transitive dependency of the ConvertWithMoss module. The cueMIGRATE command line does not use picocli.
- Own changes: none

## Jackson

- Project: jackson-databind, jackson-core, jackson-annotations
- Coordinates: `com.fasterxml.jackson.core:jackson-databind:2.23.0`, `jackson-core:2.23.0`, `jackson-annotations:2.23`
- License: Apache License 2.0. The text is `distribution/licenses/Apache-2.0.txt`. Each unmodified jar also keeps its own `META-INF/LICENSE` and `META-INF/NOTICE`, including the FastDoubleParser and Schubfach notices inside jackson-core.
- Copyright: FasterXML
- Use: unmodified transitive dependency.
- Own changes: none

## NITools

- Project: NITools
- Repository: https://github.com/joanroig/nitools
- Commit: `c4a88f81a5d31d1826bd67d2bab0464cfc236b62`
- License: GNU General Public License version 3
- Copyright: Moai Beats (Joan Roig), as stated by the project
- Use: Java port of the Maschine Group reader, plus the Battery 4 matrix size from `src/formats/battery.py` (`parse_battery`, only `rows` and `columns`) and `decompress_fastlz` from `src/formats/ni_container.py`. The ported reader files are `src/formats/ni_container.py` (`read_container`, `decompress_fastlz`), `src/formats/portable_archive.py`, `src/formats/maschine_schema.py`, `src/formats/maschine.py` (`parse_maschine`, `project`, `sample_references`), `src/formats/sample_paths.py` (`reference_root`, `resolve_sample_path`), and the grid-size prefix of `src/formats/battery.py`.
- Not ported: the GUI, audio rendering, VST hosting, project patching, and the Battery cell, zone, and path tables. No Python runtime is used.
- Own changes: the port is a translation to Java in `NiContainer`, `FastLz`, `BatteryMatrix`, `PortableArchive`, `MaschineArchive`, and `MaschineGroupReader`. `BatteryMatrix` stops at the two grid integers. It does not read cells or samples. Zone parameters that NITools marks `not_decoded` are not decoded here either. cueMIGRATE maps pad order and resolved sample paths onto the existing `.cuekit` writer. A kit record this schema does not recognize leaves the matrix unknown.

The Java port is a derivative of that GPL-3.0 code. cueMIGRATE distributes the port under GPL-3.0-only. The GPL-3.0 text is in `LICENSE`. The upstream copyright and provenance lines in the ported files stay as written.

## SitalaConverter

- Project: SitalaConverter
- Repository: https://github.com/decomposer/SitalaConverter
- Commit: `215f1d24070a148bd4ac2646dc5ee3ce294e999d`
- License: Mozilla Public License 2.0. The text is `distribution/licenses/MPL-2.0.txt`. The upstream sources are not marked Incompatible With Secondary Licenses, so MPL-2.0 section 3.3 allows GPL-3.0-or-later as a secondary license. `AbletonDrumRackReader.java` carries both notices.
- Copyright: Scott Wheeler
- Use: Java port of the drum-rack reader in `Source/AbletonDeviceGroupReader.cpp`. The ported functions are `isCompressed`, `getSamples`, `processElements`, `readRelativePathFromElement`, and `isSampleEncrypted`: gzip detection, the XML walk, `SampleRef` relative paths, `ReceivingNote` values, and the encrypted-sample marker at offset 24. Document order pairs a sample with a note only when the two lists have the same length.
- Not ported: the JUCE application, the Sitala kit writer, audio decoding, and `resolveRelative` (the walk from the preset directory to the filesystem root). No JUCE runtime is used. Paths go through `SamplePathResolver`. The MIDI note is the upstream sort key `128 - ReceivingNote`. Each sample stays with that note. Pad position is the distance from the lowest MIDI note. Encrypted samples are reported and not decoded.
- Own changes: the port is a translation to Java in `AbletonDrumRackReader`. It maps the paired paths and notes onto the existing `.cuekit` writer and `SamplePathResolver`.

## JavaFX

- Project: OpenJFX
- Coordinates: `org.openjfx:javafx-controls:27.0.1.1` and the matching base and graphics jars. The build also pulls the native jar for the target platform: `mac-aarch64`, `win`, or `linux-x64`.
- License: GNU General Public License version 2 with the Classpath Exception. The text shipped with OpenJFX 27 is `distribution/licenses/GPL-2.0-with-Classpath-Exception.txt`.
- Use: required on the module path by ConvertWithMoss. The workspace uses the same modules.
- Own changes: none

## Tabler Icons

- Project: Tabler Icons
- Repository: https://github.com/tabler/tabler-icons
- License: MIT License
- Copyright: Copyright (c) 2020-2026 Paweł Kuna
- Files: `assets/icons/folder-plus.svg`, `assets/icons/folder.svg`, `assets/icons/menu-2.svg`, `assets/icons/file-plus.svg`
- Use: the four outline icons in the workspace. The SVG class names are `icon-tabler-folder-plus`, `icon-tabler-folder`, `icon-tabler-menu-2`, and `icon-tabler-file-plus`. The files were not redrawn.
- Own changes: none

The full MIT license text, as published at https://github.com/tabler/tabler-icons/blob/main/LICENSE, is stored unchanged in `assets/icons/Tabler-Icons-License.txt`. The icons stay under that license. They are not relicensed under the GPL-3.0. A built application copies this file to `Contents/Resources/legal/`.

## Inter

- Project: Inter
- Repository: https://github.com/rsms/inter
- Files: `assets/Inter/Inter-Regular.ttf`, `assets/Inter/Inter-Medium.ttf`, `assets/Inter/Inter-SemiBold.ttf`
- License: SIL Open Font License, Version 1.1
- Copyright: Copyright (c) 2016 The Inter Project Authors (https://github.com/rsms/inter)
- Use: embedded for the workspace. The files were not modified.
- Own changes: none

The copyright notice and the full SIL Open Font License 1.1 text are in `assets/Inter/LICENSE.txt`. The font stays under that license. It is not relicensed under the GPL-3.0. OFL 1.1 allows the font to be bundled with software when that notice and license are included.

## Eclipse Temurin

- Project: Eclipse Temurin
- Version: 25.0.5.1+2
- Source: https://github.com/adoptium/temurin25-binaries/releases/tag/jdk-25.0.5.1%2B2
- License: GNU General Public License version 2 with the Classpath Exception, plus the additional notices in the runtime
- Use: the bundled runtime. A package copies this JDK and keeps its `legal/` directory unchanged. The user does not install Java separately.
- Own changes: none

## Distribution packages

A package copies `LICENSE`, `THIRD_PARTY_NOTICES.md`, `distribution/licenses/`, the Tabler and Inter license files, `BRAND_ASSETS_NOTICE.md`, and `distribution/LGPL-REPLACEMENT.md` into its `legal/` directory. It also places the corresponding source beside the object code: the cueMIGRATE source archive, the ConvertWithMoss archive at the commit above, and the published Maven source jars. `tools/package-release.sh` builds that directory. The LGPL jars stay as separate files under `app/lib` so they can be replaced.
