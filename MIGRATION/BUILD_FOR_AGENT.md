# BUILD_FOR_AGENT

For an agent or maintainer with no prior context. Read MIGRATION/SOURCES.md
(pinned commits), MIGRATION/PROGRESS.md (stage state) and
MIGRATION/ARCH_TARGET.md (design) first.

## Repository setup

- Target: fork https://github.com/oversonv/VSCodroid branch `bionic-migration`
  (upstream: https://github.com/rmyndharis/VSCodroid at 57a87b9).
- Reference clones (read-only): termux-packages e85c143, termux-app 8629e63,
  termux-exec-package 5c0c53a (paths in MIGRATION/SOURCES.md).

## Build order (workflows, in this order)

1. **Generate debug keystore** (`.github/workflows/debug-keystore.yml`,
   workflow_dispatch). Downloads a keystore artifact and prints in the job
   summary the exact secret values. Create repository secrets:
   DEBUG_KEYSTORE_B64, DEBUG_KEYSTORE_PASSWORD, DEBUG_KEYALIAS,
   DEBUG_KEY_PASSWORD. Also create REPO_GPG_SECRET_KEY_B64 (exported secret
   key for the apt repo) before step 2.
2. **Build packages and bootstrap** (`.github/workflows/build-packages.yml`).
   Builds the 97-package closure for prefix com.vscodroid.bionic in Docker,
   signs the apt repo, generates bootstrap-aarch64.zip. Inspect:
   `gh run list --workflow=build-packages.yml`, `gh run watch <id>`,
   `gh run view <id> --log-failed`.
3. **Build debug APK** (`.github/workflows/build-apk.yml`). Fails fast with an
   explicit message if any DEBUG_* secret is missing. Uploads the debug APK
   artifact `vscodroid-bionic-debug-apk`.

## UNVERIFIED items, priority order, with exact fixes

1. **ToolchainManager apt rewrite (54 ledger rows TODO).**
   Files: android/app/src/main/kotlin/com/vscodroid/setup/Toolchain*.kt,
   ToolchainActivity.kt, FirstRunShellConfig.kt and their 50 tests.
   Fix: replace asset-pack install/verify/uninstall internals with apt
   (`pkg install <name>` inside the prefix; presence checked under
   files/usr), keep the public API used by SplashActivity, rewrite the tests
   against prefix paths. Verify: `./gradlew testDebugUnitTest` in the
   build-apk workflow.
2. **APK compilation.** Not run locally (no JDK/Android SDK in the migration
   environment). Verify: `gh workflow run build-apk.yml --ref bionic-migration`
   then `gh run watch`. Expected: assembleDebug succeeds, APK artifact exists.
   Known risk: Gradle packaging gates in android/app/build.gradle.kts still
   reference deleted download scripts (verifyBundledBinaries and neighbours);
   they skip when jniLibs holds no real binaries, but remove or repoint them
   when they fire.
3. **Docker package builds.** Verify: `gh workflow run build-packages.yml`.
   Expected: closure diff empty, .deb artifacts and bootstrap zip uploaded.
   If the closure drifts, recompute with
   `python3 termux-build/compute-closure.py <termux-packages> termux-build/packages-seed.txt`
   and commit the new packages.txt.
4. **Bootstrap extraction on device.** BootstrapInstaller (setup/) is modeled
   on termux-app's TermuxInstaller; unverified on hardware. Verify by
   installing the debug APK on a device/emulator and checking
   files/usr/bin/bash exists and the server starts.
5. **Env tests asserting old paths** (OpensslConfigTest,
   TerminalPreloadSettingTest). Fix alongside item 1 by asserting the new
   prefix values from util/Environment.kt.
6. **wheelhouse.json rebuild for own prefix.** Entries keep upstream URLs;
   rebuild python-psutil/python-cryptography/cffi wheels for the own-prefix
   python via termux-build and re-pin sha256.
7. **Size/RAM numbers.** All numbers in README/ARCH_TARGET are UNVERIFIED
   until a device run is recorded in DEVICE_RUN_RECORD.

## Local checks that do run without JDK/Docker

```
python3 MIGRATION/tools/check_ledger.py
python3 MIGRATION/tools/check_arch_current.py
python3 MIGRATION/tools/check_stage2.py
python3 MIGRATION/tools/check_stage3.py
for f in $(git ls-files '*.sh'); do bash -n "$f"; done
python3 termux-build/compute-closure.py <termux-packages> termux-build/packages-seed.txt
```
