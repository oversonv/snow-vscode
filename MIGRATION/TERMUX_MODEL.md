# TERMUX_MODEL

Reference pins (MIGRATION/SOURCES.md): termux-packages e85c143e1d1ab8cb34012f9d3ef717461af00fee, termux-app 8629e632fcb95da272221be327db653fb24befe9, termux-exec-package 5c0c53a8c6c7e308e2f0bb4891c5b5221d887e0c. Citations below are `repo/path:line`.

## Prefix definition

- Prefix derives from rootfs + prefix subdir: `termux-packages/scripts/properties.sh:947` `TERMUX__PREFIX="$TERMUX__ROOTFS${TERMUX__PREFIX_SUBDIR:+"/$TERMUX__PREFIX_SUBDIR"}"`, rootfs at `termux-packages/scripts/properties.sh:786` from app data dir.
- The prefix can be overridden for a build with `termux_build_props__set_termux_prefix_dir_and_sub_variables` (`termux-packages/scripts/properties.sh:1076`), which sets `TERMUX__PREFIX` and `TERMUX_PREFIX`. Validation rejects system paths (`termux-packages/scripts/properties.sh:216` TERMUX_REGEX__INVALID_TERMUX_PREFIX_PATHS, enforced near `:1066`).
- App side: `termux-app/termux-shared/src/main/java/com/termux/shared/termux/TermuxConstants.java:595` `TERMUX_PREFIX_DIR_PATH = TERMUX_FILES_DIR_PATH + "/usr"` (default `/data/data/com.termux/files/usr`), home at `:657` `TERMUX_HOME_DIR_PATH = TERMUX_FILES_DIR_PATH + "/home"`. The same file warns at `:294-295` that binaries compiled for Termux have the prefix path hardcoded — the core constraint for any other app id.
- Consequence for com.vscodroid.bionic: prefix = `/data/data/com.vscodroid.bionic/files/usr`, home = `/data/data/com.vscodroid.bionic/files/home` by the same formula; every package must be built with that prefix.

## Package building

- Each package is `packages/<name>/build.sh` with `TERMUX_PKG_*` variables; example `termux-packages/packages/nodejs/build.sh:5` `TERMUX_PKG_VERSION=26.14.0`, `:13` `TERMUX_PKG_DEPENDS="libc++, openssl, c-ares, libicu, libsqlite, zlib, libffi"`. Patches live beside build.sh.
- Docker builder: `termux-packages/scripts/run-docker.sh` and `scripts/Dockerfile` (top of `termux-packages/scripts/` listing).
- Dependency order: `termux-packages/scripts/buildorder.py`.
- Repo metadata/signing is generated from built .debs into an apt repository (Packages/Release, GPG-signed); the app trusts it via sources.list + keyring placed in the prefix. Fixed decision 5 requires our own instance of this for the new prefix, since com.termux packages refuse other prefixes.

## Bootstrap archives

- `termux-packages/scripts/generate-bootstraps.sh:281` `create_bootstrap_archive` writes `bootstrap-<arch>.zip` (`:282`, `:291`); default architectures include aarch64 (`:20`).
- The archive contains a full prefix tree (bin, lib, share, etc.) plus `SYMLINKS.txt` (symlinks cannot be stored in zip; see installer below) and second-stage files added by `add_termux_bootstrap_second_stage_files` (`termux-packages/scripts/generate-bootstraps.sh:249`).
- Bootstrap content is selected packages pulled into a rootfs (see `pull_package` calls, e.g. `:453`).

## termux-app extraction

- `termux-app/app/src/main/java/com/termux/app/TermuxInstaller.java:60` class; early-out if prefix exists and is non-empty (`:106-112`).
- Extraction goes to a staging prefix, `SYMLINKS.txt` entries are read (`:181` area, split on `←`), files are written under staging, executables get `Os.chmod(...,0700)` for `bin/`, `libexec/`, apt helpers (`:200` area), symlinks are created after all files, then `TERMUX_STAGING_PREFIX_DIR.renameTo(TERMUX_PREFIX_DIR)` (`:215`) makes the switch atomic. Failure deletes staging/prefix and shows an error dialog — recovery by re-running.
- After install it rewrites the environment file (`TermuxShellEnvironment.writeEnvironmentToFile`, end of the installer thread).

## Environment and process launching in termux-app

- SDK levels: `termux-app/gradle.properties:18` `minSdkVersion=21`, `:19` `targetSdkVersion=28` (consumed at `termux-app/app/build.gradle:44-45`). targetSdk 28 is load-bearing for the exec policy (fixed decision 1): pre-29 targets keep `app_data_file` execute access patterns termux-exec relies on, and avoid Android 10+ exec restrictions on app home. Google Play targetSdk requirements therefore exclude a Play build of a Termux-model app — recorded as fact in ARCH_TARGET.
- Shell environment is built by TermuxShellEnvironment (login shell `bash -l` model with PREFIX/HOME/PATH from TermuxConstants); processes are spawned via the shared Termux service layer.

## termux-exec

- `termux-exec-package/README.md:3`: provides the LD_PRELOAD library for proper exec in the Termux environment; variants documented at `termux-exec-package/site/pages/en/projects/docs/technical/index.md:11`, primary variant installed as `$TERMUX__PREFIX/lib/libtermux-exec-ld-preload.so` and exported by the login script (`:15`).
- Interception design: `termux-exec-package/lib/termux-exec_nos_c/tre/include/termux/termux_exec__nos__c/v1/termux/api/termux_exec/service/ld_preload/direct/exec/ExecIntercept.h:24` (LD_PRELOAD set condition), `:112` (path length limits mirroring properties.sh), `:213` LD vars unset for children.
- Fixed decision 1: replicate exactly this — stock termux-exec package from our repo, LD_PRELOAD set by login profile, targetSdk 28.

## Do com.termux binaries run under another applicationId?

No. Evidence: TermuxConstants.java:294-295 states compiled binaries have the prefix hardcoded; properties.sh bakes TERMUX__PREFIX into builds (shebangs, OPENSSLDIR, default shell paths). What must change for com.vscodroid.bionic:

| item | must be rebuilt/patched | evidence |
| --- | --- | --- |
| All ELF binaries and shebangs | rebuilt with prefix /data/data/com.vscodroid.bionic/files/usr | termux-app TermuxConstants.java:294 |
| libcrypto OPENSSLDIR / CA paths | rebuilt (or env override, to be deleted) | properties.sh prefix baking |
| termux-exec LD_PRELOAD path | installed under own prefix lib/ | termux-exec technical docs :15 |
| apt sources.list + keyring | own repo URL and signing key in bootstrap | fixed decision 5 |
| bootstrap zip | regenerated by generate-bootstraps.sh for own prefix | generate-bootstraps.sh:281 |
