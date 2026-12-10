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
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** خادم SOCKS5 مجاني تم التحقق منه (IP الظاهر يساوي IP البروكسي
 * وزمن الاستجابة أقل من 3 ثوانٍ). */
data class FreeSocks5(val host: String, val port: Int, val latencyMs: Long, val source: String = "")

data class FreeServersResult(
    val ovpn: List<GateServer>,
    val socks5: List<FreeSocks5>,
    val fetchedAt: Long,
    val checkedCount: Int,
    val workingCount: Int,
    /** مرشحون في مجموعة الفحص لكل مصدر (بعد إزالة المكررات). */
    val sourceCounts: Map<String, Int> = emptyMap(),
    /** من اجتاز الفحص الصحي لكل مصدر. */
    val passedBySource: Map<String, Int> = emptyMap()
) {
    fun fetchedAtText(): String {
        val f = SimpleDateFormat("HH:mm yyyy-MM-dd", Locale.getDefault())
        return f.format(Date(fetchedAt))
    }
}

/** حالة تقدّم الجلب الحيّة (v1.3): حالة كل مصدر
 * (fetching | done:N | failed) + عدد المفحوصين والعاملين. */
data class FetchProgress(
    val phase: String = "idle",
    val sources: Map<String, String> = emptyMap(),
    val checked: Int = 0,
    val totalCandidates: Int = 0,
    val working: Int = 0
)

/** زر «جلب الخوادم المجانية» (v1.3).
 *
 * يجلب بالتوازي فعلاً: (أ) قائمة VPNGate OpenVPN عبر
 * VpnGateStore (المصدر الأساسي + مرآة jsDelivr، مع تخزين
 * محلي)؛ (ب) قوائم SOCKS5 مجانية من ProxyScrape v4 و
 * Geonode و TheSpeedX و monosans — الأربعة معاً بـ async
 * (مهلة اتصال 8 ثوانٍ وقراءة 10 ثوانٍ لكل مصدر بدل
 * 15+20 ثانية متسلسلة)، ثم تُفحص صحتها بالتزامن: GET إلى
 * https://api.ipify.org عبر كل مرشح (مهلة 10 ثوانٍ،
 * والتحقق من الشهادة مفعّل افتراضياً في
 * HttpsURLConnection)، ويُحتفظ فقط بمن يعيد IP يساوي IP
 * البروكسي نفسه وزمن استجابة < 3 ثوانٍ — أفضل 10، مع
 * إيقاف مبكر: يتوقف الفحص فور العثور على 10 خوادم عاملة.
 * اسم المصدر يُحفظ مع كل خادم ويُعرض بجانبه.
 *
 * تقدّم حي: حالة كل مصدر وعدد المفحوصين والعاملين تُعرض
 * أثناء الجلب، والنتائج المخزّنة تظهر فوراً قبل اكتماله،
 * ونتائج SOCKS تُنشر فور فحصها دون انتظار VPNGate، وزر
 * الإلغاء يوقف الجلب فعلاً ويُبقي ما نُشر.
 *
 * نتيجة قياس حقيقية (2026-12-07، من جهاز البناء — فاحص
 * SOCKS5 مستقل يطابق فحص التطبيق): 0 من 40 مرشحاً عمل في
 * كل مصدر (ProxyScrape 0/40، TheSpeedX 0/40، monosans
 * 0/40) — قوائم SOCKS5 المجانية الآن شبه فارغة من الخوادم
 * الحقيقية (أغلبها يرد ببايتات غير SOCKS5 أو يقطع الاتصال
 * عند المصافحة). لذلك الشاشة تعرض «لم يُعثر على خادم
 * يعمل» بصراحة بدل عرض خوادم غير مُتحقق منها. PubProxy
 * غير موصول: لم يُتحقق من نقطة نهايته (فشل الجلب بخطأ
 * شبكة من بيئة البناء).
 *
 * الجلب يدوي فقط بزر الضغط — لا جلب في الخلفية. النتائج
 * تُخزَّن في filesDir/free-servers.json. */
object FreeServers {
    private const val FILE = "free-servers.json"
    private const val MAX_CANDIDATES = 40
    private const val MAX_WORKING = 10
    private const val MAX_LATENCY_MS = 3000L
    /** مهلة جلب VPNGate الكلية (الأساسي ثم المرآة) — بعده
     * تُنشر نتائج SOCKS وحدها وتُستخدم ذاكرة VPNGate. */
    private const val VPNGATE_TIMEOUT_MS = 60_000L

    private val sourceNames = listOf("ProxyScrape", "Geonode", "TheSpeedX", "monosans")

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

    private fun updateProgress(transform: (FetchProgress) -> FetchProgress) {
        synchronized(progressLock) { fetchProgress = transform(fetchProgress) }
    }

    /** يعرض النتيجة المخزّنة فوراً (قبل أي جلب جديد) إن وُجدت. */
    fun showCached(ctx: Context) {
        if (lastResult == null) lastResult = loadCached(ctx)
    }

    /** يوقف الجلب الجاري فعلاً ويُبقي ما نُشر من نتائج. */
    fun cancelFetch() {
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
                        source = s.optString("source", "")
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
                passedBySource = readCounts("passedBySource")
            )
        }.getOrNull()
    }

    fun fetchAll(ctx: Context, scope: CoroutineScope) {
        if (loading) return
        loading = true
        lastError = ""
        showCached(ctx)
        fetchProgress = FetchProgress(
            phase = "fetching",
            sources = sourceNames.associateWith { "fetching" }
        )
        fetchJob = scope.launch {
            try {
                // VPNGate بالتوازي مع قوائم SOCKS — لا يوقفها بعد اليوم.
                val ovpnDeferred = async(Dispatchers.IO) {
                    withTimeoutOrNull(VPNGATE_TIMEOUT_MS) { VpnGateStore.fetch(ctx) }
                }
                val (fetch, working) = fetchAndCheckSocks()
                val socksResult = FreeServersResult(
                    ovpn = lastResult?.ovpn ?: emptyList(),
                    socks5 = working,
                    fetchedAt = System.currentTimeMillis(),
                    checkedCount = fetch.candidates.size,
                    workingCount = working.size,
                    sourceCounts = fetch.perSource,
                    passedBySource = working.groupingBy { it.source }.eachCount()
                )
                // نتائج SOCKS تُنشر فوراً دون انتظار VPNGate.
                lastResult = socksResult
                saveCached(ctx, socksResult)
                val ovpn = ovpnDeferred.await()
                if (ovpn != null) {
                    val merged = socksResult.copy(ovpn = ovpn)
                    lastResult = merged
                    saveCached(ctx, merged)
                }
                updateProgress { it.copy(phase = "done") }
                val final = lastResult
                if (final != null && final.ovpn.isEmpty() && final.socks5.isEmpty()) {
                    lastError = "لم يُعثر على أي خادم يعمل الآن — جرّب لاحقاً"
                }
            } catch (e: CancellationException) {
                updateProgress { it.copy(phase = "cancelled") }
                throw e
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
                android.util.Log.e("FreeServers", "fetchAll failed", e)
                updateProgress { it.copy(phase = "failed") }
            } finally {
                loading = false
                fetchJob = null
            }
        }
    }

    /** جلب SOCKS5 فقط (v1.6) — لنافذة اختيار بروكسي التبويب.
     * يعيد استخدام fetchSocksCandidates + checkCandidates نفسها
     * (لا تكرار لمنطق الجلب/الفحص)، ويحتفظ بقائمة OpenVPN
     * المحفوظة/الأخيرة كما هي. */
    fun fetchSocksOnly(ctx: Context, scope: CoroutineScope) {
        if (loading) return
        loading = true
        lastError = ""
        showCached(ctx)
        val prevOvpn = lastResult?.ovpn
        fetchProgress = FetchProgress(
            phase = "fetching",
            sources = sourceNames.associateWith { "fetching" }
        )
        fetchJob = scope.launch {
            try {
                val (fetch, working) = fetchAndCheckSocks()
                val result = FreeServersResult(
                    ovpn = prevOvpn ?: loadCached(ctx)?.ovpn ?: emptyList(),
                    socks5 = working,
                    fetchedAt = System.currentTimeMillis(),
                    checkedCount = fetch.candidates.size,
                    workingCount = working.size,
                    sourceCounts = fetch.perSource,
                    passedBySource = working.groupingBy { it.source }.eachCount()
                )
                lastResult = result
                saveCached(ctx, result)
                updateProgress { it.copy(phase = "done") }
                if (result.socks5.isEmpty()) {
                    lastError = "لا توجد خوادم مجانية تعمل الآن — جرّب لاحقاً"
                }
            } catch (e: CancellationException) {
                updateProgress { it.copy(phase = "cancelled") }
                throw e
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
                android.util.Log.e("FreeServers", "fetchSocksOnly failed", e)
                updateProgress { it.copy(phase = "failed") }
            } finally {
                loading = false
                fetchJob = null
            }
        }
    }

    /** جلب القوائم الأربع بالتوازي ثم فحص المرشحين مع إيقاف
     * مبكر عند 10 عاملة — المسار المشترك لـ fetchAll و
     * fetchSocksOnly. */
    private suspend fun fetchAndCheckSocks(): Pair<SocksFetch, List<FreeSocks5>> {
        val fetch = fetchSocksCandidates { src, state ->
            updateProgress { it.copy(sources = it.sources + (src to state)) }
        }
        updateProgress { it.copy(phase = "checking", totalCandidates = fetch.candidates.size) }
        val working = checkCandidates(fetch.candidates) { checked, workingCount ->
            updateProgress { it.copy(checked = checked, working = workingCount) }
        }
        return fetch to working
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
            }
            File(ctx.filesDir, FILE).writeText(o.toString())
        }
    }

    // ---------- مصادر SOCKS5 (v1.7: 4 مصادر) ----------

    /** مرشح مع مصدره — يُعرض اسم المصدر بجانب كل خادم يعمل. */
    data class SocksCandidate(val hostPort: String, val source: String)

    private data class SocksFetch(
        val candidates: List<SocksCandidate>,
        /** مرشحون في مجموعة الفحص لكل مصدر (بعد إزالة المكررات). */
        val perSource: Map<String, Int>
    )

    private const val URL_PROXYSCRAPE =
        "https://api.proxyscrape.com/v4/free-proxy-list/get" +
        "?request=display_proxies&protocol=socks5&proxy_format=ipport&format=text"
    private const val URL_GEONODE =
        "https://proxylist.geonode.com/api/proxy-list" +
        "?limit=100&page=1&sort_by=lastChecked&sort_type=desc&protocols=socks5"
    /** TheSpeedX/PROXY-List — نص عادي ip:port (SOCKS5 فقط؛
     * مُتحقق منه 2026-12-07: 3446 سطراً، كثير منها مكرر). */
    private const val URL_THESPEEDX =
        "https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt"
    /** monosans/proxy-list — نص عادي host:port (SOCKS5 فقط؛
     * مُتحقق منه 2026-12-07: 282 سطراً، وبعضها بصيغة
     * user:pass@host:port فيُتخطى — فاحصنا بلا مصادقة).
     * مخطط JSON موثّق في README (protocol/host/port/username/
     * password/timeout/exit_ip) لكن ملف socks5.txt أبسط
     * وأصغر، وهو SOCKS5 حصراً أصلاً. */
    private const val URL_MONOSANS =
        "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt"
    // PubProxy: لم يُتحقق منه — جلب
    // https://pubproxy.com/api/proxy?limit=5&format=json&type=socks5
    // فشل بخطأ شبكة (DNS/مهلة) من بيئة البناء 2026-12-07 ولم
    // يُعاد المحاولة، فهو غير موصول عمداً بدل تخمين نقطة نهاية.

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
                    val port = o.optInt("port", 0)
                    if (ip.isNotEmpty() && port > 0) out += "$ip:$port"
                }
            }
        }
        return out
    }

    /** جلب المرشحين من كل المصادر بالتوازي (v1.3): الأربعة
     * معاً بـ async — كان متسلسلاً فبلغت المهلات وحدها
     * حتى 140 ثانية. يُبلَّغ عن كل مصدر فور اكتماله
     * (done:N أو failed)، ثم تُزال المكررات عبر كل المصادر
     * (أول مصدر يرى العنوان يكسبه)، ثم تُخلط القوائم
     * بالتناوب حتى MAX_CANDIDATES حتى يحصل كل مصدر على
     * حصة عادلة من الفحص بدل أن يملأ مصدر واحد القائمة كلها. */
    private suspend fun fetchSocksCandidates(
        onSource: (String, String) -> Unit
    ): SocksFetch = coroutineScope {
        val jobs = listOf(
            "ProxyScrape" to URL_PROXYSCRAPE,
            "Geonode" to URL_GEONODE,
            "TheSpeedX" to URL_THESPEEDX,
            "monosans" to URL_MONOSANS
        ).map { (src, url) ->
            async(Dispatchers.IO) {
                val body = fetchText(url)
                val list = if (body == null) {
                    emptyList()
                } else if (src == "Geonode") {
                    parseGeonode(body)
                } else {
                    parseIpPortList(body)
                }
                // فشل الجلب نفسه (شبكة/مهلة) يُميَّز عن قائمة
                // فارغة مشروعة — كلاهما صفر مرشحين لكن الأول خطأ.
                onSource(src, if (body == null) "failed" else "done:${list.size}")
                src to list
            }
        }
        val perSourceLists = LinkedHashMap<String, List<String>>()
        jobs.awaitAll().forEach { (src, list) -> perSourceLists[src] = list }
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
        SocksFetch(out, out.groupingBy { it.source }.eachCount())
    }

    /** مهلة أقصر (v1.3): اتصال 8 ثوانٍ وقراءة 10 ثوانٍ —
     * كانت 15 + 20 ثانية لكل مصدر متسلسلاً. */
    private fun fetchText(url: String): String? = runCatching {
        val conn = URL(url).openConnection()
        conn.connectTimeout = 8_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
        conn.getInputStream().bufferedReader().use { it.readText() }
    }.getOrNull()

    // ---------- الفحص الصحي ----------

    /** فحص المرشحين بالتزامن مع إيقاف مبكر (v1.3): يتوقف
     * فور العثور على MAX_WORKING خوادم عاملة ويلغي باقي
     * الفحوص — كان ينتظر كل المرشحين الأربعين ثم يأخذ
     * أفضل 10. يُبلَّغ عن كل نتيجة فور وصولها. */
    private suspend fun checkCandidates(
        candidates: List<SocksCandidate>,
        onProgress: (Int, Int) -> Unit
    ): List<FreeSocks5> = coroutineScope {
        if (candidates.isEmpty()) return@coroutineScope emptyList()
        val channel = Channel<FreeSocks5?>(Channel.UNLIMITED)
        val jobs = candidates.map { cand ->
            async(Dispatchers.IO) {
                val parts = cand.hostPort.split(":")
                if (parts.size != 2) {
                    channel.send(null)
                    return@async
                }
                val host = parts[0]
                val port = parts[1].toIntOrNull() ?: run {
                    channel.send(null)
                    return@async
                }
                val t0 = SystemClock.elapsedRealtime()
                val ip = IpCheck.fetchViaSocks(host, port)
                val dt = SystemClock.elapsedRealtime() - t0
                // يُقبل فقط من يعيد IP يساوي IP البروكسي نفسه
                // وبزمن أقل من 3 ثوانٍ.
                if (ip != null && ip == host && dt < MAX_LATENCY_MS) {
                    channel.send(FreeSocks5(host, port, dt, cand.source))
                } else {
                    channel.send(null)
                }
            }
        }
        val closer = launch { jobs.joinAll(); channel.close() }
        val working = ArrayList<FreeSocks5>()
        var checked = 0
        try {
            for (result in channel) {
                checked++
                if (result != null) working += result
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
