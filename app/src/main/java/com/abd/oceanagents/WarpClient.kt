package com.abd.oceanagents

import android.os.Build
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext

/**
 * عميل Cloudflare WARP عبر بروتوكول WireGuard (v1.5).
 *
 * منفَّذ من مواصفات API الموثقة في wgcf (OpenAPI للإصدار
 * 6.38.9 build 5641) — لا كود منسوخ من wgcf، ولا اعتماد جديد:
 * المفاتيح من com.wireguard.crypto.KeyPair في مكتبة tunnel
 * الموجودة أصلاً، والشبكة HttpURLConnection + org.json فقط.
 *
 * هذا ليس شراكة مع Cloudflare ولا تطبيق WARP الرسمي: التسجيل
 * يستخدم الـ API غير الرسمي نفسه الذي يستخدمه تطبيق 1.1.1.1،
 * وقد ينكسر إن غيّرت Cloudflare الإصدار أو الـ API.
 *
 * حدود صادقة: بلا اختيار بلد (أقرب نقطة Cloudflare فقط)،
 * وليس إخفاء هوية — IPs مشتركة قابلة للكشف (warp=on)، وقد
 * تتحدى مواقع الذكاء الاصطناعي.
 *
 * كل الدوال الشبكية suspend على Dispatchers.IO بمهلات صريحة،
 * وتعيد Result برسالة خطأ عربية واضحة (لا استثناءات خام إلى
 * الواجهة). */
object WarpClient {
    private const val BASE_URL = "https://api.cloudflareclient.com"
    private const val USER_AGENT = "1.1.1.1/6.38.9-5641 (Android 16.0.0)"
    private const val CLIENT_VERSION = "a-6.38.9-5641"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000

    /** الإصدار المثبّت ثم الاحتياطيان بالترتيب (محاولة واحدة لكل إصدار). */
    val VERSIONS = listOf("v0a5641", "v0a2223", "v0a774")
    const val DEFAULT_PORT = 2408

    data class WarpRegistration(val id: String, val token: String)
    data class WarpEndpoint(val host: String, val v4: String, val v6: String, val ports: List<Int>)
    data class WarpConfig(
        val version: String,
        val addressV4: String?,
        val addressV6: String?,
        val peerPublicKey: String,
        val endpoint: WarpEndpoint
    )

    enum class WarpVerify { ON, OFF, UNKNOWN }

    /** يولّد زوج مفاتيح Curve25519 جديداً: (خاص، عام) بصيغة base64. */
    fun generateKeyPair(): Pair<String, String> {
        val kp = KeyPair()
        return kp.privateKey.toBase64() to kp.publicKey.toBase64()
    }

    /** يسجّل جهازاً جديداً في WARP. يجرّب الإصدارات بالترتيب
     * عند الرفض (4xx/5xx)؛ وإن فشلت كلها يعيد رسالة واضحة. */
    suspend fun register(installId: String, publicKeyB64: String): Result<WarpRegistration> =
        withContext(Dispatchers.IO) {
            var lastErr = tr("تعذّر التسجيل في WARP — تحقق من الإنترنت ثم أعد المحاولة")
            for (version in VERSIONS) {
                val r = runCatching { registerOnce(version, installId, publicKeyB64) }.getOrNull()
                if (r != null) return@withContext Result.success(r)
                lastErr = tr("رفض خادم WARP التسجيل (كل إصدارات الـ API) — قد يكون الـ API غير الرسمي مكسوراً الآن؛ جرّب لاحقاً أو استخدم VPNGate")
            }
            Result.failure(IOException(lastErr))
        }

    private fun registerOnce(version: String, installId: String, publicKeyB64: String): WarpRegistration? {
        val body = JSONObject()
            .put("fcm_token", "")
            .put("install_id", installId)
            .put("key", publicKeyB64)
            .put("locale", "en_US")
            .put("model", Build.MODEL)
            .put("tos", rfc3339Now())
            .put("serial_number", "")
            .put("os_version", normalizedOsVersion())
            .put("key_type", "curve25519")
            .put("tunnel_type", "wireguard")
        val conn = tls12Connection("$BASE_URL/$version/reg")
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.doOutput = true
            setWarpHeaders(conn)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val obj = JSONObject(text)
            val id = obj.optString("id", "")
            val token = obj.optString("token", "")
            if (id.isBlank() || token.isBlank()) return null
            return WarpRegistration(id, token)
        } finally {
            conn.disconnect()
        }
    }

    /** يجلب إعداد WireGuard لتسجيل محفوظ (GET مع Bearer).
     * يجرّب إصدار العمل المحفوظ أولاً ثم باقي الإصدارات. */
    suspend fun fetchConfig(id: String, token: String, preferredVersion: String? = null): Result<WarpConfig> =
        withContext(Dispatchers.IO) {
            val order = (listOfNotNull(preferredVersion) + VERSIONS).distinct()
            for (version in order) {
                val cfg = runCatching { fetchConfigOnce(version, id, token) }.getOrNull()
                if (cfg != null) return@withContext Result.success(cfg)
            }
            Result.failure(
                IOException(tr("تعذّر جلب إعداد WARP — التسجيل المحفوظ مرفوض؛ اضغط «إعادة تسجيل»"))
            )
        }

    private fun fetchConfigOnce(version: String, id: String, token: String): WarpConfig? {
        val conn = tls12Connection("$BASE_URL/$version/reg/$id")
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            setWarpHeaders(conn)
            conn.setRequestProperty("Authorization", "Bearer $token")
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val config = JSONObject(text).optJSONObject("config") ?: return null
            val iface = config.optJSONObject("interface") ?: return null
            val addresses = iface.optJSONObject("addresses") ?: return null
            val peers = config.optJSONArray("peers") ?: return null
            if (peers.length() == 0) return null
            val peer = peers.getJSONObject(0)
            val peerKey = peer.optString("public_key", "")
            if (peerKey.isBlank()) return null
            val endpoint = peer.optJSONObject("endpoint") ?: return null
            val ports = ArrayList<Int>()
            val portsJson = endpoint.optJSONArray("ports")
            if (portsJson != null) {
                for (i in 0 until portsJson.length()) ports += portsJson.optInt(i, 0)
            }
            return WarpConfig(
                version = version,
                addressV4 = firstAddress(addresses, "v4"),
                addressV6 = firstAddress(addresses, "v6"),
                peerPublicKey = peerKey,
                endpoint = WarpEndpoint(
                    host = endpoint.optString("host", ""),
                    v4 = endpoint.optString("v4", ""),
                    v6 = endpoint.optString("v6", ""),
                    ports = ports.filter { it > 0 }
                )
            )
        } finally {
            conn.disconnect()
        }
    }

    /** يبني نص ‎.conf في الذاكرة من الإعداد والمنفذ المطلوب.
     * نقطة النهاية: endpoint.host إن وُجد وإلا v4؛ والمنفذ من
     * ports[portIndex] وإلا 2408. */
    fun buildConf(privateKeyB64: String, cfg: WarpConfig, portIndex: Int): String {
        val host = cfg.endpoint.host.ifBlank { cfg.endpoint.v4 }
        val port = cfg.endpoint.ports.getOrNull(portIndex) ?: DEFAULT_PORT
        val sb = StringBuilder()
        sb.append("[Interface]\n")
        sb.append("PrivateKey = ").append(privateKeyB64).append('\n')
        cfg.addressV4?.let { sb.append("Address = ").append(it).append("/32\n") }
        cfg.addressV6?.let { sb.append("Address = ").append(it).append("/128\n") }
        sb.append("DNS = 1.1.1.1\n")
        sb.append("MTU = 1280\n")
        sb.append("\n[Peer]\n")
        sb.append("PublicKey = ").append(cfg.peerPublicKey).append('\n')
        sb.append("AllowedIPs = 0.0.0.0/0\n")
        sb.append("AllowedIPs = ::/0\n")
        sb.append("Endpoint = ").append(host).append(':').append(port).append('\n')
        sb.append("PersistentKeepalive = 25\n")
        return sb.toString()
    }

    /** يتحقق من أن النفق يمرر WARP فعلاً عبر cdn-cgi/trace
     * (يمر عبر النفق لأن الإعداد يحقن IncludedApplications
     * للتطبيق). warp=on أو warp=plus تعني يعمل. */
    suspend fun verifyWarp(): WarpVerify = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL("https://www.cloudflare.com/cdn-cgi/trace").openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("User-Agent", "Ocean Agents/1.5")
                if (conn.responseCode != 200) return@runCatching WarpVerify.UNKNOWN
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                when {
                    text.contains("warp=on") || text.contains("warp=plus") -> WarpVerify.ON
                    text.contains("warp=off") -> WarpVerify.OFF
                    else -> WarpVerify.UNKNOWN
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(WarpVerify.UNKNOWN)
    }

    /** يحذف تسجيلاً قديماً قبل إعادة التسجيل (أفضل جهد — يُتجاهل فشله). */
    suspend fun deleteRegistration(id: String, token: String, version: String? = null): Unit =
        withContext(Dispatchers.IO) {
            val v = version ?: VERSIONS.first()
            runCatching {
                val conn = tls12Connection("$BASE_URL/$v/reg/$id")
                try {
                    conn.requestMethod = "DELETE"
                    conn.connectTimeout = CONNECT_TIMEOUT_MS
                    conn.readTimeout = READ_TIMEOUT_MS
                    setWarpHeaders(conn)
                    conn.setRequestProperty("Authorization", "Bearer $token")
                    conn.responseCode
                } finally {
                    conn.disconnect()
                }
            }
        }

    // ---------- أدوات ----------

    private fun setWarpHeaders(conn: HttpsURLConnection) {
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("CF-Client-Version", CLIENT_VERSION)
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
    }

    /** الـ API يرفض TLS 1.3 حسب التوثيق — اتصال مقيّد بـ TLS 1.2. */
    private fun tls12Connection(url: String): HttpsURLConnection {
        val ctx = SSLContext.getInstance("TLSv1.2")
        ctx.init(null, null, null)
        val conn = URL(url).openConnection() as HttpsURLConnection
        conn.sslSocketFactory = ctx.socketFactory
        return conn
    }

    private fun rfc3339Now(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    /** Build.VERSION.RELEASE مطبَّعاً إلى ثلاثة مكونات ("14" ← "14.0.0"). */
    private fun normalizedOsVersion(): String {
        val parts = (Build.VERSION.RELEASE ?: "").split(".").filter { it.isNotBlank() }.take(3)
        val padded = (parts + listOf("0", "0", "0")).take(3)
        return padded.joinToString(".")
    }

    /** addresses.v4/v6 مصفوفة نصوص في الـ API؛ تُقبل سلسلة مفردة أيضاً. */
    private fun firstAddress(addresses: JSONObject, key: String): String? {
        val arr: JSONArray? = addresses.optJSONArray(key)
        if (arr != null && arr.length() > 0) return arr.optString(0, "").takeIf { it.isNotBlank() }
        return addresses.optString(key, "").takeIf { it.isNotBlank() }
    }
}
