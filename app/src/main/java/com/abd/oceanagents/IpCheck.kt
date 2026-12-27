package com.abd.oceanagents

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

/** نوع عنوان الخروج — يُشتق فقط مما تعيده استجابة ipinfo.io
 * المجانية فعلاً (حقل org واسم ASN). لا يوجد في الاستجابة
 * حقل نوع صريح، فأي نوع غير مؤكد يُعرض «غير مؤكد» — لا نخترع
 * نوعاً أبداً (سكني مثلاً لا يؤكده اسم الشبكة وحده). */
enum class IpKind { DATACENTER, VPN, UNKNOWN }

fun ipKindLabel(kind: IpKind): String = when (kind) {
    IpKind.DATACENTER -> tr("مركز بيانات")
    IpKind.VPN -> tr("VPN")
    IpKind.UNKNOWN -> tr("غير مؤكد")
}

/** نتيجة فحص IP تبويب: العنوان + البلد (رمز ISO مثل US، أو
 * null إن غاب) + المنظمة المعلنة + النوع المشتق. */
data class IpInfo(
    val ip: String,
    val country: String?,
    val org: String?,
    val kind: IpKind
)

/** جلب الـ IP العام الحقيقي عبر مسار الشبكة المطابق لإعداد التبويب.
 * يعيد الـ IP نصاً أو null عند الفشل — ولا يخترع رقماً أبداً. */
object IpCheck {
    private const val URL_IP = "https://api.ipify.org"
    private const val URL_IPINFO = "https://ipinfo.io/json"
    private const val TIMEOUT_MS = 10000

    fun fetchDirect(): String? = fetch(null)

    /** مهلة قابلة للضبط (v1.6): فحص الخوادم المجانية يستخدم
     * 7 ثوانٍ — بروكسي يحتاج أكثر من ذلك لإعادة ipify عديم
     * الفائدة للتصفح أصلاً، والمهلة الأقصر تسرّع الفحص كله. */
    fun fetchViaSocks(host: String, port: Int, timeoutMs: Int = TIMEOUT_MS): String? {
        if (host.isBlank() || port <= 0) return null
        return fetch(Proxy(Proxy.Type.SOCKS, InetSocketAddress(host, port)), timeoutMs)
    }

    /** فحص بروكسي SOCKS5 واحد (v1.8 — استيراد حسابات Muse):
     * بمصادقة يمر عبر مرحّل محلي مؤقت يحقن user:pass (Java
     * Proxy لا يعرف المصادقة)، وبلا مصادقة مباشرة عبره.
     * يعيد IP الخروج الفعلي أو null — لا يُسمّى غير المفحوص
     * عاملاً أبداً. */
    fun fetchViaSocksAuth(
        host: String, port: Int, user: String, pass: String,
        timeoutMs: Int = TIMEOUT_MS
    ): String? {
        if (host.isBlank() || port <= 0) return null
        if (user.isBlank()) return fetchViaSocks(host, port, timeoutMs)
        val relay = LocalSocksRelay(
            service = null,
            upstreamHost = host,
            upstreamPort = port,
            upstreamUser = user,
            upstreamPass = pass,
            onProtectionFallback = {}
        )
        return try {
            relay.start()
            fetchViaSocks("127.0.0.1", relay.tcpPort, timeoutMs)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { relay.stop() }
        }
    }

    /** IP خروج حساب Muse عبر مساره الفعلي (v1.8): بروكسيه
     * (عبر مرحّله الحيّ إن كانت جلسته مفتوحة، وإلا مرحّل
     * مؤقت بنفس البيانات) أو مباشر. بروكسي مفقود = null
     * بصراحة، لا فحص مباشر يعرض IP خاطئاً. */
    fun fetchForMuseAccount(ctx: Context, account: MuseAccount): String? {
        if (!account.useProxy) return fetchDirect()
        val proxy = MuseAccountStore.resolvedProxy(ctx, account) ?: return null
        if (proxy.user.isNotBlank()) {
            val relayPort = MuseAccountStore.readRelayPort(ctx, account.slot)
            if (relayPort != null) {
                fetchViaSocks("127.0.0.1", relayPort)?.let { return it }
            }
        }
        return fetchViaSocksAuth(proxy.host, proxy.port, proxy.user, proxy.pass)
    }

    /** معلومات خروج حساب Muse الكاملة (IP + بلد) عبر بروكسيه
     * (v2.1 — كشف التسرب): ipinfo.io عبر مرحّل الحساب الحيّ إن
     * كانت جلسته مفتوحة، وإلا مرحّل مؤقت بنفس البيانات، وبلا
     * مصادقة مباشرة عبر البروكسي. حساب مباشر = معلومات
     * الاتصال المباشر. بروكسي مفقود = null بصراحة. */
    fun fetchIpInfoForMuseAccount(ctx: Context, account: MuseAccount): IpInfo? {
        if (!account.useProxy) return fetchIpInfo(null)
        val proxy = MuseAccountStore.resolvedProxy(ctx, account) ?: return null
        if (proxy.user.isBlank()) {
            return fetchIpInfo(
                Proxy(Proxy.Type.SOCKS, InetSocketAddress(proxy.host, proxy.port))
            )
        }
        val relayPort = MuseAccountStore.readRelayPort(ctx, account.slot)
        if (relayPort != null) {
            fetchIpInfo(
                Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", relayPort))
            )?.let { return it }
        }
        val relay = LocalSocksRelay(
            service = null,
            upstreamHost = proxy.host,
            upstreamPort = proxy.port,
            upstreamUser = proxy.user,
            upstreamPass = proxy.pass,
            onProtectionFallback = {}
        )
        return try {
            relay.start()
            fetchIpInfo(
                Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", relay.tcpPort))
            )
        } catch (e: Exception) {
            null
        } finally {
            runCatching { relay.stop() }
        }
    }

    fun fetchForTab(ctx: Context, tab: TabRecord): String? {
        return when (val route = routeForTab(ctx, tab)) {
            is Route.Direct -> fetch(null)
            is Route.Via -> fetch(route.proxy)
            is Route.Unavailable -> null
        }
    }

    /** معلومات الخروج الكاملة لتبويب (IP + بلد + نوع) عبر
     * ipinfo.io المجاني (بلا مفتاح: 50 ألف طلب شهرياً) —
     * عبر مسار التبويب نفسه. null عند أي فشل. */
    fun fetchIpInfoForTab(ctx: Context, tab: TabRecord): IpInfo? {
        val proxy = when (val route = routeForTab(ctx, tab)) {
            is Route.Direct -> null
            is Route.Via -> route.proxy
            is Route.Unavailable -> return null
        }
        return fetchIpInfo(proxy)
    }

    /** مسار الشبكة لتبويب: مباشر، أو عبر بروكسي، أو غير
     * متاح (تبويب بمصادقة ومرحّله غير يعمل — فالفحص المباشر
     * سيعرض IP خاطئاً، لذلك نرجع غير متاح بصراحة). */
    private sealed interface Route {
        data object Direct : Route
        data class Via(val proxy: Proxy) : Route
        data object Unavailable : Route
    }

    private fun routeForTab(ctx: Context, tab: TabRecord): Route = when (tab.proxyMode) {
        ProxyMode.TOR -> Route.Via(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", tabTorPort(tab.id))))
        // الاحترافي: البروكسي هو Tor أيضاً (VPN طبقة تحته على مستوى
        // النظام) — فالـ IP الظاهر للمواقع هو IP خروج Tor، وهذا ما نفحصه.
        ProxyMode.PROFESSIONAL -> Route.Via(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", tabTorPort(tab.id))))
        ProxyMode.SOCKS5 -> {
            if (tab.socksUser.isNotBlank()) {
                // Gecko لا يعرف المصادقة — الفحص يمر عبر مرحّل
                // التبويب المحلي نفسه الذي يمر عبره التصفح.
                val relayPort = TabRelayManager.readRelayPort(ctx, tab.id)
                if (relayPort != null) Route.Via(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", relayPort)))
                else Route.Unavailable
            } else if (tab.socksHost.isNotBlank() && tab.socksPort > 0) {
                Route.Via(Proxy(Proxy.Type.SOCKS, InetSocketAddress(tab.socksHost, tab.socksPort)))
            } else {
                Route.Unavailable
            }
        }
        else -> Route.Direct
    }

    private fun fetch(proxy: Proxy?, timeoutMs: Int = TIMEOUT_MS): String? {
        return try {
            val conn = if (proxy == null) {
                URL(URL_IP).openConnection() as HttpURLConnection
            } else {
                URL(URL_IP).openConnection(proxy) as HttpURLConnection
            }
            conn.apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", "Ocean Agents/1.0")
            }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader().readText().trim()
            conn.disconnect()
            body.takeIf { it.matches(Regex("[0-9a-fA-F:.]{7,45}")) }
        } catch (e: Exception) {
            null
        }
    }

    /** استجابة ipinfo.io المجانية (مُتحقق منها 2026-12-10، بلا
     * مفتاح): ip, city, region, country, loc, org مثل
     * "AS13335 Cloudflare, Inc.", postal, timezone, readme.
     * لا حقل نوع فيها — النوع يُشتق من org فقط (انظر deriveKind). */
    private fun fetchIpInfo(proxy: Proxy?): IpInfo? {
        return try {
            val conn = if (proxy == null) {
                URL(URL_IPINFO).openConnection() as HttpURLConnection
            } else {
                URL(URL_IPINFO).openConnection(proxy) as HttpURLConnection
            }
            conn.apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", "Ocean Agents/1.0")
            }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            val o = JSONObject(body)
            val ip = o.optString("ip", "")
            if (ip.isEmpty() || !ip.matches(Regex("[0-9a-fA-F:.]{7,45}"))) return null
            val org = o.optString("org", "").ifEmpty { null }
            IpInfo(
                ip = ip,
                country = o.optString("country", "").ifEmpty { null },
                org = org,
                kind = deriveKind(org)
            )
        } catch (e: Exception) {
            null
        }
    }

    /** اشتقاق النوع من اسم المنظمة/ASN فقط:
     * - فيه "vpn" أو "proxy" ← VPN.
     * - فيه كلمة استضافة/سحابة أو اسم مزوّد سحابي معروف ← مركز بيانات.
     * - غير ذلك ← غير مؤكد (لا ندّعي «سكني» من الاسم وحده).
     * ملاحظة: "google" متعمَّد غيابها — Google Fiber سكني وGoogle
     * Cloud مركز بيانات ولا يميزهما الاسم وحده. */
    fun deriveKind(org: String?): IpKind {
        val o = org?.lowercase() ?: return IpKind.UNKNOWN
        if (o.contains("vpn") || o.contains("proxy")) return IpKind.VPN
        val datacenterMarks = listOf(
            "hosting", "cloud", "datacenter", "data center", "vps",
            "dedicated server", "amazon", "microsoft", "oracle",
            "alibaba", "digitalocean", "ovh", "hetzner", "linode",
            "vultr", "contabo", "kamatera", "ionos"
        )
        if (datacenterMarks.any { o.contains(it) }) return IpKind.DATACENTER
        return IpKind.UNKNOWN
    }
}
