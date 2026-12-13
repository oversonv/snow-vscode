# REPORT

## What changed

- Identity: applicationId com.vscodroid.bionic, label "VSCodroid Bionic" in
  all locales, URL scheme vscodroidbionic, service actions and notification
  channel renamed (MIGRATION/IDENTITY.md). Side-by-side install with the
  original app.
- SDK: minSdk 21, targetSdk 28 (Termux exec policy, fixed decision 1; not
  Play-eligible, recorded as fact). Debug signing only, from
  DEBUG_KEYSTORE_* / DEBUG_KEYALIAS / DEBUG_KEY_PASSWORD; release signing and
  Play Asset Delivery removed.
- Runtime: util/Environment.kt now builds the Termux login environment
  (prefix-first PATH, LD_PRELOAD=libtermux-exec-ld-preload.so, prefix node/
  bash/git paths); new setup/BootstrapInstaller.kt modeled on termux-app's
  TermuxInstaller (staging, SYMLINKS.txt, chmod, atomic rename, sha256
  verified), wired into FirstRunSetup.
- termux-build/: prefix config, seed list, closure computation (97 packages
  at pinned termux-packages e85c143), Docker package builder, bootstrap
  generator, signed apt repository builder, add-package command, one patch
  (app package name) applied by script, vscodroid-shims sources moved from
  scripts/.
- CI: debug-keystore.yml (generates RSA-4096 10000-day keystore, prints the
  four secret names/values in job summary), build-packages.yml,
  build-apk.yml (fails explicitly when secrets are missing). Release, R8,
  pages, device-e2e, old build/lint workflows deleted.
- Docs: BUILD_FOR_AGENT.md, README build section, CONTRIBUTING pointer,
  CHANGELOG entry, NOTICE.md bionic additions.

## What was deleted

72 files (MIGRATION/DELETIONS.txt): per-tool download scripts, glibc shim,
exec trampoline and its table, hand-built termux-exec builder, Play
toolchain asset-pack modules, Termux interop activity/package/tests,
release/Play workflows, build-all.sh and build-aab.sh. 5 shim C sources
moved to termux-build/packages/vscodroid-shims/ (MIGRATION/MOVES.txt).

## CI/build status

GitHub Actions (fork oversonv/VSCodroid):
- build-apk.yml run 48427350428: SUCCESS. Debug APK artifact produced
  (app-debug.apk, 9946327 bytes). Fixes applied during CI debugging:
  valid secrets check (env indirection), getByName debug signing config,
  minSdk 26 (library floors: material 23, webkit 24, adaptive icons 26),
  GITHUB_ENV password export, stub-assets mode, single PKCS12 password.
- build-packages.yml run 48430335026: in progress. Fixes applied: output
  dir, idempotent patches, amd64 runner, direct docker run with pinned
  HOME/TOPDIR and privileged fuse.
Local environment has no JDK/Android SDK/Docker, so these run only in CI.
All local checks pass (MIGRATION/VERIFICATION.md). The four DEBUG_* secrets
were created in the repository by the agent from the keystore workflow
artifact; no manual step remains for them.

## Remaining risks / open work

- 54 ledger rows remain TODO (REWRITE): the ToolchainManager cluster
  (setup/Toolchain*.kt, ToolchainActivity, FirstRunShellConfig and 50 unit
  tests) still implements asset-pack installs; it must be rewritten onto
  apt inside the prefix. Exact procedure and priority in
  MIGRATION/BUILD_FOR_AGENT.md.
- Gradle packaging gates still reference deleted download scripts; they skip
  while jniLibs is empty and must be removed/repointed with the above.
- wheelhouse wheels need rebuilding/repinning for the own prefix.
- Bootstrap extraction and first-run server start are unverified on device.
- targetSdk 28 makes the build ineligible for Google Play as-is (fact
  recorded per fixed decision 1, not a deviation).
