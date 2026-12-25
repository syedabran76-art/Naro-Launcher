package com.narostudios.launcher.core

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import com.narostudios.launcher.R
import java.io.File
import java.io.FileNotFoundException

/**
 * Exposes NARO Launcher's main game directory (`NaroLauncher` or app-scoped `game`)
 * through Android's Storage Access Framework so "Open main directory" works in the system
 * Files app without root, matching Zalith Launcher and PojavLauncher.
 */
class NaroDocumentsProvider : DocumentsProvider() {

    private val rootDir: File
        get() = LauncherPaths(requireContext()).gameRoot

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        val row = result.newRow()
        val root = rootDir
        row.add(DocumentsContract.Root.COLUMN_ROOT_ID, ROOT_ID)
        row.add(
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.FLAG_SUPPORTS_CREATE or
                DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD or
                DocumentsContract.Root.FLAG_LOCAL_ONLY,
        )
        row.add(DocumentsContract.Root.COLUMN_TITLE, "NARO Launcher")
        row.add(DocumentsContract.Root.COLUMN_SUMMARY, root.absolutePath)
        row.add(DocumentsContract.Root.COLUMN_DOCUMENT_ID, ROOT_DOC_ID)
        row.add(DocumentsContract.Root.COLUMN_MIME_TYPES, "*/*")
        row.add(DocumentsContract.Root.COLUMN_ICON, R.mipmap.ic_launcher)
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        includeFile(result, documentId, getFileForDocId(documentId))
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val parent = getFileForDocId(parentDocumentId)
        parent.listFiles()
            ?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            ?.forEach { child ->
                includeFile(result, getDocIdForFile(child), child)
            }
        return result
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?,
    ): ParcelFileDescriptor {
        val file = getFileForDocId(documentId)
        val accessMode = ParcelFileDescriptor.parseMode(mode)
        return ParcelFileDescriptor.open(file, accessMode)
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = getFileForDocId(parentDocumentId)
        val target = File(parent, displayName)
        val ok = if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
            target.mkdirs() || target.isDirectory
        } else {
            target.createNewFile()
        }
        if (!ok) throw FileNotFoundException("Failed to create $target")
        return getDocIdForFile(target)
    }

    override fun deleteDocument(documentId: String) {
        val file = getFileForDocId(documentId)
        if (!file.deleteRecursively()) {
            throw FileNotFoundException("Failed to delete $file")
        }
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val parent = getFileForDocId(parentDocumentId).canonicalFile
        val doc = getFileForDocId(documentId).canonicalFile
        return doc.path.startsWith(parent.path)
    }

    private fun includeFile(result: MatrixCursor, docId: String, file: File) {
        val row = result.newRow()
        var flags = 0
        if (file.isDirectory) {
            if (file.canWrite()) flags = flags or DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
        } else if (file.canWrite()) {
            flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_WRITE
        }
        if (file.parentFile?.canWrite() == true && docId != ROOT_DOC_ID) {
            flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_DELETE
        }
        row.add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, docId)
        row.add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, if (docId == ROOT_DOC_ID) "NARO Launcher" else file.name)
        row.add(DocumentsContract.Document.COLUMN_SIZE, if (file.isDirectory) 0L else file.length())
        row.add(DocumentsContract.Document.COLUMN_MIME_TYPE, mimeTypeFor(file))
        row.add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, file.lastModified())
        row.add(DocumentsContract.Document.COLUMN_FLAGS, flags)
    }

    private fun getFileForDocId(docId: String): File {
        val base = rootDir.canonicalFile
        if (docId == ROOT_DOC_ID) return base
        val rel = docId.removePrefix("$ROOT_DOC_ID/").trimStart('/')
        val resolved = File(base, rel).canonicalFile
        if (resolved.path != base.path && !resolved.path.startsWith(base.path + File.separator)) {
            throw FileNotFoundException("Outside root: $docId")
        }
        return resolved
    }

    private fun getDocIdForFile(file: File): String {
        val base = rootDir.canonicalFile
        val canon = file.canonicalFile
        if (canon == base) return ROOT_DOC_ID
        val rel = canon.relativeTo(base).path
        return "$ROOT_DOC_ID/$rel"
    }

    private fun mimeTypeFor(file: File): String {
        if (file.isDirectory) return DocumentsContract.Document.MIME_TYPE_DIR
        val ext = file.extension.lowercase()
        if (ext.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    companion object {
        const val ROOT_ID = "naro_root"
        const val ROOT_DOC_ID = "root"

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_SUMMARY,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_MIME_TYPES,
            DocumentsContract.Root.COLUMN_ICON,
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS,
            DocumentsContract.Document.COLUMN_SIZE,
        )

        fun openMainDirectoryIntent(context: Context): Intent {
            val authority = "${context.packageName}.documents"
            val uri: Uri = DocumentsContract.buildRootUri(authority, ROOT_ID)
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, DocumentsContract.Root.MIME_TYPE_ITEM)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }
}
