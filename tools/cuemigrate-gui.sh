#!/bin/sh
# cueMIGRATE
# Copyright (C) 2026 Greg Silver, GSILVER Audio
# SPDX-License-Identifier: GPL-3.0-only
# Compiles and opens the workspace.
# JAVA_HOME and CWM_HOME must be set.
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
MODULE_PATH="$CWM/target/lib"
export JAVA_HOME

"$ROOT/tools/prepare-gui-resources.sh"

"$JAVA_HOME/bin/javac" --release 25 \
  --module-path "$MODULE_PATH" \
  --add-modules de.mossgrabers.convertwithmoss,de.mossgrabers.uitools,javafx.controls \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.ni.battery=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.exs=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc1000=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.algorithm=ALL-UNNAMED \
  -d "$ROOT/build/classes" \
  "$ROOT"/src/main/java/com/gsilveraudio/cuemigrate/*.java \
  "$ROOT"/src/main/java/com/gsilveraudio/cuemigrate/gui/*.java

exec "$JAVA_HOME/bin/java" \
  --enable-native-access=javafx.graphics \
  --module-path "$MODULE_PATH" \
  --add-modules de.mossgrabers.convertwithmoss,de.mossgrabers.uitools,javafx.controls \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.ni.battery=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.exs=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc1000=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.format.akai.mpc=ALL-UNNAMED \
  --add-exports de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.algorithm=ALL-UNNAMED \
  --add-opens de.mossgrabers.convertwithmoss/de.mossgrabers.convertwithmoss.core.model.implementation=ALL-UNNAMED \
  -cp "$ROOT/build/classes" \
  com.gsilveraudio.cuemigrate.gui.CueMigrateApp "$@"
