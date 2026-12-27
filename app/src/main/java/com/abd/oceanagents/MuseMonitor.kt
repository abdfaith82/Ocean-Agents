package com.abd.oceanagents

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** مراقبة الاستعمال وكشف تسرب IP لحسابات Muse (v2.1).
 *
 * حدود صادقة مكتوبة في الواجهة والدليل أيضاً:
 * - عدّاد الاستعمال يدوي بالكامل: التطبيق لا يقرأ استعمال
 *   Muse آلياً (لا كشط ولا حقن في muse.ai أبداً)، المستخدم
 *   يرفع النسبة بنفسه ويضبط موعد التجدد.
 * - قياس زمن الجلسة محلي: دقائق بقاء نشاط جلسة الحساب حياً
 *   على هذا الجهاز، لا علاقة له بحدود أي خدمة.
 * - فحص IP يطلب خدمة صدى IP عامة (ipinfo.io ثم api.ipify.org
 *   احتياطاً) عبر بروكسي الحساب نفسه، وطلباً مباشراً صغيراً
 *   لمعرفة IP الجهاز — بلا أي بيانات حساب. الرد أقل من 1KB،
 *   ومع ترويسات TLS بضعة كيلوبايتات لكل فحص.
 * - «تسرب محتمل» يعني فقط: IP خروج البروكسي يطابق IP اتصال
 *   الجهاز المباشر. لا ندّعي كشف كل أنواع التسرب (DNS وغيره).
 */

/** دورة تجدد عدّاد الاستعمال اليدوي. */
enum class UsagePeriod { ONCE, DAILY, WEEKLY, MONTHLY }

fun usagePeriodLabel(period: UsagePeriod): String = when (period) {
    UsagePeriod.ONCE -> tr("مرة واحدة")
    UsagePeriod.DAILY -> tr("يومي")
    UsagePeriod.WEEKLY -> tr("أسبوعي")
    UsagePeriod.MONTHLY -> tr("شهري")
}

/** نتيجة فحص IP لحساب بروكسي. NONE = لم يُفحص بعد أو بلا بروكسي. */
enum class IpCheckResult { NONE, OK, CHANGED, LEAK, FAILED }

fun ipCheckResultLabel(result: IpCheckResult): String = when (result) {
    IpCheckResult.NONE -> tr("لم يُفحص بعد")
    IpCheckResult.OK -> tr("سليم")
    IpCheckResult.CHANGED -> tr("تغيّر IP الخروج")
    IpCheckResult.LEAK -> tr("تسرب محتمل")
    IpCheckResult.FAILED -> tr("فشل الفحص")
}

fun ipCheckResultColor(result: IpCheckResult): Color = when (result) {
    IpCheckResult.NONE -> Color(0xFF6B7280)
    IpCheckResult.OK -> Color(0xFF059669)
    IpCheckResult.CHANGED -> Color(0xFFD97706)
    IpCheckResult.LEAK -> Color(0xFFDC2626)
    IpCheckResult.FAILED -> Color(0xFFDC2626)
}

/** سطر واحد في سجل فحوص IP لحساب (نحتفظ بآخر 10). */
data class IpCheckLogEntry(
    val at: Long,
    val ip: String,
    val country: String,
    val result: IpCheckResult
)

/** مخرجات فحص واحد لعرضها في حوار التحذير. */
data class LeakCheckOutcome(
    val result: IpCheckResult,
    val ip: String,
    val country: String,
    val baselineIp: String,
    val baselineCountry: String,
    val directIp: String
)

object MuseMonitor {
    private const val PREFS = "muse_monitor"
    private const val DIRECT_CACHE_MS = 5L * 60L * 1000L
    const val MAX_LOG_ENTRIES = 10
    const val BACKGROUND_WORK_NAME = "muse-ip-leak-check"

    // ---------- عدّاد الاستعمال اليدوي ----------

    /** إن مرّ موعد التجدد: النسبة تعود صفراً، والموعد يتقدم
     * بالدورة المختارة حتى يصير في المستقبل (مرة واحدة = يُلغى
     * الموعد). يعيد true إن تغيّر شيء ويحتاج حفظاً. */
    fun applyUsageResetIfDue(account: MuseAccount, now: Long): Boolean {
        if (account.usageResetAt <= 0L || account.usageResetAt > now) return false
        account.usagePercent = 0
        when (account.usagePeriod) {
            UsagePeriod.ONCE -> account.usageResetAt = 0L
            UsagePeriod.DAILY, UsagePeriod.WEEKLY, UsagePeriod.MONTHLY -> {
                var next = account.usageResetAt
                var guard = 0
                while (next <= now && guard < 400) {
                    next = when (account.usagePeriod) {
                        UsagePeriod.DAILY -> next + 24L * 60L * 60L * 1000L
                        UsagePeriod.WEEKLY -> next + 7L * 24L * 60L * 60L * 1000L
                        else -> Calendar.getInstance().apply {
                            timeInMillis = next
                            add(Calendar.MONTH, 1)
                        }.timeInMillis
                    }
                    guard++
                }
                account.usageResetAt = next
            }
        }
        return true
    }

    /** تطبيق التجدد المستحق على كل الحسابات (عند فتح المدير
     * أو الجلسة) وحفظ ما تغيّر. */
    fun applyDueResets(ctx: Context) {
        val accounts = MuseAccountStore.loadAccounts(ctx)
        val now = System.currentTimeMillis()
        var changed = false
        accounts.forEach { if (applyUsageResetIfDue(it, now)) changed = true }
        if (changed) MuseAccountStore.saveAccounts(ctx, accounts)
    }

    /** لون شارة الاستعمال: أخضر، برتقالي عند عتبة التحذير،
     * أحمر عند 100%. */
    fun usageColor(account: MuseAccount): Color = when {
        account.usagePercent >= 100 -> Color(0xFFDC2626)
        account.usagePercent >= account.usageWarnThreshold -> Color(0xFFD97706)
        else -> Color(0xFF059669)
    }

    fun usageWarningText(account: MuseAccount): String? = when {
        account.usagePercent >= 100 -> tr("وصلت إلى حد الاستعمال")
        account.usagePercent >= account.usageWarnThreshold ->
            tr("اقتربت من حد الاستعمال")
        else -> null
    }

    /** تنسيق مدة بالثواني: «٤٥ دقيقة» أو «ساعتان» بصيغة رقمية
     * بسيطة «2 ساعة و5 دقيقة» حتى تبقى الترجمة مستقيمة. */
    fun formatDuration(totalSeconds: Long): String {
        val minutes = totalSeconds / 60L
        if (minutes < 60L) return trf("%s دقيقة", minutes.toString())
        val hours = minutes / 60L
        val rest = minutes % 60L
        return if (rest == 0L) {
            trf("%s ساعة", hours.toString())
        } else {
            trf("%s ساعة و%s دقيقة", hours.toString(), rest.toString())
        }
    }

    // ---------- زمن الجلسة المحلي ----------

    private fun dayKey(now: Long): String =
        SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))

    /** إضافة زمن جلسة حيّة لحساب (يُستدعى عند إيقاف نشاط
     * الجلسة مؤقتاً/إغلاقه). اليوم يتصفر عند تغيّر التاريخ. */
    fun accumulateSessionTime(ctx: Context, slot: Int, elapsedMs: Long) {
        if (elapsedMs < 1000L) return
        val account = MuseAccountStore.findAccount(ctx, slot) ?: return
        val today = dayKey(System.currentTimeMillis())
        if (account.sessionDayKey != today) {
            account.sessionDayKey = today
            account.sessionTodaySeconds = 0L
        }
        val seconds = elapsedMs / 1000L
        account.sessionTodaySeconds += seconds
        account.sessionTotalSeconds += seconds
        MuseAccountStore.upsertAccount(ctx, account)
    }

    /** دقائق جلسة اليوم مع تصفير ضمني إن تغيّر التاريخ. */
    fun sessionTodaySeconds(account: MuseAccount): Long =
        if (account.sessionDayKey == dayKey(System.currentTimeMillis())) {
            account.sessionTodaySeconds
        } else {
            0L
        }

    // ---------- فحص تسرب IP ----------

    /** تصنيف نقي قابل للاختبار: تسرب إن طابق الخروج المباشر،
     * تغيّر إن اختلف عن الأساس (IP أو بلد معروفين)، وإلا سليم. */
    fun classify(
        baselineIp: String,
        baselineCountry: String,
        ip: String,
        country: String,
        directIp: String
    ): IpCheckResult {
        if (ip.isBlank()) return IpCheckResult.FAILED
        if (directIp.isNotBlank() && ip == directIp) return IpCheckResult.LEAK
        if (baselineIp.isNotBlank() && ip != baselineIp) return IpCheckResult.CHANGED
        if (baselineCountry.isNotBlank() && country.isNotBlank() &&
            country != baselineCountry
        ) {
            return IpCheckResult.CHANGED
        }
        return IpCheckResult.OK
    }

    /** IP الجهاز المباشر مع تخزين مؤقت 5 دقائق توفيراً للبيانات
     * (طلب صدى صغير، بلا أي بيانات حساب). */
    fun directIpCached(ctx: Context): String {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cachedIp = prefs.getString("directIp", "") ?: ""
        val cachedAt = prefs.getLong("directAt", 0L)
        if (cachedIp.isNotBlank() &&
            System.currentTimeMillis() - cachedAt < DIRECT_CACHE_MS
        ) {
            return cachedIp
        }
        val fresh = IpCheck.fetchDirect() ?: return cachedIp
        prefs.edit()
            .putString("directIp", fresh)
            .putLong("directAt", System.currentTimeMillis())
            .apply()
        return fresh
    }

    /** فحص كامل لحساب بروكسي: خروج عبر بروكسيه (ipinfo للبلد،
     * وipify احتياطاً للـ IP وحده) + مقارنة بالأساس والمباشر،
     * ثم تحديث آخر نتيجة والسجل (آخر 10) وحفظها. الأساس
     * يُضبط تلقائياً من أول فحص سليم إن لم يوجد. يعيد null
     * لحساب بلا بروكسي — لا فحص تسرب عندها ولا ادعاء. */
    fun runCheck(ctx: Context, slot: Int): LeakCheckOutcome? {
        val account = MuseAccountStore.findAccount(ctx, slot) ?: return null
        if (!account.useProxy) return null
        val proxy = MuseAccountStore.resolvedProxy(ctx, account)
        var ip = ""
        var country = ""
        if (proxy != null) {
            val info = IpCheck.fetchIpInfoForMuseAccount(ctx, account)
            if (info != null) {
                ip = info.ip
                country = info.country ?: ""
            } else {
                ip = IpCheck.fetchForMuseAccount(ctx, account) ?: ""
            }
        }
        val directIp = if (ip.isNotBlank()) directIpCached(ctx) else ""
        val result = classify(
            account.baselineIp, account.baselineCountry, ip, country, directIp
        )
        val now = System.currentTimeMillis()
        // إعادة تحميل قبل الحفظ حتى لا نمسح تعديلاً متزامناً.
        val fresh = MuseAccountStore.findAccount(ctx, slot) ?: account
        fresh.lastCheckAt = now
        fresh.lastCheckIp = ip
        fresh.lastCheckCountry = country
        fresh.lastCheckResult = result
        fresh.checkLog = (fresh.checkLog + IpCheckLogEntry(now, ip, country, result))
            .takeLast(MAX_LOG_ENTRIES)
        if (result == IpCheckResult.OK && fresh.baselineIp.isBlank()) {
            fresh.baselineIp = ip
            fresh.baselineCountry = country
            fresh.baselineAt = now
        }
        MuseAccountStore.upsertAccount(ctx, fresh)
        return LeakCheckOutcome(
            result = result,
            ip = ip,
            country = country,
            baselineIp = fresh.baselineIp,
            baselineCountry = fresh.baselineCountry,
            directIp = directIp
        )
    }

    /** اعتماد آخر IP مفحوص أساساً جديداً (من حوار التحذير أو
     * نموذج الحساب). */
    fun adoptBaseline(ctx: Context, slot: Int, ip: String, country: String) {
        if (ip.isBlank()) return
        val account = MuseAccountStore.findAccount(ctx, slot) ?: return
        account.baselineIp = ip
        account.baselineCountry = country
        account.baselineAt = System.currentTimeMillis()
        MuseAccountStore.upsertAccount(ctx, account)
    }

    fun lastCheckLabel(account: MuseAccount): String {
        if (!account.useProxy) return tr("بدون بروكسي — لا فحص تسرب")
        if (account.lastCheckResult == IpCheckResult.NONE ||
            account.lastCheckAt <= 0L
        ) {
            return tr("فحص IP: لم يُفحص بعد")
        }
        val time = SimpleDateFormat("MM/dd HH:mm", Locale.US)
            .format(Date(account.lastCheckAt))
        val where = when {
            account.lastCheckIp.isBlank() -> ""
            account.lastCheckCountry.isNotBlank() ->
                " • ${account.lastCheckIp} (${account.lastCheckCountry})"
            else -> " • ${account.lastCheckIp}"
        }
        return trf(
            "آخر فحص IP: %s • %s",
            ipCheckResultLabel(account.lastCheckResult),
            time
        ) + where
    }

    // ---------- الفحص الخلفي الاختياري ----------

    /** جدولة فحص خلفي كل 15 دقيقة (حد WorkManager الأدنى)
     * للحسابات المفعّلة فيه فقط، أو إلغاؤه إن لم يفعّله أي
     * حساب. يُستدعى عند حفظ حساب وفتح المدير. */
    fun scheduleBackground(ctx: Context) {
        val anyEnabled = MuseAccountStore.loadAccounts(ctx)
            .any { it.bgCheckEnabled && it.useProxy }
        val wm = WorkManager.getInstance(ctx)
        if (!anyEnabled) {
            wm.cancelUniqueWork(BACKGROUND_WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<MuseLeakCheckWorker>(
            15, TimeUnit.MINUTES
        ).setConstraints(
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
        ).build()
        wm.enqueueUniquePeriodicWork(
            BACKGROUND_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}

/** عامل الفحص الخلفي الاختياري (v2.1): كل 15 دقيقة على الأقل
 * يفحص الحسابات المفعّلة فقط، وينبّه بإشعار عربي عند تغيّر
 * IP الخروج أو تسرب محتمل. أندرويد قد يؤخره مع توفير البطارية
 * — لذلك لا نسمّيه مراقبة لحظية، والدليل يقول ذلك بصراحة. */
class MuseLeakCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val targets = MuseAccountStore.loadAccounts(ctx)
            .filter { it.bgCheckEnabled && it.useProxy }
        targets.forEach { account ->
            val outcome = runCatching {
                MuseMonitor.runCheck(ctx, account.slot)
            }.getOrNull() ?: return@forEach
            when (outcome.result) {
                IpCheckResult.LEAK -> notify(
                    ctx,
                    account.slot,
                    trf("تسرب محتمل في حساب «%s»", account.name),
                    tr("IP خروج البروكسي يطابق اتصالك المباشر — افتح المدير وافحص الحساب قبل استخدامه.")
                )
                IpCheckResult.CHANGED -> notify(
                    ctx,
                    account.slot,
                    trf("تغيّر IP خروج حساب «%s»", account.name),
                    trf(
                        "الخروج الآن %s — افتح المدير لتأكيد الأساس الجديد أو تغيير البروكسي.",
                        outcome.ip
                    )
                )
                else -> Unit
            }
        }
        return Result.success()
    }

    private fun notify(ctx: Context, slot: Int, title: String, text: String) {
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE)
                as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        tr("فحص تسرب IP لحسابات Muse"),
                        NotificationManager.IMPORTANCE_DEFAULT
                    )
                )
            }
            val intent = Intent(ctx, MainActivity::class.java)
                .putExtra("open_screen", "muse-accounts")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pending = PendingIntent.getActivity(
                ctx,
                7000 + slot,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(ctx, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(ctx)
            }
            val notification = builder
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            nm.notify(7000 + slot, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "muse_ip_checks"
    }
}
