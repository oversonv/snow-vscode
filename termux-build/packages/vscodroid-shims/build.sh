#!/usr/bin/env bash
set -eu
PREFIX="${PREFIX:?PREFIX must be set to the target prefix}"
NDK="${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must be set}"
CC="${NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android30-clang"
[ -x "$CC" ] || CC="${NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android21-clang"
[ -x "$CC" ] || { echo "ERROR: aarch64 clang not found under $NDK" >&2; exit 1; }
mkdir -p "$PREFIX/lib" "$PREFIX/libexec/vscodroid"
HERE="$(cd "$(dirname "$0")" && pwd)"
"$CC" -shared -fPIC -o "$PREFIX/lib/libseccomp-shim.so" "$HERE/seccomp-shim.c" -ldl || { echo "ERROR: seccomp-shim build failed" >&2; exit 1; }
"$CC" -shared -fPIC -o "$PREFIX/lib/libselfexe.so" "$HERE/selfexe-shim.c" || { echo "ERROR: selfexe-shim build failed" >&2; exit 1; }
"$CC" -o "$PREFIX/libexec/vscodroid/claude-launch" "$HERE/claude-launch.c" -ldl || { echo "ERROR: claude-launch build failed" >&2; exit 1; }
"$CC" -o "$PREFIX/libexec/vscodroid/move-noreplace" "$HERE/move-noreplace.c" || { echo "ERROR: move-noreplace build failed" >&2; exit 1; }
"$CC" -shared -fPIC -o "$PREFIX/lib/libcond-clockwait.so" "$HERE/cond-clockwait.c" || { echo "ERROR: cond-clockwait build failed" >&2; exit 1; }
echo "vscodroid-shims installed under $PREFIX"
