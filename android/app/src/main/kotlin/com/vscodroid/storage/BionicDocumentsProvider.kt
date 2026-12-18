package com.vscodroid.storage

import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import android.system.Os
import com.vscodroid.R
import com.vscodroid.util.Environment
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.util.ArrayDeque

class BionicDocumentsProvider : DocumentsProvider() {

    private val rootId = "home"

    override fun onCreate(): Boolean = true

    private fun homeDir(): File = File(context!!.filesDir, "home")

    /**
     * Resolves a docId lexically: docId segments are normalized ('.' dropped,
     * '..' popping one segment) without resolving symlinks, and the result
     * must stay under home lexically. Symlinks below home (~/projects,
     * ~/storage/<...>) are then followed naturally by ordinary File operations,
     * in Termux parity, instead of being rejected for pointing outside home.
     */
    private fun rootDir(docId: String): File {
        val root = homeDir()
        if (docId == rootId) return root
        require(docId.startsWith("$rootId/")) { "Unknown docId $docId" }
        val rel = docId.substring(rootId.length + 1)
        val segments = mutableListOf<String>()
        for (segment in rel.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> {
                    if (segments.isEmpty()) throw FileNotFoundException("Outside home: $docId")
                    segments.removeAt(segments.lastIndex)
                }
                else -> segments.add(segment)
            }
        }
        if (segments.isEmpty()) return root
        return File(root, segments.joinToString(File.separator))
    }

    private fun docIdFor(file: File): String {
        val root = homeDir()
        val rel = file.relativeTo(root).path.replace(File.separator, "/")
        return if (rel == ".") rootId else "$rootId/$rel"
    }

    private fun mimeTypeFor(file: File): String =
        android.webkit.MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(file.extension.lowercase())
            ?: "application/octet-stream"

    private fun includeFile(cursor: MatrixCursor, file: File) {
        val docId = docIdFor(file)
        val isRoot = docId == rootId
        val isDir = file.isDirectory
        val mimeType = if (isDir) DocumentsContract.Document.MIME_TYPE_DIR else mimeTypeFor(file)
        var flags = 0
        if (file.canWrite()) {
            if (isDir) {
                flags = flags or DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
            } else {
                flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_WRITE
            }
        }
        if (!isDir && mimeType.startsWith("image/")) {
            flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL
        }
        if (!isRoot) {
            // The root itself gets neither: its parent (filesDir) being
            // writable must not turn "home" into a deletable/renameable doc.
            if (file.parentFile?.canWrite() == true) {
                flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_DELETE
            }
            flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_RENAME
        }
        val row = cursor.newRow()
        row.add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, docId)
        row.add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, file.name.ifEmpty { rootId })
        row.add(DocumentsContract.Document.COLUMN_MIME_TYPE, mimeType)
        row.add(DocumentsContract.Document.COLUMN_FLAGS, flags)
        row.add(DocumentsContract.Document.COLUMN_SIZE, if (isDir) null else file.length())
        row.add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, file.lastModified())
        row.add(DocumentsContract.Document.COLUMN_ICON, null)
        row.add(DocumentsContract.Document.COLUMN_SUMMARY, null)
    }

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection?.toList()?.toTypedArray() ?: DEFAULT_ROOT_PROJECTION)
        val dir = homeDir()
        dir.mkdirs()
        val row = cursor.newRow()
        row.add(DocumentsContract.Root.COLUMN_ROOT_ID, rootId)
        row.add(DocumentsContract.Root.COLUMN_TITLE, "Snow VS Code")
        row.add(DocumentsContract.Root.COLUMN_SUMMARY, "Home directory")
        row.add(DocumentsContract.Root.COLUMN_DOCUMENT_ID, rootId)
        row.add(DocumentsContract.Root.COLUMN_MIME_TYPES, "*/*")
        row.add(
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.FLAG_LOCAL_ONLY or
                DocumentsContract.Root.FLAG_SUPPORTS_CREATE or
                DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD or
                DocumentsContract.Root.FLAG_SUPPORTS_SEARCH
        )
        row.add(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES, dir.freeSpace)
        row.add(DocumentsContract.Root.COLUMN_ICON, R.mipmap.ic_launcher)
        return cursor
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection?.toList()?.toTypedArray() ?: DEFAULT_DOCUMENT_PROJECTION)
        val file = rootDir(documentId)
        if (!file.exists()) throw FileNotFoundException("No such document $documentId")
        includeFile(cursor, file)
        return cursor
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val cursor = MatrixCursor(projection?.toList()?.toTypedArray() ?: DEFAULT_DOCUMENT_PROJECTION)
        val parent = rootDir(parentDocumentId)
        if (!parent.isDirectory) throw FileNotFoundException("Not a directory $parentDocumentId")
        parent.listFiles()?.forEach { includeFile(cursor, it) }
        return cursor
    }

    override fun querySearchDocuments(
        rootId: String,
        query: String,
        projection: Array<out String>?
    ): Cursor {
        val cursor = MatrixCursor(projection?.toList()?.toTypedArray() ?: DEFAULT_DOCUMENT_PROJECTION)
        val home = homeDir()
        val start = rootDir(rootId)
        if (!start.isDirectory) return cursor

        val homeCanonical = try {
            home.canonicalPath
        } catch (e: Exception) {
            home.absolutePath
        }
        // Outside-home subtrees search may still walk: the direct target of
        // the home/projects symlink, and the projects dir the app resolves
        // the same way FirstRunShellConfig links it (Environment).
        val allowedExternalRoots = mutableListOf<String>()
        try {
            val projectsLink = File(home, "projects")
            if (Files.isSymbolicLink(projectsLink.toPath())) {
                allowedExternalRoots.add(projectsLink.canonicalPath)
            }
        } catch (e: Exception) {
            // No readable projects link: only the home subtree is walked.
        }
        try {
            val ctx = context
            if (ctx != null) {
                allowedExternalRoots.add(File(Environment.getProjectsDir(ctx)).canonicalPath)
            }
        } catch (e: Exception) {
            // The generic symlink allowance above still applies.
        }

        fun isAllowed(canonicalPath: String): Boolean {
            if (canonicalPath == homeCanonical ||
                canonicalPath.startsWith("$homeCanonical${File.separator}")
            ) return true
            return allowedExternalRoots.any { allowed ->
                canonicalPath == allowed ||
                    canonicalPath.startsWith("$allowed${File.separator}")
            }
        }

        val visited = mutableSetOf<String>()
        try {
            visited.add(start.canonicalPath)
        } catch (e: Exception) {
            // Still searched below; the visited set only guards loops.
        }
        val queue = ArrayDeque<File>()
        queue.add(start)
        var results = 0
        while (!queue.isEmpty() && results < MAX_SEARCH_RESULTS) {
            val dir = queue.removeFirst()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (results >= MAX_SEARCH_RESULTS) break
                if (child.name.contains(query, ignoreCase = true)) {
                    includeFile(cursor, child)
                    results++
                }
                if (child.isDirectory) {
                    val canonical = try {
                        child.canonicalPath
                    } catch (e: Exception) {
                        continue
                    }
                    if (canonical in visited) continue
                    if (!isAllowed(canonical)) continue
                    visited.add(canonical)
                    queue.add(child)
                }
            }
        }
        return cursor
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val file = rootDir(documentId)
        if (!file.exists()) throw FileNotFoundException("No such document $documentId")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun openDocumentThumbnail(
        documentId: String,
        size: Point,
        signal: CancellationSignal?
    ): AssetFileDescriptor {
        val file = rootDir(documentId)
        if (!file.exists() || file.isDirectory) {
            throw FileNotFoundException("No such document $documentId")
        }
        return AssetFileDescriptor(
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY),
            0,
            file.length()
        )
    }

    override fun getDocumentType(documentId: String): String {
        val file = rootDir(documentId)
        return if (file.isDirectory) {
            DocumentsContract.Document.MIME_TYPE_DIR
        } else {
            mimeTypeFor(file)
        }
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = rootDir(parentDocumentId)
        if (!parent.isDirectory) throw FileNotFoundException("Not a directory $parentDocumentId")
        var attempt = 1
        while (true) {
            val name = if (attempt == 1) displayName else "$displayName ($attempt)"
            val candidate = File(parent, name)
            if (!candidate.exists()) {
                val created = if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                    candidate.mkdir()
                } else {
                    candidate.createNewFile()
                }
                if (created) return docIdFor(candidate)
                if (!candidate.exists()) {
                    throw FileNotFoundException("Cannot create $displayName")
                }
            }
            attempt++
        }
    }

    override fun deleteDocument(documentId: String) {
        if (documentId == rootId) throw IllegalArgumentException("Cannot delete the home root")
        val file = rootDir(documentId)
        if (!file.exists()) throw FileNotFoundException("No such document $documentId")
        if (!file.deleteRecursively()) throw FileNotFoundException("Cannot delete $documentId")
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        if (documentId == rootId) throw IllegalArgumentException("Cannot rename the home root")
        val file = rootDir(documentId)
        val dest = File(file.parentFile, displayName)
        if (!file.renameTo(dest)) throw FileNotFoundException("Cannot rename $documentId")
        return docIdFor(dest)
    }

    override fun moveDocument(
        sourceDocumentId: String,
        sourceParentDocumentId: String,
        targetParentDocumentId: String
    ): String {
        if (sourceDocumentId == rootId) throw IllegalArgumentException("Cannot move the home root")
        val source = rootDir(sourceDocumentId)
        if (!source.exists()) throw FileNotFoundException("No such document $sourceDocumentId")
        val targetParent = rootDir(targetParentDocumentId)
        if (!targetParent.isDirectory) {
            throw FileNotFoundException("Not a directory $targetParentDocumentId")
        }
        val dest = dedupedTarget(targetParent, source.name)
        if (dest.absolutePath == source.absolutePath) return docIdFor(source)
        if (source.renameTo(dest)) return docIdFor(dest)
        // Cross-filesystem (e.g. internal home <-> shared projects): copy,
        // then delete the source, removing the partial copy on failure.
        try {
            copyRecursively(source, dest)
        } catch (e: Exception) {
            dest.deleteRecursively()
            if (e is FileNotFoundException) throw e
            throw FileNotFoundException("Cannot move $sourceDocumentId: ${e.message}")
        }
        if (!source.deleteRecursively()) {
            dest.deleteRecursively()
            throw FileNotFoundException("Cannot move $sourceDocumentId")
        }
        return docIdFor(dest)
    }

    override fun copyDocument(sourceDocumentId: String, targetParentDocumentId: String): String {
        if (sourceDocumentId == rootId) throw IllegalArgumentException("Cannot copy the home root")
        val source = rootDir(sourceDocumentId)
        if (!source.exists()) throw FileNotFoundException("No such document $sourceDocumentId")
        val targetParent = rootDir(targetParentDocumentId)
        if (!targetParent.isDirectory) {
            throw FileNotFoundException("Not a directory $targetParentDocumentId")
        }
        val dest = dedupedTarget(targetParent, source.name)
        copyRecursively(source, dest)
        return docIdFor(dest)
    }

    private fun dedupedTarget(parent: File, name: String): File {
        val first = File(parent, name)
        if (!first.exists()) return first
        var attempt = 2
        while (true) {
            val candidate = File(parent, "$name ($attempt)")
            if (!candidate.exists()) return candidate
            attempt++
        }
    }

    private fun copyRecursively(source: File, dest: File) {
        try {
            if (Files.isSymbolicLink(source.toPath())) {
                Os.symlink(Files.readSymbolicLink(source.toPath()).toString(), dest.absolutePath)
                return
            }
        } catch (e: Exception) {
            // Fall through and copy the link target's contents instead.
        }
        if (source.isDirectory) {
            if (!dest.mkdir() && !dest.isDirectory) {
                throw FileNotFoundException("Cannot create directory ${dest.name}")
            }
            val children = source.listFiles()
                ?: throw FileNotFoundException("Cannot list ${source.name}")
            for (child in children) {
                copyRecursively(child, File(dest, child.name))
            }
        } else {
            source.copyTo(dest)
        }
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        if (parentDocumentId == documentId) return false
        return try {
            // Lexical comparison on the symlink-unresolved paths rootDir
            // returns, so home/projects/... counts as inside home and
            // inside home/projects even though it resolves outside home.
            val parentPath = rootDir(parentDocumentId).absolutePath
            val childPath = rootDir(documentId).absolutePath
            childPath.startsWith("$parentPath${File.separator}")
        } catch (e: Exception) {
            false
        }
    }

    private companion object {
        const val MAX_SEARCH_RESULTS = 50

        val DEFAULT_ROOT_PROJECTION = arrayOf(
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_SUMMARY,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_MIME_TYPES,
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.COLUMN_AVAILABLE_BYTES,
            DocumentsContract.Root.COLUMN_ICON,
        )
        val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_FLAGS,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_ICON,
            DocumentsContract.Document.COLUMN_SUMMARY,
        )
    }
}
