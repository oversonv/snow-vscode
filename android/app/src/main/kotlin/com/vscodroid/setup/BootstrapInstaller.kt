package com.vscodroid.setup

import android.content.Context
import android.system.Os
import com.vscodroid.util.Logger
import java.io.File
import java.io.FileInputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

object BootstrapInstaller {

    private const val BOOTSTRAP_ASSET = "bootstrap-aarch64.zip"
    private const val MARKER_NAME = "bootstrap.sha256"
    private const val TAG = "BootstrapInstaller"

    fun prefixDir(context: Context): File = File(context.filesDir, "usr")

    fun isInstalled(context: Context): Boolean {
        val prefix = prefixDir(context)
        if (!File(prefix, "bin/bash").exists() || !File(prefix, MARKER_NAME).exists()) return false
        val pkg = File(prefix, "bin/pkg")
        if (!pkg.exists()) return false
        return runCatching { !pkg.readText().contains("/data/data/com.termux") }.getOrDefault(false)
    }

    fun installIfNeeded(context: Context): Boolean {
        if (isInstalled(context)) {
            try {
                fixHardcodedPrefix(prefixDir(context), context)
            } catch (t: Throwable) {
                Logger.w(TAG, "Prefix fixup on installed tree failed: ${t.message}")
            }
            return true
        }
        val staging = File(context.filesDir, "usr-staging")
        return try {
            installInternal(context, staging)
        } catch (t: Throwable) {
            staging.deleteRecursively()
            Logger.w(TAG, "Bootstrap install failed: ${t.message}")
            false
        }
    }

    private fun installInternal(context: Context, staging: File): Boolean {
        staging.deleteRecursively()
        staging.mkdirs()
        val expectedSha = readExpectedSha(context) ?: return false
        val tmpZip = File(context.cacheDir, "bootstrap-download.zip")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            context.assets.open(BOOTSTRAP_ASSET).use { input ->
                DigestInputStream(input, digest).use { stream ->
                    tmpZip.outputStream().use { out -> stream.copyTo(out) }
                }
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (actualSha != expectedSha) {
                Logger.w(TAG, "Bootstrap sha256 mismatch: expected $expectedSha got $actualSha")
                return false
            }
            val symlinks = mutableListOf<Pair<String, File>>()
            ZipInputStream(FileInputStream(tmpZip)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val target = File(staging, entry.name)
                    if (entry.name == "SYMLINKS.txt") {
                        val text = zip.readBytes().decodeToString()
                        for (line in text.lineSequence()) {
                            val parts = line.split("←")
                            if (parts.size == 2) symlinks.add(parts[0] to File(staging, parts[1]))
                        }
                    } else if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { out -> zip.copyTo(out) }
                        if (entry.name.startsWith("bin/") || entry.name.startsWith("libexec") ||
                            entry.name.startsWith("lib/apt/methods/") || entry.name.startsWith("lib/apt/apt-helper") ||
                            entry.name.startsWith("opt/")
                        ) {
                            runCatching { Os.chmod(target.absolutePath, 448) }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            if (symlinks.isEmpty()) {
                staging.deleteRecursively()
                return false
            }
            for ((source, dest) in symlinks) {
                dest.parentFile?.mkdirs()
                runCatching { Os.symlink(source, dest.absolutePath) }
            }
            if (!File(staging, "bin/bash").exists() || !File(staging, "bin/node").exists()) {
                staging.deleteRecursively()
                return false
            }
            fixHardcodedPrefix(staging, context)
            File(staging, MARKER_NAME).writeText(expectedSha)
            val prefix = prefixDir(context)
            val oldPrefix = File(context.filesDir, "usr-old")
            oldPrefix.deleteRecursively()
            if (prefix.exists()) {
                prefix.renameTo(oldPrefix)
            }
            if (!staging.renameTo(prefix)) {
                if (oldPrefix.exists()) oldPrefix.renameTo(prefix)
                staging.deleteRecursively()
                return false
            }
            oldPrefix.deleteRecursively()
            return true
        } finally {
            tmpZip.delete()
        }
    }

    private fun fixHardcodedPrefix(staging: File, context: Context) {
        val oldPrefix = "/data/data/com.termux"
        var fixed = 0
        for (dirName in listOf("bin", "libexec", "etc")) {
            val dir = File(staging, dirName)
            if (!dir.exists()) continue
            dir.walkTopDown().forEach { file ->
                if (!file.isFile || file.length() > 2_000_000L) return@forEach
                val bytes = file.readBytes()
                if (bytes.size >= 4 && bytes[0] == 0x7f.toByte() && bytes[1] == 'E'.code.toByte()) return@forEach
                val text = bytes.decodeToString()
                if (oldPrefix in text) {
                    file.writeText(text.replace(oldPrefix, "/data/data/${context.packageName}"))
                    fixed++
                }
            }
        }
        val sourcesList = File(staging, "etc/apt/sources.list")
        sourcesList.parentFile?.mkdirs()
        sourcesList.writeText("deb https://oversonv.github.io/vscodroid-bionic-build/ vscodroid main\n")
        val ownList = File(staging, "etc/apt/sources.list.d/vscodroid.list")
        ownList.parentFile?.mkdirs()
        ownList.writeText("deb https://oversonv.github.io/vscodroid-bionic-build/ vscodroid main\n")
        File(staging, "etc/apt/apt.conf.d").mkdirs()
        val pkgScript = File(staging, "bin/pkg")
        if (pkgScript.exists()) {
            val pkgText = pkgScript.readText()
            if ("TERMUX_PKG_NO_MIRROR_SELECT" !in pkgText) {
                val lines = pkgText.split("\n").toMutableList()
                val insertAt = if (lines.isNotEmpty() && lines[0].startsWith("#!")) 1 else 0
                lines.add(insertAt, "export TERMUX_PKG_NO_MIRROR_SELECT=1")
                pkgScript.writeText(lines.joinToString("\n"))
            }
        }
        val repoKeyAsset = runCatching { context.assets.open("repo-key.gpg").readBytes() }.getOrNull()
        if (repoKeyAsset != null) {
            val keyringDir = File(staging, "etc/apt/trusted.gpg.d")
            keyringDir.mkdirs()
            File(keyringDir, "vscodroid.gpg").writeBytes(repoKeyAsset)
        }
        for (path in listOf("lib/apt/methods", "lib/apt")) {
            val dir = File(staging, path)
            if (!dir.exists()) continue
            dir.walkTopDown().forEach { file ->
                if (file.isFile) runCatching { Os.chmod(file.absolutePath, 448) }
            }
        }
        Logger.i(TAG, "Rewrote hardcoded com.termux prefix in $fixed text files")
    }

    private fun readExpectedSha(context: Context): String? = runCatching {
        context.assets.open("bootstrap.marker").bufferedReader().use { it.readText() }
            .trim().split(" ").firstOrNull()
    }.getOrNull()

    fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
