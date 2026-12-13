package com.vscodroid.setup

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

class BootstrapInstallerTest {

    @Test
    fun sha256OfFileMatchesKnownDigest() {
        val file = File.createTempFile("bootstrap-test", ".bin")
        try {
            file.writeBytes("abc".toByteArray())
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                BootstrapInstaller.sha256OfFile(file)
            )
        } finally {
            Files.deleteIfExists(file.toPath())
        }
    }

    @Test
    fun sha256OfFileOfEmptyFile() {
        val file = File.createTempFile("bootstrap-test", ".bin")
        try {
            assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                BootstrapInstaller.sha256OfFile(file)
            )
        } finally {
            Files.deleteIfExists(file.toPath())
        }
    }
}
