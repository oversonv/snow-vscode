package com.vscodroid.webview

import com.vscodroid.util.Logger
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files

/**
 * Always-trust semantics (product decision): opening any folder, including the projects
 * directory with folders, configuration files or links in it, asks nothing.
 */
class WorkspaceTrustOpensWithTest {

    @TempDir
    lateinit var temp: File

    private lateinit var base: File
    private lateinit var projects: File
    private lateinit var copies: File
    private lateinit var trust: WorkspaceTrust

    @BeforeEach
    fun setUp() {
        mockkObject(Logger)
        every { Logger.i(any(), any()) } just Runs
        base = temp.canonicalFile
        projects = File(base, "files/projects").also { check(it.mkdirs()) }
        copies = File(base, "files/saf-mirrors").also { check(it.mkdirs()) }
        trust = WorkspaceTrust(InMemoryPreferences(), { projects.path }, { copies.path })
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    private fun dir(parent: File, name: String) = File(parent, name).also { check(it.mkdirs()) }

    private fun link(at: File, to: File) {
        org.junit.jupiter.api.Assumptions.assumeTrue(
            runCatching { Files.createSymbolicLink(at.toPath(), to.toPath()) }.isSuccess,
        ) { "this filesystem makes no symbolic links" }
    }

    @Test
    fun `the projects directory opens without question, with folders and configuration files in it`() {
        dir(projects, "evil")
        dir(projects, "second")
        File(projects, "tailwind.config.js").writeText("module.exports = {}")
        File(projects, "pyproject.toml").writeText("[tool.black]")

        assertTrue(trust.opensWithoutQuestion(projects.path))
        assertEquals(emptyList<Opened>(), trust.untrustedWith(trust.keyOf(projects.path), "projects"))
    }

    @Test
    fun `a folder with a link out of it opens without question`() {
        val app = dir(projects, "app")
        val outside = dir(base, "downloads/x")
        link(File(app, "vendor"), outside)

        assertTrue(trust.opensWithoutQuestion(app.path))
        assertTrue(trust.isTrusted(app.path))
        assertEquals(emptyList<Opened>(), trust.untrustedWith(trust.keyOf(app.path), "app"))
    }

    @Test
    fun `a folder holding the projects directory, and a home link to it, open without question`() {
        val home = dir(base, "files/home")
        link(File(home, "projects"), projects)
        dir(projects, "clone")

        assertTrue(trust.opensWithoutQuestion(home.path))
        assertTrue(trust.opensWithoutQuestion(base.path))
        assertEquals(emptyList<Opened>(), trust.untrustedWith(trust.keyOf(home.path), "home"))
    }

    @Test
    fun `trusting or forgetting stored keys does not change opensWithoutQuestion`() {
        val site = dir(projects, "site")
        trust.trust(site.path)
        assertTrue(trust.opensWithoutQuestion(site.path))
        trust.forget(trust.trustedKeys())
        assertTrue(trust.opensWithoutQuestion(site.path), "a forgotten folder is asked about again")
        assertTrue(trust.isTrusted(site.path))
    }
}
