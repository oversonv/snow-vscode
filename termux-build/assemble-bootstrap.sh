#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
. termux-build/prefix.env
OUT_DIR="${OUT_DIR:-$PWD/.build/output}"
ROOTFS="$OUT_DIR/bootstrap-rootfs"
REL_PREFIX="${TERMUX_PREFIX#/}"
BOOTSTRAP_ROOT="$ROOTFS/$REL_PREFIX"
rm -rf "$ROOTFS"
mkdir -p "$ROOTFS"
command -v dpkg-deb > /dev/null 2>&1 || { echo "ERROR: dpkg-deb is required to assemble the bootstrap" >&2; exit 1; }
mapfile -t debs < <(find "$OUT_DIR" -name '*.deb' -type f | sort)
[ ${#debs[@]} -gt 0 ] || { echo "ERROR: no .deb files under $OUT_DIR; run termux-build/build-packages.sh first" >&2; exit 1; }
echo "Extracting ${#debs[@]} packages"
for deb in "${debs[@]}"; do
  dpkg-deb -x "$deb" "$ROOTFS" || { echo "ERROR: failed to extract $deb" >&2; exit 1; }
done
[ -d "$BOOTSTRAP_ROOT/bin" ] || { echo "ERROR: extracted prefix $BOOTSTRAP_ROOT not found; deb payload layout unexpected" >&2; find "$ROOTFS" -maxdepth 4 -type d | head -20 >&2; exit 1; }
for probe in bash pkg apt dpkg node; do
  if [ ! -e "$BOOTSTRAP_ROOT/bin/$probe" ] && [ ! -L "$BOOTSTRAP_ROOT/bin/$probe" ]; then
    echo "ERROR: bin/$probe missing after extraction (package set incomplete)" >&2
    exit 1
  fi
done
mkdir -p "$BOOTSTRAP_ROOT/etc/apt/sources.list.d"
printf 'deb https://oversonv.github.io/vscodroid-bionic-build/ vscodroid main\n' > "$BOOTSTRAP_ROOT/etc/apt/sources.list.d/vscodroid.list" || { echo "ERROR: failed to write sources.list.d/vscodroid.list" >&2; exit 1; }
rm -f "$BOOTSTRAP_ROOT/SYMLINKS.txt"
find "$BOOTSTRAP_ROOT" -type l -print0 | while IFS= read -r -d '' link; do
  rel="${link#"$BOOTSTRAP_ROOT"/}"
  target="$(readlink "$link")"
  printf '%s←%s\n' "$target" "$rel" >> "$BOOTSTRAP_ROOT/SYMLINKS.txt" || { echo "ERROR: failed to record symlink $rel" >&2; exit 1; }
  rm -f "$link"
done
command -v zip > /dev/null 2>&1 || { echo "ERROR: zip is required to pack the bootstrap" >&2; exit 1; }
(cd "$BOOTSTRAP_ROOT" && zip -qr "$OUT_DIR/bootstrap-${TERMUX_ARCH}.zip" .) || { echo "ERROR: bootstrap zip failed" >&2; exit 1; }
sha256sum "$OUT_DIR/bootstrap-${TERMUX_ARCH}.zip" > "$OUT_DIR/bootstrap-${TERMUX_ARCH}.zip.sha256" || { echo "ERROR: checksum failed" >&2; exit 1; }
cp "$OUT_DIR/bootstrap-${TERMUX_ARCH}.zip.sha256" "$OUT_DIR/bootstrap.marker" || { echo "ERROR: marker write failed" >&2; exit 1; }
echo "Bootstrap ready: $OUT_DIR/bootstrap-${TERMUX_ARCH}.zip"
