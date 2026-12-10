package com.abd.oceanagents

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** مرحّل SOCKS5 لكل تبويب (v1.4).
 *
 * المشكلة: Gecko لا يدعم مصادقة SOCKS5 (user:pass) إطلاقاً،
 * فتبويب SOCKS5 باسم مستخدم وكلمة مرور (مثل Webshare) كان
 * يحفظهما بلا استخدام. الحل: إن احتاج التبويب مصادقة، يشغّل
 * TabActivity مرحّلاً محلياً (LocalSocksRelay) إلى البروكسي
 * الصاعد — المرحّل يحقن المصادقة (RFC 1929) — ويُوجَّه Gecko
 * إلى 127.0.0.1:منفذ_المرحّل بدل البروكسي البعيد مباشرة.
 *
 * المنفذ يُكتب في ملف صغير (tab-relay-<id>.json) لتقرأه
 * عمليات أخرى (المدير يفحص IP التبويب عبر المرحّل نفسه).
 *
 * قيد صادق: خيارات YAML تُقرأ عند إنشاء المحرك فقط، فإن
 * أُعيد استخدام محرك حي في العملية نفسها بقي بروكسي Gecko
 * القديم — لذلك إن كان المحرك معاداً (runtimeReused) يبقى
 * المرحّل القديم أيضاً ولا يُستبدل حتى إعادة تشغيل التبويب
 * (التي تقتل العملية). */
object TabRelayManager {
    private const val FILE_PREFIX = "tab-relay-"

    private val relays = ConcurrentHashMap<Int, LocalSocksRelay>()
    private val relayKeys = ConcurrentHashMap<Int, String>()

    /** يبدأ (أو يعيد استخدام) مرحّلاً لتبويب SOCKS5 بمصادقة.
     * يعيد المنفذ المحلي، أو null إن لم يحتج التبويب مرحّلاً
     * (بلا مصادقة، أو وضع غير SOCKS5) أو إن فشل التشغيل. */
    fun ensureRelay(ctx: Context, tab: TabRecord, runtimeReused: Boolean = false): Int? {
        if (tab.proxyMode != ProxyMode.SOCKS5 || tab.socksUser.isBlank()) {
            stopRelay(ctx, tab.id)
            return null
        }
        val key = "${tab.socksHost}:${tab.socksPort}:${tab.socksUser}"
        val existing = relays[tab.id]
        if (existing != null && existing.running) {
            // المحرك المعاد استخدامه يبقي بروكسي YAML القديم،
            // فالمرحّل القديم يبقى معه حتى إعادة التشغيل.
            if (runtimeReused) return existing.tcpPort
            if (relayKeys[tab.id] == key) return existing.tcpPort
        }
        stopRelay(ctx, tab.id)
        val relay = LocalSocksRelay(
            service = null,
            upstreamHost = tab.socksHost,
            upstreamPort = tab.socksPort,
            upstreamUser = tab.socksUser,
            upstreamPass = tab.socksPass,
            onProtectionFallback = {}
        )
        return runCatching {
            relay.start()
            relays[tab.id] = relay
            relayKeys[tab.id] = key
            writePortFile(ctx, tab.id, relay.tcpPort)
            relay.tcpPort
        }.getOrElse {
            runCatching { relay.stop() }
            null
        }
    }

    /** يوقف مرحّل التبويب ويمسح ملف منفذه (بلا أثر إن لم يكن يعمل). */
    fun stopRelay(ctx: Context, tabId: Int) {
        relays.remove(tabId)?.let { runCatching { it.stop() } }
        relayKeys.remove(tabId)
        deletePortFile(ctx, tabId)
    }

    /** منفذ المرحّل الحي لتبويب ما، أو null إن لم يكن يعمل
     * (الملف قديم إن ماتت العملية دون تنظيف — فالاتصال به
     * يفشل بصراحة ويفحص IP يرجع null). */
    fun readRelayPort(ctx: Context, tabId: Int): Int? = runCatching {
        val f = File(ctx.filesDir, "$FILE_PREFIX$tabId.json")
        if (!f.exists()) return null
        JSONObject(f.readText()).optInt("port", 0).takeIf { it > 0 }
    }.getOrNull()

    private fun writePortFile(ctx: Context, tabId: Int, port: Int) {
        runCatching {
            File(ctx.filesDir, "$FILE_PREFIX$tabId.json")
                .writeText(JSONObject().apply { put("port", port) }.toString())
        }
    }

    private fun deletePortFile(ctx: Context, tabId: Int) {
        runCatching { File(ctx.filesDir, "$FILE_PREFIX$tabId.json").delete() }
    }
}
