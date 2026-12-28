#!/bin/sh
# cueMIGRATE
# Copyright (C) 2026 Greg Silver, GSILVER Audio
# SPDX-License-Identifier: GPL-3.0-only
# Builds one unsigned distribution image.
# Usage: tools/package-release.sh mac|windows|linux
# JAVA_HOME and CWM_HOME select the JDK 25 runtime and ConvertWithMoss 22.1.0.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
TARGET="${1:-}"
if [ -z "${JAVA_HOME:-}" ]; then
  echo "JAVA_HOME is not set. Point it at a JDK 25 installation." >&2
  exit 1
fi
if [ -z "${CWM_HOME:-}" ]; then
  echo "CWM_HOME is not set. Point it at a ConvertWithMoss 22.1.0 checkout." >&2
  exit 1
fi
CWM="$CWM_HOME"
CWM_COMMIT=0ee1223429db21a95653a8b2fa79d5e52da01d12
export JAVA_HOME
export CWM_HOME

case "$TARGET" in
  mac|windows|linux) ;;
  *) echo "usage: tools/package-release.sh mac|windows|linux" >&2; exit 1 ;;
esac

case "$(uname -s)" in
  Darwin) HOST=mac ;;
  Linux) HOST=linux ;;
  MINGW*|MSYS*|CYGWIN*) HOST=windows ;;
  *) echo "unsupported host" >&2; exit 1 ;;
esac
if [ "$HOST" != "$TARGET" ]; then
  echo "this host is $HOST, not $TARGET" >&2
  exit 1
fi

case "$TARGET" in
  mac)
    [ "$(uname -m)" = arm64 ]
    OUT="$ROOT/artifacts/release/mac"
    APP="$OUT/cueMIGRATE.app"
    DMG="$OUT/cueMIGRATE-1.0.0-macOS-arm64.dmg"
    if [ -d "$APP" ] || [ -f "$DMG" ]; then
      echo "mac release already exists in $OUT" >&2
      exit 1
    fi
    ;;
  linux)
    [ "$(uname -m)" = x86_64 ]
    OUT="$ROOT/artifacts/release/linux"
    IMAGE="$OUT/cueMIGRATE-1.0.0-Linux-x64.AppImage"
    if [ -f "$IMAGE" ]; then
      echo "linux release already exists: $IMAGE" >&2
      exit 1
    fi
    ;;
  windows)
    case "$(cmd //c echo %PROCESSOR_ARCHITECTURE%)" in
      AMD64|amd64) ;;
      *) echo "Windows x64 required" >&2; exit 1 ;;
    esac
    OUT="$ROOT/artifacts/release/win"
    SETUP="$OUT/cueMIGRATE-1.0.0-Windows-x64.exe"
    if [ -f "$SETUP" ]; then
      echo "windows installer already exists: $SETUP" >&2
      exit 1
    fi
    ;;
esac

mkdir -p "$OUT"
"$ROOT/tools/prepare-gui-resources.sh"
"$ROOT/tools/cuemigrate.sh" --help >/dev/null

STAGE=$(mktemp -d "${TMPDIR:-/tmp}/cuemigrate-package.XXXXXX")
LEGAL="$STAGE/legal"
SRC="$LEGAL/corresponding-source"
mkdir -p "$SRC/maven" "$STAGE/app/lib"

"$JAVA_HOME/bin/jar" --create --file "$STAGE/app/cuemigrate.jar" -C "$ROOT/build/classes" .
cp "$CWM/target/lib/"*.jar "$STAGE/app/lib/"
cp -R "$JAVA_HOME/." "$STAGE/runtime/"

cp "$ROOT/LICENSE" "$LEGAL/LICENSE"
cp "$ROOT/THIRD_PARTY_NOTICES.md" "$LEGAL/THIRD_PARTY_NOTICES.md"
cp "$ROOT/assets/icons/Tabler-Icons-License.txt" "$LEGAL/Tabler-Icons-License.txt"
cp "$ROOT/assets/Inter/LICENSE.txt" "$LEGAL/Inter-OFL.txt"
cp "$ROOT/assets/BRAND_ASSETS_NOTICE.md" "$LEGAL/BRAND_ASSETS_NOTICE.md"
cp "$ROOT/distribution/LGPL-REPLACEMENT.md" "$LEGAL/LGPL-REPLACEMENT.md"
cp "$ROOT/distribution/licenses/"*.txt "$LEGAL/"

git -C "$ROOT" archive --format=tar.gz --output "$SRC/cueMIGRATE-1.0.0-source.tar.gz" HEAD
GOT=$(git -C "$CWM" rev-parse HEAD)
if [ "$GOT" != "$CWM_COMMIT" ]; then
  echo "CWM_HOME is $GOT, expected $CWM_COMMIT" >&2
  exit 1
fi
git -C "$CWM" archive --format=tar.gz --output "$SRC/ConvertWithMoss-0ee1223429db.tar.gz" HEAD
UITOOLS_COMMIT=cb432bb56a4cf0c8a97c8b92aa4445c3ed381ff1
UITOOLS=$(mktemp -d "${TMPDIR:-/tmp}/cuemigrate-uitools.XXXXXX")
git clone --quiet https://github.com/git-moss/UiTools.git "$UITOOLS"
git -C "$UITOOLS" checkout --quiet "$UITOOLS_COMMIT"
if ! git -C "$UITOOLS" show HEAD:pom.xml | grep -q '<version>2.0.8</version>'; then
  echo "UiTools $UITOOLS_COMMIT is not version 2.0.8" >&2
  exit 1
fi
git -C "$UITOOLS" archive --format=tar.gz --output "$SRC/UiTools-$UITOOLS_COMMIT.tar.gz" HEAD

fetch_sources() {
  group="$1"
  artifact="$2"
  version="$3"
  path=$(printf '%s' "$group" | tr '.' '/')
  url="https://repo1.maven.org/maven2/$path/$artifact/$version/$artifact-$version-sources.jar"
  dest="$SRC/maven/$artifact-$version-sources.jar"
  if ! curl -fsSL -o "$dest" "$url"; then
    rm -f "$dest"
    echo "$url" >> "$SRC/MAVEN-SOURCES-MISSING.txt"
  fi
}
fetch_sources com.github.trilarion java-vorbis-support 1.2.1
fetch_sources com.io7m.flannel com.io7m.flannel.core 1.0.0
fetch_sources info.picocli picocli 4.7.7
fetch_sources com.fasterxml.jackson.core jackson-databind 2.23.0
fetch_sources com.fasterxml.jackson.core jackson-core 2.23.0
fetch_sources com.fasterxml.jackson.core jackson-annotations 2.23
fetch_sources org.openjfx javafx-base 27.0.1.1
fetch_sources org.openjfx javafx-graphics 27.0.1.1
fetch_sources org.openjfx javafx-controls 27.0.1.1

cat > "$SRC/CORRESPONDING-SOURCE.md" << EOF
# Corresponding source for cueMIGRATE 1.0.0

This directory is next to the object code.

- \`cueMIGRATE-1.0.0-source.tar.gz\` is the cueMIGRATE source, GPL-3.0-only, including the build scripts. No patches are applied on top of that archive.
- \`ConvertWithMoss-0ee1223429db.tar.gz\` is unmodified ConvertWithMoss at \`0ee1223429db21a95653a8b2fa79d5e52da01d12\`, LGPL-3.0. Build it with JDK 25 and Maven 3.9: \`mvn -DskipTests package\`. The jars land in \`target/lib\`.
- \`UiTools-cb432bb56a4cf0c8a97c8b92aa4445c3ed381ff1.tar.gz\` is unmodified UiTools 2.0.8, LGPL-3.0, the commit whose pom matches the bundled \`uitools-2.0.8.jar\` (JavaFX 27, built 2026-09-18). Maven Central does not publish this artifact. Build it with JDK 25 and Maven 3.9: \`mvn -DskipTests package\`.
- \`maven/\` holds the published Maven source jars for the other bundled libraries when Maven Central provides them. Names that were not published are listed in \`MAVEN-SOURCES-MISSING.txt\`.
- OpenJFX 27.0.1.1, GPL-2.0 with the Classpath Exception: https://github.com/openjdk/jfx (branch \`jfx27\`, version 27.0.1.1). The platform native code is in that tree. The bundled native jar matches the package architecture.
- Eclipse Temurin 25.0.5.1+2, GPL-2.0 with the Classpath Exception: https://github.com/adoptium/temurin25-binaries/releases/tag/jdk-25.0.5.1%2B2
  The runtime copy in this package keeps its own \`legal/\` directory.

The jars in \`app/lib\` can be replaced. See \`../LGPL-REPLACEMENT.md\`.
EOF

if [ "$TARGET" = mac ]; then
  mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
  mv "$STAGE/runtime" "$APP/Contents/runtime"
  mv "$STAGE/app" "$APP/Contents/app"
  mv "$STAGE/legal" "$APP/Contents/Resources/legal"
  ICONDIR="$STAGE/icon.iconset"
  mkdir -p "$ICONDIR"
  ICON="$ROOT/packaging/icons/dock-icon.png"
  sips -z 16 16 "$ICON" --out "$ICONDIR/icon_16x16.png" >/dev/null
  sips -z 32 32 "$ICON" --out "$ICONDIR/icon_16x16@2x.png" >/dev/null
  sips -z 32 32 "$ICON" --out "$ICONDIR/icon_32x32.png" >/dev/null
  sips -z 64 64 "$ICON" --out "$ICONDIR/icon_32x32@2x.png" >/dev/null
  sips -z 128 128 "$ICON" --out "$ICONDIR/icon_128x128.png" >/dev/null
  sips -z 256 256 "$ICON" --out "$ICONDIR/icon_128x128@2x.png" >/dev/null
  sips -z 256 256 "$ICON" --out "$ICONDIR/icon_256x256.png" >/dev/null
  sips -z 512 512 "$ICON" --out "$ICONDIR/icon_256x256@2x.png" >/dev/null
  sips -z 512 512 "$ICON" --out "$ICONDIR/icon_512x512.png" >/dev/null
  cp "$ICON" "$ICONDIR/icon_512x512@2x.png"
  iconutil -c icns "$ICONDIR" -o "$APP/Contents/Resources/cueMIGRATE.icns"
  cat > "$APP/Contents/Info.plist" << 'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleName</key>
  <string>cueMIGRATE</string>
  <key>CFBundleDisplayName</key>
  <string>cueMIGRATE</string>
  <key>CFBundleIdentifier</key>
  <string>com.gsilveraudio.cuemigrate</string>
  <key>CFBundleVersion</key>
  <string>1.0.0</string>
  <key>CFBundleShortVersionString</key>
  <string>1.0.0</string>
  <key>CFBundleExecutable</key>
  <string>cueMIGRATE</string>
  <key>CFBundleIconFile</key>
  <string>cueMIGRATE</string>
  <key>CFBundlePackageType</key>
  <string>APPL</string>
  <key>LSMinimumSystemVersion</key>
  <string>12.0</string>
  <key>NSHighResolutionCapable</key>
  <true/>
</dict>
</plist>
EOF
  cat > "$APP/Contents/MacOS/cueMIGRATE" << 'EOF'
#!/bin/sh
set -eu
APP=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
LIB="$APP/app/lib"
exec "$APP/runtime/bin/java" \
  --enable-native-access=javafx.graphics \
  --module-path "$LIB" \
  --add-modules de.mossgrabers.convertwithmoss,de.mossgrabers.uitools,javafx.controls \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.ni.battery=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.exs=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc1000=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.algorithm=ALL-UNNAMED \
  --add-opens de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.model.implementation=ALL-UNNAMED \
  -cp "$APP/app/cuemigrate.jar" \
  com.gsilveraudio.cuemigrate.gui.CueMigrateApp "$@"
EOF
  chmod +x "$APP/Contents/MacOS/cueMIGRATE"
  DMGROOT="$STAGE/dmg"
  mkdir -p "$DMGROOT"
  cp -R "$APP" "$DMGROOT/"
  ln -s /Applications "$DMGROOT/Applications"
  hdiutil create -volname cueMIGRATE -srcfolder "$DMGROOT" -format UDZO "$DMG"
  echo "$APP"
  echo "$DMG"
fi

if [ "$TARGET" = linux ]; then
  APPDIR="$STAGE/cueMIGRATE.AppDir"
  mkdir -p "$APPDIR/usr/lib"
  mv "$STAGE/runtime" "$APPDIR/usr/lib/runtime"
  mv "$STAGE/app" "$APPDIR/usr/lib/app"
  mv "$STAGE/legal" "$APPDIR/usr/lib/legal"
  cp "$ROOT/packaging/icons/app-icon.png" "$APPDIR/cueMIGRATE.png"
  cp "$ROOT/packaging/icons/app-icon.png" "$APPDIR/.DirIcon"
  cat > "$APPDIR/com.gsilveraudio.cuemigrate.desktop" << 'EOF'
[Desktop Entry]
Name=cueMIGRATE
Comment=Convert drum kits to cueDRUM presets
Exec=cueMIGRATE
Icon=cueMIGRATE
Type=Application
Categories=AudioVideo;Audio;
StartupWMClass=com.gsilveraudio.cuemigrate
X-AppImage-Name=cueMIGRATE
EOF
  cat > "$APPDIR/AppRun" << 'EOF'
#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
LIB="$HERE/usr/lib/app/lib"
exec "$HERE/usr/lib/runtime/bin/java" \
  --enable-native-access=javafx.graphics \
  --module-path "$LIB" \
  --add-modules de.mossgrabers.convertwithmoss,de.mossgrabers.uitools,javafx.controls \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.ni.battery=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.exs=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc1000=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.algorithm=ALL-UNNAMED \
  --add-opens de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.model.implementation=ALL-UNNAMED \
  -cp "$HERE/usr/lib/app/cuemigrate.jar" \
  com.gsilveraudio.cuemigrate.gui.CueMigrateApp "$@"
EOF
  chmod +x "$APPDIR/AppRun"
  TOOL="$STAGE/appimagetool-x86_64.AppImage"
  curl -fsSL -o "$TOOL" https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-x86_64.AppImage
  chmod +x "$TOOL"
  ARCH=x86_64 APPIMAGE_EXTRACT_AND_RUN=1 "$TOOL" "$APPDIR" "$IMAGE"
  echo "$IMAGE"
fi

if [ "$TARGET" = windows ]; then
  PAYLOAD="$OUT/payload"
  if [ -d "$PAYLOAD" ]; then
    echo "windows payload already exists: $PAYLOAD" >&2
    exit 1
  fi
  mkdir -p "$PAYLOAD"
  mv "$STAGE/runtime" "$PAYLOAD/runtime"
  mv "$STAGE/app" "$PAYLOAD/app"
  mv "$STAGE/legal" "$PAYLOAD/legal"
  python "$ROOT/tools/png_to_ico.py" "$ROOT/packaging/icons/app-icon.png" "$STAGE/cueMIGRATE.ico"
  cat > "$STAGE/Launcher.cs" << 'EOF'
using System;
using System.Diagnostics;
using System.IO;
using System.Text;

class Program
{
    static string Quote(string value)
    {
        return "\"" + value.Replace("\"", "\\\"") + "\"";
    }

    static int Main(string[] args)
    {
        string dir = AppDomain.CurrentDomain.BaseDirectory;
        string java = Path.Combine(dir, "runtime", "bin", "javaw.exe");
        string lib = Path.Combine(dir, "app", "lib");
        string jar = Path.Combine(dir, "app", "cuemigrate.jar");
        var line = new StringBuilder();
        line.Append("--enable-native-access=javafx.graphics ");
        line.Append("--module-path ").Append(Quote(lib)).Append(' ');
        line.Append("--add-modules de.mossgrabers.convertwithmoss,de.mossgrabers.uitools,javafx.controls ");
        line.Append("--add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.ni.battery=ALL-UNNAMED ");
        line.Append("--add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.exs=ALL-UNNAMED ");
        line.Append("--add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc1000=ALL-UNNAMED ");
        line.Append("--add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc=ALL-UNNAMED ");
        line.Append("--add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.algorithm=ALL-UNNAMED ");
        line.Append("--add-opens de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.model.implementation=ALL-UNNAMED ");
        line.Append("-cp ").Append(Quote(jar)).Append(' ');
        line.Append("com.gsilveraudio.cuemigrate.gui.CueMigrateApp");
        foreach (string arg in args)
            line.Append(' ').Append(Quote(arg));
        var start = new ProcessStartInfo();
        start.FileName = java;
        start.Arguments = line.ToString();
        start.WorkingDirectory = dir;
        start.UseShellExecute = false;
        start.CreateNoWindow = true;
        Process process = Process.Start(start);
        if (process == null)
            return 1;
        process.WaitForExit();
        return process.ExitCode;
    }
}
EOF
  CSC="/c/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
  if [ ! -f "$CSC" ]; then
    CSC="/c/Windows/Microsoft.NET/Framework/v4.0.30319/csc.exe"
  fi
  MSYS2_ARG_CONV_EXCL='*' "$CSC" /nologo /target:winexe /win32icon:"$(cygpath -w "$STAGE/cueMIGRATE.ico")" \
    /out:"$(cygpath -w "$PAYLOAD/cueMIGRATE.exe")" "$(cygpath -w "$STAGE/Launcher.cs")"
  mkdir -p "$OUT/installer"
  cp "$ROOT/tools/innosetup/cueMIGRATE.iss" "$OUT/installer/cueMIGRATE.iss"
  cp "$STAGE/cueMIGRATE.ico" "$OUT/installer/cueMIGRATE.ico"
  ISCC="/c/Program Files (x86)/Inno Setup 6/ISCC.exe"
  if [ ! -f "$ISCC" ]; then
    echo "Inno Setup 6 is not available. Payload is in $PAYLOAD" >&2
    exit 1
  fi
  MSYS2_ARG_CONV_EXCL='*' "$ISCC" "/DPayload=$(cygpath -w "$PAYLOAD")" "/DOutputDir=$(cygpath -w "$OUT")" \
    "/DIcon=$(cygpath -w "$OUT/installer/cueMIGRATE.ico")" \
    "$(cygpath -w "$ROOT/tools/innosetup/cueMIGRATE.iss")"
  echo "$SETUP"
  echo "$PAYLOAD"
fi
