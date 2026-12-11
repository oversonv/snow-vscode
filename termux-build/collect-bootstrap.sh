#!/usr/bin/env bash
set -eu
PREFIX_PATH="${PREFIX_PATH:?PREFIX_PATH must be set}"
TOPDIR="${TERMUX_TOPDIR:-/home/builder/.termux-build}"
DEST="${DEST:-/output/bootstrap-rootfs}"
rm -rf "$DEST"
mkdir -p "$DEST"
found=0
while IFS= read -r dir; do
  cp -a "$dir/." "$DEST/" || { echo "ERROR: failed to copy $dir" >&2; exit 1; }
  found=$((found + 1))
done < <(find "$TOPDIR" -type d -path "*/massage/$PREFIX_PATH")
[ "$found" -gt 0 ] || { echo "ERROR: no massage trees found under $TOPDIR" >&2; exit 1; }
echo "Collected $found massage trees"
for probe in bash pkg apt dpkg node; do
  if [ ! -e "$DEST/bin/$probe" ] && [ ! -L "$DEST/bin/$probe" ]; then
    echo "ERROR: bin/$probe missing in assembled bootstrap" >&2
    ls "$DEST/bin" | head -30 >&2
    exit 1
  fi
done
mkdir -p "$DEST/etc/apt/sources.list.d"
printf 'deb https://oversonv.github.io/vscodroid-bionic-build/ vscodroid main\n' > "$DEST/etc/apt/sources.list.d/vscodroid.list" || { echo "ERROR: failed to write sources.list.d/vscodroid.list" >&2; exit 1; }
rm -f "$DEST/SYMLINKS.txt"
find "$DEST" -type l -print0 | while IFS= read -r -d '' link; do
  rel="${link#"$DEST"/}"
  target="$(readlink "$link")"
  printf '%s←%s\n' "$target" "$rel" >> "$DEST/SYMLINKS.txt" || { echo "ERROR: failed to record symlink $rel" >&2; exit 1; }
  rm -f "$link"
done
cd "$DEST"
zip -qr /output/bootstrap-aarch64.zip . || { echo "ERROR: bootstrap zip failed" >&2; exit 1; }
cd /output
sha256sum bootstrap-aarch64.zip > bootstrap-aarch64.zip.sha256 || { echo "ERROR: checksum failed" >&2; exit 1; }
cp bootstrap-aarch64.zip.sha256 bootstrap.marker || { echo "ERROR: marker write failed" >&2; exit 1; }
echo "Bootstrap assembled in container: /output/bootstrap-aarch64.zip"
