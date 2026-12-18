package com.abd.oceanagents

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
        s.loadUri(MUSE_HOME_URL)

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
                val accounts = remember {
                    MuseAccountStore.loadAccounts(ctx)
                }
                val checkIp: () -> Unit = {
                    exitIp = "…"
                    scope.launch(Dispatchers.IO) {
                        val ip = IpCheck.fetchForMuseAccount(ctx, account) ?: "—"
                        withContext(Dispatchers.Main) { exitIp = ip }
                    }
                }
                LaunchedEffect(slot) { checkIp() }

                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        ModalDrawerSheet(Modifier.width(320.dp)) {
                            Column(
                                Modifier.fillMaxSize().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        tr("حسابات Muse"),
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                    Text(
                                        tr("قائمة الحسابات — جلسة وبروكسي معزولان لكل حساب"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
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
                                    label = { Text(tr("بحث بالاسم أو البريد أو الملاحظة")) },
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
                                            other.note.lowercase().contains(drawerQuery)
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
                                                Text(
                                                    other.name +
                                                        if (other.slot == slot) {
                                                            " • " + tr("الحالي")
                                                        } else "",
                                                    style = MaterialTheme.typography.titleMedium
                                                )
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
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(onClick = {
                                    scope.launch { drawerState.open() }
                                }) {
                                    Icon(
                                        Icons.Filled.Menu,
                                        contentDescription = tr("قائمة الحسابات")
                                    )
                                }
                                Text(
                                    account.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { s.reload() }) {
                                    Icon(
                                        Icons.Filled.Refresh,
                                        contentDescription = tr("تحديث الصفحة")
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
