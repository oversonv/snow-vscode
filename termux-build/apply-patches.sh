#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
TERMUX_PACKAGES_DIR="${TERMUX_PACKAGES_DIR:-$PWD/.build/termux-packages}"
for patch in termux-build/patches/*.patch; do
  [ -e "$patch" ] || continue
  if patch -d "$TERMUX_PACKAGES_DIR" -p1 -R --dry-run < "$patch" > /dev/null 2>&1; then
    echo "Already applied: $patch"
    continue
  fi
  if ! patch -d "$TERMUX_PACKAGES_DIR" -p1 --dry-run < "$patch" > /dev/null 2>&1; then
    echo "ERROR: patch does not apply cleanly: $patch (pinned termux-packages commit: see workflow env TERMUX_PACKAGES_SHA)" >&2
    exit 1
  fi
  patch -d "$TERMUX_PACKAGES_DIR" -p1 < "$patch" || { echo "ERROR: failed to apply $patch" >&2; exit 1; }
done
