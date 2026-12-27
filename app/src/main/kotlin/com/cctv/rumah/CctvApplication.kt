package com.cctv.rumah

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.util.Base64
import android.util.Log
import libtailscale.AppContext
import libtailscale.InputStream as TailscaleInputStream
import libtailscale.Libtailscale
import libtailscale.Application as TailscaleApplication
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.NetworkInterface
import java.security.KeyStore
import java.util.Collections
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

class CctvApplication : Application(), AppContext {
    companion object {
        private const val TAG = "CctvHome-Tailscale"
        private const val PREFS = "tailscale_secure_state"
        private const val KEY_ALIAS = "cctvhome_tailscale_state_v1"
        const val VPN_PREFS = "tailscale_runtime"
        const val KEY_REGISTERED = "registered"
        @Volatile private var instance: CctvApplication? = null
        @Volatile private var backend: TailscaleApplication? = null

        fun get(): CctvApplication = requireNotNull(instance) { "Application belum siap" }
    }

    private val securePrefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        try {
            ensureBackend()
        } catch (e: Exception) {
            Log.e(TAG, "Tailscale backend gagal dimulai", e)
        }
    }

    @Synchronized
    fun ensureBackend(): TailscaleApplication {
        backend?.let { return it }
        val started = Libtailscale.start(filesDir.absolutePath, filesDir.absolutePath, false, this)
        backend = started
        return started
    }

    fun isRegistered(): Boolean =
        getSharedPreferences(VPN_PREFS, MODE_PRIVATE).getBoolean(KEY_REGISTERED, false)

    fun registerWithAuthKey(authKey: String): String {
        require(authKey.startsWith("tskey-")) { "Auth Key Tailscale tidak valid" }
        val payload = JSONObject()
            .put("AuthKey", authKey.trim())
            .put("UpdatePrefs", JSONObject()
                .put("WantRunning", true)
                .put("Hostname", deviceNameForTailscale()))
            .toString()
            .toByteArray(Charsets.UTF_8)

        val body = object : TailscaleInputStream {
            private val input = ByteArrayInputStream(payload)
            override fun read(): ByteArray {
                val buffer = ByteArray(8192)
                val count = input.read(buffer)
                return if (count < 0) ByteArray(0) else buffer.copyOf(count)
            }
            override fun close() {
                input.close()
            }
        }

        val response = ensureBackend().callLocalAPI(30000, "POST", "/localapi/v0/start", body)
        val status = response.statusCode()
        val responseBody = try {
            String(response.bodyBytes(), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
        if (status !in 200..299) {
            throw IllegalStateException("Aktivasi Tailscale ditolak (HTTP $status): $responseBody")
        }
        getSharedPreferences(VPN_PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_REGISTERED, true)
            .apply()
        return "Auth Key diterima. Identitas perangkat tersimpan di penyimpanan aplikasi."
    }

    /**
     * Changes the daemon's persistent WantRunning preference through LocalAPI.
     * PATCH is required for the masked preferences endpoint.
     */
    fun setWantRunning(wantRunning: Boolean) {
        val payload = JSONObject()
            .put("WantRunning", wantRunning)
            .put("WantRunningSet", true)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val body = object : TailscaleInputStream {
            private val input = ByteArrayInputStream(payload)
            override fun read(): ByteArray {
                val buffer = ByteArray(8192)
                val count = input.read(buffer)
                return if (count < 0) ByteArray(0) else buffer.copyOf(count)
            }
            override fun close() {
                input.close()
            }
        }

        val response = ensureBackend().callLocalAPI(
            30000,
            "PATCH",
            "/localapi/v0/prefs",
            body
        )
        val status = response.statusCode()
        if (status !in 200..299) {
            val responseBody = try {
                String(response.bodyBytes(), Charsets.UTF_8)
            } catch (_: Exception) {
                ""
            }
            throw IllegalStateException("Gagal mengubah status Tailscale (HTTP $status): $responseBody")
        }
    }

    fun markUnregistered() {
        getSharedPreferences(VPN_PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_REGISTERED, false)
            .apply()
    }

    private fun deviceNameForTailscale(): String {
        val raw = getDeviceName().lowercase()
            .replace(Regex("[^a-z0-9-]"), "-")
            .trim('-')
        return ("cctv-" + raw).take(63).ifBlank { "cctv-android" }
    }

    // Tailscale stores node identity and state through this encrypted preference bridge.
    override fun encryptToPref(prefKey: String?, plaintext: String?) {
        requireNotNull(prefKey)
        requireNotNull(plaintext)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateStateKey())
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = cipher.iv + encrypted
        securePrefs.edit().putString(prefKey, Base64.encodeToString(combined, Base64.NO_WRAP)).commit()
    }

    override fun decryptFromPref(prefKey: String?): String? {
        val stored = securePrefs.getString(prefKey ?: return null, null) ?: return null
        val combined = Base64.decode(stored, Base64.NO_WRAP)
        require(combined.size > 12) { "State terenkripsi rusak" }
        val iv = combined.copyOfRange(0, 12)
        val ciphertext = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateStateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun getOrCreateStateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    override fun getStateStoreKeysJSON(): String {
        val prefix = "statestore-"
        return JSONArray(securePrefs.all.keys
            .filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix) }).toString()
    }

    override fun getOSVersion(): String = Build.VERSION.RELEASE ?: "unknown"
    override fun getSDKInt(): Long = Build.VERSION.SDK_INT.toLong()
    override fun getDeviceName(): String {
        val configured = Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME)
        if (!configured.isNullOrBlank()) return configured
        return "${Build.MANUFACTURER} ${Build.MODEL}".trim()
    }

    override fun getInstallSource(): String = try {
        if (Build.VERSION.SDK_INT >= 30) packageManager.getInstallSourceInfo(packageName).installingPackageName ?: "unknown"
        else @Suppress("DEPRECATION") packageManager.getInstallerPackageName(packageName) ?: "unknown"
    } catch (_: Exception) { "unknown" }

    override fun shouldUseGoogleDNSFallback(): Boolean = false
    override fun isChromeOS(): Boolean = packageManager.hasSystemFeature("android.hardware.type.pc")
    override fun isClientLoggingEnabled(): Boolean = false
    override fun log(tag: String?, message: String?) { Log.d(tag ?: TAG, message ?: "") }

    override fun getInterfacesAsJson(): String {
        val result = JSONArray()
        val interfaces = try { Collections.list(NetworkInterface.getNetworkInterfaces()) } catch (_: Exception) { emptyList() }
        for (networkInterface in interfaces) {
            try {
                val addresses = JSONArray()
                for (entry in networkInterface.interfaceAddresses) {
                    val address = entry.address ?: continue
                    val host = address.hostAddress ?: continue
                    addresses.put(JSONObject()
                        .put("ip", host)
                        .put("prefixLen", entry.networkPrefixLength.toInt()))
                }
                result.put(JSONObject()
                    .put("name", networkInterface.name)
                    .put("index", networkInterface.index)
                    .put("mtu", networkInterface.mtu)
                    .put("up", networkInterface.isUp)
                    .put("broadcast", networkInterface.supportsMulticast())
                    .put("loopback", networkInterface.isLoopback)
                    .put("pointToPoint", networkInterface.isPointToPoint)
                    .put("multicast", networkInterface.supportsMulticast())
                    .put("addrs", addresses))
            } catch (_: Exception) {
                // Interfaces can disappear while Android changes networks.
            }
        }
        return result.toString()
    }

    override fun getSyspolicyStringValue(key: String): String =
        throw IllegalStateException("System policy tidak dikonfigurasi: $key")

    override fun getSyspolicyBooleanValue(key: String): Boolean =
        throw IllegalStateException("System policy tidak dikonfigurasi: $key")

    override fun getSyspolicyStringArrayJSONValue(key: String): String =
        throw IllegalStateException("System policy tidak dikonfigurasi: $key")

    override fun hardwareAttestationKeySupported(): Boolean = false
    override fun hardwareAttestationKeyCreate(): String = throw UnsupportedOperationException("Hardware attestation tidak diaktifkan")
    override fun hardwareAttestationKeyRelease(id: String) { throw UnsupportedOperationException("Hardware attestation tidak diaktifkan") }
    override fun hardwareAttestationKeyPublic(id: String): ByteArray = throw UnsupportedOperationException("Hardware attestation tidak diaktifkan")
    override fun hardwareAttestationKeySign(id: String, data: ByteArray): ByteArray = throw UnsupportedOperationException("Hardware attestation tidak diaktifkan")
    override fun hardwareAttestationKeyLoad(id: String) { throw UnsupportedOperationException("Hardware attestation tidak diaktifkan") }

    override fun bindSocketToNetwork(fd: Int): Boolean {
        return try {
            val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager

            // activeNetwork can be the Tailscale VPN itself. Tailscale's control/DERP
            // sockets must use a physical underlying network to avoid routing into
            // their own tunnel.
            val candidates = connectivity.allNetworks.mapNotNull { network ->
                val capabilities = connectivity.getNetworkCapabilities(network) ?: return@mapNotNull null
                if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) ||
                    !capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                ) {
                    null
                } else {
                    network to capabilities.hasCapability(
                        android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED
                    )
                }
            }
            val network = candidates.firstOrNull { it.second }?.first
                ?: candidates.firstOrNull()?.first
                ?: return false

            ParcelFileDescriptor.fromFd(fd).use { descriptor ->
                network.bindSocket(descriptor.fileDescriptor)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Tidak dapat bind socket ke jaringan fisik", e)
            false
        }
    }

    override fun getUserCACertsPEM(): ByteArray = try {
        val certificates = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val pem = StringBuilder()
        for (alias in Collections.list(certificates.aliases())) {
            if (!alias.startsWith("user:")) continue
            val certificate = certificates.getCertificate(alias) ?: continue
            val encoded = Base64.encodeToString(certificate.encoded, Base64.NO_WRAP)
            pem.append("-----BEGIN CERTIFICATE-----\n")
            encoded.chunked(64).forEach { pem.append(it).append('\n') }
            pem.append("-----END CERTIFICATE-----\n")
        }
        pem.toString().toByteArray(Charsets.UTF_8)
    } catch (error: Exception) {
        Log.w(TAG, "Tidak dapat membaca sertifikat CA pengguna", error)
        ByteArray(0)
    }
}
