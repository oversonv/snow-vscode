#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
[ $# -ge 1 ] || { echo "Usage: termux-build/add-package.sh <package> [more packages...]" >&2; exit 1; }
TERMUX_PACKAGES_DIR="${TERMUX_PACKAGES_DIR:-$PWD/.build/termux-packages}"
for pkg in "$@"; do
  [ -f "$TERMUX_PACKAGES_DIR/packages/$pkg/build.sh" ] || { echo "ERROR: no recipe for $pkg in $TERMUX_PACKAGES_DIR/packages" >&2; exit 1; }
done
bash termux-build/build-packages.sh "$@" || { echo "ERROR: building $@ failed" >&2; exit 1; }
bash termux-build/build-repo.sh || { echo "ERROR: repository update failed" >&2; exit 1; }
echo "Added $@ to the repository. Publish .build/apt-repo/ to the static host (gh-pages branch)."
