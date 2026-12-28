#!/bin/sh
# cueMIGRATE
# Copyright (C) 2026 Greg Silver, GSILVER Audio
# SPDX-License-Identifier: GPL-3.0-only
# macOS arm64 test build. The bundled runtime is a copy of JAVA_HOME.
# A JDK without jmods cannot be reduced with jlink, so the runtime is copied whole.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
if [ -z "${JAVA_HOME:-}" ]; then
  echo "JAVA_HOME is not set. Point it at a JDK 25 installation." >&2
  exit 1
fi
if [ -z "${CWM_HOME:-}" ]; then
  echo "CWM_HOME is not set. Point it at a ConvertWithMoss 22.1.0 checkout." >&2
  exit 1
fi
CWM="$CWM_HOME"
NAME="${1:-cueMIGRATE-macOS-arm64}"
DEST="$ROOT/artifacts/testbuilds/$NAME"
APP="$DEST/cueMIGRATE.app"
WORK=/private/tmp/cuemigrate-jpackage
export JAVA_HOME

if [ -x "$APP/Contents/MacOS/cueMIGRATE" ]; then
  echo "Testbuild already exists: $APP" >&2
  exit 1
fi

"$ROOT/tools/prepare-gui-resources.sh"
"$ROOT/tools/cuemigrate.sh" --help >/dev/null

rm -rf "$WORK"
mkdir -p "$WORK/icon.iconset" "$APP/Contents/MacOS" "$APP/Contents/Resources/legal" "$APP/Contents/app/lib" "$APP/Contents/runtime"
"$JAVA_HOME/bin/jar" --create --file "$APP/Contents/app/cuemigrate.jar" -C "$ROOT/build/classes" .
cp "$CWM/target/lib/"*.jar "$APP/Contents/app/lib/"
cp -R "$JAVA_HOME/." "$APP/Contents/runtime/"
cp "$ROOT/LICENSE" "$APP/Contents/Resources/legal/LICENSE"
cp "$ROOT/THIRD_PARTY_NOTICES.md" "$APP/Contents/Resources/legal/THIRD_PARTY_NOTICES.md"
cp "$ROOT/assets/icons/Tabler-Icons-License.txt" "$APP/Contents/Resources/legal/Tabler-Icons-License.txt"
cp "$ROOT/assets/Inter/LICENSE.txt" "$APP/Contents/Resources/legal/Inter-OFL.txt"
cp "$ROOT/assets/BRAND_ASSETS_NOTICE.md" "$APP/Contents/Resources/legal/BRAND_ASSETS_NOTICE.md"

# 1024 canvas, visible tile 824 centered, 100 px margin.
ICON="$ROOT/build/classes/gui/dock-icon.png"
sips -z 16 16 "$ICON" --out "$WORK/icon.iconset/icon_16x16.png" >/dev/null
sips -z 32 32 "$ICON" --out "$WORK/icon.iconset/icon_16x16@2x.png" >/dev/null
sips -z 32 32 "$ICON" --out "$WORK/icon.iconset/icon_32x32.png" >/dev/null
sips -z 64 64 "$ICON" --out "$WORK/icon.iconset/icon_32x32@2x.png" >/dev/null
sips -z 128 128 "$ICON" --out "$WORK/icon.iconset/icon_128x128.png" >/dev/null
sips -z 256 256 "$ICON" --out "$WORK/icon.iconset/icon_128x128@2x.png" >/dev/null
sips -z 256 256 "$ICON" --out "$WORK/icon.iconset/icon_256x256.png" >/dev/null
sips -z 512 512 "$ICON" --out "$WORK/icon.iconset/icon_256x256@2x.png" >/dev/null
sips -z 512 512 "$ICON" --out "$WORK/icon.iconset/icon_512x512.png" >/dev/null
cp "$ICON" "$WORK/icon.iconset/icon_512x512@2x.png"
iconutil -c icns "$WORK/icon.iconset" -o "$APP/Contents/Resources/cueMIGRATE.icns"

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
echo "$APP"
