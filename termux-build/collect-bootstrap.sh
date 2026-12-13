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
for probe in bash node git; do
  if [ ! -e "$DEST/bin/$probe" ] && [ ! -L "$DEST/bin/$probe" ]; then
    echo "ERROR: bin/$probe missing in assembled bootstrap" >&2
    ls "$DEST/bin" | head -30 >&2
    exit 1
  fi
done
cat > "$DEST/bin/snowman-update" <<'SNOWMAN_EOF'
#!/data/data/com.vscodroid.bionic/files/usr/bin/bash
set -eu
PREFIX_PATH="$(cd "$(dirname "$0")/.." && pwd)"
TAG="$(curl -fsSL https://api.github.com/repos/oversonv/snowman/releases/latest | sed -n 's/.*"tag_name": *"\([^"]*\)".*/\1/p' | head -n 1)"
[ -n "$TAG" ] || { echo "ERROR: could not resolve latest snowman release" >&2; exit 1; }
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
curl -fsSL "https://github.com/oversonv/snowman/releases/download/$TAG/snowman-android-arm64" -o "$TMP/snowman-android-arm64" || { echo "ERROR: snowman download failed" >&2; exit 1; }
curl -fsSL "https://github.com/oversonv/snowman/releases/download/$TAG/SHA256SUMS" -o "$TMP/SHA256SUMS" || { echo "ERROR: SHA256SUMS download failed" >&2; exit 1; }
cd "$TMP"
grep 'snowman-android-arm64' SHA256SUMS > sum.txt
sha256sum -c sum.txt > /dev/null || { echo "ERROR: snowman checksum mismatch" >&2; exit 1; }
install -m 0755 snowman-android-arm64 "$PREFIX_PATH/bin/snowman" || { echo "ERROR: snowman install failed" >&2; exit 1; }
echo "snowman $TAG installed to $PREFIX_PATH/bin/snowman"
SNOWMAN_EOF
chmod 0755 "$DEST/bin/snowman-update"
[ -x "$DEST/bin/snowman-update" ] || { echo "ERROR: bin/snowman-update missing in assembled bootstrap" >&2; exit 1; }
if [ -f "/src/android/app/src/main/assets/repo-key.gpg" ]; then
  mkdir -p "$DEST/share/snowman"
  cp "/src/android/app/src/main/assets/repo-key.gpg" "$DEST/share/snowman/snowpkg.gpg" || { echo "ERROR: failed to copy repo public key" >&2; exit 1; }
fi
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
