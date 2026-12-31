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


// --- StartMenuManager.kt (ekstensi MainActivity) ---


internal fun MainActivity.loadProjects(): JSONArray {
    return ProjectStorage.load(this, PREFS_NAME, KEY_PROJECTS)
}

internal fun MainActivity.saveProjects(arr: JSONArray) {
    ProjectStorage.save(this, arr)
}

internal fun MainActivity.formatShortDate(ts: Long): String {
    return try {
        SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(ts))
    } catch (_: Exception) {
        ""
    }
}

// ==================== 4-STEP START MENU (#project-picker) ====================

internal fun MainActivity.buildStartMenu() {
    startScreen = FrameLayout(this).apply {
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (isDark) intArrayOf(
                Color.parseColor("#1C2128"),
                Color.parseColor("#22272E"),
                Color.parseColor("#182232")
            ) else intArrayOf(
                Color.parseColor("#F8FAFC"),
                Color.parseColor("#EFF6FF"),
                Color.parseColor("#E0E7FF")
            )
        )
    }

    // Scroll container dengan clipChildren/clipToPadding false agar shadow card tidak terpotong
    val scroll = ScrollView(this).apply {
        isFillViewport = true
        clipChildren = false
        clipToPadding = false
    }
    val centerWrap = FrameLayout(this).apply {
        clipChildren = false
        clipToPadding = false
        setPadding(dp(16), dp(24), dp(16), dp(24))
    }

    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBox(bgCard(), borderColor(), 16, 1)
        setPadding(dp(18), dp(18), dp(18), dp(18))
        elevation = dp(8).toFloat()
        clipChildren = false
        clipToPadding = false
    }

    // Subtle theme toggle corner button inside Start Menu
    val themeBtn = TextView(this).apply {
        text = if (isDark) "☀" else "☾"
        textSize = 14f
        setTextColor(textSub())
        gravity = Gravity.CENTER
        background = roundedBox(bgCard(), borderColor(), 999, 1)
        elevation = dp(3).toFloat()
        attachFloatPressFeedback(this, 3f)
        setOnClickListener { toggleTheme() }
    }

    buildStepHome()
    buildStepOpen()
    buildStepTemplates()
    buildStepConfig()

    card.addView(stepHomeView)
    card.addView(stepOpenView)
    card.addView(stepTemplatesView)
    card.addView(stepConfigView)

    val cardLp = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.CENTER
    )
    centerWrap.addView(card, cardLp)
    scroll.addView(centerWrap, ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    ))

    startScreen.addView(scroll, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    ))
    startScreen.addView(themeBtn, FrameLayout.LayoutParams(
        dp(36),
        dp(36),
        Gravity.TOP or Gravity.END
    ).apply {
        topMargin = dp(16)
        rightMargin = dp(16)
    })

    rootFrame.addView(startScreen, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    ))
}

// Step 0: Home (Buat Projek / Buka Projek)

internal fun MainActivity.buildStepHome() {
    stepHomeView = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }

    val headerTitle = TextView(this).apply {
        text = "Mulai"
        textSize = 15f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
        gravity = Gravity.CENTER
    }
    val headerSub = TextView(this).apply {
        text = "Pilih buat baru atau lanjutkan projek tersimpan"
        textSize = 11f
        setTextColor(textMuted())
        gravity = Gravity.CENTER
        setPadding(0, dp(2), 0, dp(12))
    }

    // Persis Tailwind grid-cols-1 sm:grid-cols-2 (vertikal di HP, 2 kolom di layar >= 640dp)
    val isWide = resources.configuration.screenWidthDp >= 640
    val btnGrid = LinearLayout(this).apply {
        orientation = if (isWide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }

    // Card: Buat Projek
    val newBtn = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedBox(accentBlueSoft(), accentBlueBorder(), 12, 1)
        setPadding(dp(10), dp(10), dp(10), dp(10))
        elevation = dp(3).toFloat()
        attachFloatPressFeedback(this, 3f)
        setOnClickListener { showStartMenuStep("templates") }
    }
    val plusIcon = FrameLayout(this).apply {
        background = roundedBox(accentBlue(), accentBlue(), 999, 0)
        addView(VectorIconView(this@buildStepHome, "plus", Color.WHITE), FrameLayout.LayoutParams(
            dp(16), dp(16), Gravity.CENTER
        ))
    }
    val newTexts = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(9), 0, 0, 0)
    }
    newTexts.addView(TextView(this).apply {
        text = "Buat Projek"
        textSize = 12f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
    })
    newTexts.addView(TextView(this).apply {
        text = "Kotlin, Flutter, Rust, atau Web"
        textSize = 10f
        setTextColor(textSub())
    })
    newBtn.addView(plusIcon, LinearLayout.LayoutParams(dp(34), dp(34)))
    newBtn.addView(newTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

    // Card: Buka Projek
    val openBtn = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedBox(bgSubtle(), borderColor(), 12, 1)
        setPadding(dp(10), dp(10), dp(10), dp(10))
        elevation = dp(3).toFloat()
        attachFloatPressFeedback(this, 3f)
        setOnClickListener { showStartMenuStep("open") }
    }
    val folderIcon = FrameLayout(this).apply {
        background = roundedBox(bgSoftHover(), bgSoftHover(), 999, 0)
        addView(VectorIconView(this@buildStepHome, "folder", textPrimary()), FrameLayout.LayoutParams(
            dp(16), dp(16), Gravity.CENTER
        ))
    }
    val openTexts = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(9), 0, dp(4), 0)
    }
    openTexts.addView(TextView(this).apply {
        text = "Buka Projek"
        textSize = 12f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
    })
    openTexts.addView(TextView(this).apply {
        text = "Lanjutkan projek tersimpan"
        textSize = 10f
        setTextColor(textSub())
    })
    homeProjectCount = TextView(this).apply {
        text = "0"
        textSize = 10f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textBody())
        background = roundedBox(bgSoftHover(), bgSoftHover(), 999, 0)
        setPadding(dp(6), dp(2), dp(6), dp(2))
    }
    openBtn.addView(folderIcon, LinearLayout.LayoutParams(dp(34), dp(34)))
    openBtn.addView(openTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    openBtn.addView(homeProjectCount)

    if (isWide) {
        btnGrid.addView(newBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(4)
        })
        btnGrid.addView(openBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(4)
        })
    } else {
        btnGrid.addView(newBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(8)
        })
        btnGrid.addView(openBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    stepHomeView.addView(headerTitle)
    stepHomeView.addView(headerSub)
    stepHomeView.addView(btnGrid)
}

// Step Open: Daftar Projek Tersimpan

internal fun MainActivity.buildStepOpen() {
    stepOpenView = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        clipChildren = true
        clipToPadding = true
    }

    stepOpenView.addView(buildStepHeader("Projek Terbaru", "Belum lama ini disimpan") {
        showStartMenuStep("home")
    })

    val listScroll = MaxHeightScrollView(this, dp(264)).apply {
        isVerticalScrollBarEnabled = false
        clipChildren = true
        clipToPadding = true
    }
    openProjectList = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = true
        clipToPadding = true
        setPadding(dp(4), dp(8), dp(4), dp(8))
    }
    listScroll.addView(openProjectList, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ))
    stepOpenView.addView(listScroll, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ))
}

// Step 1: Pilih Template

internal fun MainActivity.buildStepTemplates() {
    stepTemplatesView = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        clipChildren = false
        clipToPadding = false
    }

    stepTemplatesView.addView(
        buildStepHeader("Pilih Template", "Lanjut isi nama aplikasi & paket") {
            showStartMenuStep("home")
        }
    )

    // 2x2 Grid for Umum, Flutter, Rust, Web
    val row1 = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        clipChildren = false
        clipToPadding = false
    }
    val row2 = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        clipChildren = false
        clipToPadding = false
    }

    val mainFour = templates.take(4)
    row1.addView(buildTemplateTile(mainFour[0]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
    row1.addView(buildTemplateTile(mainFour[1]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
    row2.addView(buildTemplateTile(mainFour[2]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
    row2.addView(buildTemplateTile(mainFour[3]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })

    stepTemplatesView.addView(row1, lpMatchWrap(0, 12, 0, 8))
    stepTemplatesView.addView(row2, lpMatchWrap(0, 0, 0, 8))

    // Full-width Indigo cards: Build CloudIDE APK & Build Native IDE APK (Kotlin + Rust)
    // Template wrapper APK disembunyikan saat berjalan di dalam NativeIDE APK
}

internal fun MainActivity.buildTemplateIconView(templateId: String, sizeDp: Int): ImageView {
    val resId = when (templateId) {
        "flutter" -> R.drawable.ic_flutter
        "rust", "kotlinrustide" -> R.drawable.ic_rust
        "web", "webviewide" -> R.drawable.ic_html5
        else -> R.drawable.ic_kotlin
    }
    return ImageView(this).apply {
        setImageResource(resId)
        scaleType = ImageView.ScaleType.FIT_CENTER
        if ((templateId == "rust" || templateId == "kotlinrustide") && isDark) {
            setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }
}

internal fun MainActivity.buildTemplateTile(tpl: TemplateDef): LinearLayout {
    val accent = Color.parseColor(tpl.accentHex)
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = roundedBox(bgSubtle(), borderColor(), 12, 1)
        setPadding(dp(8), dp(10), dp(8), dp(10))
        elevation = dp(5).toFloat()
        attachFloatPressFeedback(this, 5f)
        setOnClickListener { openTemplateConfig(tpl) }

        addView(buildTemplateIconView(tpl.id, 36))
        addView(TextView(this@buildTemplateTile).apply {
            text = tpl.title
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
        })
        addView(TextView(this@buildTemplateTile).apply {
            text = tpl.branch
            textSize = 10f
            setTextColor(textMuted())
            gravity = Gravity.CENTER
        })
    }
}

internal fun MainActivity.buildWideTemplateTile(tpl: TemplateDef, subtitle: String): LinearLayout {
    return LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedBox(accentIndigoSoft(), accentIndigoBorder(), 12, 1)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        elevation = dp(5).toFloat()
        attachFloatPressFeedback(this, 5f)
        setOnClickListener { openTemplateConfig(tpl) }

        val badge = buildTemplateIconView(tpl.id, 28)
        val texts = LinearLayout(this@buildWideTemplateTile).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        texts.addView(TextView(this@buildWideTemplateTile).apply {
            text = tpl.title
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accentIndigoText())
        })
        texts.addView(TextView(this@buildWideTemplateTile).apply {
            text = subtitle
            textSize = 10f
            setTextColor(textSub())
        })

        addView(badge, LinearLayout.LayoutParams(dp(28), dp(28)))
        addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
}

// Step 2: Konfigurasi Project

internal fun MainActivity.buildStepConfig() {
    stepConfigView = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        clipChildren = false
        clipToPadding = false
    }

    val headerRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val backBtn = FrameLayout(this).apply {
        background = roundedBox(Color.TRANSPARENT, Color.TRANSPARENT, 999, 0)
        addView(VectorIconView(this@buildStepConfig, "back", textSub()), FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        setOnClickListener { showStartMenuStep("templates") }
    }
    cfgTitle = TextView(this).apply {
        text = "Konfigurasi Project"
        textSize = 14f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
        setPadding(dp(6), 0, 0, 0)
    }
    headerRow.addView(backBtn, LinearLayout.LayoutParams(dp(28), dp(28)))
    headerRow.addView(cfgTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    stepConfigView.addView(headerRow, lpMatchWrap(0, 0, 0, 10))

    // Nama Aplikasi & Nama Paket
    cfgAppNameInput = buildLabeledInput(stepConfigView, "Nama Aplikasi", "MyAndroidApp", mono = false)
    cfgPkgInput = buildLabeledInput(stepConfigView, "Nama Paket", "com.example.myapp", mono = true)

    // Row: Lokasi Project + Pilih | Branch GitHub
    val locBranchRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        clipChildren = false
        clipToPadding = false
    }

    val locWrap = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    locWrap.addView(TextView(this).apply {
        text = "Lokasi Project"
        textSize = 11f
        setTextColor(textSub())
        setPadding(0, 0, 0, dp(4))
    })
    val locInputRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    cfgLocInput = EditText(this).apply {
        hint = "projects/umum"
        textSize = 12f
        typeface = monoFont
        setTextColor(textPrimary())
        setHintTextColor(textMuted())
        background = roundedBox(bgCard(), borderColor(), 10, 1)
        elevation = dp(2).toFloat()
        setPadding(dp(8), dp(7), dp(8), dp(7))
        isSingleLine = true
    }
    val pickLocBtn = TextView(this).apply {
        text = "Pilih"
        textSize = 11f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
        background = roundedBox(bgCard(), borderColor(), 10, 1)
        elevation = dp(3).toFloat()
        attachFloatPressFeedback(this, 3f)
        setPadding(dp(10), dp(7), dp(10), dp(7))
        setOnClickListener {
            try {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                startActivityForResult(intent, REQ_PICK_FOLDER)
            } catch (_: Exception) {
                Toast.makeText(this@buildStepConfig, "Pemilih folder tidak tersedia", Toast.LENGTH_SHORT).show()
            }
        }
    }
    locInputRow.addView(cfgLocInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
    locInputRow.addView(pickLocBtn)
    locWrap.addView(locInputRow)

    val branchWrap = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    branchWrap.addView(TextView(this).apply {
        text = "Branch GitHub"
        textSize = 11f
        setTextColor(textSub())
        setPadding(0, 0, 0, dp(4))
    })
    cfgBranchInput = EditText(this).apply {
        hint = "main"
        textSize = 12f
        typeface = monoFont
        setTextColor(textPrimary())
        setHintTextColor(textMuted())
        background = roundedBox(bgCard(), borderColor(), 10, 1)
        elevation = dp(2).toFloat()
        setPadding(dp(10), dp(7), dp(10), dp(7))
        isSingleLine = true
    }
    branchWrap.addView(cfgBranchInput)

    locBranchRow.addView(locWrap, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { marginEnd = dp(6) })
    locBranchRow.addView(branchWrap, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    stepConfigView.addView(locBranchRow, lpMatchWrap(0, 0, 0, 8))

    // Inline Error
    cfgErrorText = TextView(this).apply {
        textSize = 11f
        setTextColor(dangerText())
        visibility = View.GONE
        setPadding(0, 0, 0, dp(6))
    }
    stepConfigView.addView(cfgErrorText)

    // Action row (Buat Project)
    val actionRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        clipChildren = false
        clipToPadding = false
    }
    val createBtn = TextView(this).apply {
        text = "Buat Project"
        textSize = 12.5f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = roundedBox(accentBlue(), accentBlue(), 999, 0)
        elevation = dp(5).toFloat()
        attachFloatPressFeedback(this, 5f)
        setPadding(dp(16), dp(9), dp(16), dp(9))
        setOnClickListener { applyNewProjectConfig() }
    }
    actionRow.addView(createBtn)
    stepConfigView.addView(actionRow, lpMatchWrap(0, 4, 0, 0))
}

internal fun MainActivity.buildLabeledInput(parent: LinearLayout, label: String, hintText: String, mono: Boolean): EditText {
    parent.addView(TextView(this).apply {
        text = label
        textSize = 11f
        setTextColor(textSub())
        setPadding(0, 0, 0, dp(4))
    })
    val input = EditText(this).apply {
        hint = hintText
        textSize = 12f
        if (mono) typeface = monoFont
        setTextColor(textPrimary())
        setHintTextColor(textMuted())
        background = roundedBox(bgCard(), borderColor(), 10, 1)
        elevation = dp(2).toFloat()
        setPadding(dp(10), dp(7), dp(10), dp(7))
        isSingleLine = true
    }
    parent.addView(input, lpMatchWrap(0, 0, 0, 8))
    return input
}

internal fun MainActivity.buildStepHeader(title: String, subtitle: String?, onBack: () -> Unit): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val backBtn = FrameLayout(this).apply {
        background = roundedBox(Color.TRANSPARENT, Color.TRANSPARENT, 999, 0)
        addView(VectorIconView(this@buildStepHeader, "back", textSub()), FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        setOnClickListener { onBack() }
    }
    val texts = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(6), 0, 0, 0)
    }
    texts.addView(TextView(this).apply {
        text = title
        textSize = 14f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
    })
    if (!subtitle.isNullOrEmpty()) {
        texts.addView(TextView(this).apply {
            text = subtitle
            textSize = 10f
            setTextColor(textMuted())
        })
    }
    row.addView(backBtn, LinearLayout.LayoutParams(dp(28), dp(28)))
    row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    return row
}

internal fun MainActivity.attachFloatPressFeedback(view: View, baseElevationDp: Float) {
    val baseElev = dp(baseElevationDp.toInt()).toFloat()
    val pressedElev = dp((baseElevationDp * 0.4f).toInt().coerceAtLeast(1)).toFloat()
    view.setOnTouchListener { v, ev ->
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.animate()
                    .scaleX(0.96f)
                    .scaleY(0.96f)
                    .translationZ(pressedElev - baseElev)
                    .setDuration(110L)
                    .start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationZ(0f)
                    .setDuration(160L)
                    .start()
            }
        }
        false
    }
}

internal fun MainActivity.showStartMenuStep(step: String) {
    currentStartStep = step
    startScreen.visibility = View.VISIBLE
    editorScreen.visibility = View.GONE

    val target = when (step) {
        "open" -> stepOpenView
        "templates" -> stepTemplatesView
        "config" -> stepConfigView
        else -> stepHomeView
    }

    listOf(stepHomeView, stepOpenView, stepTemplatesView, stepConfigView).forEach { v ->
        v.animate().cancel()
        if (v === target) {
            v.alpha = 0f
            v.translationY = 0f
            v.scaleX = 0.97f
            v.scaleY = 0.97f
            v.visibility = View.VISIBLE
            v.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(180L)
                .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                .start()
        } else {
            v.visibility = View.GONE
            v.alpha = 1f
            v.translationY = 0f
            v.scaleX = 1f
            v.scaleY = 1f
        }
    }

    if (step == "home") {
        homeProjectCount.text = loadProjects().length().toString()
    } else if (step == "open") {
        renderSavedProjectsList()
    }
    if (step != "config") {
        cfgErrorText.visibility = View.GONE
    }
}

internal fun MainActivity.openTemplateConfig(tpl: TemplateDef) {
    pendingTemplate = tpl
    cfgTitle.text = "Konfigurasi ${tpl.badge}"
    cfgAppNameInput.setText(tpl.defaultAppName)
    cfgPkgInput.setText(tpl.defaultPkg)
    cfgLocInput.setText(tpl.defaultLoc)
    cfgBranchInput.setText(tpl.branch)
    cfgErrorText.visibility = View.GONE
    showStartMenuStep("config")
}

internal fun MainActivity.starterFilesForTemplate(tplId: String, appName: String, pkg: String): Map<String, String> {
    val assetKey = when (tplId) {
        "flutter" -> "flutter"
        "rust" -> "rust"
        "web" -> "web"
        else -> "kotlin"
    }
    val (defaultApp, defaultPkg) = when (assetKey) {
        "flutter" -> "MyFlutterApp" to "com.example.my_flutter_app"
        "rust" -> "MyRustApp" to "com.example.rustapp"
        "web" -> "MyWebApp" to "com.example.webapp"
        else -> "MyAndroidApp" to "com.example.app"
    }
    val defaultPkgPath = defaultPkg.replace('.', '/')
    val newPkgPath = pkg.replace('.', '/')
    val result = linkedMapOf<String, String>()
    try {
        val rawJson = assets.open("templates/$assetKey.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val obj = JSONObject(rawJson)
        val keys = obj.keys()
        while (keys.hasNext()) {
            val origPath = keys.next()
            val origContent = obj.optString(origPath, "")
            val mappedPath = origPath.replace(defaultPkgPath, newPkgPath)
            var mappedContent = origContent
                .replace(defaultPkg, pkg)
                .replace(defaultApp, appName)
            if (assetKey == "flutter") {
                val dartName = appName.lowercase().replace(Regex("[^a-z0-9_]"), "_").ifBlank { "my_flutter_app" }
                mappedContent = mappedContent.replace("name: my_flutter_app", "name: $dartName")
            }
            result[mappedPath] = mappedContent
        }
    } catch (_: Exception) {
        result["README.md"] = "# $appName\nTemplate asset templates/$assetKey.json gagal dimuat.\n"
    }
    return result
}

internal fun MainActivity.loadProjectIntoRust(filesObj: JSONObject?, fallbackTplId: String, appName: String, pkg: String): String {
    NativeCore.nativeClearFiles()
    var firstPath = ""
    if (filesObj != null && filesObj.length() > 0) {
        val existingKeys = mutableSetOf<String>()
        val keys = filesObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            existingKeys.add(k)
            NativeCore.nativeWriteFile(k, filesObj.optString(k, ""))
            if (firstPath.isEmpty()) firstPath = k
        }
        // Hormati daftar file tersimpan: jangan hidupkan kembali file template yang sudah dihapus user
    } else {
        val defaults = starterFilesForTemplate(fallbackTplId, appName, pkg)
        for ((p, c) in defaults) {
            NativeCore.nativeWriteFile(p, c)
            if (firstPath.isEmpty()) firstPath = p
        }
    }
    return firstPath.ifEmpty { "src/lib.rs" }
}

internal fun MainActivity.persistActiveFileToSavedProject(path: String, content: String) {
    if (activeProjectId.isEmpty()) return
    val arr = loadProjects()
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        if (obj.optString("id") == activeProjectId) {
            val filesObj = obj.optJSONObject("files") ?: JSONObject()
            filesObj.put(path, content)
            obj.put("files", filesObj)
            if (activeTreeUriStr.isNotEmpty()) obj.put("treeUri", activeTreeUriStr)
            obj.put("updatedAt", System.currentTimeMillis())
            saveProjects(arr)
            return
        }
    }
}

internal fun MainActivity.applyNewProjectConfig() {
    val appName = cfgAppNameInput.text.toString().trim()
    val pkg = cfgPkgInput.text.toString().trim()
    val loc = cfgLocInput.text.toString().trim().ifEmpty { pendingTemplate.defaultLoc }
    val branch = cfgBranchInput.text.toString().trim().ifEmpty { pendingTemplate.branch }
    val minSdk = "30"

    if (appName.isEmpty()) {
        cfgErrorText.text = "Nama aplikasi tidak boleh kosong."
        cfgErrorText.visibility = View.VISIBLE
        cfgAppNameInput.requestFocus()
        return
    }
    // Validasi nama paket langsung di Rust Core!
    if (!NativeCore.nativeValidatePackage(pkg)) {
        cfgErrorText.text = "Nama paket tidak valid. Gunakan huruf kecil & titik, contoh: com.example.myapp"
        cfgErrorText.visibility = View.VISIBLE
        cfgPkgInput.requestFocus()
        return
    }

    val projId = "proj_${System.currentTimeMillis()}"
    val starter = starterFilesForTemplate(pendingTemplate.id, appName, pkg)
    val filesJson = JSONObject()
    starter.forEach { (p, c) -> filesJson.put(p, c) }

    val entry = JSONObject()
        .put("id", projId)
        .put("type", pendingTemplate.id)
        .put("badge", pendingTemplate.badge)
        .put("accentHex", pendingTemplate.accentHex)
        .put("appName", appName)
        .put("packageName", pkg)
        .put("location", loc)
        .put("branch", branch)
        .put("minSdk", minSdk)
        .put("treeUri", activeTreeUriStr)
        .put("updatedAt", System.currentTimeMillis())
        .put("files", filesJson)

    val arr = loadProjects()
    arr.put(entry)
    saveProjects(arr)

    val pickedUriOnCreate = activeTreeUriStr
    enterEditorForProject(entry)
    if (pickedUriOnCreate.isNotEmpty()) {
        syncAllFilesToSaf(pickedUriOnCreate)
    }
}

internal fun MainActivity.renderSavedProjectsList() {
    openProjectList.removeAllViews()
    val arr = loadProjects()
    if (arr.length() == 0) {
        openProjectList.addView(TextView(this).apply {
            text = "Belum ada projek tersimpan. Pilih Buat Projek dulu."
            textSize = 12f
            setTextColor(textMuted())
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(24), dp(12), dp(24))
        })
        return
    }

    for (i in arr.length() - 1 downTo 0) {
        val obj = arr.optJSONObject(i) ?: continue
        val appName = obj.optString("appName", "Project")
        val pkg = obj.optString("packageName", "-")
        val rawLocation = obj.optString("location", "").trim()
        val rawTreeUri = obj.optString("treeUri", "").trim()
        val displayLocation = when {
            rawLocation.isNotEmpty() -> rawLocation
            rawTreeUri.isNotEmpty() -> Uri.decode(rawTreeUri).substringAfterLast(':').ifBlank { rawTreeUri }
            else -> "-"
        }.replace("/storage/emulated/0", "/0").replace("primary:", "/0/")
        val updatedAt = obj.optLong("updatedAt", 0L)
        val accentHex = obj.optString("accentHex", "#2563EB")
        val projId = obj.optString("id", "")

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBox(bgCard(), borderColor(), 12, 1)
            elevation = dp(2).toFloat()
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        val icon = buildTemplateIconView(obj.optString("type", "kotlin"), 28)

        attachFloatPressFeedback(row, 3f)
        row.setOnClickListener { enterEditorForProject(obj) }
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
            setOnClickListener { enterEditorForProject(obj) }
        }
        info.addView(TextView(this).apply {
            text = appName
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
        })
        info.addView(TextView(this).apply {
            text = pkg
            textSize = 10f
            typeface = monoFont
            setTextColor(textSub())
        })
        info.addView(TextView(this).apply {
            text = displayLocation
            textSize = 10f
            typeface = monoFont
            setTextColor(textMuted())
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        })

        // 2-tap inline Hapus -> Yakin?
        var armed = false
        var resetTask: Runnable? = null
        val delBtn = TextView(this).apply {
            text = "Hapus"
            textSize = 10.5f
            setTextColor(dangerText())
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        delBtn.setOnClickListener {
            if (armed) {
                resetTask?.let { uiHandler.removeCallbacks(it) }
                val next = JSONArray()
                for (j in 0 until arr.length()) {
                    val item = arr.optJSONObject(j) ?: continue
                    if (item.optString("id") != projId) next.put(item)
                }
                try { File(filesDir, "web_static/${projId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}").deleteRecursively() } catch (_: Exception) {}
                saveProjects(next)
                homeProjectCount.text = next.length().toString()
                renderSavedProjectsList()
            } else {
                armed = true
                delBtn.text = "Yakin?"
                delBtn.setTypeface(null, Typeface.BOLD)
                resetTask = Runnable {
                    armed = false
                    delBtn.text = "Hapus"
                    delBtn.setTypeface(null, Typeface.NORMAL)
                }
                uiHandler.postDelayed(resetTask!!, 3000)
            }
        }

        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        rightCol.addView(TextView(this).apply {
            text = formatShortDate(updatedAt)
            textSize = 9.5f
            setTextColor(textMuted())
            setPadding(dp(4), 0, dp(4), dp(6))
        })
        rightCol.addView(delBtn)

        row.addView(icon, LinearLayout.LayoutParams(dp(30), dp(30)))
        row.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(rightCol, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        openProjectList.addView(row, lpMatchWrap(2, 0, 2, 8))
    }
}

internal fun MainActivity.enterEditorForProject(entry: JSONObject) {
    activeProjectId = entry.optString("id", "")
    activeTemplateId = entry.optString("type", "kotlinrustide")
    activeBadge = entry.optString("badge", "NativeIDE")
    activeProjectName = entry.optString("appName", "MyNativeProject")
    val pkg = entry.optString("packageName", "com.example.app")
    activePackageName = pkg
    activeBranch = entry.optString("branch", "nativeide").ifBlank { "nativeide" }
    activeTreeUriStr = entry.optString("treeUri", "")
    val firstPath = loadProjectIntoRust(entry.optJSONObject("files"), activeTemplateId, activeProjectName, pkg)

    dirtyPaths.clear()
    projectFolders.clear()
    expandedFolders.clear()
    creatingItemParent = null
    renamingPath = null
    val loadedFiles = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
    for (fp in loadedFiles) {
        val parts = fp.split('/')
        if (parts.size > 1) {
            var acc = ""
            for (i in 0 until parts.size - 1) {
                acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
                projectFolders.add(acc)
                expandedFolders.add(acc)
            }
        }
    }
    openTabs.clear()
    openTabs.add(firstPath)
    activePath = firstPath

    projectLabel.text = activeProjectName.uppercase()
    if (activeTreeUriStr.isNotEmpty()) syncFromSafAsync(showToast = true)
    projectBadgeBtn.text = activeBadge
    isExplorerOpen = false
    explorerDrawer.visibility = View.GONE
    menuButton.text = "="
    menuButton.background = roundedBox(bgCard(), borderColor(), 999, 1)
    menuButton.setTextColor(textBody())

    startScreen.visibility = View.GONE
    editorScreen.visibility = View.VISIBLE
    openFile(firstPath)
    if (::previewBtnWrap.isInitialized) {
        previewBtnWrap.visibility = if (activeTemplateId == "web") View.VISIBLE else View.GONE
    }
    renderFileTree()
    renderTabs()
}

// ==================== NATIVE EDITOR SCREEN ====================
