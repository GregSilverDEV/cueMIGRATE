# Building cueMIGRATE

The scripts need a POSIX shell. On Windows, use Git Bash.

## Build from source

The command-line tool needs a full JDK 25 and an unmodified ConvertWithMoss 22.1.0 build. A JRE is not enough: the scripts compile with `javac`. Building ConvertWithMoss also needs Git and Apache Maven 3.9.11. The workspace uses the same JDK and the same ConvertWithMoss build. On macOS, `tools/prepare-gui-resources.sh` uses the Swift compiler from the Xcode command-line tools to rasterize the supplied SVGs. The command-line converter does not need Swift.

JavaFX is not installed separately. It is pulled in by the ConvertWithMoss build, at the version named in `THIRD_PARTY_NOTICES.md`.

## ConvertWithMoss

```sh
git clone https://github.com/git-moss/ConvertWithMoss.git
cd ConvertWithMoss
git checkout 0ee1223429db21a95653a8b2fa79d5e52da01d12
mvn -DskipTests package
```

`mvn package` writes `convertwithmoss-22.1.0.jar` and its runtime dependencies to `target/lib`.

## cueMIGRATE

Set `JAVA_HOME` to a JDK 25 installation and `CWM_HOME` to the ConvertWithMoss checkout.

```sh
export JAVA_HOME=/path/to/jdk-25
export CWM_HOME=/path/to/ConvertWithMoss
tools/cuemigrate.sh --output DIR directory
tools/cuemigrate-gui.sh
```

If `JAVA_HOME` or `CWM_HOME` is unset, the scripts exit with a message and do not start.

The scripts compile into `build/classes` and start `com.gsilveraudio.cuemigrate.Main` or `com.gsilveraudio.cuemigrate.gui.CueMigrateApp`. The command-line tool exits 0 when no kit fails. Warnings are not a failure.

`tools/gui-testbuild.sh` builds a macOS arm64 test bundle under `artifacts/testbuilds/`. It is optional.

## Tests

`ConversionRulesTest` checks path resolution, pad placement, output folders, and SFZ choke groups with synthetic files. It does not read a proprietary kit unless `CUEMIGRATE_MATRIX_KIT` or `CUEMIGRATE_UNKNOWN_KIT` is set.

Compile the converter first, then compile and run the test with the same JDK and ConvertWithMoss build:

```sh
export JAVA_HOME=/path/to/jdk-25
export CWM_HOME=/path/to/ConvertWithMoss
tools/cuemigrate.sh --help >/dev/null
"$JAVA_HOME/bin/javac" --release 25 \
  --module-path "$CWM_HOME/target/lib" \
  --add-modules de.mossgrabers.convertwithmoss,de.mossgrabers.uitools,javafx.controls \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.ni.battery=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.exs=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc1000=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.algorithm=ALL-UNNAMED \
  -cp build/classes \
  -d build/classes \
  src/test/java/com/gsilveraudio/cuemigrate/ConversionRulesTest.java
"$JAVA_HOME/bin/java" \
  --module-path "$CWM_HOME/target/lib" \
  --add-modules de.mossgrabers.convertwithmoss,de.mossgrabers.uitools \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.ni.battery=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.exs=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc1000=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.algorithm=ALL-UNNAMED \
  --add-opens de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.model.implementation=ALL-UNNAMED \
  -cp build/classes \
  com.gsilveraudio.cuemigrate.ConversionRulesTest
```

A successful run prints `ConversionRulesTest: ok`.

## Packages

`tools/package-release.sh` builds an unsigned 1.0.0 package with a bundled Temurin 25.0.5.1+2 runtime. Run it on the target platform, with `JAVA_HOME` and `CWM_HOME` set. Packaging also needs Git and curl. macOS needs `sips`, `iconutil`, and `hdiutil`. Windows needs Python, the .NET Framework C# compiler (`csc`), and Inno Setup 6. Linux downloads `appimagetool` while the package is built.

```sh
tools/package-release.sh mac
tools/package-release.sh windows
tools/package-release.sh linux
```

The results are `artifacts/release/mac/`, `artifacts/release/win/`, and `artifacts/release/linux/`. macOS produces `cueMIGRATE.app` and `cueMIGRATE-1.0.0-macOS-arm64.dmg`. Windows produces `cueMIGRATE-1.0.0-Windows-x64.exe` with Inno Setup 6, using upgrade id `420115f0-d6ad-4bca-ba25-a0e44e7b21bd`, plus the payload for a later local signing step. Linux produces `cueMIGRATE-1.0.0-Linux-x64.AppImage`. Each package contains the license texts and the corresponding source.

GitHub Actions workflow `Build cueMIGRATE` (`.github/workflows/build.yml`) runs the Windows x64 and Linux x64 jobs when started manually. It does not run on push, and it does not sign or publish a release. The macOS package is built locally.

`tools/ci-setup.sh` downloads Temurin `25.0.5.1+2`, Maven `3.9.11`, and ConvertWithMoss at `0ee1223429db21a95653a8b2fa79d5e52da01d12` into the runner temp directory. On a Mac without Swift, `tools/prepare-gui-resources.sh` uses the rasters in `packaging/icons/`, which are generated from the supplied SVGs.
