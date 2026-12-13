#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
. termux-build/prefix.env
TERMUX_PACKAGES_DIR="${TERMUX_PACKAGES_DIR:-$PWD/.build/termux-packages}"
OUT_DIR="${OUT_DIR:-$PWD/.build/output}"
mkdir -p "$OUT_DIR"
[ -d "$TERMUX_PACKAGES_DIR/packages" ] || { echo "ERROR: $TERMUX_PACKAGES_DIR not found; clone termux-packages there" >&2; exit 1; }
bash termux-build/apply-patches.sh || exit 1
python3 termux-build/compute-closure.py "$TERMUX_PACKAGES_DIR" termux-build/packages-seed.txt "$OUT_DIR/build-list.txt" > "$OUT_DIR/closure.txt" || { echo "ERROR: dependency closure computation failed" >&2; exit 1; }
if [ $# -gt 0 ]; then
  printf '%s\n' "$@" > "$OUT_DIR/requested.txt"
else
  cp "$OUT_DIR/build-list.txt" "$OUT_DIR/requested.txt"
fi
cp "$OUT_DIR/requested.txt" "$TERMUX_PACKAGES_DIR/requested.txt" || { echo "ERROR: failed to stage requested package list" >&2; exit 1; }
command -v docker > /dev/null 2>&1 || { echo "ERROR: docker is required" >&2; exit 1; }
docker run --rm --privileged --device /dev/fuse \
  --volume "$TERMUX_PACKAGES_DIR:/home/builder/termux-packages" \
  --volume "$OUT_DIR:/output" \
  --volume "$PWD:/src" \
  ghcr.io/termux/package-builder \
  bash -c 'cd /home/builder/termux-packages && HOME=/home/builder TERMUX_TOPDIR=/home/builder/.termux-build; for pkg in $(cat requested.txt); do ./build-package.sh -a "$0" -o /output "$pkg" || echo "WARN: build failed for $pkg (continuing)" >&2; done; PREFIX_PATH="${1#/}" bash /src/termux-build/collect-bootstrap.sh' "$TERMUX_ARCH" "$TERMUX_PREFIX" \
  || { echo "ERROR: package build failed; see Docker output above" >&2; exit 1; }
echo "Built packages are in $OUT_DIR"
