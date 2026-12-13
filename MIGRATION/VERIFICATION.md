# VERIFICATION

Commands run in the migration session (Termux on Android 13, aarch64; no JDK,
no Docker, no Android SDK locally — see MIGRATION/SOURCES.md).

## Checks run, with real output

| check | command | observed result |
| --- | --- | --- |
| Ledger coverage vs baseline tree | python over LEDGER.csv vs `git ls-tree 57a87b9` | baseline files: 1166; baseline uncovered: 0; ledger rows: 1051 |
| Ledger decisions | same script | UNDECIDED: 0; TODO rows: 54 (Toolchain cluster, REWRITE — see REPORT) |
| ARCH_CURRENT coverage | `python MIGRATION/tools/check_arch_current.py` | targets: 824; mentioned: 824; missing: 0 |
| Stage 2 row match | `python MIGRATION/tools/check_stage2.py` | WORKAROUNDS 19, GAP 19, match True |
| Stage 3 gate | `python MIGRATION/tools/check_stage3.py` | components 16/16, UNDECIDED 0, PASS |
| Dependency closure | `python termux-build/compute-closure.py <ref> termux-build/packages-seed.txt` | exit 0, closure size 97 |
| Prefix patch applies | `patch -d <copy> -p1 --dry-run < termux-build/patches/0001-app-package-prefix.patch` | exit 0 |
| bash syntax | `bash -n` over every tracked .sh | fail=0 |
| Workflow YAML | python yaml.safe_load over .github/workflows/*.yml | OK for all 6 remaining workflows |
| Forbidden strings in new code | grep TODO/FIXME/not implemented over termux-build, new workflows, BootstrapInstaller.kt, Environment.kt | no matches |
| com.termux in main Kotlin/Gradle | `git grep com.termux -- '*.kt' '*.kts'` excluding src/test | no matches (remaining hits are in tests pending item 1 of BUILD_FOR_AGENT) |
| Stale references to deleted Termux interop classes | grep over android/app/src/main | TermuxCommandActivity/termux package references removed with the bridge method and manifest entries |

## UNVERIFIED items (exact command and expected result)

1. APK build: `gh workflow run build-apk.yml --ref bionic-migration && gh run watch` — expected success and debug APK artifact. Requires DEBUG_* secrets (see BUILD_FOR_AGENT step 1).
2. Package/bootstrap build: VERIFIED — run 48723573711 (repo oversonv/vscodroid-bionic-build; Actions disabled on the fork repo by GitHub quota) packages job success; bootstrap assembled from massage trees inside container with completeness probes (bin/bash, bin/pkg, bin/apt, bin/dpkg, bin/node). APK-only run 48752119842 success; artifact verified locally: bootstrap zip has 22799 relative entries incl. bin/pkg, bin/bash, bin/apt, bin/dpkg, bin/node, etc/apt/sources.list.d/vscodroid.list, SYMLINKS.txt (3041 records). APK sha256 9999312b... Installed file: ~/VSCodroid-Bionic-TERMUX-arm64-v8a.apk.
3. Kotlin unit tests: `./gradlew testDebugUnitTest` in CI — expected pass after ToolchainManager apt rewrite (54 TODO ledger rows).
4. Bootstrap extraction + first server start on device/emulator: install debug APK, expected files/usr/bin/bash present, editor loads.
5. wheelhouse rebuild for own prefix (psutil/cryptography/cffi) — expected new sha256 pins in wheelhouse.json.
6. Size/RAM on a 4 GB device — expected recorded measurement in DEVICE_RUN_RECORD (currently UNVERIFIED, no number claimed).
7. Gradle packaging gates (verifyBundledBinaries etc.) referencing deleted download scripts — expected removal/repointing when item 1 lands; gates currently skip via onlyIf when jniLibs is empty.
8. shellcheck/actionlint — not installed locally; run in CI or install with `go install github.com/rhysd/actionlint/cmd/actionlint@latest`.
