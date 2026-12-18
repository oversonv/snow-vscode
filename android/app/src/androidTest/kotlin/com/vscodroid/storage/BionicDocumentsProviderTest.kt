package com.vscodroid.storage

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.util.UUID

/**
 * BionicDocumentsProvider called directly with a sandbox files dir attached
 * (ContentResolver would demand MANAGE_DOCUMENTS in-process). The sandbox
 * mirrors the app layout: <sandbox>/files/home is the provider's home.
 */
@RunWith(AndroidJUnit4::class)
class BionicDocumentsProviderTest {
    private lateinit var target: Context
    private lateinit var sandbox: File
    private lateinit var testContext: Context
    private lateinit var home: File
    private lateinit var provider: BionicDocumentsProvider

    @Before
    fun setUp() {
        target = ApplicationProvider.getApplicationContext<Context>()
        sandbox = File(target.cacheDir, "bionic-documents-${UUID.randomUUID().toString().take(12)}")
        val filesDir = File(sandbox, "files").apply { mkdirs() }
        home = File(filesDir, "home").apply { mkdirs() }
        testContext = object : ContextWrapper(target) {
            override fun getFilesDir(): File = filesDir
            override fun getCacheDir(): File = File(sandbox, "cache").apply { mkdirs() }
        }
        provider = BionicDocumentsProvider()
        val info = ProviderInfo().apply {
            authority = AUTHORITY
            packageName = target.packageName
            applicationInfo = target.applicationInfo
        }
        provider.attachInfo(testContext, info)
        home.mkdirs()
    }

    @After
    fun tearDown() {
        if (::sandbox.isInitialized) sandbox.deleteRecursively()
    }

    private fun flagsOf(documentId: String): Int =
        provider.queryDocument(documentId, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_FLAGS))
        }

    private fun childDocIds(parentDocumentId: String): List<String> =
        provider.queryChildDocuments(parentDocumentId, null, null).use { cursor ->
            val ids = mutableListOf<String>()
            val index = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            while (cursor.moveToNext()) ids.add(cursor.getString(index))
            ids
        }

    private fun searchDocIds(query: String): List<String> =
        provider.querySearchDocuments("home", query, null).use { cursor ->
            val ids = mutableListOf<String>()
            val index = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            while (cursor.moveToNext()) ids.add(cursor.getString(index))
            ids
        }

    private fun readViaProvider(documentId: String): String {
        val descriptor: ParcelFileDescriptor = provider.openDocument(documentId, "r", null)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).readBytes().decodeToString()
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    /** Creates home/projects -> sibling dir, or skips the calling test. */
    private fun linkProjectsDir(): File {
        val realProjects = File(sandbox, "files/projects-target").apply { mkdirs() }
        val linked = try {
            Files.createSymbolicLink(File(home, "projects").toPath(), realProjects.toPath())
            true
        } catch (e: Exception) {
            false
        }
        Assume.assumeTrue("symlink creation unavailable in this test environment", linked)
        return realProjects
    }

    @Test
    fun rootFlagsSupportIsChildSearchAndCreate() {
        val cursor: Cursor = provider.queryRoots(null)
        cursor.use {
            assertTrue(it.moveToFirst())
            val flags = it.getInt(
                it.getColumnIndexOrThrow(DocumentsContract.Root.COLUMN_FLAGS)
            )
            assertTrue(flags and DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD != 0)
            assertTrue(flags and DocumentsContract.Root.FLAG_SUPPORTS_SEARCH != 0)
            assertTrue(flags and DocumentsContract.Root.FLAG_SUPPORTS_CREATE != 0)
            assertTrue(flags and DocumentsContract.Root.FLAG_LOCAL_ONLY != 0)
        }
    }

    @Test
    fun childFlagsFolderCreatesFileWritesAndRootNeitherDeletesNorRenames() {
        File(home, "folder").mkdir()
        File(home, "notes.txt").writeText("hello")

        val folderFlags = flagsOf("home/folder")
        assertTrue(folderFlags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE != 0)

        val fileFlags = flagsOf("home/notes.txt")
        assertTrue(fileFlags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0)

        val rootFlags = flagsOf("home")
        assertEquals(0, rootFlags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE)
        assertEquals(0, rootFlags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME)
    }

    @Test
    fun descendingIntoSymlinkedProjectsDirListsAndOpensFiles() {
        val realProjects = linkProjectsDir()
        File(realProjects, "hello.txt").writeText("from projects")

        assertTrue(childDocIds("home/projects").contains("home/projects/hello.txt"))
        assertEquals("from projects", readViaProvider("home/projects/hello.txt"))
    }

    @Test
    fun createDocumentNameClashDedupsWithoutTouchingTheOriginal() {
        val work = File(home, "work").apply { mkdir() }
        File(work, "notes.txt").writeText("original")

        val created = provider.createDocument("home/work", "text/plain", "notes.txt")

        assertEquals("home/work/notes.txt (2)", created)
        assertEquals("original", File(work, "notes.txt").readText())
        assertTrue(File(work, "notes.txt (2)").isFile)
        assertEquals("", File(work, "notes.txt (2)").readText())
    }

    @Test
    fun deletingOrRenamingTheRootThrowsAndHomeSurvives() {
        File(home, "precious.txt").writeText("keep me")

        assertThrowsIllegalArgument { provider.deleteDocument("home") }
        assertThrowsIllegalArgument { provider.renameDocument("home", "not-home") }

        assertTrue(home.isDirectory)
        assertEquals("keep me", File(home, "precious.txt").readText())
    }

    @Test
    fun moveAndCopyRoundTripInTempSubtree() {
        val srcDir = File(home, "src/sub").apply { mkdirs() }
        File(home, "src/file.txt").writeText("payload")
        File(srcDir, "inner.txt").writeText("inner")
        File(home, "dst").mkdir()

        val copiedId = provider.copyDocument("home/src", "home/dst")
        assertEquals("home/dst/src", copiedId)
        assertEquals("payload", File(home, "dst/src/file.txt").readText())
        assertEquals("inner", File(home, "dst/src/sub/inner.txt").readText())
        assertTrue(File(home, "src/file.txt").isFile)

        val movedId = provider.moveDocument("home/dst/src/file.txt", "home/dst/src", "home")
        assertEquals("home/file.txt", movedId)
        assertEquals("payload", File(home, "file.txt").readText())
        assertFalse(File(home, "dst/src/file.txt").exists())
    }

    @Test
    fun isChildDocumentFollowsLexicalDescendantsIncludingProjectsLink() {
        File(home, "a/b").mkdirs()
        File(home, "a/b/deep.txt").writeText("deep")

        assertTrue(provider.isChildDocument("home", "home/a/b/deep.txt"))
        assertTrue(provider.isChildDocument("home/a", "home/a/b/deep.txt"))
        assertTrue(provider.isChildDocument("home", "home/projects/repo/README.md"))

        assertFalse(provider.isChildDocument("home", "home"))
        assertFalse(provider.isChildDocument("home/a", "home"))
        assertFalse(provider.isChildDocument("home", "other/deep.txt"))
        assertFalse(provider.isChildDocument("home", "home/../../etc/passwd"))
        assertFalse(provider.isChildDocument("home/a", "home/ab/deep.txt"))
    }

    @Test
    fun searchFindsNestedFileByNameFragment() {
        File(home, "alpha/beta").mkdirs()
        File(home, "alpha/beta/NeedleDeep.txt").writeText("found")
        File(home, "alpha/shallow.txt").writeText("no")

        val results = searchDocIds("needle")
        assertTrue(results.contains("home/alpha/beta/NeedleDeep.txt"))
        assertFalse(results.contains("home/alpha/shallow.txt"))
    }

    @Test
    fun searchWalksThroughTheProjectsSymlink() {
        val realProjects = linkProjectsDir()
        File(realProjects, "inside-proj.txt").writeText("via link")

        val results = searchDocIds("inside-proj")
        assertTrue(results.contains("home/projects/inside-proj.txt"))
    }

    @Test
    fun documentTypeComesFromTheFileMimeNotTheCanonicalPathCheck() {
        File(home, "plain.txt").writeText("x")
        assertTrue(provider.getDocumentType("home/plain.txt").startsWith("text/"))
        assertEquals(
            DocumentsContract.Document.MIME_TYPE_DIR,
            provider.getDocumentType("home")
        )
    }

    private companion object {
        const val AUTHORITY = "com.vscodroid.bionic.documents"
    }
}
