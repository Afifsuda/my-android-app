package com.afif.nativeide

import android.Manifest
import android.app.Dialog
import android.location.LocationManager
import android.widget.Button
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MarkerOptions
import java.io.File
import android.app.Activity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.WindowInsetsController
import android.speech.tts.TextToSpeech
import android.provider.Settings
import android.os.BatteryManager
import android.net.NetworkCapabilities
import android.net.ConnectivityManager
import android.media.ToneGenerator
import android.media.AudioManager
import android.hardware.camera2.CameraManager
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.content.IntentFilter
import android.app.NotificationManager
import android.app.NotificationChannel
import android.webkit.WebChromeClient
import android.webkit.JavascriptInterface
import android.os.Vibrator
import android.os.VibrationEffect
import android.os.Build
import android.webkit.WebViewClient
import android.webkit.WebView
import android.provider.DocumentsContract
import android.os.Environment
import android.app.DownloadManager
import android.text.style.ForegroundColorSpan
import android.text.Spannable
import java.net.URLEncoder
import java.net.URL
import java.net.HttpURLConnection
import android.util.Base64
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.EditorInfo
import android.text.TextUtils
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.graphics.PorterDuff
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TemplateDef(
    val id: String,
    val title: String,
    val badge: String,
    val branch: String,
    val defaultAppName: String,
    val defaultPkg: String,
    val defaultLoc: String,
    val accentHex: String
)


// --- SafManager.kt (ekstensi MainActivity) ---


internal fun MainActivity.releaseFolderForTemplate(tplId: String): String {
    return when (tplId) {
        "kotlin" -> "Kotlin"
        "flutter" -> "Flutter"
        "rust" -> "Rust"
        "web", "webviewide" -> "Web"
        "kotlinrustide" -> "NativeIDE"
        else -> "Web"
    }
}

internal fun MainActivity.downloadApkToFolder(apkUrl: String, subFolder: String, fileName: String) {
    try {
        val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse(apkUrl)).apply {
            setTitle(fileName)
            setDescription("Mengunduh APK ke Download/$subFolder/")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$subFolder/$fileName")
            setMimeType("application/vnd.android.package-archive")
        }
        dm.enqueue(req)
        Toast.makeText(this, "Mengunduh ke Download/$subFolder/$fileName", Toast.LENGTH_LONG).show()
    } catch (_: Exception) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)))
        } catch (_: Exception) {
            Toast.makeText(this, apkUrl, Toast.LENGTH_SHORT).show()
        }
    }
}

internal fun MainActivity.shouldSkipSafPath(relPath: String): Boolean {
    val parts = relPath.split('/')
    for (p in parts) {
        if (p == ".git" || p == "build" || p == "target" || p == ".gradle" || p == "node_modules") return true
    }
    val lower = relPath.lowercase()
    val binExts = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".ttf", ".otf", ".so", ".apk", ".jar", ".zip", ".ico", ".pdf", ".class", ".dex")
    return binExts.any { lower.endsWith(it) }
}

internal fun MainActivity.syncFromSafBlocking(treeUriStr: String, showToast: Boolean = false): Int {
    if (treeUriStr.isEmpty() || isSyncingFromSaf) return 0
    isSyncingFromSaf = true
    var changedCount = 0
    val changedPaths = mutableListOf<String>()
    val deletedPaths = mutableListOf<String>()
    val seenInSaf = mutableSetOf<String>()
    val seenBinaryInSaf = mutableSetOf<String>()
    val discoveredFolders = mutableSetOf<String>()
    var rootQueried = false
    try {
        val treeUri = Uri.parse(treeUriStr)
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        val existingSet = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }.toSet()

        fun walk(parentUri: Uri, prefix: String) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getDocumentId(parentUri)
            )
            contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                ),
                null, null, null
            )?.use { c ->
                if (prefix.isEmpty()) rootQueried = true
                while (c.moveToNext()) {
                    val childId = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""
                    val size = if (c.isNull(3)) -1L else c.getLong(3)
                    val relPath = if (prefix.isEmpty()) name else "$prefix/$name"
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    if (shouldSkipSafPath(relPath)) {
                        val lower = relPath.lowercase()
                        val isWebAsset = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".ico", ".ttf", ".otf", ".woff", ".woff2", ".wasm", ".mp3", ".wav", ".ogg").any { lower.endsWith(it) }
                        val inIgnoredDir = relPath.split('/').any { it == ".git" || it == "build" || it == "target" || it == ".gradle" || it == "node_modules" }
                        if (isWebAsset && !inIgnoredDir && size in 0..(10L * 1024L * 1024L)) {
                            seenBinaryInSaf.add(relPath)
                            try {
                                val dest = File(webStaticDir(), relPath)
                                dest.parentFile?.mkdirs()
                                if (!dest.exists() || dest.length() != size) {
                                    contentResolver.openInputStream(childUri)?.use { input ->
                                        dest.outputStream().use { out -> input.copyTo(out) }
                                    }
                                }
                            } catch (_: Exception) {}
                        }
                        continue
                    }
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        discoveredFolders.add(relPath)
                        walk(childUri, relPath)
                    } else {
                        seenInSaf.add(relPath)
                        if (size > 2L * 1024L * 1024L) continue
                        val text = try {
                            contentResolver.openInputStream(childUri)?.use { input ->
                                val bytes = input.readBytes()
                                if (bytes.size > 2 * 1024 * 1024) return@use null
                                String(bytes, Charsets.UTF_8)
                            }
                        } catch (_: Exception) {
                            null
                        } ?: continue
                        val current = if (existingSet.contains(relPath)) NativeCore.nativeReadFile(relPath) else null
                        if (current == null || current != text) {
                            NativeCore.nativeWriteFile(relPath, text)
                            val parts = relPath.split('/')
                            if (parts.size > 1) {
                                var acc = ""
                                for (i in 0 until parts.size - 1) {
                                    acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
                                    discoveredFolders.add(acc)
                                }
                            }
                            changedPaths.add(relPath)
                            changedCount++
                        }
                    }
                }
            }
        }

        walk(rootUri, "")

        if (rootQueried) {
            try {
                val sDir = webStaticDir()
                sDir.walkBottomUp().forEach { f ->
                    if (f.isFile) {
                        val rel = f.relativeTo(sDir).path.replace('\\', '/')
                        if (!seenBinaryInSaf.contains(rel)) {
                            f.delete()
                        }
                    } else if (f != sDir && f.listFiles()?.isEmpty() == true) {
                        f.delete()
                    }
                }
            } catch (_: Exception) {}
            if (seenInSaf.isNotEmpty()) {
                for (fp in existingSet) {
                    if (!shouldSkipSafPath(fp) && !seenInSaf.contains(fp)) {
                        if (NativeCore.nativeDeleteFile(fp)) {
                            deletedPaths.add(fp)
                            changedCount++
                        }
                    }
                }
            }
        }

        if (changedCount > 0) {
            persistAllFilesToSavedProject()
            if (activeTemplateId == "web") {
                try { NativeCore.nativeTriggerReload() } catch (_: Throwable) {}
            }
            val delCount = deletedPaths.size
            uiHandler.post {
                try {
                    for (dp in deletedPaths) {
                        dirtyPaths.remove(dp)
                        openTabs.remove(dp)
                    }
                    projectFolders.clear()
                    projectFolders.addAll(discoveredFolders)
                    val remaining = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                    for (rp in remaining) {
                        val parts = rp.split('/')
                        if (parts.size > 1) {
                            var acc = ""
                            for (i in 0 until parts.size - 1) {
                                acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
                                projectFolders.add(acc)
                            }
                        }
                    }
                    if (deletedPaths.contains(activePath)) {
                        val fallback = remaining.firstOrNull()
                        if (fallback != null) {
                            openFile(fallback)
                        } else {
                            activePath = ""
                            if (this::codeEditor.isInitialized) {
                                suppressWatcher = true
                                codeEditor.setText("")
                                suppressWatcher = false
                                updateLineNumbers()
                            }
                        }
                    } else if (activePath.isNotEmpty() && changedPaths.contains(activePath) && this::codeEditor.isInitialized) {
                        val updated = NativeCore.nativeReadFile(activePath)
                        val sel = codeEditor.selectionStart.coerceIn(0, updated.length)
                        suppressWatcher = true
                        codeEditor.setText(updated)
                        codeEditor.setSelection(sel)
                        suppressWatcher = false
                        updateLineNumbers()
                        scheduleSyntaxHighlight()
                    }
                    renderFileTree()
                    renderTabs()
                    val msg = if (delCount > 0) {
                        "Sync folder HP: $changedCount berubah ($delCount dihapus)"
                    } else {
                        "Sync folder HP: $changedCount file diperbarui"
                    }
                    Toast.makeText(this@syncFromSafBlocking, msg, Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                }
            }
        } else if (showToast) {
            uiHandler.post {
                Toast.makeText(this@syncFromSafBlocking, "Folder HP sudah sinkron (tidak ada perubahan luar)", Toast.LENGTH_SHORT).show()
            }
        }
    } catch (e: Exception) {
        if (showToast) {
            uiHandler.post {
                Toast.makeText(this@syncFromSafBlocking, "Gagal sync SAF: " + (e.message ?: "error"), Toast.LENGTH_SHORT).show()
            }
        }
    } finally {
        isSyncingFromSaf = false
    }
    return changedCount
}

internal fun MainActivity.syncFromSafAsync(showToast: Boolean = false, onDone: ((Int) -> Unit)? = null) {
    val uri = activeTreeUriStr
    if (uri.isEmpty()) {
        onDone?.invoke(0)
        return
    }
    Thread {
        val n = syncFromSafBlocking(uri, showToast)
        if (onDone != null) {
            uiHandler.post { onDone(n) }
        }
    }.start()
}

internal fun MainActivity.createSafFileExact(parentUri: Uri, fileName: String): Uri? {
    // Wajib "application/octet-stream" agar Android SAF tidak menambahkan ekstensi ".txt"
    val created = DocumentsContract.createDocument(
        contentResolver, parentUri, "application/octet-stream", fileName
    ) ?: return null
    return try {
        var actualName: String? = null
        contentResolver.query(
            created,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { c ->
            if (c.moveToFirst()) actualName = c.getString(0)
        }
        if (actualName != null && actualName != fileName) {
            DocumentsContract.renameDocument(contentResolver, created, fileName) ?: created
        } else {
            created
        }
    } catch (_: Exception) {
        created
    }
}

internal fun MainActivity.syncAllFilesToSaf(treeUriStr: String) {
    if (treeUriStr.isEmpty()) return
    val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
    if (files.isEmpty()) return
    val snapshot = files.map { it to NativeCore.nativeReadFile(it) }
    Thread {
        var synced = 0
        try {
            val treeUri = Uri.parse(treeUriStr)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)

            fun findChild(parentUri: Uri, name: String): Uri? {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri,
                    DocumentsContract.getDocumentId(parentUri)
                )
                contentResolver.query(
                    childrenUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        if (c.getString(1) == name) {
                            return DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0))
                        }
                    }
                }
                return null
            }

            for ((relPath, content) in snapshot) {
                val parts = relPath.split('/').filter { it.isNotBlank() }
                if (parts.isEmpty()) continue
                var parentUri = rootDocUri
                var ok = true
                for (i in 0 until parts.size - 1) {
                    val dirName = parts[i]
                    val existingDir = findChild(parentUri, dirName)
                    parentUri = existingDir ?: DocumentsContract.createDocument(
                        contentResolver, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, dirName
                    ) ?: run { ok = false; break; parentUri }
                    if (!ok) break
                }
                if (!ok) continue
                val fileName = parts.last()
                val existingFile = findChild(parentUri, fileName)
                val targetUri = existingFile ?: createSafFileExact(parentUri, fileName) ?: continue
                contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
                synced++
            }
        } catch (_: Exception) {}
        val done = synced
        uiHandler.post {
            if (done > 0) {
                Toast.makeText(this, "✓ $done file tersimpan ke folder pilihan", Toast.LENGTH_SHORT).show()
            }
        }
    }.start()
}

internal fun MainActivity.syncSingleFileToSaf(relPath: String, content: String) {
    val treeUriStr = activeTreeUriStr
    if (treeUriStr.isEmpty()) return
    Thread {
        try {
            val treeUri = Uri.parse(treeUriStr)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            var parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val parts = relPath.split('/').filter { it.isNotBlank() }
            if (parts.isEmpty()) return@Thread

            fun findChild(parentUri: Uri, name: String): Pair<Uri, String>? {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri,
                    DocumentsContract.getDocumentId(parentUri)
                )
                contentResolver.query(
                    childrenUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        if (c.getString(1) == name) {
                            return Pair(DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0)), c.getString(2))
                        }
                    }
                }
                return null
            }

            for (i in 0 until parts.size - 1) {
                val dirName = parts[i]
                val found = findChild(parentDocUri, dirName)
                parentDocUri = if (found != null) {
                    found.first
                } else {
                    DocumentsContract.createDocument(contentResolver, parentDocUri, DocumentsContract.Document.MIME_TYPE_DIR, dirName) ?: return@Thread
                }
            }
            val fileName = parts.last()
            val existing = findChild(parentDocUri, fileName)
            val targetUri = existing?.first ?: createSafFileExact(parentDocUri, fileName) ?: return@Thread
            contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            }
        } catch (_: Exception) {}
    }.start()
}

internal fun MainActivity.deletePathFromSaf(relPath: String) {
    val treeUriStr = activeTreeUriStr
    if (treeUriStr.isEmpty()) return
    Thread {
        SafSyncHelper.deletePath(this@deletePathFromSaf, treeUriStr, relPath)
    }.start()
}
