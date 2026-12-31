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



// --- FileTreeManager.kt (ekstensi MainActivity) ---


internal fun MainActivity.buildFileTreeModel(): TreeNode {
    val root = TreeNode("", "", true)
    fun ensureFolder(folderPath: String): TreeNode {
        if (folderPath.isEmpty()) return root
        val parts = folderPath.split('/')
        var current = root
        var acc = ""
        for (part in parts) {
            if (part.isEmpty()) continue
            acc = if (acc.isEmpty()) part else "$acc/$part"
            val existing = current.children[part]
            current = if (existing != null && existing.isFolder) {
                existing
            } else {
                val created = TreeNode(part, acc, true)
                current.children[part] = created
                created
            }
        }
        return current
    }
    projectFolders.forEach { ensureFolder(it) }
    val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
    for (fp in files) {
        val parts = fp.split('/')
        val fileName = parts.last()
        val folderPath = if (parts.size > 1) parts.dropLast(1).joinToString("/") else ""
        val parent = ensureFolder(folderPath)
        parent.children[fileName] = TreeNode(fileName, fp, false)
    }
    return root
}

internal fun MainActivity.detachActiveInlineInput() {
    activeInlineInput?.let { et ->
        et.onFocusChangeListener = null
        et.setOnEditorActionListener(null)
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        et.windowToken?.let { tok -> imm?.hideSoftInputFromWindow(tok, 0) }
    }
    activeInlineInput = null
}

internal fun MainActivity.startCreateItem(parentPath: String, type: String) {
    detachActiveInlineInput()
    if (parentPath.isNotEmpty()) expandedFolders.add(parentPath)
    creatingItemParent = parentPath
    creatingItemType = type
    renamingPath = null
    renderFileTree()
}

internal fun MainActivity.showInlineInputRow(parentPath: String, depth: Int): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(depth * 12 + 4), dp(2), dp(4), dp(2))
    }
    val expectedType = creatingItemType
    val input = EditText(this).apply {
        hint = if (expectedType == "folder") "nama-folder" else "NamaFile.kt"
        textSize = 12f
        setTextColor(textPrimary())
        setHintTextColor(textMuted())
        background = roundedBox(bgBase(), Color.parseColor("#60A5FA"), 6, 1)
        setPadding(dp(6), dp(3), dp(6), dp(3))
        isSingleLine = true
        imeOptions = EditorInfo.IME_ACTION_DONE
        includeFontPadding = false
    }
    activeInlineInput = input

    var committed = false
    fun commit() {
        if (committed || activeInlineInput !== input) return
        committed = true
        input.onFocusChangeListener = null
        input.setOnEditorActionListener(null)
        val rawName = input.text.toString().trim().trim('/')
        creatingItemParent = null
        activeInlineInput = null
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        input.windowToken?.let { tok -> imm?.hideSoftInputFromWindow(tok, 0) }

        fileTreeContainer.post {
            if (rawName.isEmpty()) {
                renderFileTree()
                return@post
            }
            val fullPath = if (parentPath.isEmpty()) rawName else "$parentPath/$rawName"
            if (expectedType == "folder") {
                projectFolders.add(fullPath)
                expandedFolders.add(fullPath)
                renderFileTree()
            } else {
                val existingFiles = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                if (!existingFiles.contains(fullPath)) {
                    val created = NativeCore.nativeCreateFile(fullPath)
                    if (created) {
                        NativeCore.nativeWriteFile(fullPath, "")
                        persistActiveFileToSavedProject(fullPath, "")
                    }
                }
                openFile(fullPath)
            }
        }
    }
    input.setOnEditorActionListener { _, actionId, _ ->
        if (actionId == EditorInfo.IME_ACTION_DONE) {
            commit()
            true
        } else false
    }
    input.setOnFocusChangeListener { _, hasFocus ->
        if (!hasFocus && !isRenderingTree && activeInlineInput === input && input.isAttachedToWindow) {
            commit()
        }
    }
    row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    row.post {
        if (activeInlineInput === input && input.isAttachedToWindow) {
            input.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }
    return row
}

internal fun MainActivity.applyRenameItem(oldPath: String, newNameRaw: String, isFolder: Boolean) {
    val cleanName = newNameRaw.trim().trim('/')
    if (cleanName.isEmpty()) return
    val parent = if (oldPath.contains('/')) oldPath.substringBeforeLast('/') else ""
    val newPath = if (parent.isEmpty()) cleanName else "$parent/$cleanName"
    if (newPath == oldPath) return

    if (!isFolder) {
        val content = NativeCore.nativeReadFile(oldPath)
        if (!NativeCore.nativeCreateFile(newPath)) return
        NativeCore.nativeWriteFile(newPath, content)
        NativeCore.nativeDeleteFile(oldPath)
        if (activeTreeUriStr.isNotEmpty()) {
            syncSingleFileToSaf(newPath, content)
            deletePathFromSaf(oldPath)
        }
        val idx = openTabs.indexOf(oldPath)
        if (idx != -1) openTabs[idx] = newPath
        if (activePath == oldPath) activePath = newPath
        if (dirtyPaths.remove(oldPath)) dirtyPaths.add(newPath)
    } else {
        val oldPrefix = "$oldPath/"
        val newPrefix = "$newPath/"
        projectFolders.remove(oldPath)
        projectFolders.add(newPath)
        val subFolders = projectFolders.filter { it.startsWith(oldPrefix) }
        subFolders.forEach {
            projectFolders.remove(it)
            projectFolders.add(newPrefix + it.removePrefix(oldPrefix))
        }
        if (expandedFolders.remove(oldPath)) expandedFolders.add(newPath)
        val allFiles = NativeCore.nativeGetFileList().lines().filter { it.startsWith(oldPrefix) }
        for (fp in allFiles) {
            val target = newPrefix + fp.removePrefix(oldPrefix)
            val content = NativeCore.nativeReadFile(fp)
            if (NativeCore.nativeCreateFile(target)) {
                NativeCore.nativeWriteFile(target, content)
                NativeCore.nativeDeleteFile(fp)
                if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(target, content)
                val ti = openTabs.indexOf(fp)
                if (ti != -1) openTabs[ti] = target
                if (activePath == fp) activePath = target
            }
        }
        if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(oldPath)
    }
    persistAllFilesToSavedProject()
    renderTabs()
    renderFileTree()
}

internal fun MainActivity.deleteTreeItem(path: String, isFolder: Boolean) {
    if (!isFolder) {
        NativeCore.nativeDeleteFile(path)
        if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(path)
        dirtyPaths.remove(path)
        if (openTabs.size > 1 && openTabs.contains(path)) {
            closeTab(path)
        } else {
            openTabs.remove(path)
            val fallback = NativeCore.nativeGetFileList().lines().firstOrNull { it.isNotBlank() }
            if (fallback != null) openFile(fallback)
        }
    } else {
        val prefix = "$path/"
        projectFolders.remove(path)
        projectFolders.removeAll { it.startsWith(prefix) }
        expandedFolders.remove(path)
        val toDel = NativeCore.nativeGetFileList().lines().filter { it.startsWith(prefix) }
        for (fp in toDel) {
            NativeCore.nativeDeleteFile(fp)
            dirtyPaths.remove(fp)
            openTabs.remove(fp)
        }
        if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(path)
        if (openTabs.isEmpty()) {
            val fallback = NativeCore.nativeGetFileList().lines().firstOrNull { it.isNotBlank() }
            if (fallback != null) {
                openFile(fallback)
            }
        } else if (!openTabs.contains(activePath)) {
            openFile(openTabs[0])
        }
    }
    persistAllFilesToSavedProject()
    renderTabs()
    renderFileTree()
    updateLineNumbers()
}

internal fun MainActivity.showDeleteConfirmDialog(path: String, isFolder: Boolean) {
    val dialog = Dialog(this)
    dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
    val dangerColor = Color.parseColor(if (isDark) "#F87171" else "#DC2626")
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBox(bgCard(), borderColor(), 20, 1)
        setPadding(dp(20), dp(18), dp(20), dp(16))
        elevation = 0f
    }
    val fileName = path.substringAfterLast('/')
    card.addView(TextView(this).apply {
        text = "Hapus $fileName?"
        textSize = 15f
        typeface = uiFont
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(textPrimary())
    })
    card.addView(TextView(this).apply {
        text = if (isFolder) "Folder dan seluruh isinya akan dihapus dari proyek." else "File akan dihapus permanen dari proyek dan folder."
        textSize = 12f
        typeface = uiFont
        setTextColor(textMuted())
        setPadding(0, dp(6), 0, dp(16))
    })
    val btnRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
    }
    val cancelBtn = TextView(this).apply {
        text = "Batal"
        textSize = 13f
        typeface = uiFont
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(textBody())
        gravity = Gravity.CENTER
        background = roundedBox(bgSoftHover(), Color.TRANSPARENT, 12, 0)
        setPadding(dp(16), dp(9), dp(16), dp(9))
        setOnClickListener { dialog.dismiss() }
    }
    val deleteBtn = TextView(this).apply {
        text = "Delete"
        textSize = 13f
        typeface = uiFont
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        background = roundedBox(dangerColor, Color.TRANSPARENT, 12, 0)
        setPadding(dp(16), dp(9), dp(16), dp(9))
        setOnClickListener {
            dialog.dismiss()
            deleteTreeItem(path, isFolder)
        }
    }
    btnRow.addView(cancelBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        marginEnd = dp(8)
    })
    btnRow.addView(deleteBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    card.addView(btnRow)

    dialog.setContentView(card)
    dialog.window?.apply {
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        decorView.setPadding(0, 0, 0, 0)
        setDimAmount(0.30f)
        setLayout(dp(276), ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    dialog.show()
}

internal fun MainActivity.showItemContextMenu(path: String, isFolder: Boolean) {
    val dialog = Dialog(this)
    dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
    val dangerColor = Color.parseColor(if (isDark) "#F87171" else "#DC2626")
    val cardBg = if (isDark) Color.parseColor("#1C2128") else Color.WHITE
    val pillBg = if (isDark) Color.parseColor("#272E38") else Color.parseColor("#F4F5F7")
    val cardBorder = if (isDark) Color.parseColor("#30363D") else Color.parseColor("#EAECEF")

    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBox(cardBg, cardBorder, 20, 1)
        setPadding(dp(10), dp(10), dp(10), dp(10))
        elevation = 0f
    }
    val openedAt = System.currentTimeMillis()

    fun makeRow(iconKind: String, label: String, color: Int, highlightBg: Int, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBox(highlightBg, Color.TRANSPARENT, 14, 0)
            setPadding(dp(14), dp(13), dp(14), dp(13))
            isClickable = true
            isFocusable = true
            addView(VectorIconView(this@showItemContextMenu, iconKind, color), LinearLayout.LayoutParams(dp(19), dp(19)).apply {
                marginEnd = dp(14)
            })
            addView(TextView(this@showItemContextMenu).apply {
                text = label
                textSize = 15f
                typeface = uiFont
                setTypeface(typeface, Typeface.NORMAL)
                setTextColor(color)
            })
            setOnClickListener {
                if (System.currentTimeMillis() - openedAt < 280L) return@setOnClickListener
                dialog.dismiss()
                onClick()
            }
        }
    }

    val renameRow = makeRow("pencil", "Rename", textPrimary(), pillBg) {
        renamingPath = path
        renamingType = if (isFolder) "folder" else "file"
        creatingItemParent = null
        renderFileTree()
    }
    val deleteRow = makeRow("trash", "Delete", dangerColor, Color.TRANSPARENT) {
        showDeleteConfirmDialog(path, isFolder)
    }

    card.addView(renameRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = dp(4)
    })
    card.addView(deleteRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    dialog.setContentView(card)
    dialog.window?.apply {
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        decorView.setPadding(0, 0, 0, 0)
        setDimAmount(0.24f)
        setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        attributes = attributes.apply { y = dp(104) }
        setLayout(dp(212), ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    dialog.show()
}

internal fun MainActivity.renderFileTree() {
    if (isRenderingTree) return
    isRenderingTree = true
    try {
        detachActiveInlineInput()
        fileTreeContainer.removeAllViews()
        val tree = buildFileTreeModel()

        // Item khusus selalu ada di semua template: CF Worker (worker.js)
        val isCfActive = activePath == CF_WORKER_VIRTUAL_PATH
        val cfRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBox(
                if (isCfActive) (if (isDark) Color.parseColor("#3D2F16") else Color.parseColor("#FEF3C7")) else Color.TRANSPARENT,
                if (isCfActive) Color.parseColor("#D97706") else Color.TRANSPARENT,
                8,
                if (isCfActive) 1 else 0
            )
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener {
                saveCurrentFile(silent = true)
                openFile(CF_WORKER_VIRTUAL_PATH)
                toggleExplorer()
            }
        }
        val cfBadge = TextView(this).apply {
            text = "CF"
            textSize = 9.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedBox(Color.parseColor("#D97706"), Color.TRANSPARENT, 6, 0)
            setPadding(dp(5), dp(1), dp(5), dp(1))
        }
        val cfLabel = TextView(this).apply {
            text = "worker.js"
            textSize = 12.5f
            setTypeface(null, if (isCfActive) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (isDark) Color.parseColor("#FCD34D") else Color.parseColor("#92400E"))
            isSingleLine = true
        }
        cfRow.addView(cfBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(7) })
        cfRow.addView(cfLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fileTreeContainer.addView(cfRow, lpMatchWrap(2, 2, 2, 6))

    fun renderNodeChildren(node: TreeNode, depth: Int) {
        val items = node.children.values.sortedWith(
            compareBy<TreeNode>({ !it.isFolder }, { it.name.lowercase() })
        )
        if (creatingItemParent == node.path) {
            fileTreeContainer.addView(showInlineInputRow(node.path, depth), lpMatchWrap(0, 0, 0, 2))
        }
        for (item in items) {
            if (item.isFolder) {
                val isExpanded = expandedFolders.contains(item.path)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(depth * 12 + 4), dp(4), dp(6), dp(4))
                }
                val left = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                if (renamingPath == item.path) {
                    val renameEt = EditText(this).apply {
                        setText(item.name)
                        textSize = 12f
                        setTextColor(textPrimary())
                        background = roundedBox(bgBase(), Color.parseColor("#60A5FA"), 6, 1)
                        setPadding(dp(6), dp(2), dp(6), dp(2))
                        isSingleLine = true
                        imeOptions = EditorInfo.IME_ACTION_DONE
                        includeFontPadding = false
                    }
                    activeInlineInput = renameEt
                    var done = false
                    fun commitRename() {
                        if (done || activeInlineInput !== renameEt) return
                        done = true
                        renameEt.onFocusChangeListener = null
                        renameEt.setOnEditorActionListener(null)
                        activeInlineInput = null
                        val v = renameEt.text.toString()
                        renamingPath = null
                        fileTreeContainer.post { applyRenameItem(item.path, v, true) }
                    }
                    renameEt.setOnEditorActionListener { _, actionId, _ ->
                        if (actionId == EditorInfo.IME_ACTION_DONE) { commitRename(); true } else false
                    }
                    renameEt.setOnFocusChangeListener { _, has ->
                        if (!has && !isRenderingTree && activeInlineInput === renameEt && renameEt.isAttachedToWindow) commitRename()
                    }
                    left.addView(renameEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    renameEt.post {
                        if (activeInlineInput === renameEt && renameEt.isAttachedToWindow) {
                            renameEt.requestFocus()
                            renameEt.selectAll()
                        }
                    }
                } else {
                    val chevron = ImageView(this).apply {
                        setImageResource(R.drawable.ex_chevron_right)
                        setColorFilter(Color.parseColor("#94A3B8"), PorterDuff.Mode.SRC_IN)
                        rotation = if (isExpanded) 90f else 0f
                    }
                    val folderIcon = ImageView(this).apply {
                        setImageResource(R.drawable.ex_folder)
                    }
                    val label = TextView(this).apply {
                        text = item.name
                        textSize = 12.5f
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.END
                        if (depth == 0) {
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(textPrimary())
                        } else {
                            setTypeface(null, Typeface.NORMAL)
                            setTextColor(textBody())
                        }
                    }
                    left.addView(chevron, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(4) })
                    left.addView(folderIcon, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(4) })
                    left.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    left.setOnClickListener {
                        if (!expandedFolders.add(item.path)) expandedFolders.remove(item.path)
                        renderFileTree()
                    }
                    left.setOnLongClickListener {
                        showItemContextMenu(item.path, true)
                        true
                    }
                }

                val addBtn = TextView(this).apply {
                    text = "+"
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#94A3B8"))
                    setOnClickListener { startCreateItem(item.path, "file") }
                }
                row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(addBtn, LinearLayout.LayoutParams(dp(20), dp(20)))
                fileTreeContainer.addView(row, lpMatchWrap(0, 0, 0, 2))

                if (isExpanded) {
                    renderNodeChildren(item, depth + 1)
                }
            } else {
                val active = item.path == activePath
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(depth * 12 + 18), dp(4), dp(6), dp(4))
                    background = roundedBox(
                        if (active) accentBlueSoft() else Color.TRANSPARENT,
                        Color.TRANSPARENT,
                        8,
                        0
                    )
                }
                if (renamingPath == item.path) {
                    val renameEt = EditText(this).apply {
                        setText(item.name)
                        textSize = 12f
                        setTextColor(textPrimary())
                        background = roundedBox(bgBase(), Color.parseColor("#60A5FA"), 6, 1)
                        setPadding(dp(6), dp(2), dp(6), dp(2))
                        isSingleLine = true
                        imeOptions = EditorInfo.IME_ACTION_DONE
                        includeFontPadding = false
                    }
                    activeInlineInput = renameEt
                    var done = false
                    fun commitRename() {
                        if (done || activeInlineInput !== renameEt) return
                        done = true
                        renameEt.onFocusChangeListener = null
                        renameEt.setOnEditorActionListener(null)
                        activeInlineInput = null
                        val v = renameEt.text.toString()
                        renamingPath = null
                        fileTreeContainer.post { applyRenameItem(item.path, v, false) }
                    }
                    renameEt.setOnEditorActionListener { _, actionId, _ ->
                        if (actionId == EditorInfo.IME_ACTION_DONE) { commitRename(); true } else false
                    }
                    renameEt.setOnFocusChangeListener { _, has ->
                        if (!has && !isRenderingTree && activeInlineInput === renameEt && renameEt.isAttachedToWindow) commitRename()
                    }
                    row.addView(renameEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    renameEt.post {
                        if (activeInlineInput === renameEt && renameEt.isAttachedToWindow) {
                            renameEt.requestFocus()
                            renameEt.selectAll()
                        }
                    }
                } else {
                    val fileIcon = ImageView(this).apply {
                        setImageResource(R.drawable.ex_file)
                        setColorFilter(
                            if (active) Color.parseColor("#3B82F6") else Color.parseColor("#94A3B8"),
                            PorterDuff.Mode.SRC_IN
                        )
                    }
                    val label = TextView(this).apply {
                        text = item.name
                        textSize = 12.5f
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(if (active) accentBlueText() else if (isDark) Color.parseColor("#768390") else Color.parseColor("#64748B"))
                        setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                    }
                    row.addView(fileIcon, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) })
                    row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    row.setOnClickListener {
                        saveCurrentFile(silent = true)
                        openFile(item.path)
                    }
                    row.setOnLongClickListener {
                        showItemContextMenu(item.path, false)
                        true
                    }
                }
                fileTreeContainer.addView(row, lpMatchWrap(0, 0, 0, 2))
            }
        }
    }

    renderNodeChildren(tree, 0)
    } finally {
        isRenderingTree = false
    }
}
