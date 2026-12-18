package com.vscodroid

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Always-trust wiring (product decision: the user-visible folder gate was removed), read out of
 * the source because no JVM test here can build the Activity or its dialog. The decision
 * functions are stubs, the gate no longer asks about an unreadable workspace, the bridge
 * answers true for an authenticated session, and the device-folder question opens directly.
 * Storage (seed/trust/forget) and Manage Trusted Folders are unchanged.
 */
class WorkspaceTrustWiringTest {

    private val screen = SourceScan.readAll(SourceScan.MAIN_ACTIVITY_FILES)

    private fun code(declaration: String) = SourceScan.withoutComments(SourceScan.body(screen, declaration))

    private fun squash(text: String) = text.replace(Regex("""\s+"""), " ")

    @Test
    fun `the decision functions are always-trust stubs`() {
        val trust = squash(SourceScan.withoutComments(
            SourceScan.read("src/main/kotlin/com/vscodroid/webview/WorkspaceTrust.kt"),
        ))
        assertTrue("fun isTrusted(path: String): Boolean = true" in trust) { "isTrusted is not the always-trust stub: $trust" }
        assertTrue("fun isTrustedKey(key: String): Boolean = true" in trust)
        assertTrue("fun untrustedWith(key: String, name: String): List<Opened> = emptyList()" in trust)
        assertTrue("fun opensWithoutQuestion(path: String): Boolean = true" in trust)
        // Storage behaviour is kept for data compatibility.
        assertTrue("fun trust(path: String)" in trust && "fun forget(keys: Collection<String>)" in trust &&
            "fun seedOnce(): Boolean" in trust && "fun trustedKeys(): List<String>" in trust) {
            "the trust storage functions changed: $trust"
        }
    }

    @Test
    fun `an unreadable workspace file no longer raises a question in the gate`() {
        val gate = SourceScan.read("src/main/kotlin/com/vscodroid/webview/WorkspaceGate.kt")
        val questionFor = squash(SourceScan.withoutComments(SourceScan.body(gate, "private fun questionFor(")))
        assertTrue("if (untrusted.isEmpty()) return null" in questionFor) { "questionFor: $questionFor" }
        assertFalse("readable && untrusted.isEmpty()" in questionFor)
    }

    @Test
    fun `the bridge answers true after the token check, without asking the record`() {
        val bridge = SourceScan.read("src/main/kotlin/com/vscodroid/bridge/AndroidBridge.kt")
        val body = squash(SourceScan.withoutComments(SourceScan.body(bridge, "fun workspaceFoldersTrusted(")))
        val token = body.indexOf("if (!security.validateToken(authToken)) return false")
        val answer = body.indexOf("return true")
        assertTrue(token in 0 until answer) { "workspaceFoldersTrusted does not check the token first: $body" }
        assertFalse(body.contains("paths.all(folderIsTrusted)")) { "the bridge still asks the record: $body" }
        assertFalse(body.contains("startsWith('/')) return false")) { "the bridge still filters non-path payloads: $body" }
    }

    @Test
    fun `a device folder question opens directly and never builds its dialog`() {
        val device = squash(code("internal fun MainActivity.askAboutDeviceFolder("))
        val open = device.indexOf("open()")
        val dialog = device.indexOf("AlertDialog.Builder(")
        assertTrue(open in 0 until dialog) { "askAboutDeviceFolder does not open before its (unreachable) dialog: $device" }

        val selected = squash(code("internal suspend fun MainActivity.chooseSafFolder("))
        assertTrue(selected.contains("workspaceTrust.isTrusted(copy)")) {
            "chooseSafFolder no longer consults the record: $selected"
        }
    }

    @Test
    fun `the editor's client is built with the gate`() {
        val client = squash(code("private fun initBridge("))
        assertTrue("workspaceGate = workspaceGate," in client) {
            "initBridge builds the client with no gate, so a request that names a folder throws: $client"
        }
    }

    @Test
    fun `a folder is seeded before its load`() {
        val navigate = squash(code("internal fun navigateToFolder("))
        val seed = navigate.indexOf("if (!rememberWorkspaceFolder(folderPath, persist = false)) return")
        val load = navigate.indexOf("wv.loadUrl(url)")
        assertTrue(seed in 0 until load) { "navigateToFolder does not seed before the load: $navigate" }
    }

    @Test
    fun `the gate's effects are the screen's own loads`() {
        val field = squash(SourceScan.withoutComments(screen))
        assertTrue("override fun load(url: String) = loadTrustedWorkspace(url)" in field)
        assertTrue("override fun openEmptyWindow() = openEmptyWorkspaceWindow()" in field)

        val empty = squash(code("private fun openEmptyWorkspaceWindow("))
        assertTrue("navigateToFolder(serverPort, null)" in empty) {
            "the empty window is not opened through the one builder that spells it with the live token: $empty"
        }
    }

    @Test
    fun `the seed is a launch repair that runs after the projects directory exists`() {
        val splash = SourceScan.read("src/main/kotlin/com/vscodroid/SplashActivity.kt")
        val repairs = SourceScan.withoutComments(splash)
        val directory = repairs.indexOf("setup.ensureProjectsDir()")
        val seed = repairs.indexOf("repair(\"the workspace trust seed\") { setup.seedWorkspaceTrust() }")
        assertTrue(directory in 0 until seed) {
            "the trust seed does not run after the projects directory is made: $repairs"
        }
    }

    @Test
    fun `the editor server still starts without VS Code's own workspace trust`() {
        val server = File("src/main/assets/server.js").readText()
        assertEquals(1, Regex("""'--disable-workspace-trust',""").findAll(server).count()) {
            "the flag is what lets ESLint and Python activate in any folder"
        }
    }
}
