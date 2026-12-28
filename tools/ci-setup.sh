#!/bin/sh
# cueMIGRATE
# Copyright (C) 2026 Greg Silver, GSILVER Audio
# SPDX-License-Identifier: GPL-3.0-only
# Downloads the pinned JDK, Maven, and ConvertWithMoss into the runner temp directory.
# Usage: tools/ci-setup.sh linux|windows
set -eu
OS="${1:-}"
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
DEST="${RUNNER_TEMP:-/tmp}/cuemigrate-ci"
if command -v cygpath >/dev/null 2>&1; then
  DEST=$(cygpath -u "$DEST")
fi
mkdir -p "$DEST"
case "$OS" in
  linux)
    curl -fL --retry 3 -o "$DEST/jdk.tar.gz" \
      "https://api.adoptium.net/v3/binary/version/jdk-25.0.5.1%2B2/linux/x64/jdk/hotspot/normal/eclipse?project=jdk"
    tar -xzf "$DEST/jdk.tar.gz" -C "$DEST"
    ;;
  windows)
    curl -fL --retry 3 -o "$DEST/jdk.zip" \
      "https://api.adoptium.net/v3/binary/version/jdk-25.0.5.1%2B2/windows/x64/jdk/hotspot/normal/eclipse?project=jdk"
    python -c "import zipfile,sys; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])" \
      "$(cygpath -w "$DEST/jdk.zip")" "$(cygpath -w "$DEST")"
    ;;
  *)
    echo "usage: tools/ci-setup.sh linux|windows" >&2
    exit 1
    ;;
esac
curl -fL --retry 3 -o "$DEST/maven.tar.gz" \
  https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.11/apache-maven-3.9.11-bin.tar.gz
tar -xzf "$DEST/maven.tar.gz" -C "$DEST"
JDK="$DEST/jdk-25.0.5.1+2"
if [ ! -d "$JDK" ]; then
  JDK=$(find "$DEST" -maxdepth 1 -type d -name 'jdk-*' | head -1)
fi
if [ ! -x "$JDK/bin/java" ] && [ ! -x "$JDK/bin/java.exe" ]; then
  echo "JDK layout not found under $DEST" >&2
  exit 1
fi
export JAVA_HOME="$JDK"
export PATH="$DEST/apache-maven-3.9.11/bin:$JAVA_HOME/bin:$PATH"
if [ ! -d "$DEST/ConvertWithMoss/.git" ]; then
  git clone https://github.com/git-moss/ConvertWithMoss.git "$DEST/ConvertWithMoss"
fi
git -C "$DEST/ConvertWithMoss" checkout 0ee1223429db21a95653a8b2fa79d5e52da01d12
( cd "$DEST/ConvertWithMoss" && mvn -DskipTests package )
cat > "$DEST/env.sh" << EOF
export JAVA_HOME='$JDK'
export CWM_HOME='$DEST/ConvertWithMoss'
export PATH='$DEST/apache-maven-3.9.11/bin:$JDK/bin':\$PATH
EOF
echo "JAVA_HOME=$JDK"
