package com.cctv.rumah

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.system.OsConstants
import android.util.Log
import libtailscale.IPNService
import libtailscale.Libtailscale
import libtailscale.ParcelFileDescriptor as TailscaleParcelFileDescriptor
import libtailscale.VPNServiceBuilder as TailscaleVPNServiceBuilder
import java.net.InetAddress
import java.util.UUID

class TailscaleVpnService : VpnService(), IPNService {
    companion object {
        const val ACTION_START = "com.cctv.rumah.tailscale.START"
        const val ACTION_STOP = "com.cctv.rumah.tailscale.STOP"
        const val ACTION_STATUS = "com.cctv.rumah.tailscale.STATUS"
        private const val CHANNEL_ID = "cctv_tailscale_vpn"
        private const val NOTIFICATION_ID = 4107
    }

    private val serviceId = UUID.randomUUID().toString()
    @Volatile private var closed = false

    override fun onCreate() {
        super.onCreate()
        CctvApplication.get().ensureBackend()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                // Stop the backend preference first; otherwise Tailscale can immediately
                // request the VPN tunnel again after serviceDisconnect().
                try {
                    CctvApplication.get().setWantRunning(false)
                } catch (error: Exception) {
                    Log.e("CctvHome-Tailscale", "Gagal menonaktifkan WantRunning", error)
                }
                updateVpnStatus(false)
                close()
                return START_NOT_STICKY
            }
            else -> {
                startForeground(NOTIFICATION_ID, buildNotification())
                closed = false
                try {
                    // Also handles START_STICKY recreation and already-registered devices.
                    CctvApplication.get().setWantRunning(true)
                    Libtailscale.requestVPN(this)
                } catch (error: Exception) {
                    Log.e("CctvHome-Tailscale", "Gagal memulai VPN Tailscale", error)
                    updateVpnStatus(false)
                    stopSelf()
                }
                return START_STICKY
            }
        }
    }

    override fun id(): String = serviceId

    override fun protect(fd: Int): Boolean = super.protect(fd)

    override fun newBuilder(): TailscaleVPNServiceBuilder {
        val builder = Builder()
            .setSession("CctvHome Tailscale")
            .allowFamily(OsConstants.AF_INET)
            .allowFamily(OsConstants.AF_INET6)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        builder.setUnderlyingNetworks(null)
        return AndroidTailscaleBuilder(builder)
    }

    override fun close() {
        if (closed) return
        closed = true
        updateVpnStatus(false)
        disconnectVPN()
        try {
            Libtailscale.serviceDisconnect(this)
        } catch (_: Exception) {
        }
    }

    override fun disconnectVPN() {
        stopSelf()
    }

    override fun updateVpnStatus(status: Boolean) {
        getSharedPreferences(CctvApplication.VPN_PREFS, MODE_PRIVATE)
            .edit().putBoolean("vpn_connected", status).apply()
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra("connected", status))
        if (!status) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    override fun onRevoke() {
        // Android revoked VPN consent, so leave the daemon stopped until the user
        // explicitly grants VPN permission again.
        try {
            CctvApplication.get().setWantRunning(false)
        } catch (error: Exception) {
            Log.e("CctvHome-Tailscale", "Gagal menyimpan status VPN saat izin dicabut", error)
        }
        close()
        updateVpnStatus(false)
        super.onRevoke()
    }

    override fun onDestroy() {
        close()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Koneksi Tailscale", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("CctvHome • Tailscale")
                .setContentText("Menjaga koneksi jaringan privat")
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentIntent(openApp)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("CctvHome • Tailscale")
                .setContentText("Menjaga koneksi jaringan privat")
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentIntent(openApp)
                .setOngoing(true)
                .build()
        }
    }

    private class AndroidTailscaleBuilder(
        private val builder: Builder
    ) : TailscaleVPNServiceBuilder {
        override fun setMTU(mtu: Int) {
            builder.setMtu(mtu)
        }

        override fun addDNSServer(address: String) {
            builder.addDnsServer(address)
        }

        override fun addSearchDomain(domain: String) {
            builder.addSearchDomain(domain)
        }

        override fun addRoute(address: String, prefix: Int) {
            builder.addRoute(address, prefix)
        }

        override fun excludeRoute(address: String, prefix: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                builder.excludeRoute(android.net.IpPrefix(InetAddress.getByName(address), prefix))
            }
        }

        override fun addAddress(address: String, prefix: Int) {
            builder.addAddress(address, prefix)
        }

        override fun establish(): TailscaleParcelFileDescriptor? {
            val descriptor = builder.establish() ?: return null
            return DetachedTailscaleDescriptor(descriptor)
        }
    }

    private class DetachedTailscaleDescriptor(
        private val descriptor: android.os.ParcelFileDescriptor
    ) : TailscaleParcelFileDescriptor {
        override fun detach(): Int = descriptor.detachFd()
    }
}
