# GAP

One row per WORKAROUNDS.md row, in the same order.

| workaround | outcome |
| --- | --- |
| .so trick into nativeLibraryDir | removed by Termux model (targetSdk 28 + termux-exec package; binaries in files/usr/bin) |
| Custom exec trampoline + TSV table | replaced by Termux mechanism: termux-exec LD_PRELOAD |
| Hand-built libtermux-exec.so + ensureExecPreload repair | replaced by Termux mechanism: stock termux-exec package, postinst setup |
| glibc shim for server addons | removed by Termux model (addons rebuilt as Bionic packages); still required for user-installed glibc addons, kept as opt-in package |
| musl loader for Claude CLI | still required with reason: foreign musl binary cannot be execve'd from filesDir without a loader; mechanism moves under prefix libexec |
| seccomp shim epoll_pwait2 + claude-launch | still required with reason: bionic/seccomp limitation on Android 13/14, prefix-independent |
| selfexe shim for Codex | still required with reason: foreign binary self-path lookup, prefix-independent |
| move-noreplace helper | still required with reason: rename race is kernel-level; package it in prefix |
| Per-tool downloads + ELF path rewriting | removed by Termux model (own-prefix rebuilds) |
| Play Asset Delivery toolchain packs | removed by Termux model (apt packages from own repo) |
| Signed toolchain ZIPs + custom verifier | replaced by Termux mechanism: apt/dpkg signature verification |
| Bash functions for npm/toolchain commands | removed by Termux model (real executables via termux-exec) |
| platform-fix.js NODE_OPTIONS preload | still required with reason: process.platform reporting is a Node property; narrowed to extension-host starts routed by termux-exec |
| OpenSSL env overrides | removed by Termux model (rebuilt libcrypto with own OPENSSLDIR; ca-certificates package) |
| GIT_SSH_COMMAND substitution | removed by Termux model (rebuilt openssh with own prefix/home defaults) |
| venv-home / python-platform rewrites | still required pending verification: upstream Python nested-venv behavior; kept behind checks, flagged UNVERIFIED in stage 8 |
| Interop with separate Termux app | removed by Termux model (app adopts the model itself) |
| Stub-asset placeholders for CI jobs | still required with reason: Gradle gates need a tree-shaped input; bootstrap-absence form retained |
| targetSdk held at 36 for local network | replaced by Termux mechanism: targetSdk 28 per fixed decision 1; ACCESS_LOCAL_NETWORK recorded as consequence |
