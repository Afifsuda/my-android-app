package com.afif.nativeshader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

object SafSyncHelper {
    private fun findChild(context: Context, treeUri: Uri, parentUri: Uri, name: String): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getDocumentId(parentUri)
        )
        context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            ),
            null,
            null,
            null
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == name) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0))
                }
            }
        }
        return null
    }

    fun deletePath(context: Context, treeUriStr: String, relPath: String): Boolean {
        val clean = relPath.trim().trim('/')
        if (treeUriStr.isEmpty() || clean.isEmpty()) return false
        return try {
            val treeUri = Uri.parse(treeUriStr)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            var parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val parts = clean.split('/').filter { it.isNotBlank() }
            if (parts.isEmpty()) return false
            for (i in 0 until parts.size - 1) {
                parentUri = findChild(context, treeUri, parentUri, parts[i]) ?: return false
            }
            val targetUri = findChild(context, treeUri, parentUri, parts.last()) ?: return false
            DocumentsContract.deleteDocument(context.contentResolver, targetUri)
        } catch (_: Exception) {
            false
        }
    }

    fun createFolder(context: Context, treeUriStr: String, relPath: String): Boolean {
        val clean = relPath.trim().trim('/')
        if (treeUriStr.isEmpty() || clean.isEmpty()) return false
        return try {
            val treeUri = Uri.parse(treeUriStr)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            var parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val parts = clean.split('/').filter { it.isNotBlank() }
            for (seg in parts) {
                val existing = findChild(context, treeUri, parentUri, seg)
                parentUri = existing ?: DocumentsContract.createDocument(
                    context.contentResolver,
                    parentUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    seg
                ) ?: return false
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
