#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
. termux-build/prefix.env
OUT_DIR="${OUT_DIR:-$PWD/.build/output}"
REPO_DIR="${REPO_DIR:-$PWD/.build/apt-repo}"
KEY_FILE="${REPO_SIGNING_KEY:-$PWD/.build/repo-signing.key}"
command -v gpg > /dev/null 2>&1 || { echo "ERROR: gpg is required to sign the apt repository" >&2; exit 1; }
mkdir -p "$REPO_DIR/dists/vscodroid/main/binary-${TERMUX_ARCH}" "$REPO_DIR/pool/main"
find "$OUT_DIR" -maxdepth 1 -name '*.deb' -print0 | while IFS= read -r -d '' deb; do cp "$deb" "$REPO_DIR/pool/main/" || { echo "ERROR: failed to copy $deb" >&2; exit 1; }; done
[ -n "$(find "$REPO_DIR/pool/main" -maxdepth 1 -name '*.deb' -print -quit)" ] || { echo "ERROR: no .deb files in $OUT_DIR; run termux-build/build-packages.sh first" >&2; exit 1; }
command -v dpkg-scanpackages > /dev/null 2>&1 || { echo "ERROR: dpkg-scanpackages (dpkg-dev) is required" >&2; exit 1; }
(cd "$REPO_DIR" && dpkg-scanpackages pool/main > "dists/vscodroid/main/binary-${TERMUX_ARCH}/Packages") || { echo "ERROR: Packages generation failed" >&2; exit 1; }
(cd "$REPO_DIR/dists/vscodroid/main/binary-${TERMUX_ARCH}" && gzip -9fk Packages) || { echo "ERROR: Packages.gz failed" >&2; exit 1; }
RELEASE="$REPO_DIR/dists/vscodroid/Release"
{
  echo "Origin: VSCodroid Bionic"
  echo "Label: vscodroid-bionic"
  echo "Suite: vscodroid"
  echo "Codename: vscodroid"
  echo "Architectures: ${TERMUX_ARCH}"
  echo "Components: main"
  echo "Date: $(date -Ru)"
  cd "$REPO_DIR"
  echo "MD5Sum:"
  md5sum "dists/vscodroid/main/binary-${TERMUX_ARCH}/Packages" "dists/vscodroid/main/binary-${TERMUX_ARCH}/Packages.gz" | sed 's|  | |'
  echo "SHA256:"
  sha256sum "dists/vscodroid/main/binary-${TERMUX_ARCH}/Packages" "dists/vscodroid/main/binary-${TERMUX_ARCH}/Packages.gz" | sed 's|  | |'
} > "$RELEASE" || { echo "ERROR: Release generation failed" >&2; exit 1; }
[ -f "$KEY_FILE" ] || { echo "ERROR: signing key $KEY_FILE missing; generate it once with: gpg --batch --quick-gen-key 'VSCodroid Bionic Repo <repo@vscodroid.invalid>' ed25519 sign never && gpg --export-secret-keys > $KEY_FILE" >&2; exit 1; }
gpg --batch --yes --pinentry-mode loopback --clearsign -o "$REPO_DIR/dists/vscodroid/InRelease" "$RELEASE" || { echo "ERROR: InRelease signing failed" >&2; exit 1; }
gpg --batch --yes --pinentry-mode loopback --detach-sign -o "$REPO_DIR/dists/vscodroid/Release.gpg" "$RELEASE" || { echo "ERROR: Release.gpg signing failed" >&2; exit 1; }
echo "sources.list for the bootstrap:"
echo "deb https://raw.githubusercontent.com/oversonv/VSCodroid/gh-pages/ vscodroid main"
echo "Repository ready at $REPO_DIR"
