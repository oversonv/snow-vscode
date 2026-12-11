# ARCH_CURRENT

Baseline: rmyndharis/VSCodroid commit 57a87b907f0c5e17b8611c7335a42009356f1a8f (see MIGRATION/SOURCES.md).
All citations are `path:line` in this repository at that commit.

## Components

| component | responsibility |
| --- | --- |
| app-shell | Activities, application class, manifest, Splash/Main flow |
| server-supervisor | NodeService and ProcessManager: spawn, readiness, token, restart, shutdown |
| editor-gateway | Loopback TCP to abstract_unix socket bridge between WebView port and server |
| webview-ui | EditorWebView, WebView clients, bridge, workspace gate/trust |
| terminal-and-pty | Terminal profiles, shell selection, node-pty in VS Code server, extra key row |
| env-builder | util/Environment.kt: PATH, LD_LIBRARY_PATH, HOME, TLS, git, python, exec vars |
| first-run-setup | FirstRunSetup: asset extraction, symlinks, npm wrappers, preload repair |
| binary-delivery | scripts/download-*.sh and scripts/build-*.sh placing lib*.so into jniLibs/assets |
| native-shims | glibc shim, exec trampoline, seccomp shim, selfexe shim, move-noreplace |
| exec-interception | libtermux-exec.so LD_PRELOAD built by scripts/build-termux-exec.sh |
| toolchain-manager | setup/Toolchain* : ruby/java/cpp/codex asset packs, install/verify/uninstall |
| python-and-wheels | download-python.sh, build-wheelhouse.py, wheelhouse.json, cffi wheel |
| server-build | build-vscode-oss.sh, fetch-vscode-oss.sh, package-assets.sh, patches/ |
| ci-and-release | .github/workflows/*.yml, docker/codeoss-build.Dockerfile, Gradle packaging gates |
| saf-storage | storage/* SAF mirror, sync, journals, exclusive move |
| keyboard | keyboard/* extra key row, key injection, gesture trackpad |

## Process model

- `android/app/src/main/kotlin/com/vscodroid/VSCodroidApp.kt` is the Application class named in the manifest (`android:app/src/main/AndroidManifest.xml:79` area, `android:name=".VSCodroidApp"`).
- SplashActivity runs first-run setup; MainActivity starts the server (`scripts/package-assets.sh` is not runtime; manifest comment at `android/app/src/main/AndroidManifest.xml` splash section says MainActivity, not Splash, starts the server).
- NodeService is a foreground service keeping the Node server alive: `service/NodeService.kt:80` `class NodeService : Service()`, `service/NodeService.kt:220` `onStartCommand`, `service/NodeService.kt:446` `ServiceCompat.startForeground`.
- ProcessManager owns the server child process: `service/ProcessManager.kt:640` `fun startServer`, `service/ProcessManager.kt:860` `ProcessBuilder(command)`, `service/ProcessManager.kt:861` environment merge, `service/ProcessManager.kt:862` `VSCODROID_SERVER_RUN_ID`.
- EditorGateway bridges the WebView-facing loopback port to the server's abstract socket: `service/EditorGateway.kt:56` `internal class EditorGateway`, `service/EditorGateway.kt:108` `fun bind`, `service/EditorGateway.kt:186` `accept`, `service/EditorGateway.kt:518` `EditorBackend` over LocalSocket.
- TermuxCommandActivity and the `termux/` package are an interop layer to a separately installed Termux app (`com.termux.permission.RUN_COMMAND` and `<queries><package android:name="com.termux">` in `android/app/src/main/AndroidManifest.xml`).

## How the Node server is launched

- The binary is `libnode.so` in `nativeLibraryDir` (jniLibs/arm64-v8a), resolved by `util/Environment.kt` `getNodePath` returning `${context.applicationInfo.nativeLibraryDir}/libnode.so`; the server entry script is `filesDir/server/server.js` (`util/Environment.kt:getServerScript`).
- Command built in ProcessManager (~line 845 of startServer): node with `--max-old-space-size=$heapMb`, `--host=127.0.0.1`, `--port=$origin`, `--socket-path=...`, `--extensions-dir=...`, `--user-data-dir=...`, `--server-data-dir=...`, `--logsPath=...`, `--log=info` (`service/ProcessManager.kt:845-860` region, grep shows lines 206-217 relative in the 640-offset view, i.e. absolute ~845-857).
- Editor entry point inside the server tree: `vscode-reh/out/server-main.js` (`service/ProcessManager.kt:1671`, `service/ProcessManager.kt:2541` `EDITOR_ENTRY_POINT = "server-main.js"`).
- Connection token: rotated per spawn, written to the token file before start (`service/ProcessManager.kt:483`, `service/ProcessManager.kt:573`, `service/ProcessManager.kt:605`), path from `util/Environment.kt:getConnectionTokenPath` = `home/.vscodroid/data/token`.
- Readiness/adoption probe authenticates the server run before publishing the token to the WebView (`service/ProcessManager.kt:1008-1025`, `service/ProcessManager.kt:2114-2130`).
- Port chosen by the gateway bind and handed to the page as `http://127.0.0.1:$port/?tkn=<token>` (`service/ProcessManager.kt:2067` comment; `util/Environment.kt` sets `VSCODROID_PORT`).

## How the WebView connects

- `webview/VSCodroidWebView.kt`, `webview/VSCodroidWebViewClient.kt`, `webview/EditorWebView.kt` load the loopback URL built by MainActivity with the token; `webview/WorkspaceGate.kt` and `webview/WorkspaceTrust.kt` gate folders; `bridge/AndroidBridge.kt` exposes native APIs to the page.
- The server itself is launched by `assets/server.js`, which records the editor pid and forwards signals (`service/ProcessManager.kt:1095`, `service/ProcessManager.kt:1461`, `service/ProcessManager.kt:2524`).

## Terminals and node-pty

- SHELL names the maintained symlink `$filesDir/usr/bin/bash`, not `libbash.so`, because VS Code shell-integration injection keys on the basename `bash` (`util/Environment.kt:getTerminalShellPath`, `util/Environment.kt` shell comment at the top of buildProcessEnvironment).
- `TERM=xterm-256color` when bundled bash exists, else `dumb` (`util/Environment.kt` in buildProcessEnvironment).
- node-pty is part of the VS Code server tree (vscode-reh), rebuilt for Bionic by `scripts/build-native-addons.sh` (see Binary delivery).
- Extra key row and key injection: `keyboard/ExtraKeyRow.kt`, `keyboard/KeyInjector.kt`, `keyboard/KeyMapping.kt`.

## How every bundled binary reaches the device and is executed

Mechanism (the ".so trick"): Termux-built ELF executables are renamed to `lib<name>.so` and placed in `jniLibs/arm64-v8a`; Android extracts jniLibs to `nativeLibraryDir` with the execute bit. That directory is the only place an app with targetSdk >= 29 may execve from, because SELinux denies `execute_no_trans` on `app_data_file` (filesDir) — documented in `scripts/download-musl-loader.sh:1-25` and `util/Environment.kt:getExecPreloadPath` comment.

- Node: `scripts/download-node.sh:1-25` — fetches Termux `nodejs-lts` .deb, installs `jniLibs/arm64-v8a/libnode.so`; replaces a former custom cross-compile that segfaulted.
- Core tools: `scripts/download-termux-tools.sh:1-25` — downloads bash, git, tmux, make, openssl, ripgrep deps etc. from the Termux APT repo into jniLibs (`libbash.so`, `libgit.so`, `libtmux.so`, `libmake.so`, `libssh.so`, ...) and shared libs into `assets/usr/lib`.
- Python: `scripts/download-python.sh:1-25` — interpreter as `libpython.so` in jniLibs, stdlib+pip into `assets/usr/lib/python3.x/`.
- npm: `scripts/download-npm.sh` (invoked at `.github/workflows/build.yml:250`).
- Extensions: `scripts/download-extensions.sh` (`.github/workflows/build.yml:258`).
- musl loader: `scripts/download-musl-loader.sh:1-25` — bundles musl `ld-musl` as `libldmusl.so` so the musl build of the Claude CLI can run; the glibc build dies with SIGSYS from `set_robust_list`/`rseq` under Android seccomp.
- Required set enforced by Gradle: `android/app/build.gradle.kts` `requiredJniLibs` lists libbash, libclaude-launch, libexec-trampoline, libgit, libgit-remote-curl, libldmusl, libmake, libmove-noreplace, libnode, libpython, libripgrep, libscp, libseccomp-shim, libsftp, libssh, libssh-keygen, libtmux, libxargs; `jniLibProducers` maps each to its script. Verification tasks `verifyBundledBinaries`, `verifyRequiredBinaries`, `verifyBundledShellPaths`, `verifyBundledSshProgramPaths` are wired into `merge*Assets` via `packagingGates`.

## glibc shim, exec trampoline, linker64, AI/CLI shims

- glibc shim: `scripts/build-glibc-shim.sh:1-25` builds `libglibc-shim.so` from `scripts/glibc-shim.c` plus empty stubs named `libc.so.6`, `libdl.so.2`, `libpthread.so.0` etc., so prebuilt glibc Linux .node addons load under Bionic. Generator: `scripts/gen-glibc-forwarders.py`.
- Exec trampoline: `scripts/build-exec-trampoline.sh:1-25` builds `libexec-trampoline.so` from `scripts/exec-trampoline.c`; one dispatching binary plus a TSV table (`VSCODROID_EXEC_TABLE`, `util/Environment.kt:getExecTablePath`) because a symlink cannot insert `/system/bin/linker64` as argv[1]. Symlinks live in `usr/libexec/tcbin` (`util/Environment.kt:getTrampolineBinDir`), ahead of `usr/bin` on PATH (`util/Environment.kt` PATH assembly).
- termux-exec interception: `scripts/build-termux-exec.sh:1-25` builds `assets/usr/lib/libtermux-exec.so` from termux-exec-package source + `scripts/termux-exec.patch`; preloaded into terminals (`LD_PRELOAD` via terminal settings, `util/Environment.kt:getExecPreloadPath`) so exec of files under filesDir is routed through `/system/bin/linker64`. Repaired on launch by `setup/FirstRunSetup.kt:1358` `ensureExecPreload`.
- linker64 usage: the trampoline and termux-exec both hand payloads to `/system/bin/linker64` as first argument (`scripts/build-exec-trampoline.sh:1-25`, `util/Environment.kt:getTrampolinePath` comment).
- Claude shim: `scripts/build-claude-shim.sh:1-25` builds `libseccomp-shim.so` (answers `epoll_pwait2` SIGSYS with `epoll_pwait` on Android 13/14) and `libclaude-launch.so` from `scripts/claude-launch.c`, which execs the musl loader with `--preload=`. Source: `scripts/seccomp-shim.c`.
- selfexe shim: `scripts/selfexe-shim.c`, path `util/Environment.kt:getSelfExePreloadPath` (`usr/lib/libselfexe.so`), tells the Codex engine the real path of its own file.
- move-noreplace: `scripts/move-noreplace.c`, path `util/Environment.kt:getMoveHelperPath`, used by `storage/ExclusiveMove.kt` to rename without replacing.
- cond-clockwait: `scripts/cond-clockwait.c`, built as part of native addons (referenced in `.github/workflows/build.yml:159` assets cache key).

## Toolchain delivery

- Play Asset Delivery packs today: `android/toolchain_ruby/`, `android/toolchain_java/`, `android/toolchain_cpp/`, `android/toolchain_codex/` modules (each with `build.gradle.kts`), filled by `scripts/download-ruby.sh:1-25`, `scripts/download-java.sh:1-25` (JDK 25), `scripts/download-cpp.sh:1-25` (clang/lld/sysroot), `scripts/download-codex.sh`.
- Sideload ZIPs: `scripts/package-toolchains.sh:1-25` packages packs into `toolchain-zips/*.zip` for GitHub Releases.
- Runtime install/verify/uninstall: `setup/ToolchainManager.kt`, `setup/ToolchainRegistry.kt`, `setup/ToolchainHttpDownloader.kt`, `setup/ToolchainManifestVerifier.kt` (signature check against `scripts/sign-toolchain-manifest.sh` output), `setup/ToolchainUninstaller.kt`, UI in `ToolchainActivity.kt`.
- Python wheels: `wheelhouse.json` at repo root, built by `scripts/build-wheelhouse.py`, cffi wheel by `scripts/build-cffi-wheel.py`, ABI gate `scripts/check-wheelhouse-abi.py`.

## Environment and PATH construction

Single source: `util/Environment.kt:buildProcessEnvironment`. Key rows (all in that function):
`HOME=$filesDir/home`, `TMPDIR=$cacheDir/tmp`, `PATH=$nativeLibDir:$tcbin:$filesDir/usr/bin[:toolchain]:/system/bin`, `LD_LIBRARY_PATH=$nativeLibDir:$filesDir/usr/lib`, `TERMUX__PREFIX=$filesDir/usr`, `PREFIX=$filesDir/usr`, `SHELL=$filesDir/usr/bin/bash`, `BASH_ENV=$filesDir/home/.vscodroid/bash-env.sh` (`util/Environment.kt:getBashEnvPath`), `VSCODROID_EXEC_TABLE=...toolchain-exec.tsv` (`util/Environment.kt:getExecTablePath`), `NODE_OPTIONS=--require=$filesDir/server/platform-fix.js`, git vars (`GIT_EXEC_PATH`, `GIT_TEMPLATE_DIR`, `GIT_SSH_COMMAND` built from `sshDefaults` in `util/Environment.kt`), TLS vars (`SSL_CERT_FILE`, `SSL_CERT_DIR`, `OPENSSL_CONF`, `OPENSSL_MODULES` — needed because bundled libcrypto has Termux's `/data/data/com.termux/...` OPENSSLDIR compiled in), `PYTHONHOME=$filesDir/usr`, `PYTHONPYCACHEPREFIX=$cacheDir/pycache`, `ZEROMQ_PREBUILD=$filesDir/usr/lib/node-addons/zeromq`, `VSCODROID_PORT`, `VSCODROID_PACKAGE=$packageName`.
Bash functions for npm/npx/toolchain commands live in `.bashrc` (interactive) and the BASH_ENV file (non-interactive), written by `setup/FirstRunSetup.kt:createNpmWrappers` (line 697 call site) and `setup/FirstRunShellConfig.kt`, because SELinux refuses execve of the files themselves.

## First-run setup

`setup/FirstRunSetup.kt:176` `runSetup`, `:359` `runSetupLocked`: space gate from `BuildConfig` asset byte fields, extraction of `vscode-reh`, `usr`, extensions ( `:862` `extractAssetDir`), then `setupToolSymlinks` (`:686`, impl `:1744`) mapping bash/git/node/python3/rg/tmux/make/xargs/ssh/scp/sftp onto `lib*.so` in nativeLibraryDir, `createNpmWrappers` (`:697`), storage symlinks (`:698`), CA bundle/OpenSSL config generation.

## Server build and patches

- `scripts/build-vscode-oss.sh:1-25`: builds Code-OSS into a vscode-reh-web tree, locally inside `docker/codeoss-build.Dockerfile`, in CI on arm64 runners via `.github/workflows/build-vscode-oss.yml` / `codeoss-build.yml`.
- `scripts/fetch-vscode-oss.sh`: fetches the published server release (produced by `build-vscode-oss.yml`).
- `scripts/package-assets.sh:1-25`: copies `server/vscode-reh` into `android/app/src/main/assets/vscode-reh`; fatal if missing.
- Patches: `patches/0001..0063` (59 files, listed in MIGRATION/LEDGER.csv) applied to the VS Code tree; fingerprints in `patches/fingerprints.txt`, checked by `scripts/check-patch-fingerprints.py` and `.github/workflows/patch-drift.yml`.
- Native addons rebuilt for Bionic: `scripts/build-native-addons.sh:1-25` (node-pty, spdlog replaced by JS, zeromq for Jupyter, requires NDK r27+).

## CI and releases

- Workflows: `.github/workflows/build.yml` (Build, `:450` `./gradlew assembleDebug`, `:460` upload-artifact), `build-vscode-oss.yml`, `codeoss-build.yml` (reusable, called at `build.yml:29`), `release.yml` (tag-driven signed release bundle + APK, `:1`, uses `bundleRelease`), `lint.yml`, `r8.yml`, `pages.yml`, `device-e2e.yml`, `patch-drift.yml`, `self-check-node-compat.yml`.
- Gradle SDK levels: `android/app/build.gradle.kts:131` namespace `com.vscodroid`, `:135` compileSdk 37, `:158` applicationId `com.vscodroid`, `:159` minSdk 29, `:170` targetSdk 36 (held deliberately; 37 would block local-network dev servers, `:161-170` comment), `:172` versionName 1.13.0, `:177` abiFilters arm64-v8a, `:147-156` release signing from env vars `VSCODROID_KEYSTORE_FILE/PASSWORD/ALIAS`, `:288` release build uses it, `:308` debug adds `.debug` suffix.
- Version pins: `VSCODE_VERSION`, `VSCODE_COMMIT`, `VSCODE_LOC_COMMIT`, `SERVER_SHA256` at repo root.
- Many repo-local gates: `scripts/check-*.py` (35 files), `scripts/verify-*.py`, `scripts/test-*` (49 files), wired as Gradle packaging gates and workflow steps.

## Appendix: file inventory

The complete per-file inventory (every file under scripts/ and every Kotlin/Java source under android/, with top-level declarations extracted mechanically) is generated by `MIGRATION/tools/gen_arch_inventory.py` into `MIGRATION/parts/arch_inventory.md` and is part of this document. The exit-gate checker `MIGRATION/tools/check_arch_current.py` verifies every such path appears in ARCH_CURRENT.md.
## Appendix: file inventory

Every file under scripts/ and every Kotlin/Java source under android/, with the top-level declarations found in the file.

### android/app/src/androidTest/java/com/vscodroid/service

- `android/app/src/androidTest/java/com/vscodroid/service/ChosenSourceClient.java`: class ChosenSourceClient

### android/app/src/androidTest/java/com/vscodroid/storage

- `android/app/src/androidTest/java/com/vscodroid/storage/SafDocumentsProvider.java`: class SafDocumentsProvider

- `android/app/src/androidTest/java/com/vscodroid/storage/SafProviderGrantReceiver.java`: class SafProviderGrantReceiver

### android/app/src/androidTest/kotlin/com/vscodroid

- `android/app/src/androidTest/kotlin/com/vscodroid/MainActivityTest.kt`: class MainActivityTest; val notifications; val context; fun setUp

- `android/app/src/androidTest/kotlin/com/vscodroid/ServerHealthTest.kt`: class ServerHealthTest; val context; fun setUp; val serverMainJs

- `android/app/src/androidTest/kotlin/com/vscodroid/SplashActivityTest.kt`: class SplashActivityTest; val context; fun getSetupPrefs; fun getAppPrefs

- `android/app/src/androidTest/kotlin/com/vscodroid/ToolchainInsetsTest.kt`: class ToolchainInsetsTest; class Measured; val bars; val toolbarTop

### android/app/src/androidTest/kotlin/com/vscodroid/keyboard

- `android/app/src/androidTest/kotlin/com/vscodroid/keyboard/ExtraKeyButtonTouchInstrumentedTest.kt`: class ExtraKeyButtonTouchInstrumentedTest; val instrumentation; fun onMain; val pressed

- `android/app/src/androidTest/kotlin/com/vscodroid/keyboard/FlagPage.kt`: class FlagPage; var ctrl; var alt; var shift

- `android/app/src/androidTest/kotlin/com/vscodroid/keyboard/GestureTrackpadTouchInstrumentedTest.kt`: class GestureTrackpadTouchInstrumentedTest; val context; fun onMain; val downTime

- `android/app/src/androidTest/kotlin/com/vscodroid/keyboard/KeyRowAccessibilityInstrumentedTest.kt`: class KeyRowAccessibilityInstrumentedTest; val context; fun onMain; fun activatingAKeyDeliversItsPress

- `android/app/src/androidTest/kotlin/com/vscodroid/keyboard/KeyRowDensityInstrumentedTest.kt`: class KeyRowDensityInstrumentedTest; fun densityChangeRebuildsKeysAndRetainsTheSelectedPageAndModifiers; val instrumentation; var previousHeight

- `android/app/src/androidTest/kotlin/com/vscodroid/keyboard/TextEntryInstrumentedTest.kt`: class TextEntryInstrumentedTest; fun typedCharacters; val modifiers; fun textOf

- `android/app/src/androidTest/kotlin/com/vscodroid/keyboard/WebViewVisualArrowInstrumentedTest.kt`: class WebViewVisualArrowInstrumentedTest; val instrumentation; var sequence; class Pending

### android/app/src/androidTest/kotlin/com/vscodroid/service

- `android/app/src/androidTest/kotlin/com/vscodroid/service/EditorGatewayOnDeviceTest.kt`: class EditorGatewayOnDeviceTest; val gateway; val resources; val workers

- `android/app/src/androidTest/kotlin/com/vscodroid/service/EditorShutdownOnDeviceTest.kt`: class EditorShutdownOnDeviceTest; val instrumentation; val app; val name

- `android/app/src/androidTest/kotlin/com/vscodroid/service/NodeServiceStopOnDeviceTest.kt`: class NodeServiceStopOnDeviceTest; val notifications; val app; val note

### android/app/src/androidTest/kotlin/com/vscodroid/setup

- `android/app/src/androidTest/kotlin/com/vscodroid/setup/BoundedStoragePressure.kt`: fun createBoundedStoragePressure; val targetFree; val maxWritten; val initialFree

- `android/app/src/androidTest/kotlin/com/vscodroid/setup/BoundedStoragePressureTest.kt`: class BoundedStoragePressureTest; fun sharedOrUnselectedVolumesAreRefusedBeforeWriting; var written; fun unchangedCapacityCannotExceedTheByteBudget

- `android/app/src/androidTest/kotlin/com/vscodroid/setup/ExecPreloadOnDeviceTest.kt`: class ExecPreloadOnDeviceTest; fun setUp; val source; val asset

- `android/app/src/androidTest/kotlin/com/vscodroid/setup/ExecTrampolineOnDeviceTest.kt`: class ExecTrampolineOnDeviceTest; val trampoline; fun setUp; val source

- `android/app/src/androidTest/kotlin/com/vscodroid/setup/ExtractionOnDeviceTest.kt`: class ExtractionOnDeviceTest; val fetched; val dirs; val own

- `android/app/src/androidTest/kotlin/com/vscodroid/setup/PipGuidanceOnDeviceTest.kt`: class PipGuidanceOnDeviceTest; var shellNumber; val preferencePrefix; val home

- `android/app/src/androidTest/kotlin/com/vscodroid/setup/ProfileExtensionPreservationOnDeviceTest.kt`: class ProfileExtensionPreservationOnDeviceTest; val preferencePrefix; val oldVersion; val extensionsDir

- `android/app/src/androidTest/kotlin/com/vscodroid/setup/TestProcess.kt`: fun finishTestProcess; val deadline; val workDeadline; val output

### android/app/src/androidTest/kotlin/com/vscodroid/storage

- `android/app/src/androidTest/kotlin/com/vscodroid/storage/ExclusiveMoveOnDeviceTest.kt`: class ExclusiveMoveOnDeviceTest; fun setup; val context; fun cleanup

- `android/app/src/androidTest/kotlin/com/vscodroid/storage/FileObserverTreeSemanticsTest.kt`: class FileObserverTreeSemanticsTest; val observers; fun setUp; val cache

- `android/app/src/androidTest/kotlin/com/vscodroid/storage/FolderTagsOnDeviceTest.kt`: class FolderTagsOnDeviceTest; val tags; fun setup; val context

- `android/app/src/androidTest/kotlin/com/vscodroid/storage/SafDataPreservationInstrumentedTest.kt`: class SafDataPreservationInstrumentedTest; val instrumentation; val treeUri; fun setUp

- `android/app/src/androidTest/kotlin/com/vscodroid/storage/SafDirectoryWatchTeardownTest.kt`: class SafDirectoryWatchTeardownTest; fun aDirectoryWalkCannotRegisterObserversAfterShutdown; fun aDirectoryWalkCannotAdoptTheReplacementWatchSession; fun aStaleDirectoryRemovalCannotReleaseReplacementObservers

- `android/app/src/androidTest/kotlin/com/vscodroid/storage/SafWatchWiringTest.kt`: class SafWatchWiringTest; val treeUri; fun setUp; val context

### android/app/src/androidTest/kotlin/com/vscodroid/termux

- `android/app/src/androidTest/kotlin/com/vscodroid/termux/TermuxIntentOnDeviceTest.kt`: class TermuxIntentOnDeviceTest; val context; fun command; fun theIntentNamesTermuxsServiceAndCarriesEachArgumentWhole

### android/app/src/androidTest/kotlin/com/vscodroid/util

- `android/app/src/androidTest/kotlin/com/vscodroid/util/ServerReadyHelper.kt`: object ServerReadyHelper; fun markSetupComplete; val info; fun clearSetupState

- `android/app/src/androidTest/kotlin/com/vscodroid/util/StorageAnchoredCleanupTest.kt`: class StorageAnchoredCleanupTest; fun setUp; val context; fun tearDown

### android/app/src/androidTest/kotlin/com/vscodroid/webview

- `android/app/src/androidTest/kotlin/com/vscodroid/webview/CrossPortLoopbackWebViewTest.kt`: class CrossPortLoopbackWebViewTest; val method; val path; val headers

- `android/app/src/androidTest/kotlin/com/vscodroid/webview/ResourceFileOnDeviceTest.kt`: class ResourceFileOnDeviceTest; val context; val temp; val root

### android/app/src/main/kotlin/com/vscodroid

- `android/app/src/main/kotlin/com/vscodroid/MainActivity.kt`: class MainActivity; val tag; var webView; var extraKeyRow

- `android/app/src/main/kotlin/com/vscodroid/MainActivityDialogs.kt`: fun MainActivity; val versionName; val version; val disclaimer

- `android/app/src/main/kotlin/com/vscodroid/MainActivityHelpers.kt`: fun isScreenTurn; fun memoryPressureOf; fun isExtensionCallback; fun callbackRequestId

- `android/app/src/main/kotlin/com/vscodroid/MainActivityPageScripts.kt`: fun MainActivity; val targetView; val client; val page

- `android/app/src/main/kotlin/com/vscodroid/MainActivitySafCoordinator.kt`: fun MainActivity; fun MainActivity; val folder; val mirror

- `android/app/src/main/kotlin/com/vscodroid/MainActivityTrustedFolders.kt`: fun MainActivity; val filesTitle; val rows; val deviceFolders

- `android/app/src/main/kotlin/com/vscodroid/MainActivityWorkspaceTrust.kt`: fun MainActivity; val waiting; val canShow; val question

- `android/app/src/main/kotlin/com/vscodroid/SplashActivity.kt`: class SplashActivity; val tag; var toolchainManager; var downloadQueue

- `android/app/src/main/kotlin/com/vscodroid/TermuxCommandActivity.kt`: class TermuxCommandActivity; val board; val handler; val expire

- `android/app/src/main/kotlin/com/vscodroid/ToolchainActivity.kt`: class ToolchainActivity; val tag; var lastSeenDownloads; var removeDialog

- `android/app/src/main/kotlin/com/vscodroid/VSCodroidApp.kt`: class VSCodroidApp; fun createNotificationChannel; val channel; val manager

### android/app/src/main/kotlin/com/vscodroid/bridge

- `android/app/src/main/kotlin/com/vscodroid/bridge/AndroidBridge.kt`: val PRIVATE_KEY_MODE; val PUBLIC_KEY_MODE; val AUTH_REQUEST_ID; val AUTH_CALLBACK_NONCE

- `android/app/src/main/kotlin/com/vscodroid/bridge/ClipboardBridge.kt`: class ClipboardBridge; val tag; val clipboardManager; fun copyToClipboard

- `android/app/src/main/kotlin/com/vscodroid/bridge/SecurityManager.kt`: class SecurityManager; val tag; val sessionToken; fun getSessionToken

### android/app/src/main/kotlin/com/vscodroid/keyboard

- `android/app/src/main/kotlin/com/vscodroid/keyboard/BackObserverLayout.kt`: class BackObserverLayout; var onBack

- `android/app/src/main/kotlin/com/vscodroid/keyboard/EdgeBackGesture.kt`: class EdgeBackGesture; enum class Side; val matched; val horizontalTravelPx

- `android/app/src/main/kotlin/com/vscodroid/keyboard/ExtraKeyButton.kt`: class ExtraKeyButton; var isToggle; var isToggleActive; var keyValue

- `android/app/src/main/kotlin/com/vscodroid/keyboard/ExtraKeyRow.kt`: class ExtraKeyRow; val tag; var keyInjector; var ctrlActive

- `android/app/src/main/kotlin/com/vscodroid/keyboard/GestureTrackpad.kt`: class GestureTrackpad; var onArrowKey; var onDragEnd; val crosshairPaint

- `android/app/src/main/kotlin/com/vscodroid/keyboard/HardwareTyping.kt`: object HardwareTyping; fun isTypingOnHardwareKeyboard; fun isScreenTouch

- `android/app/src/main/kotlin/com/vscodroid/keyboard/KeyInjector.kt`: class KeyInjector; val webView; val keyEventsFor; val navigationEventsFor

- `android/app/src/main/kotlin/com/vscodroid/keyboard/KeyMapping.kt`: val key; val code; val keyCode; val requiresShift

- `android/app/src/main/kotlin/com/vscodroid/keyboard/KeyPageAdapter.kt`: class KeyPageAdapter; val pages; val onKeyAction; val onArrowKey

- `android/app/src/main/kotlin/com/vscodroid/keyboard/KeyPageConfig.kt`: val label; val value; val contentDescriptionRes; val ctrl

- `android/app/src/main/kotlin/com/vscodroid/keyboard/KeyboardDismissal.kt`: class KeyboardDismissal; val schedule; val cancel; val now

- `android/app/src/main/kotlin/com/vscodroid/keyboard/LongPressPlacement.kt`: object LongPressPlacement; fun above; fun span; val width

- `android/app/src/main/kotlin/com/vscodroid/keyboard/LongPressPopup.kt`: class LongPressPopup; val context; val alternates; val onKeySelected

- `android/app/src/main/kotlin/com/vscodroid/keyboard/TextEntry.kt`: fun isTextEntry; fun virtualKeyboardEvents; val events; val now

- `android/app/src/main/kotlin/com/vscodroid/keyboard/TrackpadGesture.kt`: enum class TrackpadGear; fun forTotalDp; class TrackpadGesture; var totalDistancePx

### android/app/src/main/kotlin/com/vscodroid/service

- `android/app/src/main/kotlin/com/vscodroid/service/EditorGateway.kt`: val IDLE_NANOS; val FIRST_BYTE_NANOS; class EditorGateway; val ownClients

- `android/app/src/main/kotlin/com/vscodroid/service/NodeService.kt`: class NodeService; val tag; val binder; val serviceScope

- `android/app/src/main/kotlin/com/vscodroid/service/ProcessManager.kt`: class ProcessManager; val context; val isolatedGateway; val editorGateway

### android/app/src/main/kotlin/com/vscodroid/setup

- `android/app/src/main/kotlin/com/vscodroid/setup/BundledExtensionPlanner.kt`: fun retiredOwnExtensionDirs; fun base; val cut; val bundledBases

- `android/app/src/main/kotlin/com/vscodroid/setup/FirstRunExtensionInstaller.kt`: fun FirstRunSetup; val installed; val abandoned; val manifestFile

- `android/app/src/main/kotlin/com/vscodroid/setup/FirstRunSetup.kt`: class FirstRunSetup; val context; val assetBytes; val largestAssetBytes

- `android/app/src/main/kotlin/com/vscodroid/setup/FirstRunShellConfig.kt`: fun FirstRunSetup; val file; fun FirstRunSetup; val bundle

- `android/app/src/main/kotlin/com/vscodroid/setup/LegacyShellBlocks.kt`: fun modernizeLegacyBlocks; val OLD_DEFINITION; fun modernizeBlock; fun latin1Spelling

- `android/app/src/main/kotlin/com/vscodroid/setup/SetupFileIo.kt`: fun isSymlink; fun isSymlinkMode; fun isLeftBlank; fun writeAtomically

- `android/app/src/main/kotlin/com/vscodroid/setup/SetupSettingsMigrator.kt`: fun FirstRunSetup; val settingsFile; fun FirstRunSetup; val current

- `android/app/src/main/kotlin/com/vscodroid/setup/ToolchainCardState.kt`: enum class ToolchainCardMode; enum class ToolchainAction; enum class ToolchainBadge; val selected

- `android/app/src/main/kotlin/com/vscodroid/setup/ToolchainDerivedFiles.kt`: class ToolchainDerivedFiles; val GIT_HELPER_SCRIPTS; val GIT_CORE_SCRIPTS; val OPTION_LIST_VARS

- `android/app/src/main/kotlin/com/vscodroid/setup/ToolchainHelpers.kt`: fun toolchainTempDir; fun packDownloadPercent; fun toolchainIoExecutor; fun isAbandonedDownload

- `android/app/src/main/kotlin/com/vscodroid/setup/ToolchainHttpDownloader.kt`: class ToolchainHttpDownloader; class MissingFromRelease; class ManifestSignatureInvalid; class ReleaseMismatch

- `android/app/src/main/kotlin/com/vscodroid/setup/ToolchainManager.kt`: class ToolchainManager; val tag; val assetPackManager; val stateFile

- `android/app/src/main/kotlin/com/vscodroid/setup/ToolchainManifestVerifier.kt`: object ToolchainManifestVerifier; val P256_PRIME; val P256_A; val P256_B

- `android/app/src/main/kotlin/com/vscodroid/setup/ToolchainPickerAdapter.kt`: class ToolchainPickerAdapter; val mode; var onSelectionChanged; var onAction

- `android/app/src/main/kotlin/com/vscodroid/setup/ToolchainRegistry.kt`: object ToolchainRegistry; val packName; val displayName; val shortLabel

- `android/app/src/main/kotlin/com/vscodroid/setup/ToolchainUninstaller.kt`: class ToolchainUninstaller; enum class RemovalOutcome; val orphan; val hasUnreclaimableOverlap

### android/app/src/main/kotlin/com/vscodroid/storage

- `android/app/src/main/kotlin/com/vscodroid/storage/AllFilesAccess.kt`: object AllFilesAccess; fun questionNoLongerShown; fun granted; fun isGranted

- `android/app/src/main/kotlin/com/vscodroid/storage/EventQueueProbe.kt`: class EventQueueProbe; val dir; val watchFactory; val onLoss

- `android/app/src/main/kotlin/com/vscodroid/storage/ExclusiveMove.kt`: object ExclusiveMove; val FILE_KEY; enum class Outcome; fun move

- `android/app/src/main/kotlin/com/vscodroid/storage/SafDeleteJournal.kt`: val path; val isDirectory; val seenAt; val tries

- `android/app/src/main/kotlin/com/vscodroid/storage/SafDocumentClient.kt`: fun SafSyncEngine; val rowsByPath; val unsent; fun keptForGood

- `android/app/src/main/kotlin/com/vscodroid/storage/SafFolderRecord.kt`: class DeviceFolders; val folderRecordLock; fun parseDeviceFolders; val tags

- `android/app/src/main/kotlin/com/vscodroid/storage/SafFolderTags.kt`: interface FolderTags; fun read; fun ensure; object ExtendedAttributeFolderTags

- `android/app/src/main/kotlin/com/vscodroid/storage/SafInboundCopier.kt`: fun SafSyncEngine; val startTime; val receiptsBefore; val heldBefore

- `android/app/src/main/kotlin/com/vscodroid/storage/SafMirrorWatcher.kt`: fun SafSyncEngine; val room; val targets; val keys

- `android/app/src/main/kotlin/com/vscodroid/storage/SafOutboundWriter.kt`: fun SafSyncEngine; val held; val removed; val kept

- `android/app/src/main/kotlin/com/vscodroid/storage/SafStorageManager.kt`: class SafStorageManager; val context; val tag; val prefs

- `android/app/src/main/kotlin/com/vscodroid/storage/SafSyncEngine.kt`: class SafSyncEngine; val tag; var session; var isWatching

- `android/app/src/main/kotlin/com/vscodroid/storage/SafSyncModels.kt`: class FolderBusyException; class PendingRemovalsUnsavedException; val uri; val docId

- `android/app/src/main/kotlin/com/vscodroid/storage/SafSyncRecordStore.kt`: fun SafSyncEngine; var removed; val relative; val partial

- `android/app/src/main/kotlin/com/vscodroid/storage/SafUploadJournal.kt`: fun SafSyncEngine; fun SafSyncEngine; val nothingSent; fun SafSyncEngine

### android/app/src/main/kotlin/com/vscodroid/termux

- `android/app/src/main/kotlin/com/vscodroid/termux/TermuxCommand.kt`: val program; val arguments; val workingDirectory; fun extras

- `android/app/src/main/kotlin/com/vscodroid/termux/TermuxResult.kt`: val stdout; val stderr; val exitCode; val errorCode

- `android/app/src/main/kotlin/com/vscodroid/termux/TermuxResultReceiver.kt`: class TermuxResultReceiver; val id; val result; val bundle

- `android/app/src/main/kotlin/com/vscodroid/termux/TermuxRunBoard.kt`: class TermuxRunBoard; enum class SendFailure; var state; var onChange

- `android/app/src/main/kotlin/com/vscodroid/termux/TermuxRuns.kt`: object TermuxRuns; val board; var permissionOnlyInSettings

- `android/app/src/main/kotlin/com/vscodroid/termux/TermuxSender.kt`: object TermuxSender; fun intentFor; fun send; val answer

### android/app/src/main/kotlin/com/vscodroid/util

- `android/app/src/main/kotlin/com/vscodroid/util/AppNotices.kt`: fun isWideToastCodePoint; fun toastDisplayWidth; var width; var i

- `android/app/src/main/kotlin/com/vscodroid/util/CrashReporter.kt`: object CrashReporter; var defaultHandler; fun init; fun getLastCrash

- `android/app/src/main/kotlin/com/vscodroid/util/EditorLocale.kt`: object EditorLocale; fun available; fun resolveTag; val normalized

- `android/app/src/main/kotlin/com/vscodroid/util/Environment.kt`: object Environment; fun buildProcessEnvironment; val nativeLibDir; val filesDir

- `android/app/src/main/kotlin/com/vscodroid/util/Logger.kt`: object Logger; var debugEnabled; fun init; fun d

- `android/app/src/main/kotlin/com/vscodroid/util/MainThreadWatch.kt`: object MainThreadWatch; fun shouldWatch; fun install

- `android/app/src/main/kotlin/com/vscodroid/util/Notices.kt`: object Notices; val BUNDLED; val LICENSE_TEXTS; fun read

- `android/app/src/main/kotlin/com/vscodroid/util/PortFinder.kt`: object PortFinder; val LOOPBACK; fun rememberedPort; fun getOrAllocatePort

- `android/app/src/main/kotlin/com/vscodroid/util/ServerLog.kt`: class ServerLog; fun append; val size; fun tail

- `android/app/src/main/kotlin/com/vscodroid/util/StorageManager.kt`: object StorageManager; fun getStorageBreakdown; val filesDir; val cacheDir

- `android/app/src/main/kotlin/com/vscodroid/util/ViewInsets.kt`: fun View; val bars; fun Activity; fun Activity

- `android/app/src/main/kotlin/com/vscodroid/util/WebViewVersion.kt`: object WebViewVersion; fun majorVersionOf; fun isBelowMinimum; val major

### android/app/src/main/kotlin/com/vscodroid/webview

- `android/app/src/main/kotlin/com/vscodroid/webview/DownloadCoordinator.kt`: enum class DownloadOutcome; fun providerWorkExecutor; class DocumentMeasure; val length

- `android/app/src/main/kotlin/com/vscodroid/webview/DownloadNaming.kt`: val CONTENT_DISPOSITION_EXTENDED; val CONTENT_DISPOSITION_PLAIN; fun downloadFileName; fun safeFileName

- `android/app/src/main/kotlin/com/vscodroid/webview/EditorWebView.kt`: class EditorWebView; fun realTextEditor; val real; fun logAnswer

- `android/app/src/main/kotlin/com/vscodroid/webview/SecretStorageKey.kt`: class SecretStorageKey; val file; val syncDirectory; var cached

- `android/app/src/main/kotlin/com/vscodroid/webview/TextEditorHold.kt`: class TextEditorHold; val now; val onAnswer; var armedAt

- `android/app/src/main/kotlin/com/vscodroid/webview/VSCodroidWebChromeClient.kt`: fun consoleSourceIsEditor; val origin; class VSCodroidWebChromeClient; val navigationIsOurs

- `android/app/src/main/kotlin/com/vscodroid/webview/VSCodroidWebView.kt`: object VSCodroidWebView; fun configure; fun addPlainTextPageScript; fun plainTextPageScript

- `android/app/src/main/kotlin/com/vscodroid/webview/VSCodroidWebViewClient.kt`: fun filterPublishedRoots; val overlapping; val name; fun staticResourceRoots

- `android/app/src/main/kotlin/com/vscodroid/webview/WorkspaceGate.kt`: class WorkspaceQuestion; val key; val path; val name

- `android/app/src/main/kotlin/com/vscodroid/webview/WorkspaceMembers.kt`: fun workspaceMemberPaths; val file; val text; fun workspaceMembersOf

- `android/app/src/main/kotlin/com/vscodroid/webview/WorkspaceOpensWith.kt`: class WalkLimits; val maxEntries; val maxDepth; val maxTotal

- `android/app/src/main/kotlin/com/vscodroid/webview/WorkspaceResourcePublication.kt`: class WorkspaceResourcePublication; var value; fun publish; fun roots

- `android/app/src/main/kotlin/com/vscodroid/webview/WorkspaceTrust.kt`: class WorkspaceTrust; val prefs; val projectsRoot; val mirrorsRoot

### android/app/src/test/kotlin/com/vscodroid

- `android/app/src/test/kotlin/com/vscodroid/ActivityBarItemSizeTest.kt`: class ActivityBarItemSizeTest; val stylesheet; val patch; val floor

- `android/app/src/test/kotlin/com/vscodroid/ActivityRetentionTest.kt`: class ActivityRetentionTest; val source; fun blockAt; fun code

- `android/app/src/test/kotlin/com/vscodroid/ActivityTeardownTest.kt`: class ActivityTeardownTest; val source; fun body; fun code

- `android/app/src/test/kotlin/com/vscodroid/AlertDialogContrastTest.kt`: class AlertDialogContrastTest; fun parseXml; val file; fun colorsIn

- `android/app/src/test/kotlin/com/vscodroid/Android10WiringTest.kt`: class Android10WiringTest; fun source; val text; val text

- `android/app/src/test/kotlin/com/vscodroid/AnnouncedReasonTest.kt`: class AnnouncedReasonTest; val alreadySaid

- `android/app/src/test/kotlin/com/vscodroid/AuthBootstrapTest.kt`: class AuthBootstrapTest; val result

- `android/app/src/test/kotlin/com/vscodroid/AwayFromHomeNoticeTranslationTest.kt`: class AwayFromHomeNoticeTranslationTest; fun strings; val root; val parser

- `android/app/src/test/kotlin/com/vscodroid/AwayFromHomeWiringTest.kt`: class AwayFromHomeWiringTest; fun read; val screen; val service

- `android/app/src/test/kotlin/com/vscodroid/BackAndServiceStartTest.kt`: class BackAndServiceStartTest; val source; fun code; val back

- `android/app/src/test/kotlin/com/vscodroid/BackupRulesParityTest.kt`: class BackupRulesParityTest; val manifest; val legacy; val modern

- `android/app/src/test/kotlin/com/vscodroid/BridgeCallbackThreadHopTest.kt`: class BridgeCallbackThreadHopTest; val mainActivity; val exempt; fun bridgeCallbacks

- `android/app/src/test/kotlin/com/vscodroid/BridgeCommandDeadlineTest.kt`: class BridgeCommandDeadlineTest; fun script; val root; val matches

- `android/app/src/test/kotlin/com/vscodroid/BridgeRelayReachTest.kt`: class BridgeRelayReachTest; val source; fun code; val relay

- `android/app/src/test/kotlin/com/vscodroid/BugReportClipTest.kt`: class BugReportClipTest; val events; val flags; var builtOn

- `android/app/src/test/kotlin/com/vscodroid/CallbackRelayTest.kt`: class CallbackRelayTest; val payload; val uri; val uri

- `android/app/src/test/kotlin/com/vscodroid/CaretDragWiringTest.kt`: class CaretDragWiringTest; fun mainActivity; val source; val bridgeToken

- `android/app/src/test/kotlin/com/vscodroid/ColorPickerCompactCssTest.kt`: class ColorPickerCompactCssTest; val injected; val cssLines; val fullCss

- `android/app/src/test/kotlin/com/vscodroid/ComposingEnterWiringTest.kt`: class ComposingEnterWiringTest; fun mainActivity; fun shippedWorkbench; val workbench

- `android/app/src/test/kotlin/com/vscodroid/ConnectionCookieTest.kt`: class ConnectionCookieTest; val port; val cookies; val logged

- `android/app/src/test/kotlin/com/vscodroid/CrashDialogExitTest.kt`: class CrashDialogExitTest; val source; fun body; fun code

- `android/app/src/test/kotlin/com/vscodroid/DeviceFolderOpenThreadTest.kt`: class DeviceFolderOpenThreadTest; val source; fun body; val declaration

- `android/app/src/test/kotlin/com/vscodroid/DeviceFolderPayloadTest.kt`: class DeviceFolderPayloadTest; val producerSource; fun sent; fun consumerSource

- `android/app/src/test/kotlin/com/vscodroid/DeviceFolderTargetTest.kt`: class DeviceFolderTargetTest; val root; val hash; val copy

- `android/app/src/test/kotlin/com/vscodroid/DialogLifetimeGuardsTest.kt`: class DialogLifetimeGuardsTest; val source; fun code; val about

- `android/app/src/test/kotlin/com/vscodroid/DismissOnFinishingScreenTest.kt`: class DismissOnFinishingScreenTest; val code; val guards; val finishingBeforeDismiss

- `android/app/src/test/kotlin/com/vscodroid/EditorEntryTest.kt`: class EditorEntryTest; val source; val manifest; fun code

- `android/app/src/test/kotlin/com/vscodroid/EditorOriginOwnershipTest.kt`: class EditorOriginOwnershipTest; val scripts; fun setUp; val reader

- `android/app/src/test/kotlin/com/vscodroid/ExtensionCallbackTest.kt`: class ExtensionCallbackTest; class AuthTabWindowTest; val original; val other

- `android/app/src/test/kotlin/com/vscodroid/FirstRunRepairsTest.kt`: class FirstRunRepairsTest; val io; fun threadName; fun stop

- `android/app/src/test/kotlin/com/vscodroid/FolderPickerPendingTest.kt`: class FolderPickerPendingTest; val source; fun code; val at

- `android/app/src/test/kotlin/com/vscodroid/FullScreenWiringTest.kt`: class FullScreenWiringTest; fun mainActivity; val source; val bridgeToken

- `android/app/src/test/kotlin/com/vscodroid/HardwareTypingWiringTest.kt`: class HardwareTypingWiringTest; fun read; val dispatch; val delegates

- `android/app/src/test/kotlin/com/vscodroid/InjectedScriptApiTest.kt`: class InjectedScriptApiTest; val mainActivity; val offenders; val file

- `android/app/src/test/kotlin/com/vscodroid/JsSizedElementFloorTest.kt`: class JsSizedElementFloorTest; val injected; val jsSized; val heightDecl

- `android/app/src/test/kotlin/com/vscodroid/KeyboardGuardWiringTest.kt`: class KeyboardGuardWiringTest; fun mainActivity; val source; val injected

- `android/app/src/test/kotlin/com/vscodroid/KeyboardRotationCallSiteTest.kt`: class KeyboardRotationCallSiteTest; val events; val reply; fun setView

- `android/app/src/test/kotlin/com/vscodroid/LeaveCurtainWiringTest.kt`: class LeaveCurtainWiringTest; fun mainActivity; fun shippedWorkbench; val workbench

- `android/app/src/test/kotlin/com/vscodroid/ListEditKeeperWiringTest.kt`: class ListEditKeeperWiringTest; fun mainActivity; val source; val bridgeToken

- `android/app/src/test/kotlin/com/vscodroid/LoadingPlaceholderTest.kt`: class LoadingPlaceholderTest; val source; val plain; val calls

- `android/app/src/test/kotlin/com/vscodroid/LogTaint.kt`: object LogTaint; val SOURCES; val WEBVIEW_NAME; val URI_NAME

- `android/app/src/test/kotlin/com/vscodroid/LogTaintWebViewSourceTest.kt`: class LogTaintWebViewSourceTest; fun method; fun assertLeaks; val labelled

- `android/app/src/test/kotlin/com/vscodroid/MainActivityConfigChangesTest.kt`: class MainActivityConfigChangesTest; fun declared; val manifest; val document

- `android/app/src/test/kotlin/com/vscodroid/MemoryPressureTest.kt`: class MemoryPressureTest; class MemoryPressureHandlerScriptTest; val source; val script

- `android/app/src/test/kotlin/com/vscodroid/MenuSeparatorFloorTest.kt`: class MenuSeparatorFloorTest; val injected; val buildScript; val mobileMenuBlock

- `android/app/src/test/kotlin/com/vscodroid/MirrorNoticeNameTest.kt`: class MirrorNoticeNameTest; val root; val sep; fun folder

- `android/app/src/test/kotlin/com/vscodroid/MirrorReclaimWiringTest.kt`: class MirrorReclaimWiringTest; val mainActivity; val storageManager; fun methodBody

- `android/app/src/test/kotlin/com/vscodroid/NarrowWindowPatchTest.kt`: class NarrowWindowPatchTest; val patch; val addedLines; val list

- `android/app/src/test/kotlin/com/vscodroid/NavigationLifetimeTest.kt`: class NavigationLifetimeTest; val loads; fun setUp; val service

- `android/app/src/test/kotlin/com/vscodroid/NoHardLinkCallSiteTest.kt`: class NoHardLinkCallSiteTest; val hardLink; val scanned; val offenders

- `android/app/src/test/kotlin/com/vscodroid/NoticeWiringTest.kt`: class NoticeWiringTest; val sourceRoot; val offenders; val rel

- `android/app/src/test/kotlin/com/vscodroid/OpenFolderPickerPatchTest.kt`: class OpenFolderPickerPatchTest; val patch; val addedLines; fun declaredCommands

- `android/app/src/test/kotlin/com/vscodroid/PackStatusTest.kt`: class PackStatusTest; class CurrentDownloadTest; val queue; class DownloadStateWiringTest

- `android/app/src/test/kotlin/com/vscodroid/PackagingDeclarationTest.kt`: class PackagingDeclarationTest; val buildScript; val script; val packaging

- `android/app/src/test/kotlin/com/vscodroid/PackagingGateArmingTest.kt`: class PackagingGateArmingTest; val buildScript; fun taskBody; val script

- `android/app/src/test/kotlin/com/vscodroid/PickerSpendGuardTest.kt`: class PickerSpendGuardTest

- `android/app/src/test/kotlin/com/vscodroid/PreservedDeviceNameTest.kt`: class PreservedDeviceNameTest; val name; val source; val listener

- `android/app/src/test/kotlin/com/vscodroid/ProjectsReloadChecksTest.kt`: class ProjectsReloadChecksTest; class Run; val waits; val toldAt

- `android/app/src/test/kotlin/com/vscodroid/RendererCrashLoopTest.kt`: class RendererCrashLoopTest; val source; fun code; val times

- `android/app/src/test/kotlin/com/vscodroid/RendererDeathNoteTest.kt`: class RendererDeathNoteTest; fun tearDown; val order; val context

- `android/app/src/test/kotlin/com/vscodroid/RepairNoticeWiringTest.kt`: class RepairNoticeWiringTest; val splash; val create; val files

- `android/app/src/test/kotlin/com/vscodroid/RestoreWatcherCoverageTest.kt`: class RestoreWatcherCoverageTest; val mirrors; val watched; val watchedUri

- `android/app/src/test/kotlin/com/vscodroid/SafFailureLoggingTest.kt`: class SafFailureLoggingTest; val source; val classOnly; fun statement

- `android/app/src/test/kotlin/com/vscodroid/SafFolderQuestionTest.kt`: class SafFolderQuestionTest; val uri; val opened; val asked

- `android/app/src/test/kotlin/com/vscodroid/ScreenTurnTest.kt`: class ScreenTurnTest; fun field; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/ServerGaveUpPageTest.kt`: class ServerGaveUpPageTest; val plain; val hostile; val escaped

- `android/app/src/test/kotlin/com/vscodroid/ServerReadinessCallSiteTest.kt`: class ServerReadinessCallSiteTest; val events; var now; fun field

- `android/app/src/test/kotlin/com/vscodroid/ServerReadinessDecisionTest.kt`: class ServerReadinessDecisionTest

- `android/app/src/test/kotlin/com/vscodroid/ServerReadyNavigationTest.kt`: class ServerReadyNavigationTest; fun mainActivity; val body; val body

- `android/app/src/test/kotlin/com/vscodroid/ServiceCallbacksTeardownTest.kt`: class ServiceCallbacksTeardownTest; class OnTheService; var ready; var error

- `android/app/src/test/kotlin/com/vscodroid/ServiceWorkerRetentionTest.kt`: class ServiceWorkerRetentionTest; val source; fun scannableSource; val text

- `android/app/src/test/kotlin/com/vscodroid/SetupProgressIndeterminateTest.kt`: class SetupProgressIndeterminateTest; val statusText; val progressBar; val states

- `android/app/src/test/kotlin/com/vscodroid/ShortWindowPatchTest.kt`: class ShortWindowPatchTest; val patch; val addedLines; val removedLines

- `android/app/src/test/kotlin/com/vscodroid/ShortWindowYieldPatchTest.kt`: class ShortWindowYieldPatchTest; val patch; val addedLines; val decision

- `android/app/src/test/kotlin/com/vscodroid/SlowStartNoticeTest.kt`: class SlowStartNoticeTest; val events; var ready; var error

- `android/app/src/test/kotlin/com/vscodroid/SourceScan.kt`: object SourceScan; enum class LexMode; class TemplateFrame; enum class JsMode

- `android/app/src/test/kotlin/com/vscodroid/SourceScanTest.kt`: class SourceScanTest; val source; val types; fun other

- `android/app/src/test/kotlin/com/vscodroid/SplashFirstRunRepairsTest.kt`: class SplashFirstRunRepairsTest; val source; fun code; val fileRepairs

- `android/app/src/test/kotlin/com/vscodroid/SplashLifetimeTest.kt`: class SplashLifetimeTest; val source; val layout; fun code

- `android/app/src/test/kotlin/com/vscodroid/StartColorTest.kt`: class StartColorTest; val editor; val prefs; val context

- `android/app/src/test/kotlin/com/vscodroid/StaticMockCleanupTest.kt`: class StaticMockCleanupTest; val stillMocked

- `android/app/src/test/kotlin/com/vscodroid/StringResourceDashTest.kt`: class StringResourceDashTest; val banned; fun stringFiles; fun dashesIn

- `android/app/src/test/kotlin/com/vscodroid/SyncDialogTeardownTest.kt`: class SyncDialogTeardownTest; val file; val source; fun body

- `android/app/src/test/kotlin/com/vscodroid/SyncFailureNoticeTest.kt`: class SyncFailureNoticeTest; val safCoordinator; val proseLiteral; fun prose

- `android/app/src/test/kotlin/com/vscodroid/SyncProgressThrottleTest.kt`: class SyncProgressThrottleTest

- `android/app/src/test/kotlin/com/vscodroid/TlsNoticeClockTest.kt`: class TlsNoticeClockTest; val source; val notice

- `android/app/src/test/kotlin/com/vscodroid/ToolchainForegroundRefreshTest.kt`: class ToolchainForegroundRefreshTest; val source; val refresh; val launch

- `android/app/src/test/kotlin/com/vscodroid/ToolchainRemoveDialogTest.kt`: class ToolchainRemoveDialogTest; val activity; val manifest; val code

- `android/app/src/test/kotlin/com/vscodroid/ToolchainSetupHandOffTest.kt`: class ToolchainSetupHandOffTest; val source; val create; val install

- `android/app/src/test/kotlin/com/vscodroid/ToolchainShortcutTest.kt`: class ToolchainShortcutTest; fun tearDown; val shortcut; val shortcut

- `android/app/src/test/kotlin/com/vscodroid/ToolchainSubscriptionTest.kt`: class ToolchainSubscriptionTest; fun outstandingOf; fun gone; val outstanding

- `android/app/src/test/kotlin/com/vscodroid/TouchContextMenuWiringTest.kt`: class TouchContextMenuWiringTest; fun mainActivity; fun body; fun scriptBody

- `android/app/src/test/kotlin/com/vscodroid/TrustedFoldersWiringTest.kt`: class TrustedFoldersWiringTest; val screen; fun code; fun squash

- `android/app/src/test/kotlin/com/vscodroid/UiScaleScriptWiringTest.kt`: class UiScaleScriptWiringTest; val source; fun code; val setup

- `android/app/src/test/kotlin/com/vscodroid/WebViewCacheEpochTest.kt`: class WebViewCacheEpochTest; val source; val setup; val drop

- `android/app/src/test/kotlin/com/vscodroid/WebViewPreWarmTest.kt`: class WebViewPreWarmTest; fun setUp; fun tearDown; var reached

- `android/app/src/test/kotlin/com/vscodroid/WorkbenchPageTest.kt`: class WorkbenchPageTest; val port

- `android/app/src/test/kotlin/com/vscodroid/WorkbenchPatchBehavior.kt`: object WorkbenchPatchBehavior; val result

- `android/app/src/test/kotlin/com/vscodroid/WorkspaceCopyAdoptionTest.kt`: class WorkspaceCopyAdoptionTest; val root; val first; val second

- `android/app/src/test/kotlin/com/vscodroid/WorkspaceTrustFlowTest.kt`: class WorkspaceTrustFlowTest; val loads; fun field; fun openFolder

- `android/app/src/test/kotlin/com/vscodroid/WorkspaceTrustWiringTest.kt`: class WorkspaceTrustWiringTest; val screen; fun code; fun squash

- `android/app/src/test/kotlin/com/vscodroid/WorkspaceUrlRoundTripTest.kt`: class WorkspaceUrlRoundTripTest; val token; val workspace; val folder

### android/app/src/test/kotlin/com/vscodroid/bridge

- `android/app/src/test/kotlin/com/vscodroid/bridge/AuthPageGenerationTest.kt`: class AuthPageGenerationTest; val security; val bridge; val token

- `android/app/src/test/kotlin/com/vscodroid/bridge/BridgeApiSpecParityTest.kt`: class BridgeApiSpecParityTest; val spec; fun registered; fun documented

- `android/app/src/test/kotlin/com/vscodroid/bridge/BridgeDiskWorkOffThreadTest.kt`: class BridgeDiskWorkOffThreadTest; val security; val context; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/bridge/BridgeRefusalLanguageTest.kt`: class BridgeRefusalLanguageTest; val sources; fun declarations; val pattern

- `android/app/src/test/kotlin/com/vscodroid/bridge/BridgeTokenUniformityTest.kt`: class BridgeTokenUniformityTest; class Fixture; val security; val context

- `android/app/src/test/kotlin/com/vscodroid/bridge/ClipboardReadTest.kt`: class ClipboardReadTest; fun setUp; fun tearDown; fun clipOf

- `android/app/src/test/kotlin/com/vscodroid/bridge/KeygenBudgetTest.kt`: class KeygenBudgetTest; val bridge; val relay; fun read

- `android/app/src/test/kotlin/com/vscodroid/bridge/LogRelayRedactionTest.kt`: class LogRelayRedactionTest; val token; val logged; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/bridge/MirrorRemovalAdmissionTest.kt`: class MirrorRemovalAdmissionTest; val security; val pending; val removed

- `android/app/src/test/kotlin/com/vscodroid/bridge/OpenExternalUrlRefusalTest.kt`: class OpenExternalUrlRefusalTest; val security; fun handBackArmedRequests; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/bridge/PageSuppliedLoggingTest.kt`: class PageSuppliedLoggingTest; val bridge; fun bridgeMethods; fun stripComments

- `android/app/src/test/kotlin/com/vscodroid/bridge/RecentFolderClaimTest.kt`: class RecentFolderClaimTest; val treeUri; val security; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/bridge/RecentFolderLoggingTest.kt`: class RecentFolderLoggingTest; val treeUri; val folderName; val emitted

- `android/app/src/test/kotlin/com/vscodroid/bridge/ReclaimSafMirrorContractTest.kt`: class ReclaimSafMirrorContractTest; val security; val context; fun silenceRejectionLog

- `android/app/src/test/kotlin/com/vscodroid/bridge/SecurityManagerTest.kt`: class SecurityManagerTest; fun setUp; fun tearDown; val token

- `android/app/src/test/kotlin/com/vscodroid/bridge/SessionTokenEntropyTest.kt`: class SessionTokenEntropyTest; fun silenceLogger; fun tearDown; fun tokens

- `android/app/src/test/kotlin/com/vscodroid/bridge/SshKeyStateTest.kt`: class SshKeyStateTest; val security; val sshDir; val privateKey

- `android/app/src/test/kotlin/com/vscodroid/bridge/ToolchainBridgeSubscriptionTest.kt`: class ToolchainBridgeSubscriptionTest; val registered; fun setUp; val source

- `android/app/src/test/kotlin/com/vscodroid/bridge/ToolchainManagerContextTest.kt`: class ToolchainManagerContextTest; fun setUp; val filesDir; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/bridge/UrlAllowlistWiringTest.kt`: class UrlAllowlistWiringTest; fun setUp; fun tearDown; fun stubUri

- `android/app/src/test/kotlin/com/vscodroid/bridge/WorkspaceResourceBridgeTest.kt`: class WorkspaceResourceBridgeTest; fun tearDown; fun onlyCurrentAuthenticatedPublicationsReplaceTheCompleteRootSet; val generation

### android/app/src/test/kotlin/com/vscodroid/keyboard

- `android/app/src/test/kotlin/com/vscodroid/keyboard/EdgeBackGestureTest.kt`: class EdgeBackGestureTest; val width; val inset; val gesture

- `android/app/src/test/kotlin/com/vscodroid/keyboard/ExtraKeyModifierStalenessTest.kt`: class ExtraKeyModifierStalenessTest; fun code; val file; var inBlock

- `android/app/src/test/kotlin/com/vscodroid/keyboard/ExtraKeyModifierSyncTest.kt`: class ExtraKeyModifierSyncTest; fun code; val file; var inBlock

- `android/app/src/test/kotlin/com/vscodroid/keyboard/ExtraKeyPressStateTest.kt`: class ExtraKeyPressStateTest; fun button; fun touchListener; fun touchEnd

- `android/app/src/test/kotlin/com/vscodroid/keyboard/ExtraKeyQueryOwnershipTest.kt`: class ExtraKeyQueryOwnershipTest; fun injector; fun tearDown; val query

- `android/app/src/test/kotlin/com/vscodroid/keyboard/ExtraKeyRowPopupTest.kt`: class ExtraKeyRowPopupTest; fun code; val file; var inBlock

- `android/app/src/test/kotlin/com/vscodroid/keyboard/ExtraKeyToggleStateTest.kt`: class ExtraKeyToggleStateTest; fun adapter; val adapter; val row

- `android/app/src/test/kotlin/com/vscodroid/keyboard/HardwareKeyboardTest.kt`: class HardwareKeyboardTest; val kotlinSources; val manifest; fun bodyOf

- `android/app/src/test/kotlin/com/vscodroid/keyboard/HardwareTypingTest.kt`: class HardwareTypingTest; val keyboard; val alphabetic; fun typing

- `android/app/src/test/kotlin/com/vscodroid/keyboard/KeyInjectorEscapingTest.kt`: class KeyInjectorEscapingTest; val script; val webView; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/keyboard/KeyInjectorLatchTest.kt`: class KeyInjectorLatchTest; val script; val webView; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/keyboard/KeyInjectorShiftTest.kt`: class KeyInjectorShiftTest; val script; val webView; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/keyboard/KeyInjectorTextEntryTest.kt`: class KeyInjectorTextEntryTest; val webView; val down; val up

- `android/app/src/test/kotlin/com/vscodroid/keyboard/KeyMappingTest.kt`: class KeyMappingTest; val allMappedKeys; val keyDef; val keyDef

- `android/app/src/test/kotlin/com/vscodroid/keyboard/KeyPageConfigTest.kt`: class KeyPageConfigTest; val page; val tab; val esc

- `android/app/src/test/kotlin/com/vscodroid/keyboard/KeyRowAccessibilityTest.kt`: class KeyRowAccessibilityTest; val mainSources; fun source; val file

- `android/app/src/test/kotlin/com/vscodroid/keyboard/KeyRowWindowHeightTest.kt`: class KeyRowWindowHeightTest; fun page; fun height; val window

- `android/app/src/test/kotlin/com/vscodroid/keyboard/KeyboardDismissalTest.kt`: class KeyboardDismissalTest; class Harness; var now; var visible

- `android/app/src/test/kotlin/com/vscodroid/keyboard/LongPressPlacementTest.kt`: class LongPressPlacementTest; val anchorLeft; val anchorTop; val anchorWidth

- `android/app/src/test/kotlin/com/vscodroid/keyboard/QuickActionsPageTest.kt`: class QuickActionsPageTest; val label; val value; val modifiers

- `android/app/src/test/kotlin/com/vscodroid/keyboard/TrackpadGestureTest.kt`: class TrackpadGestureTest; fun driveDp; val steps; val gesture

### android/app/src/test/kotlin/com/vscodroid/service

- `android/app/src/test/kotlin/com/vscodroid/service/AdoptionNoteWireTest.kt`: class AdoptionNoteWireTest; val serverJs; fun source; fun pidNoteWrite

- `android/app/src/test/kotlin/com/vscodroid/service/DisplayLanguageTest.kt`: class DisplayLanguageTest; fun serverJsCode; val base; val path

- `android/app/src/test/kotlin/com/vscodroid/service/EditorBackendCloseTest.kt`: class EditorBackendCloseTest; val socket; val backend; val backend

- `android/app/src/test/kotlin/com/vscodroid/service/EditorEndOnLinuxTest.kt`: class EditorEndOnLinuxTest; val started; val signals; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/service/EditorGatewayTest.kt`: class EditorGatewayTest; val everyClient; var ownClients; val gateway

- `android/app/src/test/kotlin/com/vscodroid/service/EditorShutdownTest.kt`: class EditorShutdownTest; val killed; val note; val runId

- `android/app/src/test/kotlin/com/vscodroid/service/GatewayTestSupport.kt`: fun openUnixServerChannel; fun openUnixClientChannel; fun errnoException; fun mockEditorGateway

- `android/app/src/test/kotlin/com/vscodroid/service/HeapSettingManifestParityTest.kt`: class HeapSettingManifestParityTest; fun manifest; val extensions; val dirs

- `android/app/src/test/kotlin/com/vscodroid/service/HeapValueAttributionTest.kt`: class HeapValueAttributionTest; fun exercise; val fixture; val settings

- `android/app/src/test/kotlin/com/vscodroid/service/NodeServiceCrashEpochTest.kt`: class NodeServiceCrashEpochTest; val fixture; val context; val manager

- `android/app/src/test/kotlin/com/vscodroid/service/NodeServiceHoldRefusedTest.kt`: class NodeServiceHoldRefusedTest; val gaveUpCalls; var stopSelfCount; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/service/NodeServiceStopTest.kt`: class NodeServiceStopTest; val events; val posted; val release

- `android/app/src/test/kotlin/com/vscodroid/service/NodeServiceTerminalStateTest.kt`: class NodeServiceTerminalStateTest; val holders; var storedHome; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/service/NodeServiceTest.kt`: class RestartBudgetTest; val uptimeMs; val startLatencyMs; var readyAt

- `android/app/src/test/kotlin/com/vscodroid/service/OwnLoopbackClientsTest.kt`: class OwnLoopbackClientsTest; val loopback; val listener; val duplicates

- `android/app/src/test/kotlin/com/vscodroid/service/ProcessManagerStartOriginTest.kt`: class ProcessManagerStartOriginTest; var storedHome; val gateways; val managers

- `android/app/src/test/kotlin/com/vscodroid/service/ProcessManagerTest.kt`: class ProcessManagerTest; fun setUp; fun tearDown; fun printedOutput

- `android/app/src/test/kotlin/com/vscodroid/service/ProcessPidTest.kt`: class ProcessPidTest; fun setUp; val context; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/service/ServerListeningLineWireTest.kt`: class ServerListeningLineWireTest; val serverMain; val bootstrap

- `android/app/src/test/kotlin/com/vscodroid/service/SettingsProbeMissTest.kt`: class SettingsProbeMissTest; val reader; val guard; val logged

- `android/app/src/test/kotlin/com/vscodroid/service/SpawnFailureLoggedTest.kt`: class SpawnFailureLoggedTest; val missing; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/service/WorkerHostShutdownPatchTest.kt`: class WorkerHostShutdownPatchTest; val patch; fun source; fun addedLines

### android/app/src/test/kotlin/com/vscodroid/setup

- `android/app/src/test/kotlin/com/vscodroid/setup/AbandonedDownloadSweepTest.kt`: class AbandonedDownloadSweepTest; fun setUp; fun tearDown; fun abandoned

- `android/app/src/test/kotlin/com/vscodroid/setup/AbandonedUnpackTest.kt`: class AbandonedUnpackTest; val fetched; val shippedSource; val shippedManifest

- `android/app/src/test/kotlin/com/vscodroid/setup/AtomicWriteFailure.kt`: class AtomicWriteFailure; val attempts; val enabled; fun blockAtomicWritesTo

- `android/app/src/test/kotlin/com/vscodroid/setup/AtomicWriteFailureTest.kt`: class AtomicWriteFailureTest; fun setUp; fun tearDown; val first

- `android/app/src/test/kotlin/com/vscodroid/setup/BashrcAtomicityTest.kt`: class BashrcAtomicityTest; val legacyBashrc; val currentMarker; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/BundledExtensionHostTest.kt`: class BundledExtensionHostTest; val extensionsDir; fun ourExtensions; val extensions

- `android/app/src/test/kotlin/com/vscodroid/setup/BundledExtensionNlsTest.kt`: class BundledExtensionNlsTest; val extensionsDir; fun ourDirs; fun stringsIn

- `android/app/src/test/kotlin/com/vscodroid/setup/BundledExtensionRefreshTest.kt`: class BundledExtensionRefreshTest; val dirName; val extensionsDir; val installed

- `android/app/src/test/kotlin/com/vscodroid/setup/BundledExtensionVersionTest.kt`: class BundledExtensionVersionTest; val extensionsDir; val dirs; val disagreements

- `android/app/src/test/kotlin/com/vscodroid/setup/BundledExtractionSplitTest.kt`: class BundledExtractionSplitTest; val ourMonitor; val ourWelcome; val fetchedIcons

- `android/app/src/test/kotlin/com/vscodroid/setup/BundledIdRecordTest.kt`: class BundledIdRecordTest; val BUNDLED_IDS_KEY; val bundledDir; val theirsDir

- `android/app/src/test/kotlin/com/vscodroid/setup/BundledManifestReconcileTest.kt`: class BundledManifestReconcileTest; val welcome; val safBridge; val serveNetwork

- `android/app/src/test/kotlin/com/vscodroid/setup/CancelReleaseOrderingTest.kt`: class CancelReleaseOrderingTest; val manager; fun cancelBody; val body

- `android/app/src/test/kotlin/com/vscodroid/setup/ClaudeLauncherSettingsTest.kt`: class ClaudeLauncherSettingsTest; fun setUp; val nativeLibDir; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/CommandReferenceTest.kt`: class CommandReferenceTest; val extensionsDir; val kotlinDir; val stringsFile

- `android/app/src/test/kotlin/com/vscodroid/setup/CommentedManagedSettingsTest.kt`: class CommentedManagedSettingsTest; val shell; val git; val wrapper

- `android/app/src/test/kotlin/com/vscodroid/setup/CopilotAliasRepairTest.kt`: class CopilotAliasRepairTest; val reh; val extensionGh; val alias

- `android/app/src/test/kotlin/com/vscodroid/setup/CreateDirectoriesTest.kt`: class CreateDirectoriesTest; fun setUp; fun tearDown; fun createDirectories

- `android/app/src/test/kotlin/com/vscodroid/setup/DroppedBuiltInExtensionTest.kt`: class DroppedBuiltInExtensionTest; val builtIns; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/EditorMenusManifestTest.kt`: class EditorMenusManifestTest; val extensionsDir; fun ourDirs; fun editorMenus

- `android/app/src/test/kotlin/com/vscodroid/setup/ElfHeaderTest.kt`: class ElfHeaderTest; fun bytes; val elf; val script

- `android/app/src/test/kotlin/com/vscodroid/setup/EngineConsentRestoreTest.kt`: class EngineConsentRestoreTest; val key; val before; val oracle

- `android/app/src/test/kotlin/com/vscodroid/setup/EngineConsentSetupRunTest.kt`: class EngineConsentSetupRunTest; val strings; val ints; val settings

- `android/app/src/test/kotlin/com/vscodroid/setup/EnvironmentPathOrderTest.kt`: class EnvironmentPathOrderTest; val nativeLibDir; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/ExecPreloadEnvTest.kt`: class ExecPreloadEnvTest; val nativeLibDir; val dataDir; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/ExecPreloadRepairTest.kt`: class ExecPreloadRepairTest; val packageInfo; val installed; val shipped

- `android/app/src/test/kotlin/com/vscodroid/setup/ExecTrampolineRowLimitTest.kt`: class ExecTrampolineRowLimitTest; val source; val limit

- `android/app/src/test/kotlin/com/vscodroid/setup/ExecutableRepairTest.kt`: class ExecutableRepairTest; fun elf; fun script; val jvmIsLink

- `android/app/src/test/kotlin/com/vscodroid/setup/ExtensionManifestCaseTest.kt`: class ExtensionManifestCaseTest; var previousBundled; fun setUp; val prefs

- `android/app/src/test/kotlin/com/vscodroid/setup/ExtensionSweepLinkTest.kt`: class ExtensionSweepLinkTest; val project; val extensions; val swept

- `android/app/src/test/kotlin/com/vscodroid/setup/ExtensionsCreditTest.kt`: class ExtensionsCreditTest; val extensionsDir; val bundledPython; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/ExtensionsManifestWriteTest.kt`: class ExtensionsManifestWriteTest; val BUNDLED_IDS_KEY; val dirName; val expectedId

- `android/app/src/test/kotlin/com/vscodroid/setup/ExtractionAllocationTest.kt`: class ExtractionAllocationTest; val writtenKeys; val listings; val lengths

- `android/app/src/test/kotlin/com/vscodroid/setup/ExtractionDestinationPreservationTest.kt`: class ExtractionDestinationPreservationTest; val reports; val javaRoot; val assetBytes

- `android/app/src/test/kotlin/com/vscodroid/setup/ExtractionProgressBandTest.kt`: class ExtractionProgressBandTest; val reports; val fileBytes; val recordedUsrBytes

- `android/app/src/test/kotlin/com/vscodroid/setup/ExtractionResumeTest.kt`: class ExtractionResumeTest; val firstAsset; val tampered; val secondAsset

- `android/app/src/test/kotlin/com/vscodroid/setup/FirstRunAssetWalkTest.kt`: class FirstRunAssetWalkTest; class TrackedStream; val delegate; val path

- `android/app/src/test/kotlin/com/vscodroid/setup/FirstRunEditorDefaultsTest.kt`: class FirstRunEditorDefaultsTest; fun setUp; val nativeLibDir; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/FirstRunPrefsCommitTest.kt`: class FirstRunPrefsCommitTest; val source; fun editStatements; val code

- `android/app/src/test/kotlin/com/vscodroid/setup/FirstRunSetupHoldTest.kt`: class FirstRunSetupHoldTest; val mb; class RoomDir; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/GitCoreExecutableBitTest.kt`: class GitCoreExecutableBitTest; val gitCore; fun setUp; val nativeLibDir

- `android/app/src/test/kotlin/com/vscodroid/setup/GitPagerConfigTest.kt`: class GitPagerConfigTest; val systemConfig; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/GitSshCommandTest.kt`: class GitSshCommandTest; val home; val sshConfig; val calls

- `android/app/src/test/kotlin/com/vscodroid/setup/InteractiveBash.kt`: fun interactiveBash; val builder; val process; val OLD_SPELLED_DEFINITION

- `android/app/src/test/kotlin/com/vscodroid/setup/LaunchPassWaitTest.kt`: class LaunchPassWaitTest; val STARTS_PASS; val DECLARES_CASE; val root

- `android/app/src/test/kotlin/com/vscodroid/setup/LaunchRepairWiringTest.kt`: class LaunchRepairWiringTest; val source; val repairs; fun bodyOf

- `android/app/src/test/kotlin/com/vscodroid/setup/LaunchRepairsConcurrencyTest.kt`: class LaunchRepairsConcurrencyTest; val legacyBashrc; fun quiet; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/LoginShellFilesAtomicityTest.kt`: class LoginShellFilesAtomicityTest; val bashProfile; val tmuxConf; val sshConfig

- `android/app/src/test/kotlin/com/vscodroid/setup/MovedDefaultsOneShotTest.kt`: class MovedDefaultsOneShotTest; val stored; var commitSucceeds; val nativeLibDir

- `android/app/src/test/kotlin/com/vscodroid/setup/NonInteractiveShellEnvTest.kt`: class NonInteractiveShellEnvTest; fun setUp; fun tearDown; fun bashEnvFile

- `android/app/src/test/kotlin/com/vscodroid/setup/OpensslConfigTest.kt`: class OpensslConfigTest; fun setUp; fun tearDown; val env

- `android/app/src/test/kotlin/com/vscodroid/setup/OrphanedBundledCopyTest.kt`: class OrphanedBundledCopyTest; val bundled; val theirs

- `android/app/src/test/kotlin/com/vscodroid/setup/OrphanedBundledSweepTest.kt`: class OrphanedBundledSweepTest; val bundledDir; val galleryDir; val extensionsDir

- `android/app/src/test/kotlin/com/vscodroid/setup/OwnExtensionSizeUnitTest.kt`: class OwnExtensionSizeUnitTest; val extensionsDir; val binaryDivisors; val sources

- `android/app/src/test/kotlin/com/vscodroid/setup/PackReleaseOutcomeTest.kt`: class PackReleaseOutcomeTest; val onSuccess; val onFailure; val completions

- `android/app/src/test/kotlin/com/vscodroid/setup/PackRemovalTestTask.kt`: fun completedPackRemoval; val task; val executor; val listener

- `android/app/src/test/kotlin/com/vscodroid/setup/PickerAccessibilityWiringTest.kt`: class PickerAccessibilityWiringTest; val adapter; val toolbarLayout; fun bodyOf

- `android/app/src/test/kotlin/com/vscodroid/setup/PickerAnsweredTest.kt`: class PickerAnsweredTest; val splash; fun count; val onContinue

- `android/app/src/test/kotlin/com/vscodroid/setup/PickerInstalledStateTest.kt`: class PickerInstalledStateTest; val source; fun bodyOf; fun code

- `android/app/src/test/kotlin/com/vscodroid/setup/PipConfigTest.kt`: class PipConfigTest; val owned; val users; val url

- `android/app/src/test/kotlin/com/vscodroid/setup/PlayFailureReasonTest.kt`: class PlayFailureReasonTest; class PlayFailureWiringTest; val listener; val events

- `android/app/src/test/kotlin/com/vscodroid/setup/PreExtractionReclaimTest.kt`: class PreExtractionReclaimTest; class NoRoomDir; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/ProfileOwnExtensionRepointTest.kt`: class ProfileOwnExtensionRepointTest; val extensions; val oldBridge; val newBridge

- `android/app/src/test/kotlin/com/vscodroid/setup/ProgressSinkHandoverTest.kt`: class ProgressSinkHandoverTest; val first; val second; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/ProjectsDirTest.kt`: class ProjectsDirTest; fun setUp; val context; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/ProjectsSymlinkTest.kt`: class ProjectsSymlinkTest; val link; val target; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/PromptDirectoryTest.kt`: class PromptDirectoryTest; val home; val bashrc; val projects

- `android/app/src/test/kotlin/com/vscodroid/setup/PythonBytecodeEnvTest.kt`: class PythonBytecodeEnvTest; val cacheDir; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/PythonLocatorDefaultTest.kt`: class PythonLocatorDefaultTest; fun setUp; val nativeLibDir; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/PythonReclaimTest.kt`: class PythonReclaimTest; val shipped; val libDir; val stalePayload

- `android/app/src/test/kotlin/com/vscodroid/setup/RetiredToolchainTest.kt`: class RetiredToolchainTest; fun setUp; val packManager; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/SameVersionPackageReplacementTest.kt`: class SameVersionPackageReplacementTest; var currentCode; val stored; val payloads

- `android/app/src/test/kotlin/com/vscodroid/setup/ServerTreePivotTest.kt`: class ServerTreePivotTest; val pivot; val field

- `android/app/src/test/kotlin/com/vscodroid/setup/SettingsMigrationTest.kt`: class SettingsMigrationTest; val userSettings; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/SettingsPathsTest.kt`: class SettingsPathsTest; val shell; val git; val oldDir

- `android/app/src/test/kotlin/com/vscodroid/setup/SetupAbortsOnIncompleteTreeTest.kt`: class SetupAbortsOnIncompleteTreeTest; fun setUp; val prefs; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/SetupDurabilityBarrierTest.kt`: class SetupDurabilityBarrierTest; fun codeOf; val source; val t

- `android/app/src/test/kotlin/com/vscodroid/setup/SetupFailureAdviceTest.kt`: class SetupFailureAdviceTest; fun messages; val root; val parser

- `android/app/src/test/kotlin/com/vscodroid/setup/SetupFailureCauseTest.kt`: class SetupFailureCauseTest; fun messageContext; val failure; val failure

- `android/app/src/test/kotlin/com/vscodroid/setup/SetupFileRegressionTest.kt`: fun fixtureContext; val stored; val pending; val editor

- `android/app/src/test/kotlin/com/vscodroid/setup/SetupProgressReturnTest.kt`: class SetupProgressReturnTest; fun setUp; val prefs; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/SetupStalenessTest.kt`: class SetupStalenessTest

- `android/app/src/test/kotlin/com/vscodroid/setup/SetupStepStrings.kt`: object SetupStepStrings; val ids; val strings; val file

- `android/app/src/test/kotlin/com/vscodroid/setup/SharedTreeCreditTest.kt`: class SharedTreeCreditTest; val mb; val bundled; val java

- `android/app/src/test/kotlin/com/vscodroid/setup/ShellFunctionNameTest.kt`: class ShellFunctionNameTest

- `android/app/src/test/kotlin/com/vscodroid/setup/ShellFunctionSpellingTest.kt`: class ShellFunctionSpellingTest; val home; fun setUp; val cli

- `android/app/src/test/kotlin/com/vscodroid/setup/SkippedExtensionSpaceTest.kt`: class SkippedExtensionSpaceTest; val bundled; val id; val payload

- `android/app/src/test/kotlin/com/vscodroid/setup/SplashAccessibilityTest.kt`: class SplashAccessibilityTest; val layout; fun elementFor; val text

- `android/app/src/test/kotlin/com/vscodroid/setup/SplashCellularQuestionTest.kt`: class SplashCellularQuestionTest; val events; val statusTexts; var destroyed

- `android/app/src/test/kotlin/com/vscodroid/setup/SplashDownloadLifetimeTest.kt`: class SplashDownloadLifetimeTest; var manager; fun tearDown; val executor

- `android/app/src/test/kotlin/com/vscodroid/setup/SplashFailureNoticeTest.kt`: class SplashFailureNoticeTest; val listeners; val events; val notices

- `android/app/src/test/kotlin/com/vscodroid/setup/SplashHandoffTest.kt`: class SplashHandoffTest; val source; val raw; val body

- `android/app/src/test/kotlin/com/vscodroid/setup/SplashLaunchGuardTest.kt`: class SplashLaunchGuardTest; val source; fun bodyOf; val body

- `android/app/src/test/kotlin/com/vscodroid/setup/SshShellFunctionTest.kt`: class SshShellFunctionTest; val header; val scpHeader; val sftpHeader

- `android/app/src/test/kotlin/com/vscodroid/setup/StartupDirGuardTest.kt`: class StartupDirGuardTest; val home; val bashrc; val projects

- `android/app/src/test/kotlin/com/vscodroid/setup/StoragePreflightTest.kt`: class StoragePreflightTest; val mb; val assetBytes; val largestAssetBytes

- `android/app/src/test/kotlin/com/vscodroid/setup/StorageUseReportTest.kt`: class StorageUseReportTest; fun setUp; fun tearDown; val mounts

- `android/app/src/test/kotlin/com/vscodroid/setup/SupersededExtensionsTest.kt`: class SupersededExtensionsTest; val bundled; val present; val present

- `android/app/src/test/kotlin/com/vscodroid/setup/SupersededIcuTest.kt`: class SupersededIcuTest; val libDir; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/SupersededPythonTest.kt`: class SupersededPythonTest; val runtime; val present; val present

- `android/app/src/test/kotlin/com/vscodroid/setup/SymlinkPredicateTest.kt`: class SymlinkPredicateTest; val regularFile; val directory; val symbolicLink

- `android/app/src/test/kotlin/com/vscodroid/setup/TerminalPreloadSettingTest.kt`: class TerminalPreloadSettingTest; val preload; val pkg; fun settings

- `android/app/src/test/kotlin/com/vscodroid/setup/TerminalShellPathTest.kt`: class TerminalShellPathTest; fun setUp; fun tearDown; fun bundleBash

- `android/app/src/test/kotlin/com/vscodroid/setup/TerminalTrustStoreTest.kt`: class TerminalTrustStoreTest; fun setUp; fun tearDown; fun env

- `android/app/src/test/kotlin/com/vscodroid/setup/TestProcess.kt`: fun finishTestProcess; val deadline; val workDeadline; val output

- `android/app/src/test/kotlin/com/vscodroid/setup/TestProcessTest.kt`: class TestProcessTest; class Child; val hangs; val status

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainCancelWiringTest.kt`: class ToolchainCancelWiringTest; val source; fun code; val body

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainCardDownloadOrderTest.kt`: class ToolchainCardDownloadOrderTest; val pack; fun state; fun snapshot

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainCardLayoutTest.kt`: class ToolchainCardLayoutTest; val res; val androidNs; fun view

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainCardStateTest.kt`: class ToolchainCardStateTest; val go; val ruby; fun manager

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainCppPackTest.kt`: class ToolchainCppPackTest; val packName; val packAssets; val manifestFile

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainDigestInstallTest.kt`: class LoopbackServer; val socket; val port; var routes

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainDigestTest.kt`: class ToolchainDigestTest; val goDigest; val rubyDigest; val manifest

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainDownloadRefreshTest.kt`: class ToolchainDownloadRefreshTest; val java; val refresh; val refresh

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainDownloadTest.kt`: class ToolchainDownloadTest; fun setUp; val packManager; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainEnvBackfillTest.kt`: class ToolchainEnvBackfillTest; fun setUp; fun tearDown; fun stateFile

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainEnvFileTest.kt`: class ToolchainEnvFileTest; fun setUp; fun tearDown; fun elf

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainExecTableTest.kt`: class ToolchainExecTableTest; fun setUp; val path; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainHttpSpaceTest.kt`: class ToolchainHttpSpaceTest; val failed; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainInstallClaimTest.kt`: class ToolchainInstallClaimTest; val entered; val firstIsHolding; val letFirstProceed

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainInstallSpaceTest.kt`: class ToolchainInstallSpaceTest; val asked; fun sparse; val file

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainInstallTest.kt`: class ToolchainInstallTest; val managers; val events; val reasons

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainInterruptedInstallTest.kt`: class ToolchainInterruptedInstallTest; fun setUp; fun tearDown; fun manager

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainIoExecutorTest.kt`: class ToolchainIoExecutorTest; val executor; val executor; val ran

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainLaunchPass.kt`: fun awaitLaunchPass; val executor

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainLibsTest.kt`: class ToolchainLibsTest; val base; val libs; val libs

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainLifecycleHardeningTest.kt`: class ToolchainLifecycleHardeningTest; val managers; val reports; val removalCompletions

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainListenerLockOrderTest.kt`: class ToolchainListenerLockOrderTest; val registry; val unregistered; val delivered

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainLogRedactionTest.kt`: class ToolchainLogRedactionTest; val messages; val removalLogged; val secret

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainManifestSignatureTest.kt`: class SignatureLoopbackServer; val socket; val port; var routes

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainOwnedPathsTest.kt`: class ToolchainOwnedPathsTest; fun setUp; val path; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainOwnershipLifecycleTest.kt`: class ToolchainOwnershipLifecycleTest; val reports; val oldRoot; val newRoot

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainPackReleaseTest.kt`: class ToolchainPackReleaseTest; val proceed; var installer; var installResult

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainPayloadNameTest.kt`: class ToolchainPayloadNameTest; val src; val dest; val backup

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainPickerSkipTargetTest.kt`: class ToolchainPickerSkipTargetTest; val layout; fun view; val all

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainProgressWiringTest.kt`: class ToolchainProgressWiringTest; fun source; val activity; val start

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainQueuedCancelTest.kt`: class ToolchainQueuedCancelTest; val events; val settled; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainRecordDamageTest.kt`: class ToolchainRecordDamageTest; val managers; val outcomes; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainRegistryTest.kt`: class ToolchainRegistryTest; var measured; val usr; val onDisk

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainReinstallRecoveryTest.kt`: class ToolchainReinstallRecoveryTest; val managers; fun setUp; val packages

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainReinstallTest.kt`: class ToolchainReinstallTest; val statuses; fun setUp; val path

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainRemovalPathsTest.kt`: class ToolchainRemovalPathsTest; val managers; val outcomes; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainRepairBinariesTest.kt`: class ToolchainRepairBinariesTest; fun setUp; fun tearDown; fun elf

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainRetiredPackReclaimTest.kt`: class ToolchainRetiredPackReclaimTest; val managers; val retiredPacks; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainRetryOptionsTest.kt`: class ToolchainRetryOptionsTest; fun tearDown; val manager; val screen

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainStateIntegrityTest.kt`: class ToolchainStateIntegrityTest; val existingRecord; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainTrampolineLinkTest.kt`: class ToolchainTrampolineLinkTest; var nativeLibDir; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainTransferAdmissionTest.kt`: class ToolchainTransferAdmissionTest; val pack; val executors; val gates

- `android/app/src/test/kotlin/com/vscodroid/setup/ToolchainUninstallLibsTest.kt`: class ToolchainUninstallLibsTest; val shared; val ownOnly; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/TruncatedRepairRetryTest.kt`: class TruncatedRepairRetryTest; val bashrc; val settings; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/UnshippedServerPackageTest.kt`: class UnshippedServerPackageTest; val gh; val extensionGh; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/UpdateSettingsPathsTest.kt`: class UpdateSettingsPathsTest; val nativeLibDir; val oldNativeLibDir; fun settingsText

- `android/app/src/test/kotlin/com/vscodroid/setup/UserCaBundleTest.kt`: class UserCaBundleTest; val systemPem; val systemRoot; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/setup/WalkthroughCompletionEventTest.kt`: class WalkthroughCompletionEventTest; val extensionsDir; fun ourManifests; val where

- `android/app/src/test/kotlin/com/vscodroid/setup/WriteAtomicallyDurabilityTest.kt`: class WriteAtomicallyDurabilityTest; val forces; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/setup/WriteAtomicallyTest.kt`: class WriteAtomicallyTest; fun tempFiles; val dest; val dest

- `android/app/src/test/kotlin/com/vscodroid/setup/WriteLockSymlinkSerializationTest.kt`: class WriteLockSymlinkSerializationTest; fun setUp; fun tearDown; val real

- `android/app/src/test/kotlin/com/vscodroid/setup/ZeromqPrebuildEnvTest.kt`: class ZeromqPrebuildEnvTest; fun setUp; fun tearDown; val env

### android/app/src/test/kotlin/com/vscodroid/storage

- `android/app/src/test/kotlin/com/vscodroid/storage/AllFilesAccessTest.kt`: class AllFilesAccessTest

- `android/app/src/test/kotlin/com/vscodroid/storage/EventQueueProbeTest.kt`: class EventQueueProbeTest; val delivers; var losses; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/storage/ExclusiveMoveTest.kt`: class ExclusiveMoveTest; fun quietLog; fun cleanup; fun key

- `android/app/src/test/kotlin/com/vscodroid/storage/FakeFolderTags.kt`: class FakeFolderTags; val tags; val made; fun forget

- `android/app/src/test/kotlin/com/vscodroid/storage/HostDiskIndependence.kt`: class HostDiskIndependence; val shipped; val shippedListingPause

- `android/app/src/test/kotlin/com/vscodroid/storage/HostDiskIndependenceTest.kt`: class HostDiskIndependenceTest; val engine; val engine; val started

- `android/app/src/test/kotlin/com/vscodroid/storage/InitialSyncWiringTest.kt`: class InitialSyncWiringTest; fun removeSyncRecord; var openedDocuments; var writtenDocuments

- `android/app/src/test/kotlin/com/vscodroid/storage/LegacyMirrorJournalCleanupTest.kt`: class LegacyMirrorJournalCleanupTest; val granted; val clearEntered; val resumeClear

- `android/app/src/test/kotlin/com/vscodroid/storage/MirrorInUseTest.kt`: class MirrorInUseTest; val hash; val other; val sep

- `android/app/src/test/kotlin/com/vscodroid/storage/MirrorListingTest.kt`: class MirrorListingTest; var recentJson; val liveUriText; val orphanUriText

- `android/app/src/test/kotlin/com/vscodroid/storage/MirrorLookupTest.kt`: class MirrorLookupTest; val sep; val root; fun folder

- `android/app/src/test/kotlin/com/vscodroid/storage/MirrorPairRecoveryTest.kt`: class MirrorPairRecoveryTest; val replacement; val unique; val savedRecord

- `android/app/src/test/kotlin/com/vscodroid/storage/MirrorReclaimFinalSnapshotTest.kt`: class MirrorReclaimFinalSnapshotTest; val granted; val recent; val armSnapshot

- `android/app/src/test/kotlin/com/vscodroid/storage/MirrorReclaimGateTest.kt`: class MirrorReclaimGateTest; fun setUpRemovalPreferences; val prefs; val savedRecord

- `android/app/src/test/kotlin/com/vscodroid/storage/MirrorReclaimRefusedRenameTest.kt`: class MirrorReclaimRefusedRenameTest; var recentJson; val folderUriText; val folderUri

- `android/app/src/test/kotlin/com/vscodroid/storage/MirrorReclaimRegrantRaceTest.kt`: class MirrorReclaimRegrantRaceTest; var regranted; var savedRecord; val unique

- `android/app/src/test/kotlin/com/vscodroid/storage/MirrorReclaimTest.kt`: class MirrorReclaimTest; var recentJson; val folderUriText; val folderUri

- `android/app/src/test/kotlin/com/vscodroid/storage/NamedMirrorPathTest.kt`: class NamedMirrorPathTest; val hash; val other; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/storage/OpenLeftOutNoticeTest.kt`: class OpenLeftOutNoticeTest; val activity; val source; val manager

- `android/app/src/test/kotlin/com/vscodroid/storage/RecentFolderGrantLookupTest.kt`: class RecentFolderGrantLookupTest; var recentJson; val workers; val lookups

- `android/app/src/test/kotlin/com/vscodroid/storage/RecentFolderNameTest.kt`: class RecentFolderNameTest; var recentJson; val treeText; val tree

- `android/app/src/test/kotlin/com/vscodroid/storage/RecentFolderPruneSnapshotTest.kt`: class RecentFolderPruneSnapshotTest; var recentJson; val workers; val existingText

- `android/app/src/test/kotlin/com/vscodroid/storage/RecentFolderReacquisitionTest.kt`: class RecentFolderReacquisitionTest; val grants; val recent; val releaseEntered

- `android/app/src/test/kotlin/com/vscodroid/storage/RecentFolderUpdateTest.kt`: class RecentFolderUpdateTest; var recentJson; val workers; val pickedText

- `android/app/src/test/kotlin/com/vscodroid/storage/RunFileCommandTest.kt`: class RunFileCommandTest; fun extensionDir; val root; val matches

- `android/app/src/test/kotlin/com/vscodroid/storage/SafBridgeManifestTest.kt`: class SafBridgeManifestTest; fun extensionDir; val root; val matches

- `android/app/src/test/kotlin/com/vscodroid/storage/SafCacheTreeTest.kt`: class SafCacheTreeTest; val created; val queries; var duringListingOf

- `android/app/src/test/kotlin/com/vscodroid/storage/SafClosedFolderDeleteTest.kt`: class SafClosedFolderDeleteTest

- `android/app/src/test/kotlin/com/vscodroid/storage/SafConcurrentWriteTest.kt`: class SafConcurrentWriteTest; val open; val peak; val everOpened

- `android/app/src/test/kotlin/com/vscodroid/storage/SafCreateIdempotencyTest.kt`: class SafCreateIdempotencyTest; val parentUri; val treeUri; val childrenUri

- `android/app/src/test/kotlin/com/vscodroid/storage/SafCreatedDocumentNameTest.kt`: class SafCreatedDocumentNameTest; val parentUri; val treeUri; val childrenUri

- `android/app/src/test/kotlin/com/vscodroid/storage/SafCutOffRemovalCopyTest.kt`: class SafCutOffRemovalCopyTest; fun names; fun newName; fun olderName

- `android/app/src/test/kotlin/com/vscodroid/storage/SafDeleteRefusalTest.kt`: class SafDeleteRefusalTest; val docUri; fun setUp; val resolver

- `android/app/src/test/kotlin/com/vscodroid/storage/SafDeviceCopySetAsideTest.kt`: class SafDeviceCopySetAsideTest; val emitted; val journal; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/storage/SafDirectoryDeleteTest.kt`: class SafDirectoryDeleteTest; val tree; val uris; val children

- `android/app/src/test/kotlin/com/vscodroid/storage/SafDirectoryRenameTest.kt`: class SafDirectoryRenameTest; val isDirFlag; fun setUp; val context

- `android/app/src/test/kotlin/com/vscodroid/storage/SafEarlierBuildRecordTest.kt`: class SafEarlierBuildRecordTest; fun names; fun mirrorOnly; var clock

- `android/app/src/test/kotlin/com/vscodroid/storage/SafEventDuringSyncTest.kt`: class SafEventDuringSyncTest; val firstRead; val release; val engine

- `android/app/src/test/kotlin/com/vscodroid/storage/SafEventResolutionTest.kt`: class SafEventResolutionTest; val isDirFlag; val queries; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/storage/SafFailedWriteRetryTest.kt`: class SafFailedWriteRetryTest; var clock; val journal; fun setUpRetry

- `android/app/src/test/kotlin/com/vscodroid/storage/SafFileBaseline.kt`: fun deliverFileBaseline; val delivered; fun writeSafFile; val companion

- `android/app/src/test/kotlin/com/vscodroid/storage/SafFolderPathLoggingTest.kt`: class SafFolderPathLoggingTest; val folderUri; val emitted; val treeUri

- `android/app/src/test/kotlin/com/vscodroid/storage/SafFolderRecordTest.kt`: class SafFolderRecordTest; val engine; val engine; val read

- `android/app/src/test/kotlin/com/vscodroid/storage/SafGrantGateTest.kt`: class SafGrantGateTest; fun setUp; fun tearDown; fun fakePrefs

- `android/app/src/test/kotlin/com/vscodroid/storage/SafGrownDocumentRowTest.kt`: class SafGrownDocumentRowTest; fun names; val grown; fun openedByAnEarlierBuild

- `android/app/src/test/kotlin/com/vscodroid/storage/SafHeldFolderCreateTest.kt`: class SafHeldFolderCreateTest; var clock; fun names; fun freezeClock

- `android/app/src/test/kotlin/com/vscodroid/storage/SafHeldSaveFirstOpenTest.kt`: class SafHeldSaveFirstOpenTest; fun names; val recordedTime; var failing

- `android/app/src/test/kotlin/com/vscodroid/storage/SafInboundConfinementTest.kt`: class SafInboundConfinementTest; val record; val name; val isDirectory

- `android/app/src/test/kotlin/com/vscodroid/storage/SafInboundIntegrityTest.kt`: class SafInboundIntegrityTest; val tree; val engine; val local

- `android/app/src/test/kotlin/com/vscodroid/storage/SafInitialSyncIdentityTest.kt`: class SafInitialSyncIdentityTest; fun reopen; val relative; val originalBytes

- `android/app/src/test/kotlin/com/vscodroid/storage/SafInitialSyncTestBase.kt`: class SafInitialSyncTestBase; val name; val isDirectory; val contents

- `android/app/src/test/kotlin/com/vscodroid/storage/SafInstallRaceTest.kt`: class SafInstallRaceTest; val keptNotices; val incompleteNotices; fun deviceHolds

- `android/app/src/test/kotlin/com/vscodroid/storage/SafInterveningLocalEditTest.kt`: class SafInterveningLocalEditTest; val record; val local; val device

- `android/app/src/test/kotlin/com/vscodroid/storage/SafKeptInAppNoticeTest.kt`: class SafKeptInAppNoticeTest; var clock; val engine; val engine

- `android/app/src/test/kotlin/com/vscodroid/storage/SafKindChangeSkippedTest.kt`: class SafKindChangeSkippedTest; val pathIds; val device; val engines

- `android/app/src/test/kotlin/com/vscodroid/storage/SafKindConflictTest.kt`: class SafKindConflictTest; val name; val aside; val stem

- `android/app/src/test/kotlin/com/vscodroid/storage/SafLandedRenameCarryTest.kt`: class SafLandedRenameCarryTest; val device; val engines; val fakeTags

- `android/app/src/test/kotlin/com/vscodroid/storage/SafLiveDeviceEditTest.kt`: class SafLiveDeviceEditTest; val workers; val providerReleases; val uris

- `android/app/src/test/kotlin/com/vscodroid/storage/SafLiveUploadClaimTest.kt`: class SafLiveUploadClaimTest; val path; fun setUp; val context

- `android/app/src/test/kotlin/com/vscodroid/storage/SafLoadingListingTest.kt`: class SafLoadingListingTest; fun twoFiles; fun openedWithoutRecord; val folder

- `android/app/src/test/kotlin/com/vscodroid/storage/SafLostEventRecoveryTest.kt`: class SafLostEventRecoveryTest; val pathIds; val device; val kept

- `android/app/src/test/kotlin/com/vscodroid/storage/SafManagerContextTest.kt`: class SafManagerContextTest; fun setUp; fun tearDown; val manager

- `android/app/src/test/kotlin/com/vscodroid/storage/SafManagerEngineWiringTest.kt`: class SafManagerEngineWiringTest; val watches; val madeOnDevice; var now

- `android/app/src/test/kotlin/com/vscodroid/storage/SafManagerNoticeForwardingTest.kt`: class SafManagerNoticeForwardingTest; var now; fun setUpManager; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/storage/SafMirrorNormalizationSafetyTest.kt`: class SafMirrorNormalizationSafetyTest; val docUri; fun setUp; val resolver

- `android/app/src/test/kotlin/com/vscodroid/storage/SafMirrorOnlyUploadTest.kt`: class SafMirrorOnlyUploadTest; val created; val written; var createsAccepted

- `android/app/src/test/kotlin/com/vscodroid/storage/SafMirrorPairEnumerationFixture.kt`: class SafMirrorPairEnumerationFixture; class StopPass; fun setUpPair; val prefs

- `android/app/src/test/kotlin/com/vscodroid/storage/SafMirrorReclamationTest.kt`: class SafMirrorReclamationTest; val revokedUri; val liveUri; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/storage/SafMonotonicOrderingTest.kt`: class SafMonotonicOrderingTest; var elapsedMs; val isDirFlag; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/storage/SafNamedRegrantCleanupTest.kt`: class SafNamedRegrantCleanupTest; val granted; val recent; val armSnapshot

- `android/app/src/test/kotlin/com/vscodroid/storage/SafNestedRenameTest.kt`: class SafNestedRenameTest; val pathIds; val device; val kept

- `android/app/src/test/kotlin/com/vscodroid/storage/SafOpenLeftOutTest.kt`: class SafOpenLeftOutTest; val pauses; val leftOut; val asked

- `android/app/src/test/kotlin/com/vscodroid/storage/SafOpenShortfallTest.kt`: class SafOpenShortfallTest; val uris; val notices; val lost

- `android/app/src/test/kotlin/com/vscodroid/storage/SafOutboundAncestorTest.kt`: class SafOutboundAncestorTest; enum class Schedule; var parent; val local

- `android/app/src/test/kotlin/com/vscodroid/storage/SafPassCostTest.kt`: class SafPassCostTest; val device; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/storage/SafPendingDeleteJournalTest.kt`: class SafPendingDeleteJournalTest; val now; val digest; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/storage/SafPendingDeleteTest.kt`: class SafPendingDeleteTest; val pathIds; val device; val engines

- `android/app/src/test/kotlin/com/vscodroid/storage/SafPendingDirectoryRenameTest.kt`: class SafPendingDirectoryRenameTest; val entries; val uris; val deleted

- `android/app/src/test/kotlin/com/vscodroid/storage/SafPreOpenFailureBaselineTest.kt`: class SafPreOpenFailureBaselineTest; var deviceText; var deviceModified; var deviceSize

- `android/app/src/test/kotlin/com/vscodroid/storage/SafProviderClaimWaitTest.kt`: class SafProviderClaimWaitTest; val companion; fun uri; fun tryClaim

- `android/app/src/test/kotlin/com/vscodroid/storage/SafQueuedWriteBackTest.kt`: class SafQueuedWriteBackTest; val device; val writes; val attempts

- `android/app/src/test/kotlin/com/vscodroid/storage/SafReconcileDeletionsTest.kt`: class SafReconcileDeletionsTest; val uris; val record; fun recordedPaths

- `android/app/src/test/kotlin/com/vscodroid/storage/SafRecordSafetyTest.kt`: class SafRecordSafetyTest; val engine; val local; val method

- `android/app/src/test/kotlin/com/vscodroid/storage/SafRemovalCaptureTest.kt`: class SafRemovalCaptureTest; val name; val plan; fun heldWhileAway

- `android/app/src/test/kotlin/com/vscodroid/storage/SafRenamePairingTest.kt`: class SafRenamePairingTest; val window; val now; fun vanished

- `android/app/src/test/kotlin/com/vscodroid/storage/SafRenameThenDeleteTest.kt`: class SafRenameThenDeleteTest; val pathIds; val device; val refused

- `android/app/src/test/kotlin/com/vscodroid/storage/SafRenamedUploadRecordTest.kt`: class SafRenamedUploadRecordTest; val isDirFlag; val workers; val hash

- `android/app/src/test/kotlin/com/vscodroid/storage/SafReopenDataPreservationTest.kt`: class SafReopenDataPreservationTest; val name; val aside; val stem

- `android/app/src/test/kotlin/com/vscodroid/storage/SafReplacedDocumentTest.kt`: class SafReplacedDocumentTest; fun deviceHolds; fun digestOf; fun names

- `android/app/src/test/kotlin/com/vscodroid/storage/SafSharedMutationWindowTest.kt`: class SafSharedMutationWindowTest; fun removeSecondRecord; fun document; fun mutableDevice

- `android/app/src/test/kotlin/com/vscodroid/storage/SafStagingLeftoverTest.kt`: class SafStagingLeftoverTest; fun device; fun openedBefore; val target

- `android/app/src/test/kotlin/com/vscodroid/storage/SafStorageManagerConcurrencyTest.kt`: class SafStorageManagerConcurrencyTest; var recentJson; val folderAText; val folderBText

- `android/app/src/test/kotlin/com/vscodroid/storage/SafStreamReadProgressTest.kt`: class SafStreamReadProgressTest; class Clock; var nanos; val pauses

- `android/app/src/test/kotlin/com/vscodroid/storage/SafSymlinkWriteBackTest.kt`: class SafSymlinkWriteBackTest; val written; fun setUp; val doc

- `android/app/src/test/kotlin/com/vscodroid/storage/SafSyncEngineTest.kt`: class SafSyncEngineTest; val doc; val expected

- `android/app/src/test/kotlin/com/vscodroid/storage/SafTestWorkers.kt`: class SafTestWorkers; val workers; val failures; fun prepare

- `android/app/src/test/kotlin/com/vscodroid/storage/SafUnclaimedDepartureTest.kt`: class SafUnclaimedDepartureTest; val pathIds; val device; val clock

- `android/app/src/test/kotlin/com/vscodroid/storage/SafUndeliveredContentNoticeTest.kt`: class SafUndeliveredContentNoticeTest; val incomplete; val engine; val incomplete

- `android/app/src/test/kotlin/com/vscodroid/storage/SafUnfetchedDocumentTest.kt`: class SafUnfetchedDocumentTest; val uris; val renamedDirectoryNames; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/storage/SafUploadInterruptionTest.kt`: class SafUploadInterruptionTest; val workers; val providerReleases; val uris

- `android/app/src/test/kotlin/com/vscodroid/storage/SafUploadPlanTest.kt`: class SafUploadPlanTest; fun tree; val root; val names

- `android/app/src/test/kotlin/com/vscodroid/storage/SafUploadRecordRetirementTest.kt`: class SafUploadRecordRetirementTest; val hash; val isDirFlag; var refuseWrites

- `android/app/src/test/kotlin/com/vscodroid/storage/SafUploadSilenceTest.kt`: class SafUploadSilenceTest; val lost; val incomplete; var filesAccepted

- `android/app/src/test/kotlin/com/vscodroid/storage/SafVacatedNameTest.kt`: class SafVacatedNameTest; val pathIds; val device; val kept

- `android/app/src/test/kotlin/com/vscodroid/storage/SafVanishedCandidateWindowTest.kt`: class SafVanishedCandidateWindowTest; val isDirFlag; fun setUp; val resolver

- `android/app/src/test/kotlin/com/vscodroid/storage/SafVenvSkipTest.kt`: class SafVenvSkipTest; val device; val kept; val record

- `android/app/src/test/kotlin/com/vscodroid/storage/SafVirtualDevice.kt`: class SafVirtualDevice; class Node; val id; var parentId

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWalkTreeAndObserverTest.kt`: class SafWalkTreeAndObserverTest; val warnings; fun setUp; val context

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWalkTreeSkipTest.kt`: class SafWalkTreeSkipTest; val treeUri; fun setUp; fun mockkObjectLogger

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWatchCoverageTest.kt`: class SafWatchCoverageTest; fun makeDir; fun covered; val covered

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWatchHandoffTest.kt`: class SafWatchHandoffTest; val workers; val emitted; val entered

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWatchLifecycleTest.kt`: class SafWatchLifecycleTest; val mirror; val treeUri; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWatchLimitTest.kt`: class SafWatchLimitTest; val device; val told; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWatchSessionTest.kt`: class SafWatchSessionTest; val workers; val released; val openedForWrite

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWorkspaceUsageTest.kt`: class SafWorkspaceUsageTest; val granted; val recent; val workers

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWriteBackFailureNoticeTest.kt`: class SafWriteBackFailureNoticeTest; var now; val scheduled; val one

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWriteBackFilterTest.kt`: class SafWriteBackFilterTest; val partialSuffix; val skipped; val unread

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWriteBackLoopTest.kt`: class SafWriteBackLoopTest; fun setUp; fun tearDown; fun enqueue

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWriteBackPathLoggingTest.kt`: class SafWriteBackPathLoggingTest; val treeUriText; val folderName; val providerRefusal

- `android/app/src/test/kotlin/com/vscodroid/storage/SafWriterTurnTest.kt`: class SafWriterTurnTest; val workers; val device; val lost

- `android/app/src/test/kotlin/com/vscodroid/storage/UnreadDocumentGuardTest.kt`: class UnreadDocumentGuardTest; fun engine; val source; val at

- `android/app/src/test/kotlin/com/vscodroid/storage/WriteBackNoticeWiringTest.kt`: class WriteBackNoticeWiringTest; val activity; val activityHelpers; fun activitySource

### android/app/src/test/kotlin/com/vscodroid/termux

- `android/app/src/test/kotlin/com/vscodroid/termux/TermuxCommandTest.kt`: class TermuxCommandTest; fun command; fun refusal; val typed

- `android/app/src/test/kotlin/com/vscodroid/termux/TermuxCommandWiringTest.kt`: class TermuxCommandWiringTest; fun code; val screen; val bridge

- `android/app/src/test/kotlin/com/vscodroid/termux/TermuxResultTest.kt`: class TermuxResultTest; fun read; val result; val result

- `android/app/src/test/kotlin/com/vscodroid/termux/TermuxRunBoardTest.kt`: class TermuxRunBoardTest; var clock; val board; val echo

### android/app/src/test/kotlin/com/vscodroid/util

- `android/app/src/test/kotlin/com/vscodroid/util/AnchoredFileDeletionTest.kt`: class AnchoredFileDeletionTest; val app; val file; val app

- `android/app/src/test/kotlin/com/vscodroid/util/AppNoticesTest.kt`: class AppNoticesTest; class FakeNoticeWindow; var text; val onDismissCallback

- `android/app/src/test/kotlin/com/vscodroid/util/ClearCachesAccountingTest.kt`: class ClearCachesAccountingTest; fun setUp; fun tearDown; fun seal

- `android/app/src/test/kotlin/com/vscodroid/util/ClearCachesSocketTest.kt`: class ClearCachesSocketTest; fun setUp; fun tearDown; fun addressOf

- `android/app/src/test/kotlin/com/vscodroid/util/ClearableStorageTest.kt`: class ClearableStorageTest; fun setUp; fun tearDown; fun directoryFor

- `android/app/src/test/kotlin/com/vscodroid/util/CrashReporterTest.kt`: class CrashReporterTest; fun setUp; fun tearDown; fun initCrashDir

- `android/app/src/test/kotlin/com/vscodroid/util/EditorLocaleTest.kt`: class EditorLocaleTest; val shipped; fun resolve

- `android/app/src/test/kotlin/com/vscodroid/util/EnvironmentSafTest.kt`: class EnvironmentSafTest; fun mockContext; val context; fun mockUri

- `android/app/src/test/kotlin/com/vscodroid/util/EnvironmentTest.kt`: class EnvironmentTest; val mockFilesDir; val mockNativeLibDir; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/util/LightColorTest.kt`: class LightColorTest

- `android/app/src/test/kotlin/com/vscodroid/util/LocaleCoverageTest.kt`: class LocaleCoverageTest; val BUNDLE_FILE; val LANGUAGE_QUALIFIER; val SPELLINGS

- `android/app/src/test/kotlin/com/vscodroid/util/MainThreadWatchTest.kt`: class MainThreadWatchTest; val watch; val mainActivity; val app

- `android/app/src/test/kotlin/com/vscodroid/util/NoticesTest.kt`: class NoticesTest; val repoRoot; val buildScript; val mainActivity

- `android/app/src/test/kotlin/com/vscodroid/util/PortFinderTest.kt`: class PortFinderTest; var stored; fun setUp; val editor

- `android/app/src/test/kotlin/com/vscodroid/util/ServerLogTest.kt`: class ServerLogTest; fun logFile; fun finishWorker; val runId

- `android/app/src/test/kotlin/com/vscodroid/util/StorageAppRootAliasTest.kt`: class StorageAppRootAliasTest; val realData; val userParent; val contextFiles

- `android/app/src/test/kotlin/com/vscodroid/util/StorageBreakdownSinglePassTest.kt`: class StorageBreakdownSinglePassTest; fun setUp; fun tearDown; fun writeFile

- `android/app/src/test/kotlin/com/vscodroid/util/StorageCloseFailureTest.kt`: class StorageCloseFailureTest; fun cleanup; val file; val rootPath

- `android/app/src/test/kotlin/com/vscodroid/util/StorageLinkRaceTest.kt`: class StorageLinkRaceTest; val root; val outside; val precious

- `android/app/src/test/kotlin/com/vscodroid/util/StorageManagerTest.kt`: class StorageManagerTest; fun stubStorage; fun fill; val breakdown

- `android/app/src/test/kotlin/com/vscodroid/util/StorageSymlinkTest.kt`: class StorageSymlinkTest; fun setUp; fun link; fun isLink

- `android/app/src/test/kotlin/com/vscodroid/util/TextContrastTest.kt`: class TextContrastTest; val layoutDir; val colorsXml; val themesXml

- `android/app/src/test/kotlin/com/vscodroid/util/ThemeEdgeToEdgeTest.kt`: class ThemeEdgeToEdgeTest; val themes; fun themeItems; val text

- `android/app/src/test/kotlin/com/vscodroid/util/WebViewVersionTest.kt`: class WebViewVersionTest; fun minimumMatchesTheDocumentsThatStateIt; val claim; val stated

### android/app/src/test/kotlin/com/vscodroid/webview

- `android/app/src/test/kotlin/com/vscodroid/webview/AnnouncedLanguageIdTest.kt`: class AnnouncedLanguageIdTest; val source

- `android/app/src/test/kotlin/com/vscodroid/webview/AppNavigationMarkTest.kt`: class AppNavigationMarkTest; val window; val mark; val mark

- `android/app/src/test/kotlin/com/vscodroid/webview/AppNavigationMarkingTest.kt`: class AppNavigationMarkingTest; val NAVIGATION; val OWN_PAGE; fun mainActivity

- `android/app/src/test/kotlin/com/vscodroid/webview/AuthCallbackSecretTest.kt`: class AuthCallbackSecretTest; val ours; fun payload; val relayed

- `android/app/src/test/kotlin/com/vscodroid/webview/BeforeUnloadTest.kt`: class BeforeUnloadTest; fun setUp; fun tearDown; fun client

- `android/app/src/test/kotlin/com/vscodroid/webview/ByteRangeTest.kt`: class ByteRangeTest; val length; val source; val body

- `android/app/src/test/kotlin/com/vscodroid/webview/CdnLoopbackProxyTest.kt`: class CdnLoopbackProxyTest; val token; val hostDocument; val proxyProperties

- `android/app/src/test/kotlin/com/vscodroid/webview/CdnReadinessWaitTest.kt`: class CdnReadinessWaitTest; val token; val hostDocument; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/webview/CdnRequestClosureTest.kt`: class CdnRequestClosureTest; fun setUp; fun tearDown; fun deadPort

- `android/app/src/test/kotlin/com/vscodroid/webview/CdnTokenOwnershipTest.kt`: class CdnTokenOwnershipTest; val token; val hostDocument; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/webview/CdnUrlInjectionTest.kt`: class CdnUrlInjectionTest; val token; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/webview/ConnectionTokenLoggingTest.kt`: class ConnectionTokenLoggingTest; val token; val logged; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/webview/ConsoleLogLevelTest.kt`: class ConsoleLogLevelTest; val port; val levels; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/webview/CrossPortLoopbackIsolationTest.kt`: class CrossPortLoopbackIsolationTest; val view; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/webview/DataDirectorySpellingTest.kt`: class DataDirectorySpellingTest; val warnings; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/webview/DownloadCoordinatorTest.kt`: class DownloadCoordinatorTest; val asked; val pickerIds; val documents

- `android/app/src/test/kotlin/com/vscodroid/webview/DownloadHoldBudgetTest.kt`: class DownloadHoldBudgetTest; val source; fun withoutComments; val marker

- `android/app/src/test/kotlin/com/vscodroid/webview/DownloadListenerWiringTest.kt`: class DownloadListenerWiringTest; val source; fun body; val declaration

- `android/app/src/test/kotlin/com/vscodroid/webview/DownloadMeasureWiringTest.kt`: class DownloadMeasureWiringTest; val body; val activity; val initializer

- `android/app/src/test/kotlin/com/vscodroid/webview/DownloadNamingTest.kt`: class DownloadNamingTest; val name; val name; val name

- `android/app/src/test/kotlin/com/vscodroid/webview/DownloadOverwriteTest.kt`: class DownloadOverwriteTest; class StoredDocument; var sparseOccupied; var occupiedUnknown

- `android/app/src/test/kotlin/com/vscodroid/webview/DownloadProviderFailureTest.kt`: class DownloadProviderFailureTest; val asked; val pickerIds; val discarded

- `android/app/src/test/kotlin/com/vscodroid/webview/DownloadProviderThreadTest.kt`: class DownloadProviderThreadTest; val patienceMs; fun awaitDeath; val deadline

- `android/app/src/test/kotlin/com/vscodroid/webview/DownloadWriteBlockingTest.kt`: class DownloadWriteBlockingTest; val asked; val pickerIds; val documents

- `android/app/src/test/kotlin/com/vscodroid/webview/ExtensionHostFrameWireTest.kt`: class ExtensionHostFrameWireTest; val root; val server; val workbench

- `android/app/src/test/kotlin/com/vscodroid/webview/ExternalUrlHandoffTest.kt`: class ExternalUrlHandoffTest; val ALLOWED_PORT; var retried; var copied

- `android/app/src/test/kotlin/com/vscodroid/webview/ExternalUrlNoticeThrottleTest.kt`: class ExternalUrlNoticeThrottleTest; val ALLOWED_PORT; val announced; val launchedAt

- `android/app/src/test/kotlin/com/vscodroid/webview/FallbackResourceRootsTest.kt`: class FallbackResourceRootsTest; val dataDir; fun tearDown; fun context

- `android/app/src/test/kotlin/com/vscodroid/webview/FileChooserCallbackTest.kt`: class FileChooserCallbackTest; val dispatched; var launcherStarts; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/webview/FrameDocumentGateTest.kt`: class FrameDocumentGateTest; val port; val logged; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/webview/InMemoryPreferences.kt`: class InMemoryPreferences; val values; class Transaction; val transactions

- `android/app/src/test/kotlin/com/vscodroid/webview/ProxiedAssetSuffixTest.kt`: class ProxiedAssetSuffixTest; val token; val staticRoot; val cases

- `android/app/src/test/kotlin/com/vscodroid/webview/ResourceFileTestSupport.kt`: fun noResourceRules; fun wholeFolderRootCandidates; fun mockResourceFileOpening

- `android/app/src/test/kotlin/com/vscodroid/webview/ResourceHeadersTest.kt`: class ResourceHeadersTest; val corp; val nosniff; val allowOrigin

- `android/app/src/test/kotlin/com/vscodroid/webview/ResourceInterceptionWiringTest.kt`: class ResourceInterceptionWiringTest; val logged; val refusals; val serverTree

- `android/app/src/test/kotlin/com/vscodroid/webview/ResourceOutcomeTest.kt`: class ResourceOutcomeTest; val serverTree; val extensionAsset; val home

- `android/app/src/test/kotlin/com/vscodroid/webview/ResourceRulesNavigationTest.kt`: class ResourceRulesNavigationTest; val filesDir; val home; val kept

- `android/app/src/test/kotlin/com/vscodroid/webview/SafFolderLogCallSiteTest.kt`: class SafFolderLogCallSiteTest; val source; val opened; val declaration

- `android/app/src/test/kotlin/com/vscodroid/webview/SavePickerResumeTest.kt`: class SavePickerResumeTest; val source; fun code; val decisions

- `android/app/src/test/kotlin/com/vscodroid/webview/SecretKeyRequestTest.kt`: class SecretKeyRequestTest; val port; val ours; val activity

- `android/app/src/test/kotlin/com/vscodroid/webview/SecretStorageKeyTest.kt`: class SecretStorageKeyTest; val file; val first; val key

- `android/app/src/test/kotlin/com/vscodroid/webview/TextEditorHoldTest.kt`: class TextEditorHoldTest; class Harness; var now; val lines

- `android/app/src/test/kotlin/com/vscodroid/webview/TlsFailureNoticeTest.kt`: class TlsFailureNoticeTest; val announced; fun setUp; fun sslError

- `android/app/src/test/kotlin/com/vscodroid/webview/UnreadableDownloadTest.kt`: class UnreadableDownloadTest; val port; val asked; val pickerIds

- `android/app/src/test/kotlin/com/vscodroid/webview/WebViewBackgroundTest.kt`: class WebViewBackgroundTest; val webView; val context; val prefs

- `android/app/src/test/kotlin/com/vscodroid/webview/WebViewClientNlsPathTest.kt`: class WebViewClientNlsPathTest; fun requested; val uri

- `android/app/src/test/kotlin/com/vscodroid/webview/WebViewFocusTest.kt`: class WebViewFocusTest; val webView; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/webview/WebViewSettingsTest.kt`: class WebViewSettingsTest; val settings; val webView; fun setUp

- `android/app/src/test/kotlin/com/vscodroid/webview/WebViewTeardownSymmetryTest.kt`: class WebViewTeardownSymmetryTest; val file; val source; fun code

- `android/app/src/test/kotlin/com/vscodroid/webview/WebviewOriginTrustTest.kt`: class WebviewOriginTrustTest; val port

- `android/app/src/test/kotlin/com/vscodroid/webview/WebviewResourceRootsTest.kt`: fun canonical; val ROOTS; val SENSITIVE; class WebviewResourceResolutionTest

- `android/app/src/test/kotlin/com/vscodroid/webview/WorkspaceAssetCachingTest.kt`: class WorkspaceAssetCachingTest; val source; fun body; val start

- `android/app/src/test/kotlin/com/vscodroid/webview/WorkspaceGateTest.kt`: class WorkspaceGateTest; val view; val pages; class RecordingHost

- `android/app/src/test/kotlin/com/vscodroid/webview/WorkspaceMembersTest.kt`: class WorkspaceMembersTest; val dir; fun members; val text

- `android/app/src/test/kotlin/com/vscodroid/webview/WorkspaceMemoryTest.kt`: class WorkspaceMemoryTest; val mirrorsRoot; val real; val path

- `android/app/src/test/kotlin/com/vscodroid/webview/WorkspaceRefusalLogTest.kt`: class WorkspaceRefusalLogTest; val logged; fun setUp; fun tearDown

- `android/app/src/test/kotlin/com/vscodroid/webview/WorkspaceResourcePublicationTest.kt`: class WorkspaceResourcePublicationTest; fun tearDown; fun publishedMembersReplaceThePriorRootAndAnEmptySetClosesIt; var generation

- `android/app/src/test/kotlin/com/vscodroid/webview/WorkspaceTrustForgetTest.kt`: class WorkspaceTrustForgetTest; fun setUp; fun tearDown; fun dir

- `android/app/src/test/kotlin/com/vscodroid/webview/WorkspaceTrustOpensWithTest.kt`: class WorkspaceTrustOpensWithTest; fun setUp; fun recordWith; fun dir

- `android/app/src/test/kotlin/com/vscodroid/webview/WorkspaceTrustTest.kt`: class WorkspaceTrustTest; fun setUp; fun tearDown; fun dir

### scripts

- `scripts/alpine-devel-616ae350.rsa.pub`: no top-level declaration matched

- `scripts/build-aab.sh`: no top-level declaration matched

- `scripts/build-all.sh`: no top-level declaration matched

- `scripts/build-cffi-wheel.py`: no top-level declaration matched

- `scripts/build-claude-shim.sh`: no top-level declaration matched

- `scripts/build-docs-site.py`: no top-level declaration matched

- `scripts/build-exec-trampoline.sh`: no top-level declaration matched

- `scripts/build-glibc-shim.sh`: no top-level declaration matched

- `scripts/build-move-noreplace.sh`: no top-level declaration matched

- `scripts/build-native-addons.sh`: class Logger

- `scripts/build-nls-bundles.py`: no top-level declaration matched

- `scripts/build-selfexe-shim.sh`: no top-level declaration matched

- `scripts/build-termux-exec.sh`: no top-level declaration matched

- `scripts/build-vscode-oss.sh`: no top-level declaration matched

- `scripts/build-wheelhouse.py`: no top-level declaration matched

- `scripts/check-asset-table.py`: no top-level declaration matched

- `scripts/check-binary-lists.py`: no top-level declaration matched

- `scripts/check-bridge-api-spec.py`: no top-level declaration matched

- `scripts/check-build-steps.py`: class Unreadable

- `scripts/check-bundle-size.py`: no top-level declaration matched

- `scripts/check-bundled-extensions.py`: no top-level declaration matched

- `scripts/check-checklist-totals.py`: no top-level declaration matched

- `scripts/check-device-run-record.py`: no top-level declaration matched

- `scripts/check-document-dates.py`: no top-level declaration matched

- `scripts/check-editcontext-ime.js`: class Target; class EditContext; class TextUpdate; class Element

- `scripts/check-editcontext-sync.py`: no top-level declaration matched

- `scripts/check-extension-updates.py`: no top-level declaration matched

- `scripts/check-extension.py`: no top-level declaration matched

- `scripts/check-guide-versions.py`: no top-level declaration matched

- `scripts/check-instrumented-inventory.py`: class still

- `scripts/check-langserver-patterns.py`: no top-level declaration matched

- `scripts/check-library-attribution.py`: object in

- `scripts/check-lint-baseline.py`: no top-level declaration matched

- `scripts/check-local-network-permission.py`: no top-level declaration matched

- `scripts/check-markdown-tables.py`: no top-level declaration matched

- `scripts/check-pack-overlap.py`: no top-level declaration matched

- `scripts/check-patch-fingerprints.py`: no top-level declaration matched

- `scripts/check-patches-apply.sh`: no top-level declaration matched

- `scripts/check-permission-claims.py`: no top-level declaration matched

- `scripts/check-plain-punctuation.py`: no top-level declaration matched

- `scripts/check-server-published.py`: no top-level declaration matched

- `scripts/check-size-claims.py`: class Document

- `scripts/check-termux-licenses.py`: class Unreachable

- `scripts/check-toolchain-claims.py`: no top-level declaration matched

- `scripts/check-translatable-strings.py`: no top-level declaration matched

- `scripts/check-unit-test-skips.py`: no top-level declaration matched

- `scripts/check-version-copies.py`: no top-level declaration matched

- `scripts/check-welcome-claims.py`: no top-level declaration matched

- `scripts/check-wheelhouse-abi.py`: no top-level declaration matched

- `scripts/check-workflow-steps.py`: no top-level declaration matched

- `scripts/claude-launch.c`: no top-level declaration matched

- `scripts/cond-clockwait.c`: no top-level declaration matched

- `scripts/deploy.sh`: no top-level declaration matched

- `scripts/device-launch.sh`: no top-level declaration matched

- `scripts/device-test.sh`: no top-level declaration matched

- `scripts/download-codex.sh`: no top-level declaration matched

- `scripts/download-cpp.sh`: no top-level declaration matched

- `scripts/download-extensions.sh`: no top-level declaration matched

- `scripts/download-java.sh`: no top-level declaration matched

- `scripts/download-musl-loader.sh`: no top-level declaration matched

- `scripts/download-node.sh`: no top-level declaration matched

- `scripts/download-npm.sh`: no top-level declaration matched

- `scripts/download-python.sh`: no top-level declaration matched

- `scripts/download-ruby.sh`: no top-level declaration matched

- `scripts/download-termux-tools.sh`: no top-level declaration matched

- `scripts/exec-table-row.c`: no top-level declaration matched

- `scripts/exec-table-row.h`: no top-level declaration matched

- `scripts/exec-trampoline.c`: no top-level declaration matched

- `scripts/fetch-site-live.py`: no top-level declaration matched

- `scripts/fetch-vscode-oss.sh`: no top-level declaration matched

### scripts/fixtures

- `scripts/fixtures/callback-provider.ts`: class LocalStorageURLCallbackProvider

- `scripts/fixtures/callback.html`: no top-level declaration matched

- `scripts/fixtures/debug-terminals.ts`: no top-level declaration matched

- `scripts/fixtures/extension-host-connection.ts`: class ConnectionData

- `scripts/fixtures/saf-mirror-configuration.ts`: class WorkspaceService

- `scripts/fixtures/saf-mirror-disk-client.ts`: class DiskFileSystemProviderClient

- `scripts/fixtures/saf-mirror-workspace-folders.ts`: no top-level declaration matched

- `scripts/fixtures/server-listener-errors.ts`: no top-level declaration matched

- `scripts/fixtures/server-run-proof.ts`: no top-level declaration matched

- `scripts/fixtures/web-client-server.ts`: no top-level declaration matched

- `scripts/fixtures/workbench-panel-position.ts`: no top-level declaration matched

### scripts

- `scripts/gen-glibc-forwarders.py`: class Elf

- `scripts/generate-branding-icons.py`: no top-level declaration matched

- `scripts/glibc-shim.c`: no top-level declaration matched

### scripts/lib

- `scripts/lib/apply-fixture-patch.js`: no top-level declaration matched

- `scripts/lib/bundled-extension.js`: no top-level declaration matched

- `scripts/lib/termux-packages.sh`: no top-level declaration matched

### scripts

- `scripts/move-noreplace.c`: no top-level declaration matched

- `scripts/package-assets.sh`: no top-level declaration matched

- `scripts/package-toolchains.sh`: no top-level declaration matched

- `scripts/patch-bash-system-rc.py`: no top-level declaration matched

- `scripts/patch-default-shell.py`: class Form

- `scripts/patch-js-debug-env.py`: no top-level declaration matched

- `scripts/patch-language-detection.py`: no top-level declaration matched

- `scripts/patch-python-platform.py`: no top-level declaration matched

- `scripts/patch-ssh-program.py`: no top-level declaration matched

- `scripts/patch-sysroot-paths.py`: no top-level declaration matched

- `scripts/patch-venv-home.py`: no top-level declaration matched

- `scripts/seccomp-shim.c`: no top-level declaration matched

- `scripts/selfexe-shim.c`: no top-level declaration matched

- `scripts/setup.sh`: no top-level declaration matched

- `scripts/sign-toolchain-manifest.sh`: no top-level declaration matched

- `scripts/termux-exec.patch`: no top-level declaration matched

- `scripts/termux-repo-key.asc`: no top-level declaration matched

- `scripts/test-arrow-edge-guard.js`: class Node; class FakeEditContext; class FakeElement

- `scripts/test-auth-bootstrap.js`: no top-level declaration matched

- `scripts/test-auth-callback-provider.js`: class Disposable

- `scripts/test-bridge-relay.js`: class TabInputText; class FakeBroadcastChannel

- `scripts/test-caret-drag.js`: class WheelEvent

- `scripts/test-check-server-published.py`: class Repo; class ServerPublishedTest

- `scripts/test-chord-blur-terminal.js`: class EventTarget; class Event; class InputEvent; class KeyboardEvent

- `scripts/test-chord-focus.js`: class Target; class HTMLElement

- `scripts/test-composing-enter.js`: class FakeKeyboardEvent; class FakeCompositionEvent; class EditContext

- `scripts/test-copilot-compile-guard.py`: class CopilotCompileStageTest

- `scripts/test-dns-proxy.js`: no top-level declaration matched

- `scripts/test-download-capture.js`: no top-level declaration matched

- `scripts/test-download-extensions.py`: class ExtensionExtractionTest

- `scripts/test-exec-table-row.py`: class ExecTableRowTest

- `scripts/test-exec-trampoline.py`: class ExecTrampolineTest

- `scripts/test-extension-updates.py`: class ExtensionUpdatesTest

- `scripts/test-full-screen.js`: class MutationObserver; class Element; class Document

- `scripts/test-key-row-clipboard.js`: class FakeEditContext; class DataTransfer

- `scripts/test-keyboard-guard.js`: class Target; class El; class KeyboardEvent; class FakeEditContext

- `scripts/test-language-detection.py`: class Configuration; class LanguageDetectionTests

- `scripts/test-leave-curtain.js`: no top-level declaration matched

- `scripts/test-maintenance-scripts.py`: class MaintenanceScriptsTest; class BuildAndDeviceScriptsTest; class Markdown

- `scripts/test-modifier-release.js`: class Node; class KeyboardEvent

- `scripts/test-move-noreplace.py`: class MoveNoReplaceTest

- `scripts/test-musl-loader.py`: class MuslLoaderDownloadTest; class DownloadAndBuildScriptsTest

- `scripts/test-native-shims.py`: class NativeShimTest

- `scripts/test-page-scripts.js`: no top-level declaration matched

- `scripts/test-patch-bash-system-rc.py`: class PatchBashSystemRc

- `scripts/test-patch-sysroot-paths.py`: class PatchSysrootPaths

- `scripts/test-plain-text-page.js`: class CSSStyleSheet

- `scripts/test-platform-fix.js`: no top-level declaration matched

- `scripts/test-process-monitor-extension.js`: no top-level declaration matched

- `scripts/test-process-monitor.js`: no top-level declaration matched

- `scripts/test-release-versions.py`: class ReleaseVersionsTest

- `scripts/test-run-file.js`: class Uri

- `scripts/test-saf-mirror-usage.js`: class Uri; class WorkspaceFolder; class Workspace

- `scripts/test-selfexe-shim.py`: class SelfExeShimTest

- `scripts/test-serve-network.js`: no top-level declaration matched

- `scripts/test-server-bootstrap.js`: class MutationObserver; class XMLHttpRequest

- `scripts/test-server-run-proof.js`: no top-level declaration matched

- `scripts/test-server-serve-file.js`: no top-level declaration matched

- `scripts/test-server-startup.js`: class Store; class Disposable; class Emitter; class Socket

- `scripts/test-status-bar-scroll.js`: no top-level declaration matched

- `scripts/test-terminal-typed-characters.js`: var toStringCalls; var filterCalls; var origToString; var origFilter

- `scripts/test-ui-scale.js`: no top-level declaration matched

- `scripts/test-welcome.js`: no top-level declaration matched

- `scripts/test-workbench-layout.js`: class Element

- `scripts/test-worker-thread-patches.js`: class DisposableStore; class Disposable; class Emitter; class FakeClientSocket

- `scripts/test-xdg-open.js`: no top-level declaration matched

- `scripts/update-gradle-verification.sh`: no top-level declaration matched

- `scripts/verify-android-elf.py`: class NotAnElf

- `scripts/verify-nls-parity.py`: no top-level declaration matched

- `scripts/verify-r8-keeps.py`: no top-level declaration matched

- `scripts/verify-server-tree.py`: class _WebviewCspParser

- `scripts/verify-termux-index.sh`: no top-level declaration matched

- `scripts/write-build-manifest.py`: no top-level declaration matched

