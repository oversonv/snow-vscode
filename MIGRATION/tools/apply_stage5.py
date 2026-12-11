import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]


def sub(path, old, new, required=True):
    text = path.read_text(encoding="utf-8")
    count = text.count(old)
    if required and count == 0:
        print(f"FAIL no match in {path.relative_to(REPO)}: {old[:80]!r}", file=sys.stderr)
        sys.exit(1)
    if count:
        path.write_text(text.replace(old, new), encoding="utf-8")
    print(f"{path.relative_to(REPO)}: {count} replacements")


def main():
    settings = REPO / "android/settings.gradle.kts"
    sub(settings, 'rootProject.name = "VSCodroid"', 'rootProject.name = "VSCodroidBionic"')
    sub(
        settings,
        '\n// On-demand toolchain asset packs (Play Asset Delivery)\ninclude(":toolchain_ruby")\ninclude(":toolchain_java")\ninclude(":toolchain_cpp")\ninclude(":toolchain_codex")\n',
        "\n",
    )

    gradle = REPO / "android/app/build.gradle.kts"
    sub(
        gradle,
        '''    signingConfigs {
        create("release") {
            storeFile = file(signingProp("storeFile", "VSCODROID_KEYSTORE_FILE",
                "${providers.systemProperty("user.home").orNull ?: ""}/vscodroid-release.jks"))
            storePassword = signingProp("storePassword", "VSCODROID_KEYSTORE_PASSWORD")
            keyAlias = signingProp("keyAlias", "VSCODROID_KEY_ALIAS", "vscodroid")
            keyPassword = signingProp("keyPassword", "VSCODROID_KEY_PASSWORD")
        }
    }''',
        '''    signingConfigs {
        create("debug") {
            storeFile = file(
                providers.environmentVariable("DEBUG_KEYSTORE_PATH").orNull
                    ?: providers.gradleProperty("debugKeystorePath").orNull
                    ?: "debug.keystore"
            )
            storePassword = providers.environmentVariable("DEBUG_KEYSTORE_PASSWORD").orNull
                ?: providers.gradleProperty("debugKeystorePassword").orNull
            keyAlias = providers.environmentVariable("DEBUG_KEYALIAS").orNull
                ?: providers.gradleProperty("debugKeyAlias").orNull
            keyPassword = providers.environmentVariable("DEBUG_KEY_PASSWORD").orNull
                ?: providers.gradleProperty("debugKeyPassword").orNull
        }
    }''',
    )
    sub(gradle, 'applicationId = "com.vscodroid"', 'applicationId = "com.vscodroid.bionic"')
    sub(gradle, "minSdk = 29", "minSdk = 21")
    text = gradle.read_text(encoding="utf-8")
    start = text.index("        // Held at 36 on purpose")
    end = text.index("targetSdk = 36")
    block = text[start:end]
    gradle.write_text(text[:start] + text[end:].replace("targetSdk = 36", "targetSdk = 28", 1), encoding="utf-8")
    print(f"removed targetSdk-36 comment block ({len(block)} chars)")
    sub(gradle, '            signingConfig = signingConfigs.getByName("release")\n', "")
    sub(
        gradle,
        '''        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"''',
        '''        debug {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false''',
    )

    manifest = REPO / "android/app/src/main/AndroidManifest.xml"
    sub(manifest, "com.vscodroid -d", "com.vscodroid.bionic -d")
    sub(manifest, '<data android:scheme="vscodroid" android:host="callback" />', '<data android:scheme="vscodroidbionic" android:host="callback" />')
    sub(manifest, "vscodroid://callback?data=...", "vscodroidbionic://callback?data=...")

    strings_dir = REPO / "android/app/src/main/res"
    for strings in sorted(strings_dir.glob("values*/strings.xml")):
        sub(strings, "<string name=\"app_name\">VSCodroid</string>", "<string name=\"app_name\">VSCodroid Bionic</string>", required=False)

    app = REPO / "android/app/src/main/kotlin/com/vscodroid/VSCodroidApp.kt"
    sub(app, 'WebView.setDataDirectorySuffix("vscodroid")', 'WebView.setDataDirectorySuffix("vscodroid_bionic")')
    sub(app, 'NOTIFICATION_CHANNEL_ID = "vscodroid_server"', 'NOTIFICATION_CHANNEL_ID = "vscodroid_bionic_server"')

    nodesvc = REPO / "android/app/src/main/kotlin/com/vscodroid/service/NodeService.kt"
    sub(nodesvc, '"com.vscodroid.action.STOP_SERVER"', '"com.vscodroid.bionic.action.STOP_SERVER"')
    sub(nodesvc, '"com.vscodroid.action.HOLD_FOR_SETUP"', '"com.vscodroid.bionic.action.HOLD_FOR_SETUP"')
    sub(nodesvc, '"com.vscodroid.action.RELEASE_SETUP_HOLD"', '"com.vscodroid.bionic.action.RELEASE_SETUP_HOLD"')

    env = REPO / "android/app/src/main/kotlin/com/vscodroid/util/Environment.kt"
    sub(env, 'val basePath = "$nativeLibDir:${getTrampolineBinDir(context)}:$filesDir/usr/bin"', 'val basePath = "$filesDir/usr/bin"')
    sub(env, '"LD_LIBRARY_PATH" to "$nativeLibDir:$filesDir/usr/lib",', '"LD_LIBRARY_PATH" to "$filesDir/usr/lib",\n            "LD_PRELOAD" to "$filesDir/usr/lib/libtermux-exec-ld-preload.so",')
    sub(env, '        "${context.applicationInfo.nativeLibraryDir}/libnode.so"', '        "${context.filesDir}/usr/bin/node"')
    sub(env, '        "${context.applicationInfo.nativeLibraryDir}/libbash.so"', '        "${context.filesDir}/usr/bin/bash"')
    sub(env, '        "${context.applicationInfo.nativeLibraryDir}/libgit.so"', '        "${context.filesDir}/usr/bin/git"')
    sub(env, 'const val EXEC_PRELOAD_ASSET = "usr/lib/libtermux-exec.so"', 'const val EXEC_PRELOAD_ASSET = "usr/lib/libtermux-exec-ld-preload.so"')
    sub(env, '            "VSCODROID_EXEC_TABLE" to getExecTablePath(context),\n', "")

    bridge = REPO / "android/app/src/main/kotlin/com/vscodroid/bridge/AndroidBridge.kt"
    text = bridge.read_text(encoding="utf-8")
    start = text.index("    // -- Termux --")
    end = text.index("    // -- Toolchain Management --")
    bridge.write_text(text[:start] + text[end:], encoding="utf-8")
    print(f"removed AndroidBridge Termux interop block ({end-start} chars)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
