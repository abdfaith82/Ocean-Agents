package com.abd.oceanagents

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tim.basevpn.connection.VpnServiceConnection
import com.tim.basevpn.state.ConnectionState
import com.tim.openvpn.OpenVPNConfigParser
import com.tim.openvpn.service.OpenVPNService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * خادم VPNGate مجاني.
 *
 * قائمة الخوادم العامة من https://www.vpngate.net/api/iphone/ (بلا مفتاح
 * ولا حساب)؛ العمود الأخير يحمل إعداد OpenVPN كاملاً مشفّراً Base64
 * (فيه شهادة CA مدمجة فيعمل كما هو مع محرك OpenVPN3 المضمّن).
 */
data class GateServer(
    val hostName: String,
    val ip: String,
    val score: Long,
    val ping: Int,
    val speed: Long,
    val countryLong: String,
    val countryShort: String,
    val uptime: Long,
    val configB64: String
) {
    val displayName: String get() = "$countryLong ($ip)"
    fun speedMbps(): Double = speed / 1_000_000.0

    /** هل إعداد هذا الخادم TCP؟ (v1.5: يُفضَّل TCP عند الاختيار
     * والتبديل التلقائي — يخترق الشبكات المقيّدة أفضل من UDP.
     * لا تُعاد كتابة سطر proto أبداً: القائمة الحية 2026-12-11
     * فيها 85 TCP من 97، وخوادم UDP الـ 12 تستمع على منافذ
     * عشوائية (1194 واحد فقط منها) فإعادة الكتابة وحدها
     * تكسرها — ولا دليل أن الخادم يستمع TCP على 443.) */
    fun isTcpConfig(): Boolean = configText().lineSequence()
        .any { it.trim().equals("proto tcp", ignoreCase = true) }

    fun configText(): String = runCatching {
        String(Base64.decode(configB64, Base64.DEFAULT), Charsets.UTF_8)
    }.getOrDefault("")
}

/**
 * جلب قائمة VPNGate وتحليلها مع تخزين نسخة محلية.
 *
 * - المصدر الأساسي vpngate.net، وإن رفض الاتصال (بعض الشبكات تحجبه)
 *   يُجرَّب مرآة jsDelivr التي تعيد نسخة CSV نفسها.
 * - الاستجابة ~1.3 ميغا وقد تستغرق 30–60 ثانية؛ مهلة القراءة 90 ثانية.
 * - التحليل: السطر الأول *vpn_servers والثاني ترويسة # والذيل * يُتجاهل.
 *   الإعداد هو الحقل الأخير دائماً وBase64 لا تحوي فواصل، فيُؤخذ بـ
 *   substringAfterLast(",") (أصح من split(limit=15) لأن حقل Message
 *   نفسه قد يحوي فواصل فتزيح الأعمدة)؛ باقي الحقول بـ split(limit=14).
 *   v1.5: التحليل تدريجي سطراً بسطر أثناء القراءة (بلا readText كامل)،
 *   وتُحفظ فقط الصفوف score > 0 && ping > 0.
 * - التنظيف قبل المحرك (v1.5): لا تُعاد كتابة proto ولا تُحذف أسطر —
 *   القائمة الحية فيها فقط توجيهات OpenVPN القياسية (12 توجيهاً +
 *   شهادات مضمّنة) بلا أي سطر SoftEther غريب يرفضه المحلل، وخوادم
 *   UDP تستمع على منافذ عشوائية فإعادة كتابة proto وحدها تكسرها.
 *   تفضيل TCP يتم عند الاختيار (أفضل TCP أولاً) لا بتعديل الإعداد.
 */
/** نتيجة جلب VPNGate المفصّلة (v1.6): الخوادم + المصدر الذي
 * نجح + سبب كل محاولة فاشلة (label to reason) لشرح الفراغ. */
data class GateFetchResult(
    val servers: List<GateServer>,
    val source: String,
    val failures: List<Pair<String, String>>
)

object VpnGateStore {
    const val PRIMARY_URL = "https://www.vpngate.net/api/iphone/"
    const val MIRROR_URL =
        "https://cdn.jsdelivr.net/gh/GeorgeXie2333/vpngate-list-mirror@main/data/vpngate.csv"
    const val MIRROR_LATEST_URL =
        "https://cdn.jsdelivr.net/gh/GeorgeXie2333/vpngate-list-mirror@latest/data/vpngate.csv"
    private const val CACHE_FILE = "vpngate.csv"

    /** حدّ زمني صارم لكل محاولة (v1.6): كان الاتصال 20 ث
     * والقراءة 90 ث خمولاً لكل مصدر متسلسلاً — حتى ~220 ث
     * على بيانات هاتف بطيئة، وwithTimeoutOrNull في المتصل
     * لا يقاطع IO حاجباً فعلق الجلب كله. الآن: اتصال 8 ث،
     * خمول قراءة 15 ث، وسقف كلي 35 ث للمحاولة يُفحص أثناء
     * القراءة سطراً بسطر فيُقطع التقطير البطيء. */
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val ATTEMPT_DEADLINE_MS = 35_000L

    fun cached(ctx: Context): List<GateServer> = runCatching {
        val f = File(ctx.filesDir, CACHE_FILE)
        if (!f.exists()) emptyList() else parseCsv(f.readText())
    }.getOrDefault(emptyList())

    /** يجلب من الشبكة ويحفظ نسخة؛ null عند فشل كل المحاولات.
     * واجهة قديمة لـ RelayViewModel وVpnController. */
    fun fetch(ctx: Context): List<GateServer>? =
        fetchDetailed(ctx).servers.ifEmpty { null }

    /** ترتيب المحاولات (v1.6): الأساسي ← مرآة jsDelivr
     * (@main) ← مرآة jsDelivr (@latest) ← إعادة الأساسي مرة
     * واحدة. كلها مُتحقق منها حياً 2026-12-14. التحليل الفارغ
     * فشلٌ لا نجاح — لا يُقبل ولا يكتب فوق مخزّن جيد أبداً. */
    fun fetchDetailed(ctx: Context): GateFetchResult {
        val attempts = listOf(
            "vpngate.net" to PRIMARY_URL,
            "jsDelivr @main" to MIRROR_URL,
            "jsDelivr @latest" to MIRROR_LATEST_URL,
            "vpngate.net (retry)" to PRIMARY_URL
        )
        val failures = ArrayList<Pair<String, String>>()
        for ((label, url) in attempts) {
            val (servers, raw, reason) = fetchIncremental(url)
            if (servers.isNotEmpty()) {
                runCatching { File(ctx.filesDir, CACHE_FILE).writeText(raw) }
                return GateFetchResult(servers, label, failures)
            }
            failures += label to (reason ?: "network")
        }
        return GateFetchResult(emptyList(), "", failures)
    }

    /** يجلب ويحلّل سطراً بسطر أثناء القراءة مع سقف زمني كلي؛
     * يعيد (الخوادم، النص الخام، سبب الفشل أو null).
     * السبب: timeout | network | empty | http:CODE. */
    private fun fetchIncremental(url: String): Triple<List<GateServer>, String, String?> {
        val started = android.os.SystemClock.elapsedRealtime()
        return try {
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36"
                )
            }
            val code = c.responseCode
            if (code != 200) {
                c.disconnect()
                return Triple(emptyList(), "", "http:$code")
            }
            val out = ArrayList<GateServer>()
            val raw = StringBuilder()
            var timedOut = false
            c.inputStream.bufferedReader().use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    if (android.os.SystemClock.elapsedRealtime() - started >
                        ATTEMPT_DEADLINE_MS
                    ) {
                        timedOut = true
                        break
                    }
                    val current = line!!
                    raw.append(current).append('\n')
                    parseLine(current)?.let { out += it }
                }
            }
            c.disconnect()
            val text = raw.toString()
            when {
                out.isNotEmpty() -> Triple(out.sortedByDescending { it.score }, text, null)
                timedOut -> Triple(emptyList(), "", "timeout")
                !text.contains("OpenVPN_ConfigData_Base64") ->
                    Triple(emptyList(), "", "empty")
                else -> Triple(emptyList(), "", "empty")
            }
        } catch (e: java.net.SocketTimeoutException) {
            Triple(emptyList(), "", "timeout")
        } catch (e: Exception) {
            Triple(emptyList(), "", "network")
        }
    }

    /** يحلّل سطر CSV واحداً إلى خادم أو null (سطر ترويسة/فارغ/
     * ناقص الأعمدة/بلا إعداد). فلترة v1.5: تُحفظ فقط الصفوف
     * score > 0 && ping > 0 (صفوف ميتة بلا نقاط أو بلا بينغ). */
    fun parseLine(raw: String): GateServer? {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("*") || line.startsWith("#")) return null
        val cfgB64 = line.substringAfterLast(",", "").trim()
        if (cfgB64.isEmpty()) return null
        val head = line.substringBeforeLast(",")
        val p = head.split(",", limit = 14)
        if (p.size < 14) return null
        val server = GateServer(
            hostName = p[0], ip = p[1],
            score = p[2].toLongOrNull() ?: 0L,
            ping = p[3].toIntOrNull() ?: 0,
            speed = p[4].toLongOrNull() ?: 0L,
            countryLong = p[5], countryShort = p[6],
            uptime = p[8].toLongOrNull() ?: 0L,
            configB64 = cfgB64
        )
        if (server.score <= 0L || server.ping <= 0) return null
        return server
    }

    fun parseCsv(text: String): List<GateServer> {
        val out = ArrayList<GateServer>()
        for (raw in text.lineSequence()) parseLine(raw)?.let { out += it }
        return out.sortedByDescending { it.score }
    }
}

/** حالة VPN الحية التي تعرضها الشاشة. */
object VpnState {
    @Volatile var status: String = "disconnected"
    @Volatile var detail: String = ""
    @Volatile var serverName: String = ""
}

/**
 * متحكم النفق عبر محرك OpenVPN3 المضمّن (مكتبة tim06).
 *
 * يستخدم خدمة المكتبة نفسها (com.tim.openvpn.service.OpenVPNService) عبر
 * VpnServiceConnection — لا يُعاد تنفيذ IOpenVPNService (الفخ المعروف:
 * يبني لكن الاتصال ميت لأن المحرك يعمل في عملية خاصة به).
 *
 * حد صريح: النفق يبدّل IP التطبيق كله دفعة واحدة — كل التبويبات تشارك
 * IP النفق نفسه في كل لحظة. «VPN منفصل لكل تبويب في نفس الوقت» مستحيل
 * في أندرويد أصلاً (نفق واحد على مستوى الجهاز). ما يقدمه هذا المتحكم
 * هو نفق واحد للمتصفح كله + Kill Switch يوقف التصفح إن انقطع النفق.
 */
object VpnController {
    var state by mutableStateOf(ConnectionState.IDLE)
        private set
    var server by mutableStateOf<GateServer?>(null)
        private set
    var manualName by mutableStateOf("")
        private set
    var publicIp by mutableStateOf("")
        private set
    var lastError by mutableStateOf("")
        private set
    var servers by mutableStateOf<List<GateServer>>(emptyList())
        private set
    var serversLoading by mutableStateOf(false)
        private set

    private var connection: VpnServiceConnection? = null
    private var pendingGate: GateServer? = null
    private var pendingManual: Pair<String, String>? = null
    private var appCtx: Context? = null
    private var userDisconnecting = false
    private var everConnected = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // v1.5: تجاوز تلقائي عند فشل الاتصال بخادم VPNGate.
    private var attemptGate: GateServer? = null
    private var attemptActive = false
    private var attemptEverConnected = false
    private var failoverAttempts = 0
    private var failoverScheduled = false
    /** خوادم ميتة في الذاكرة فقط (تُنسى بإغلاق التطبيق). */
    private val deadGateIps = mutableSetOf<String>()

    /** يملأ قائمة الخوادم الداخلية من قائمة المتصل (RelayViewModel
     * يحتفظ بقائمته الخاصة) حتى يجد التجاوز التلقائي بدائل؛
     * يدمج بلا تكرار (IP مفتاحاً) ويُبقي الأعلى نقاطاً. */
    fun offerServers(list: List<GateServer>) {
        if (list.isEmpty()) return
        val merged = (servers + list).distinctBy { it.ip }
            .sortedByDescending { it.score }
        servers = merged
    }

    /** ترتيب المرشحين: TCP أولاً ثم النقاط (v1.5). */
    private fun rankedGateServers(list: List<GateServer>): List<GateServer> =
        list.sortedWith(
            compareByDescending<GateServer> { it.isTcpConfig() }
                .thenByDescending { it.score }
        )

    private fun nextCandidate(excludeIp: String?): GateServer? =
        rankedGateServers(servers)
            .firstOrNull { it.ip != excludeIp && it.ip !in deadGateIps }

    /** Intent إذن النظام إن لزم، أو null إن كان الإذن ممنوحاً مسبقاً. */
    fun prepareIntent(ctx: Context): Intent? = VpnService.prepare(ctx)

    fun loadServers(ctx: Context) {
        val cached = VpnGateStore.cached(ctx)
        if (cached.isNotEmpty()) servers = cached
        if (serversLoading) return
        serversLoading = true
        scope.launch(Dispatchers.IO) {
            val fresh = VpnGateStore.fetch(ctx)
            withContext(Dispatchers.Main) {
                serversLoading = false
                if (!fresh.isNullOrEmpty()) servers = fresh
            }
        }
    }

    fun connect(ctx: Context, gate: GateServer, onNeedPermission: (Intent) -> Unit) {
        appCtx = ctx.applicationContext
        lastError = ""
        failoverAttempts = 0
        failoverScheduled = false
        // اتصال جديد بطلب المستخدم يلغي أي تجاوز معلّق من
        // محاولة سابقة (حتى قبل منح إذن VPN).
        attemptGate = null
        attemptActive = false
        val intent = prepareIntent(ctx)
        if (intent != null) {
            pendingGate = gate
            onNeedPermission(intent)
            return
        }
        doConnect(ctx, gate.configText(), gate.displayName, gate)
    }

    /** اتصال بإعداد OpenVPN يدوي (خوادم المستخدم اليدوية) عبر المحرك نفسه.
     * مُنقولة من Claude (v31): يستدعيها RelayViewModel.connectManualOpenVpn. */
    fun connectConfig(ctx: Context, configText: String, displayName: String, onNeedPermission: (Intent) -> Unit) {
        appCtx = ctx.applicationContext
        lastError = ""
        attemptGate = null
        attemptActive = false
        failoverScheduled = false
        val intent = prepareIntent(ctx)
        if (intent != null) {
            pendingManual = configText to displayName
            onNeedPermission(intent)
            return
        }
        doConnect(ctx, configText, displayName, null)
    }

    /** يُستدعى بعد موافقة المستخدم على إذن VPN من النظام. */
    fun retryPending(ctx: Context) {
        appCtx = ctx.applicationContext
        val g = pendingGate
        if (g != null) {
            pendingGate = null
            doConnect(ctx, g.configText(), g.displayName, g)
            return
        }
        val m = pendingManual
        if (m != null) {
            pendingManual = null
            doConnect(ctx, m.first, m.second, null)
        }
    }

    private fun doConnect(ctx: Context, configText: String, displayName: String, gate: GateServer?) {
        appCtx = ctx.applicationContext
        pendingGate = null
        pendingManual = null
        // v1.5: محاولة VPNGate جديدة — تُصفّر علامة الجدولة فقط؛
        // عدّاد التجاوز و«الميتة» يعيشان عبر المحاولات.
        if (gate != null) {
            attemptGate = gate
            attemptActive = true
            attemptEverConnected = false
            failoverScheduled = false
        } else {
            // إعداد يدوي: لا تجاوز تلقائي — ويُلغى أي تجاوز
            // معلّق من محاولة VPNGate سابقة.
            attemptGate = null
            attemptActive = false
            failoverScheduled = false
        }
        // v1.5: نفق واحد فقط على الجهاز — أوقف محركات VPN الأخرى
        // (WireGuard / tun2socks / Mysterium) قبل تشغيل OpenVPN.
        VpnEngineController.stopOtherEngines(ctx, VpnEngine.OPENVPN)
        val cfg = runCatching { OpenVPNConfigParser.parse(configText) }.getOrNull()
        if (cfg == null || configText.isBlank()) {
            // إعداد خادم VPNGate معطوب: جرّب التالي تلقائياً؛
            // والإعداد اليدوي يفشل مغلقاً بلا تجاوز (لا قائمة له).
            if (gate != null) {
                disconnectInternal()
                state = ConnectionState.IDLE
                scheduleFailover(ctx)
            } else {
                lastError = "bad_config"
                VpnState.status = "error"
                VpnState.detail = "إعداد OpenVPN غير صالح"
                writeSharedState()
            }
            return
        }
        userDisconnecting = false
        disconnectInternal()
        server = gate
        manualName = if (gate == null) displayName else ""
        state = ConnectionState.CONNECTING
        VpnState.status = "connecting"
        VpnState.detail = displayName
        VpnState.serverName = displayName
        writeSharedState()
        connection = object : VpnServiceConnection(
            ctx.applicationContext,
            OpenVPNService::class.java,
            { st -> onState(st) },
            scope
        ) {}
        // v1.7: نطاق «التطبيق فقط» — تُمرَّر حزمتنا وحدها في
        // allowedApps. تنبيه موثّق بفحص AAR ‏tim06 1.1.3/
        // basevpnprotocols 1.1.1 (javap ‏2026-12-15): القائمة
        // تصل إلى ProtocolsVpnService.allowedApplications لكن
        // OpenVPNService.startTun لا يستدعي addAllowedApplication
        // أبداً، فالمكتبة الحالية لا تطبّق القصر فعلياً ويبقى
        // OpenVPN على الجهاز كاملاً — والواجهة تقول ذلك صراحة.
        // تمرير القائمة صحيح ومستقبلي إن أصلحت المكتبة التطبيق.
        runCatching {
            connection?.start(cfg, setOf(ctx.packageName), displayName)
        }.onFailure {
            if (gate != null) {
                disconnectInternal()
                state = ConnectionState.IDLE
                scheduleFailover(ctx)
            } else {
                lastError = "start_failed"
                VpnState.status = "error"
                VpnState.detail = "تعذّر بدء النفق: ${it.message}"
                writeSharedState()
            }
        }
    }

    /** يجدول محاولة الخادم التالي بعد فشل محاولة VPNGate.
     * لا يدّعي سبب الفشل: ConnectionState في tim06 بلا قيم
     * AUTH_FAILED أو DECRYPT_ERROR (7 قيم فقط) فلا تمييز ممكن —
     * يجرّب التالي فحسب. حتى 3 محاولات تجاوز. */
    private fun scheduleFailover(ctx: Context) {
        val failedGate = attemptGate ?: return
        if (failoverScheduled) return
        failoverScheduled = true
        scope.launch {
            delay(1500)
            failoverScheduled = false
            if (!attemptActive || attemptEverConnected || userDisconnecting) return@launch
            if (attemptGate != failedGate) return@launch
            if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING ||
                state == ConnectionState.READYFORCONNECT
            ) return@launch
            if (failoverAttempts >= 3) {
                failClosed()
                return@launch
            }
            deadGateIps += failedGate.ip
            val next = nextCandidate(failedGate.ip)
            if (next == null) {
                failClosed()
                return@launch
            }
            failoverAttempts++
            VpnState.detail = trf("فشل %s — جرّب خادماً آخر…", failedGate.displayName)
            writeSharedState()
            doConnect(ctx.applicationContext, next.configText(), next.displayName, next)
        }
    }

    /** فشل نهائي مغلق: يقطع أي نفق نصف مفتوح ويُظهر الخطأ
     * (لا يترك نفقاً نصف مفتوح ولا يعيد الاتصال بصمت). */
    private fun failClosed() {
        disconnectInternal()
        server = null
        manualName = ""
        attemptGate = null
        attemptActive = false
        failoverScheduled = false
        state = ConnectionState.IDLE
        lastError = "gate_failed_all"
        VpnState.status = "error"
        VpnState.detail = tr("فشل الاتصال بكل خوادم VPNGate المتاحة — جرّب لاحقاً أو استخدم WARP")
        VpnState.serverName = ""
        writeSharedState()
    }

    private fun onState(st: ConnectionState) {
        val wasConnected = everConnected && state == ConnectionState.CONNECTED
        state = st
        if (st == ConnectionState.CONNECTED) {
            // v1.5: اتصال ناجح — تنتهي محاولة التجاوز التلقائي.
            attemptEverConnected = true
            attemptActive = false
        }
        val name = server?.displayName ?: manualName
        VpnState.status = when (st) {
            ConnectionState.CONNECTED -> "connected"
            ConnectionState.CONNECTING, ConnectionState.READYFORCONNECT -> "connecting"
            ConnectionState.DISCONNECTING, ConnectionState.DISCONNECTED, ConnectionState.IDLE -> "disconnected"
            ConnectionState.PERMISSION_NOT_GRANTED -> "error"
        }
        VpnState.detail = when (st) {
            ConnectionState.CONNECTED -> "متصل عبر $name"
            ConnectionState.PERMISSION_NOT_GRANTED -> "امنح إذن VPN من النظام ثم أعد الاتصال"
            ConnectionState.CONNECTING -> name
            else -> ""
        }
        VpnState.serverName = if (st == ConnectionState.CONNECTED) name else ""
        if (st == ConnectionState.CONNECTED) {
            everConnected = true
            // إعادة الاتصال تلغي حالة «الانقطاع» التي أوقفها Kill Switch
            appCtx?.let { UnderwaterState.update(it) { s -> s.copy(vpnDropped = false) } }
            scope.launch { delay(4000); refreshPublicIp() }
        }
        if (st == ConnectionState.DISCONNECTED || st == ConnectionState.IDLE) {
            // انقطاع غير متعمّد بعد اتصال ناجح = Kill Switch يوقف التصفح
            if (wasConnected && !userDisconnecting) {
                appCtx?.let { UnderwaterState.update(it) { s -> s.copy(vpnDropped = true) } }
            }
            // v1.5: فشل محاولة VPNGate قبل أي اتصال ناجح = تجاوز
            // تلقائي إلى الخادم التالي (حتى 3 محاولات).
            if (attemptActive && !attemptEverConnected && !userDisconnecting && attemptGate != null) {
                appCtx?.let { scheduleFailover(it) }
            }
        }
        writeSharedState()
    }

    fun disconnect() {
        userDisconnecting = true
        attemptActive = false
        attemptGate = null
        failoverAttempts = 0
        failoverScheduled = false
        disconnectInternal()
        server = null
        manualName = ""
        state = ConnectionState.IDLE
        VpnState.status = "disconnected"
        VpnState.detail = ""
        VpnState.serverName = ""
        appCtx?.let { UnderwaterState.update(it) { s -> s.copy(vpnDropped = false) } }
        writeSharedState()
    }

    private fun disconnectInternal() {
        runCatching { connection?.stop() }
        runCatching { connection?.stopServiceIfNeed(true) }
        connection = null
    }

    /**
     * تدوير IP: يقطع النفق الحالي ويتصل بخادم عشوائي آخر (من أفضل 30
     * حسب النقاط، وبعنوان مختلف عن الحالي). إن لم يكن متصلاً أصلاً
     * يتصل مباشرة بخادم عشوائي.
     */
    fun rotate(ctx: Context, onNeedPermission: (Intent) -> Unit) {
        appCtx = ctx.applicationContext
        val pool = rankedGateServers(servers)
            .filter { it.ip != server?.ip && it.ip !in deadGateIps }
            .take(30)
        val pick = pool.randomOrNull() ?: return
        scope.launch {
            disconnectInternal()
            delay(800)
            val intent = prepareIntent(ctx)
            if (intent != null) {
                pendingGate = pick
                onNeedPermission(intent)
                return@launch
            }
            doConnect(ctx, pick.configText(), pick.displayName, pick)
        }
    }

    /** تدوير بقائمة خوادم يمرّرها المتصل (RelayViewModel.rotateGateIp يمرّر
     * gateServers الخاصة به)؛ القائمة الداخلية servers هي الافتراضية. */
    fun rotate(ctx: Context, servers: List<GateServer>, onNeedPermission: (Intent) -> Unit) {
        appCtx = ctx.applicationContext
        val pool = rankedGateServers(servers)
            .filter { it.ip != server?.ip && it.ip !in deadGateIps }
            .take(30)
        val pick = pool.randomOrNull() ?: return
        scope.launch {
            disconnectInternal()
            delay(800)
            val intent = prepareIntent(ctx)
            if (intent != null) {
                pendingGate = pick
                onNeedPermission(intent)
                return@launch
            }
            doConnect(ctx, pick.configText(), pick.displayName, pick)
        }
    }

    fun connectBest(ctx: Context, onNeedPermission: (Intent) -> Unit) {
        val best = rankedGateServers(servers)
            .firstOrNull { it.ip !in deadGateIps } ?: return
        connect(ctx, best, onNeedPermission)
    }

    /**
     * الوضع الاحترافي: عند فتح تبويب احترافي، يتصل بأفضل خادم VPN
     * تلقائياً إن لم يكن النفق متصلاً أو قيد الاتصال. ينتظر قائمة
     * الخوادم حتى 45 ثانية (قد يكون أول جلب من الشبكة)؛ إن لم تصل
     * القائمة أو فشل الاتصال، يبقى التبويب يعمل عبر Tor فقط ويعرض
     * شارة «VPN غير متصل» — ولا يدّعي أبداً أن VPN متصل وهو ليس كذلك.
     */
    fun ensureConnectedForProfessional(ctx: Context, onNeedPermission: (Intent) -> Unit) {
        appCtx = ctx.applicationContext
        if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING ||
            state == ConnectionState.READYFORCONNECT
        ) return
        loadServers(ctx)
        scope.launch {
            var waited = 0
            while (servers.isEmpty() && waited < 45) {
                delay(1000)
                waited++
            }
            if (servers.isEmpty()) {
                lastError = "no_servers"
                return@launch
            }
            if (state != ConnectionState.CONNECTED && state != ConnectionState.CONNECTING) {
                connectBest(ctx, onNeedPermission)
            }
        }
    }

    private var lastProRotateMs = 0L

    /**
     * تدوير VPN عند فتح تبويب احترافي جديد (مهلة 20 ثانية بين كل
     * تدوير وآخر حتى لا يُغرق النفق بإعادة اتصال متكررة). يعيد true
     * إن بدأ التدوير فعلاً، وfalse إن كان النفق غير متصل أو لم تنتهِ
     * المهلة بعد — وفي الحالتين لا يُعاد الاتصال خفيةً.
     * ملاحظة صادقة: التدوير يبدّل IP المتصفح كله دفعة واحدة (نفق
     * واحد على مستوى الجهاز)، وليس IP تبويب واحد فقط.
     */
    fun rotateProfessional(ctx: Context, onNeedPermission: (Intent) -> Unit): Boolean {
        if (state != ConnectionState.CONNECTED) return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastProRotateMs < 20_000L) return false
        lastProRotateMs = now
        rotate(ctx, onNeedPermission)
        return true
    }

    /** يقرأ عنوان IP العام الحالي (قبل VPN أو بعده) من ipify. */
    fun refreshPublicIp() {
        scope.launch(Dispatchers.IO) {
            val ip = runCatching {
                val c = (URL("https://api.ipify.org").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("User-Agent", "Ocean Agents/1.0")
                }
                if (c.responseCode != 200) return@runCatching ""
                c.inputStream.bufferedReader().use { it.readText().trim() }
            }.getOrNull().orEmpty()
            if (ip.matches(Regex("[0-9a-fA-F:.]{7,45}"))) {
                withContext(Dispatchers.Main) {
                    publicIp = ip
                    // v1.3: يُكتب IP العام في الملف المشترك حتى تقرأه
                    // عمليات التبويبات (صف VPN في قائمة ⋮).
                    appCtx?.let { c ->
                        UnderwaterState.update(c) { s -> s.copy(vpnIp = ip) }
                    }
                }
            }
        }
    }

    /** يكتب حالة VPN في الملف المشترك حتى تقرأه عمليات التبويبات
     * (Kill Switch يعتمد عليه لإيقاف التصفح عند الانقطاع).
     * v1.5: يملك حقل المحرك أيضاً — OpenVPN متصل/يتصل يعني
     * المحرك openvpn؛ ومنقطع يعني none فقط إن كان المحرك
     * الحالي openvpn (حتى لا يمحو ملكية محرك آخر). */
    private fun writeSharedState() {
        val ctx = appCtx ?: return
        UnderwaterState.update(ctx) { s ->
            val engine = when (VpnState.status) {
                "connected", "connecting" -> "openvpn"
                "disconnected" -> if (s.vpnEngine == "openvpn") "none" else s.vpnEngine
                else -> s.vpnEngine
            }
            s.copy(
                vpnStatus = VpnState.status,
                vpnDetail = VpnState.detail,
                vpnServer = VpnState.serverName,
                vpnEngine = engine
            )
        }
    }
}
