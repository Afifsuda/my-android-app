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


// --- McpBridge.kt (ekstensi MainActivity) ---


internal fun MainActivity.getOrCreateMcpDeviceId(): String {
    val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val existing = prefs.getString(KEY_MCP_DEVICE_ID, "")?.trim() ?: ""
    if (existing.isNotEmpty()) return existing
    val gen = "hp-" + java.util.UUID.randomUUID().toString().replace("-", "").take(8)
    prefs.edit().putString(KEY_MCP_DEVICE_ID, gen).apply()
    return gen
}

internal fun MainActivity.normalizeSyncProjectId(raw: String): String {
    val cleaned = raw.trim().lowercase().replace(Regex("[^a-z0-9_-]+"), "-").trim('-')
    return if (cleaned.isNotEmpty()) cleaned else "default-project"
}

internal fun MainActivity.loadMcpConfig(): McpConfig {
    val deviceId = getOrCreateMcpDeviceId()
    val defaultName = android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: "HP Android"
    val defaultProj = normalizeSyncProjectId(activeProjectName.ifBlank { activeTemplateId })
    val raw = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_MCP_CONFIG, "{}") ?: "{}"
    return try {
        val o = JSONObject(raw)
        McpConfig(
            url = o.optString("url", "").trim().trimEnd('/'),
            token = SecureTokenStore.decrypt(o.optString("token", "")).trim(),
            deviceId = deviceId,
            deviceName = o.optString("deviceName", "").trim().ifEmpty { defaultName },
            projectId = o.optString("projectId", "").trim().ifEmpty { defaultProj }
        )
    } catch (_: Exception) {
        McpConfig("", "", deviceId, defaultName, defaultProj)
    }
}

internal fun MainActivity.saveMcpConfig(url: String, token: String, deviceName: String = "", projectId: String = "") {
    val current = loadMcpConfig()
    val cleanUrl = url.trim().trimEnd('/')
    val cleanToken = token.trim()
    val cleanName = deviceName.trim().ifEmpty { current.deviceName }
    val cleanProj = normalizeSyncProjectId(projectId.ifBlank { current.projectId })
    val o = JSONObject().apply {
        put("url", cleanUrl)
        put("token", SecureTokenStore.encrypt(cleanToken))
        put("deviceName", cleanName)
        put("projectId", cleanProj)
    }
    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit().putString(KEY_MCP_CONFIG, o.toString()).apply()
}

internal fun MainActivity.refreshMcpUi() {
    if (!::mcpToggleBtn.isInitialized || !::mcpStatusLabel.isInitialized) return
    mcpStatusLabel.text = "Status: $mcpStatusText"
    if (::mcpOnlineLabel.isInitialized) {
        mcpOnlineLabel.text = "Online: $mcpOnlineText"
    }
    if (mcpPollingActive) {
        mcpToggleBtn.text = "MCP: ON"
        mcpToggleBtn.setTextColor(Color.WHITE)
        mcpToggleBtn.background = roundedBox(Color.parseColor("#059669"), Color.TRANSPARENT, 999, 0)
    } else {
        mcpToggleBtn.text = "MCP: OFF"
        mcpToggleBtn.setTextColor(textPrimary())
        mcpToggleBtn.background = roundedBox(bgSubtle(), borderColor(), 999, 1)
    }
}

internal fun MainActivity.setMcpStatus(status: String) {
    mcpStatusText = status
    uiHandler.post { refreshMcpUi() }
}

internal fun MainActivity.mcpHttpRequest(urlStr: String, method: String, token: String, bodyJson: String? = null): Pair<Int, String> {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 8000
        readTimeout = 10000
        setRequestProperty("Authorization", "Bearer $token")
        if (bodyJson != null) {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
    }
    return try {
        if (bodyJson != null) {
            conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        code to resp
    } finally {
        conn.disconnect()
    }
}

internal fun MainActivity.isoNowUtc(): String {
    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
    sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
    return sdf.format(java.util.Date())
}

internal fun MainActivity.saveMcpSnapshot(label: String, paths: List<String>): String {
    val existingSet = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }.toSet()
    val uniquePaths = paths.map { it.trim().trimStart('/') }.filter { it.isNotEmpty() && !it.contains("..") }.distinct()
    val files = uniquePaths.map { p ->
        val existed = existingSet.contains(p)
        val content = if (existed) NativeCore.nativeReadFile(p) else ""
        McpSnapshotFile(p, content, existed)
    }
    return synchronized(mcpUndoSnapshots) {
        mcpSnapshotSeq++
        val snapId = "snap-${System.currentTimeMillis()}-$mcpSnapshotSeq"
        mcpUndoSnapshots.add(McpUndoSnapshot(snapId, label, isoNowUtc(), files))
        while (mcpUndoSnapshots.size > mcpMaxSnapshots) {
            mcpUndoSnapshots.removeAt(0)
        }
        snapId
    }
}

internal fun MainActivity.applyMcpEditorUiRefresh(paths: List<String>) {
    uiHandler.post {
        for (p in paths) {
            dirtyPaths.remove(p)
            if (activePath == p && ::codeEditor.isInitialized) {
                val refreshed = NativeCore.nativeReadFile(p)
                suppressWatcher = true
                codeEditor.setText(refreshed)
                suppressWatcher = false
                updateLineNumbers()
                scheduleSyntaxHighlight()
            }
        }
        renderFileTree()
        renderTabs()
    }
}

internal fun MainActivity.restoreMcpSnapshot(snap: McpUndoSnapshot): Pair<Boolean, String> {
    val restoredPaths = mutableListOf<String>()
    val deletedPaths = mutableListOf<String>()
    for (f in snap.files) {
        if (f.existed) {
            NativeCore.nativeCreateFile(f.path)
            val ok = NativeCore.nativeWriteFile(f.path, f.content)
            if (!ok) return false to "Gagal memulihkan file: ${f.path}"
            if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(f.path, f.content)
            restoredPaths.add(f.path)
        } else {
            NativeCore.nativeDeleteFile(f.path)
            if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(f.path)
            deletedPaths.add(f.path)
        }
    }
    persistAllFilesToSavedProject()
    uiHandler.post {
        for (p in deletedPaths) {
            dirtyPaths.remove(p)
            openTabs.remove(p)
        }
        for (p in restoredPaths) {
            dirtyPaths.remove(p)
            if (activePath == p && ::codeEditor.isInitialized) {
                val c = NativeCore.nativeReadFile(p)
                suppressWatcher = true
                codeEditor.setText(c)
                suppressWatcher = false
                updateLineNumbers()
                scheduleSyntaxHighlight()
            }
        }
        if (deletedPaths.contains(activePath)) {
            val fallback = NativeCore.nativeGetFileList().lines().firstOrNull { it.isNotBlank() }
            if (fallback != null) openFile(fallback)
        }
        renderFileTree()
        renderTabs()
    }
    val out = JSONObject()
        .put("ok", true)
        .put("snapshotId", snap.id)
        .put("label", snap.label)
        .put("restored", JSONArray(restoredPaths))
        .put("deleted", JSONArray(deletedPaths))
    return true to out.toString()
}

internal fun MainActivity.deduplicateMcpLogLines(lines: List<String>): List<String> {
    val counts = LinkedHashMap<String, Int>()
    for (raw in lines) {
        val line = raw.trimEnd()
        if (line.isBlank()) continue
        counts[line] = (counts[line] ?: 0) + 1
    }
    return counts.entries.map { (line, count) ->
        if (count > 1) "[x$count] $line" else line
    }
}

internal fun MainActivity.matchesMcpConsoleLevel(line: String, level: String): Boolean {
    if (level == "all") return true
    val m = Regex("^\\s*(?:\\[x\\d+\\]\\s*)?\\[([a-zA-Z]+)\\]").find(line)
        ?: return level == "log"
    val tag = m.groupValues[1].lowercase()
    return when (level) {
        "error" -> tag == "error" || tag == "err" || tag == "fatal"
        "warn" -> tag == "warn" || tag == "warning"
        "log" -> tag == "log" || tag == "info" || tag == "debug"
        else -> true
    }
}

internal fun MainActivity.executeMcpTool(name: String, args: JSONObject): Pair<Boolean, String> {
    return try {
        when (name) {
            "get_project_info" -> {
                val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                val info = JSONObject()
                    .put("appName", activeProjectName)
                    .put("template", activeTemplateId)
                    .put("packageName", activePackageName)
                    .put("branch", activeBranch)
                    .put("activePath", activePath)
                    .put("fileCount", files.size)
                    .put("deviceId", loadMcpConfig().deviceId)
                    .put("deviceName", loadMcpConfig().deviceName)
                    .put("projectId", loadMcpConfig().projectId)
                    .put("onlineDevices", mcpOnlineText)
                true to info.toString(2)
            }
            "export_snapshot" -> {
                val paths = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                val filesObj = JSONObject()
                for (fp in paths) {
                    filesObj.put(fp, NativeCore.nativeReadFile(fp))
                }
                val snap = JSONObject()
                    .put("deviceId", loadMcpConfig().deviceId)
                    .put("deviceName", loadMcpConfig().deviceName)
                    .put("projectId", loadMcpConfig().projectId)
                    .put("fileCount", paths.size)
                    .put("files", filesObj)
                true to snap.toString()
            }
            "import_snapshot" -> {
                val filesObj = args.optJSONObject("files") ?: return false to "Parameter files kosong."
                val mirrorDelete = args.optBoolean("mirrorDelete", false)
                val incomingPaths = mutableSetOf<String>()
                val keys = filesObj.keys()
                var written = 0
                while (keys.hasNext()) {
                    val path = keys.next().trim().trimStart('/')
                    if (path.isEmpty() || path.contains("..")) continue
                    val content = filesObj.optString(path, "")
                    NativeCore.nativeCreateFile(path)
                    if (NativeCore.nativeWriteFile(path, content)) {
                        incomingPaths.add(path)
                        written++
                        if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, content)
                    }
                }
                var deleted = 0
                if (mirrorDelete) {
                    val existing = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                    for (ep in existing) {
                        if (ep !in incomingPaths) {
                            if (NativeCore.nativeDeleteFile(ep)) {
                                deleted++
                                if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(ep)
                            }
                        }
                    }
                }
                persistAllFilesToSavedProject()
                uiHandler.post {
                    for (p in incomingPaths) {
                        ensureFoldersForPath(p)
                        dirtyPaths.remove(p)
                        if (activePath == p && ::codeEditor.isInitialized) {
                            suppressWatcher = true
                            codeEditor.setText(filesObj.optString(p, ""))
                            suppressWatcher = false
                            updateLineNumbers()
                            scheduleSyntaxHighlight()
                        }
                    }
                    if (mirrorDelete && activePath !in incomingPaths) {
                        val fallback = NativeCore.nativeGetFileList().lines().firstOrNull { it.isNotBlank() }
                        if (fallback != null) openFile(fallback)
                    }
                    renderTabs()
                    renderFileTree()
                }
                true to "Snapshot diterima: $written file ditulis, $deleted file dihapus."
            }
            "sync_saf" -> {
                val dir = args.optString("direction", "push").trim().lowercase()
                if (activeTreeUriStr.isEmpty()) {
                    false to "Belum ada folder SAF yang terhubung di project ini."
                } else if (dir == "pull") {
                    val n = syncFromSafBlocking(activeTreeUriStr, showToast = false)
                    true to "Pull SAF selesai ($n perubahan)."
                } else {
                    syncAllFilesToSaf(activeTreeUriStr)
                    true to "Push semua file ke folder SAF selesai."
                }
            }
            "reset_to_template" -> {
                uiHandler.post { resetProjectToTemplateDefault() }
                true to "Reset ke template bawaan + sync SAF dijadwalkan untuk ${activeTemplateId}."
            }
            "list_files" -> {
                val list = NativeCore.nativeGetFileList().trim()
                true to if (list.isEmpty()) "(tidak ada file)" else list
            }
            "read_file_lines" -> {
                val path = args.optString("path", "").trim().trimStart('/')
                if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                val content = NativeCore.nativeReadFile(path)
                val lines = content.split('\n')
                val total = lines.size
                val startLine = args.optInt("start_line", 1).coerceIn(1, maxOf(1, total))
                val endLine = args.optInt("end_line", minOf(total, startLine + 199)).coerceIn(startLine, maxOf(startLine, total))
                val sb = StringBuilder()
                sb.append("# ").append(path).append(" (baris ").append(startLine).append('-').append(endLine).append(" dari ").append(total).append(")\n")
                for (ln in startLine..endLine) {
                    sb.append(ln).append(": ").append(lines[ln - 1]).append('\n')
                }
                true to sb.toString()
            }
            "get_file_outline" -> {
                val path = args.optString("path", "").trim().trimStart('/')
                if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                val content = NativeCore.nativeReadFile(path)
                val lines = content.split('\n')
                val pattern = Regex("^\\s*(?:(?:private|public|internal|protected|override|suspend|export|async|static)\\s+)*(?:fun|class|interface|object|data\\s+class|fn|struct|enum|impl|function|const\\s+\\w+\\s*=\\s*(?:async\\s*)?\\(|let\\s+\\w+\\s*=\\s*(?:async\\s*)?\\(|<section\\b|<div\\s+id=|<script\\b|<style\\b|//\\s*===+)")
                val sb = StringBuilder()
                sb.append("# Outline ").append(path).append(" (total ").append(lines.size).append(" baris)\n")
                var count = 0
                for (i in lines.indices) {
                    val line = lines[i]
                    if (pattern.containsMatchIn(line)) {
                        sb.append("L").append(i + 1).append(": ").append(line.trim().take(110)).append('\n')
                        count++
                        if (count >= 250) {
                            sb.append("... (dipotong di 250 simbol)\n")
                            break
                        }
                    }
                }
                if (count == 0) sb.append("(tidak ada simbol utama terdeteksi — gunakan read_file_lines)")
                true to sb.toString()
            }
            "patch_file", "edit_file" -> {
                val path = args.optString("path", "").trim().trimStart('/')
                val oldText = args.optString("old_text", "")
                val newText = args.optString("new_text", "")
                val replaceAll = args.optBoolean("replace_all", false)
                if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                if (oldText.isEmpty()) return false to "old_text wajib diisi."
                val content = NativeCore.nativeReadFile(path)
                if (!content.contains(oldText)) return false to "old_text tidak ditemukan di $path."
                var occurrences = 0
                var searchIdx = 0
                while (true) {
                    val found = content.indexOf(oldText, searchIdx)
                    if (found < 0) break
                    occurrences++
                    searchIdx = found + oldText.length
                }
                if (occurrences > 1 && !replaceAll) {
                    return false to "old_text cocok di $occurrences lokasi di $path. Tambahkan konteks baris lebih panjang atau set replace_all=true."
                }
                val updated = if (replaceAll) content.replace(oldText, newText) else content.replaceFirst(oldText, newText)
                val snapshotId = saveMcpSnapshot("edit_file: $path", listOf(path))
                val ok = NativeCore.nativeWriteFile(path, updated)
                if (!ok) return false to "Gagal menulis perubahan ke $path."
                persistAllFilesToSavedProject()
                if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, updated)
                uiHandler.post {
                    dirtyPaths.remove(path)
                    if (activePath == path && ::codeEditor.isInitialized) {
                        suppressWatcher = true
                        codeEditor.setText(updated)
                        suppressWatcher = false
                        updateLineNumbers()
                        scheduleSyntaxHighlight()
                    }
                    renderFileTree()
                    renderTabs()
                }
                val replacedCount = if (replaceAll) occurrences else 1
                true to "Berhasil edit $path ($replacedCount bagian diganti, ${oldText.length} -> ${newText.length} chars)."
            }
            "replace_lines" -> {
                val path = args.optString("path", "").trim().trimStart('/')
                val startLine = args.optInt("start_line", 0)
                val endLine = args.optInt("end_line", 0)
                val newContent = args.optString("new_content", "")
                if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                val lines = NativeCore.nativeReadFile(path).split('\n').toMutableList()
                if (startLine < 1 || endLine < startLine || endLine > lines.size) {
                    return false to "Rentang baris tidak valid ($startLine-$endLine dari ${lines.size})."
                }
                val replacement = if (newContent.isEmpty()) emptyList() else newContent.split('\n')
                for (i in endLine downTo startLine) lines.removeAt(i - 1)
                lines.addAll(startLine - 1, replacement)
                val updated = lines.joinToString("\n")
                saveMcpSnapshot("replace_lines: $path", listOf(path))
                val ok = NativeCore.nativeWriteFile(path, updated)
                if (!ok) return false to "Gagal menulis ke $path."
                persistAllFilesToSavedProject()
                if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, updated)
                uiHandler.post {
                    dirtyPaths.remove(path)
                    if (activePath == path && ::codeEditor.isInitialized) {
                        suppressWatcher = true
                        codeEditor.setText(updated)
                        suppressWatcher = false
                        updateLineNumbers()
                        scheduleSyntaxHighlight()
                    }
                    renderFileTree()
                    renderTabs()
                }
                true to "Baris $startLine-$endLine di $path diganti (${replacement.size} baris baru, total ${lines.size} baris)."
            }
            "insert_lines" -> {
                val path = args.optString("path", "").trim().trimStart('/')
                val afterLine = args.optInt("after_line", 0)
                val contentToInsert = args.optString("content", "")
                if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                val lines = NativeCore.nativeReadFile(path).split('\n').toMutableList()
                val pos = afterLine.coerceIn(0, lines.size)
                val toAdd = contentToInsert.split('\n')
                lines.addAll(pos, toAdd)
                val updated = lines.joinToString("\n")
                saveMcpSnapshot("insert_lines: $path", listOf(path))
                val ok = NativeCore.nativeWriteFile(path, updated)
                if (!ok) return false to "Gagal menyisipkan baris ke $path."
                persistAllFilesToSavedProject()
                if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, updated)
                uiHandler.post {
                    dirtyPaths.remove(path)
                    if (activePath == path && ::codeEditor.isInitialized) {
                        suppressWatcher = true
                        codeEditor.setText(updated)
                        suppressWatcher = false
                        updateLineNumbers()
                        scheduleSyntaxHighlight()
                    }
                    renderFileTree()
                    renderTabs()
                }
                true to "Berhasil menyisipkan ${toAdd.size} baris setelah baris $pos di $path (total ${lines.size} baris)."
            }
            "get_web_console" -> {
                val limit = args.optInt("limit", 100).coerceIn(1, 300)
                val clear = args.optBoolean("clear", false)
                val rawLevel = args.optString("level", "all").trim().lowercase()
                val level = if (rawLevel in listOf("all", "error", "warn", "log")) rawLevel else "all"
                val deduplicate = args.optBoolean("deduplicate", true)
                val allLogs = synchronized(mcpWebConsoleLogs) {
                    val copy = mcpWebConsoleLogs.toList()
                    if (clear) mcpWebConsoleLogs.clear()
                    copy
                }
                if (allLogs.isEmpty()) {
                    true to "(console preview kosong — buka Live Preview dulu atau jalankan open_preview)"
                } else {
                    val filtered = if (level == "all") allLogs else allLogs.filter { matchesMcpConsoleLevel(it, level) }
                    val processed = if (deduplicate) deduplicateMcpLogLines(filtered) else filtered
                    val finalLines = processed.takeLast(limit)
                    if (finalLines.isEmpty()) {
                        true to "(tidak ada log dengan level \"$level\")"
                    } else {
                        true to finalLines.joinToString("\n")
                    }
                }
            }
            "get_shader_log" -> {
                val limit = args.optInt("limit", 100).coerceIn(1, 300)
                val deduplicate = args.optBoolean("deduplicate", true)
                val allLogs = synchronized(mcpShaderLogs) { mcpShaderLogs.toList() }
                if (allLogs.isEmpty()) {
                    true to "(log shader kosong)"
                } else {
                    val processed = (if (deduplicate) deduplicateMcpLogLines(allLogs) else allLogs).takeLast(limit)
                    val lineRx1 = Regex("\\b\\d+:(\\d+)\\s*:")
                    val lineRx2 = Regex("\\bline\\s+(\\d+)\\b", RegexOption.IGNORE_CASE)
                    val fileRx = Regex("([\\w./-]+\\.(?:glsl|vert|frag|comp|wgsl|shader|kt|js))", RegexOption.IGNORE_CASE)
                    val out = mutableListOf<String>()
                    val fileCache = mutableMapOf<String, List<String>>()
                    for (entry in processed) {
                        out.add(entry)
                        val errLine = lineRx1.find(entry)?.groupValues?.get(1)?.toIntOrNull()
                            ?: lineRx2.find(entry)?.groupValues?.get(1)?.toIntOrNull()
                            ?: 0
                        val fp = fileRx.find(entry)?.groupValues?.get(1) ?: ""
                        if (errLine > 0 && fp.isNotEmpty()) {
                            val srcLines = fileCache.getOrPut(fp) { NativeCore.nativeReadFile(fp).split('\n') }
                            if (errLine <= srcLines.size) {
                                val from = (errLine - 3).coerceAtLeast(1)
                                val to = (errLine + 3).coerceAtMost(srcLines.size)
                                out.add("  --- $fp (baris $from-$to) ---")
                                for (ln in from..to) {
                                    val marker = if (ln == errLine) ">> " else "   "
                                    out.add("$marker${ln.toString().padStart(4)} | ${srcLines[ln - 1]}")
                                }
                            }
                        }
                    }
                    true to out.joinToString("\n")
                }
            }
            "batch_edit" -> {
                val edits = args.optJSONArray("edits")
                if (edits == null || edits.length() == 0) {
                    return false to JSONObject().put("ok", false).put("error", "Parameter edits wajib berupa array tidak kosong.").toString()
                }
                val existingSet = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }.toSet()
                val simulated = LinkedHashMap<String, String>()
                val touchedPaths = mutableListOf<String>()
                // Fase 1: Validasi semua edit sebelum menulis satu byte pun
                for (i in 0 until edits.length()) {
                    val item = edits.optJSONObject(i)
                        ?: return false to JSONObject().put("ok", false).put("index", i).put("path", "").put("error", "Item edits[$i] harus berupa objek.").toString()
                    val path = item.optString("path", "").trim().trimStart('/')
                    val oldText = item.optString("old_text", "")
                    val newText = item.optString("new_text", "")
                    val replaceAll = item.optBoolean("replace_all", false)
                    if (path.isEmpty() || path.contains("..")) {
                        return false to JSONObject().put("ok", false).put("index", i).put("path", path).put("error", "Path tidak valid.").toString()
                    }
                    if (oldText.isEmpty()) {
                        return false to JSONObject().put("ok", false).put("index", i).put("path", path).put("error", "old_text wajib diisi.").toString()
                    }
                    if (!simulated.containsKey(path)) {
                        if (!existingSet.contains(path)) {
                            return false to JSONObject().put("ok", false).put("index", i).put("path", path).put("error", "File tidak ditemukan: $path").toString()
                        }
                        simulated[path] = NativeCore.nativeReadFile(path)
                    }
                    val current = simulated[path] ?: ""
                    if (!current.contains(oldText)) {
                        return false to JSONObject().put("ok", false).put("index", i).put("path", path).put("error", "old_text tidak ditemukan di $path.").toString()
                    }
                    var occ = 0
                    var sIdx = 0
                    while (true) {
                        val found = current.indexOf(oldText, sIdx)
                        if (found < 0) break
                        occ++
                        sIdx = found + oldText.length
                    }
                    if (occ > 1 && !replaceAll) {
                        return false to JSONObject().put("ok", false).put("index", i).put("path", path).put("error", "old_text cocok di $occ lokasi di $path. Tambahkan konteks atau set replace_all=true.").toString()
                    }
                    simulated[path] = if (replaceAll) current.replace(oldText, newText) else current.replaceFirst(oldText, newText)
                    if (!touchedPaths.contains(path)) touchedPaths.add(path)
                }
                // Fase 2: Simpan 1 snapshot grup sebelum menulis
                val snapshotId = saveMcpSnapshot("batch_edit: ${touchedPaths.size} file", touchedPaths)
                // Fase 3: Tulis semua perubahan
                for (p in touchedPaths) {
                    val updated = simulated[p] ?: continue
                    val ok = NativeCore.nativeWriteFile(p, updated)
                    if (!ok) {
                        return false to JSONObject().put("ok", false).put("path", p).put("error", "Gagal menulis ke $p").toString()
                    }
                    if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(p, updated)
                }
                persistAllFilesToSavedProject()
                applyMcpEditorUiRefresh(touchedPaths)
                val out = JSONObject()
                    .put("ok", true)
                    .put("modified", JSONArray(touchedPaths))
                    .put("snapshotId", snapshotId)
                true to out.toString()
            }
            "list_snapshots" -> {
                val arr = JSONArray()
                synchronized(mcpUndoSnapshots) {
                    for (i in mcpUndoSnapshots.size - 1 downTo 0) {
                        val s = mcpUndoSnapshots[i]
                        val filesArr = JSONArray()
                        for (f in s.files) filesArr.put(f.path)
                        arr.put(
                            JSONObject()
                                .put("id", s.id)
                                .put("label", s.label)
                                .put("timestamp", s.timestamp)
                                .put("files", filesArr)
                        )
                    }
                }
                true to JSONObject().put("ok", true).put("snapshots", arr).toString()
            }
            "undo_last_edit" -> {
                val lastSnap = synchronized(mcpUndoSnapshots) {
                    if (mcpUndoSnapshots.isEmpty()) null else mcpUndoSnapshots.removeAt(mcpUndoSnapshots.size - 1)
                }
                if (lastSnap == null) {
                    false to JSONObject().put("ok", false).put("error", "Tidak ada snapshot untuk di-undo.").toString()
                } else {
                    restoreMcpSnapshot(lastSnap)
                }
            }
            "restore_snapshot" -> {
                val snapId = args.optString("snapshotId", "").trim()
                if (snapId.isEmpty()) {
                    return false to JSONObject().put("ok", false).put("error", "Parameter snapshotId wajib diisi.").toString()
                }
                val targetSnap = synchronized(mcpUndoSnapshots) {
                    val idxSnap = mcpUndoSnapshots.indexOfFirst { it.id == snapId }
                    if (idxSnap < 0) null else mcpUndoSnapshots[idxSnap]
                }
                if (targetSnap == null) {
                    false to JSONObject().put("ok", false).put("error", "Snapshot tidak ditemukan: $snapId").toString()
                } else {
                    restoreMcpSnapshot(targetSnap)
                }
            }
            "open_preview" -> {
                val reload = args.optBoolean("reload", true)
                uiHandler.post {
                    if (::webPreviewModal.isInitialized && webPreviewModal.visibility == View.VISIBLE && reload) {
                        renderWebPreviewContent()
                    } else {
                        openWebLivePreview()
                    }
                }
                true to "Web Live Preview dibuka${if (reload) " & direload" else ""}."
            }
            "eval_preview_js" -> {
                val code = args.optString("code", "").trim()
                if (code.isEmpty()) return false to "Parameter code wajib diisi."
                if (!::webPreviewView.isInitialized) return false to "Live Preview belum pernah dibuka. Jalankan open_preview dulu."
                val latch = java.util.concurrent.CountDownLatch(1)
                var evalResult = "undefined"
                uiHandler.post {
                    try {
                        webPreviewView.evaluateJavascript(code) { res ->
                            evalResult = res ?: "undefined"
                            latch.countDown()
                        }
                    } catch (e: Exception) {
                        evalResult = "ERROR: ${e.message}"
                        latch.countDown()
                    }
                }
                val ok = latch.await(8, java.util.concurrent.TimeUnit.SECONDS)
                if (!ok) false to "Timeout evaluasi JS di Live Preview." else true to evalResult
            }
            "get_file_hashes" -> {
                val paths = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }.sorted()
                val hashes = JSONObject()
                val md = java.security.MessageDigest.getInstance("SHA-256")
                for (fp in paths) {
                    val bytes = NativeCore.nativeReadFile(fp).toByteArray(Charsets.UTF_8)
                    md.reset()
                    val digest = md.digest(bytes).joinToString("") { "%02x".format(it) }.take(16)
                    hashes.put(fp, digest)
                }
                val out = JSONObject()
                    .put("deviceId", loadMcpConfig().deviceId)
                    .put("deviceName", loadMcpConfig().deviceName)
                    .put("projectId", loadMcpConfig().projectId)
                    .put("fileCount", paths.size)
                    .put("hashes", hashes)
                true to out.toString()
            }
            "read_file" -> {
                val path = args.optString("path", "").trim().trimStart('/')
                if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                val content = NativeCore.nativeReadFile(path)
                true to content
            }
            "write_file" -> {
                val path = args.optString("path", "").trim().trimStart('/')
                val content = args.optString("content", "")
                if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                saveMcpSnapshot("write_file: $path", listOf(path))
                NativeCore.nativeCreateFile(path)
                val ok = NativeCore.nativeWriteFile(path, content)
                if (!ok) return false to "Gagal menulis file: $path"
                persistAllFilesToSavedProject()
                if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, content)
                uiHandler.post {
                    ensureFoldersForPath(path)
                    dirtyPaths.remove(path)
                    if (activePath == path && ::codeEditor.isInitialized) {
                        suppressWatcher = true
                        codeEditor.setText(content)
                        suppressWatcher = false
                        updateLineNumbers()
                        scheduleSyntaxHighlight()
                    }
                    renderFileTree()
                    renderTabs()
                }
                true to "File $path berhasil disimpan (${content.length} chars)."
            }
            "create_file" -> {
                val path = args.optString("path", "").trim().trimStart('/')
                val content = args.optString("content", "")
                if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                NativeCore.nativeCreateFile(path)
                NativeCore.nativeWriteFile(path, content)
                persistAllFilesToSavedProject()
                if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, content)
                uiHandler.post {
                    ensureFoldersForPath(path)
                    renderFileTree()
                    renderTabs()
                }
                true to "File baru $path berhasil dibuat."
            }
            "delete_file" -> {
                val path = args.optString("path", "").trim().trimStart('/')
                if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                saveMcpSnapshot("delete_file: $path", listOf(path))
                val ok = NativeCore.nativeDeleteFile(path)
                if (ok) {
                    if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(path)
                    persistAllFilesToSavedProject()
                }
                uiHandler.post {
                    dirtyPaths.remove(path)
                    openTabs.remove(path)
                    if (activePath == path) {
                        val fallback = NativeCore.nativeGetFileList().lines().firstOrNull { it.isNotBlank() }
                        if (fallback != null) openFile(fallback)
                    }
                    renderTabs()
                    renderFileTree()
                }
                if (ok) true to "File $path dihapus." else false to "File $path gagal dihapus atau tidak ditemukan."
            }
            "rename_file" -> {
                val oldPath = args.optString("old_path", "").trim().trimStart('/')
                val newPath = args.optString("new_path", "").trim().trimStart('/')
                if (oldPath.isEmpty() || newPath.isEmpty() || oldPath.contains("..") || newPath.contains("..")) {
                    return false to "Parameter old_path/new_path tidak valid."
                }
                if (!NativeCore.nativeGetFileList().lines().any { it == oldPath }) {
                    return false to "File sumber $oldPath tidak ditemukan."
                }
                val content = NativeCore.nativeReadFile(oldPath)
                NativeCore.nativeWriteFile(newPath, content)
                NativeCore.nativeDeleteFile(oldPath)
                if (activeTreeUriStr.isNotEmpty()) {
                    deletePathFromSaf(oldPath)
                    syncSingleFileToSaf(newPath, content)
                }
                persistAllFilesToSavedProject()
                uiHandler.post {
                    dirtyPaths.remove(oldPath)
                    val idx = openTabs.indexOf(oldPath)
                    if (idx >= 0) openTabs[idx] = newPath
                    if (activePath == oldPath) activePath = newPath
                    renderTabs()
                    renderFileTree()
                }
                true to "File berhasil diganti nama: $oldPath -> $newPath"
            }
            "create_folder" -> {
                val folder = args.optString("path", "").trim().trim('/')
                if (folder.isEmpty() || folder.contains("..")) {
                    return false to "Parameter path folder tidak valid."
                }
                val parts = folder.split('/').filter { it.isNotBlank() }
                var acc = ""
                for (seg in parts) {
                    acc = if (acc.isEmpty()) seg else "$acc/$seg"
                    projectFolders.add(acc)
                    expandedFolders.add(acc)
                }
                if (activeTreeUriStr.isNotEmpty()) {
                    Thread { SafSyncHelper.createFolder(this@executeMcpTool, activeTreeUriStr, folder) }.start()
                }
                persistAllFilesToSavedProject()
                uiHandler.post { renderFileTree() }
                true to "Folder $folder berhasil dibuat."
            }
            "get_file_diff" -> {
                val path = args.optString("path", "").trim().trimStart('/')
                val newContent = args.optString("new_content", "")
                if (path.isEmpty() || path.contains("..")) {
                    return false to "Path tidak valid."
                }
                val oldLines = NativeCore.nativeReadFile(path).lines()
                val newLines = newContent.lines()
                val maxLen = maxOf(oldLines.size, newLines.size)
                val sb = StringBuilder()
                sb.append("--- a/").append(path).append("\n+++ b/").append(path).append('\n')
                var changes = 0
                for (i in 0 until maxLen) {
                    val o = oldLines.getOrNull(i)
                    val n = newLines.getOrNull(i)
                    if (o != n) {
                        if (o != null) sb.append('-').append(i + 1).append(": ").append(o).append('\n')
                        if (n != null) sb.append('+').append(i + 1).append(": ").append(n).append('\n')
                        changes++
                        if (changes >= 120) {
                            sb.append("... (diff dipotong di 120 perubahan)\n")
                            break
                        }
                    }
                }
                if (changes == 0) {
                    true to "Tidak ada perbedaan pada $path."
                } else {
                    true to sb.toString().trimEnd()
                }
            }
            "search_text" -> {
                val q = args.optString("query", "")
                if (q.isEmpty()) return false to "Parameter query kosong."
                val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                val hits = mutableListOf<String>()
                for (fp in files) {
                    val content = NativeCore.nativeReadFile(fp)
                    val linesArr = content.lines()
                    for (idx in linesArr.indices) {
                        if (linesArr[idx].contains(q, ignoreCase = true)) {
                            hits.add("$fp:${idx + 1}: ${linesArr[idx].trim().take(120)}")
                            if (hits.size >= 60) break
                        }
                    }
                    if (hits.size >= 60) break
                }
                true to if (hits.isEmpty()) "Tidak ada hasil untuk: $q" else hits.joinToString("\n")
            }
            "trigger_build" -> {
                val cfg = loadGhConfig()
                if (cfg.token.isEmpty()) return false to "PAT GitHub belum diisi di pengaturan KotlinRustIde."
                uiHandler.post { runGithubBuild() }
                true to "Build GitHub Actions dimulai untuk ${cfg.owner}/${cfg.repo} (${cfg.branch})."
            }
            "get_build_status" -> {
                val title = if (::buildTitleText.isInitialized) buildTitleText.text.toString() else ""
                val log = if (::buildLogText.isInitialized) buildLogText.text.toString() else ""
                val err = lastBuildErrorText
                val sb = StringBuilder()
                if (title.isNotBlank()) sb.append("Status: ").append(title).append("\n")
                if (log.isNotBlank()) sb.append("\n").append(log)
                if (err.isNotBlank()) sb.append("\n\nError terakhir:\n").append(err)
                true to if (sb.isEmpty()) "Belum ada status build." else sb.toString().trim()
            }
            else -> false to "Tool tidak didukung di APK: $name"
        }
    } catch (e: Exception) {
        false to "Error eksekusi $name: ${e.message ?: "unknown"}"
    }
}

internal fun MainActivity.startMcpPolling() {
    val cfg = loadMcpConfig()
    if (cfg.url.isEmpty() || cfg.token.isEmpty()) return
    stopMcpPolling()
    mcpPollingActive = true
    setMcpStatus("Menghubungkan...")

    val t = Thread {
        val baseUrl = cfg.url.trimEnd('/')
        val encToken = URLEncoder.encode(cfg.token, "UTF-8")
        val encDevId = URLEncoder.encode(cfg.deviceId, "UTF-8")
        val encDevName = URLEncoder.encode(cfg.deviceName, "UTF-8")
        val encProjId = URLEncoder.encode(cfg.projectId, "UTF-8")
        while (mcpPollingActive) {
            try {
                val curFileCount = try { NativeCore.nativeGetFileList().lines().count { it.isNotBlank() } } catch (_: Throwable) { 0 }
                val encErr = URLEncoder.encode(mcpLastError.take(200), "UTF-8")
                val pollUrl = "$baseUrl/device/poll?token=$encToken&deviceId=$encDevId&deviceName=$encDevName&projectId=$encProjId&sinceSeq=$mcpLastSyncSeq&fileCount=$curFileCount&lastError=$encErr"
                val (code, resp) = mcpHttpRequest(pollUrl, "GET", cfg.token)
                if (!mcpPollingActive) break
                if (code == 401) {
                    setMcpStatus("Token salah (401)")
                    mcpPollingActive = false
                    uiHandler.post { refreshMcpUi() }
                    break
                }
                if (code in 200..299) {
                    val obj = JSONObject(resp)
                    val devicesArr = obj.optJSONArray("onlineDevices")
                    if (devicesArr != null && devicesArr.length() > 0) {
                        val names = mutableListOf<String>()
                        for (i in 0 until devicesArr.length()) {
                            val d = devicesArr.optJSONObject(i) ?: continue
                            val dn = d.optString("name", d.optString("id", "HP"))
                            val fc = d.optInt("fileCount", 0)
                            val derr = d.optString("lastError", "").trim()
                            val tag = if (derr.isNotEmpty()) "$dn [$fc file, ERR]" else "$dn [$fc file]"
                            names.add(tag)
                        }
                        mcpOnlineText = "${names.size} HP (" + names.joinToString(", ") + ")"
                    } else {
                        mcpOnlineText = cfg.deviceName
                    }
                    val serverLatestSeq = obj.optLong("latestSeq", 0L)
                    if (mcpLastSyncSeq == 0L && serverLatestSeq > 0L) {
                        mcpLastSyncSeq = serverLatestSeq
                    }
                    val syncArr = obj.optJSONArray("syncEvents")
                    if (mcpLastSyncSeq > 0L && syncArr != null && syncArr.length() > 0) {
                        mcpLastActivityAt = System.currentTimeMillis()
                        var maxSeq = mcpLastSyncSeq
                        for (i in 0 until syncArr.length()) {
                            val ev = syncArr.optJSONObject(i) ?: continue
                            val seq = ev.optLong("seq", 0L)
                            if (seq > maxSeq) maxSeq = seq
                            val fromDev = ev.optString("sourceDeviceId", "")
                            if (fromDev == cfg.deviceId) continue
                            val evOp = ev.optString("op", "")
                            val evArgs = ev.optJSONObject("args") ?: JSONObject()
                            if (evOp.isNotEmpty()) {
                                setMcpStatus("Sync: $evOp")
                                executeMcpTool(evOp, evArgs)
                            }
                        }
                        mcpLastSyncSeq = maxSeq
                    }
                    setMcpStatus("Online · ${cfg.deviceName}")
                    val call = obj.optJSONObject("call")
                    if (call != null) {
                        val callId = call.optString("id", "")
                        val toolName = call.optString("name", "")
                        val toolArgs = call.optJSONObject("arguments") ?: JSONObject()
                        if (callId.isNotEmpty() && toolName.isNotEmpty()) {
                            mcpLastActivityAt = System.currentTimeMillis()
                            setMcpStatus("Menjalankan: $toolName")
                            val (ok, text) = executeMcpTool(toolName, toolArgs)
                            mcpLastError = if (!ok) "[$toolName] ${text.take(160)}" else ""
                            val payload = JSONObject()
                                .put("id", callId)
                                .put("ok", ok)
                                .put("isError", !ok)
                                .put("text", text)
                                .put("deviceId", cfg.deviceId)
                                .put("deviceName", cfg.deviceName)
                                .put("projectId", cfg.projectId)
                                .put("tool", toolName)
                                .put("args", toolArgs)
                                .toString()
                            mcpHttpRequest("$baseUrl/device/result?token=$encToken&deviceId=$encDevId&projectId=$encProjId", "POST", cfg.token, payload)
                            setMcpStatus("Online · ${cfg.deviceName}")
                        }
                    }
                } else {
                    val errMsg = try { JSONObject(resp).optString("error", "").take(90) } catch (_: Exception) { "" }
                    mcpLastError = if (errMsg.isNotEmpty()) "HTTP $code: $errMsg" else "HTTP $code"
                    setMcpStatus(mcpLastError)
                }
            } catch (e: Exception) {
                if (mcpPollingActive) {
                    setMcpStatus("Putus, mencoba lagi...")
                }
            }
            val idleMs = System.currentTimeMillis() - mcpLastActivityAt
            val nextDelayMs = when {
                !mcpAppInForeground -> 12000L
                idleMs < 30_000L -> 1500L
                idleMs < 120_000L -> 4000L
                else -> 10000L
            }
            try {
                Thread.sleep(nextDelayMs)
            } catch (_: InterruptedException) {
                break
            }
        }
    }
    mcpPollThread = t
    t.start()
    refreshMcpUi()
}

internal fun MainActivity.stopMcpPolling() {
    mcpPollingActive = false
    mcpOnlineText = "-"
    mcpLastSyncSeq = 0L
    try { mcpPollThread?.interrupt() } catch (_: Exception) {}
    mcpPollThread = null
    if (mcpStatusText != "Token salah (401)") {
        setMcpStatus("Nonaktif")
    }
}
