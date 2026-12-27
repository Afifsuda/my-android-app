package com.cctv.rumah

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.util.TypedValue
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

class MainActivity : Activity() {
    private lateinit var micButton: CircleButton
    private lateinit var flashButton: CircleButton
    private lateinit var tailscaleButton: TextView
    private var isTalking = false
    private var isFlashOn = false
    private var pendingAuthKey: String? = null

    private val tailscaleStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateTailscaleButton()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(219, 234, 254)
        window.navigationBarColor = Color.rgb(219, 234, 254)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(219, 234, 254))
        }

        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val status = TextView(this).apply {
            text = "Standby • Siap Memantau"
            setTextColor(Color.rgb(59, 130, 246))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val subtitle = TextView(this).apply {
            text = "Menunggu koneksi kamera"
            setTextColor(Color.rgb(100, 116, 139))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 8.dp, 0, 0)
        }
        tailscaleButton = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(30, 64, 175))
            setPadding(18.dp, 11.dp, 18.dp, 11.dp)
            background = rounded("#ffffff", 14f)
            elevation = 3.dp.toFloat()
            setOnClickListener { onTailscaleButtonPressed() }
        }
        center.addView(status)
        center.addView(subtitle)
        center.addView(tailscaleButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = 20.dp
        })
        root.addView(center, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(14.dp, 14.dp, 14.dp, 14.dp)
            background = rounded("#ffffff", 999f)
            elevation = 8.dp.toFloat()
            clipChildren = false
            clipToPadding = false
        }
        micButton = CircleButton("MIC").apply {
            contentDescription = "Push to talk"
            setColors("#f1f5f9", "#334155")
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        isTalking = true
                        setColors("#ef4444", "#ffffff")
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isTalking = false
                        setColors("#f1f5f9", "#334155")
                        true
                    }
                    else -> false
                }
            }
        }
        flashButton = CircleButton("FLASH").apply {
            contentDescription = "Flash kamera"
            setColors("#f1f5f9", "#334155")
            setOnClickListener {
                isFlashOn = !isFlashOn
                setColors(
                    if (isFlashOn) "#60a5fa" else "#f1f5f9",
                    if (isFlashOn) "#ffffff" else "#334155"
                )
            }
        }
        controls.addView(micButton, LinearLayout.LayoutParams(44.dp, 44.dp))
        controls.addView(flashButton, LinearLayout.LayoutParams(44.dp, 44.dp).apply {
            marginStart = 10.dp
        })
        root.addView(controls, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = 22.dp })

        setContentView(root)
        updateTailscaleButton()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(TailscaleVpnService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(tailscaleStatusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(tailscaleStatusReceiver, filter)
        }
        updateTailscaleButton()
    }

    override fun onStop() {
        try {
            unregisterReceiver(tailscaleStatusReceiver)
        } catch (_: Exception) {
        }
        super.onStop()
    }

    private fun onTailscaleButtonPressed() {
        val app = CctvApplication.get()
        val connected = getSharedPreferences(CctvApplication.VPN_PREFS, MODE_PRIVATE)
            .getBoolean("vpn_connected", false)
        if (connected) {
            startService(Intent(this, TailscaleVpnService::class.java).setAction(TailscaleVpnService.ACTION_STOP))
            updateTailscaleButton(false)
            return
        }

        if (app.isRegistered()) {
            pendingAuthKey = null
            requestVpnPermission()
        } else {
            showAuthKeyDialog()
        }
    }

    private fun showAuthKeyDialog() {
        val input = EditText(this).apply {
            hint = "tskey-auth-..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Aktifkan Tailscale")
            .setMessage("Masukkan Auth Key khusus untuk HP ini. Key tidak disimpan; identitas perangkat disimpan secara lokal.")
            .setView(input)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hubungkan", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val key = input.text?.toString()?.trim().orEmpty()
                if (!key.startsWith("tskey-")) {
                    input.error = "Auth Key tidak valid"
                    return@setOnClickListener
                }
                pendingAuthKey = key
                dialog.dismiss()
                requestVpnPermission()
            }
        }
        dialog.show()
    }

    private fun requestVpnPermission() {
        val consentIntent = VpnService.prepare(this)
        if (consentIntent != null) {
            @Suppress("DEPRECATION")
            startActivityForResult(consentIntent, REQUEST_VPN_PERMISSION)
        } else {
            completeTailscaleConnection()
        }
    }

    @Deprecated("Legacy activity result is used for Android VPN consent compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_VPN_PERMISSION) {
            if (resultCode == RESULT_OK) {
                completeTailscaleConnection()
            } else {
                pendingAuthKey = null
                Toast.makeText(this, "Izin VPN belum diberikan", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun completeTailscaleConnection() {
        val authKey = pendingAuthKey
        pendingAuthKey = null
        tailscaleButton.isEnabled = false
        tailscaleButton.text = "Menghubungkan Tailscale…"
        Thread {
            try {
                val app = CctvApplication.get()
                if (!app.isRegistered()) {
                    if (authKey.isNullOrBlank()) throw IllegalStateException("Auth Key belum dimasukkan")
                    app.registerWithAuthKey(authKey)
                } else {
                    app.ensureBackend()
                    // A previous disconnect sets WantRunning=false; re-enable it before
                    // asking the Android VPN service to establish the tunnel again.
                    app.setWantRunning(true)
                }

                val serviceIntent = Intent(this, TailscaleVpnService::class.java)
                    .setAction(TailscaleVpnService.ACTION_START)
                ContextCompat.startForegroundService(this, serviceIntent)

                runOnUiThread {
                    tailscaleButton.isEnabled = true
                    updateTailscaleButton(false)
                    Toast.makeText(this, "Permintaan koneksi Tailscale dikirim", Toast.LENGTH_LONG).show()
                }
            } catch (error: Exception) {
                runOnUiThread {
                    tailscaleButton.isEnabled = true
                    updateTailscaleButton(false)
                    Toast.makeText(this, error.message ?: "Gagal mengaktifkan Tailscale", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun updateTailscaleButton(forceConnected: Boolean? = null) {
        if (!::tailscaleButton.isInitialized) return
        val prefs = getSharedPreferences(CctvApplication.VPN_PREFS, MODE_PRIVATE)
        val connected = forceConnected ?: prefs.getBoolean("vpn_connected", false)
        val registered = CctvApplication.get().isRegistered()
        tailscaleButton.text = when {
            connected -> "Tailscale • Terhubung  ·  Putuskan"
            registered -> "Tailscale • Siap  ·  Hubungkan"
            else -> "Atur koneksi Tailscale"
        }
        tailscaleButton.setTextColor(
            if (connected) Color.rgb(22, 101, 52) else Color.rgb(30, 64, 175)
        )
    }

    private fun rounded(color: String, radius: Float) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = radius * resources.displayMetrics.density
    }

    private val Int.dp: Int
        get() = (this * resources.displayMetrics.density).toInt()

    private inner class CircleButton(private val symbol: String) : TextView(this@MainActivity) {
        private val shape = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#f1f5f9"))
        }
        init {
            gravity = Gravity.CENTER
            text = if (symbol == "MIC") "●" else "ϟ"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            background = shape
            elevation = 2.dp.toFloat()
        }
        fun setColors(bg: String, fg: String) {
            shape.setColor(Color.parseColor(bg))
            setTextColor(Color.parseColor(fg))
        }
    }

    companion object {
        private const val REQUEST_VPN_PERMISSION = 7041
    }
}
