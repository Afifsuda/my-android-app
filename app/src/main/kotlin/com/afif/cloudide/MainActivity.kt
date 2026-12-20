package com.afif.cloudide

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.app.DownloadManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.DocumentsContract
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONObject

class MainActivity : Activity() {
    companion object {
        const val REQ_PICK_FOLDER = 1001
        const val PREFS_NAME = "cloudide_prefs"
        const val KEY_TREE_URI = "tree_uri"
        val SKIP_DIRS = setOf(".git", "build", "node_modules", "target", ".dart_tool", ".gradle", "__pycache__", ".idea")
        val BINARY_EXTS = setOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".ico", ".apk", ".aab", ".zip", ".jar", ".so", ".keystore", ".dex")
    }

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#22272E"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            addJavascriptInterface(AndroidBridge(this@MainActivity), "AndroidBridge")
            loadUrl("file:///android_asset/www/index.html")
        }

        setContentView(webView)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_FOLDER) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                try {
                    contentResolver.takePersistableUriPermission(uri, flags)
                } catch (_: SecurityException) {
                    // Tetap lanjut jika provider tidak mengizinkan persist
                }
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_TREE_URI, uri.toString())
                    .apply()
                val name = extractFolderName(uri)
                val payload = JSONObject()
                    .put("uri", uri.toString())
                    .put("name", name)
                    .toString()
                webView.post {
                    webView.evaluateJavascript("window.__onAndroidFolderPicked && window.__onAndroidFolderPicked($payload);", null)
                }
            } else {
                webView.post {
                    webView.evaluateJavascript("window.__onAndroidFolderPicked && window.__onAndroidFolderPicked(null);", null)
                }
            }
        }
    }

    fun extractFolderName(treeUri: Uri): String {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val afterColon = docId.substringAfter(':', docId)
            val last = afterColon.trimEnd('/').substringAfterLast('/', afterColon)
            if (last.isNotBlank()) last else "Folder"
        } catch (_: Exception) {
            "Folder"
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (this::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }
}

class AndroidBridge(private val activity: MainActivity) {
    @Volatile
    private var lastError: String = ""

    @JavascriptInterface
    fun getLastError(): String = lastError

    @JavascriptInterface
    fun toast(message: String) {
        activity.runOnUiThread {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun vibrate(ms: Long) {
        val vibrator = activity.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        val duration = ms.coerceIn(10L, 1000L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(duration)
        }
    }

    @JavascriptInterface
    fun getDeviceInfo(): String {
        val pkg = activity.packageManager.getPackageInfo(activity.packageName, 0)
        return JSONObject()
            .put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL)
            .put("sdkInt", Build.VERSION.SDK_INT)
            .put("appVersion", pkg.versionName ?: "1.0")
            .toString(2)
    }

    @JavascriptInterface
    fun copyText(text: String) {
        activity.runOnUiThread {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runOnUiThread
            cm.setPrimaryClip(ClipData.newPlainText("CloudIDE", text))
        }
    }


    @JavascriptInterface
    fun downloadApkToFolder(url: String, subFolder: String, fileName: String): Boolean {
        return try {
            val allowedFolders = setOf("Kotlin", "Flutter", "Rust", "Web")
            val safeFolder = if (subFolder in allowedFolders) subFolder else "Web"
            val cleanName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").let {
                if (it.lowercase().endsWith(".apk")) it else "$it.apk"
            }
            val dm = activity.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return false
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(cleanName)
                setDescription("Menyimpan ke Download/$safeFolder/$cleanName")
                setMimeType("application/vnd.android.package-archive")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$safeFolder/$cleanName")
            }
            dm.enqueue(request)
            toast("Mengunduh ke Download/$safeFolder/$cleanName")
            true
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message ?: "download error"}"
            toast("Gagal unduh APK: ${e.message ?: "error"}")
            false
        }
    }

    @JavascriptInterface
    fun openUrl(url: String) {
        activity.runOnUiThread {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            activity.startActivity(intent)
        }
    }

    @JavascriptInterface
    fun pickFolder() {
        activity.runOnUiThread {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                )
            }
            @Suppress("DEPRECATION")
            activity.startActivityForResult(intent, MainActivity.REQ_PICK_FOLDER)
        }
    }

    @JavascriptInterface
    fun getSavedFolderInfo(): String {
        val raw = activity.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(MainActivity.KEY_TREE_URI, null) ?: return ""
        return try {
            val uri = Uri.parse(raw)
            JSONObject()
                .put("uri", raw)
                .put("name", activity.extractFolderName(uri))
                .toString()
        } catch (_: Exception) {
            ""
        }
    }

    @JavascriptInterface
    fun hasFolderPermission(): Boolean {
        val raw = activity.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(MainActivity.KEY_TREE_URI, null) ?: return false
        return try {
            val uri = Uri.parse(raw)
            activity.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }
        } catch (_: Exception) {
            false
        }
    }

    private fun getSavedTreeUri(): Uri? {
        val raw = activity.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(MainActivity.KEY_TREE_URI, null) ?: return null
        return try { Uri.parse(raw) } catch (_: Exception) { null }
    }

    private fun findChild(treeUri: Uri, parentDocId: String, targetName: String): Pair<String, String>? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        activity.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val mime = cursor.getString(2) ?: ""
                if (name == targetName) return Pair(id, mime)
            }
        }
        return null
    }

    private fun getDisplayName(docUri: Uri): String? {
        return try {
            activity.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureExactFileName(docUri: Uri, desiredName: String): Uri {
        val currentName = getDisplayName(docUri)
        if (currentName == null || currentName == desiredName) return docUri
        return try {
            DocumentsContract.renameDocument(activity.contentResolver, docUri, desiredName) ?: docUri
        } catch (_: Exception) {
            docUri
        }
    }

    private fun writeUtf8(fileUri: Uri, content: String): Boolean {
        val bytes = content.toByteArray(Charsets.UTF_8)
        for (mode in arrayOf("wt", "rwt", "w")) {
            try {
                activity.contentResolver.openOutputStream(fileUri, mode)?.use { out ->
                    out.write(bytes)
                    out.flush()
                    return true
                }
            } catch (_: Exception) {
                // Coba mode berikutnya
            }
        }
        return false
    }

    @JavascriptInterface
    fun writeFile(relPath: String, content: String): Boolean {
        lastError = ""
        val treeUri = getSavedTreeUri() ?: run {
            lastError = "Folder belum dipilih."
            return false
        }
        return try {
            val parts = relPath.split('/').filter { it.isNotBlank() }
            if (parts.isEmpty()) return false
            val fileName = parts.last()
            val dirs = parts.dropLast(1)

            var currentDocId = DocumentsContract.getTreeDocumentId(treeUri)
            for (dir in dirs) {
                val existing = findChild(treeUri, currentDocId, dir)
                if (existing != null && existing.second == DocumentsContract.Document.MIME_TYPE_DIR) {
                    currentDocId = existing.first
                } else {
                    val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, currentDocId)
                    val created = DocumentsContract.createDocument(
                        activity.contentResolver,
                        parentUri,
                        DocumentsContract.Document.MIME_TYPE_DIR,
                        dir
                    ) ?: run {
                        lastError = "Gagal membuat folder: $dir"
                        return false
                    }
                    currentDocId = DocumentsContract.getDocumentId(created)
                }
            }

            val existingFile = findChild(treeUri, currentDocId, fileName)
            val fileUri = if (existingFile != null && existingFile.second != DocumentsContract.Document.MIME_TYPE_DIR) {
                DocumentsContract.buildDocumentUriUsingTree(treeUri, existingFile.first)
            } else {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, currentDocId)
                // Selalu pakai application/octet-stream (kecuali file .txt asli) supaya Android SAF tidak menambahkan .txt otomatis
                val mime = if (fileName.endsWith(".txt", ignoreCase = true)) "text/plain" else "application/octet-stream"
                val created = DocumentsContract.createDocument(activity.contentResolver, parentUri, mime, fileName) ?: run {
                    lastError = "Gagal membuat file: $fileName"
                    return false
                }
                ensureExactFileName(created, fileName)
            }

            if (!writeUtf8(fileUri, content)) {
                lastError = "Gagal menulis isi file: $fileName"
                return false
            }
            true
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message ?: "unknown"}"
            false
        }
    }

    @JavascriptInterface
    fun readFolderFiles(): String {
        val treeUri = getSavedTreeUri() ?: return "{}"
        val result = JSONObject()
        fun walk(docId: String, prefix: String) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            activity.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val childId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2) ?: ""
                    val size = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (name !in MainActivity.SKIP_DIRS) {
                            walk(childId, if (prefix.isEmpty()) name else "$prefix/$name")
                        }
                    } else {
                        val lower = name.lowercase()
                        val isBinary = MainActivity.BINARY_EXTS.any { lower.endsWith(it) }
                        if (size <= 1_000_000L && !isBinary) {
                            val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                            try {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                                activity.contentResolver.openInputStream(docUri)?.use { input ->
                                    result.put(rel, input.bufferedReader(Charsets.UTF_8).readText())
                                }
                            } catch (_: Exception) {}
                        }
                    }
                }
            }
        }
        return try {
            walk(DocumentsContract.getTreeDocumentId(treeUri), "")
            result.toString()
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message ?: "unknown"}"
            "{}"
        }
    }
}
