#!/bin/sh
# cueMIGRATE
# Copyright (C) 2026 Greg Silver, GSILVER Audio
# SPDX-License-Identifier: GPL-3.0-only
# Copies supplied assets into the classpath. The wordmark and app icon are rasters of the supplied SVGs.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
OUT="$ROOT/build/classes/gui"
mkdir -p "$OUT"
cp "$ROOT/assets/Inter/"*.ttf "$OUT/"
cp "$ROOT/assets/icons/"*.svg "$OUT/"
cp "$ROOT/assets/cueMIGRATE-App-Icon.svg" "$OUT/"
cp "$ROOT/src/main/resources/gui/cuemigrate.css" "$OUT/"
cp "$ROOT/LICENSE" "$OUT/LICENSE"
cp "$ROOT/THIRD_PARTY_NOTICES.md" "$OUT/THIRD_PARTY_NOTICES.md"

if [ "$(uname -s)" = Darwin ] && command -v swiftc >/dev/null 2>&1; then
SWIFT="/private/tmp/cuemigrate-svg-preview.swift"
BIN="/private/tmp/cuemigrate-svg-preview"
cat > "$SWIFT" << 'EOF'
import AppKit
import Foundation

let args = CommandLine.arguments
guard args.count >= 3 else { fputs("usage\n", stderr); exit(1) }
let src = URL(fileURLWithPath: args[1])
let dst = URL(fileURLWithPath: args[2])
let width = CGFloat(Double(args.count > 3 ? args[3] : "1024") ?? 1024)
let tint = args.count > 4 ? args[4] : ""
guard let image = NSImage(contentsOf: src) else { fputs("load failed\n", stderr); exit(2) }
let size = image.size
let scale = width / max(size.width, 1)
let height = max(size.height * scale, 1)
let out = NSImage(size: NSSize(width: width, height: height), flipped: false) { rect in
    image.draw(in: rect)
    return true
}
guard let tiff = out.tiffRepresentation, let rep = NSBitmapImageRep(data: tiff) else { fputs("bitmap failed\n", stderr); exit(3) }
if tint.count == 6, let rgb = Int(tint, radix: 16) {
    let red = CGFloat((rgb >> 16) & 0xff) / 255
    let green = CGFloat((rgb >> 8) & 0xff) / 255
    let blue = CGFloat(rgb & 0xff) / 255
    let w = rep.pixelsWide
    let h = rep.pixelsHigh
    for y in 0..<h {
        for x in 0..<w {
            guard var color = rep.colorAt(x: x, y: y) else { continue }
            if color.alphaComponent < 0.02 { continue }
            let alpha = color.alphaComponent
            color = NSColor(calibratedRed: red, green: green, blue: blue, alpha: alpha)
            rep.setColor(color, atX: x, y: y)
        }
    }
}
guard let png = rep.representation(using: .png, properties: [:]) else { fputs("png failed\n", stderr); exit(4) }
try png.write(to: dst)
EOF
swiftc -O -o "$BIN" "$SWIFT"
"$BIN" "$ROOT/assets/cueMIGRATE Logo.svg" "$OUT/wordmark.png" 1600 EEEEEE
"$BIN" "$ROOT/assets/cueMIGRATE-App-Icon.svg" "$OUT/app-icon.png" 1024
# macOS dock canvas. 1024 square, visible tile 824 centered, 100 px transparent margin.
# The supplied SVG is not modified. About still uses the full tile.
swift -e '
import AppKit
let tile = NSImage(contentsOfFile: CommandLine.arguments[1])!
let canvas = 1024
let side = 824
let out = NSImage(size: NSSize(width: canvas, height: canvas), flipped: false) { _ in
    let origin = CGFloat(canvas - side) / 2
    tile.draw(in: NSRect(x: origin, y: origin, width: CGFloat(side), height: CGFloat(side)),
              from: NSRect(origin: .zero, size: tile.size), operation: .sourceOver, fraction: 1)
    return true
}
let rep = NSBitmapImageRep(data: out.tiffRepresentation!)!
try rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: CommandLine.arguments[2]))
' "$OUT/app-icon.png" "$OUT/dock-icon.png"
else
  cp "$ROOT/packaging/icons/wordmark.png" "$OUT/wordmark.png"
  cp "$ROOT/packaging/icons/app-icon.png" "$OUT/app-icon.png"
  cp "$ROOT/packaging/icons/dock-icon.png" "$OUT/dock-icon.png"
fi
