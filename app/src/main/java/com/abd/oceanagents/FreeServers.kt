package com.abd.oceanagents

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** خادم SOCKS5 مجاني أثبت أنه يعمل: أعاد IP حقيقياً عبر
 * api.ipify.org من خلال البروكسي نفسه. exitIp هو IP الخروج
 * الفعلي الذي رآه ipify — قد يختلف عن IP المدرج (host) إن
 * كان للبروكسي مخرج آخر، ويُعرض كما هو بلا ادعاء. */
data class FreeSocks5(
    val host: String,
    val port: Int,
    val latencyMs: Long,
    val source: String = "",
    val exitIp: String = ""
)

data class FreeServersResult(
    val ovpn: List<GateServer>,
    val socks5: List<FreeSocks5>,
    val fetchedAt: Long,
    val checkedCount: Int,
    val workingCount: Int,
    /** مرشحون في مجموعة الفحص لكل مصدر (بعد إزالة المكررات). */
    val sourceCounts: Map<String, Int> = emptyMap(),
    /** من اجتاز الفحص الصحي لكل مصدر. */
    val passedBySource: Map<String, Int> = emptyMap(),
    /** كم وصل من كل مصدر قبل إزالة المكررات (v1.6). */
    val fetchedBySource: Map<String, Int> = emptyMap()
) {
    fun fetchedAtText(): String {
        val f = SimpleDateFormat("HH:mm yyyy-MM-dd", Locale.getDefault())
        return f.format(Date(fetchedAt))
    }
}

/** حالة تقدّم الجلب الحيّة: حالة كل مصدر
 * (fetching | done:N | failed:reason) + عدد المفحوصين
 * والعاملين. reason: timeout | network | empty | http:CODE. */
data class FetchProgress(
    val phase: String = "idle",
    val sources: Map<String, String> = emptyMap(),
    val checked: Int = 0,
    val totalCandidates: Int = 0,
    val working: Int = 0
)

/** نص عربي لحالة مصدر واحد — مشترك بين شاشة «خوادم مجانية»
 * ونافذة اختيار بروكسي التبويب حتى لا يختلف التفسير. */
fun sourceStateText(state: String): String = when {
    state == "fetching" -> tr("جارٍ الجلب…")
    state.startsWith("done:") -> trf("وصل %s مرشحاً", state.removePrefix("done:"))
    state == "failed:timeout" -> tr("فشل: مهلة — الشبكة بطيئة أو المصدر لا يرد")
    state == "failed:network" -> tr("فشل: شبكة — قد يكون المصدر محجوباً على هذه الشبكة")
    state == "failed:empty" -> tr("وصل فارغاً — لا مرشحين")
    state.startsWith("failed:http:") -> trf("فشل: HTTP %s", state.removePrefix("failed:http:"))
    state == "failed" -> tr("فشل الجلب")
    else -> state
}

/** زر «جلب الخوادم المجانية» (أُصلح في v1.6).
 *
 * تشخيص v1.5 على هاتف عبد (بيانات هاتف، الأردن): القسمان
 * فارغان معاً والجلب «يتعطل». الأسباب في الكود:
 * 1) جلب VPNGate حاجب (blocking) بمهلة اتصال 20 ث وقراءة
 *    90 ث لكل مصدر متسلسلاً (أساسي ثم مرآة) — حتى ~220 ث —
 *    وwithTimeoutOrNull(60 ث) لا يقاطع IO حاجباً أصلاً،
 *    فعلق مؤشر التحميل دقائق. ونتيجة VPNGate لم تُنشر إلا
 *    بعد انتهاء فحص SOCKS5 كله.
 * 2) قائمة VPNGate فارغة التحليل كانت تُقبل وتكتب فوق
 *    المخزّن الجيد فتمسحه.
 * 3) أخطاء المصادر تُبتلع (null صامت) فبدا الفراغ بلا سبب.
 * 4) قائمتا GitHub الخام بلا مرآة — حجب raw يقتل مصدرين.
 * 5) فحص 40 مرشحاً دفعة واحدة على بيانات هاتف يخنق
 *    الشبكة، ومعيار ip == host و< 3 ثوانٍ رفض عاملين
 *    فعلاً (قياس تاريخي 0/40 و0/404).
 *
 * إصلاحات v1.6: قسما VPNGate وSOCKS5 يُنشران كلٌّ فور
 * وصوله مستقلاً؛ مهلات وحدّ زمني صارم لكل مصدر مع مرايا
 * jsDelivr وإعادة محاولة؛ سبب فشل لكل مصدر في الواجهة؛
 * مرشحون 64 بسقف تزامن 12 ونتائج تدريجية وإيقاف مبكر عند
 * 10 عاملة؛ معيار الفحص صار «أعاد IP حقيقياً عبر ipify»
 * مع عرض IP الخروج الفعلي — لا يُسمّى غير المُتحقق مُتحققاً.
 * النتيجة الفارغة لا تمسح قسماً مخزّناً غير فارغ أبداً.
 *
 * الجلب يدوي فقط بزر الضغط — لا جلب في الخلفية. النتائج
 * تُخزَّن في filesDir/free-servers.json. */
object FreeServers {
    private const val FILE = "free-servers.json"
    private const val MAX_CANDIDATES = 64
    private const val MAX_WORKING = 10
    private const val CHECK_CONCURRENCY = 12
    private const val CHECK_TIMEOUT_MS = 7000

    private val socksSourceNames = listOf("ProxyScrape", "Geonode", "TheSpeedX", "monosans")

    var loading by mutableStateOf(false)
        private set
    var lastResult by mutableStateOf<FreeServersResult?>(null)
        private set
    var lastError by mutableStateOf("")
        private set
    var fetchProgress by mutableStateOf(FetchProgress())
        private set

    private var fetchJob: Job? = null
    private val progressLock = Any()
    private val publishLock = Any()

    /** جيل الجلب: يزيد مع كل بدء/إلغاء حتى لا ينشر جلب قديم
     * (IO حاجب لا يُلغى فوراً) فوق نتيجة جلب أحدث. */
    @Volatile private var fetchGeneration = 0

    /** أسباب فشل المصادر في الجلب الأخير (مصدر ← سبب) لشرح
     * الفراغ بدل رسالة واحدة غامضة. */
    private val lastFailures = LinkedHashMap<String, String>()
    private var lastChecked = 0
    private var keptOldSocks = false
    private var keptOldGate = false

    private fun updateProgress(transform: (FetchProgress) -> FetchProgress) {
        synchronized(progressLock) { fetchProgress = transform(fetchProgress) }
    }

    /** يعرض النتيجة المخزّنة فوراً (قبل أي جلب جديد) إن وُجدت. */
    fun showCached(ctx: Context) {
        if (lastResult == null) lastResult = loadCached(ctx)
    }

    /** يوقف الجلب الجاري ويُبقي ما نُشر من نتائج. IO الحاجب
     * قد يكمل في الخلفية لكن جيله صار قديماً فلا ينشر شيئاً. */
    fun cancelFetch() {
        fetchGeneration++
        fetchJob?.cancel()
        fetchJob = null
        loading = false
        updateProgress { it.copy(phase = "cancelled") }
    }

    fun loadCached(ctx: Context): FreeServersResult? {
        return runCatching {
            val f = File(ctx.filesDir, FILE)
            if (!f.exists()) return null
            val o = JSONObject(f.readText())
            val ovpn = ArrayList<GateServer>()
            val arr = o.optJSONArray("ovpn")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    ovpn += GateServer(
                        hostName = s.optString("hostName"),
                        ip = s.optString("ip"),
                        score = s.optLong("score"),
                        ping = s.optInt("ping"),
                        speed = s.optLong("speed"),
                        countryLong = s.optString("countryLong"),
                        countryShort = s.optString("countryShort"),
                        uptime = s.optLong("uptime"),
                        configB64 = s.optString("configB64")
                    )
                }
            }
            val socks = ArrayList<FreeSocks5>()
            val sarr = o.optJSONArray("socks5")
            if (sarr != null) {
                for (i in 0 until sarr.length()) {
                    val s = sarr.optJSONObject(i) ?: continue
                    socks += FreeSocks5(
                        host = s.optString("host"),
                        port = s.optInt("port"),
                        latencyMs = s.optLong("latencyMs"),
                        source = s.optString("source", ""),
                        exitIp = s.optString("exitIp", "")
                    )
                }
            }
            fun readCounts(key: String): Map<String, Int> {
                val m = LinkedHashMap<String, Int>()
                val obj = o.optJSONObject(key) ?: return m
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    m[k] = obj.optInt(k, 0)
                }
                return m
            }
            FreeServersResult(
                ovpn = ovpn,
                socks5 = socks,
                fetchedAt = o.optLong("fetchedAt"),
                checkedCount = o.optInt("checkedCount"),
                workingCount = o.optInt("workingCount"),
                sourceCounts = readCounts("sourceCounts"),
                passedBySource = readCounts("passedBySource"),
                fetchedBySource = readCounts("fetchedBySource")
            )
        }.getOrNull()
    }

    fun fetchAll(ctx: Context, scope: CoroutineScope) {
        if (loading) return
        loading = true
        lastError = ""
        showCached(ctx)
        synchronized(lastFailures) { lastFailures.clear() }
        lastChecked = 0
        keptOldSocks = false
        keptOldGate = false
        val gen = ++fetchGeneration
        fetchProgress = FetchProgress(
            phase = "fetching",
            sources = (listOf("VPNGate") + socksSourceNames).associateWith { "fetching" }
        )
        fetchJob = scope.launch {
            try {
                coroutineScope {
                    // القسمان بالتوازي وكلٌّ يُنشر فور وصوله —
                    // VPNGate لا ينتظر فحص SOCKS5 بعد اليوم.
                    val gate = async(Dispatchers.IO) { fetchGateSection(ctx, gen) }
                    val socks = async { fetchSocksSection(ctx, gen) }
                    gate.await()
                    socks.await()
                }
                if (gen == fetchGeneration) {
                    updateProgress { it.copy(phase = "done") }
                    lastError = composeError()
                }
            } catch (e: CancellationException) {
                updateProgress { it.copy(phase = "cancelled") }
                throw e
            } catch (e: Exception) {
                if (gen == fetchGeneration) {
                    lastError = e.message ?: e.javaClass.simpleName
                    updateProgress { it.copy(phase = "failed") }
                }
                android.util.Log.e("FreeServers", "fetchAll failed", e)
            } finally {
                if (gen == fetchGeneration) {
                    loading = false
                    fetchJob = null
                }
            }
        }
    }

    /** جلب SOCKS5 فقط — لنافذة اختيار بروكسي التبويب.
     * نفس مسار الجلب والفحص، ويحتفظ بقسم OpenVPN كما هو. */
    fun fetchSocksOnly(ctx: Context, scope: CoroutineScope) {
        if (loading) return
        loading = true
        lastError = ""
        showCached(ctx)
        synchronized(lastFailures) { lastFailures.clear() }
        lastChecked = 0
        keptOldSocks = false
        keptOldGate = false
        val gen = ++fetchGeneration
        fetchProgress = FetchProgress(
            phase = "fetching",
            sources = socksSourceNames.associateWith { "fetching" }
        )
        fetchJob = scope.launch {
            try {
                fetchSocksSection(ctx, gen)
                if (gen == fetchGeneration) {
                    updateProgress { it.copy(phase = "done") }
                    lastError = composeError()
                }
            } catch (e: CancellationException) {
                updateProgress { it.copy(phase = "cancelled") }
                throw e
            } catch (e: Exception) {
                if (gen == fetchGeneration) {
                    lastError = e.message ?: e.javaClass.simpleName
                    updateProgress { it.copy(phase = "failed") }
                }
                android.util.Log.e("FreeServers", "fetchSocksOnly failed", e)
            } finally {
                if (gen == fetchGeneration) {
                    loading = false
                    fetchJob = null
                }
            }
        }
    }

    /** قسم VPNGate: يُنشر فور وصوله. الفارغ لا يمسح مخزّناً
     * غير فارغ، والفشل يُسجَّل بسبب لكل محاولة. */
    private fun fetchGateSection(ctx: Context, gen: Int) {
        val detailed = VpnGateStore.fetchDetailed(ctx)
        if (gen != fetchGeneration) return
        if (detailed.servers.isNotEmpty()) {
            updateProgress {
                it.copy(sources = it.sources + ("VPNGate" to "done:${detailed.servers.size}"))
            }
            publish(ctx, gen) { base ->
                (base ?: emptyResult()).copy(
                    ovpn = detailed.servers,
                    fetchedAt = System.currentTimeMillis()
                )
            }
        } else {
            val reason = detailed.failures.lastOrNull()?.second ?: "network"
            updateProgress {
                it.copy(sources = it.sources + ("VPNGate" to "failed:$reason"))
            }
            synchronized(lastFailures) {
                detailed.failures.forEach { (label, r) ->
                    lastFailures["VPNGate ($label)"] = r
                }
            }
            if (lastResult?.ovpn?.isNotEmpty() == true) keptOldGate = true
        }
    }

    /** قسم SOCKS5: جلب القوائم بالتوازي (مع مرايا) ثم فحص
     * تدريجي النشر بسقف تزامن وإيقاف مبكر عند 10 عاملة. */
    private suspend fun fetchSocksSection(ctx: Context, gen: Int) {
        val fetch = fetchSocksCandidates { src, state ->
            if (gen == fetchGeneration) {
                updateProgress { it.copy(sources = it.sources + (src to state)) }
            }
        }
        synchronized(lastFailures) { lastFailures.putAll(fetch.failures) }
        if (gen == fetchGeneration) {
            updateProgress {
                it.copy(phase = "checking", totalCandidates = fetch.candidates.size)
            }
        }
        val previousSocks = lastResult?.socks5 ?: emptyList()
        val working = checkCandidates(
            fetch.candidates,
            onProgress = { checked, workingCount ->
                if (gen == fetchGeneration) {
                    updateProgress { it.copy(checked = checked, working = workingCount) }
                }
            },
            onWorking = { partial ->
                // نشر تدريجي: العاملة تظهر أولاً بأول.
                publish(ctx, gen) { base ->
                    (base ?: emptyResult()).copy(
                        socks5 = partial,
                        fetchedAt = System.currentTimeMillis(),
                        checkedCount = fetch.candidates.size,
                        workingCount = partial.size,
                        sourceCounts = fetch.perSource,
                        passedBySource = partial.groupingBy { it.source }.eachCount(),
                        fetchedBySource = fetch.fetchedPerSource
                    )
                }
            }
        )
        lastChecked = fetch.candidates.size
        if (working.isEmpty()) {
            // فارغ لا يمسح مخزّناً غير فارغ — يُبقى ويُشرح.
            if (previousSocks.isNotEmpty()) keptOldSocks = true
            publish(ctx, gen) { base ->
                val b = base ?: emptyResult()
                b.copy(
                    socks5 = if (previousSocks.isNotEmpty()) previousSocks else emptyList(),
                    checkedCount = fetch.candidates.size,
                    workingCount = if (previousSocks.isNotEmpty()) previousSocks.size else 0,
                    sourceCounts = fetch.perSource,
                    passedBySource = if (previousSocks.isNotEmpty()) {
                        previousSocks.groupingBy { it.source }.eachCount()
                    } else {
                        emptyMap()
                    },
                    fetchedBySource = fetch.fetchedPerSource
                )
            }
        }
    }

    private fun emptyResult() = FreeServersResult(
        ovpn = emptyList(),
        socks5 = emptyList(),
        fetchedAt = System.currentTimeMillis(),
        checkedCount = 0,
        workingCount = 0
    )

    /** نشر مدمج آمن: يحفظ القسم الآخر كما هو، ولا ينشر جيل
     * قديم فوق جلب أحدث. */
    private fun publish(
        ctx: Context,
        gen: Int,
        transform: (FreeServersResult?) -> FreeServersResult
    ) {
        synchronized(publishLock) {
            if (gen != fetchGeneration) return
            val merged = transform(lastResult)
            lastResult = merged
            saveCached(ctx, merged)
        }
    }

    /** شرح الفراغ: سبب لكل مصدر فاشل + عدّادات، بدل رسالة
     * واحدة غامضة. فارغ إن نجح كل شيء ووجد عاملة. */
    private fun composeError(): String {
        val parts = ArrayList<String>()
        val failures = synchronized(lastFailures) { LinkedHashMap(lastFailures) }
        failures.forEach { (source, reason) ->
            parts += "$source: ${sourceStateText("failed:$reason")}"
        }
        val result = lastResult
        if (result != null && result.socks5.isEmpty() && lastChecked > 0) {
            parts += trf(
                "لم يعمل أي بروكسي SOCKS5 من %s مرشحاً فُحص — القوائم المجانية شبه ميتة، جرّب لاحقاً أو استخدم WARP أو VPNGate.",
                lastChecked
            )
        }
        if (keptOldSocks) {
            parts += tr("التحديث لم يجد بروكسياً عاملاً — المعروض هو نتيجة سابقة محفوظة.")
        }
        if (keptOldGate) {
            parts += tr("جلب VPNGate فشل هذه المرة — المعروض قائمة سابقة محفوظة.")
        }
        if (parts.isEmpty() && result != null &&
            result.ovpn.isEmpty() && result.socks5.isEmpty()
        ) {
            parts += tr("لم يُعثر على أي خادم يعمل الآن — جرّب لاحقاً")
        }
        return parts.joinToString("\n")
    }

    private fun saveCached(ctx: Context, r: FreeServersResult) {
        runCatching {
            val o = JSONObject().apply {
                put("fetchedAt", r.fetchedAt)
                put("checkedCount", r.checkedCount)
                put("workingCount", r.workingCount)
                val ovpnArr = JSONArray()
                r.ovpn.forEach { g ->
                    ovpnArr.put(JSONObject().apply {
                        put("hostName", g.hostName)
                        put("ip", g.ip)
                        put("score", g.score)
                        put("ping", g.ping)
                        put("speed", g.speed)
                        put("countryLong", g.countryLong)
                        put("countryShort", g.countryShort)
                        put("uptime", g.uptime)
                        put("configB64", g.configB64)
                    })
                }
                put("ovpn", ovpnArr)
                val sArr = JSONArray()
                r.socks5.forEach { s ->
                    sArr.put(JSONObject().apply {
                        put("host", s.host)
                        put("port", s.port)
                        put("latencyMs", s.latencyMs)
                        put("source", s.source)
                        put("exitIp", s.exitIp)
                    })
                }
                put("socks5", sArr)
                fun writeCounts(key: String, m: Map<String, Int>) {
                    val obj = JSONObject()
                    m.forEach { (k, v) -> obj.put(k, v) }
                    put(key, obj)
                }
                writeCounts("sourceCounts", r.sourceCounts)
                writeCounts("passedBySource", r.passedBySource)
                writeCounts("fetchedBySource", r.fetchedBySource)
            }
            File(ctx.filesDir, FILE).writeText(o.toString())
        }
    }

    // ---------- مصادر SOCKS5 ----------

    /** مرشح مع مصدره — يُعرض اسم المصدر بجانب كل خادم يعمل. */
    data class SocksCandidate(val hostPort: String, val source: String)

    private data class SocksFetch(
        val candidates: List<SocksCandidate>,
        /** مرشحون في مجموعة الفحص لكل مصدر (بعد إزالة المكررات). */
        val perSource: Map<String, Int>,
        /** كم وصل من كل مصدر قبل إزالة المكررات. */
        val fetchedPerSource: Map<String, Int>,
        /** سبب فشل كل مصدر فاشل (timeout/network/empty/http:CODE). */
        val failures: Map<String, String>
    )

    private const val URL_PROXYSCRAPE =
        "https://api.proxyscrape.com/v4/free-proxy-list/get" +
        "?request=display_proxies&protocol=socks5&proxy_format=ipport&format=text"
    private const val URL_GEONODE =
        "https://proxylist.geonode.com/api/proxy-list" +
        "?limit=100&page=1&sort_by=lastChecked&sort_type=desc&protocols=socks5"
    /** TheSpeedX/PROXY-List — نص ip:port؛ مرآة jsDelivr احتياط
     * إن حُجب raw.githubusercontent.com (مُتحقق حياً 2026-12-14:
     * المرآة تعمل، لقطة مختلفة عن raw لكنها صالحة). */
    private const val URL_THESPEEDX =
        "https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt"
    private const val URL_THESPEEDX_MIRROR =
        "https://cdn.jsdelivr.net/gh/TheSpeedX/PROXY-List@master/socks5.txt"
    /** monosans/proxy-list — نص host:port وبعض أسطره بصيغة
     * user:pass@host:port فتُتخطى (فاحصنا بلا مصادقة).
     * مرآة jsDelivr احتياط (مُتحقق حياً 2026-12-14). */
    private const val URL_MONOSANS =
        "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt"
    private const val URL_MONOSANS_MIRROR =
        "https://cdn.jsdelivr.net/gh/monosans/proxy-list@main/proxies/socks5.txt"

    private data class SourceDef(
        val name: String,
        val urls: List<String>,
        val geonode: Boolean = false
    )

    private val sourceDefs = listOf(
        SourceDef("ProxyScrape", listOf(URL_PROXYSCRAPE)),
        SourceDef("Geonode", listOf(URL_GEONODE), geonode = true),
        SourceDef("TheSpeedX", listOf(URL_THESPEEDX, URL_THESPEEDX_MIRROR)),
        SourceDef("monosans", listOf(URL_MONOSANS, URL_MONOSANS_MIRROR))
    )

    private fun parseIpPortList(body: String?): List<String> {
        if (body == null) return emptyList()
        val out = ArrayList<String>()
        body.lines().forEach { line ->
            val t = line.trim()
            // أسطر user:pass@host:port (monosans) تُتخطى — بلا مصادقة.
            if (t.isEmpty() || t.contains("@")) return@forEach
            if (t.contains(":") && t.matches(Regex("[0-9a-fA-F.:]+:[0-9]+"))) out += t
        }
        return out
    }

    private fun parseGeonode(body: String?): List<String> {
        if (body == null) return emptyList()
        val out = ArrayList<String>()
        runCatching {
            val arr = JSONObject(body).optJSONArray("data")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val ip = o.optString("ip")
                    // port في استجابة Geonode نص لا رقم (مُتحقق
                    // حياً 2026-12-14: "port":"57554") — يُحوَّل
                    // صراحة بدل الاعتماد على إكراه optInt.
                    val port = o.optString("port").toIntOrNull() ?: o.optInt("port", 0)
                    if (ip.isNotEmpty() && port > 0) out += "$ip:$port"
                }
            }
        }
        return out
    }

    /** جلب المرشحين من كل المصادر بالتوازي، ولكل مصدر مرآته
     * احتياطاً عند الفشل أو الفراغ. يُبلَّغ عن كل مصدر فور
     * اكتماله (done:N أو failed:reason)، ثم تُزال المكررات
     * وتُخلط القوائم بالتناوب حتى MAX_CANDIDATES. */
    private suspend fun fetchSocksCandidates(
        onSource: (String, String) -> Unit
    ): SocksFetch = coroutineScope {
        val jobs = sourceDefs.map { def ->
            async(Dispatchers.IO) {
                var list: List<String> = emptyList()
                var reason = "network"
                for (url in def.urls) {
                    val (body, failReason) = fetchTextDetailed(url)
                    if (body == null) {
                        reason = failReason ?: "network"
                        continue
                    }
                    list = if (def.geonode) parseGeonode(body) else parseIpPortList(body)
                    if (list.isNotEmpty()) break
                    reason = "empty"
                }
                if (list.isEmpty()) {
                    onSource(def.name, "failed:$reason")
                    Triple(def.name, emptyList<String>(), reason)
                } else {
                    onSource(def.name, "done:${list.size}")
                    Triple(def.name, list, null)
                }
            }
        }
        val perSourceLists = LinkedHashMap<String, List<String>>()
        val fetchedPerSource = LinkedHashMap<String, Int>()
        val failures = LinkedHashMap<String, String>()
        jobs.awaitAll().forEach { (src, list, failReason) ->
            perSourceLists[src] = list
            fetchedPerSource[src] = list.size
            if (failReason != null) failures[src] = failReason
        }
        val seen = LinkedHashSet<String>()
        val deduped = LinkedHashMap<String, MutableList<String>>()
        for ((src, list) in perSourceLists) {
            for (cand in list) {
                if (seen.add(cand)) {
                    deduped.getOrPut(src) { mutableListOf() } += cand
                }
            }
        }
        val lists = deduped.entries.toList()
        val idx = IntArray(lists.size)
        val out = ArrayList<SocksCandidate>()
        var progress = true
        while (out.size < MAX_CANDIDATES && progress) {
            progress = false
            for (i in lists.indices) {
                if (out.size >= MAX_CANDIDATES) break
                val (src, list) = lists[i]
                if (idx[i] < list.size) {
                    out += SocksCandidate(list[idx[i]], src)
                    idx[i]++
                    progress = true
                }
            }
        }
        SocksFetch(
            candidates = out,
            perSource = out.groupingBy { it.source }.eachCount(),
            fetchedPerSource = fetchedPerSource,
            failures = failures
        )
    }

    /** جلب نص مع سبب فشل صريح بدل null صامت (v1.6):
     * يعيد (النص، null) أو (null، سبب) حيث السبب
     * timeout | network | empty | http:CODE. */
    private fun fetchTextDetailed(url: String): Pair<String?, String?> {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 12_000
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36"
            )
            val code = conn.responseCode
            if (code != 200) {
                conn.disconnect()
                return null to "http:$code"
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            if (body.isBlank()) null to "empty" else body to null
        } catch (e: SocketTimeoutException) {
            null to "timeout"
        } catch (e: Exception) {
            null to "network"
        }
    }

    // ---------- الفحص الصحي ----------

    /** فحص المرشحين بسقف تزامن ونشر تدريجي وإيقاف مبكر
     * (v1.6): 12 فحصاً متزامناً كحد أقصى (40 دفعة واحدة على
     * بيانات هاتف كانت تخنق الشبكة فتنتهي مهلاتها)، وكل
     * عاملة تُنشر فوراً، ويتوقف عند MAX_WORKING.
     * المعيار: أعاد ipify IP حقيقياً عبر البروكسي — إثبات
     * عمل فعلي؛ IP الخروج يُحفظ ويُعرض كما هو. */
    private suspend fun checkCandidates(
        candidates: List<SocksCandidate>,
        onProgress: (Int, Int) -> Unit,
        onWorking: (List<FreeSocks5>) -> Unit
    ): List<FreeSocks5> = coroutineScope {
        if (candidates.isEmpty()) return@coroutineScope emptyList()
        val channel = Channel<FreeSocks5?>(Channel.UNLIMITED)
        val semaphore = Semaphore(CHECK_CONCURRENCY)
        val jobs = candidates.map { cand ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val parts = cand.hostPort.split(":")
                    val host = parts.getOrNull(0).orEmpty()
                    val port = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    if (parts.size != 2 || host.isBlank() || port <= 0) {
                        runCatching { channel.send(null) }
                        return@withPermit
                    }
                    val t0 = SystemClock.elapsedRealtime()
                    val ip = IpCheck.fetchViaSocks(host, port, CHECK_TIMEOUT_MS)
                    val dt = SystemClock.elapsedRealtime() - t0
                    if (ip != null) {
                        runCatching {
                            channel.send(FreeSocks5(host, port, dt, cand.source, ip))
                        }
                    } else {
                        runCatching { channel.send(null) }
                    }
                }
            }
        }
        val closer = launch { jobs.joinAll(); channel.close() }
        val working = ArrayList<FreeSocks5>()
        var checked = 0
        try {
            for (result in channel) {
                if (!currentCoroutineContext().isActive) break
                checked++
                if (result != null) {
                    working += result
                    onWorking(working.sortedBy { it.latencyMs })
                }
                onProgress(checked, working.size)
                if (working.size >= MAX_WORKING) break
            }
        } finally {
            jobs.forEach { it.cancel() }
            closer.cancel()
            channel.cancel()
        }
        working.sortedBy { it.latencyMs }
    }
}
