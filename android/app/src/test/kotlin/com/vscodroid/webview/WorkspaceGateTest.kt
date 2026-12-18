package com.vscodroid.webview

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import com.vscodroid.service.mockEditorGateway
import com.vscodroid.util.Logger
import com.vscodroid.withLiveToken
import io.mockk.ConstantMatcher
import io.mockk.EqMatcher
import io.mockk.FunctionMatcher
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.InputStream
import java.nio.file.Files

/**
 * Always-trust (product decision: the user-visible folder gate was removed): the gate never
 * holds a load and never raises a question, for any folder or workspace. The client, gate
 * and record are real over a temporary tree, with the screen replaced by a recording host.
 * The pure helpers the (now unreachable) dialog used are kept covered at the bottom.
 */
class WorkspaceGateTest {

    @TempDir
    lateinit var temp: File

    private lateinit var base: File
    private lateinit var projects: File
    private lateinit var copies: File
    private lateinit var untitled: File
    private lateinit var prefs: InMemoryPreferences
    private lateinit var trust: WorkspaceTrust
    private lateinit var host: RecordingHost
    private lateinit var gate: WorkspaceGate
    private val view = mockk<WebView>(relaxed = true)
    private val pages = mutableListOf<String?>()

    private class RecordingHost : WorkspaceGate.Host {
        var raised = 0
        val loaded = mutableListOf<String>()
        var emptied = 0
        override fun raise() { raised++ }
        override fun load(url: String) { loaded += url }
        override fun openEmptyWindow() { emptied++ }
    }

    @BeforeEach
    fun setUp() {
        mockEditorGateway().bind(PORT)
        mockkObjectLogger()
        base = temp.canonicalFile
        projects = File(base, "files/projects").also { check(it.mkdirs()) }
        copies = File(base, "files/saf-mirrors").also { check(it.mkdirs()) }
        untitled = File(base, "files/untitled-workspaces").also { check(it.mkdirs()) }
        prefs = InMemoryPreferences()
        trust = WorkspaceTrust(prefs, { projects.path }, { copies.path }, { untitled.path })
        host = RecordingHost()
        gate = WorkspaceGate(trust, { File(it).name }, host)
        pages.clear()
        stubResponses()
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    private fun mockkObjectLogger() {
        io.mockk.mockkObject(Logger)
        every { Logger.d(any(), any()) } just Runs
        every { Logger.i(any(), any()) } just Runs
        every { Logger.w(any(), any()) } just Runs
        every { Logger.w(any(), any(), any()) } just Runs
        every { Logger.e(any(), any()) } just Runs
        every { Logger.e(any(), any(), any()) } just Runs
    }

    private fun anything() = ConstantMatcher<Any>(true)

    /** So a refusal page for another listener, if built, can be told from the gate's bare page. */
    private fun stubResponses() {
        mockkConstructor(WebResourceResponse::class)
        every { anyConstructed<WebResourceResponse>().reasonPhrase } returns "OTHER"
        val bodyMatcher = FunctionMatcher<InputStream>(
            { stream ->
                stream.mark(1 shl 16)
                stream.readBytes()
                stream.reset()
                true
            },
            InputStream::class,
        )
        val headerMatcher = FunctionMatcher<Map<String, String>>(
            { true },
            Map::class as kotlin.reflect.KClass<Map<String, String>>,
        )
        every {
            constructedWith<WebResourceResponse>(
                EqMatcher("text/html"), anything(), EqMatcher(200), EqMatcher("OK"), headerMatcher, bodyMatcher,
            ).reasonPhrase
        } returns "BARE_PAGE"
    }

    private fun client(withGate: Boolean = true) = VSCodroidWebViewClient(
        allowedPort = { PORT },
        resourceRules = noResourceRules(),
        openFolder = { null },
        connectionToken = { null },
        onCrash = {},
        onPageLoaded = { pages += it },
        onRetryServer = {},
        workspaceGate = if (withGate) gate else null,
    )

    private fun request(
        query: String?,
        path: String? = "/",
        mainFrame: Boolean = true,
        method: String? = "GET",
        host: String = "127.0.0.1",
        port: Int = PORT,
    ): Pair<WebResourceRequest, String> {
        val address = "http://$host:$port${path ?: ""}${query?.let { "?$it" } ?: ""}"
        val uri = mockk<Uri>(relaxed = true)
        every { uri.scheme } returns "http"
        every { uri.host } returns host
        every { uri.port } returns port
        every { uri.path } returns path
        every { uri.encodedQuery } returns query
        every { uri.toString() } returns address
        val request = mockk<WebResourceRequest>(relaxed = true)
        every { request.url } returns uri
        every { request.method } returns method
        every { request.isForMainFrame } returns mainFrame
        every { request.requestHeaders } returns emptyMap()
        return request to address
    }

    private fun folderQuery(folder: File, extra: String = "") = "folder=${folder.path}$extra"

    private fun dir(parent: File, name: String) = File(parent, name).also { check(it.mkdirs()) }

    private fun link(at: File, to: File) {
        org.junit.jupiter.api.Assumptions.assumeTrue(runCatching { Files.createSymbolicLink(at.toPath(), to.toPath()) }.isSuccess) {
            "this filesystem makes no symbolic links"
        }
    }

    private fun serve(query: String?, c: VSCodroidWebViewClient = client()) =
        c.shouldInterceptRequest(view, request(query).first)

    /** A workspace file where the workbench keeps its untitled ones, listing [folders]. */
    private fun untitledWorkspace(name: String, vararg folders: File) =
        File(untitled, "$name.code-workspace").also { file ->
            file.writeText(folders.joinToString(",", "{\"folders\": [", "]}") { "{\"path\": \"${it.path}\"}" })
        }

    private fun assertNothingHeld(address: String? = null) {
        assertEquals(0, host.raised, "the gate raised a question")
        assertEquals(0, host.loaded.size)
        assertEquals(0, host.emptied)
        assertNull(gate.question())
        if (address != null) assertFalse(gate.isHeldDocument(address))
    }

    // ---- the gate never holds -------------------------------------------------------------------

    @Test
    fun `a folder nobody stored anything for goes through, with no question`() {
        val site = dir(projects, "site")
        val (_, address) = request(folderQuery(site, "&tkn=SECRET"))

        assertNull(serve(folderQuery(site, "&tkn=SECRET")))
        assertNothingHeld(address)
        assertEquals(emptyList<String>(), prefs.writes, "opening wrote to the trust record")
    }

    @Test
    fun `the projects directory, its folders, its configuration files and its links go through`() {
        dir(projects, "evil")
        File(projects, "tailwind.config.js").writeText("module.exports = {}")
        link(File(projects, "outlink"), dir(base, "elsewhere"))
        val home = dir(base, "files/home")
        link(File(home, "projects"), projects)

        for (folder in listOf(projects, File(projects, "evil"), home)) {
            assertNull(serve(folderQuery(folder, "&tkn=T")), "${folder.path} was held")
        }
        assertNothingHeld()
    }

    @Test
    fun `a workspace, trusted or not, unreadable or untitled, goes through`() {
        val site = dir(projects, "site")
        val workspace = File(site, "all.code-workspace")
            .also { it.writeText("""{"folders": [{"path": "../ws-a"}]}""") }
        dir(projects, "ws-a")
        val broken = File(site, "broken.code-workspace").also { it.writeText("{ \"folders\": [ ") }
        val untitledFile = untitledWorkspace("Untitled-1", site)

        assertNull(serve("workspace=${workspace.path}&tkn=T"))
        // An unreadable workspace file no longer raises the Cancel-only question.
        assertNull(serve("workspace=${broken.path}&tkn=T"))
        assertNull(serve("workspace=${untitledFile.path}&tkn=T"))
        assertNull(serve("workspace=${File(untitled, "missing.code-workspace").path}&tkn=T"))
        assertNothingHeld()
    }

    @Test
    fun `folder values that are not paths go through`() {
        assertNull(serve("folder=vscode-remote%3A%2F%2F127.0.0.1%3A41234%2Fdata%2Fx"))
        assertNull(serve("folder=relative"))
        assertNull(serve("folder="))
        assertNothingHeld()
    }

    @Test
    fun `the empty window, a bare address and asksAbout are never held or asked about`() {
        assertNull(serve("ew=true&tkn=T"))
        assertNull(serve(null))
        assertNull(serve("payload=%5B%5D"))
        val site = dir(projects, "site")
        val target = WorkspaceGate.targetOf(folderQuery(site))!!
        assertFalse(gate.asksAbout("http://127.0.0.1:$PORT/?${folderQuery(site)}", target))
        assertFalse(gate.hold("http://127.0.0.1:$PORT/?${folderQuery(site)}", target))
        assertNothingHeld()
    }

    @Test
    fun `a page that is open would not be asked about however the projects directory changes`() {
        val home = dir(base, "files/home")
        link(File(home, "projects"), projects)
        val workspace = untitledWorkspace("Untitled-3", projects)
        val queries = listOf(folderQuery(projects), folderQuery(home), "workspace=${workspace.path}")
        fun asked() = queries.map { gate.asksAbout("http://127.0.0.1:$PORT/?$it", WorkspaceGate.targetOf(it)!!) }

        assertEquals(listOf(false, false, false), asked())
        File(projects, "tailwind.config.js").writeText("module.exports = {}")
        dir(projects, "clone")
        assertEquals(listOf(false, false, false), asked())
        assertNothingHeld()
    }

    @Test
    fun `the last of folder and ew is the one the workbench reads`() {
        val site = dir(projects, "site")
        assertNull(serve("ew=true&" + folderQuery(site)), "a folder after the empty window")
        assertNull(serve(folderQuery(site) + "&ew=true"), "the empty window after a folder")
        assertNothingHeld()
    }

    @Test
    fun `the name of a parameter is read the way the workbench reads it`() {
        val site = dir(projects, "site")
        // Both spellings name a folder, and neither is held any more.
        assertNull(serve("fol%64er=${site.path}"))
        assertNull(serve("folder=" + site.path.replace("/", "%2F")))
        assertNothingHeld()
    }

    // ---- hold mechanics that remain ---------------------------------------------------------------

    @Test
    fun `only the main frame GET workbench request reaches the gate at all`() {
        val site = dir(projects, "site")
        val c = client()
        val query = folderQuery(site)
        assertNull(c.shouldInterceptRequest(view, request(query, mainFrame = false).first), "a subframe")
        assertNull(c.shouldInterceptRequest(view, request(query, method = "POST").first), "a POST")
        assertNull(c.shouldInterceptRequest(view, request(query, method = null).first), "no method")
        assertNull(
            c.shouldInterceptRequest(view, request(query, path = "/vscode-remote-resource").first),
            "a route of the server that is not the workbench",
        )
        assertNull(c.shouldInterceptRequest(view, request(query, method = "get").first), "lowercase get also goes through")
        assertNothingHeld()
    }

    @Test
    fun `another host or port is not the editor and is left to the other rules`() {
        val site = dir(projects, "site")
        val c = client()
        assertNull(c.shouldInterceptRequest(view, request(folderQuery(site), host = "localhost").first))
        val refused = c.shouldInterceptRequest(view, request(folderQuery(site), port = PORT + 1).first)
        assertFalse(refused != null && refused.reasonPhrase == "BARE_PAGE", "the gate answered for another listener")
        assertNothingHeld()
    }

    @Test
    fun `a request for a folder with no gate throws rather than serving it`() {
        val site = dir(projects, "site")
        assertThrows(IllegalStateException::class.java) {
            serve(folderQuery(site), client(withGate = false))
        }
        assertNull(serve("ew=true", client(withGate = false)), "what names no folder needs no gate")
    }

    @Test
    fun `an answer or a drop with nothing waiting does nothing`() {
        // `answer`/`drop` are kept for the dialog code paths; with no question pending they are no-ops.
        gate.answer(WorkspaceQuestion("/k/site", "/p/site", "site", "http://x/?folder=/p/site"), true)
        gate.answer(WorkspaceQuestion("/k/site", "/p/site", "site", "http://x/?folder=/p/site"), false)
        gate.drop()
        assertNothingHeld()
    }

    @Test
    fun `a finished page is told as itself, never as a bare page`() {
        val site = dir(projects, "site")
        val (_, address) = request(folderQuery(site, "&tkn=SECRET"))
        serve(folderQuery(site, "&tkn=SECRET"))

        client().onPageFinished(view, address)
        assertEquals(listOf<String?>(address), pages)
    }

    // ---- the live token (unchanged helper) ---------------------------------------------------------

    @Test
    fun `the held address is loaded again with the token of the server that is running`() {
        val held = "http://127.0.0.1:41234/?folder=%2Fa%2Fb&payload=%5B%5B%22openFile%22%2C%22x%22%5D%5D&tkn=OLD"
        assertEquals(
            "http://127.0.0.1:41234/?folder=%2Fa%2Fb&payload=%5B%5B%22openFile%22%2C%22x%22%5D%5D&tkn=NEW",
            withLiveToken(held, "NEW"),
        )
        assertEquals(
            "http://127.0.0.1:41234/?folder=%2Fa%2Fb&tkn=NEW",
            withLiveToken("http://127.0.0.1:41234/?folder=%2Fa%2Fb", "NEW"),
        )
        assertEquals(
            "http://127.0.0.1:41234/?folder=%2Fa%2Fb",
            withLiveToken(held.replace("&payload=%5B%5B%22openFile%22%2C%22x%22%5D%5D", ""), null),
        )
    }

    // ---- pure helpers of the (unreachable) dialog ---------------------------------------------------

    private fun question(name: String) = WorkspaceQuestion("/k/$name", "/p/$name", name, "http://x/?folder=/p/$name")

    @Test
    fun `the screen shows a question once, however often it is raised`() {
        val q = question("site")
        assertEquals(QuestionAction.SHOW, questionAction(q, trusted = false, canShow = true, shownKey = null))
        assertEquals(
            QuestionAction.NOTHING,
            questionAction(q, trusted = false, canShow = true, shownKey = q.key),
        )
    }

    @Test
    fun `a question for a folder trusted meanwhile is answered yes, so the bare page goes on`() {
        assertEquals(
            QuestionAction.PROCEED,
            questionAction(question("site"), trusted = true, canShow = true, shownKey = null),
        )
        assertEquals(QuestionAction.DROP, questionAction(null, trusted = false, canShow = true, shownKey = "x"))
        assertEquals(QuestionAction.NOTHING, questionAction(null, trusted = false, canShow = true, shownKey = null))
    }

    @Test
    fun `a name is shown as the folder has it, cleaned, and cannot turn the text around`() {
        assertEquals("site", questionName("site", "/fallback"))
        assertEquals("a b", questionName("a\nb", "/fallback"))
        assertEquals("/fallback", questionName("", "/fallback"))
        val rlo = "‮"
        assertFalse(questionName("project${rlo}txt.fdp", "/f").contains(rlo))
        val long = "x".repeat(MAX_QUESTION_NAME + 20)
        assertTrue(questionName(long, "/f").endsWith("…"))
        assertEquals(MAX_QUESTION_NAME + 1, questionName(long, "/f").length)
    }

    private companion object {
        const val PORT = 41234
    }
}
