package com.afif.nativeide

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL

internal const val CF_WORKER_VIRTUAL_PATH = "__cf_worker__/worker.js"
private const val CF_PREFS_NAME = "cf_worker_prefs"
private const val CF_DRAFT_KEY = "cf_worker_draft_js"

internal data class CfWorkerConfig(
    val accountId: String,
    val scriptName: String,
    val apiToken: String
)

internal fun MainActivity.loadCfWorkerConfig(): CfWorkerConfig {
    val sp = getSharedPreferences(CF_PREFS_NAME, Context.MODE_PRIVATE)
    val acc = sp.getString("account_id", "") ?: ""
    val name = sp.getString("script_name", "") ?: ""
    val tok = SecureTokenStore.decrypt(sp.getString("cf_worker_api_token", "") ?: "")
    return CfWorkerConfig(acc, name, tok)
}

internal fun MainActivity.saveCfWorkerConfig(accountId: String, scriptName: String, apiToken: String) {
    val sp = getSharedPreferences(CF_PREFS_NAME, Context.MODE_PRIVATE)
    sp.edit()
        .putString("account_id", accountId.trim())
        .putString("script_name", scriptName.trim())
        .putString("cf_worker_api_token", SecureTokenStore.encrypt(apiToken.trim()))
        .apply()
}

internal fun MainActivity.loadCfWorkerDraft(): String {
    val sp = getSharedPreferences(CF_PREFS_NAME, Context.MODE_PRIVATE)
    val saved = sp.getString(CF_DRAFT_KEY, null)
    return if (saved != null) saved else (
        "// Cloudflare Worker (worker.js)\n" +
        "// Ketuk 'Akun CF' lalu 'Pull' untuk mengambil script live dari Cloudflare.\n" +
        "// Setelah diedit, ketuk 'Deploy' — binding D1 & secrets tetap dipertahankan.\n"
    )
}

internal fun MainActivity.saveCfWorkerDraft(content: String) {
    getSharedPreferences(CF_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(CF_DRAFT_KEY, content)
        .apply()
}

internal fun MainActivity.updateCfWorkerBarVisibility() {
    if (_isInit_cfWorkerBar()) {
        cfWorkerBar.visibility = if (activePath == CF_WORKER_VIRTUAL_PATH) View.VISIBLE else View.GONE
    }
}

internal fun MainActivity.buildCfWorkerBar(): LinearLayout {
    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedBox(
            if (isDark) Color.parseColor("#2D333B") else Color.parseColor("#FFFBEB"),
            if (isDark) Color.parseColor("#D97706") else Color.parseColor("#F59E0B"),
            999,
            1
        )
        elevation = dp(5).toFloat()
        setPadding(dp(8), dp(4), dp(8), dp(4))
        visibility = View.GONE
    }

    fun makeChip(label: String, isPrimary: Boolean = false, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(
                when {
                    isPrimary -> Color.WHITE
                    isDark -> Color.parseColor("#FCD34D")
                    else -> Color.parseColor("#B45309")
                }
            )
            background = roundedBox(
                when {
                    isPrimary -> Color.parseColor("#D97706")
                    isDark -> Color.parseColor("#3D2F16")
                    else -> Color.parseColor("#FEF3C7")
                },
                Color.TRANSPARENT,
                999,
                0
            )
            setPadding(dp(10), dp(4), dp(10), dp(4))
            isSingleLine = true
            setOnClickListener { onClick() }
        }
    }

    val pullBtn = makeChip("Pull") { pullCfWorkerScript() }
    val selAllBtn = makeChip("Select All") {
        if (_isInit_codeEditor()) {
            codeEditor.requestFocus()
            codeEditor.selectAll()
            Toast.makeText(this@buildCfWorkerBar, "Semua kode dipilih", Toast.LENGTH_SHORT).show()
        }
    }
    val deployBtn = makeChip("Deploy", isPrimary = true) { deployCfWorkerScript() }
    val cfgBtn = makeChip("Akun CF") { showCfWorkerConfigDialog() }

    bar.addView(pullBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    bar.addView(selAllBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    bar.addView(deployBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    bar.addView(cfgBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return bar
}

internal fun MainActivity.showCfWorkerConfigDialog() {
    val cfg = loadCfWorkerConfig()
    val wrap = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(12), dp(18), dp(4))
    }
    fun field(hintText: String, value: String, isSecret: Boolean = false): EditText {
        return EditText(this).apply {
            hint = hintText
            setText(value)
            textSize = 13f
            typeface = monoFont
            isSingleLine = true
            if (isSecret) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
    }
    val accEt = field("Cloudflare Account ID", cfg.accountId)
    val nameEt = field("Nama Worker (mis. kotlinrustide-mcp)", cfg.scriptName)
    val tokEt = field("API Token (Edit Cloudflare Workers)", cfg.apiToken, isSecret = true)
    wrap.addView(accEt)
    wrap.addView(nameEt)
    wrap.addView(tokEt)

    AlertDialog.Builder(this)
        .setTitle("Pengaturan Cloudflare Worker")
        .setView(wrap)
        .setPositiveButton("Simpan") { _, _ ->
            saveCfWorkerConfig(accEt.text.toString(), nameEt.text.toString(), tokEt.text.toString())
            Toast.makeText(this@showCfWorkerConfigDialog, "Kredensial CF disimpan", Toast.LENGTH_SHORT).show()
        }
        .setNegativeButton("Batal", null)
        .show()
}

private fun extractMultipartJsModule(rawBody: String, contentType: String): String {
    if (!contentType.lowercase().contains("multipart/")) return rawBody
    val bMatch = Regex("boundary=\"?([^;\\s\"]+)\"?", RegexOption.IGNORE_CASE).find(contentType)
        ?: return rawBody
    val boundary = "--" + bMatch.groupValues[1]
    val parts = rawBody.split(boundary)
    for (p in parts) {
        if (p.contains("filename=") && (p.contains(".js") || p.contains(".mjs") || p.contains("javascript"))) {
            val splitIdx = p.indexOf("\r\n\r\n")
            if (splitIdx >= 0) {
                return p.substring(splitIdx + 4).trimEnd('\r', '\n')
            }
            val lfIdx = p.indexOf("\n\n")
            if (lfIdx >= 0) {
                return p.substring(lfIdx + 2).trimEnd('\n')
            }
        }
    }
    return rawBody
}

internal fun MainActivity.pullCfWorkerScript() {
    val cfg = loadCfWorkerConfig()
    if (cfg.accountId.isBlank() || cfg.scriptName.isBlank() || cfg.apiToken.isBlank()) {
        Toast.makeText(this, "Isi Akun CF dulu (Account ID, Nama Worker, API Token)", Toast.LENGTH_SHORT).show()
        showCfWorkerConfigDialog()
        return
    }
    Toast.makeText(this, "Mengambil ${cfg.scriptName}...", Toast.LENGTH_SHORT).show()
    Thread {
        try {
            val url = URL("https://api.cloudflare.com/client/v4/accounts/${cfg.accountId}/workers/scripts/${cfg.scriptName}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("Authorization", "Bearer ${cfg.apiToken}")
            }
            val code = conn.responseCode
            val cType = conn.getHeaderField("Content-Type") ?: ""
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            conn.disconnect()
            if (code in 200..299) {
                val script = extractMultipartJsModule(body, cType)
                saveCfWorkerDraft(script)
                uiHandler.post {
                    if (activePath == CF_WORKER_VIRTUAL_PATH && _isInit_codeEditor()) {
                        suppressWatcher = true
                        codeEditor.setText(script)
                        suppressWatcher = false
                        updateLineNumbers()
                        scheduleSyntaxHighlight()
                    }
                    dirtyPaths.remove(CF_WORKER_VIRTUAL_PATH)
                    renderTabs()
                    Toast.makeText(this@pullCfWorkerScript, "Berhasil tarik ${cfg.scriptName} (${script.length} chars)", Toast.LENGTH_SHORT).show()
                }
            } else {
                uiHandler.post {
                    Toast.makeText(this@pullCfWorkerScript, "Gagal Pull (HTTP $code): ${body.take(120)}", Toast.LENGTH_LONG).show()
                }
            }
        } catch (e: Exception) {
            uiHandler.post {
                Toast.makeText(this@pullCfWorkerScript, "Error Pull: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }.start()
}

internal fun MainActivity.deployCfWorkerScript() {
    val cfg = loadCfWorkerConfig()
    if (cfg.accountId.isBlank() || cfg.scriptName.isBlank() || cfg.apiToken.isBlank()) {
        Toast.makeText(this, "Isi Akun CF dulu sebelum deploy", Toast.LENGTH_SHORT).show()
        showCfWorkerConfigDialog()
        return
    }
    val script = if (activePath == CF_WORKER_VIRTUAL_PATH && _isInit_codeEditor()) {
        codeEditor.text.toString()
    } else {
        loadCfWorkerDraft()
    }
    saveCfWorkerDraft(script)
    Toast.makeText(this, "Deploy ${cfg.scriptName}...", Toast.LENGTH_SHORT).show()
    Thread {
        try {
            val boundary = "----KriCfWorker${System.currentTimeMillis()}"
            val metadata = JSONObject()
                .put("main_module", "worker.js")
                .put(
                    "keep_bindings",
                    JSONArray(listOf("d1", "secret_text", "plain_text", "kv_namespace", "r2_bucket", "service", "durable_object_namespace"))
                )
                .toString()

            val url = URL("https://api.cloudflare.com/client/v4/accounts/${cfg.accountId}/workers/scripts/${cfg.scriptName}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"
                doOutput = true
                connectTimeout = 15000
                readTimeout = 25000
                setRequestProperty("Authorization", "Bearer ${cfg.apiToken}")
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }
            DataOutputStream(conn.outputStream).use { out ->
                val part1 = buildString {
                    append("--$boundary\r\n")
                    append("Content-Disposition: form-data; name=\"metadata\"\r\n")
                    append("Content-Type: application/json\r\n\r\n")
                    append(metadata)
                    append("\r\n")
                }
                val part2 = buildString {
                    append("--$boundary\r\n")
                    append("Content-Disposition: form-data; name=\"worker.js\"; filename=\"worker.js\"\r\n")
                    append("Content-Type: application/javascript+module\r\n\r\n")
                    append(script)
                    append("\r\n--$boundary--\r\n")
                }
                out.write(part1.toByteArray(Charsets.UTF_8))
                out.write(part2.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            conn.disconnect()
            val uploadedBytes = script.toByteArray(Charsets.UTF_8).size
            val parsedJson = try { JSONObject(resp) } catch (_: Exception) { null }
            val cfSuccess = (code in 200..299) && (parsedJson?.optBoolean("success", false) == true)
            uiHandler.post {
                if (cfSuccess && parsedJson != null) {
                    dirtyPaths.remove(CF_WORKER_VIRTUAL_PATH)
                    renderTabs()
                    val resObj = parsedJson.optJSONObject("result")
                    val resId = resObj?.optString("id", "").orEmpty().ifBlank { cfg.scriptName }
                    val etag = resObj?.optString("etag", "").orEmpty().take(16)
                    val modifiedOn = resObj?.optString("modified_on", "").orEmpty()
                    val msgArr = parsedJson.optJSONArray("messages")
                    val detail = buildString {
                        append("Status CF: success = true (HTTP ").append(code).append(")\n")
                        append("Worker: ").append(resId).append("\n")
                        append("Ukuran: ").append(uploadedBytes).append(" bytes\n")
                        if (etag.isNotEmpty()) append("ETag: ").append(etag).append("\n")
                        if (modifiedOn.isNotEmpty()) append("Updated: ").append(modifiedOn)
                        if (msgArr != null && msgArr.length() > 0) {
                            append("\n\nCatatan CF:\n")
                            for (i in 0 until msgArr.length().coerceAtMost(5)) {
                                val mo = msgArr.optJSONObject(i)
                                append("- ").append(mo?.optString("message") ?: msgArr.optString(i)).append("\n")
                            }
                        }
                    }.trim()
                    AlertDialog.Builder(this@deployCfWorkerScript)
                        .setTitle("Deploy Dikonfirmasi CF")
                        .setMessage(detail)
                        .setPositiveButton("OK", null)
                        .show()
                } else {
                    val errDetail = buildString {
                        append("HTTP ").append(code)
                        val errArr = parsedJson?.optJSONArray("errors")
                        if (errArr != null && errArr.length() > 0) {
                            append("\n\nError Cloudflare:\n")
                            for (i in 0 until errArr.length().coerceAtMost(8)) {
                                val eo = errArr.optJSONObject(i)
                                if (eo != null) {
                                    append("[").append(eo.optInt("code")).append("] ")
                                    append(eo.optString("message")).append("\n")
                                } else {
                                    append(errArr.optString(i)).append("\n")
                                }
                            }
                        } else {
                            append("\n\n").append(resp.take(1200))
                        }
                    }.trim()
                    AlertDialog.Builder(this@deployCfWorkerScript)
                        .setTitle("Deploy Gagal (HTTP $code)")
                        .setMessage(errDetail)
                        .setPositiveButton("Tutup", null)
                        .show()
                }
            }
        } catch (e: Exception) {
            uiHandler.post {
                Toast.makeText(this@deployCfWorkerScript, "Error Deploy: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }.start()
}
