package com.abd.oceanagents

import android.app.ActivityManager
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/** حسابات Muse المعزولة (v1.8).
 *
 * العزل الحقيقي — بالدليل من بنية التبويبات نفسها: محرك GeckoView
 * واحد لكل عملية أندرويد، وملف تعريف (profile) المحرك يُحدَّد في
 * YAML عند إنشاء المحرك. لذلك كل حساب Muse يملك خانة ثابتة
 * (slot 1..12) مربوطة بثلاثة أشياء لا تتشارك مع أي حساب آخر:
 *  1) عملية أندرويد خاصة ‎:museN (نشاط MuseNActivity في الـ manifest).
 *  2) مجلد بروفايل دائم filesDir/gecko-profile-muse-<slot> —
 *     الكوكيز والتخزين وتسجيل الدخول يعيشون فيه ويبقون بعد إغلاق
 *     التطبيق، ولا يراهم حساب آخر لأن محركه يفتح مجلداً مختلفاً.
 *  3) ملف YAML خاص geckoview-config-muse-<slot>.yaml يحمل بروكسي
 *     هذا الحساب وحده (أو لا بروكسي).
 * الحدّ الصادق: الخانات 12 كحد أقصى — كل خانة عملية وبروفايل
 * حقيقيان، فلا حسابات «وهمية» فوقها. حذف الحساب أو مسح جلسته
 * يمسح مجلد بروفايله فعلاً (فوراً إن لم تكن عمليته حيّة، وإلا
 * بعلم مسح يُنفَّذ قبل إنشاء المحرك عند الفتح التالي مع إعادة
 * تشغيل العملية — لا مسح تحت محرك حيّ أبداً).
 *
 * تسجيل الدخول يدوي من المستخدم دائماً: لا حقن ولا أتمتة ولا
 * كشط لـ muse.ai في هذا الملف ولا في نشاط الحساب.
 * بيانات البروكسي (user/pass) مشفرة عبر SecretStore ولا تُسجَّل.
 */
const val MAX_MUSE_ACCOUNTS = 12
const val MUSE_HOME_URL = "https://muse.ai"

data class MuseProxy(
    val id: String,
    val host: String,
    val port: Int,
    val user: String,
    val pass: String,
    var lastCheckIp: String = "",
    var lastCheckAt: Long = 0L
) {
    fun label(): String = "$host:$port"
}

data class MuseAccount(
    val slot: Int,
    var name: String,
    var useProxy: Boolean,
    /** id بروكسي مستورد، أو "" إن كان البروكسي يدوياً داخل الحساب. */
    var proxyId: String,
    var inlineHost: String,
    var inlinePort: Int,
    var inlineUser: String,
    var inlinePass: String,
    var lastOpened: Long,
    val createdAt: Long,
    /** v2.0 تنظيم فقط: بريد تسمية (لا يُستخدم لتسجيل دخول آلي أبداً). */
    var email: String = "",
    var status: AccountStatus = AccountStatus.NOT_STARTED,
    var note: String = "",
    /** وقت التسجيل اليدوي (ms) — منه يُحسب عدّاد 48 ساعة. 0 = غير محدد. */
    var registeredAt: Long = 0L,
    /** v2.1 عدّاد استعمال يدوي 0–100 — التطبيق لا يقرأ استعمال
     * Muse آلياً، المستخدم يرفعه بنفسه. */
    var usagePercent: Int = 0,
    /** عتبة تحذير الاستعمال (افتراضي 80%). */
    var usageWarnThreshold: Int = 80,
    /** موعد تجدد العدّاد (ms). 0 = بلا موعد. */
    var usageResetAt: Long = 0L,
    var usagePeriod: UsagePeriod = UsagePeriod.ONCE,
    /** زمن جلسة الحساب الحيّة على هذا الجهاز (قياس محلي). */
    var sessionTodaySeconds: Long = 0L,
    var sessionTotalSeconds: Long = 0L,
    var sessionDayKey: String = "",
    /** v2.1 أساس IP الخروج المتوقع من آخر فحص سليم مؤكد. */
    var baselineIp: String = "",
    var baselineCountry: String = "",
    var baselineAt: Long = 0L,
    var lastCheckAt: Long = 0L,
    var lastCheckIp: String = "",
    var lastCheckCountry: String = "",
    var lastCheckResult: IpCheckResult = IpCheckResult.NONE,
    var checkLog: List<IpCheckLogEntry> = emptyList(),
    /** فحص تسرب خلفي اختياري كل 15 دقيقة على الأقل. */
    var bgCheckEnabled: Boolean = false,
    /** v2.3 وسوم تنظيم (جاهزة أو مخصصة) — فلترة وبحث. */
    var tags: List<String> = emptyList(),
    /** v2.3 أفاتار: إيموجي مختار أو "" لحرف الاسم على لون. */
    var avatarEmoji: String = "",
    var avatarColor: String = "0B7285",
    /** v2.3 منصة بداية الخانة ورابطها المخصص إن وُجد.
     * الخانات القديمة بلا قيمة تبقى Muse كما كانت. */
    var platform: String = "muse",
    var startUrl: String = ""
)

/** حالة الحساب اليدوية (v2.0) — يضبطها المستخدم بنفسه،
 * التطبيق لا يتحقق من أي خدمة ولا يؤتمت تسجيلاً أو استرداداً. */
enum class AccountStatus { NOT_STARTED, REGISTERED, REDEEMED, NEEDS_VERIFY }

fun accountStatusLabel(status: AccountStatus): String = when (status) {
    AccountStatus.NOT_STARTED -> tr("لم يبدأ")
    AccountStatus.REGISTERED -> tr("مسجّل")
    AccountStatus.REDEEMED -> tr("تم الاسترداد")
    AccountStatus.NEEDS_VERIFY -> tr("يحتاج تحقق")
}

fun accountStatusColor(status: AccountStatus): Color = when (status) {
    AccountStatus.NOT_STARTED -> Color(0xFF6B7280)
    AccountStatus.REGISTERED -> Color(0xFF2563EB)
    AccountStatus.REDEEMED -> Color(0xFF059669)
    AccountStatus.NEEDS_VERIFY -> Color(0xFFD97706)
}

/** مهلة الاسترداد: 48 ساعة من وقت التسجيل اليدوي. */
const val REDEMPTION_WINDOW_MS = 48L * 60L * 60L * 1000L

enum class CountdownLevel { NORMAL, WARNING, EXPIRED }

data class RedemptionCountdown(val text: String, val level: CountdownLevel)

/** عدّاد 48 ساعة: يظهر فقط لحالة «مسجّل» أو «يحتاج تحقق»
 * مع وقت تسجيل محدد. تحذير برتقالي تحت 12 ساعة، وأحمر بعد
 * الانتهاء. تنبيه بصري داخل التطبيق فقط — لا إشعارات خلفية. */
fun redemptionCountdown(account: MuseAccount, now: Long): RedemptionCountdown? {
    if (account.registeredAt <= 0L) return null
    if (account.status != AccountStatus.REGISTERED &&
        account.status != AccountStatus.NEEDS_VERIFY
    ) return null
    val remaining = account.registeredAt + REDEMPTION_WINDOW_MS - now
    if (remaining <= 0L) {
        return RedemptionCountdown(tr("انتهت مهلة 48 ساعة"), CountdownLevel.EXPIRED)
    }
    val totalMinutes = (remaining + 59_999L) / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    val text = if (hours > 0L) {
        trf("متبقٍ %s ساعة و%s دقيقة من مهلة 48 ساعة", hours.toString(), minutes.toString())
    } else {
        trf("متبقٍ %s دقيقة من مهلة 48 ساعة", minutes.toString())
    }
    val level = if (remaining < 12L * 60L * 60L * 1000L) {
        CountdownLevel.WARNING
    } else {
        CountdownLevel.NORMAL
    }
    return RedemptionCountdown(text, level)
}

fun countdownColor(level: CountdownLevel): Color = when (level) {
    CountdownLevel.NORMAL -> Color(0xFF2563EB)
    CountdownLevel.WARNING -> Color(0xFFD97706)
    CountdownLevel.EXPIRED -> Color(0xFFDC2626)
}

/** سبب رفض سطر استيراد تسمية حساب — رمز يُترجم عند العرض،
 * ولا يُعاد نص السطر نفسه (قد يحمل سراً رُفض بسببه). */
enum class AccountLineError { FORMAT, EMAIL, SECRET, CAPACITY }

data class AccountImportReport(
    val added: Int,
    val duplicates: Int,
    val rejected: List<Pair<Int, AccountLineError>>
)

data class BackupImportReport(val added: Int, val updated: Int, val skipped: Int, val promptsAdded: Int = 0)

private fun looksLikeEmail(field: String): Boolean {
    if (field.any { it.isWhitespace() }) return false
    val at = field.indexOf('@')
    if (at <= 0 || at != field.lastIndexOf('@')) return false
    val domain = field.substring(at + 1)
    return domain.contains('.') && !domain.startsWith(".") && !domain.endsWith(".")
}

/** تحليل سطر تسمية حساب: «الاسم» أو «البريد» أو «الاسم,البريد»
 * (الفواصل: , | ; أو Tab). تسميات فقط — أي حقل ثالث، أو حقل
 * ثانٍ ليس بريداً، يُرفض لأنه قد يكون كلمة مرور أو رمزاً،
 * ونحن لا نستورد أسراراً أبداً. */
fun parseAccountLabelLine(raw: String): Result<Pair<String, String>> {
    val fields = raw.split(',', '|', ';', '\t')
        .map { it.trim() }.filter { it.isNotEmpty() }
    if (fields.isEmpty()) {
        return Result.failure(IllegalArgumentException(AccountLineError.FORMAT.name))
    }
    if (fields.size > 2) {
        return Result.failure(IllegalArgumentException(AccountLineError.SECRET.name))
    }
    if (fields.size == 1) {
        val only = fields[0]
        return if (only.contains('@')) {
            if (looksLikeEmail(only)) {
                Result.success(only.substringBefore('@') to only)
            } else {
                Result.failure(IllegalArgumentException(AccountLineError.EMAIL.name))
            }
        } else {
            Result.success(only to "")
        }
    }
    val first = fields[0]
    val second = fields[1]
    return when {
        looksLikeEmail(second) && !first.contains('@') ->
            Result.success(first to second)
        looksLikeEmail(first) && !second.contains('@') ->
            Result.success(second to first)
        first.contains('@') || second.contains('@') ->
            Result.failure(IllegalArgumentException(AccountLineError.EMAIL.name))
        else ->
            Result.failure(IllegalArgumentException(AccountLineError.SECRET.name))
    }
}

fun accountLineErrorLabel(err: AccountLineError): String = when (err) {
    AccountLineError.FORMAT -> tr("صيغة غير صحيحة — المتوقع: الاسم أو البريد أو الاسم,البريد")
    AccountLineError.EMAIL -> tr("البريد غير صالح")
    AccountLineError.SECRET -> tr("حقل إضافي قد يكون كلمة مرور أو رمزاً — لا نستورد أسراراً، احذفه وأعد المحاولة")
    AccountLineError.CAPACITY -> tr("لا خانة حرة — الحد الأقصى 12 حساباً")
}

/** نتيجة تحليل سطر بروكسي واحد — سبب الرفض رمز يُترجم عند العرض،
 * ولا يُعاد نص السطر نفسه أبداً (قد يحمل كلمة مرور). */
enum class ProxyLineError { FORMAT, HOST, PORT, AUTH }

data class ProxyImportReport(
    val added: Int,
    val duplicates: Int,
    val rejected: List<Pair<Int, ProxyLineError>>
)

/** تحليل سطر واحد: host:port أو host:port:user:pass
 * (كلمة المرور قد تحوي «:» فتُجمع بقية الأجزاء). */
fun parseProxyLine(raw: String): Result<MuseProxy> {
    val line = raw.trim()
    val parts = line.split(":")
    if (parts.size != 2 && parts.size < 4) {
        return Result.failure(IllegalArgumentException(ProxyLineError.FORMAT.name))
    }
    val host = parts[0].trim()
    if (host.isEmpty() || host.any { it.isWhitespace() }) {
        return Result.failure(IllegalArgumentException(ProxyLineError.HOST.name))
    }
    val port = parts[1].trim().toIntOrNull()
    if (port == null || port !in 1..65535) {
        return Result.failure(IllegalArgumentException(ProxyLineError.PORT.name))
    }
    val user = if (parts.size >= 4) parts[2].trim() else ""
    val pass = if (parts.size >= 4) parts.drop(3).joinToString(":") else ""
    if (parts.size >= 4 && user.isEmpty()) {
        return Result.failure(IllegalArgumentException(ProxyLineError.AUTH.name))
    }
    return Result.success(
        MuseProxy(id = UUID.randomUUID().toString(), host = host, port = port, user = user, pass = pass)
    )
}

object MuseAccountStore {
    private const val ACCOUNTS_FILE = "muse_accounts.json"
    private const val PROXIES_FILE = "muse_proxies.json"

    /** سجل فحوص IP من JSON (آخر 10) — قراءة متسامحة. */
    fun parseCheckLog(arr: JSONArray?): List<IpCheckLogEntry> {
        if (arr == null) return emptyList()
        val out = mutableListOf<IpCheckLogEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += IpCheckLogEntry(
                at = o.optLong("at", 0L),
                ip = o.optString("ip", ""),
                country = o.optString("country", ""),
                result = runCatching {
                    IpCheckResult.valueOf(o.optString("result", ""))
                }.getOrDefault(IpCheckResult.NONE)
            )
        }
        return out.takeLast(MuseMonitor.MAX_LOG_ENTRIES)
    }

    fun checkLogJson(log: List<IpCheckLogEntry>): JSONArray {
        val arr = JSONArray()
        log.takeLast(MuseMonitor.MAX_LOG_ENTRIES).forEach { entry ->
            arr.put(JSONObject().apply {
                put("at", entry.at)
                put("ip", entry.ip)
                put("country", entry.country)
                put("result", entry.result.name)
            })
        }
        return arr
    }

    fun tagsJson(tags: List<String>): JSONArray {
        val arr = JSONArray()
        tags.forEach { arr.put(it) }
        return arr
    }

    fun parseTags(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val tag = arr.optString(i, "").trim()
            if (tag.isNotEmpty() && tag !in out) out += tag
        }
        return out.take(8)
    }

    fun profileDir(ctx: Context, slot: Int): File =
        File(ctx.filesDir, "gecko-profile-muse-$slot")

    fun configFile(ctx: Context, slot: Int): File =
        File(ctx.filesDir, "geckoview-config-muse-$slot.yaml")

    private fun clearFlag(ctx: Context, slot: Int): File =
        File(ctx.filesDir, "muse-clear-$slot.flag")

    private fun relayPortFile(ctx: Context, slot: Int): File =
        File(ctx.filesDir, "muse-relay-$slot.json")

    fun writeRelayPort(ctx: Context, slot: Int, port: Int) {
        runCatching {
            relayPortFile(ctx, slot)
                .writeText(JSONObject().apply { put("port", port) }.toString())
        }
    }

    fun readRelayPort(ctx: Context, slot: Int): Int? = runCatching {
        val f = relayPortFile(ctx, slot)
        if (!f.exists()) return null
        JSONObject(f.readText()).optInt("port", 0).takeIf { it > 0 }
    }.getOrNull()

    fun deleteRelayPort(ctx: Context, slot: Int) {
        runCatching { relayPortFile(ctx, slot).delete() }
    }

    /** هل عملية خانة الحساب حيّة الآن؟ (عمليات التطبيق نفسه فقط —
     * getRunningAppProcesses لا يعرض عمليات تطبيقات أخرى حديثاً.) */
    fun isSlotProcessRunning(ctx: Context, slot: Int): Boolean = runCatching {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val suffix = ":muse$slot"
        am.runningAppProcesses?.any { it.processName.endsWith(suffix) } == true
    }.getOrDefault(false)

    /** علم مسح معلّق: يُنفَّذ في نشاط الحساب قبل إنشاء المحرك. */
    fun hasPendingClear(ctx: Context, slot: Int): Boolean = clearFlag(ctx, slot).exists()

    fun consumePendingClear(ctx: Context, slot: Int): Boolean {
        val f = clearFlag(ctx, slot)
        if (!f.exists()) return false
        runCatching { f.delete() }
        return true
    }

    /** مسح بروفايل خانة فعلاً: مجلد البروفايل + YAML + ملف المرحّل. */
    fun wipeProfile(ctx: Context, slot: Int) {
        runCatching { profileDir(ctx, slot).deleteRecursively() }
        runCatching { configFile(ctx, slot).delete() }
        deleteRelayPort(ctx, slot)
    }

    /** مسح جلسة حساب: فوراً إن لم تكن عمليته حيّة، وإلا علم مسح
     * يُنفَّذ عند الفتح التالي قبل إنشاء المحرك (مع قتل العملية
     * الحيّة وإعادة فتحها). يعيد true إن مُسح فوراً. */
    fun clearSession(ctx: Context, slot: Int): Boolean {
        return if (isSlotProcessRunning(ctx, slot)) {
            runCatching { clearFlag(ctx, slot).writeText("1") }
            false
        } else {
            wipeProfile(ctx, slot)
            runCatching { clearFlag(ctx, slot).delete() }
            true
        }
    }

    // ---------- الحسابات ----------

    fun loadAccounts(ctx: Context): MutableList<MuseAccount> {
        val f = File(ctx.filesDir, ACCOUNTS_FILE)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<MuseAccount>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out += MuseAccount(
                    slot = o.optInt("slot", 0),
                    name = o.optString("name", ""),
                    useProxy = o.optBoolean("useProxy", false),
                    proxyId = o.optString("proxyId", ""),
                    inlineHost = o.optString("inlineHost", ""),
                    inlinePort = o.optInt("inlinePort", 0),
                    inlineUser = SecretStore.decrypt(o.optString("inlineUser", "")),
                    inlinePass = SecretStore.decrypt(o.optString("inlinePass", "")),
                    lastOpened = o.optLong("lastOpened", 0L),
                    createdAt = o.optLong("createdAt", 0L),
                    email = o.optString("email", ""),
                    status = runCatching {
                        AccountStatus.valueOf(o.optString("status", ""))
                    }.getOrDefault(AccountStatus.NOT_STARTED),
                    note = o.optString("note", ""),
                    registeredAt = o.optLong("registeredAt", 0L),
                    usagePercent = o.optInt("usagePercent", 0).coerceIn(0, 100),
                    usageWarnThreshold = o.optInt("usageWarnThreshold", 80)
                        .coerceIn(1, 100),
                    usageResetAt = o.optLong("usageResetAt", 0L),
                    usagePeriod = runCatching {
                        UsagePeriod.valueOf(o.optString("usagePeriod", ""))
                    }.getOrDefault(UsagePeriod.ONCE),
                    sessionTodaySeconds = o.optLong("sessionTodaySeconds", 0L),
                    sessionTotalSeconds = o.optLong("sessionTotalSeconds", 0L),
                    sessionDayKey = o.optString("sessionDayKey", ""),
                    baselineIp = o.optString("baselineIp", ""),
                    baselineCountry = o.optString("baselineCountry", ""),
                    baselineAt = o.optLong("baselineAt", 0L),
                    lastCheckAt = o.optLong("lastCheckAt", 0L),
                    lastCheckIp = o.optString("lastCheckIp", ""),
                    lastCheckCountry = o.optString("lastCheckCountry", ""),
                    lastCheckResult = runCatching {
                        IpCheckResult.valueOf(o.optString("lastCheckResult", ""))
                    }.getOrDefault(IpCheckResult.NONE),
                    checkLog = parseCheckLog(o.optJSONArray("checkLog")),
                    bgCheckEnabled = o.optBoolean("bgCheckEnabled", false),
                    tags = parseTags(o.optJSONArray("tags")),
                    avatarEmoji = o.optString("avatarEmoji", ""),
                    avatarColor = o.optString("avatarColor", "0B7285"),
                    platform = o.optString("platform", "muse"),
                    startUrl = o.optString("startUrl", "")
                )
            }
            out.filter { it.slot in 1..MAX_MUSE_ACCOUNTS }
                .sortedBy { it.slot }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    fun saveAccounts(ctx: Context, accounts: List<MuseAccount>) {
        runCatching {
            val arr = JSONArray()
            accounts.forEach { a ->
                arr.put(JSONObject().apply {
                    put("slot", a.slot)
                    put("name", a.name)
                    put("useProxy", a.useProxy)
                    put("proxyId", a.proxyId)
                    put("inlineHost", a.inlineHost)
                    put("inlinePort", a.inlinePort)
                    put("inlineUser", SecretStore.encrypt(a.inlineUser))
                    put("inlinePass", SecretStore.encrypt(a.inlinePass))
                    put("lastOpened", a.lastOpened)
                    put("createdAt", a.createdAt)
                    put("email", a.email)
                    put("status", a.status.name)
                    put("note", a.note)
                    put("registeredAt", a.registeredAt)
                    put("usagePercent", a.usagePercent)
                    put("usageWarnThreshold", a.usageWarnThreshold)
                    put("usageResetAt", a.usageResetAt)
                    put("usagePeriod", a.usagePeriod.name)
                    put("sessionTodaySeconds", a.sessionTodaySeconds)
                    put("sessionTotalSeconds", a.sessionTotalSeconds)
                    put("sessionDayKey", a.sessionDayKey)
                    put("baselineIp", a.baselineIp)
                    put("baselineCountry", a.baselineCountry)
                    put("baselineAt", a.baselineAt)
                    put("lastCheckAt", a.lastCheckAt)
                    put("lastCheckIp", a.lastCheckIp)
                    put("lastCheckCountry", a.lastCheckCountry)
                    put("lastCheckResult", a.lastCheckResult.name)
                    put("checkLog", checkLogJson(a.checkLog))
                    put("bgCheckEnabled", a.bgCheckEnabled)
                    put("tags", tagsJson(a.tags))
                    put("avatarEmoji", a.avatarEmoji)
                    put("avatarColor", a.avatarColor)
                    put("platform", a.platform)
                    put("startUrl", a.startUrl)
                })
            }
            File(ctx.filesDir, ACCOUNTS_FILE).writeText(arr.toString())
        }
    }

    fun findAccount(ctx: Context, slot: Int): MuseAccount? =
        loadAccounts(ctx).firstOrNull { it.slot == slot }

    fun nextFreeSlot(ctx: Context): Int? {
        val used = loadAccounts(ctx).map { it.slot }.toSet()
        return (1..MAX_MUSE_ACCOUNTS).firstOrNull { it !in used }
    }

    fun upsertAccount(ctx: Context, account: MuseAccount) {
        val all = loadAccounts(ctx)
        val idx = all.indexOfFirst { it.slot == account.slot }
        if (idx >= 0) all[idx] = account else all += account
        saveAccounts(ctx, all)
    }

    /** حذف حساب: يزيل سجله ويمسح بروفايله (فوراً أو بعلم مسح
     * إن كانت عمليته حيّة — الخانة لا تُعاد لاستخدام نظيف إلا
     * بعد تنفيذ المسح عند أول فتح للحساب الجديد فيها). */
    fun deleteAccount(ctx: Context, slot: Int) {
        saveAccounts(ctx, loadAccounts(ctx).filter { it.slot != slot })
        clearSession(ctx, slot)
    }

    fun touchOpened(ctx: Context, slot: Int) {
        val acc = findAccount(ctx, slot) ?: return
        acc.lastOpened = System.currentTimeMillis()
        upsertAccount(ctx, acc)
    }

    /** استيراد تسميات حسابات دفعة واحدة (v2.0): سطر لكل حساب،
     * يتجاهل الفارغ والتعليقات (#)، يتخطى المكرر (الاسم أو
     * البريد)، يرفض المعطوب أو الحامل لسرّ مع رقمه وسببه،
     * ويملأ الخانات الحرة فقط — ما زاد عن السعة يُرفض بسبب
     * واضح ولا يُسقَط بصمت. المستورد يبدأ «لم يبدأ» وبلا بروكسي. */
    fun importAccountLabels(ctx: Context, text: String): AccountImportReport {
        val accounts = loadAccounts(ctx)
        val names = accounts.map { it.name.trim().lowercase() }.toMutableSet()
        val emails = accounts.map { it.email.trim().lowercase() }
            .filter { it.isNotEmpty() }.toMutableSet()
        val usedSlots = accounts.map { it.slot }.toMutableSet()
        var added = 0
        var duplicates = 0
        val rejected = mutableListOf<Pair<Int, AccountLineError>>()
        text.lines().take(500).forEachIndexed { idx, raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val parsed = parseAccountLabelLine(line)
            val pair = parsed.getOrNull()
            if (pair == null) {
                val errName = parsed.exceptionOrNull()?.message
                    ?: AccountLineError.FORMAT.name
                val err = runCatching { AccountLineError.valueOf(errName) }
                    .getOrDefault(AccountLineError.FORMAT)
                rejected += (idx + 1) to err
                return@forEachIndexed
            }
            val (name, email) = pair
            if (name.trim().lowercase() in names ||
                (email.isNotEmpty() && email.lowercase() in emails)
            ) {
                duplicates++
                return@forEachIndexed
            }
            val slot = (1..MAX_MUSE_ACCOUNTS).firstOrNull { it !in usedSlots }
            if (slot == null) {
                rejected += (idx + 1) to AccountLineError.CAPACITY
                return@forEachIndexed
            }
            usedSlots += slot
            names += name.trim().lowercase()
            if (email.isNotEmpty()) emails += email.lowercase()
            accounts += MuseAccount(
                slot = slot,
                name = name,
                useProxy = false,
                proxyId = "",
                inlineHost = "",
                inlinePort = 0,
                inlineUser = "",
                inlinePass = "",
                lastOpened = 0L,
                createdAt = System.currentTimeMillis(),
                email = email,
                status = AccountStatus.NOT_STARTED,
                note = "",
                registeredAt = 0L
            )
            added++
        }
        if (added > 0) saveAccounts(ctx, accounts)
        return AccountImportReport(added, duplicates, rejected)
    }

    /** نسخة المدير الاحتياطية (v2.0): تسميات وحالات وملاحظات
     * وتواريخ تسجيل فقط — لا جلسات ولا بيانات بروكسي ولا أي
     * سرّ من أي نوع يخرج في هذا الملف. */
    fun exportManagerBackup(ctx: Context): String {
        val arr = JSONArray()
        loadAccounts(ctx).forEach { a ->
            arr.put(JSONObject().apply {
                put("name", a.name)
                put("email", a.email)
                put("status", a.status.name)
                put("note", a.note)
                put("registeredAt", a.registeredAt)
                // v2.1: عدّاد الاستعمال اليدوي وأساس IP وسجل
                // الفحوص — بيانات تنظيم محلية، لا أسرار فيها.
                put("usagePercent", a.usagePercent)
                put("usageWarnThreshold", a.usageWarnThreshold)
                put("usageResetAt", a.usageResetAt)
                put("usagePeriod", a.usagePeriod.name)
                put("sessionTodaySeconds", a.sessionTodaySeconds)
                put("sessionTotalSeconds", a.sessionTotalSeconds)
                put("sessionDayKey", a.sessionDayKey)
                put("baselineIp", a.baselineIp)
                put("baselineCountry", a.baselineCountry)
                put("baselineAt", a.baselineAt)
                put("lastCheckAt", a.lastCheckAt)
                put("lastCheckIp", a.lastCheckIp)
                put("lastCheckCountry", a.lastCheckCountry)
                put("lastCheckResult", a.lastCheckResult.name)
                put("checkLog", checkLogJson(a.checkLog))
                put("bgCheckEnabled", a.bgCheckEnabled)
                // v2.3: وسوم وأفاتار ومنصة — تنظيم محلي فقط.
                put("tags", tagsJson(a.tags))
                put("avatarEmoji", a.avatarEmoji)
                put("avatarColor", a.avatarColor)
                put("platform", a.platform)
                put("startUrl", a.startUrl)
            })
        }
        return JSONObject().apply {
            put("app", "ocean-agents")
            put("kind", "muse-accounts-backup")
            put("version", 3)
            put("exportedAt", System.currentTimeMillis())
            put("accounts", arr)
            // v2.3: قوالب البرومبتات الخاصة تدخل النسخة أيضاً.
            put("prompts", PromptStore.promptsJson(ctx))
        }.toString(2)
    }

    /** استيراد نسخة المدير: دمج — المطابق بالبريد أو الاسم
     * تُحدَّث حالته وملاحظته وتاريخه، والجديد يملأ خانة حرة،
     * وما زاد عن السعة أو عطُب يُتخطى ويُعدّ. ملف بصيغة أخرى
     * يُرفض كله برسالة صادقة (null). */
    fun importManagerBackup(ctx: Context, text: String): BackupImportReport? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (root.optString("kind") != "muse-accounts-backup") return null
        val arr = root.optJSONArray("accounts") ?: return null
        val accounts = loadAccounts(ctx)
        val usedSlots = accounts.map { it.slot }.toMutableSet()
        var added = 0
        var updated = 0
        var skipped = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            val name = o?.optString("name", "")?.trim() ?: ""
            if (o == null || name.isEmpty()) {
                skipped++
                continue
            }
            val email = o.optString("email", "").trim()
            val status = runCatching {
                AccountStatus.valueOf(o.optString("status", ""))
            }.getOrDefault(AccountStatus.NOT_STARTED)
            val note = o.optString("note", "")
            val registeredAt = o.optLong("registeredAt", 0L)
            // v2.1: حقول الاستعمال والفحص (غيابها في نسخة v1
            // يعني القيم الافتراضية — الاستيراد يبقى متوافقاً).
            fun applyMonitorFields(target: MuseAccount) {
                target.usagePercent = o.optInt("usagePercent", 0).coerceIn(0, 100)
                target.usageWarnThreshold = o.optInt("usageWarnThreshold", 80)
                    .coerceIn(1, 100)
                target.usageResetAt = o.optLong("usageResetAt", 0L)
                target.usagePeriod = runCatching {
                    UsagePeriod.valueOf(o.optString("usagePeriod", ""))
                }.getOrDefault(UsagePeriod.ONCE)
                target.sessionTodaySeconds = o.optLong("sessionTodaySeconds", 0L)
                target.sessionTotalSeconds = o.optLong("sessionTotalSeconds", 0L)
                target.sessionDayKey = o.optString("sessionDayKey", "")
                target.baselineIp = o.optString("baselineIp", "")
                target.baselineCountry = o.optString("baselineCountry", "")
                target.baselineAt = o.optLong("baselineAt", 0L)
                target.lastCheckAt = o.optLong("lastCheckAt", 0L)
                target.lastCheckIp = o.optString("lastCheckIp", "")
                target.lastCheckCountry = o.optString("lastCheckCountry", "")
                target.lastCheckResult = runCatching {
                    IpCheckResult.valueOf(o.optString("lastCheckResult", ""))
                }.getOrDefault(IpCheckResult.NONE)
                target.checkLog = parseCheckLog(o.optJSONArray("checkLog"))
                target.bgCheckEnabled = o.optBoolean("bgCheckEnabled", false)
                // v2.3: غيابها في نسخ v1/v2 يعني الافتراضي.
                target.tags = parseTags(o.optJSONArray("tags"))
                target.avatarEmoji = o.optString("avatarEmoji", "")
                target.avatarColor = o.optString("avatarColor", "0B7285")
                target.platform = o.optString("platform", "muse")
                target.startUrl = o.optString("startUrl", "")
            }
            val existing = accounts.firstOrNull {
                (email.isNotEmpty() && it.email.equals(email, ignoreCase = true)) ||
                    it.name.equals(name, ignoreCase = true)
            }
            if (existing != null) {
                existing.status = status
                existing.note = note
                existing.registeredAt = registeredAt
                applyMonitorFields(existing)
                if (existing.email.isEmpty() && email.isNotEmpty()) {
                    existing.email = email
                }
                updated++
            } else {
                val slot = (1..MAX_MUSE_ACCOUNTS).firstOrNull { it !in usedSlots }
                if (slot == null) {
                    skipped++
                    continue
                }
                usedSlots += slot
                val created = MuseAccount(
                    slot = slot,
                    name = name,
                    useProxy = false,
                    proxyId = "",
                    inlineHost = "",
                    inlinePort = 0,
                    inlineUser = "",
                    inlinePass = "",
                    lastOpened = 0L,
                    createdAt = System.currentTimeMillis(),
                    email = email,
                    status = status,
                    note = note,
                    registeredAt = registeredAt
                )
                applyMonitorFields(created)
                accounts += created
                added++
            }
        }
        if (added > 0 || updated > 0) saveAccounts(ctx, accounts)
        val promptsAdded = PromptStore.importPrompts(
            ctx, root.optJSONArray("prompts")
        )
        return BackupImportReport(added, updated, skipped, promptsAdded)
    }

    // ---------- البروكسيات المستوردة ----------

    fun loadProxies(ctx: Context): MutableList<MuseProxy> {
        val f = File(ctx.filesDir, PROXIES_FILE)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<MuseProxy>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out += MuseProxy(
                    id = o.optString("id", ""),
                    host = o.optString("host", ""),
                    port = o.optInt("port", 0),
                    user = SecretStore.decrypt(o.optString("user", "")),
                    pass = SecretStore.decrypt(o.optString("pass", "")),
                    lastCheckIp = o.optString("lastCheckIp", ""),
                    lastCheckAt = o.optLong("lastCheckAt", 0L)
                )
            }
            out.filter { it.id.isNotEmpty() && it.host.isNotEmpty() && it.port > 0 }
                .toMutableList()
        }.getOrDefault(mutableListOf())
    }

    fun saveProxies(ctx: Context, proxies: List<MuseProxy>) {
        runCatching {
            val arr = JSONArray()
            proxies.forEach { p ->
                arr.put(JSONObject().apply {
                    put("id", p.id)
                    put("host", p.host)
                    put("port", p.port)
                    put("user", SecretStore.encrypt(p.user))
                    put("pass", SecretStore.encrypt(p.pass))
                    put("lastCheckIp", p.lastCheckIp)
                    put("lastCheckAt", p.lastCheckAt)
                })
            }
            File(ctx.filesDir, PROXIES_FILE).writeText(arr.toString())
        }
    }

    /** استيراد متسامح: يتجاهل الفارغ والتعليقات (#)، يرفض
     * الأسطر المعطوبة مع رقمها وسببها، ويتخطى المكرر
     * (host:port:user نفسه) دون إعادته. */
    fun importProxies(ctx: Context, text: String): ProxyImportReport {
        val existing = loadProxies(ctx)
        val keys = existing.map { "${it.host}:${it.port}:${it.user}" }.toMutableSet()
        var added = 0
        var duplicates = 0
        val rejected = mutableListOf<Pair<Int, ProxyLineError>>()
        text.lines().take(500).forEachIndexed { idx, raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val parsed = parseProxyLine(line)
            val proxy = parsed.getOrNull()
            if (proxy == null) {
                val errName = parsed.exceptionOrNull()?.message ?: ProxyLineError.FORMAT.name
                val err = runCatching { ProxyLineError.valueOf(errName) }
                    .getOrDefault(ProxyLineError.FORMAT)
                rejected += (idx + 1) to err
                return@forEachIndexed
            }
            val key = "${proxy.host}:${proxy.port}:${proxy.user}"
            if (key in keys) {
                duplicates++
            } else {
                keys += key
                existing += proxy
                added++
            }
        }
        if (added > 0) saveProxies(ctx, existing)
        return ProxyImportReport(added, duplicates, rejected)
    }

    /** البروكسي الفعلي لحساب (مستورد مرجعي أو يدوي داخلي)،
     * أو null إن كان الحساب مباشراً أو مرجعه محذوفاً. */
    fun resolvedProxy(ctx: Context, account: MuseAccount): MuseProxy? {
        if (!account.useProxy) return null
        if (account.proxyId.isNotEmpty()) {
            return loadProxies(ctx).firstOrNull { it.id == account.proxyId }
        }
        if (account.inlineHost.isBlank() || account.inlinePort !in 1..65535) return null
        return MuseProxy(
            id = "inline-${account.slot}",
            host = account.inlineHost,
            port = account.inlinePort,
            user = account.inlineUser,
            pass = account.inlinePass
        )
    }

    /** كم حساباً يستخدم هذا البروكسي المستورد الآن؟ */
    fun proxyUseCount(ctx: Context, proxyId: String): Int =
        loadAccounts(ctx).count { it.useProxy && it.proxyId == proxyId }

    /** أول بروكسي مستورد غير مستخدم من أي حساب (عدا خانة
     * مستثناة عند التعديل) — للتعيين التلقائي. */
    fun nextUnusedProxy(ctx: Context, exceptSlot: Int = -1): MuseProxy? {
        val usedIds = loadAccounts(ctx)
            .filter { it.slot != exceptSlot && it.useProxy }
            .map { it.proxyId }.toSet()
        return loadProxies(ctx).firstOrNull { it.id !in usedIds }
    }
}

/** فتح حساب Muse في عمليته المعزولة (أو التبديل إليه إن كان
 * مفتوحاً — CLEAR_TOP يمنع نسختين حيّتين من الخانة نفسها). */
fun openMuseAccount(ctx: Context, slot: Int) {
    MuseAccountStore.touchOpened(ctx, slot)
    val cls = when (slot) {
        1 -> Muse1Activity::class.java
        2 -> Muse2Activity::class.java
        3 -> Muse3Activity::class.java
        4 -> Muse4Activity::class.java
        5 -> Muse5Activity::class.java
        6 -> Muse6Activity::class.java
        7 -> Muse7Activity::class.java
        8 -> Muse8Activity::class.java
        9 -> Muse9Activity::class.java
        10 -> Muse10Activity::class.java
        11 -> Muse11Activity::class.java
        else -> Muse12Activity::class.java
    }
    ctx.startActivity(
        Intent(ctx, cls)
            .putExtra("muse_slot", slot)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
    )
}

fun museProxyStatusLabel(ctx: Context, account: MuseAccount): String {
    if (!account.useProxy) return tr("مباشر — بلا بروكسي")
    val p = MuseAccountStore.resolvedProxy(ctx, account)
    return if (p != null) trf("بروكسي %s", p.label())
    else tr("بروكسي مفقود — عدّل الحساب")
}

fun museLastOpenedLabel(account: MuseAccount): String {
    if (account.lastOpened <= 0L) return tr("لم يُفتح بعد")
    val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
    return trf("آخر فتح: %s", fmt.format(Date(account.lastOpened)))
}

fun museRegisteredLabel(account: MuseAccount): String {
    if (account.registeredAt <= 0L) return tr("تاريخ التسجيل: غير محدد")
    val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
    return trf("سُجّل: %s", fmt.format(Date(account.registeredAt)))
}

/** شارة حالة ملوّنة — الضغط عليها يفتح منتقي الحالة إن مُرّر
 * onClick (في المدير)، وبلا ضغط في درج الجلسة. */
@Composable
fun AccountStatusChip(status: AccountStatus, onClick: (() -> Unit)? = null) {
    val base = Modifier
        .clip(RoundedCornerShape(50))
        .background(accountStatusColor(status))
    Box(
        (if (onClick != null) base.clickable { onClick() } else base)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            accountStatusLabel(status),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White
        )
    }
}

fun proxyLineErrorLabel(err: ProxyLineError): String = when (err) {
    ProxyLineError.FORMAT -> tr("صيغة غير صحيحة — المتوقع host:port أو host:port:user:pass")
    ProxyLineError.HOST -> tr("المضيف فارغ أو فيه مسافات")
    ProxyLineError.PORT -> tr("المنفذ غير صالح (1–65535)")
    ProxyLineError.AUTH -> tr("اسم المستخدم فارغ مع وجود كلمة مرور")
}

/** شاشة «حسابات Muse» في المدير: قائمة الحسابات المعزولة +
 * بطاقتا الدليل والاستيراد أعلى القائمة + زر إضافة كبير مثبت
 * أسفل الشاشة. الضغطة تفتح جلسة الحساب، والضغطة المطولة
 * تفتح إجراءاته (إعادة تسمية/تعديل/مسح جلسة/حذف). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MuseAccountsScreen(ctx: Context, onBack: () -> Unit, autoCreate: Boolean = false) {
    var accounts by remember { mutableStateOf(MuseAccountStore.loadAccounts(ctx)) }
    var proxies by remember { mutableStateOf(MuseAccountStore.loadProxies(ctx)) }
    var notice by remember { mutableStateOf("") }
    var showForm by remember { mutableStateOf(autoCreate) }
    var editing by remember { mutableStateOf<MuseAccount?>(null) }
    var actionsFor by remember { mutableStateOf<MuseAccount?>(null) }
    var renameFor by remember { mutableStateOf<MuseAccount?>(null) }
    var deleteFor by remember { mutableStateOf<MuseAccount?>(null) }
    var clearFor by remember { mutableStateOf<MuseAccount?>(null) }
    var showGuide by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importReport by remember { mutableStateOf<ProxyImportReport?>(null) }
    var checkingId by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<AccountStatus?>(null) }
    var statusFor by remember { mutableStateOf<MuseAccount?>(null) }
    var showLabelImport by remember { mutableStateOf(false) }
    var labelText by remember { mutableStateOf("") }
    var labelReport by remember { mutableStateOf<AccountImportReport?>(null) }
    var showBackup by remember { mutableStateOf(false) }
    var backupReport by remember { mutableStateOf<BackupImportReport?>(null) }
    var nowTick by remember { mutableStateOf(System.currentTimeMillis()) }
    // v2.3: فلترة وسوم + مكتبة برومبتات + ثيمات + تحديث آمن.
    var tagFilter by remember { mutableStateOf<String?>(null) }
    var showPrompts by remember { mutableStateOf(false) }
    var showThemes by remember { mutableStateOf(false) }
    var showUpdate by remember { mutableStateOf(false) }
    var updateNotice by remember {
        mutableStateOf<OceanUpdate.Latest?>(null)
    }
    val scope = rememberCoroutineScope()

    fun refresh() {
        accounts = MuseAccountStore.loadAccounts(ctx)
        proxies = MuseAccountStore.loadProxies(ctx)
    }

    // تحديث عدّادات 48 ساعة كل دقيقة أثناء فتح الشاشة (بصري فقط).
    // v2.1: تجدد الاستعمال المستحق يُطبَّق عند فتح المدير،
    // وجدولة الفحص الخلفي تُزامَن مع مفاتيح الحسابات.
    LaunchedEffect(Unit) {
        MuseMonitor.applyDueResets(ctx)
        MuseMonitor.scheduleBackground(ctx)
        refresh()
        // v2.3: فحص تحديث تلقائي مقتصد — مرة باليوم كحد
        // أقصى، صامت إلا إن وُجد إصدار أحدث فعلاً.
        if (OceanUpdate.autoCheckDue(ctx)) {
            OceanUpdate.markAutoChecked(ctx)
            val result = withContext(Dispatchers.IO) { OceanUpdate.check() }
            if (result is OceanUpdate.Result.Newer) {
                updateNotice = result.latest
            }
        }
        while (true) {
            delay(60_000L)
            nowTick = System.currentTimeMillis()
            MuseMonitor.applyDueResets(ctx)
            refresh()
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()
                    ?.use { it.readText().take(200_000) } ?: ""
            }.getOrDefault("")
            if (text.isBlank()) {
                notice = tr("تعذّرت قراءة الملف أو كان فارغاً.")
            } else {
                importText = text
                importReport = MuseAccountStore.importProxies(ctx, text)
                refresh()
            }
            showImport = true
        }
    }

    val labelFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()
                    ?.use { it.readText().take(200_000) } ?: ""
            }.getOrDefault("")
            if (text.isBlank()) {
                notice = tr("تعذّرت قراءة الملف أو كان فارغاً.")
            } else {
                labelText = text
                labelReport = MuseAccountStore.importAccountLabels(ctx, text)
                refresh()
            }
            showLabelImport = true
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val ok = runCatching {
                ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(MuseAccountStore.exportManagerBackup(ctx))
                } != null
            }.getOrDefault(false)
            notice = if (ok) {
                tr("حُفظت نسخة المدير الاحتياطية — تسميات وحالات وملاحظات وتواريخ فقط، بلا جلسات ولا أسرار.")
            } else {
                tr("تعذّر حفظ ملف النسخة الاحتياطية.")
            }
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()
                    ?.use { it.readText().take(500_000) } ?: ""
            }.getOrDefault("")
            val report = if (text.isBlank()) null
            else MuseAccountStore.importManagerBackup(ctx, text)
            if (report == null) {
                notice = tr("هذا الملف ليس نسخة مدير احتياطية صالحة — لم يتغير شيء.")
            } else {
                backupReport = report
                refresh()
            }
            showBackup = true
        }
    }

    val usedProxyIds = accounts.filter { it.useProxy }.map { it.proxyId }.toSet()
    val freeProxies = proxies.count { it.id !in usedProxyIds }
    val query = searchQuery.trim().lowercase()
    val allTags = accounts.flatMap { it.tags }.distinct()
    val visibleAccounts = accounts.filter { account ->
        (statusFilter == null || account.status == statusFilter) &&
            (tagFilter == null || tagFilter in account.tags) &&
            (query.isEmpty() ||
                account.name.lowercase().contains(query) ||
                account.email.lowercase().contains(query) ||
                account.note.lowercase().contains(query) ||
                account.tags.any { it.lowercase().contains(query) } ||
                platformLabel(account).lowercase().contains(query))
    }

    // v2.3: مكتبة البرومبتات شاشة كاملة فوق المدير —
    // الرجوع منها للمدير، لا خروج من التطبيق.
    if (showPrompts) {
        PromptLibraryScreen(ctx = ctx, onBack = { showPrompts = false })
        return
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OceanHeroHeader(
            title = "Ocean Agents",
            subtitle = tr("محيط الوكلاء — حسابات Muse"),
            tagline = tr("جلسة وبروكسي معزولان لكل حساب، ومراقبة استعمال وتسرب IP"),
            compact = true
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = tr("رجوع"))
            }
            Column(Modifier.weight(1f)) {
                Text(tr("حسابات Muse"), style = MaterialTheme.typography.headlineSmall)
                Text(
                    tr("قائمة الحسابات — جلسة وبروكسي معزولان لكل حساب"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                trf("%s/%s", accounts.size.toString(), MAX_MUSE_ACCOUNTS.toString()),
                style = MaterialTheme.typography.titleMedium
            )
        }
        if (notice.isNotEmpty()) {
            Text(notice, style = MaterialTheme.typography.bodyMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(
                Modifier.weight(1f).combinedClickable(onClick = { showGuide = true })
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.MenuBook, contentDescription = null)
                    Text(tr("دليل الاستخدام"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("إضافة حساب وربط بروكسي وحدود العزل بصراحة"),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Card(
                Modifier.weight(1f).combinedClickable(onClick = { showImport = true })
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null)
                    Text(tr("استيراد بروكسيات (TXT)"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("دفعة واحدة بصيغة host:port:user:pass"),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        Text(
            trf(
                "البروكسيات المستوردة: الكل %s • المستخدم %s • الحر %s",
                proxies.size.toString(),
                (proxies.size - freeProxies).toString(),
                freeProxies.toString()
            ),
            style = MaterialTheme.typography.bodySmall
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(
                Modifier.weight(1f).combinedClickable(onClick = { showLabelImport = true })
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.AccountCircle, contentDescription = null)
                    Text(tr("استيراد حسابات (TXT)"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("تسميات دفعة واحدة: الاسم أو البريد — بلا كلمات مرور"),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Card(
                Modifier.weight(1f).combinedClickable(onClick = { showBackup = true })
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Shield, contentDescription = null)
                    Text(tr("نسخة المدير الاحتياطية"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("تصدير واستيراد الحالات والملاحظات والتواريخ"),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(
                Modifier.weight(1f).combinedClickable(onClick = { showPrompts = true })
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.MenuBook, contentDescription = null)
                    Text(tr("مكتبة البرومبتات العربية"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("قوالب عناوين وريلات ودراسة — نسخ أو اسأل من خانة"),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Card(
                Modifier.weight(1f).combinedClickable(onClick = { showThemes = true })
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Shield, contentDescription = null)
                    Text(tr("ثيمات Ocean"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("خمس لوحات ألوان فاتحة وداكنة للتطبيق كله"),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                trf("الإصدار %s", OCEAN_VERSION),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = { showUpdate = true }) {
                Text(tr("فحص التحديثات"))
            }
        }
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            label = { Text(tr("بحث بالاسم أو البريد أو الملاحظة أو الوسم")) },
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = statusFilter == null,
                onClick = { statusFilter = null },
                label = { Text(trf("الكل (%s)", accounts.size.toString())) }
            )
            AccountStatus.entries.forEach { status ->
                FilterChip(
                    selected = statusFilter == status,
                    onClick = {
                        statusFilter = if (statusFilter == status) null else status
                    },
                    label = {
                        Text(
                            trf(
                                "%s (%s)",
                                accountStatusLabel(status),
                                accounts.count { it.status == status }.toString()
                            )
                        )
                    }
                )
            }
        }
        if (allTags.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = tagFilter == null,
                    onClick = { tagFilter = null },
                    label = { Text(tr("كل الوسوم")) }
                )
                allTags.forEach { tag ->
                    FilterChip(
                        selected = tagFilter == tag,
                        onClick = {
                            tagFilter = if (tagFilter == tag) null else tag
                        },
                        label = {
                            Text(
                                trf(
                                    "%s (%s)",
                                    tr(tag),
                                    accounts.count { tag in it.tags }.toString()
                                )
                            )
                        }
                    )
                }
            }
        }
        if (accounts.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    tr("لا حسابات بعد — اضغط «+ إضافة حساب» بالأسفل، سمِّ الحساب، ثم افتحه وسجّل دخولك يدوياً مرة واحدة وتبقى جلسته محفوظة في بروفايله المعزول."),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        } else if (visibleAccounts.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    tr("لا حساب يطابق البحث أو مرشح الحالة — غيّر كلمة البحث أو اختر «الكل»."),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(visibleAccounts, key = { it.slot }) { account ->
                    GlassCard(
                        Modifier.fillMaxWidth().combinedClickable(
                            onClick = { openMuseAccount(ctx, account.slot) },
                            onLongClick = { actionsFor = account }
                        )
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AccountAvatar(account, 44)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        account.name,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        platformLabel(account),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                    )
                                }
                                AccountStatusChip(account.status) { statusFor = account }
                            }
                            AccountTagChips(account.tags)
                            if (account.email.isNotEmpty()) {
                                Text(
                                    account.email,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Text(
                                museProxyStatusLabel(ctx, account),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            // v2.1: عدّاد استعمال يدوي + أزرار سريعة.
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    trf(
                                        "الاستعمال اليدوي: %s٪",
                                        account.usagePercent.toString()
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MuseMonitor.usageColor(account),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(onClick = {
                                    account.usagePercent =
                                        (account.usagePercent + 1).coerceAtMost(100)
                                    MuseAccountStore.upsertAccount(ctx, account)
                                    refresh()
                                }) { Text(tr("+1٪")) }
                                OutlinedButton(onClick = {
                                    account.usagePercent =
                                        (account.usagePercent + 5).coerceAtMost(100)
                                    MuseAccountStore.upsertAccount(ctx, account)
                                    refresh()
                                }) { Text(tr("+5٪")) }
                                OutlinedButton(onClick = {
                                    account.usagePercent = 0
                                    MuseAccountStore.upsertAccount(ctx, account)
                                    refresh()
                                }) { Text(tr("تصفير")) }
                            }
                            LinearProgressIndicator(
                                progress = { account.usagePercent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                                color = MuseMonitor.usageColor(account)
                            )
                            MuseMonitor.usageWarningText(account)?.let { warning ->
                                Text(
                                    warning,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MuseMonitor.usageColor(account)
                                )
                            }
                            Text(
                                trf(
                                    "زمن الجلسة على هذا الجهاز — اليوم: %s • الكلي: %s",
                                    MuseMonitor.formatDuration(
                                        MuseMonitor.sessionTodaySeconds(account)
                                    ),
                                    MuseMonitor.formatDuration(
                                        account.sessionTotalSeconds
                                    )
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                MuseMonitor.lastCheckLabel(account),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (account.useProxy) {
                                    ipCheckResultColor(account.lastCheckResult)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            redemptionCountdown(account, nowTick)?.let { countdown ->
                                Text(
                                    countdown.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = countdownColor(countdown.level)
                                )
                            }
                            if (account.note.isNotBlank()) {
                                Text(
                                    account.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                museLastOpenedLabel(account) + " • " +
                                    tr("اضغط للفتح، واضغط مطولاً للإجراءات"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        Button(
            onClick = { editing = null; showForm = true },
            modifier = Modifier.fillMaxWidth().height(56.dp)
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text(tr("إضافة حساب"), style = MaterialTheme.typography.titleMedium)
        }
    }

    if (showForm) {
        MuseAccountFormDialog(
            ctx = ctx,
            existing = editing,
            proxies = proxies,
            onDismiss = { showForm = false },
            onSaved = { msg ->
                showForm = false
                notice = msg
                refresh()
            }
        )
    }
    actionsFor?.let { account ->
        AlertDialog(
            onDismissRequest = { actionsFor = null },
            title = { Text(account.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { statusFor = account; actionsFor = null }) {
                        Text(tr("تغيير الحالة"))
                    }
                    TextButton(onClick = { renameFor = account; actionsFor = null }) {
                        Text(tr("إعادة تسمية"))
                    }
                    TextButton(onClick = { editing = account; showForm = true; actionsFor = null }) {
                        Text(tr("تعديل الحساب والبروكسي"))
                    }
                    if (account.useProxy) {
                        TextButton(onClick = {
                            actionsFor = null
                            notice = tr("جارٍ فحص تسرب IP…")
                            scope.launch(Dispatchers.IO) {
                                val outcome = MuseMonitor.runCheck(ctx, account.slot)
                                withContext(Dispatchers.Main) {
                                    notice = when (outcome?.result) {
                                        IpCheckResult.OK -> trf(
                                            "فحص IP سليم — الخروج %s",
                                            outcome.ip
                                        )
                                        IpCheckResult.CHANGED -> trf(
                                            "تغيّر IP الخروج — الآن %s، افتح تعديل الحساب لاعتماد الأساس الجديد إن كان متوقعاً.",
                                            outcome.ip
                                        )
                                        IpCheckResult.LEAK ->
                                            tr("تسرب محتمل: IP الخروج يطابق اتصالك المباشر — لا تستخدم الحساب قبل تغيير البروكسي.")
                                        else ->
                                            tr("فشل فحص IP — البروكسي لم يُعد IP خروج.")
                                    }
                                    refresh()
                                }
                            }
                        }) {
                            Text(tr("فحص تسرب IP الآن"))
                        }
                    }
                    TextButton(onClick = { clearFor = account; actionsFor = null }) {
                        Text(tr("مسح الجلسة (كوكيز وتخزين) دون حذف الحساب"))
                    }
                    TextButton(onClick = { deleteFor = account; actionsFor = null }) {
                        Text(tr("حذف الحساب وبروفايله"))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionsFor = null }) { Text(tr("إغلاق")) }
            }
        )
    }
    renameFor?.let { account ->
        var newName by remember(account.slot) { mutableStateOf(account.name) }
        AlertDialog(
            onDismissRequest = { renameFor = null },
            title = { Text(tr("إعادة تسمية الحساب")) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text(tr("اسم الحساب")) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            account.name = newName.trim()
                            MuseAccountStore.upsertAccount(ctx, account)
                            notice = tr("تمت إعادة التسمية.")
                            refresh()
                        }
                        renameFor = null
                    }
                ) { Text(tr("حفظ")) }
            },
            dismissButton = {
                OutlinedButton(onClick = { renameFor = null }) { Text(tr("إلغاء")) }
            }
        )
    }
    clearFor?.let { account ->
        AlertDialog(
            onDismissRequest = { clearFor = null },
            title = { Text(trf("مسح جلسة «%s»؟", account.name)) },
            text = {
                Text(
                    tr("يُمسح بروفايل هذا الحساب فعلاً (الكوكيز والتخزين وتسجيل الدخول) ويبقى الحساب وبروكسيه في القائمة. إن كانت جلسة الحساب مفتوحة الآن يُنفَّذ المسح عند فتحه التالي قبل إنشاء المحرك.")
                )
            },
            confirmButton = {
                Button(onClick = {
                    val immediate = MuseAccountStore.clearSession(ctx, account.slot)
                    notice = if (immediate) tr("مُسحت الجلسة الآن — افتح الحساب وسجّل دخولك من جديد.")
                    else tr("الحساب مفتوح الآن — سيُمسح بروفايله عند فتحه التالي قبل إنشاء المحرك.")
                    clearFor = null
                }) { Text(tr("مسح الجلسة")) }
            },
            dismissButton = {
                OutlinedButton(onClick = { clearFor = null }) { Text(tr("إلغاء")) }
            }
        )
    }
    deleteFor?.let { account ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text(trf("حذف حساب «%s»؟", account.name)) },
            text = {
                Text(
                    tr("يُحذف الحساب من القائمة ويُمسح بروفايله المعزول نهائياً (جلسته وكوكيزه). لا يمكن التراجع.")
                )
            },
            confirmButton = {
                Button(onClick = {
                    MuseAccountStore.deleteAccount(ctx, account.slot)
                    notice = tr("حُذف الحساب وبروفايله.")
                    deleteFor = null
                    refresh()
                }) { Text(tr("حذف")) }
            },
            dismissButton = {
                OutlinedButton(onClick = { deleteFor = null }) { Text(tr("إلغاء")) }
            }
        )
    }
    if (showGuide) {
        MuseGuideDialog(onDismiss = { showGuide = false })
    }
    statusFor?.let { account ->
        AlertDialog(
            onDismissRequest = { statusFor = null },
            title = { Text(trf("حالة حساب «%s»", account.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        tr("حالة يدوية تضبطها أنت — التطبيق لا يتحقق من أي خدمة. «مسجّل» و«يحتاج تحقق» مع تاريخ تسجيل يُظهران عدّاد مهلة 48 ساعة على البطاقة."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    AccountStatus.entries.forEach { status ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                account.status = status
                                if ((status == AccountStatus.REGISTERED ||
                                        status == AccountStatus.NEEDS_VERIFY) &&
                                    account.registeredAt <= 0L
                                ) {
                                    account.registeredAt = System.currentTimeMillis()
                                }
                                MuseAccountStore.upsertAccount(ctx, account)
                                notice = trf(
                                    "حالة «%s» الآن: %s",
                                    account.name,
                                    accountStatusLabel(status)
                                )
                                statusFor = null
                                refresh()
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = account.status == status,
                                onClick = null
                            )
                            AccountStatusChip(status)
                        }
                    }
                    Text(
                        museRegisteredLabel(account),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { statusFor = null }) { Text(tr("إغلاق")) }
            }
        )
    }
    if (showLabelImport) {
        AlertDialog(
            onDismissRequest = { showLabelImport = false },
            title = { Text(tr("استيراد حسابات (TXT)")) },
            text = {
                Column(
                    Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        tr("كل سطر حساب واحد: الاسم، أو البريد، أو الاسم,البريد (الفواصل , أو | أو ;). الأسطر الفارغة والتعليقات (#) تُتجاهل، والمكرر يُتخطى، وما زاد عن 12 حساباً يُرفض بسبب واضح. تسميات فقط — أي سطر فيه حقل إضافي قد يكون كلمة مرور أو رمزاً يُرفض، فنحن لا نستورد أسراراً أبداً. المستورد يبدأ بحالة «لم يبدأ» وبلا بروكسي."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = labelText,
                        onValueChange = { labelText = it },
                        label = { Text(tr("الصق الحسابات هنا (سطر لكل حساب)")) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 160.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            labelReport = MuseAccountStore.importAccountLabels(ctx, labelText)
                            refresh()
                        }) { Text(tr("استيراد النص")) }
                        OutlinedButton(onClick = { labelFileLauncher.launch("*/*") }) {
                            Text(tr("اختيار ملف .txt"))
                        }
                    }
                    labelReport?.let { report ->
                        Text(
                            trf(
                                "أُضيف %s • مكرر تُخطّي %s • مرفوض %s",
                                report.added.toString(),
                                report.duplicates.toString(),
                                report.rejected.size.toString()
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        report.rejected.take(20).forEach { (lineNo, err) ->
                            Text(
                                trf("السطر %s: %s", lineNo.toString(), accountLineErrorLabel(err)),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLabelImport = false }) { Text(tr("إغلاق")) }
            }
        )
    }
    if (showBackup) {
        AlertDialog(
            onDismissRequest = { showBackup = false },
            title = { Text(tr("نسخة المدير الاحتياطية")) },
            text = {
                Column(
                    Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        tr("التصدير يحفظ ملف JSON فيه تسميات الحسابات وبريدها وحالاتها وملاحظاتها وتواريخ تسجيلها فقط — لا جلسات ولا بيانات بروكسي ولا أي سرّ. الاستيراد يدمج: المطابق بالبريد أو الاسم تُحدَّث حالته وملاحظته وتاريخه، والجديد يملأ خانة حرة حتى حد 12 حساباً."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            backupExportLauncher.launch("ocean-muse-accounts-backup.json")
                        }) { Text(tr("تصدير نسخة")) }
                        OutlinedButton(onClick = {
                            backupImportLauncher.launch(arrayOf("*/*"))
                        }) { Text(tr("استيراد نسخة")) }
                    }
                    backupReport?.let { report ->
                        Text(
                            trf(
                                "أُضيف %s • حُدّث %s • تُخطّي %s",
                                report.added.toString(),
                                report.updated.toString(),
                                report.skipped.toString()
                            ) + if (report.promptsAdded > 0) {
                                " • " + trf(
                                    "قوالب برومبت أُضيفت %s",
                                    report.promptsAdded.toString()
                                )
                            } else "",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBackup = false }) { Text(tr("إغلاق")) }
            }
        )
    }
    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text(tr("استيراد بروكسيات (TXT)")) },
            text = {
                Column(
                    Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        tr("كل سطر: host:port:user:pass أو host:port بلا مصادقة. الأسطر الفارغة والتعليقات (#) تُتجاهل، والمعطوبة تُرفض مع رقمها وسببها. بيانات البروكسي مشفرة على الجهاز."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        trf(
                            "الكل %s • المستخدم %s • الحر %s",
                            proxies.size.toString(),
                            (proxies.size - freeProxies).toString(),
                            freeProxies.toString()
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        label = { Text(tr("الصق البروكسيات هنا (سطر لكل بروكسي)")) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 160.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            importReport = MuseAccountStore.importProxies(ctx, importText)
                            refresh()
                        }) { Text(tr("استيراد النص")) }
                        OutlinedButton(onClick = { fileLauncher.launch("*/*") }) {
                            Text(tr("اختيار ملف .txt"))
                        }
                    }
                    importReport?.let { report ->
                        Text(
                            trf(
                                "أُضيف %s • مكرر تُخطّي %s • مرفوض %s",
                                report.added.toString(),
                                report.duplicates.toString(),
                                report.rejected.size.toString()
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        report.rejected.take(20).forEach { (lineNo, err) ->
                            Text(
                                trf("السطر %s: %s", lineNo.toString(), proxyLineErrorLabel(err)),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    if (proxies.isNotEmpty()) {
                        Text(tr("البروكسيات المستوردة"), style = MaterialTheme.typography.titleSmall)
                        proxies.forEach { proxy ->
                            val usedBy = MuseAccountStore.proxyUseCount(ctx, proxy.id)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(proxy.label(), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    (if (usedBy > 0) trf("مستخدم في %s حساب", usedBy.toString())
                                    else tr("حر — غير مستخدم")) + " • " +
                                        if (proxy.lastCheckIp.isNotEmpty()) {
                                            trf("آخر فحص: IP الخروج %s", proxy.lastCheckIp)
                                        } else {
                                            tr("غير مفحوص — لا نسمّيه عاملاً قبل الفحص")
                                        },
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        enabled = checkingId.isEmpty(),
                                        onClick = {
                                            checkingId = proxy.id
                                            scope.launch(Dispatchers.IO) {
                                                val ip = IpCheck.fetchViaSocksAuth(
                                                    proxy.host, proxy.port, proxy.user, proxy.pass
                                                )
                                                withContext(Dispatchers.Main) {
                                                    checkingId = ""
                                                    if (ip != null) {
                                                        val all = MuseAccountStore.loadProxies(ctx)
                                                        all.firstOrNull { it.id == proxy.id }?.let {
                                                            it.lastCheckIp = ip
                                                            it.lastCheckAt = System.currentTimeMillis()
                                                        }
                                                        MuseAccountStore.saveProxies(ctx, all)
                                                        notice = trf("البروكسي يعمل — IP الخروج الفعلي %s", ip)
                                                    } else {
                                                        notice = tr("فشل الفحص — البروكسي لم يُعد IP خروج (قد يكون متوقفاً أو بياناته خاطئة).")
                                                    }
                                                    refresh()
                                                }
                                            }
                                        }
                                    ) {
                                        Text(
                                            if (checkingId == proxy.id) tr("جارٍ الفحص…")
                                            else tr("فحص")
                                        )
                                    }
                                    OutlinedButton(onClick = {
                                        if (usedBy > 0) {
                                            notice = tr("هذا البروكسي مستخدم في حساب — عدّل الحساب أولاً ثم احذفه.")
                                        } else {
                                            MuseAccountStore.saveProxies(
                                                ctx,
                                                MuseAccountStore.loadProxies(ctx)
                                                    .filter { it.id != proxy.id }
                                            )
                                            refresh()
                                        }
                                    }) {
                                        Icon(Icons.Filled.Delete, contentDescription = null)
                                        Text(tr("حذف"))
                                    }
                                }
                            }
                        }
                        OutlinedButton(onClick = {
                            val all = MuseAccountStore.loadProxies(ctx)
                            val kept = all.filter {
                                MuseAccountStore.proxyUseCount(ctx, it.id) > 0
                            }
                            MuseAccountStore.saveProxies(ctx, kept)
                            notice = trf(
                                "مُسح %s بروكسي حر، وبقي %s مستخدم في حسابات.",
                                (all.size - kept.size).toString(),
                                kept.size.toString()
                            )
                            refresh()
                        }) { Text(tr("مسح كل البروكسيات الحرة")) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showImport = false }) { Text(tr("إغلاق")) }
            }
        )
    }
    if (showThemes) {
        OceanThemePickerDialog(ctx = ctx, onDismiss = { showThemes = false })
    }
    if (showUpdate) {
        OceanUpdateDialog(ctx = ctx, onDismiss = { showUpdate = false })
    }
    updateNotice?.let { latest ->
        OceanUpdateNoticeDialog(
            ctx = ctx,
            latest = latest,
            onDismiss = { updateNotice = null }
        )
    }
}

/** حوار إضافة/تعديل حساب: اسم + مفتاح بروكسي + مصدر البروكسي
 * (يدوي بصيغة host:port:user:pass، أو من المستوردة، أو تعيين
 * تلقائي للبروكسي التالي غير المستخدم). */
@Composable
fun MuseAccountFormDialog(
    ctx: Context,
    existing: MuseAccount?,
    proxies: List<MuseProxy>,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var email by remember { mutableStateOf(existing?.email ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var status by remember { mutableStateOf(existing?.status ?: AccountStatus.NOT_STARTED) }
    var registeredAt by remember { mutableStateOf(existing?.registeredAt ?: 0L) }
    var useProxy by remember { mutableStateOf(existing?.useProxy ?: false) }
    var source by remember {
        mutableStateOf(
            when {
                existing != null && existing.proxyId.isNotEmpty() -> "imported"
                else -> "manual"
            }
        )
    }
    var manualText by remember {
        mutableStateOf(
            if (existing != null && existing.inlineHost.isNotEmpty()) {
                if (existing.inlineUser.isNotEmpty()) {
                    "${existing.inlineHost}:${existing.inlinePort}:${existing.inlineUser}:${existing.inlinePass}"
                } else {
                    "${existing.inlineHost}:${existing.inlinePort}"
                }
            } else ""
        )
    }
    var selectedProxyId by remember { mutableStateOf(existing?.proxyId ?: "") }
    var error by remember { mutableStateOf("") }
    // v2.1 مراقبة الاستعمال وتسرب IP.
    var usagePercent by remember {
        mutableStateOf((existing?.usagePercent ?: 0).toFloat())
    }
    var usageExact by remember {
        mutableStateOf((existing?.usagePercent ?: 0).toString())
    }
    var warnThreshold by remember {
        mutableStateOf((existing?.usageWarnThreshold ?: 80).toFloat())
    }
    var usageResetAt by remember { mutableStateOf(existing?.usageResetAt ?: 0L) }
    var usagePeriod by remember {
        mutableStateOf(existing?.usagePeriod ?: UsagePeriod.ONCE)
    }
    var bgCheckEnabled by remember {
        mutableStateOf(existing?.bgCheckEnabled ?: false)
    }
    // v2.3: منصة الخانة ووسومها وأفاتارها.
    var platform by remember {
        mutableStateOf(SlotPlatform.fromId(existing?.platform ?: "muse"))
    }
    var customUrl by remember { mutableStateOf(existing?.startUrl ?: "") }
    var tags by remember {
        mutableStateOf(existing?.tags ?: emptyList())
    }
    var customTag by remember { mutableStateOf("") }
    var avatarEmoji by remember { mutableStateOf(existing?.avatarEmoji ?: "") }
    var avatarColor by remember {
        mutableStateOf(existing?.avatarColor ?: "0B7285")
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (existing == null) tr("إضافة حساب Muse") else tr("تعديل حساب Muse"))
        },
        text = {
            Column(
                Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(tr("اسم الحساب")) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    singleLine = true,
                    label = { Text(tr("البريد (تسمية للتنظيم فقط)")) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(tr("الحالة اليدوية"), style = MaterialTheme.typography.titleSmall)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AccountStatus.entries.forEach { entry ->
                        FilterChip(
                            selected = status == entry,
                            onClick = {
                                status = entry
                                if ((entry == AccountStatus.REGISTERED ||
                                        entry == AccountStatus.NEEDS_VERIFY) &&
                                    registeredAt <= 0L
                                ) {
                                    registeredAt = System.currentTimeMillis()
                                }
                            },
                            label = { Text(accountStatusLabel(entry)) }
                        )
                    }
                }
                Text(
                    if (registeredAt > 0L) {
                        trf(
                            "تاريخ التسجيل: %s",
                            SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
                                .format(Date(registeredAt))
                        )
                    } else {
                        tr("تاريخ التسجيل: غير محدد")
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        registeredAt = System.currentTimeMillis()
                    }) { Text(tr("الآن")) }
                    OutlinedButton(onClick = {
                        val cal = Calendar.getInstance().apply {
                            if (registeredAt > 0L) timeInMillis = registeredAt
                        }
                        DatePickerDialog(
                            ctx,
                            { _, year, month, day ->
                                TimePickerDialog(
                                    ctx,
                                    { _, hour, minute ->
                                        registeredAt = Calendar.getInstance().apply {
                                            set(year, month, day, hour, minute, 0)
                                            set(Calendar.MILLISECOND, 0)
                                        }.timeInMillis
                                    },
                                    cal.get(Calendar.HOUR_OF_DAY),
                                    cal.get(Calendar.MINUTE),
                                    true
                                ).show()
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    }) { Text(tr("اختيار التاريخ والوقت")) }
                    if (registeredAt > 0L) {
                        OutlinedButton(onClick = { registeredAt = 0L }) {
                            Text(tr("مسح التاريخ"))
                        }
                    }
                }
                Text(
                    tr("عدّاد مهلة 48 ساعة يظهر على بطاقة الحساب لحالة «مسجّل» أو «يحتاج تحقق» مع تاريخ تسجيل — تنبيه بصري داخل التطبيق فقط، بلا إشعارات خلفية."),
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(tr("ملاحظة حرة")) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp, max = 110.dp)
                )
                // v2.3: منصة بداية الخانة — اختصار رابط فقط،
                // العزل والبروكسي والدخول اليدوي كما هي.
                Text(tr("منصة الخانة"), style = MaterialTheme.typography.titleSmall)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SlotPlatform.entries.forEach { entry ->
                        FilterChip(
                            selected = platform == entry,
                            onClick = { platform = entry },
                            label = {
                                Text(
                                    if (entry == SlotPlatform.CUSTOM) {
                                        tr("مخصص")
                                    } else entry.label
                                )
                            }
                        )
                    }
                }
                if (platform == SlotPlatform.CUSTOM) {
                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = { customUrl = it },
                        singleLine = true,
                        label = { Text(tr("رابط البداية المخصص (HTTPS فقط)")) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    tr("المنصة اختصار لرابط بداية الجلسة فقط — الجلسة المعزولة والبروكسي وفحص تسرب IP والدخول اليدوي تعمل كما هي لكل منصة."),
                    style = MaterialTheme.typography.bodySmall
                )
                // v2.3: وسوم جاهزة + وسم مخصص.
                Text(tr("الوسوم"), style = MaterialTheme.typography.titleSmall)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    (TAG_PRESETS + tags.filter { it !in TAG_PRESETS })
                        .forEach { tag ->
                            FilterChip(
                                selected = tag in tags,
                                onClick = {
                                    tags = if (tag in tags) {
                                        tags - tag
                                    } else {
                                        (tags + tag).take(8)
                                    }
                                },
                                label = { Text(tr(tag)) }
                            )
                        }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customTag,
                        onValueChange = { customTag = it },
                        singleLine = true,
                        label = { Text(tr("وسم مخصص")) },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = {
                        val tag = customTag.trim()
                        if (tag.isNotEmpty() && tag !in tags) {
                            tags = (tags + tag).take(8)
                        }
                        customTag = ""
                    }) { Text(tr("إضافة وسم")) }
                }
                // v2.3: أفاتار إيموجي أو حرف على لون.
                Text(tr("الأفاتار"), style = MaterialTheme.typography.titleSmall)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AccountAvatar(
                        MuseAccount(
                            slot = existing?.slot ?: 0,
                            name = name.ifBlank { "؟" },
                            useProxy = false, proxyId = "",
                            inlineHost = "", inlinePort = 0,
                            inlineUser = "", inlinePass = "",
                            lastOpened = 0L, createdAt = 0L,
                            avatarEmoji = avatarEmoji,
                            avatarColor = avatarColor
                        ),
                        48
                    )
                    Text(
                        tr("اختر إيموجي أو اتركه فارغاً ليظهر أول حرف من الاسم على اللون المختار."),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = avatarEmoji.isEmpty(),
                        onClick = { avatarEmoji = "" },
                        label = { Text(tr("بلا إيموجي")) }
                    )
                    AVATAR_EMOJIS.forEach { emoji ->
                        FilterChip(
                            selected = avatarEmoji == emoji,
                            onClick = { avatarEmoji = emoji },
                            label = { Text(emoji) }
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AVATAR_COLORS.forEach { hex ->
                        Box(
                            Modifier.size(34.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    Color(
                                        0xFF000000 or
                                            (hex.toLongOrNull(16) ?: 0x0B7285)
                                    )
                                )
                                .clickable { avatarColor = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (avatarColor == hex) {
                                Text(
                                    "✓",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }
                }
                // v2.1: عدّاد استعمال يدوي — بصراحة في الواجهة.
                Text(tr("مراقبة الاستعمال"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("عدّاد يدوي — التطبيق لا يقرأ استعمال Muse آلياً. ارفع النسبة بنفسك (+1٪ و+5٪ على البطاقة أو من هنا) واضبط موعد التجدد."),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    trf("الاستعمال الحالي: %s٪", usagePercent.toInt().toString()),
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = usagePercent,
                    onValueChange = {
                        usagePercent = it
                        usageExact = it.toInt().toString()
                    },
                    valueRange = 0f..100f,
                    steps = 99
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = usageExact,
                        onValueChange = { text ->
                            usageExact = text.filter { it.isDigit() }.take(3)
                            usageExact.toIntOrNull()?.let {
                                usagePercent = it.coerceIn(0, 100).toFloat()
                            }
                        },
                        singleLine = true,
                        label = { Text(tr("نسبة دقيقة (0–100)")) },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = {
                        usagePercent = 0f
                        usageExact = "0"
                    }) { Text(tr("تصفير العدّاد")) }
                }
                Text(
                    trf("عتبة التحذير: %s٪", warnThreshold.toInt().toString()),
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = warnThreshold,
                    onValueChange = { warnThreshold = it },
                    valueRange = 10f..100f,
                    steps = 89
                )
                Text(
                    if (usageResetAt > 0L) {
                        trf(
                            "موعد التجدد: %s",
                            SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
                                .format(Date(usageResetAt))
                        )
                    } else {
                        tr("موعد التجدد: غير محدد")
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val cal = Calendar.getInstance().apply {
                            if (usageResetAt > 0L) timeInMillis = usageResetAt
                        }
                        DatePickerDialog(
                            ctx,
                            { _, year, month, day ->
                                TimePickerDialog(
                                    ctx,
                                    { _, hour, minute ->
                                        usageResetAt = Calendar.getInstance().apply {
                                            set(year, month, day, hour, minute, 0)
                                            set(Calendar.MILLISECOND, 0)
                                        }.timeInMillis
                                    },
                                    cal.get(Calendar.HOUR_OF_DAY),
                                    cal.get(Calendar.MINUTE),
                                    true
                                ).show()
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    }) { Text(tr("اختيار موعد التجدد")) }
                    if (usageResetAt > 0L) {
                        OutlinedButton(onClick = { usageResetAt = 0L }) {
                            Text(tr("مسح الموعد"))
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UsagePeriod.entries.forEach { period ->
                        FilterChip(
                            selected = usagePeriod == period,
                            onClick = { usagePeriod = period },
                            label = { Text(usagePeriodLabel(period)) }
                        )
                    }
                }
                Text(
                    tr("عند مرور موعد التجدد تعود النسبة صفراً عند فتح المدير أو الجلسة التالي، ويتقدم الموعد بالدورة المختارة (مرة واحدة = يُلغى الموعد)."),
                    style = MaterialTheme.typography.bodySmall
                )
                if (existing != null) {
                    Text(
                        trf(
                            "زمن الجلسة على هذا الجهاز — اليوم: %s • الكلي: %s",
                            MuseMonitor.formatDuration(
                                MuseMonitor.sessionTodaySeconds(existing)
                            ),
                            MuseMonitor.formatDuration(existing.sessionTotalSeconds)
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                    // v2.1: أساس IP وسجل الفحوص.
                    Text(tr("فحص تسرب IP"), style = MaterialTheme.typography.titleSmall)
                    if (!existing.useProxy) {
                        Text(
                            tr("بدون بروكسي — لا فحص تسرب"),
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Text(
                            if (existing.baselineIp.isNotBlank()) {
                                trf(
                                    "الأساس المتوقع: %s%s",
                                    existing.baselineIp,
                                    if (existing.baselineCountry.isNotBlank()) {
                                        " (${existing.baselineCountry})"
                                    } else ""
                                )
                            } else {
                                tr("لا أساس بعد — يُضبط من أول فحص سليم قبل فتح الحساب.")
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            MuseMonitor.lastCheckLabel(existing),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (existing.lastCheckIp.isNotBlank() &&
                            existing.lastCheckIp != existing.baselineIp
                        ) {
                            OutlinedButton(onClick = {
                                MuseMonitor.adoptBaseline(
                                    ctx,
                                    existing.slot,
                                    existing.lastCheckIp,
                                    existing.lastCheckCountry
                                )
                                error = tr("اعتُمد آخر IP مفحوص أساساً جديداً — أغلق النموذج وأعد فتحه لتراه.")
                            }) { Text(tr("اعتماد آخر فحص أساساً")) }
                        }
                        if (existing.baselineIp.isNotBlank()) {
                            OutlinedButton(onClick = {
                                val acc = MuseAccountStore.findAccount(
                                    ctx, existing.slot
                                )
                                if (acc != null) {
                                    acc.baselineIp = ""
                                    acc.baselineCountry = ""
                                    acc.baselineAt = 0L
                                    MuseAccountStore.upsertAccount(ctx, acc)
                                }
                                error = tr("مُسح الأساس — يُضبط من أول فحص سليم تالٍ.")
                            }) { Text(tr("مسح الأساس")) }
                        }
                        if (existing.checkLog.isNotEmpty()) {
                            Text(
                                tr("سجل الفحوص (آخر 10)"),
                                style = MaterialTheme.typography.titleSmall
                            )
                            existing.checkLog.asReversed().forEach { entry ->
                                Text(
                                    SimpleDateFormat("MM/dd HH:mm", Locale.US)
                                        .format(Date(entry.at)) + " • " +
                                        ipCheckResultLabel(entry.result) +
                                        if (entry.ip.isNotBlank()) {
                                            " • ${entry.ip}" +
                                                if (entry.country.isNotBlank()) {
                                                    " (${entry.country})"
                                                } else ""
                                        } else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ipCheckResultColor(entry.result)
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tr("فحص تسرب خلفي (اختياري)"),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = bgCheckEnabled,
                        onCheckedChange = { enabled ->
                            bgCheckEnabled = enabled
                            if (enabled &&
                                android.os.Build.VERSION.SDK_INT >= 33 &&
                                ctx.checkSelfPermission(
                                    android.Manifest.permission.POST_NOTIFICATIONS
                                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationLauncher.launch(
                                    android.Manifest.permission.POST_NOTIFICATIONS
                                )
                            }
                        }
                    )
                }
                Text(
                    tr("يفحص IP خروج البروكسي كل 15 دقيقة على الأقل في الخلفية وينبّهك بإشعار عند تغيّر أو تسرب محتمل. أندرويد قد يؤخره مع توفير البطارية — لانتظام أفضل استثنِ Ocean من تحسين البطارية في إعدادات الهاتف. كل فحص طلب صدى صغير (الرد أقل من 1KB)."),
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr("استخدم بروكسي لهذا الحساب"), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = useProxy, onCheckedChange = { useProxy = it })
                }
                if (useProxy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = source == "manual",
                            onClick = { source = "manual" }
                        )
                        Text(tr("إدخال يدوي SOCKS5"))
                    }
                    if (source == "manual") {
                        OutlinedTextField(
                            value = manualText,
                            onValueChange = { manualText = it },
                            singleLine = true,
                            label = { Text("host:port:user:pass") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = source == "imported",
                            onClick = { source = "imported" }
                        )
                        Text(tr("اختيار من البروكسيات المستوردة"))
                    }
                    if (source == "imported") {
                        if (proxies.isEmpty()) {
                            Text(
                                tr("لا بروكسيات مستوردة بعد — استوردها من بطاقة «استيراد بروكسيات (TXT)»."),
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            proxies.forEach { proxy ->
                                val usedBy = MuseAccountStore.proxyUseCount(ctx, proxy.id)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(
                                        selected = selectedProxyId == proxy.id,
                                        onClick = { selectedProxyId = proxy.id }
                                    )
                                    Text(
                                        proxy.label() + " • " +
                                            if (usedBy > 0) tr("مستخدم") else tr("حر"),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = source == "auto",
                            onClick = { source = "auto" }
                        )
                        Text(tr("تعيين تلقائي: البروكسي التالي غير المستخدم"))
                    }
                    Text(
                        tr("بروكسي الحساب يُطبَّق على جلسته وحدها عبر مرحّل محلي يحقن المصادقة (محرك Gecko لا يعرف user:pass). تغيير البروكسي يسري عند فتح الحساب التالي."),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (error.isNotEmpty()) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val cleanName = name.trim()
                if (cleanName.isEmpty()) {
                    error = tr("اكتب اسماً للحساب أولاً.")
                    return@Button
                }
                val slot = existing?.slot ?: MuseAccountStore.nextFreeSlot(ctx)
                if (slot == null) {
                    error = trf(
                        "بلغت الحد الأقصى %s حساباً — كل حساب عملية وبروفايل معزولان حقيقيان، احذف حساباً لتحرير خانة.",
                        MAX_MUSE_ACCOUNTS.toString()
                    )
                    return@Button
                }
                val cleanStartUrl = if (platform == SlotPlatform.CUSTOM) {
                    val valid = validateHttpsUrl(customUrl)
                    if (valid == null) {
                        error = tr("الرابط المخصص غير صالح — اكتب رابط HTTPS كاملاً مثل https://example.com")
                        return@Button
                    }
                    valid
                } else ""
                var proxyId = ""
                var inlineHost = ""
                var inlinePort = 0
                var inlineUser = ""
                var inlinePass = ""
                if (useProxy) {
                    when (source) {
                        "manual" -> {
                            val parsed = parseProxyLine(manualText)
                            val p = parsed.getOrNull()
                            if (p == null) {
                                val errName = parsed.exceptionOrNull()?.message
                                    ?: ProxyLineError.FORMAT.name
                                val err = runCatching { ProxyLineError.valueOf(errName) }
                                    .getOrDefault(ProxyLineError.FORMAT)
                                error = proxyLineErrorLabel(err)
                                return@Button
                            }
                            inlineHost = p.host
                            inlinePort = p.port
                            inlineUser = p.user
                            inlinePass = p.pass
                        }
                        "imported" -> {
                            if (selectedProxyId.isEmpty() ||
                                proxies.none { it.id == selectedProxyId }
                            ) {
                                error = tr("اختر بروكسياً من المستوردة أولاً.")
                                return@Button
                            }
                            proxyId = selectedProxyId
                        }
                        else -> {
                            val next = MuseAccountStore.nextUnusedProxy(ctx, slot)
                            if (next == null) {
                                error = tr("لا بروكسي حر متاح للتعيين التلقائي — استورد بروكسيات أولاً.")
                                return@Button
                            }
                            proxyId = next.id
                        }
                    }
                }
                MuseAccountStore.upsertAccount(
                    ctx,
                    MuseAccount(
                        slot = slot,
                        name = cleanName,
                        useProxy = useProxy,
                        proxyId = proxyId,
                        inlineHost = inlineHost,
                        inlinePort = inlinePort,
                        inlineUser = inlineUser,
                        inlinePass = inlinePass,
                        lastOpened = existing?.lastOpened ?: 0L,
                        createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                        email = email.trim(),
                        status = status,
                        note = note.trim(),
                        registeredAt = registeredAt,
                        usagePercent = usagePercent.toInt().coerceIn(0, 100),
                        usageWarnThreshold = warnThreshold.toInt().coerceIn(1, 100),
                        usageResetAt = usageResetAt,
                        usagePeriod = usagePeriod,
                        sessionTodaySeconds = existing?.sessionTodaySeconds ?: 0L,
                        sessionTotalSeconds = existing?.sessionTotalSeconds ?: 0L,
                        sessionDayKey = existing?.sessionDayKey ?: "",
                        baselineIp = existing?.baselineIp ?: "",
                        baselineCountry = existing?.baselineCountry ?: "",
                        baselineAt = existing?.baselineAt ?: 0L,
                        lastCheckAt = existing?.lastCheckAt ?: 0L,
                        lastCheckIp = existing?.lastCheckIp ?: "",
                        lastCheckCountry = existing?.lastCheckCountry ?: "",
                        lastCheckResult = existing?.lastCheckResult
                            ?: IpCheckResult.NONE,
                        checkLog = existing?.checkLog ?: emptyList(),
                        bgCheckEnabled = bgCheckEnabled,
                        tags = tags,
                        avatarEmoji = avatarEmoji,
                        avatarColor = avatarColor,
                        platform = platform.id,
                        startUrl = cleanStartUrl
                    )
                )
                MuseMonitor.scheduleBackground(ctx)
                onSaved(
                    if (existing == null) {
                        trf("أُضيف حساب «%s» — تجده في القائمة، اضغطه لفتح جلسته المعزولة.", cleanName)
                    } else {
                        trf("حُفظ حساب «%s» — تغيير البروكسي يسري عند فتحه التالي.", cleanName)
                    }
                )
            }) { Text(tr("حفظ")) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text(tr("إلغاء")) }
        }
    )
}

/** دليل استخدام عربي قصير داخل التطبيق — مع حدود العزل بصراحة. */
@Composable
fun MuseGuideDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("دليل استخدام حسابات Muse")) },
        text = {
            Column(
                Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(tr("١) إضافة حساب"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("اضغط «+ إضافة حساب» أسفل القائمة، اكتب اسماً يميّز الحساب (مثلاً: الرئيسي، الاحتياطي)، واحفظ. تجد الحساب فوراً في القائمة — اضغطه فيفتح muse.ai في جلسته المعزولة، وسجّل دخولك يدوياً مرة واحدة وتبقى الجلسة محفوظة في بروفايل الحساب حتى بعد إغلاق التطبيق."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(tr("٢) ربط بروكسي بحساب"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("في حوار الإضافة فعّل «استخدم بروكسي لهذا الحساب» ثم اختر: إدخال يدوي SOCKS5 بصيغة host:port:user:pass، أو اختيار من المستوردة، أو تعيين تلقائي للبروكسي التالي غير المستخدم. البروكسي يُطبَّق على جلسة هذا الحساب وحده، وسطر الحالة أعلى جلسته يعرض IP الخروج الفعلي. تغيير البروكسي يسري عند فتح الحساب التالي."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(tr("٣) استيراد بروكسيات TXT"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("من بطاقة «استيراد بروكسيات (TXT)» الصق النص أو اختر ملفاً — كل سطر host:port:user:pass أو host:port. الأسطر المعطوبة تُرفض مع سببها، والمكررة تُتخطى. زر «فحص» بجانب كل بروكسي يعرض IP خروجه الفعلي؛ غير المفحوص لا نسمّيه عاملاً."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(tr("٤) معنى العزل وحدوده بصراحة"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("كل حساب يعمل في عملية أندرويد خاصة وبروفايل Gecko دائم خاص به، فالكوكيز وتسجيل الدخول والتخزين لا تتسرب بين الحسابات، والتبديل بينها لا يخلط الجلسات. الحد الأقصى 12 حساباً لأن كل خانة عملية وبروفايل حقيقيان."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    tr("بلا بروكسي وبلا VPN تشترك كل الحسابات في IP جهازك واحداً — العزل عندها للجلسة فقط لا للعنوان. وأندرويد يسمح بفتحة VPN واحدة على الجهاز كله: نفق Ocean (WARP وغيره) يغطي التطبيق كله دفعة واحدة، فلا VPN منفصل لكل حساب — البروكسي لكل حساب هو طريق اختلاف IP بين الحسابات."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    tr("تسجيل الدخول يدوي دائماً: التطبيق لا يحقن ولا يؤتمت ولا يكشط muse.ai، ولا يملأ كلمات المرور عنك. مسح الجلسة من الضغطة المطولة يمسح بروفايل الحساب فعلاً دون حذفه."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(tr("٥) تنظيم الحسابات والحالات والعدّاد"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("لكل حساب حالة يدوية تضبطها أنت (لم يبدأ / مسجّل / تم الاسترداد / يحتاج تحقق) من شارة الحالة على بطاقته أو من حوار التعديل، مع بريد تسمية وملاحظة حرة وتاريخ تسجيل. لحالة «مسجّل» أو «يحتاج تحقق» يظهر عدّاد مهلة 48 ساعة من تاريخ التسجيل: برتقالي تحت 12 ساعة وأحمر بعد الانتهاء — تنبيه بصري داخل التطبيق فقط، بلا إشعارات خلفية، فافتح المدير لتفقّد المهلات."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    tr("«استيراد حسابات (TXT)» يضيف تسميات دفعة واحدة (الاسم أو البريد أو الاسم,البريد) حتى حد 12 حساباً، ويرفض أي سطر فيه حقل إضافي قد يكون كلمة مرور. و«نسخة المدير الاحتياطية» تصدّر الحالات والملاحظات والتواريخ إلى ملف JSON وتستوردها بالدمج — بلا جلسات ولا أسرار. وابحث بالاسم أو البريد أو الملاحظة ورشّح بالحالة من أعلى القائمة."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(tr("٦) مراقبة الاستعمال وتسرب IP"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("عدّاد الاستعمال يدوي — التطبيق لا يقرأ استعمال Muse آلياً ولا يكشط صفحاته. على بطاقة كل حساب أزرار +1٪ و+5٪ وتصفير، وفي نموذج التعديل منزلق ونسبة دقيقة وعتبة تحذير (افتراضياً 80٪: برتقالي عندها وأحمر عند 100٪) وموعد تجدد بدورة يومية أو أسبوعية أو شهرية أو مرة واحدة — عند مرور الموعد تعود النسبة صفراً عند فتح المدير أو الجلسة التالي ويتقدم الموعد بالدورة. وزمن الجلسة المعروض قياس محلي لدقائق بقاء جلسة الحساب حيّة على هذا الجهاز، لا علاقة له بحدود أي خدمة."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    tr("فحص تسرب IP لحسابات البروكسي: قبل تحميل muse.ai يتحقق التطبيق من IP الخروج عبر بروكسي الحساب نفسه ويقارنه بأساس متوقع يُضبط من أول فحص سليم. إن تغيّر IP أو البلد يظهر تحذير قبل المتابعة بخيارات اعتماد الأساس الجديد أو المتابعة دونه أو الإلغاء. وإن طابق IP الخروج اتصال جهازك المباشر يظهر تحذير أحمر «تسرب محتمل» ولا تُفتح الجلسة إلا باختيارك الصريح. وأثناء الجلسة يُعاد الفحص كل 5 دقائق وعند العودة من الخلفية، وآخر نتيجة وسجل آخر 10 فحوص على البطاقة وفي نموذج التعديل."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    tr("حدود الفحص بصراحة: كل فحص طلب صدى IP صغير (الرد أقل من 1KB، ومع الترويسات بضعة كيلوبايتات) بلا أي بيانات حساب. «تسرب محتمل» يعني فقط مطابقة IP الخروج لاتصالك المباشر — لا يكشف كل أنواع التسرب مثل DNS. والحساب بلا بروكسي يظهر «بدون بروكسي — لا فحص تسرب» ولا ندّعي فحصه. والفحص الخلفي اختياري من نموذج الحساب: كل 15 دقيقة على الأقل مع إشعار عند تغيّر أو تسرب، وأندرويد قد يؤخره مع توفير البطارية — استثنِ Ocean من تحسين البطارية لانتظام أفضل. بلا تفعيله لا مراقبة أثناء إغلاق الجلسة."),
                    style = MaterialTheme.typography.bodyMedium
                )
                        Text(tr("٧) الوسوم والأفاتار والمنصات والبرومبتات والثيمات"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("من نموذج تعديل الحساب: وسوم جاهزة (شغل/شخصي/عميل/دراسة) أو وسم مخصص تكتبه، وأفاتار إيموجي أو حرف على لون، ومنصة بداية الخانة (Muse أو ChatGPT أو Gemini أو Claude أو DeepSeek أو Grok أو Manus أو رابط HTTPS مخصص) — المنصة اختصار رابط فقط، والعزل والبروكسي وفحص التسرب والدخول اليدوي كما هي. فلتر بالوسم من شرائح أعلى القائمة، والبحث يطابق الوسوم والمنصة أيضاً."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    tr("مكتبة البرومبتات العربية فيها قوالب أصلية للعناوين والريلات والدراسة والعمل الحر والسوشيال والبرمجة وقوالبك الخاصة. «نسخ» ينسخ بلمسة، و«اسأل» ينسخ ويفتح الخانة التي تختارها لتلصق بنفسك — لا حقن في أي موقع ولا إرسال أسئلة لأي وسيط مجاني. قوالبك الخاصة تدخل نسخة المدير الاحتياطية."),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    tr("ثيمات Ocean خمس لوحات ألوان من بطاقة «ثيمات Ocean» تُطبَّق على التطبيق كله وشارة الإصدار تبقى أعلى الترويسة. و«فحص التحديثات» يسأل مستودعك على GitHub فقط ويعرض رابط صفحة الإصدار إن وُجد أحدث — فحص تلقائي مرة باليوم كحد أقصى وصامت إلا عند وجود جديد، ولا تحديث صامت ولا مصدر خارجي أبداً."),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
            confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("فهمت")) }
        }
    )
}
