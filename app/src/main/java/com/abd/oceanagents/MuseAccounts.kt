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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
    var registeredAt: Long = 0L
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

data class BackupImportReport(val added: Int, val updated: Int, val skipped: Int)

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
                    registeredAt = o.optLong("registeredAt", 0L)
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
            })
        }
        return JSONObject().apply {
            put("app", "ocean-agents")
            put("kind", "muse-accounts-backup")
            put("version", 1)
            put("exportedAt", System.currentTimeMillis())
            put("accounts", arr)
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
            val existing = accounts.firstOrNull {
                (email.isNotEmpty() && it.email.equals(email, ignoreCase = true)) ||
                    it.name.equals(name, ignoreCase = true)
            }
            if (existing != null) {
                existing.status = status
                existing.note = note
                existing.registeredAt = registeredAt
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
                    status = status,
                    note = note,
                    registeredAt = registeredAt
                )
                added++
            }
        }
        if (added > 0 || updated > 0) saveAccounts(ctx, accounts)
        return BackupImportReport(added, updated, skipped)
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
    val scope = rememberCoroutineScope()

    // تحديث عدّادات 48 ساعة كل دقيقة أثناء فتح الشاشة (بصري فقط).
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            nowTick = System.currentTimeMillis()
        }
    }

    fun refresh() {
        accounts = MuseAccountStore.loadAccounts(ctx)
        proxies = MuseAccountStore.loadProxies(ctx)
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
    val visibleAccounts = accounts.filter { account ->
        (statusFilter == null || account.status == statusFilter) &&
            (query.isEmpty() ||
                account.name.lowercase().contains(query) ||
                account.email.lowercase().contains(query) ||
                account.note.lowercase().contains(query))
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            label = { Text(tr("بحث بالاسم أو البريد أو الملاحظة")) },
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
                    Card(
                        Modifier.fillMaxWidth().combinedClickable(
                            onClick = { openMuseAccount(ctx, account.slot) },
                            onLongClick = { actionsFor = account }
                        )
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    account.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                AccountStatusChip(account.status) { statusFor = account }
                            }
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
                            ),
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
                        registeredAt = registeredAt
                    )
                )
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
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("فهمت")) }
        }
    )
}
