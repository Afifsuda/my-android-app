package com.andro.cctv

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.andro.cctv.core.AppConfig
import com.andro.cctv.core.CctvRole
import com.andro.cctv.server.CctvForegroundService
import com.andro.cctv.server.CctvServiceBus
import com.andro.cctv.ui.components.CctvIconType
import com.andro.cctv.ui.components.CircleCapsuleIconButton
import com.andro.cctv.ui.components.RoleCapsuleToggle
import com.andro.cctv.ui.screens.MonitorScreen
import com.andro.cctv.ui.screens.TransmitterScreen
import com.andro.cctv.ui.theme.LocalCctvPalette
import com.andro.cctv.ui.theme.StatusLive
import com.andro.cctv.ui.theme.androcctvTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val config = AppConfig(this)
        val initialSettings = config.load()

        setContent {
            var settings by remember { mutableStateOf(initialSettings) }
            var fullscreen by remember { mutableStateOf(false) }
            var toastMessage by remember { mutableStateOf<String?>(null) }
            var pendingTxStart by remember { mutableStateOf<Pair<Int, String>?>(null) }
            var pendingMicAction by remember { mutableStateOf<(() -> Unit)?>(null) }

            val context = LocalContext.current
            val txState by CctvServiceBus.state

            LaunchedEffect(settings.darkMode) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !settings.darkMode
                controller.isAppearanceLightNavigationBars = !settings.darkMode
            }

            LaunchedEffect(settings.keepScreenOn, fullscreen, txState.running) {
                if (settings.keepScreenOn && (fullscreen || txState.running)) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            LaunchedEffect(toastMessage) {
                if (toastMessage != null) {
                    delay(2400L)
                    toastMessage = null
                }
            }

            val txPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { result ->
                val camOk = result[Manifest.permission.CAMERA] == true ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                val target = pendingTxStart
                pendingTxStart = null
                if (camOk && target != null) {
                    CctvForegroundService.start(
                        context = context,
                        port = target.first,
                        room = target.second,
                        useBackCamera = settings.useBackCamera,
                        quality = settings.quality
                    )
                } else if (!camOk) {
                    toastMessage = "Izin kamera wajib diberikan"
                }
            }

            val micPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                val cb = pendingMicAction
                pendingMicAction = null
                if (granted) {
                    cb?.invoke()
                } else {
                    toastMessage = "Izin mikrofon diperlukan untuk PTT"
                }
            }

            fun requestAndStartServer(port: Int, room: String) {
                val needed = mutableListOf<String>()
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    needed.add(Manifest.permission.CAMERA)
                }
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    needed.add(Manifest.permission.RECORD_AUDIO)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    needed.add(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (needed.isEmpty()) {
                    CctvForegroundService.start(
                        context = context,
                        port = port,
                        room = room,
                        useBackCamera = settings.useBackCamera,
                        quality = settings.quality
                    )
                } else {
                    pendingTxStart = port to room
                    txPermissionLauncher.launch(needed.toTypedArray())
                }
            }

            fun requestMicForPtt(onGranted: () -> Unit) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    onGranted()
                } else {
                    pendingMicAction = onGranted
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }

            fun updateSettings(next: com.andro.cctv.core.CctvSettings) {
                settings = next
                config.save(next)
            }

            androcctvTheme(darkTheme = settings.darkMode) {
                val palette = LocalCctvPalette.current

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (fullscreen) Color(0xFF050505) else palette.background)
                        .systemBarsPadding()
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (!fullscreen) {
                            // Top neutral matte bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(if (txState.running) StatusLive else palette.textSecondary.copy(alpha = 0.45f))
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "AndroCCTV",
                                        color = palette.textPrimary,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "LOCAL",
                                        color = palette.textSecondary,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(palette.recessedBg, RoundedCornerShape(50))
                                            .border(0.8.dp, palette.bevelBottom, RoundedCornerShape(50))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }

                                CircleCapsuleIconButton(
                                    icon = CctvIconType.THEME,
                                    size = 38.dp,
                                    onClick = {
                                        updateSettings(settings.copy(darkMode = !settings.darkMode))
                                    }
                                )
                            }

                            // Mode toggle capsule
                            RoleCapsuleToggle(
                                selectedRole = settings.role,
                                onSelect = { nextRole ->
                                    fullscreen = false
                                    updateSettings(settings.copy(role = nextRole))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
                            )
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            if (settings.role == CctvRole.CAMERA) {
                                TransmitterScreen(
                                    settings = settings,
                                    onUpdateSettings = ::updateSettings,
                                    onStartServer = ::requestAndStartServer,
                                    onStopServer = { CctvForegroundService.stop(context) },
                                    onShowMessage = { toastMessage = it }
                                )
                            } else {
                                MonitorScreen(
                                    settings = settings,
                                    onUpdateSettings = ::updateSettings,
                                    onRequestMicPermission = ::requestMicForPtt,
                                    onShowMessage = { toastMessage = it },
                                    fullscreen = fullscreen,
                                    onToggleFullscreen = { fullscreen = it }
                                )
                            }
                        }
                    }

                    // Floating matte notification capsule
                    val msg = toastMessage
                    if (msg != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 20.dp, vertical = 20.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (palette.isDark) Color(0xEE2B2B2B) else Color(0xEE1F1F1F),
                                    RoundedCornerShape(50)
                                )
                                .border(
                                    1.dp,
                                    Color(0x44FFFFFF),
                                    RoundedCornerShape(50)
                                )
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = msg,
                                color = Color(0xFFF2F2F2),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}
