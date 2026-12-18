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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Always-trust semantics (product decision: the user-visible folder gate was removed).
 * The decision functions answer true/empty for every path; the storage behaviour
 * (trust/seed/keyOf/trustedKeys) is unchanged for data compatibility.
 */
class WorkspaceTrustTest {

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
    fun `every path is trusted, whatever is stored`() {
        val site = dir(projects, "site")
        for (path in listOf(
            site.path, File(site, "src").path, projects.path, base.path, copies.path,
            "/a/b", "", "relative", "vscode-remote://127.0.0.1:1/a/b", "/a\u0000b",
            File(projects, "does-not-exist").path,
        )) {
            assertTrue(trust.isTrusted(path), "not trusted: $path")
            assertTrue(trust.isTrustedKey(path), "key not trusted: $path")
            assertTrue(trust.opensWithoutQuestion(path), "would ask about: $path")
        }
    }

    @Test
    fun `nothing opens with a folder as untrusted`() {
        val site = dir(projects, "site")
        File(projects, "tailwind.config.js").writeText("module.exports = {}")
        for (path in listOf(site.path, projects.path, base.path, copies.path, "/no/such")) {
            val key = trust.keyOf(path)
            assertEquals(emptyList<Opened>(), trust.untrustedWith(key, File(path).name))
            assertEquals(emptyList<Pair<String, String>>(), trust.untrustedIn(key))
        }
    }

    @Test
    fun `trust is still stored under the canonical key, and the projects directory itself is not stored`() {
        val site = dir(projects, "site")
        trust.trust(site.path)
        trust.trust(projects.path)
        assertEquals(listOf(trust.keyOf(site.path)), trust.trustedKeys())
        assertEquals(setOf(trust.keyOf(site.path)), prefs.getStringSet("workspace_trusted_paths", null))
    }

    @Test
    fun `keyOf keeps a non-path as written and canonicalises an absolute path`() {
        assertEquals("vscode-remote://127.0.0.1:1/a/b", trust.keyOf("vscode-remote://127.0.0.1:1/a/b"))
        assertEquals("relative", trust.keyOf("relative"))
        assertEquals("", trust.keyOf(""))
        val site = dir(projects, "site")
        assertEquals(site.canonicalPath.let { trust.keyOf(it) }, trust.keyOf(site.path + "/"))
    }

    @Test
    fun `the seed still records what an earlier release had in use, once`() {
        val app = dir(projects, "app")
        val copy = dir(copies, "0123456789ab")
        val remembered = dir(base, "elsewhere/site")
        prefs.edit().putString(MainActivity.KEY_LAST_FOLDER, remembered.path).apply()

        assertTrue(trust.seedOnce())
        assertTrue(trust.trustedKeys().containsAll(listOf(
            trust.keyOf(app.path), trust.keyOf(copy.path), trust.keyOf(remembered.path),
        )))
        // Running it again does nothing, as before.
        trust.forget(trust.trustedKeys())
        org.junit.jupiter.api.Assertions.assertFalse(trust.seedOnce())
        assertEquals(emptyList<String>(), trust.trustedKeys())
        // ...but forgetting no longer makes a folder untrusted.
        assertTrue(trust.isTrusted(app.path))
        assertTrue(trust.isTrusted(copy.path))
    }
}
