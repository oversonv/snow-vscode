package com.vscodroid.webview

import com.vscodroid.MainActivity
import com.vscodroid.util.Logger
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Taking a stored trust back: what Manage Trusted Folders lists ([WorkspaceTrust.trustedKeys])
 * and what forgetting one does ([WorkspaceTrust.forget]). Storage semantics are unchanged;
 * the decision functions are always-trust, so a forgotten folder still opens without asking.
 */
class WorkspaceTrustForgetTest {

    @TempDir
    lateinit var temp: File

    private lateinit var base: File
    private lateinit var projects: File
    private lateinit var copies: File
    private lateinit var prefs: InMemoryPreferences
    private lateinit var trust: WorkspaceTrust

    @BeforeEach
    fun setUp() {
        mockkObject(Logger)
        every { Logger.i(any(), any()) } just Runs
        base = temp.canonicalFile
        projects = File(base, "files/projects").also { check(it.mkdirs()) }
        copies = File(base, "files/saf-mirrors").also { check(it.mkdirs()) }
        prefs = InMemoryPreferences()
        trust = WorkspaceTrust(prefs, { projects.path }, { copies.path })
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    private fun dir(parent: File, name: String) = File(parent, name).also { check(it.mkdirs()) }

    @Test
    fun `the list is what was trusted, sorted, and never the projects directory`() {
        val zeta = dir(projects, "zeta")
        val alpha = dir(base, "elsewhere/alpha")
        trust.trust(zeta.path)
        trust.trust(alpha.path)
        trust.trust(projects.path)
        prefs.edit().putString(MainActivity.KEY_LAST_FOLDER, projects.path).apply()
        trust.seedOnce()

        assertEquals(listOf(trust.keyOf(alpha.path), trust.keyOf(zeta.path)), trust.trustedKeys())
        assertTrue(trust.isTrusted(projects.path))
    }

    @Test
    fun `forgetting removes the stored key, and the folder is still trusted now`() {
        val one = dir(projects, "one")
        val two = dir(projects, "two")
        trust.trust(one.path)
        trust.trust(two.path)

        trust.forget(listOf(trust.keyOf(one.path)))

        assertEquals(listOf(trust.keyOf(two.path)), trust.trustedKeys())
        // Always-trust: forgetting is a storage change only, it does not re-ask.
        assertTrue(trust.isTrusted(one.path))
        assertTrue(trust.isTrusted(File(one, "src").path))
        assertTrue(WorkspaceTrust(prefs, { projects.path }, { copies.path }).isTrusted(one.path))
    }

    @Test
    fun `a folder under a listed one is listed only once that one is forgotten`() {
        val app = dir(projects, "app")
        val web = dir(app, "packages/web")
        trust.trust(app.path)
        trust.trust(web.path)
        assertEquals(listOf(trust.keyOf(app.path)), trust.trustedKeys())

        trust.forget(trust.trustedKeys())
        assertEquals(listOf(trust.keyOf(web.path)), trust.trustedKeys())
        assertTrue(trust.isTrusted(app.path))

        trust.forget(trust.trustedKeys())
        assertEquals(emptyList<String>(), trust.trustedKeys())
        assertTrue(trust.isTrusted(web.path))
    }

    @Test
    fun `forgetting everything leaves the projects directory trusted`() {
        trust.trust(dir(projects, "a").path)
        trust.trust(dir(base, "b").path)

        trust.forget(trust.trustedKeys())

        assertEquals(emptyList<String>(), trust.trustedKeys())
        assertTrue(trust.isTrusted(projects.path))
        assertTrue(trust.isTrusted(File(projects, "a").path))
    }

    @Test
    fun `what the seed put in can be forgotten, and the seed does not put it back`() {
        val old = dir(projects, "old")
        val copy = dir(copies, "0123456789ab")
        assertTrue(trust.seedOnce())
        assertEquals(
            listOf(trust.keyOf(old.path), trust.keyOf(copy.path)).sorted(),
            trust.trustedKeys(),
        )

        trust.forget(trust.trustedKeys())

        assertFalse(trust.seedOnce(), "the seed ran a second time")
        assertEquals(emptyList<String>(), trust.trustedKeys())
        assertTrue(trust.isTrusted(old.path))
        assertTrue(trust.isTrusted(File(copies, "by-name/0123456789ab/Work").path))
    }

    @Test
    fun `a key is forgotten as it is listed, for a folder that is gone and for one that is not a path`() {
        val gone = dir(base, "deleted-later")
        trust.trust(gone.path)
        trust.trust("vscode-remote://127.0.0.1:1/a/b")
        check(gone.delete())

        trust.forget(trust.trustedKeys())

        assertEquals(emptyList<String>(), trust.trustedKeys())
        assertTrue(trust.isTrusted("vscode-remote://127.0.0.1:1/a/b"))
    }

    @Test
    fun `the projects directory's files key is listed beside the folders, and can be forgotten`() {
        File(projects, "pytest.ini").writeText("[pytest]")
        val app = dir(projects, "app")
        trust.trust(app.path)
        val filesKey = ProjectsConfigFiles.keyFor(projects, ProjectsConfigFiles.presentIn(projects))
        val unchecked = UncheckedFolder.keyFor(trust.keyOf(app.path))
        trust.trustKey(filesKey)
        trust.trustKey(unchecked)

        assertEquals(listOf(trust.keyOf(app.path), filesKey, unchecked).sorted(), trust.trustedKeys())
        // The decision no longer depends on these keys.
        assertTrue(trust.isTrustedKey(filesKey))
        assertTrue(trust.isTrustedKey(unchecked))

        trust.forget(listOf(filesKey))
        assertEquals(listOf(trust.keyOf(app.path), unchecked).sorted(), trust.trustedKeys())
        assertTrue(trust.isTrusted(app.path))
    }

    @Test
    fun `an answer to new content replaces the one for the old, in one write of the list`() {
        val config = File(projects, "tailwind.config.js").also { it.writeText("module.exports = {}") }
        val oldKey = ProjectsConfigFiles.keyFor(projects, ProjectsConfigFiles.presentIn(projects))
        trust.trustKey(oldKey)
        config.writeText("module.exports = { content: [] }")
        val newKey = ProjectsConfigFiles.keyFor(projects, ProjectsConfigFiles.presentIn(projects))
        val before = prefs.transactions.size

        trust.trustKey(newKey)

        assertEquals(before + 1, prefs.transactions.size)
        assertEquals(setOf("workspace_trusted_paths"), prefs.transactions.last().keys)
        assertEquals(listOf(newKey), trust.trustedKeys())
    }

    @Test
    fun `a forget writes the trusted list alone, once`() {
        trust.trust(dir(projects, "a").path)
        val before = prefs.transactions.size

        trust.forget(trust.trustedKeys())

        assertEquals(before + 1, prefs.transactions.size)
        assertEquals(setOf("workspace_trusted_paths"), prefs.transactions.last().keys)
    }
}
