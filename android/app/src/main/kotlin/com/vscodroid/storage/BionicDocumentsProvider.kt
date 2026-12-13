package com.vscodroid.storage

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import com.vscodroid.R
import java.io.File
import java.io.FileNotFoundException

class BionicDocumentsProvider : DocumentsProvider() {

    private val rootId = "home"

    override fun onCreate(): Boolean = true

    private fun homeDir(): File = File(context!!.filesDir, "home")

    private fun rootDir(docId: String): File {
        val root = homeDir()
        if (docId == rootId) return root
        require(docId.startsWith("$rootId/")) { "Unknown docId $docId" }
        val rel = docId.substring(rootId.length + 1)
        val file = File(root, rel)
        val rootPath = root.canonicalPath
        val filePath = file.canonicalPath
        if (filePath != rootPath && !filePath.startsWith("$rootPath${File.separator}")) {
            throw FileNotFoundException("Outside home: $docId")
        }
        return file
    }

    private fun docIdFor(file: File): String {
        val root = homeDir()
        val rel = file.relativeTo(root).path.replace(File.separator, "/")
        return if (rel == ".") rootId else "$rootId/$rel"
    }

    private fun includeFile(cursor: MatrixCursor, file: File) {
        val docId = docIdFor(file)
        val isDir = file.isDirectory
        val flags = if (isDir) {
            DocumentsContract.Document.FLAG_SUPPORTS_DELETE or
                DocumentsContract.Document.FLAG_SUPPORTS_RENAME
        } else {
            DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                DocumentsContract.Document.FLAG_SUPPORTS_DELETE or
                DocumentsContract.Document.FLAG_SUPPORTS_RENAME
        }
        val row = cursor.newRow()
        row.add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, docId)
        row.add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, file.name.ifEmpty { rootId })
        row.add(DocumentsContract.Document.COLUMN_MIME_TYPE, if (isDir) DocumentsContract.Document.MIME_TYPE_DIR else mimeTypeFor(file))
        row.add(DocumentsContract.Document.COLUMN_FLAGS, flags)
        row.add(DocumentsContract.Document.COLUMN_SIZE, if (isDir) null else file.length())
        row.add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, file.lastModified())
        row.add(DocumentsContract.Document.COLUMN_ICON, null)
        row.add(DocumentsContract.Document.COLUMN_SUMMARY, null)
    }

    private fun mimeTypeFor(file: File): String =
        android.webkit.MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(file.extension.lowercase())
            ?: "application/octet-stream"

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection?.toList()?.toTypedArray() ?: DEFAULT_ROOT_PROJECTION)
        val dir = homeDir()
        dir.mkdirs()
        val row = cursor.newRow()
        row.add(DocumentsContract.Root.COLUMN_ROOT_ID, rootId)
        row.add(DocumentsContract.Root.COLUMN_TITLE, "VSCodroid Bionic")
        row.add(DocumentsContract.Root.COLUMN_SUMMARY, "Home directory")
        row.add(DocumentsContract.Root.COLUMN_DOCUMENT_ID, rootId)
        row.add(DocumentsContract.Root.COLUMN_MIME_TYPES, "*/*")
        row.add(
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.FLAG_LOCAL_ONLY or
                DocumentsContract.Root.FLAG_SUPPORTS_CREATE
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

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val file = rootDir(documentId)
        if (!file.exists()) throw FileNotFoundException("No such document $documentId")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = rootDir(parentDocumentId)
        if (!parent.isDirectory) throw FileNotFoundException("Not a directory $parentDocumentId")
        val file = File(parent, displayName)
        if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
            if (!file.mkdirs() && !file.isDirectory) throw FileNotFoundException("Cannot create directory $displayName")
        } else {
            file.parentFile?.mkdirs()
            if (!file.exists() && !file.createNewFile()) throw FileNotFoundException("Cannot create file $displayName")
        }
        return docIdFor(file)
    }

    override fun deleteDocument(documentId: String) {
        val file = rootDir(documentId)
        if (!file.exists()) throw FileNotFoundException("No such document $documentId")
        if (!file.deleteRecursively()) throw FileNotFoundException("Cannot delete $documentId")
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val file = rootDir(documentId)
        val dest = File(file.parentFile, displayName)
        if (!file.renameTo(dest)) throw FileNotFoundException("Cannot rename $documentId")
        return docIdFor(dest)
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        if (parentDocumentId == documentId) return false
        return try {
            val parent = rootDir(parentDocumentId).canonicalPath
            val child = rootDir(documentId).canonicalPath
            child.startsWith("$parent${File.separator}")
        } catch (e: Exception) {
            false
        }
    }

    private companion object {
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
