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



// --- GithubBuildManager.kt (ekstensi MainActivity) ---


internal fun MainActivity.loadGhConfig(): GhConfig {
    val raw = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_GH_CONFIG, "{}") ?: "{}"
    return try {
        val o = JSONObject(raw)
        GhConfig(
            owner = o.optString("owner", "Afifsuda").ifBlank { "Afifsuda" },
            repo = o.optString("repo", "my-android-app").ifBlank { "my-android-app" },
            branch = activeBranch.ifBlank { o.optString("branch", "nativeide").ifBlank { "nativeide" } },
            token = SecureTokenStore.decrypt(o.optString("token", ""))
        )
    } catch (_: Exception) {
        GhConfig("Afifsuda", "my-android-app", activeBranch.ifBlank { "nativeide" }, "")
    }
}

internal fun MainActivity.saveGhConfig(cfg: GhConfig) {
    val o = JSONObject().apply {
        put("owner", cfg.owner.trim().ifBlank { "Afifsuda" })
        put("repo", cfg.repo.trim().ifBlank { "my-android-app" })
        put("branch", cfg.branch.trim().ifBlank { activeBranch })
        put("token", SecureTokenStore.encrypt(cfg.token.trim()))
    }
    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit().putString(KEY_GH_CONFIG, o.toString()).apply()
}

internal fun MainActivity.buildBuildPanelAndGhModal() {
    // Floating Build Progress Panel (#build-panel)
    val panelWidth = (resources.configuration.screenWidthDp - 24).coerceAtMost(416).coerceAtLeast(260)
    buildPanel = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBox(bgCard(), borderColor(), 16, 1)
        elevation = dp(12).toFloat()
        visibility = View.GONE
    }
    val bpHead = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(8), dp(10), dp(8))
        setBackgroundColor(if (isDark) Color.parseColor("#22272E") else Color.parseColor("#F8FAFC"))
    }
    buildStatusDot = View(this).apply {
        background = roundedBox(Color.parseColor("#94A3B8"), Color.TRANSPARENT, 999, 0)
    }
    buildTitleText = TextView(this).apply {
        text = "GitHub Actions Build"
        textSize = 12f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }
    buildReleasesBtn = TextView(this).apply {
        text = "Releases"
        textSize = 10.5f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = roundedBox(Color.parseColor("#2563EB"), Color.TRANSPARENT, 999, 0)
        setPadding(dp(8), dp(3), dp(8), dp(3))
        visibility = View.GONE
        setOnClickListener {
            val cfg = loadGhConfig()
            val url = "https://github.com/${cfg.owner}/${cfg.repo}/releases"
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {
                Toast.makeText(this@buildBuildPanelAndGhModal, url, Toast.LENGTH_SHORT).show()
            }
        }
    }
    buildCopyErrorBtn = TextView(this).apply {
        text = "Copy Error"
        textSize = 10.5f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = roundedBox(Color.parseColor("#E11D48"), Color.TRANSPARENT, 999, 0)
        setPadding(dp(8), dp(3), dp(8), dp(3))
        visibility = View.GONE
        setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Build Error", lastBuildErrorText))
            Toast.makeText(this@buildBuildPanelAndGhModal, "Error disalin", Toast.LENGTH_SHORT).show()
        }
    }
    val bpClose = TextView(this).apply {
        text = "×"
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(textMuted())
        setOnClickListener {
            pollRunnable?.let { uiHandler.removeCallbacks(it) }
            pollRunnable = null
            buildPanel.visibility = View.GONE
        }
    }
    bpHead.addView(buildStatusDot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) })
    bpHead.addView(buildTitleText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
    buildDownloadApkBtn = TextView(this).apply {
        text = "Download APK"
        textSize = 10.5f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = roundedBox(Color.parseColor("#059669"), Color.TRANSPARENT, 999, 0)
        setPadding(dp(8), dp(3), dp(8), dp(3))
        visibility = View.GONE
        setOnClickListener {
            if (lastReleaseApkUrl.isNotEmpty()) {
                downloadApkToFolder(lastReleaseApkUrl, releaseFolderForTemplate(activeTemplateId), lastReleaseApkName)
            }
        }
    }
    bpHead.addView(buildDownloadApkBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    bpHead.addView(buildReleasesBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    bpHead.addView(buildCopyErrorBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    bpHead.addView(bpClose, LinearLayout.LayoutParams(dp(24), dp(24)))

    val bpDivider = View(this).apply { setBackgroundColor(if (isDark) Color.parseColor("#373E47") else Color.parseColor("#F1F5F9")) }
    val bpScroll = MaxHeightScrollView(this, dp(220))
    buildLogText = TextView(this).apply {
        textSize = 11f
        typeface = monoFont
        setTextColor(textSub())
        setBackgroundColor(bgBase())
        setPadding(dp(12), dp(10), dp(12), dp(10))
        setTextIsSelectable(true)
    }
    bpScroll.addView(buildLogText, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    buildPanel.addView(bpHead)
    buildPanel.addView(bpDivider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
    buildPanel.addView(bpScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    editorScreen.addView(buildPanel, FrameLayout.LayoutParams(
        dp(panelWidth),
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
    ).apply { bottomMargin = dp(72) })

    // GitHub Settings Modal (#github-modal)
    ghModalOverlay = FrameLayout(this).apply {
        setBackgroundColor(Color.parseColor("#660F172A"))
        elevation = dp(20).toFloat()
        visibility = View.GONE
        isClickable = true
        isFocusable = true
        setOnClickListener { ghModalOverlay.visibility = View.GONE }
    }
    val modalWidth = (resources.configuration.screenWidthDp - 32).coerceAtMost(384).coerceAtLeast(260)
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBox(bgCard(), borderColor(), 16, 1)
        elevation = dp(24).toFloat()
        setPadding(dp(16), dp(16), dp(16), dp(16))
        isClickable = true
        setOnClickListener { /* consume tap inside card */ }
    }

    // Modal Header
    val mHead = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    mHead.addView(TextView(this).apply {
        text = "Pengaturan GitHub Actions"
        textSize = 14f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    mHead.addView(TextView(this).apply {
        text = "×"
        textSize = 18f
        gravity = Gravity.CENTER
        setTextColor(textMuted())
        setOnClickListener { ghModalOverlay.visibility = View.GONE }
    }, LinearLayout.LayoutParams(dp(28), dp(28)))
    card.addView(mHead, lpMatchWrap(0, 0, 0, 12))

    fun makeFieldLabel(title: String, hintNote: String? = null): TextView {
        return TextView(this).apply {
            text = if (hintNote == null) title else "$title $hintNote"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textSub())
        }
    }
    fun makeInput(hintText: String, mono: Boolean = false, readOnly: Boolean = false): EditText {
        return EditText(this).apply {
            hint = hintText
            textSize = 12f
            if (mono) typeface = monoFont
            setTextColor(if (readOnly) textSub() else textPrimary())
            setHintTextColor(textMuted())
            background = roundedBox(if (readOnly) bgSubtle() else bgBase(), borderColor(), 8, 1)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            isSingleLine = true
            if (readOnly) {
                isFocusable = false
                isCursorVisible = false
                keyListener = null
            }
        }
    }

    // Row: Username & Nama Repo
    val ownerRepoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val ownerCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    ownerCol.addView(makeFieldLabel("Username"), lpMatchWrap(0, 0, 0, 4))
    ghOwnerInput = makeInput("Afifsuda")
    ownerCol.addView(ghOwnerInput, lpMatchWrap(0, 0, 0, 0))

    val repoCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    repoCol.addView(makeFieldLabel("Nama Repo"), lpMatchWrap(0, 0, 0, 4))
    ghRepoInput = makeInput("my-android-app")
    repoCol.addView(ghRepoInput, lpMatchWrap(0, 0, 0, 0))

    ownerRepoRow.addView(ownerCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
    ownerRepoRow.addView(repoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
    card.addView(ownerRepoRow, lpMatchWrap(0, 0, 0, 10))

    // Branch (readonly)
    card.addView(makeFieldLabel("Branch", "(diatur saat buat projek)"), lpMatchWrap(0, 0, 0, 4))
    ghBranchInput = makeInput("nativeide", mono = true, readOnly = true)
    card.addView(ghBranchInput, lpMatchWrap(0, 0, 0, 10))

    // PAT input + Lihat + Salin
    card.addView(makeFieldLabel("Personal Access Token (PAT)"), lpMatchWrap(0, 0, 0, 4))
    val patRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    var patVisible = false
    ghTokenInput = makeInput("ghp_xxxxxxxxxxxx", mono = true).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        typeface = monoFont
    }
    val togglePatBtn = TextView(this).apply {
        text = "Lihat"
        textSize = 10f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textBody())
        background = roundedBox(if (isDark) Color.parseColor("#373E47") else Color.parseColor("#F1F5F9"), borderColor(), 8, 1)
        setPadding(dp(8), dp(7), dp(8), dp(7))
        setOnClickListener {
            patVisible = !patVisible
            val sel = ghTokenInput.selectionEnd.coerceAtLeast(0)
            ghTokenInput.inputType = if (patVisible) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            ghTokenInput.typeface = monoFont
            ghTokenInput.setSelection(sel.coerceIn(0, ghTokenInput.text.length))
            text = if (patVisible) "Tutup" else "Lihat"
        }
    }
    val copyPatBtn = TextView(this).apply {
        text = "Salin"
        textSize = 10f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textBody())
        background = roundedBox(if (isDark) Color.parseColor("#373E47") else Color.parseColor("#F1F5F9"), borderColor(), 8, 1)
        setPadding(dp(8), dp(7), dp(8), dp(7))
        setOnClickListener {
            val tok = ghTokenInput.text.toString().trim()
            if (tok.isNotEmpty()) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("GitHub PAT", tok))
                Toast.makeText(this@buildBuildPanelAndGhModal, "PAT disalin", Toast.LENGTH_SHORT).show()
            }
        }
    }
    patRow.addView(ghTokenInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
    patRow.addView(togglePatBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    patRow.addView(copyPatBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    card.addView(patRow, lpMatchWrap(0, 0, 0, 4))

    card.addView(TextView(this).apply {
        text = "Tersimpan lokal di perangkat (SharedPreferences), tidak dikirim ke mana pun selain api.github.com."
        textSize = 10f
        setTextColor(textMuted())
    }, lpMatchWrap(0, 0, 0, 12))

    // Action Buttons Row: Pull | Commit   ...   Simpan
    val btnRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val pullBtn = TextView(this).apply {
        text = "Pull"
        textSize = 12f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
        background = roundedBox(bgSubtle(), borderColor(), 999, 1)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setOnClickListener {
            val cfg = GhConfig(ghOwnerInput.text.toString().trim(), ghRepoInput.text.toString().trim(), ghBranchInput.text.toString().trim(), ghTokenInput.text.toString().trim())
            saveGhConfig(cfg)
            ghModalOverlay.visibility = View.GONE
            pullFromGithub(cfg)
        }
    }
    val commitsBtn = TextView(this).apply {
        text = "Commit"
        textSize = 12f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
        background = roundedBox(bgSubtle(), borderColor(), 999, 1)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setOnClickListener {
            val cfg = GhConfig(ghOwnerInput.text.toString().trim(), ghRepoInput.text.toString().trim(), ghBranchInput.text.toString().trim(), ghTokenInput.text.toString().trim())
            saveGhConfig(cfg)
            ghModalOverlay.visibility = View.GONE
            fetchRecentCommits(cfg)
        }
    }
    val saveCfgBtn = TextView(this).apply {
        text = "Simpan"
        textSize = 12f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = roundedBox(accentBlue(), Color.TRANSPARENT, 999, 0)
        setPadding(dp(14), dp(6), dp(14), dp(6))
        setOnClickListener {
            val cfg = GhConfig(ghOwnerInput.text.toString().trim(), ghRepoInput.text.toString().trim(), ghBranchInput.text.toString().trim(), ghTokenInput.text.toString().trim())
            saveGhConfig(cfg)
            ghModalOverlay.visibility = View.GONE
            Toast.makeText(this@buildBuildPanelAndGhModal, "Pengaturan GitHub disimpan", Toast.LENGTH_SHORT).show()
        }
    }
    val leftBtns = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(pullBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        addView(commitsBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    btnRow.addView(leftBtns, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    btnRow.addView(saveCfgBtn)
    card.addView(btnRow, lpMatchWrap(0, 0, 0, 10))

    // Sync Folder HP (SAF ↔ IDE)
    val safSyncBtn = TextView(this).apply {
        text = "Sync Folder HP (SAF ↔ IDE)"
        textSize = 12f
        gravity = Gravity.CENTER
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
        background = roundedBox(bgSubtle(), borderColor(), 999, 1)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setOnClickListener {
            if (activeTreeUriStr.isEmpty()) {
                Toast.makeText(this@buildBuildPanelAndGhModal, "Project ini belum terhubung ke folder HP (SAF)", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            ghModalOverlay.visibility = View.GONE
            syncFromSafAsync(showToast = true) { _ ->
                syncAllFilesToSaf(activeTreeUriStr)
            }
        }
    }
    card.addView(safSyncBtn, lpMatchWrap(0, 0, 0, 8))

    // MCP AI Server (Cloudflare D1 Relay)
    val mcpDivider = View(this).apply {
        setBackgroundColor(borderColor())
    }
    card.addView(mcpDivider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
        setMargins(0, dp(2), 0, dp(10))
    })
    card.addView(makeFieldLabel("MCP AI Relay", "(Cloudflare D1)"), lpMatchWrap(0, 0, 0, 6))
    mcpUrlInput = makeInput("https://kotlinrustide-mcp.xxx.workers.dev", mono = true)
    card.addView(mcpUrlInput, lpMatchWrap(0, 0, 0, 6))

    val mcpTokRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    var mcpTokVisible = false
    mcpTokenInput = makeInput("MCP_TOKEN rahasia", mono = true).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        typeface = monoFont
    }
    val toggleMcpTokBtn = TextView(this).apply {
        text = "Lihat"
        textSize = 10f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textBody())
        background = roundedBox(if (isDark) Color.parseColor("#373E47") else Color.parseColor("#F1F5F9"), borderColor(), 8, 1)
        setPadding(dp(8), dp(7), dp(8), dp(7))
        setOnClickListener {
            mcpTokVisible = !mcpTokVisible
            val sel = mcpTokenInput.selectionEnd.coerceAtLeast(0)
            mcpTokenInput.inputType = if (mcpTokVisible) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            mcpTokenInput.typeface = monoFont
            mcpTokenInput.setSelection(sel.coerceIn(0, mcpTokenInput.text.length))
            text = if (mcpTokVisible) "Tutup" else "Lihat"
        }
    }
    mcpTokRow.addView(mcpTokenInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
    mcpTokRow.addView(toggleMcpTokBtn)
    card.addView(mcpTokRow, lpMatchWrap(0, 0, 0, 6))

    mcpDeviceNameInput = makeInput("Nama HP (misal: HP Utama / HP Kamera)")
    card.addView(mcpDeviceNameInput, lpMatchWrap(0, 0, 0, 6))

    mcpProjectIdInput = makeInput("ID Project Sync (misal: rumah-cam)", mono = true)
    card.addView(mcpProjectIdInput, lpMatchWrap(0, 0, 0, 4))

    mcpDeviceIdLabel = TextView(this).apply {
        text = "ID Perangkat: -"
        textSize = 10f
        typeface = monoFont
        setTextColor(textMuted())
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }
    card.addView(mcpDeviceIdLabel, lpMatchWrap(0, 0, 0, 4))

    mcpOnlineLabel = TextView(this).apply {
        text = "Online: -"
        textSize = 10f
        setTextColor(textMuted())
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }
    card.addView(mcpOnlineLabel, lpMatchWrap(0, 0, 0, 8))

    val mcpCtrlRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    mcpStatusLabel = TextView(this).apply {
        text = "Status: Nonaktif"
        textSize = 10.5f
        setTextColor(textMuted())
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }
    mcpToggleBtn = TextView(this).apply {
        text = "MCP: OFF"
        textSize = 11f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
        background = roundedBox(bgSubtle(), borderColor(), 999, 1)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setOnClickListener {
            val u = mcpUrlInput.text.toString().trim().trimEnd('/')
            val t = mcpTokenInput.text.toString().trim()
            val dName = mcpDeviceNameInput.text.toString().trim()
            val pId = mcpProjectIdInput.text.toString().trim()
            saveMcpConfig(u, t, dName, pId)
            if (mcpPollingActive) {
                stopMcpPolling()
                Toast.makeText(this@buildBuildPanelAndGhModal, "MCP dimatikan", Toast.LENGTH_SHORT).show()
            } else {
                if (u.isEmpty() || t.isEmpty()) {
                    Toast.makeText(this@buildBuildPanelAndGhModal, "Isi Worker URL & MCP Token dulu", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                startMcpPolling()
                Toast.makeText(this@buildBuildPanelAndGhModal, "MCP diaktifkan", Toast.LENGTH_SHORT).show()
            }
        }
    }
    mcpCtrlRow.addView(mcpStatusLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
    mcpCtrlRow.addView(mcpToggleBtn)
    card.addView(mcpCtrlRow, lpMatchWrap(0, 0, 0, 10))

    // Reset ke Template Bawaan
    val resetBtn = TextView(this).apply {
        text = "Reset ke Template Bawaan"
        textSize = 11f
        setTypeface(null, Typeface.BOLD)
        setTextColor(dangerText())
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setOnClickListener {
            AlertDialog.Builder(this@buildBuildPanelAndGhModal)
                .setTitle("Reset Projek?")
                .setMessage("Semua file lokal di projek ini akan dikembalikan ke template bawaan.")
                .setPositiveButton("Reset") { _, _ ->
                    ghModalOverlay.visibility = View.GONE
                    resetProjectToTemplateDefault()
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }
    card.addView(resetBtn, lpMatchWrap(0, 0, 0, 0))

    val modalScroll = MaxHeightScrollView(this, (resources.displayMetrics.heightPixels * 0.84f).toInt()).apply {
        isVerticalScrollBarEnabled = false
    }
    modalScroll.addView(card, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ))
    ghModalOverlay.addView(modalScroll, FrameLayout.LayoutParams(
        dp(modalWidth),
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.CENTER
    ))
    editorScreen.addView(ghModalOverlay, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    ))
}

internal fun MainActivity.openGhModal() {
    val cfg = loadGhConfig()
    ghOwnerInput.setText(cfg.owner)
    ghRepoInput.setText(cfg.repo)
    ghBranchInput.setText(cfg.branch)
    ghTokenInput.setText(cfg.token)
    if (_isInit_mcpUrlInput() && _isInit_mcpTokenInput()) {
        val mcp = loadMcpConfig()
        mcpUrlInput.setText(mcp.url)
        mcpTokenInput.setText(mcp.token)
        if (_isInit_mcpDeviceNameInput()) mcpDeviceNameInput.setText(mcp.deviceName)
        if (_isInit_mcpProjectIdInput()) mcpProjectIdInput.setText(mcp.projectId)
        if (_isInit_mcpDeviceIdLabel()) mcpDeviceIdLabel.text = "ID Perangkat: ${mcp.deviceId}"
        refreshMcpUi()
    }
    ghModalOverlay.visibility = View.VISIBLE
    ghModalOverlay.bringToFront()
    ghModalOverlay.requestLayout()
}

internal fun MainActivity.setBuildStatus(state: String, title: String) {
    buildTitleText.text = title
    val dotColor = when (state) {
        "running" -> "#F59E0B"
        "success" -> "#10B981"
        "error" -> "#F43F5E"
        else -> "#94A3B8"
    }
    buildStatusDot.background = roundedBox(Color.parseColor(dotColor), Color.TRANSPARENT, 999, 0)
}

internal fun MainActivity.appendBuildLog(line: String) {
    val cur = buildLogText.text.toString()
    buildLogText.text = if (cur.isEmpty()) line else "$cur\n$line"
}

internal fun MainActivity.ghApiCall(cfg: GhConfig, endpoint: String, method: String = "GET", bodyJson: String? = null): String {
    val url = URL("https://api.github.com$endpoint")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 15000
        readTimeout = 20000
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        if (cfg.token.isNotEmpty()) {
            setRequestProperty("Authorization", "Bearer ${cfg.token}")
        }
        if (bodyJson != null) {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
    }
    if (bodyJson != null) {
        conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }
    }
    val code = conn.responseCode
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
    conn.disconnect()
    if (code !in 200..299) {
        throw RuntimeException("GitHub API $code: ${resp.take(220)}")
    }
    return resp
}

internal fun MainActivity.fetchRecentCommits(cfg: GhConfig) {
    if (cfg.token.isEmpty()) {
        openGhModal()
        Toast.makeText(this, "Isi PAT GitHub terlebih dahulu", Toast.LENGTH_SHORT).show()
        return
    }
    buildPanel.visibility = View.VISIBLE
    buildReleasesBtn.visibility = View.GONE
    buildCopyErrorBtn.visibility = View.GONE
    buildLogText.text = "Memuat riwayat commit ${cfg.owner}/${cfg.repo} (${cfg.branch})..."
    setBuildStatus("running", "Riwayat Commit")

    Thread {
        try {
            val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
            val raw = ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/commits?sha=$brEnc&per_page=10")
            val arr = JSONArray(raw)
            val sb = StringBuilder()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val sha = item.optString("sha").take(7)
                val msg = item.optJSONObject("commit")?.optString("message")?.lines()?.firstOrNull() ?: ""
                val date = item.optJSONObject("commit")?.optJSONObject("author")?.optString("date")?.take(16)?.replace('T', ' ') ?: ""
                sb.append("$sha · $date\n  $msg\n\n")
            }
            val textOut = if (sb.isEmpty()) "Belum ada commit di branch ini." else sb.toString().trim()
            uiHandler.post {
                setBuildStatus("success", "Commit (${arr.length()} terbaru)")
                buildLogText.text = textOut
            }
        } catch (e: Exception) {
            val err = e.message ?: "Gagal memuat commit"
            uiHandler.post {
                lastBuildErrorText = err
                setBuildStatus("error", "Gagal Memuat Commit")
                buildLogText.text = err
                buildCopyErrorBtn.visibility = View.VISIBLE
            }
        }
    }.start()
}

internal fun MainActivity.pullFromGithub(cfg: GhConfig) {
    if (cfg.token.isEmpty()) {
        openGhModal()
        Toast.makeText(this, "Isi PAT GitHub terlebih dahulu", Toast.LENGTH_SHORT).show()
        return
    }
    buildPanel.visibility = View.VISIBLE
    buildReleasesBtn.visibility = View.GONE
    buildCopyErrorBtn.visibility = View.GONE
    buildLogText.text = "Menarik file dari ${cfg.owner}/${cfg.repo} (${cfg.branch})..."
    setBuildStatus("running", "Pull dari GitHub...")

    Thread {
        try {
            val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
            val treeJson = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/trees/$brEnc?recursive=1"))
            val treeArr = treeJson.optJSONArray("tree") ?: JSONArray()
            val blobs = mutableListOf<String>()
            for (i in 0 until treeArr.length()) {
                val obj = treeArr.optJSONObject(i) ?: continue
                if (obj.optString("type") == "blob") {
                    val p = obj.optString("path")
                    if (!Regex("\\.(png|jpg|jpeg|gif|webp|ico|apk|aab|zip|so|jar|ttf|otf)$", RegexOption.IGNORE_CASE).containsMatchIn(p)) {
                        blobs.add(p)
                    }
                }
            }
            var pulled = 0
            for (p in blobs.take(40)) {
                try {
                    val cObj = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/contents/$p?ref=$brEnc"))
                    val b64 = cObj.optString("content").replace("\n", "")
                    if (b64.isNotEmpty()) {
                        val decoded = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
                        NativeCore.nativeCreateFile(p)
                        NativeCore.nativeWriteFile(p, decoded)
                        pulled++
                    }
                } catch (_: Exception) {}
            }
            uiHandler.post {
                projectFolders.clear()
                NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }.forEach { fp ->
                    val parts = fp.split('/')
                    if (parts.size > 1) {
                        var acc = ""
                        for (k in 0 until parts.size - 1) {
                            acc = if (acc.isEmpty()) parts[k] else "$acc/${parts[k]}"
                            projectFolders.add(acc)
                            expandedFolders.add(acc)
                        }
                    }
                }
                setBuildStatus("success", "Pull Selesai ($pulled file)")
                appendBuildLog("✓ $pulled file berhasil ditarik ke Rust Core.")
                renderFileTree()
                if (activePath.isNotBlank()) openFile(activePath)
                if (activeTreeUriStr.isNotEmpty()) syncAllFilesToSaf(activeTreeUriStr)
            }
        } catch (e: Exception) {
            val err = e.message ?: "Gagal Pull"
            uiHandler.post {
                lastBuildErrorText = err
                setBuildStatus("error", "Pull Gagal")
                buildLogText.text = err
                buildCopyErrorBtn.visibility = View.VISIBLE
            }
        }
    }.start()
}

internal fun MainActivity.simpleHash(str: String): String {
    var h = 5381L
    for (ch in str) {
        h = ((h shl 5) + h) xor ch.code.toLong()
    }
    return "${(h and 0xFFFFFFFFL).toString(36)}:${str.length}"
}

internal fun MainActivity.loadSyncCache(): JSONObject {
    val raw = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_GH_SYNC_CACHE, "{}") ?: "{}"
    return try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
}

internal fun MainActivity.saveSyncCache(obj: JSONObject) {
    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit().putString(KEY_GH_SYNC_CACHE, obj.toString()).apply()
}

internal fun MainActivity.ensureBranchExists(cfg: GhConfig) {
    val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
    try {
        ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/ref/heads/$brEnc")
        return
    } catch (e: Exception) {
        if (!(e.message ?: "").contains("404")) throw e
    }
    uiHandler.post { appendBuildLog("Branch \"${cfg.branch}\" belum ada, membuat dari main...") }
    val baseRef = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/ref/heads/main"))
    val baseSha = baseRef.optJSONObject("object")?.optString("sha") ?: throw RuntimeException("Gagal membaca SHA main")
    val body = JSONObject().apply {
        put("ref", "refs/heads/${cfg.branch}")
        put("sha", baseSha)
    }
    ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/refs", "POST", body.toString())
    uiHandler.post { appendBuildLog("✓ Branch \"${cfg.branch}\" berhasil dibuat dari main") }
}

internal fun MainActivity.pollLatestWorkflowRun(cfg: GhConfig, previousRunId: Long) {
    pollRunnable?.let { uiHandler.removeCallbacks(it) }
    var attempts = 0
    val tick = object : Runnable {
        override fun run() {
            attempts++
            Thread {
                try {
                    val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
                    val raw = ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/runs?branch=$brEnc&per_page=1&_t=${System.currentTimeMillis()}")
                    val run = JSONObject(raw).optJSONArray("workflow_runs")?.optJSONObject(0)
                    val runId = run?.optLong("id", -1L) ?: -1L
                    if (run == null || (previousRunId > 0L && runId == previousRunId)) {
                        uiHandler.post {
                            setBuildStatus("running", "Menunggu run baru mulai...")
                            if (attempts < 40) uiHandler.postDelayed(this, 3500L)
                        }
                        return@Thread
                    }
                    val runNum = run.optInt("run_number", 0)
                    val status = run.optString("status")
                    val conclusion = run.optString("conclusion")
                    val htmlUrl = run.optString("html_url")

                    val jobsRaw = ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/runs/$runId/jobs")
                    val job = JSONObject(jobsRaw).optJSONArray("jobs")?.optJSONObject(0)
                    val steps = job?.optJSONArray("steps")
                    val logSb = StringBuilder("Run #$runNum — ${cfg.owner}/${cfg.repo} (${cfg.branch})")
                    if (steps != null) {
                        for (i in 0 until steps.length()) {
                            val s = steps.optJSONObject(i) ?: continue
                            val sc = s.optString("conclusion")
                            val ss = s.optString("status")
                            val icon = when {
                                sc == "success" -> "✓"
                                sc == "failure" -> "✗"
                                ss == "in_progress" -> "…"
                                else -> "·"
                            }
                            logSb.append("\n$icon ${s.optString("name")} (${if (sc.isNotEmpty()) sc else ss})")
                        }
                    }
                    val renderedLog = logSb.toString()

                    if (status == "completed") {
                        if (conclusion == "success") {
                            var apkUrl = ""
                            try {
                                val rel = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/releases/latest?_t=${System.currentTimeMillis()}"))
                                val assets = rel.optJSONArray("assets")
                                if (assets != null) {
                                    for (k in 0 until assets.length()) {
                                        val a = assets.optJSONObject(k) ?: continue
                                        if (a.optString("name").lowercase().endsWith(".apk")) {
                                            apkUrl = a.optString("browser_download_url")
                                            break
                                        }
                                    }
                                }
                            } catch (_: Exception) {}
                            uiHandler.post {
                                setBuildStatus("success", "Build APK Selesai!")
                                buildLogText.text = renderedLog + "\n\n🎉 Build sukses!" + if (apkUrl.isNotEmpty()) " Klik \"Download APK\" di atas." else " Klik \"Releases\" untuk unduh APK."
                                if (apkUrl.isNotEmpty()) {
                                    lastReleaseApkUrl = apkUrl
                                    val safeName = activeProjectName.replace(Regex("[^a-zA-Z0-9_-]"), "").ifBlank { releaseFolderForTemplate(activeTemplateId) }
                                    lastReleaseApkName = "$safeName-r$runNum.apk"
                                    buildDownloadApkBtn.visibility = View.VISIBLE
                                    downloadApkToFolder(apkUrl, releaseFolderForTemplate(activeTemplateId), lastReleaseApkName)
                                }
                            }
                        } else {
                            uiHandler.post {
                                setBuildStatus("error", "Build Gagal ($conclusion)")
                                buildLogText.text = renderedLog
                                lastBuildErrorText = "GitHub Actions ${cfg.owner}/${cfg.repo} Run #$runNum gagal ($conclusion):\n$renderedLog\nLink: $htmlUrl"
                                buildCopyErrorBtn.visibility = View.VISIBLE
                            }
                        }
                        return@Thread
                    }

                    uiHandler.post {
                        setBuildStatus("running", "Build berjalan ($status)...")
                        buildLogText.text = renderedLog
                        if (attempts < 90) uiHandler.postDelayed(this, 4000L)
                    }
                } catch (e: Exception) {
                    val msg = e.message ?: "Polling gagal"
                    uiHandler.post {
                        if (attempts < 90) {
                            uiHandler.postDelayed(this, 5000L)
                        } else {
                            setBuildStatus("error", "Polling Gagal")
                            appendBuildLog("✗ $msg")
                        }
                    }
                }
            }.start()
        }
    }
    pollRunnable = tick
    uiHandler.postDelayed(tick, 2000L)
}

internal fun MainActivity.runGithubBuild() {
    val cfg = loadGhConfig()
    if (cfg.token.isEmpty()) {
        openGhModal()
        Toast.makeText(this, "Isi PAT GitHub untuk Build APK", Toast.LENGTH_SHORT).show()
        return
    }
    pollRunnable?.let { uiHandler.removeCallbacks(it) }
    saveCurrentFile(silent = true)
    lastReleaseApkUrl = ""
    buildPanel.visibility = View.VISIBLE
    buildPanel.bringToFront()
    buildDownloadApkBtn.visibility = View.GONE
    buildReleasesBtn.visibility = View.VISIBLE
    buildCopyErrorBtn.visibility = View.GONE
    buildLogText.text = "Menyinkronkan file ke ${cfg.owner}/${cfg.repo} (${cfg.branch})..."
    setBuildStatus("running", "Menyinkronkan ke GitHub...")

    Thread {
        try {
            if (activeTreeUriStr.isNotEmpty()) {
                val pulledFromSaf = syncFromSafBlocking(activeTreeUriStr, showToast = false)
                if (pulledFromSaf > 0) {
                    uiHandler.post {
                        buildLogText.text = "$pulledFromSaf file diperbarui dari folder HP, lanjut push ke ${cfg.owner}/${cfg.repo} (${cfg.branch})..."
                    }
                }
            }
            ensureBranchExists(cfg)
            val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
            val prevRunId = try {
                val prevRaw = ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/runs?branch=$brEnc&per_page=1&_t=${System.currentTimeMillis()}")
                JSONObject(prevRaw).optJSONArray("workflow_runs")?.optJSONObject(0)?.optLong("id", -1L) ?: -1L
            } catch (_: Exception) { -1L }

            val allCache = loadSyncCache()
            val repoKey = "${cfg.owner}/${cfg.repo}@${cfg.branch}"
            val repoCache = allCache.optJSONObject(repoKey) ?: JSONObject()

            val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
            val localSet = files.toSet()

            // Fetch live remote tree so we NEVER trust stale local cache or leave deleted files behind
            val refObj = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/ref/heads/$brEnc"))
            val baseCommitSha = refObj.getJSONObject("object").getString("sha")
            val commitObj = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/commits/$baseCommitSha"))
            val baseTreeSha = commitObj.getJSONObject("tree").getString("sha")
            val remoteTreeObj = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/trees/$baseTreeSha?recursive=1"))
            val remoteArr = remoteTreeObj.optJSONArray("tree") ?: JSONArray()
            val remoteBlobMap = mutableMapOf<String, String>()
            for (i in 0 until remoteArr.length()) {
                val item = remoteArr.optJSONObject(i) ?: continue
                if (item.optString("type") == "blob") {
                    remoteBlobMap[item.optString("path")] = item.optString("sha")
                }
            }
            val stalePaths = remoteBlobMap.keys.filter { it !in localSet }

            val treeArr = JSONArray()
            val newRepoCache = JSONObject()
            var pushed = 0
            var skipped = 0
            for (fp in files) {
                val content = NativeCore.nativeReadFile(fp)
                val hash = simpleHash(content)
                val cachedObj = repoCache.optJSONObject(fp)
                val cachedHash = cachedObj?.optString("hash") ?: ""
                val cachedSha = cachedObj?.optString("sha") ?: ""
                val remoteSha = remoteBlobMap[fp]
                val blobSha: String
                if (cachedHash == hash && cachedSha.isNotEmpty() && remoteSha == cachedSha) {
                    blobSha = cachedSha
                    skipped++
                } else {
                    val blobBody = JSONObject().apply {
                        put("content", content)
                        put("encoding", "utf-8")
                    }
                    val blobResp = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/blobs", "POST", blobBody.toString()))
                    blobSha = blobResp.getString("sha")
                    pushed++
                }
                treeArr.put(JSONObject().apply {
                    put("path", fp)
                    put("mode", "100644")
                    put("type", "blob")
                    put("sha", blobSha)
                })
                newRepoCache.put(fp, JSONObject().apply {
                    put("hash", hash)
                    put("sha", blobSha)
                })
            }

            if (pushed > 0 || stalePaths.isNotEmpty()) {
                uiHandler.post {
                    appendBuildLog("⚡ Mirror overwrite: $pushed diubah, ${stalePaths.size} dihapus, $skipped tetap")
                }
                // NO base_tree -> 100% exact mirror overwrite of the branch (all stale files wiped atomically!)
                val treeBody = JSONObject().apply {
                    put("tree", treeArr)
                }
                val newTreeSha = JSONObject(
                    ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/trees", "POST", treeBody.toString())
                ).getString("sha")

                val newCommitBody = JSONObject().apply {
                    put("message", "chore: exact mirror sync from NativeIDE ($pushed updated, ${stalePaths.size} removed)")
                    put("tree", newTreeSha)
                    put("parents", JSONArray().put(baseCommitSha))
                }
                val newCommitSha = JSONObject(
                    ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/commits", "POST", newCommitBody.toString())
                ).getString("sha")

                val updateRefBody = JSONObject().put("sha", newCommitSha)
                ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/refs/heads/$brEnc", "PATCH", updateRefBody.toString())

                allCache.put(repoKey, newRepoCache)
                saveSyncCache(allCache)
                uiHandler.post {
                    appendBuildLog("✓ Repo ditimpa total (${newCommitSha.take(7)}): $pushed upload, ${stalePaths.size} sisa dihapus, $skipped cache")
                    setBuildStatus("running", "Memicu workflow GitHub Actions...")
                }
            } else {
                allCache.put(repoKey, newRepoCache)
                saveSyncCache(allCache)
                uiHandler.post {
                    appendBuildLog("📦 Repo sudah persis sama dengan HP (0 berubah, 0 sisa)")
                    setBuildStatus("running", "Memicu workflow GitHub Actions...")
                }
            }
            var dispatchOk = false
            try {
                val dispatchBody = JSONObject().put("ref", cfg.branch).toString()
                ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/workflows/build-apk.yml/dispatches", "POST", dispatchBody)
                dispatchOk = true
                uiHandler.post { appendBuildLog("🚀 Workflow build-apk.yml dipicu (${cfg.branch})") }
            } catch (de: Exception) {
                val dMsg = de.message ?: "gagal dispatch"
                uiHandler.post { appendBuildLog("⚠ Dispatch gagal: $dMsg") }
            }
            uiHandler.post {
                setBuildStatus("running", if (dispatchOk) "Menunggu workflow berjalan..." else "Cek run terakhir...")
            }
            pollLatestWorkflowRun(cfg, if (dispatchOk || pushed > 0) prevRunId else -1L)
        } catch (e: Exception) {
            val err = e.message ?: "Gagal Build/Sync"
            uiHandler.post {
                lastBuildErrorText = err
                setBuildStatus("error", "Sync/Build Gagal")
                appendBuildLog("✗ $err")
                buildCopyErrorBtn.visibility = View.VISIBLE
            }
        }
    }.start()
}

// ==================== NATIVE SYNTAX HIGHLIGHTING (GitHub Light / Dark Dimmed) ====================
