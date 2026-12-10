package com.abd.oceanagents

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * VPN — إطار عميل احترافي، وليس خادم VPN مجانياً.
 *
 * ما يفعله هذا الملف فعلاً:
 *  - يخزّن خوادم WireGuard/OpenVPN التي يملكها المستخدم (ملف ‎.conf / ‎.ovpn)
 *    مشفّرة بـ Android Keystore عبر SecretStore، ويتحقق من صيغتها قبل أي اتصال.
 *  - يوفّر Kill Switch كإعداد في التطبيق + زر يفتح إعدادات VPN في النظام
 *    لتفعيل "Always-on VPN" و"Block connections without VPN" — وهذا هو الـ Kill Switch
 *    الحقيقي في أندرويد، ولا يمكن لأي تطبيق فرضه من الداخل وحدها.
 *
 * ما لا يفعله — بصراحة، حتى لا يُباع وهم:
 *  - لا يحتوي على خوادم VPN ولا مفاتيح ولا نطاق ترددي. لا يوجد VPN يعمل بلا خادم
 *    طرف آخر يستقبل الحزم ويرسلها إلى الإنترنت.
 *
 * * دمج Ocean Agents (v1.0): خدمة النفق الوهمية القديمة حُذفت — محرك النفق
 * الحقيقي موجود الآن: خوادم WireGuard اليدوية تتصل عبر WireGuardEngine
 * (المكتبة الرسمية)، وخوادم OpenVPN اليدوية عبر VpnController.connectConfig
 * (محرك tim06 OpenVPN3). حالة VPN الحية يملكها الآن VpnState في VpnGate.kt
 * (تعريف واحد مشترك)، لا نسخة مكررة هنا.
 *
 * v1.5: WARP المدمج موجود الآن — لا خادم تملكه ولا تطبيق WARP خارجي:
 * WarpClient يسجّل الجهاز في Cloudflare WARP عبر الـ API غير الرسمي
 * ويبني إعداد WireGuard (WarpCard في شاشة VPN)، ويتصل به المحرك
 * الرسمي نفسه. بلا اختيار بلد، وليس إخفاء هوية، وليس شراكة مع
 * Cloudflare — والـ API غير الرسمي قد ينكسر في أي وقت.
 */
enum class VpnProtocol { WIREGUARD, OPENVPN }

data class VpnServer(
    val id: String,
    val name: String,
    val protocol: VpnProtocol,
    /** اسم المضيف أو IP لنقطة الطرف الآخر، كما في ملف الإعداد. */
    val endpoint: String,
    val configText: String,
    val dns: String = "1.1.1.1",
    val killSwitch: Boolean = true
) {
    fun toJson() = JSONObject()
        .put("id", id).put("name", name).put("protocol", protocol.name)
        .put("endpoint", endpoint)
        .put("configText", SecretStore.encrypt(configText))
        .put("dns", dns).put("killSwitch", killSwitch)

    companion object {
        fun fromJson(o: JSONObject) = VpnServer(
            id = o.getString("id"),
            name = o.optString("name", "VPN"),
            protocol = runCatching { VpnProtocol.valueOf(o.optString("protocol", "WIREGUARD")) }
                .getOrDefault(VpnProtocol.WIREGUARD),
            endpoint = o.optString("endpoint", ""),
            configText = SecretStore.decrypt(o.optString("configText", "")),
            dns = o.optString("dns", "1.1.1.1"),
            killSwitch = o.optBoolean("killSwitch", true)
        )
    }
}

/** نتيجة تحقق من ملف إعداد WireGuard. */
data class VpnValidation(val ok: Boolean, val errors: List<String>, val endpoint: String = "")

object WireGuardConfig {
    /** يتحقق من [Interface] و[Peer] في ملف ‎.conf دون إرسال أي شيء. */
    fun validate(text: String): VpnValidation {
        val errors = mutableListOf<String>()
        var section = ""
        var privateKey = ""
        var address = ""
        var publicKey = ""
        var endpoint = ""
        var allowed = ""
        text.lines().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("[") && line.endsWith("]")) section = line
            val kv = line.split("=", limit = 2).map { it.trim() }
            if (kv.size == 2) when (section) {
                "[Interface]" -> when (kv[0]) {
                    "PrivateKey" -> privateKey = kv[1]
                    "Address" -> address = kv[1]
                }
                "[Peer]" -> when (kv[0]) {
                    "PublicKey" -> publicKey = kv[1]
                    "Endpoint" -> endpoint = kv[1]
                    "AllowedIPs" -> allowed = kv[1]
                }
            }
        }
        if (privateKey.length < 40) errors += "PrivateKey مفقود أو قصير في [Interface]"
        if (address.isEmpty()) errors += "Address مفقود في [Interface] (مثال: 10.6.0.2/32)"
        if (publicKey.length < 40) errors += "PublicKey مفقود في [Peer]"
        if (endpoint.isEmpty()) errors += "Endpoint مفقود في [Peer] (مثال: vpn.example.com:51820)"
        if (allowed.isEmpty()) errors += "AllowedIPs مفقود في [Peer] (مثال: 0.0.0.0/0, ::/0)"
        return VpnValidation(errors.isEmpty(), errors, endpoint)
    }

    /** يبني إعداداً جاهزاً للتصدير من حقول بسيطة، مع مفاتيح يولّدها خادمك أنت. */
    fun template(name: String, privateKey: String, address: String, publicKey: String, endpoint: String): String =
        "[Interface]\nPrivateKey = $privateKey\nAddress = $address\nDNS = 1.1.1.1\n\n[Peer]\nPublicKey = $publicKey\nEndpoint = $endpoint\nAllowedIPs = 0.0.0.0/0, ::/0\nPersistentKeepalive = 25\n"
}

class VpnStore(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("vpn", Context.MODE_PRIVATE)

    fun loadServers(): List<VpnServer> = runCatching {
        val arr = JSONArray(prefs.getString("servers", "[]"))
        (0 until arr.length()).map { VpnServer.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun saveServers(list: List<VpnServer>) {
        prefs.edit().putString("servers", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    fun selectedId(): String? = prefs.getString("selected", null)
    fun select(id: String?) = prefs.edit().putString("selected", id).apply()
    fun selected(): VpnServer? = loadServers().firstOrNull { it.id == selectedId() }
    fun killSwitch(): Boolean = prefs.getBoolean("kill_switch", true)
    fun setKillSwitch(on: Boolean) = prefs.edit().putBoolean("kill_switch", on).apply()
    fun autoReconnect(): Boolean = prefs.getBoolean("auto_reconnect", false)
    fun setAutoReconnect(on: Boolean) = prefs.edit().putBoolean("auto_reconnect", on).apply()
}

/** يبني خادماً يدوياً جديداً من إعداد ملصوق/مستورد (كان في companion الخدمة المحذوفة). */
fun newVpnServer(name: String, protocol: VpnProtocol, configText: String, dns: String = "1.1.1.1"): VpnServer {
    val endpoint = if (protocol == VpnProtocol.WIREGUARD) WireGuardConfig.validate(configText).endpoint
    else configText.lines().firstOrNull { it.trim().startsWith("remote ") }
        ?.trim()?.split(Regex("\\s+"))?.getOrNull(1).orEmpty()
    return VpnServer(UUID.randomUUID().toString(), name.trim().ifEmpty { "VPN" }, protocol, endpoint, configText, dns)
}
