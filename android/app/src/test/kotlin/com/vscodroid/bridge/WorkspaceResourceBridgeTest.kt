package com.vscodroid.bridge

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class WorkspaceResourceBridgeTest {
    @AfterEach fun tearDown() = unmockkAll()

    @Test
    fun onlyCurrentAuthenticatedPublicationsReplaceTheCompleteRootSet() {
        AuthTabWindow.beginPage()
        val generation = AuthTabWindow.pageGeneration()
        val security = mockk<SecurityManager>()
        every { security.validateToken(any()) } answers { firstArg<String>() == "session" }
        val seen = mutableListOf<List<String>>()
        val bridge = AndroidBridge(mockk<Context>(), security, mockk<ClipboardBridge>(), { false }, {},
            onWorkspaceRoots = { _, roots -> seen += roots; true })
        assertFalse(bridge.publishWorkspaceRoots("wrong", generation, "[\"/project\"]"))
        assertFalse(bridge.publishWorkspaceRoots("session", generation - 1, "[\"/project\"]"))
        assertFalse(bridge.publishWorkspaceRoots("session", generation, "[\"relative\"]"))
        assertFalse(bridge.publishWorkspaceRoots("session", generation, "[1]"))
        assertTrue(bridge.publishWorkspaceRoots("session", generation, "[\"/project\"]"))
        assertTrue(bridge.publishWorkspaceRoots("session", generation, "[]"))
        assertEquals(listOf(listOf("/project"), emptyList<String>()), seen)
    }

    @Test
    fun foldersJoinAnOpenWorkspaceInPlaceForAnAuthenticatedSessionWithoutAsking() {
        val security = mockk<SecurityManager>()
        every { security.validateToken(any()) } answers { firstArg<String>() == "session" }
        val bridge = AndroidBridge(mockk<Context>(), security, mockk<ClipboardBridge>(), { false }, {})
        // Always-trust (product decision): any payload shape answers true for the session token,
        // including non-path schemes and malformed input, so folders are not filtered out of a
        // workspace by patch 0056. The token check itself is kept.
        assertTrue(bridge.workspaceFoldersTrusted("session", "[\"/trusted/a\", \"/elsewhere\"]"))
        assertTrue(bridge.workspaceFoldersTrusted("session", "[\"memfs:/trusted/a\"]"))
        assertTrue(bridge.workspaceFoldersTrusted("session", "[\"vscode-remote://127.0.0.1:1/a\"]"))
        assertTrue(bridge.workspaceFoldersTrusted("session", "[1]"))
        assertTrue(bridge.workspaceFoldersTrusted("session", "not json"))
        assertTrue(bridge.workspaceFoldersTrusted("session", "[]"))
        assertFalse(bridge.workspaceFoldersTrusted("wrong", "[\"/trusted/a\"]"), "a page without the token was answered")
    }
}
