#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
. termux-build/prefix.env
OUT_DIR="${OUT_DIR:-$PWD/.build/output}"
if [ -f "$OUT_DIR/bootstrap-aarch64.zip" ]; then
  sha256sum "$OUT_DIR/bootstrap-aarch64.zip" > "$OUT_DIR/bootstrap-aarch64.zip.sha256" || { echo "ERROR: checksum failed" >&2; exit 1; }
  cp "$OUT_DIR/bootstrap-aarch64.zip.sha256" "$OUT_DIR/bootstrap.marker" || { echo "ERROR: marker write failed" >&2; exit 1; }
  echo "Bootstrap already assembled in container: $OUT_DIR/bootstrap-aarch64.zip"
  exit 0
fi
bash termux-build/assemble-bootstrap.sh || { echo "ERROR: bootstrap assembly failed (run termux-build/build-packages.sh first)" >&2; exit 1; }
