package com.abd.oceanagents

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tim.basevpn.state.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

/** قسم محركات VPN داخل بطاقة VPN في المدير (v1.5).
 * نفق واحد فقط على الجهاز: تشغيل أي محرك يوقف الآخرين تلقائياً. */
@Composable
fun VpnEnginesSection(
    ctx: Context,
    scope: CoroutineScope,
    onNeedPermission: (Intent) -> Unit,
    onOpenFreeServers: () -> Unit,
    onOpenMysterium: () -> Unit,
    pickWgFile: () -> Unit,
    // v1.4: فتح رابط في تبويب جديد + مستشار VPN + تحديث التبويبات.
    onOpenUrl: (String) -> Unit = {},
    onOpenAdvisor: () -> Unit = {},
    onTabsChanged: () -> Unit = {}
) {
    // تحديث دوري كل ثانيتين لحالة tun2socks (تُكتب من الخدمة
    // في متغيرات متطايرة لا تُعيد التركيب وحدها).
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            // v1.7: مصالحة حالة VPN المحفوظة مع النفق الحقيقي
            // (إصلاح خلل v1.3 — ملف قديم يقول «متصل» ونفق ميت).
            VpnEngineController.reconcileState(ctx)
            tick++
        }
    }
    @Suppress("UNUSED_VARIABLE")
    val tickNow = tick
    val shared = UnderwaterState.read(ctx)
    val engineOwner = vpnEngineLabelOf(shared.vpnEngine)

    Divider()
    Text("محركات VPN — نفق واحد فقط", style = MaterialTheme.typography.titleMedium)
    Text(
        "النفق الحالي: $engineOwner" +
            if (shared.vpnStatus == "connected") " — ${shared.vpnServer} (IP: ${shared.vpnIp.ifEmpty { "—" }})" else "",
        style = MaterialTheme.typography.bodyMedium
    )
    Text(
        "تشغيل أي محرك يوقف المحرك الآخر تلقائياً — أندرويد يسمح " +
            "بنفق واحد على الجهاز. والـ Kill Switch يغطي كل المحركات.",
        style = MaterialTheme.typography.bodySmall
    )
    // v1.7: نطاق كل محرك بصراحة — التطبيق فقط افتراضياً،
    // وOpenVPN استثناء موثّق (مكتبته لا تطبّق القصر).
    Text(
        tr("نطاق VPN: التطبيق فقط في WARP وWireGuard وSOCKS5 عبر tun2socks وMysterium — بقية تطبيقات الجهاز تبقى على اتصالها المباشر. الاستثناء الوحيد OpenVPN أدناه."),
        style = MaterialTheme.typography.bodySmall
    )
    Text(
        tr("حدّ أندرويد باقٍ: فتحة VPN واحدة في النظام — تظهر أيقونة المفتاح أثناء النفق، وتشغيله يقطع أي تطبيق VPN آخر يعمل."),
        style = MaterialTheme.typography.bodySmall
    )

    // ---- الخوادم المجانية (v1.6: في الأعلى ليكون ظاهراً دون تمرير) ----
    Button(
        onClick = onOpenFreeServers,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Filled.Public, contentDescription = null, modifier = Modifier.size(18.dp))
        Text("جلب خوادم مجانية")
    }
    Text(
        "يجلب قائمة VPNGate OpenVPN + بروكسيات SOCKS5 مجانية " +
            "ويفحصها قبل عرضها — الجلب يدوي فقط بهذا الزر.",
        style = MaterialTheme.typography.bodySmall
    )

    // v1.4: مستشار VPN (dest 27) + بطاقة Webshare المجاني.
    OutlinedButton(
        onClick = onOpenAdvisor,
        modifier = Modifier.fillMaxWidth()
    ) { Text(tr("مستشار VPN")) }
    WebshareCard(ctx = ctx, onOpenUrl = onOpenUrl, onTabsChanged = onTabsChanged)

    // ---- OpenVPN (موجود) ----
    val ovpnLine = when (VpnController.state) {
        ConnectionState.CONNECTED -> "متصل"
        ConnectionState.CONNECTING, ConnectionState.READYFORCONNECT -> "جارٍ الاتصال…"
        else -> "غير متصل"
    }
    FirefoxMenuRow(
        icon = Icons.Filled.Shield,
        title = "OpenVPN — VPNGate",
        subtitle = "الحالة: $ovpnLine — الأزرار أعلاه (اتصال/قطع/تدوير)",
        onClick = null
    )
    Text(
        tr("تنبيه النطاق: OpenVPN (VPNGate واليدوي) يعمل على الجهاز كاملاً حالياً — مكتبته لا تطبّق قصر التطبيقات رغم تمرير حزمة التطبيق لها. لنطاق التطبيق فقط استخدم WARP أو WireGuard أو tun2socks."),
        style = MaterialTheme.typography.bodySmall
    )

    // ---- WireGuard ----
    Divider()
    Text("WireGuard", style = MaterialTheme.typography.titleMedium)
    val wgLine = when (WireGuardEngine.status) {
        "connected" -> "متصل عبر «${WireGuardEngine.serverName}»"
        "connecting" -> "جارٍ الاتصال…"
        "error" -> "خطأ: ${WireGuardEngine.lastError}"
        else -> "غير متصل"
    }
    Text(wgLine, style = MaterialTheme.typography.bodyMedium)
    if (WireGuardEngine.lastWarning.isNotEmpty()) {
        Text(trf("تنبيه: %s", tr(WireGuardEngine.lastWarning)), style = MaterialTheme.typography.bodySmall)
    }
    if (WireGuardEngine.importMessage.isNotEmpty()) {
        Text(WireGuardEngine.importMessage, style = MaterialTheme.typography.bodySmall)
    }
    var wgVersion by remember { mutableStateOf(0) }
    // v1.5: إعداد "warp" يُدار من بطاقة WARP وحدها — يُستثنى من
    // قائمة الإعدادات اليدوية القابلة للحذف.
    val wgConfigs = remember(wgVersion) {
        WireGuardEngine.listConfigs(ctx).filter { it.name != "warp" }
    }
    if (wgConfigs.isEmpty()) {
        Text("لا توجد إعدادات WireGuard محفوظة بعد.", style = MaterialTheme.typography.bodySmall)
    }
    wgConfigs.forEach { cfg ->
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(cfg.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (WireGuardEngine.status == "connected" && WireGuardEngine.serverName == cfg.name) {
                OutlinedButton(onClick = {
                    WireGuardEngine.disconnect()
                    VpnEngineController.markStopped(ctx)
                }) { Text("قطع") }
            } else {
                Button(onClick = {
                    WireGuardEngine.connect(ctx, cfg.name, onNeedPermission)
                }) { Text("اتصال") }
            }
            OutlinedButton(onClick = {
                WireGuardEngine.deleteConfig(ctx, cfg.name)
                wgVersion++
            }) { Text("حذف") }
        }
    }
    var showWgPaste by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = pickWgFile) { Text("استيراد ملف ‎.conf") }
        OutlinedButton(onClick = { showWgPaste = true }) { Text("لصق إعداد") }
    }
    Text(
        tr("بلا ملف .conf من مزوّد؟ جرّب بطاقة WARP أدناه — نفق WireGuard مجاني بلا حساب يُفعَّل بنقرة واحدة. والمواقع التي تعد بإعدادات مجانية تطلب تحققاً بشرياً أو حساباً مدفوعاً، لذلك لا يوجد زر جلب هنا."),
        style = MaterialTheme.typography.bodySmall
    )
    if (showWgPaste) {
        var pasteName by remember { mutableStateOf("") }
        var pasteText by remember { mutableStateOf("") }
        var pasteError by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showWgPaste = false },
            title = { Text("لصق إعداد WireGuard") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pasteName,
                        onValueChange = { pasteName = it },
                        label = { Text("اسم الإعداد") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        label = { Text("نص ‎.conf كاملاً") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 6
                    )
                    if (pasteError.isNotEmpty()) Text(pasteError, style = MaterialTheme.typography.bodySmall)
                    Text(
                        tr("عند الاتصال تُزال قوائم التطبيقات من الإعداد ويُحقن IncludedApplications = com.abd.oceanagents وحده — فيمر عبر النفق هذا التطبيق فقط، وبقية التطبيقات مباشرة. وإن غاب DNS يُحقن 1.1.1.1."),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val err = WireGuardEngine.saveConfig(ctx, pasteName, pasteText)
                    if (err == null) {
                        WireGuardEngine.importMessage = "تم حفظ الإعداد «${pasteName.trim()}»"
                        wgVersion++
                        showWgPaste = false
                    } else {
                        pasteError = err
                    }
                }) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { showWgPaste = false }) { Text("إلغاء") }
            }
        )
    }

    // ---- WARP المدمج (v1.5) ----
    Divider()
    WarpCard(ctx = ctx, onNeedPermission = onNeedPermission)

    // ---- tun2socks / SOCKS5 ----
    Divider()
    Text("SOCKS5 عبر tun2socks", style = MaterialTheme.typography.titleMedium)
    Text(
        tr("النطاق: هذا التطبيق فقط — بقية تطبيقات الجهاز على اتصالها المباشر."),
        style = MaterialTheme.typography.bodySmall
    )
    val prefs = remember {
        ctx.getSharedPreferences("tun2socks_last", Context.MODE_PRIVATE)
    }
    var tsHost by remember { mutableStateOf(prefs.getString("host", "") ?: "") }
    var tsPort by remember { mutableStateOf(prefs.getString("port", "1080") ?: "1080") }
    var tsUser by remember { mutableStateOf(prefs.getString("user", "") ?: "") }
    var tsPass by remember { mutableStateOf(prefs.getString("pass", "") ?: "") }
    val tsRunning = UnderwaterVpnService.running
    Text(
        if (tsRunning) "متصل عبر ${UnderwaterVpnService.currentServer}"
        else if (shared.vpnEngine == "tun2socks" && shared.vpnStatus == "connecting") "جارٍ بناء النفق…"
        else "غير متصل",
        style = MaterialTheme.typography.bodyMedium
    )
    if (UnderwaterVpnService.lastError.isNotEmpty()) {
        Text("آخر خطأ: ${UnderwaterVpnService.lastError}", style = MaterialTheme.typography.bodySmall)
    }
    if (UnderwaterVpnService.protectionFallback) {
        Text(
            "تحذير: فشلت حماية protect() لبعض المقابس فرُبطت بالشبكة " +
                "النشطة بدلاً من ذلك — النفق يعمل لكن راقب IP الظاهر.",
            style = MaterialTheme.typography.bodySmall
        )
    }
    if (UnderwaterVpnService.udpUnsupported) {
        Text(
            "ملاحظة: البروكسي البعيد رفض UDP ASSOCIATE — UDP/QUIC " +
                "لا يعمل عبر هذا البروكسي، وTCP يعمل.",
            style = MaterialTheme.typography.bodySmall
        )
    }
    OutlinedTextField(
        value = tsHost,
        onValueChange = { tsHost = it },
        label = { Text("مضيف SOCKS5 (IP أو نطاق)") },
        modifier = Modifier.fillMaxWidth()
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = tsPort,
            onValueChange = { tsPort = it.filter { c -> c.isDigit() }.take(5) },
            label = { Text("المنفذ") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = tsUser,
            onValueChange = { tsUser = it },
            label = { Text("المستخدم (اختياري)") },
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = tsPass,
            onValueChange = { tsPass = it },
            label = { Text("كلمة السر (اختياري)") },
            modifier = Modifier.weight(1f)
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                val port = tsPort.toIntOrNull() ?: 1080
                prefs.edit()
                    .putString("host", tsHost)
                    .putString("port", tsPort)
                    .putString("user", tsUser)
                    .putString("pass", tsPass)
                    .apply()
                VpnEngineController.connectTun2Socks(ctx, tsHost.trim(), port, tsUser, tsPass, onNeedPermission)
            },
            enabled = tsHost.isNotBlank() && !tsRunning
        ) { Text("اتصال عبر tun2socks") }
        OutlinedButton(
            onClick = { VpnEngineController.stopTun2SocksService(ctx) },
            enabled = tsRunning
        ) { Text("قطع") }
    }
    Text(
        "المصادقة (user:pass) مدعومة هنا — بخلاف بروكسي التبويب " +
            "في Gecko. وDNS يُحل عبر البروكسي نفسه (بلا تسريب " +
            "إلى محلل النظام).",
        style = MaterialTheme.typography.bodySmall
    )

    // ---- Mysterium ----
    Divider()
    val mystLine = when (MysteriumEngine.nodeState) {
        "ready" -> when (MysteriumEngine.connState) {
            "connected" -> "متصل عبر Mysterium — ${MysteriumEngine.connectedProvider}"
            "connecting" -> "جارٍ الاتصال بـ Mysterium…"
            "error" -> "خطأ اتصال: ${MysteriumEngine.connectError}"
            else -> "العقدة جاهزة — الرصيد ${MysteriumEngine.balance} MYST"
        }
        "starting" -> "جارٍ تشغيل العقدة…"
        "error" -> "خطأ: ${MysteriumEngine.lastError}"
        else -> "العقدة متوقفة"
    }
    FirefoxMenuRow(
        icon = Icons.Filled.Public,
        title = "Mysterium dVPN",
        subtitle = mystLine,
        onClick = onOpenMysterium
    )
    Text(
        "الاتصال الكامل يعمل في v1.7 عند وجود رصيد MYST في هوية " +
            "مسجَّلة — والشحن (top-up) خارج التطبيق: اشترِ MYST " +
            "وأرسله إلى عنوان هويتك في شاشة Mysterium.",
        style = MaterialTheme.typography.bodySmall
    )
    Text(
        tr("النطاق: هذا التطبيق فقط — بقية تطبيقات الجهاز على اتصالها المباشر."),
        style = MaterialTheme.typography.bodySmall
    )
}

/** شاشة نتائج «جلب الخوادم المجانية» (v1.5). */
@Composable
fun FreeServersScreen(
    ctx: Context,
    scope: CoroutineScope,
    onBack: () -> Unit,
    onNeedPermission: (Intent) -> Unit
) {
    // عرض النتائج المخزّنة فوراً عند فتح الشاشة (v1.3) —
    // لا شاشة فارغة أثناء الجلب.
    LaunchedEffect(Unit) { FreeServers.showCached(ctx) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Filled.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Text(tr("خوادم مجانية"), style = MaterialTheme.typography.titleLarge)
            }
            OutlinedButton(onClick = onBack) { Text(tr("رجوع")) }
        }
        val result = FreeServers.lastResult
        val loading = FreeServers.loading
        val progress = FreeServers.fetchProgress
        if (loading) {
            // تقدّم حي (v1.3): حالة كل مصدر + عدد المفحوصين
            // والعاملين + زر إلغاء يوقف الجلب فعلاً.
            SoftCard {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            when (progress.phase) {
                                "checking" -> trf(
                                    "جارٍ فحص المرشحين… فُحص %s من %s — وجدت %s عاملة",
                                    progress.checked, progress.totalCandidates, progress.working
                                )
                                "fetching" -> tr("جارٍ جلب قوائم المصادر…")
                                else -> tr("جارٍ الجلب والفحص…")
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    LinearProgressIndicator(
                        progress = {
                            if (progress.totalCandidates > 0) {
                                progress.checked.toFloat() / progress.totalCandidates.toFloat()
                            } else 0f
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    progress.sources.forEach { (source, state) ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(source, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                sourceStateText(state),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { FreeServers.cancelFetch() },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(tr("إلغاء الجلب")) }
                }
            }
        }
        if (FreeServers.lastError.isNotEmpty()) {
            Text(FreeServers.lastError, style = MaterialTheme.typography.bodyMedium)
        }
        if (result != null) {
            Text(trf("آخر تحديث: %s", result.fetchedAtText()), style = MaterialTheme.typography.bodyMedium)
            Text(
                trf(
                    "فُحص %s بروكسي SOCKS5 — عمل منها %s.",
                    result.checkedCount, result.workingCount
                ),
                style = MaterialTheme.typography.bodyMedium
            )
            if (result.fetchedBySource.isNotEmpty() || result.sourceCounts.isNotEmpty()) {
                // عدّادات لكل مصدر (v1.6): كم وصل، وكم دخل
                // الفحص، وكم عمل — لا فراغ صامت.
                val names = (result.fetchedBySource.keys + result.sourceCounts.keys).distinct()
                Text(
                    tr("حسب المصدر (وصل/فُحص/عمل): ") + names.joinToString(" • ") { name ->
                        "$name ${result.fetchedBySource[name] ?: 0}/" +
                            "${result.sourceCounts[name] ?: 0}/" +
                            "${result.passedBySource[name] ?: 0}"
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Button(
            onClick = { FreeServers.fetchAll(ctx, scope) },
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        ) { Text(tr("تحديث القائمة الآن")) }
        if (result == null && !loading) {
            Text(
                tr("لا توجد نتائج محفوظة بعد — اضغط «تحديث القائمة الآن» لجلب الخوادم المجانية. الجلب الجديد يعرض تقدّمه مصدراً بمصدر ويمكن إلغاؤه في أي وقت."),
                style = MaterialTheme.typography.bodyMedium
            )
        }

        SoftCard {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("⚠ تحذيرات صادقة قبل الاتصال", style = MaterialTheme.typography.titleMedium)
                Text("• بروكسي SOCKS5 المجاني يعمل في ~5–12% من الحالات فقط ويموت خلال دقائق — فإن كانت القائمة فارغة فهذا طبيعي، جرّب لاحقاً.", style = MaterialTheme.typography.bodySmall)
                Text("• الخوادم المجانية للصفحات العامة فقط — لا تدخل أبداً حسابات أو كلمات سر أو مدفوعات عبرها.", style = MaterialTheme.typography.bodySmall)
                Text("• بروكسي SOCKS5 نفسه غير مشفّر — ما يحمي المحتوى هو TLS داخل الصفحة (https) فقط.", style = MaterialTheme.typography.bodySmall)
                Text(tr("• يُعرض هنا فقط ما أثبت أنه يعمل: أعاد IP حقيقياً عبر api.ipify.org من خلال البروكسي نفسه. IP الخروج المعروض بجانب كل خادم هو الفعلي وقد يختلف عن IP المدرج."), style = MaterialTheme.typography.bodySmall)
            }
        }

        Text(tr("خوادم OpenVPN — VPNGate"), style = MaterialTheme.typography.titleMedium)
        val ovpn = result?.ovpn ?: emptyList()
        if (ovpn.isEmpty()) {
            val gateState = progress.sources["VPNGate"]
            Text(
                when {
                    loading && gateState == "fetching" -> tr("جارٍ جلب VPNGate…")
                    gateState != null && gateState.startsWith("failed") ->
                        tr("VPNGate: ") + sourceStateText(gateState)
                    else -> tr("لا توجد خوادم OpenVPN في هذه النتيجة — حدّث القائمة.")
                },
                style = MaterialTheme.typography.bodySmall
            )
        }
        ovpn.take(10).forEach { g ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(g.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "النقاط: ${g.score} — السرعة: ${"%.1f".format(g.speedMbps())} ميغابت/ث — " +
                            "البينغ: ${g.ping}ms — التشغيل: ${g.uptime} ساعة",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(onClick = {
                        VpnController.connect(ctx, g, onNeedPermission)
                        onBack()
                    }) { Text(tr("اتصال")) }
                }
            }
        }

        Text(tr("بروكسيات SOCKS5 — عبر tun2socks"), style = MaterialTheme.typography.titleMedium)
        val socks = result?.socks5 ?: emptyList()
        if (socks.isEmpty()) {
            Text(
                tr("لم يُعثر على بروكسي SOCKS5 مجاني يعمل الآن") +
                    if (result != null) trf(" (فُحص %s مرشحاً).", result.checkedCount) else ".",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        socks.forEach { s ->
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${s.host}:${s.port}", style = MaterialTheme.typography.titleMedium)
                        Text(
                            trf("زمن الاستجابة: %sms", s.latencyMs) +
                                if (s.source.isNotEmpty()) trf(" • المصدر: %s", s.source) else "",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (s.exitIp.isNotEmpty()) {
                            Text(
                                trf("IP الخروج الفعلي: %s", s.exitIp) +
                                    if (s.exitIp != s.host) tr(" (مختلف عن IP المدرج)") else "",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Button(onClick = {
                        VpnEngineController.connectTun2Socks(ctx, s.host, s.port, "", "", onNeedPermission)
                        onBack()
                    }) { Text(tr("اتصال")) }
                }
            }
        }
    }
}

/** شاشة Mysterium dVPN (v1.5): عقدة + هوية + رصيد + اقتراحات،
 * والاتصال مُقيَّد بصراحة. */
@Composable
fun MysteriumScreen(ctx: Context, onBack: () -> Unit, onNeedPermission: (Intent) -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Mysterium dVPN", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = onBack) { Text("رجوع") }
        }
        val nodeLine = when (MysteriumEngine.nodeState) {
            "ready" -> "العقدة تعمل"
            "starting" -> "جارٍ تشغيل العقدة…"
            "error" -> "خطأ: ${MysteriumEngine.lastError}"
            else -> "العقدة متوقفة"
        }
        Text(nodeLine, style = MaterialTheme.typography.bodyMedium)
        if (MysteriumEngine.identity.isNotEmpty()) {
            Text("الهوية: ${MysteriumEngine.identity}", style = MaterialTheme.typography.bodySmall)
            Text("التسجيل: ${MysteriumEngine.registration}", style = MaterialTheme.typography.bodySmall)
            Text("الرصيد: ${MysteriumEngine.balance} MYST", style = MaterialTheme.typography.bodyMedium)
        }
        if (MysteriumEngine.lastError.isNotEmpty() && MysteriumEngine.nodeState == "error") {
            Text("آخر خطأ: ${MysteriumEngine.lastError}", style = MaterialTheme.typography.bodySmall)
        }
        // v1.7: حالة الاتصال + زر قطع.
        val mystConnLine = when (MysteriumEngine.connState) {
            "connected" -> "متصل عبر Mysterium — ${MysteriumEngine.connectedProvider}"
            "connecting" -> "جارٍ الاتصال بـ Mysterium…"
            "error" -> "خطأ اتصال: ${MysteriumEngine.connectError}"
            else -> ""
        }
        if (mystConnLine.isNotEmpty()) {
            Text(mystConnLine, style = MaterialTheme.typography.bodyMedium)
        }
        if (MysteriumEngine.connState == "connected" || MysteriumEngine.connState == "connecting") {
            OutlinedButton(onClick = { MysteriumEngine.disconnect() }) { Text("قطع اتصال Mysterium") }
        }
        if (MysteriumEngine.identity.isNotEmpty()) {
            Text(
                "لشحن الرصيد: اشترِ MYST من أي منصة تداول وأرسله " +
                    "إلى عنوان هويتك أعلاه — الشحن خارج التطبيق " +
                    "(لا تدفق دفع داخل Underwater).",
                style = MaterialTheme.typography.bodySmall
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { MysteriumEngine.startNode(ctx) },
                enabled = MysteriumEngine.nodeState == "idle" || MysteriumEngine.nodeState == "error"
            ) { Text("تشغيل العقدة") }
            OutlinedButton(
                onClick = { MysteriumEngine.loadProposals() },
                enabled = MysteriumEngine.nodeState == "ready"
            ) { Text("جلب الاقتراحات") }
        }
        var countryFilter by remember { mutableStateOf("") }
        OutlinedTextField(
            value = countryFilter,
            onValueChange = { countryFilter = it.uppercase().filter { c -> c.isLetter() }.take(2) },
            label = { Text("تصفية بدولة (رمز ISO مثل US — اختياري)") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(
            onClick = { MysteriumEngine.loadProposals(countryFilter) },
            enabled = MysteriumEngine.nodeState == "ready"
        ) { Text("جلب اقتراحات الدولة") }
        if (MysteriumEngine.proposalsLoading) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator()
                Text("جارٍ جلب الاقتراحات…")
            }
        }
        if (MysteriumEngine.lastProposalsAt > 0L) {
            Text(
                "اقتراحات: ${MysteriumEngine.proposals.size} (أفضل 20 حسب الجودة)",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        var gateMessage by remember { mutableStateOf("") }
        if (gateMessage.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Text(gateMessage, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        MysteriumEngine.proposals.forEach { p ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${p.country} ${p.city} — ${p.ipType}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "الجودة: ${"%.0f".format(p.quality * 100)}% — السعر: ${p.priceHour} MYST/ساعة — " +
                            "${p.priceGiB} MYST/غيغا",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "المزوّد: ${p.providerId.take(12)}…",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(onClick = {
                        when (val g = MysteriumEngine.gateFor(p)) {
                            is MysteriumEngine.ConnectGate.Ready -> {
                                MysteriumEngine.connect(ctx, p, onNeedPermission)
                                gateMessage = "جارٍ الاتصال بـ ${p.country} ${p.city}…"
                            }
                            is MysteriumEngine.ConnectGate.NeedsBalance ->
                                gateMessage = "يحتاج رصيد MYST — رصيدك الحالي ${g.balance} MYST.\n" +
                                "اشحن هويتك (انسخ العنوان أعلاه):\n${g.identity}"
                            is MysteriumEngine.ConnectGate.NeedsRegistration ->
                                gateMessage = "هويتك غير مسجلة بعد (الحالة: ${g.status}) — سجّلها " +
                                "أولاً من تطبيق Mysterium الرسمي أو عبر بوابة الدفع."
                            MysteriumEngine.ConnectGate.NodeNotReady ->
                                gateMessage = "العقدة غير جاهزة بعد — شغّلها أولاً."
                        }
                    }) { Text("اتصال") }
                }
            }
        }
        Text(
            "عقدة Mysterium mobile-node 1.30.3 (GPL-3.0). الاتصال " +
                "الكامل مُنفَّذ في v1.7 عبر رد نداء WireguardTunnelSetup " +
                "في خدمة VPN الخاصة بالتطبيق (نفس نمط التطبيق الرسمي) — " +
                "يحتاج هوية مسجَّلة + رصيد MYST. الشحن خارج التطبيق.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/** شاشة VPN داخل نشاط الوكلاء (dest 18) — دمج Ocean Agents v1.0:
 * بطاقة VPNGate (شرائح الدول + اتصال لكل خادم، منقولة من Claude VpnTab)
 * + بطاقة الخوادم اليدوية (إضافة/استيراد/تصدير/حذف، Kill Switch، إعادة
 * اتصال تلقائية). بطاقة محركات UW (VpnEnginesSection) تبقى هي شاشة VPN
 * في المتصفح؛ هذه هي نسخة الوكلاء فقط.
 * التوصيل: OpenVPN اليدوي عبر VpnController.connectConfig، وWireGuard
 * اليدوي عبر WireGuardEngine (المحرك الرسمي) — لا خدمة وهمية. */
@Composable
fun AgentsVpnTab(vm: RelayViewModel, onOpenAdvisor: () -> Unit = {}) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var protocol by remember { mutableStateOf(VpnProtocol.WIREGUARD) }
    var config by remember { mutableStateOf("") }
    var dns by remember { mutableStateOf("1.1.1.1") }
    var msg by remember { mutableStateOf("") }
    var exportServer by remember { mutableStateOf<VpnServer?>(null) }

    val gatePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { r ->
        if (r.resultCode == Activity.RESULT_OK) VpnController.retryPending(ctx) else {
            msg = tr("رفضت إذن VPN من النظام، فلم يبدأ الاتصال")
            vm.refreshVpnStatus()
        }
    }
    val wgPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { r ->
        if (r.resultCode == Activity.RESULT_OK) WireGuardEngine.connectPending(ctx) else {
            msg = tr("رفضت إذن VPN من النظام، فلم يبدأ الاتصال")
            vm.refreshVpnStatus()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            config = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull() ?: ""
            if (config.isBlank()) msg = tr("تعذّر قراءة الملف")
            else {
                protocol = if (config.contains("[Interface]")) VpnProtocol.WIREGUARD else VpnProtocol.OPENVPN
                msg = tr("تم استيراد الإعداد، تحقق منه ثم اضغط إضافة خادم")
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val s = exportServer
        if (uri != null && s != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(s.configText.toByteArray()) }
            }
            msg = tr("تم تصدير الإعداد")
        }
        exportServer = null
    }

    fun connect() {
        vm.refreshVpnStatus()
        val s = vm.vpnServers.firstOrNull { it.id == vm.vpnSelectedId }
        if (s != null && s.protocol == VpnProtocol.OPENVPN) {
            vm.connectManualOpenVpn(ctx, s.configText, s.name) { intent -> gatePermissionLauncher.launch(intent) }
            msg = ""
            return
        }
        // WireGuard اليدوي: يتصل بالمحرك الرسمي المضمّن (إذنه عبر wgPermissionLauncher).
        vm.startVpn(ctx) { intent -> wgPermissionLauncher.launch(intent) }
        msg = ""
    }

    // جلب قائمة VPNGate وعنوان IP الحالي عند فتح الشاشة.
    LaunchedEffect(Unit) { vm.loadGateServers(); vm.refreshPublicIp() }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            // v1.4: مستشار VPN — سؤالان يعطيان الحكم الجاهز.
            OutlinedButton(onClick = onOpenAdvisor, modifier = Modifier.fillMaxWidth()) {
                Text(tr("مستشار VPN — أي طريق يناسبك؟"))
            }
        }
        item {
            // بطاقة VPNGate: خوادم مجانية بلا حساب + IP متجدد.
            val gateState = VpnController.state
            val gateServer = VpnController.server
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("🌍 IP متجدد مجاناً (VPNGate)"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("خوادم مجانية بلا حساب ولا مفتاح، تُجلب قائمتها من الإنترنت. اضغط «🔄 IP جديد» في أي وقت ليتصل المتصفح بخادم آخر فيغيّر عنوان IP العام لكل التطبيق — كل التبويبات تشارك IP النفق نفسه في كل مرة، والتدوير يبدّله للجميع."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(trf("🌐 IP الحالي: %s", VpnController.publicIp.ifEmpty { "…" }), style = MaterialTheme.typography.bodySmall)
                    Text(
                        when (gateState) {
                            ConnectionState.CONNECTED -> trf("🟢 متصل عبر %s", gateServer?.displayName ?: VpnController.manualName)
                            ConnectionState.CONNECTING, ConnectionState.READYFORCONNECT -> tr("🟡 جارٍ الاتصال…")
                            else -> tr("⚪ غير متصل")
                        },
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (VpnController.lastError == "bad_config") {
                        Text(tr("إعداد OpenVPN غير صالح"), style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val m = vm.rotateGateIp(ctx) { intent -> gatePermissionLauncher.launch(intent) }
                            if (m != null) msg = m
                        }, enabled = gateState != ConnectionState.CONNECTING) { Text(tr("🔄 IP جديد")) }
                        OutlinedButton(
                            onClick = { vm.disconnectGate() },
                            enabled = gateState == ConnectionState.CONNECTED || gateState == ConnectionState.CONNECTING
                        ) { Text(tr("قطع")) }
                        OutlinedButton(onClick = { vm.loadGateServers(force = true) }) { Text(tr("🔃 تحديث قائمة الخوادم")) }
                    }
                    if (vm.gateLoading) Text(tr("جارٍ جلب الخوادم…"), style = MaterialTheme.typography.bodySmall)
                    if (vm.gateError.isNotEmpty()) Text(vm.gateError, style = MaterialTheme.typography.bodySmall)
                    if (vm.gateServers.isNotEmpty()) {
                        val countries = remember(vm.gateServers) {
                            vm.gateServers.groupingBy { it.countryLong }.eachCount()
                                .entries.sortedByDescending { it.value }.take(8).map { it.key }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = vm.gateCountry.isEmpty(), onClick = { vm.updateGateCountry("") }, label = { Text(tr("كل الدول")) })
                            countries.forEach { c ->
                                FilterChip(selected = vm.gateCountry == c, onClick = { vm.updateGateCountry(c) }, label = { Text(c) })
                            }
                        }
                        val shown = remember(vm.gateServers, vm.gateCountry) {
                            val list = if (vm.gateCountry.isEmpty()) vm.gateServers
                            else vm.gateServers.filter { it.countryLong == vm.gateCountry }
                            list.take(12)
                        }
                        if (shown.isEmpty()) {
                            Text(tr("لا خوادم في هذه الدولة — اختر دولة أخرى أو حدّث القائمة"), style = MaterialTheme.typography.bodySmall)
                        }
                        shown.forEach { s ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(s.displayName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        trf("نقاط: %s • بينغ: %s ms • سرعة: %s MB/s", "%,d".format(s.score), s.ping.toString(), "%.0f".format(s.speedMbps())),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                if (gateServer?.ip == s.ip && gateState == ConnectionState.CONNECTED) {
                                    Text(tr("متصل ✅"), style = MaterialTheme.typography.bodySmall)
                                } else {
                                    OutlinedButton(onClick = { vm.connectGate(ctx, s) { intent -> gatePermissionLauncher.launch(intent) } }) { Text(tr("اتصال")) }
                                }
                            }
                        }
                    }
                    Text(
                        tr("خوادم VPNGate تطوعية وقد تنقطع؛ إن فشل الاتصال جرّب خادماً آخر. والـ VPN يغيّر IP فقط ولا يغيّر بصمة الجهاز (الخطوط ودقة الشاشة)، فلا تعتمد عليه وحده للفصل الكامل بين الحسابات الحساسة."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        if (BrowserHub.autoRotateIp) tr("🔄 التدوير التلقائي مفعّل: عند فتح تبويب جديد ببيئة منفصلة يتبدّل الـ IP تلقائياً — لكن لكل التبويبات معاً في نفس اللحظة، لا IP مختلف لكل تبويب؛ هذا حدّ في GeckoView نفسه لا في التطبيق.") else tr("🔄 التدوير التلقائي متوقف — فعّله من قائمة ⋮ داخل أي متصفح."),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        item {
            Text(
                tr("الآن يوجد خياران: خوادم VPNGate المجانية بالبطاقة أعلاه (IP متجدد بلا حساب)، أو أضف إعداد WireGuard (.conf) من خادم تملكه أنت — سيُحفظ مشفّراً ويُتحقق منه قبل الاتصال، ويتصل بالمحرك الرسمي المضمّن."),
                style = MaterialTheme.typography.bodySmall
            )
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val st = vm.vpnStatus
                    Text(
                        when (st) {
                            "connected" -> tr("🟢 متصل")
                            "connecting" -> tr("🟡 جارٍ الاتصال…")
                            "error" -> tr("🔴 خطأ")
                            else -> tr("⚪ غير متصل")
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (vm.vpnDetail.isNotEmpty()) Text(vm.vpnDetail, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { connect() },
                            enabled = vm.vpnSelectedId != null && st != "connected" && st != "connecting"
                        ) { Text(tr("اتصال")) }
                        OutlinedButton(
                            onClick = { vm.stopVpn(ctx) },
                            enabled = st == "connected" || st == "connecting"
                        ) { Text(tr("قطع")) }
                        OutlinedButton(onClick = { vm.refreshVpnStatus() }) { Text(tr("تحديث الحالة")) }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Kill Switch"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        tr("عند تفعيله في إعدادات النظام يمنع أندرويد أي اتصال بلا VPN. هذا التطبيق يحفظ اختيارك ويذكّرك بتفعيله في النظام."),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(checked = vm.vpnKillSwitch, onCheckedChange = { vm.updateVpnKillSwitch(it) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text(tr("إعدادات VPN في النظام")) }
                OutlinedButton(onClick = { vm.updateVpnAutoReconnect(!vm.vpnAutoReconnect) }) {
                    Text(if (vm.vpnAutoReconnect) tr("إعادة اتصال تلقائية: مفعّلة") else tr("إعادة اتصال تلقائية: متوقفة"))
                }
            }
            ProtonManualCard(ctx = ctx)
            Divider()
            Text(tr("إضافة خادم"), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VpnProtocol.values().forEach { p ->
                    FilterChip(
                        selected = protocol == p,
                        onClick = { protocol = p },
                        label = { Text(if (p == VpnProtocol.WIREGUARD) "WireGuard" else "OpenVPN") }
                    )
                }
            }
            OutlinedTextField(name, { name = it }, label = { Text(tr("اسم الخادم (مثال: ألمانيا 1)")) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(dns, { dns = it }, label = { Text(tr("DNS (اختياري)")) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(config, { config = it }, label = { Text(tr("الصق ملف الإعداد (.conf / .ovpn) هنا")) },
                modifier = Modifier.fillMaxWidth(), minLines = 6)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("text/*", "*/*")) }) {
                    Text(tr("استيراد ملف .conf"))
                }
                Button(onClick = {
                    val err = vm.addVpnServer(name, protocol, config, dns)
                    msg = err ?: tr("تمت إضافة الخادم وحفظ إعداده مشفّراً")
                    if (err == null) { name = ""; config = "" }
                }, modifier = Modifier.fillMaxWidth()) { Text(tr("إضافة خادم")) }
            }
            if (msg.isNotEmpty()) Text(msg, style = MaterialTheme.typography.bodySmall)
            Divider()
            Text(tr("خوادمي"), style = MaterialTheme.typography.titleMedium)
        }
        if (vm.vpnServers.isEmpty()) {
            item { Text(tr("لا خوادم بعد. بدون خادم بإعداد صالح لن يعمل VPN — وهذه هي النقطة الأهم."), style = MaterialTheme.typography.bodySmall) }
        }
        items(vm.vpnServers, key = { it.id }) { s ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.titleSmall)
                            Text("${s.protocol} • ${s.endpoint}", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = vm.vpnSelectedId == s.id, onCheckedChange = { if (it) vm.selectVpnServer(s.id) })
                        TextButton(onClick = { vm.removeVpnServer(s.id) }) { Text(tr("حذف")) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { exportServer = s; exportLauncher.launch("${s.name}.conf") }) {
                            Text(tr("تصدير .conf"))
                        }
                        val v = WireGuardConfig.validate(s.configText)
                        Text(
                            if (s.protocol == VpnProtocol.WIREGUARD && v.ok) tr("الإعداد صالح ✅")
                            else if (s.protocol == VpnProtocol.WIREGUARD) v.errors.joinToString("; ")
                            else tr("OpenVPN: يُتحقق عند الاتصال"),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
        item {
            Text(
                tr("ملاحظة أمان: لا تلصق أبداً مفتاحاً خاصاً في محادثة أو مشاركة عامة. الإعداد يُحفظ مشفّراً على جهازك فقط، ولا يُرسل إلى أي خادم من هذا التطبيق."),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/** بطاقة Proton VPN Free اليدوية (v1.5) — خطوات توليد إعداد
 * WireGuard من حساب Proton المجاني واستيراده من زر الاستيراد
 * الموجود في قسم «إضافة خادم» أدناه. ليست تضميناً لتطبيق
 * Proton: التطبيق لا يتصل بـ Proton إطلاقاً، والملف يأتي
 * من حساب المستخدم نفسه. */
@Composable
fun ProtonManualCard(ctx: Context) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Proton VPN Free — إعداد WireGuard يدوي"), style = MaterialTheme.typography.titleMedium)
            Text(
                tr("1) أنشئ حساب Proton مجاني. 2) افتح account.protonvpn.com ← Downloads ← WireGuard configuration. 3) نزّل ملف .conf. 4) استورده من زر «استيراد ملف .conf» في قسم «إضافة خادم» أدناه."),
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    runCatching {
                        ctx.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://account.protonvpn.com"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text(tr("فتح account.protonvpn.com")) }
            }
            Text(
                tr("ملاحظة: صفحة دعم Proton توحي أن الحساب المجاني يستطيع توليد الإعدادات، ودليل ثانوي يقول العكس — جرّب من حسابك؛ وإن لم يظهر خيار التنزيل فهو مقفل على المجاني."),
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                tr("تحذير: حد جهاز واحد — لا تشغّل تطبيق Proton نفسه في نفس الوقت مع هذا الإعداد."),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
