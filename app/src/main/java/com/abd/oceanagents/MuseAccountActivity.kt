package com.abd.oceanagents

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import java.io.File

class Muse1Activity : MuseAccountActivity()
class Muse2Activity : MuseAccountActivity()
class Muse3Activity : MuseAccountActivity()
class Muse4Activity : MuseAccountActivity()
class Muse5Activity : MuseAccountActivity()
class Muse6Activity : MuseAccountActivity()
class Muse7Activity : MuseAccountActivity()
class Muse8Activity : MuseAccountActivity()
class Muse9Activity : MuseAccountActivity()
class Muse10Activity : MuseAccountActivity()
class Muse11Activity : MuseAccountActivity()
class Muse12Activity : MuseAccountActivity()

/** حامل محرك حساب Muse في عمليته (:museN) — محرك واحد لكل
 * عملية، وإعداد YAML (بروفايل + بروكسي) يُقرأ عند إنشاء المحرك
 * فقط. appliedKey يصف الإعداد الذي بُني عليه المحرك الحيّ:
 * إن تغيّر (بروكسي عُدّل، أو مسح جلسة معلّق) لا نكذب على
 * المستخدم بمحرك قديم — نقتل العملية ونعيد الفتح من المدير
 * فيُبنى محرك جديد بالإعداد الصحيح. */
internal object MuseRuntime {
    @Volatile
    var runtime: GeckoRuntime? = null

    @Volatile
    var appliedKey: String = ""
}

/** جلسة حساب Muse واحد في عملية معزولة (:museN).
 *
 * شريط علوي بزر قائمة جانبية ☰ واسم الحساب وسطر حالة IP،
 * ودرج جانبي بقائمة الحسابات وبطاقتي الدليل والاستيراد وزر
 * إضافة مثبت أسفله، وزر تحديث عائم فوق الصفحة.
 * تسجيل الدخول يدوي من المستخدم — لا حقن ولا أتمتة ولا كشط. */
open class MuseAccountActivity : ComponentActivity() {
    private var session: GeckoSession? = null
    private var relay: LocalSocksRelay? = null
    private var currentSlot = 1
    @Volatile
    private var canGoBackState = false
    /** v2.1: طابع بدء الجلسة الحيّة لقياس زمنها محلياً. */
    private var resumeStampMs = 0L
    /** v2.1: فحص IP عند العودة من الخلفية (يُسجَّل من Compose). */
    @Volatile
    var resumeCheckCallback: (() -> Unit)? = null

    override fun onResume() {
        super.onResume()
        resumeStampMs = System.currentTimeMillis()
        resumeCheckCallback?.invoke()
    }

    override fun onPause() {
        if (resumeStampMs > 0L) {
            MuseMonitor.accumulateSessionTime(
                this, currentSlot, System.currentTimeMillis() - resumeStampMs
            )
            resumeStampMs = 0L
        }
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(applicationContext)
        val ctx = this
        val slot = intent.getIntExtra("muse_slot", 1)
        currentSlot = slot
        val account = MuseAccountStore.findAccount(ctx, slot)
        if (account == null) {
            finish()
            return
        }
        MuseAccountStore.touchOpened(ctx, slot)
        OceanPrefs.load(ctx)
        val appSettings = AppSettings.load(ctx)
        // isSystemInDarkTheme دالة @Composable — هنا خارج
        // التركيب، فنقرأ وضع النظام من الموارد مباشرة.
        val systemDark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val darkTheme = when (appSettings.theme) {
            "dark" -> true
            "light" -> false
            else -> systemDark
        }

        // مسح جلسة معلّق (طُلب والحساب مفتوح): يُنفَّذ الآن قبل
        // أي محرك. إن كان محرك حيّ في العملية فهو مربوط
        // بالبروفايل القديم — نقتل العملية ونعيد الفتح من
        // المدير، وعند الفتح التالي لا محرك حيّ فيُمسح نظيفاً.
        val pendingClear = MuseAccountStore.hasPendingClear(ctx, slot)
        if (pendingClear && MuseRuntime.runtime != null) {
            startActivity(
                Intent(ctx, MainActivity::class.java)
                    .putExtra("reopen_muse_slot", slot)
            )
            android.os.Process.killProcess(android.os.Process.myPid())
            return
        }
        if (pendingClear) {
            MuseAccountStore.consumePendingClear(ctx, slot)
            MuseAccountStore.wipeProfile(ctx, slot)
        }

        val proxy = MuseAccountStore.resolvedProxy(ctx, account)
        val proxyMissing = account.useProxy && proxy == null
        // مفتاح الإعداد المطلوب — بلا كلمة المرور نصاً (بصمة فقط).
        val desiredKey = buildString {
            append(slot)
            append('|')
            if (proxy == null) append("direct")
            else {
                append(proxy.host).append(':').append(proxy.port)
                append(':').append(proxy.user)
                append(':').append(proxy.pass.hashCode())
            }
        }
        // محرك حيّ بإعداد مختلف (عُدّل البروكسي والحساب مفتوح):
        // YAML لا يُعاد قراءته، فالحل الصادق إعادة تشغيل العملية.
        if (MuseRuntime.runtime != null && MuseRuntime.appliedKey != desiredKey) {
            startActivity(
                Intent(ctx, MainActivity::class.java)
                    .putExtra("reopen_muse_slot", slot)
            )
            android.os.Process.killProcess(android.os.Process.myPid())
            return
        }

        if (proxyMissing) {
            setContent {
                FirefoxTheme(darkTheme = darkTheme, textScale = 1f) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            trf("حساب «%s»", account.name),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            tr("هذا الحساب مضبوط على بروكسي لكن البروكسي المرتبط به لم يعد موجوداً. لن نفتح الجلسة مباشرة بلا بروكسي بصمت — عدّل الحساب من القائمة واختر بروكسياً آخر أو أوقف مفتاح البروكسي."),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(onClick = {
                            startActivity(
                                Intent(ctx, MainActivity::class.java)
                                    .putExtra("open_screen", "muse-accounts")
                                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            )
                            finish()
                        }) { Text(tr("فتح قائمة الحسابات")) }
                        OutlinedButton(onClick = { finish() }) {
                            Text(tr("رجوع"))
                        }
                    }
                }
            }
            return
        }

        // بروكسي بمصادقة: مرحّل محلي يحقن user:pass (Gecko لا
        // يعرفها) ويُوجَّه المحرك إلى 127.0.0.1:منفذ_المرحّل —
        // نفس آلية تبويبات SOCKS5. إن فشل المرحّل لا نفتح
        // مباشرة بصمت: شاشة خطأ صادقة.
        var relayPort: Int? = null
        if (proxy != null && proxy.user.isNotBlank()) {
            val r = LocalSocksRelay(
                service = null,
                upstreamHost = proxy.host,
                upstreamPort = proxy.port,
                upstreamUser = proxy.user,
                upstreamPass = proxy.pass,
                onProtectionFallback = {}
            )
            val started = runCatching { r.start(); true }.getOrDefault(false)
            if (!started) {
                runCatching { r.stop() }
                setContent {
                    FirefoxTheme(darkTheme = darkTheme, textScale = 1f) {
                        Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                trf("حساب «%s»", account.name),
                                style = MaterialTheme.typography.headlineSmall
                            )
                            Text(
                                tr("تعذّر تشغيل مرحّل البروكسي المحلي لهذا الحساب، فلن نفتح جلسته مباشرة بلا بروكسي بصمت. أعد المحاولة، وإن تكرر افحص البروكسي من قائمة الاستيراد."),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Button(onClick = {
                                startActivity(
                                    Intent(ctx, MainActivity::class.java)
                                        .putExtra("reopen_muse_slot", slot)
                                )
                                android.os.Process.killProcess(android.os.Process.myPid())
                            }) { Text(tr("إعادة المحاولة")) }
                            OutlinedButton(onClick = { finish() }) { Text(tr("رجوع")) }
                        }
                    }
                }
                return
            }
            relay = r
            relayPort = r.tcpPort
            MuseAccountStore.writeRelayPort(ctx, slot, r.tcpPort)
        }

        val profileDir = MuseAccountStore.profileDir(ctx, slot).apply { mkdirs() }
        val cfgFile = MuseAccountStore.configFile(ctx, slot)
        val opts = FirefoxOptions.load(applicationContext)
        cfgFile.writeText(buildMuseYaml(profileDir, opts, proxy, relayPort))

        val settings = GeckoRuntimeSettings.Builder()
            .configFilePath(cfgFile.absolutePath)
            .build()
        val runtimeResult = runCatching {
            MuseRuntime.runtime ?: GeckoRuntime.create(applicationContext, settings)
                .also {
                    MuseRuntime.runtime = it
                    MuseRuntime.appliedKey = desiredKey
                }
        }
        val runtime = runtimeResult.getOrElse { err ->
            CrashLog.record(ctx, "muse-engine-create-failed", err)
            setContent {
                FirefoxTheme(darkTheme = darkTheme, textScale = 1f) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            tr("تعذّر تشغيل محرك الحساب"),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            tr("لم يبدأ محرك فايرفوكس لهذا الحساب. جرّب إعادة فتحه — فإن تكرر، صوّر بطاقة «آخر خطأ» في الشاشة الرئيسية وأرسلها."),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(onClick = {
                            startActivity(
                                Intent(ctx, MainActivity::class.java)
                                    .putExtra("reopen_muse_slot", slot)
                            )
                            android.os.Process.killProcess(android.os.Process.myPid())
                        }) { Text(tr("إعادة فتح الحساب")) }
                        OutlinedButton(onClick = { finish() }) { Text(tr("رجوع")) }
                    }
                }
            }
            return
        }

        // جلسة غير خاصة دائماً — جلسة الحساب يجب أن تبقى بعد
        // إغلاق التطبيق، فلا يفرض عليها وضع التصفح الخاص العام.
        val s = GeckoSession(
            GeckoSessionSettings.Builder()
                .useTrackingProtection(opts.trackingProtection)
                .allowJavascript(true)
                .usePrivateMode(false)
                .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
                .build()
        )
        session = s
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                canGoBackState = canGoBack
            }
        }
        s.open(runtime)
        // v2.1: حساب بروكسي لا يحمّل muse.ai قبل فحص IP
        // الخروج ومقارنته بالأساس (بوابة في Compose أدناه).
        // حساب مباشر يحمّل فوراً — لا فحص تسرب له ولا ادعاء.
        MuseMonitor.applyDueResets(ctx)
        if (!account.useProxy) {
            s.loadUri(accountStartUrl(account))
        }

        // زر رجوع النظام: داخل الصفحة أولاً، وإلا رجوع للمدير
        // (داخل التطبيق) — لا خروج من التطبيق من جلسة حساب.
        onBackPressedDispatcher.addCallback(this,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (canGoBackState) s.goBack() else finish()
                }
            })

        setContent {
            FirefoxTheme(darkTheme = darkTheme, textScale = 1f) {
                val drawerState = rememberDrawerState(DrawerValue.Closed)
                val scope = rememberCoroutineScope()
                var exitIp by remember { mutableStateOf("…") }
                var showGuide by remember { mutableStateOf(false) }
                var drawerSearch by remember { mutableStateOf("") }
                // v2.1 بوابة فحص IP قبل الفتح + تحذيرات أثناء الجلسة.
                var gatePassed by remember { mutableStateOf(!account.useProxy) }
                var gateChecking by remember { mutableStateOf(account.useProxy) }
                var gateOutcome by remember { mutableStateOf<LeakCheckOutcome?>(null) }
                var sessionOutcome by remember {
                    mutableStateOf<LeakCheckOutcome?>(null)
                }
                var failBanner by remember { mutableStateOf("") }
                var lastCheckRunAt by remember { mutableStateOf(0L) }
                val accounts = remember(drawerState.isOpen) {
                    MuseAccountStore.loadAccounts(ctx)
                }
                val freshAccount = accounts.firstOrNull { it.slot == slot } ?: account

                fun loadHome() {
                    if (!gatePassed) {
                        gatePassed = true
                        s.loadUri(accountStartUrl(account))
                    }
                }

                fun handleOutcome(outcome: LeakCheckOutcome?, preOpen: Boolean) {
                    if (outcome == null) {
                        if (preOpen) loadHome()
                        return
                    }
                    exitIp = outcome.ip.ifBlank { "—" }
                    when (outcome.result) {
                        IpCheckResult.OK -> {
                            failBanner = ""
                            if (preOpen) loadHome()
                        }
                        IpCheckResult.CHANGED, IpCheckResult.LEAK -> {
                            if (preOpen) gateOutcome = outcome
                            else sessionOutcome = outcome
                        }
                        IpCheckResult.FAILED -> {
                            if (preOpen) {
                                gateOutcome = outcome
                            } else {
                                failBanner = tr(
                                    "فشل فحص IP الدوري — قد يكون البروكسي متوقفاً. الصفحة ما زالت عبر بروكسي الحساب، لا اتصال مباشر صامت."
                                )
                            }
                        }
                        IpCheckResult.NONE -> if (preOpen) loadHome()
                    }
                }

                fun runCheckNow(preOpen: Boolean, force: Boolean = false) {
                    if (!account.useProxy) return
                    val now = System.currentTimeMillis()
                    if (!force && now - lastCheckRunAt < 60_000L) return
                    lastCheckRunAt = now
                    if (preOpen) gateChecking = true
                    scope.launch(Dispatchers.IO) {
                        val outcome = MuseMonitor.runCheck(ctx, slot)
                        withContext(Dispatchers.Main) {
                            gateChecking = false
                            handleOutcome(outcome, preOpen)
                        }
                    }
                }

                val checkIp: () -> Unit = {
                    if (account.useProxy) {
                        exitIp = "…"
                        runCheckNow(preOpen = false, force = true)
                    } else {
                        exitIp = "…"
                        scope.launch(Dispatchers.IO) {
                            val ip = IpCheck.fetchForMuseAccount(ctx, account) ?: "—"
                            withContext(Dispatchers.Main) { exitIp = ip }
                        }
                    }
                }
                LaunchedEffect(slot) {
                    if (account.useProxy) {
                        runCheckNow(preOpen = true, force = true)
                    } else {
                        checkIp()
                    }
                    // فحص دوري كل 5 دقائق أثناء حياة الجلسة.
                    while (true) {
                        kotlinx.coroutines.delay(5L * 60L * 1000L)
                        if (gatePassed) runCheckNow(preOpen = false)
                    }
                }
                // فحص عند العودة من الخلفية (مع منع التكرار 60 ثانية).
                LaunchedEffect(slot) {
                    resumeCheckCallback = {
                        if (gatePassed) runCheckNow(preOpen = false)
                    }
                }

                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        ModalDrawerSheet(Modifier.width(320.dp)) {
                            Column(
                                Modifier.fillMaxSize().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OceanHeroHeader(
                                    title = "Ocean Agents",
                                    subtitle = tr("محيط الوكلاء — حسابات Muse"),
                                    tagline = tr("قائمة الحسابات — جلسة وبروكسي معزولان لكل حساب"),
                                    compact = true
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Card(
                                        Modifier.weight(1f).clickable {
                                            scope.launch { drawerState.close() }
                                            showGuide = true
                                        }
                                    ) {
                                        Column(
                                            Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Filled.MenuBook, contentDescription = null)
                                            Text(
                                                tr("دليل الاستخدام"),
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                        }
                                    }
                                    Card(
                                        Modifier.weight(1f).clickable {
                                            startActivity(
                                                Intent(ctx, MainActivity::class.java)
                                                    .putExtra("open_screen", "muse-accounts")
                                                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                            )
                                        }
                                    ) {
                                        Column(
                                            Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Filled.UploadFile, contentDescription = null)
                                            Text(
                                                tr("استيراد بروكسيات (TXT)"),
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Text(
                                                "host:port:user:pass",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = drawerSearch,
                                    onValueChange = { drawerSearch = it },
                                    singleLine = true,
                                    leadingIcon = {
                                        Icon(Icons.Filled.Search, contentDescription = null)
                                    },
                                    label = { Text(tr("بحث بالاسم أو البريد أو الملاحظة أو الوسم")) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Column(
                                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val drawerQuery = drawerSearch.trim().lowercase()
                                    accounts.filter { other ->
                                        drawerQuery.isEmpty() ||
                                            other.name.lowercase().contains(drawerQuery) ||
                                            other.email.lowercase().contains(drawerQuery) ||
                                            other.note.lowercase().contains(drawerQuery) ||
                                            other.tags.any {
                                                it.lowercase().contains(drawerQuery)
                                            } ||
                                            platformLabel(other).lowercase()
                                                .contains(drawerQuery)
                                    }.forEach { other ->
                                        Card(
                                            Modifier.fillMaxWidth().clickable {
                                                if (other.slot != slot) {
                                                    openMuseAccount(ctx, other.slot)
                                                    finish()
                                                } else {
                                                    scope.launch { drawerState.close() }
                                                }
                                            }
                                        ) {
                                            Column(
                                                Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment
                                                        .CenterVertically,
                                                    horizontalArrangement =
                                                        Arrangement.spacedBy(8.dp)
                                                ) {
                                                    AccountAvatar(other, 36)
                                                    Column(Modifier.weight(1f)) {
                                                        Text(
                                                            other.name +
                                                                if (other.slot == slot) {
                                                                    " • " + tr("الحالي")
                                                                } else "",
                                                            style = MaterialTheme
                                                                .typography.titleMedium
                                                        )
                                                        Text(
                                                            platformLabel(other),
                                                            style = MaterialTheme
                                                                .typography.bodySmall
                                                        )
                                                    }
                                                }
                                                AccountTagChips(other.tags)
                                                AccountStatusChip(other.status)
                                                redemptionCountdown(
                                                    other,
                                                    System.currentTimeMillis()
                                                )?.let { countdown ->
                                                    Text(
                                                        countdown.text,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = countdownColor(countdown.level)
                                                    )
                                                }
                                                Text(
                                                    museProxyStatusLabel(ctx, other),
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                                Text(
                                                    trf(
                                                        "الاستعمال اليدوي: %s٪",
                                                        other.usagePercent.toString()
                                                    ) + MuseMonitor.usageWarningText(other)
                                                        ?.let { " • $it" }.orEmpty(),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MuseMonitor.usageColor(other)
                                                )
                                                Text(
                                                    MuseMonitor.lastCheckLabel(other),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (other.useProxy) {
                                                        ipCheckResultColor(
                                                            other.lastCheckResult
                                                        )
                                                    } else {
                                                        MaterialTheme.colorScheme
                                                            .onSurfaceVariant
                                                    }
                                                )
                                                Text(
                                                    museLastOpenedLabel(other),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                                Button(
                                    onClick = {
                                        startActivity(
                                            Intent(ctx, MainActivity::class.java)
                                                .putExtra("open_screen", "muse-accounts")
                                                .putExtra("muse_create", true)
                                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth().height(52.dp)
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null)
                                    Text(
                                        tr("إضافة حساب"),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                            }
                        }
                    }
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(OceanPalette.accentGradient)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(onClick = {
                                    scope.launch { drawerState.open() }
                                }) {
                                    Icon(
                                        Icons.Filled.Menu,
                                        contentDescription = tr("قائمة الحسابات"),
                                        tint = androidx.compose.ui.graphics.Color.White
                                    )
                                }
                                AccountAvatar(freshAccount, 36)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        account.name,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = androidx.compose.ui.graphics.Color.White
                                    )
                                    Text(
                                        platformLabel(freshAccount),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = androidx.compose.ui.graphics.Color
                                            .White.copy(alpha = 0.85f)
                                    )
                                }
                                IconButton(onClick = { s.reload() }) {
                                    Icon(
                                        Icons.Filled.Refresh,
                                        contentDescription = tr("تحديث الصفحة"),
                                        tint = androidx.compose.ui.graphics.Color.White
                                    )
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val vpnOn = UnderwaterState.read(ctx).vpnStatus == "connected"
                                Text(
                                    trf("IP: %s — %s", exitIp, museProxyStatusLabel(ctx, account)) +
                                        if (vpnOn && !account.useProxy) {
                                            " • " + tr("VPN التطبيق يعمل")
                                        } else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { checkIp() }) {
                                    Text(tr("فحص IP"))
                                }
                            }
                            Text(
                                MuseMonitor.lastCheckLabel(freshAccount) +
                                    MuseMonitor.usageWarningText(freshAccount)
                                        ?.let { " • $it" }.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (account.useProxy) {
                                    ipCheckResultColor(freshAccount.lastCheckResult)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            if (failBanner.isNotEmpty()) {
                                Text(
                                    failBanner,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                            AndroidView(
                                factory = { c -> GeckoView(c).also { it.setSession(s) } },
                                modifier = Modifier.fillMaxWidth().weight(1f)
                            )
                        }
                        FloatingActionButton(
                            onClick = { s.reload() },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(16.dp)
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = tr("تحديث الصفحة")
                            )
                        }
                    }
                }
                // v2.1: شاشة انتظار فحص ما قبل الفتح — muse.ai
                // لا يُحمَّل قبل نتيجة الفحص أو قرار المستخدم.
                if (gateChecking && !gatePassed) {
                    Box(
                        Modifier.fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator()
                            Text(
                                trf("حساب «%s»", account.name),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                tr("جارٍ فحص IP الخروج عبر بروكسي الحساب قبل فتح المنصة…"),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            OutlinedButton(onClick = { finish() }) {
                                Text(tr("إلغاء"))
                            }
                        }
                    }
                }
                gateOutcome?.let { outcome ->
                    LeakWarningDialog(
                        outcome = outcome,
                        preOpen = true,
                        onAdoptBaseline = {
                            MuseMonitor.adoptBaseline(
                                ctx, slot, outcome.ip, outcome.country
                            )
                            gateOutcome = null
                            loadHome()
                        },
                        onContinue = {
                            gateOutcome = null
                            loadHome()
                        },
                        onRetry = {
                            gateOutcome = null
                            runCheckNow(preOpen = true, force = true)
                        },
                        onClose = { finish() }
                    )
                }
                sessionOutcome?.let { outcome ->
                    LeakWarningDialog(
                        outcome = outcome,
                        preOpen = false,
                        onAdoptBaseline = {
                            MuseMonitor.adoptBaseline(
                                ctx, slot, outcome.ip, outcome.country
                            )
                            sessionOutcome = null
                        },
                        onContinue = { sessionOutcome = null },
                        onRetry = {
                            sessionOutcome = null
                            runCheckNow(preOpen = false, force = true)
                        },
                        onClose = { finish() }
                    )
                }
                if (showGuide) {
                    MuseGuideDialog(onDismiss = { showGuide = false })
                }
            }
        }
    }

    override fun onDestroy() {
        runCatching { session?.close() }
        session = null
        runCatching { relay?.stop() }
        relay = null
        MuseAccountStore.deleteRelayPort(this, currentSlot)
        if (MuseRuntime.runtime != null) {
            runCatching { MuseRuntime.runtime?.shutdown() }
            MuseRuntime.runtime = null
            MuseRuntime.appliedKey = ""
        }
        super.onDestroy()
    }
}

/** YAML محرك حساب Muse: بروفايله الدائم + بروكسيه وحده.
 * كوكيز الطرف الثالث مسموحة هنا (cookieBehavior 0) حتى لا
 * ينكسر تسجيل دخول Google داخل muse.ai — العزل بين
 * الحسابات يأتي من البروفايل المنفصل، لا من حجب الكوكيز. */
internal fun buildMuseYaml(
    profileDir: File,
    opts: FirefoxOptions,
    proxy: MuseProxy?,
    relayPort: Int?
): String {
    val lines = mutableListOf(
        "args:",
        "  - --profile",
        "  - \"${profileDir.absolutePath}\"",
        "prefs:"
    )
    if (proxy != null) {
        val host = if (relayPort != null) "127.0.0.1" else proxy.host
        val port = relayPort ?: proxy.port
        lines += "  network.proxy.type: 1"
        lines += "  network.proxy.socks: \"$host\""
        lines += "  network.proxy.socks_port: $port"
        lines += "  network.proxy.socks_version: 5"
        lines += "  network.proxy.socks_remote_dns: true"
    } else {
        lines += "  network.proxy.type: 0"
    }
    lines += "  network.proxy.no_proxies_on: \"localhost, 127.0.0.1\""
    lines += opts.copy(rejectThirdPartyCookies = false).toYamlLines()
    lines += "  intl.accept_languages: \"ar, en-US, en\""
    return lines.joinToString("\n")
}

/** حوار تحذير فحص IP (v2.1) قبل الفتح أو أثناء الجلسة.
 * زر الرجوع/الإغلاق الخارجي: تسرب أو فشل قبل الفتح = إغلاق
 * الجلسة (لا متابعة صامتة)، وتغيّر = متابعة دون تحديث الأساس. */
@androidx.compose.runtime.Composable
internal fun LeakWarningDialog(
    outcome: LeakCheckOutcome,
    preOpen: Boolean,
    onAdoptBaseline: () -> Unit,
    onContinue: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit
) {
    val dismiss = {
        when (outcome.result) {
            IpCheckResult.CHANGED -> onContinue()
            else -> onClose()
        }
    }
    val title = when (outcome.result) {
        IpCheckResult.LEAK -> tr("تسرب محتمل: IP الخروج يطابق اتصالك المباشر")
        IpCheckResult.CHANGED -> tr("تغيّر IP الخروج عن الأساس المتوقع")
        else -> tr("فشل فحص IP الخروج")
    }
    val body = when (outcome.result) {
        IpCheckResult.LEAK -> trf(
            "IP خروج البروكسي الآن %s وهو نفسه IP اتصال جهازك المباشر. قد يعني أن البروكسي لا يخفي عنوانك. لن تُفتح الجلسة إلا باختيارك الصريح.",
            outcome.ip
        )
        IpCheckResult.CHANGED -> trf(
            "الأساس المتوقع: %s%s — الخروج الآن: %s%s. قد يكون تبدّلاً طبيعياً من مزود البروكسي أو بروكسي مختلفاً عن قصدك.",
            outcome.baselineIp,
            if (outcome.baselineCountry.isNotBlank()) {
                " (${outcome.baselineCountry})"
            } else "",
            outcome.ip,
            if (outcome.country.isNotBlank()) " (${outcome.country})" else ""
        )
        else -> tr(
            "لم يُعد البروكسي IP خروج (قد يكون متوقفاً أو بياناته خاطئة). لن نفتح الجلسة مباشرة بلا بروكسي بصمت — أعد الفحص أو أغلق. المتابعة رغم الفشل تبقي الصفحة عبر بروكسي الحساب، لكن بلا تحقق."
        )
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(body, style = MaterialTheme.typography.bodyMedium)
                if (outcome.result == IpCheckResult.CHANGED) {
                    TextButton(onClick = onAdoptBaseline) {
                        Text(tr("متابعة وتحديث الأساس"))
                    }
                    TextButton(onClick = onContinue) {
                        Text(tr("متابعة دون تحديث الأساس"))
                    }
                }
                if (outcome.result == IpCheckResult.FAILED) {
                    TextButton(onClick = onRetry) { Text(tr("إعادة الفحص")) }
                    TextButton(onClick = onContinue) {
                        Text(tr("المتابعة رغم فشل الفحص"))
                    }
                }
                if (outcome.result == IpCheckResult.LEAK) {
                    TextButton(onClick = onContinue) {
                        Text(tr("متابعة رغم التحذير"))
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onClose) {
                Text(if (preOpen) tr("إلغاء وعدم الفتح") else tr("إغلاق الجلسة"))
            }
        }
    )
}
