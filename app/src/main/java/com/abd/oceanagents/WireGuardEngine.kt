package com.abd.oceanagents

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.File

/** محرك WireGuard (v1.5) — المكتبة الرسمية
 * com.wireguard.android:tunnel:1.0.20260102 (Apache-2.0).
 *
 * النمط المعتمد: GoBackend يدير خدمة VPN الخاصة به (معلنة في
 * manifest الـ AAR نفسه — لا تُعاد كتابتها). قبل setState يجب أن
 * يكون VpnService.prepare() فارغاً (وإلا VPN_NOT_AUTHORIZED).
 * setState يحجب الخيط (محاولات DNS) فيُستدعى دائماً من
 * Dispatchers.IO.
 *
 * التوجيه (per-app، v1.7): عند الاتصال تُزال أي قوائم
 * IncludedApplications/ExcludedApplications من قسم [Interface]
 * ثم يُحقن «IncludedApplications = com.abd.oceanagents» وحده —
 * فيمر عبر النفق هذا التطبيق فقط حتماً (WARP والاستيراد
 * اليدوي معاً)، وبقية تطبيقات الجهاز تبقى على اتصالها المباشر.
 * وإن غاب DNS من الإعداد يُحقن DNS = 1.1.1.1 حتى لا تتسرب
 * استعلامات التطبيق إلى محلل النظام خارج النفق.
 *
 * التخزين: ملفات ‎.conf في filesDir/wireguard/ (تخزين خاص
 * بالتطبيق — كما يفعل تطبيق WireGuard الرسمي). */
object WireGuardEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var status by mutableStateOf("disconnected") // disconnected | connecting | connected | error
        private set
    var serverName by mutableStateOf("")
        private set
    var lastError by mutableStateOf("")
        private set
    /** تحذير حقن IncludedApplications من آخر اتصال (قد يكون فارغاً). */
    var lastWarning by mutableStateOf("")
        private set
    /** رسالة آخر عملية استيراد/حفظ إعداد (تُعرض في الواجهة).
     * تُكتب من خارج المحرك (مشغّل الاستيراد في MainActivity
     * وحوار اللصق) فلها مثبّت عام — لا دالة setImportMessage
     * منفصلة (الـ var المُفوَّض يولّد مثبّتاً بنفس الاسم
     * فيتعارض معها). */
    var importMessage by mutableStateOf("")

    private var backend: GoBackend? = null
    private var tunnel: Tunnel? = null
    private var pendingConfigName: String? = null

    @Volatile private var userDisconnecting = false
    @Volatile private var wasConnected = false

    private const val DIR = "wireguard"

    // ---------- التخزين ----------

    data class WgConfig(val name: String, val text: String)

    fun listConfigs(ctx: Context): List<WgConfig> {
        val dir = File(ctx.filesDir, DIR)
        if (!dir.exists()) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".conf") }
            ?.sortedBy { it.name }
            ?.mapNotNull { f ->
                runCatching {
                    WgConfig(f.name.removeSuffix(".conf"), f.readText())
                }.getOrNull()
            } ?: emptyList()
    }

    fun configCount(ctx: Context): Int = listConfigs(ctx).size

    /** يحفظ الإعداد بعد التحقق من صلاحيته عبر Config.parse.
     * يرجع رسالة خطأ عربية أو null عند النجاح. */
    fun saveConfig(ctx: Context, name: String, text: String): String? {
        val cleanName = name.trim().replace(Regex("[^A-Za-z0-9_\\-.]"), "_").take(40)
        if (cleanName.isEmpty()) return "اسم الإعداد فارغ"
        val err = validate(text)
        if (err != null) return err
        val dir = File(ctx.filesDir, DIR).apply { mkdirs() }
        return runCatching {
            File(dir, "$cleanName.conf").writeText(text.trim() + "\n")
            null
        }.getOrElse { "تعذّر الحفظ: ${it.message}" }
    }

    fun deleteConfig(ctx: Context, name: String) {
        runCatching { File(File(ctx.filesDir, DIR), "$name.conf").delete() }
    }

    fun readConfig(ctx: Context, name: String): String? =
        runCatching { File(File(ctx.filesDir, DIR), "$name.conf").readText() }.getOrNull()

    /** تحقق من صلاحية ‎.conf عبر Config.parse الرسمي. */
    fun validate(text: String): String? {
        return try {
            Config.parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
            null
        } catch (e: Exception) {
            "إعداد WireGuard غير صالح: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    // ---------- حقن التطبيقات المشمولة ----------

    data class InjectResult(val text: String, val warning: String?)

    /** طبّع نطاق الإعداد ليكون هذا التطبيق فقط (v1.7):
     * تُحذف أي أسطر IncludedApplications/ExcludedApplications
     * داخل [Interface] (حتى لا تتسع القائمة لتطبيقات أخرى ولا
     * يستثني الإعدادُ التطبيقَ نفسه)، ثم يُحقن سطر واحد بحزمتنا.
     * وإن غاب DNS يُحقن 1.1.1.1 فتمر استعلامات التطبيق عبر
     * النفق. النص المحفوظ على القرص لا يُمسّ — التطبيع في
     * الذاكرة عند كل اتصال فقط. */
    fun injectIncludedApps(text: String): InjectResult {
        val lines = text.lines()
        var inInterface = false
        var inserted = false
        var strippedLists = false
        var hasDns = false
        val out = ArrayList<String>()
        for (line in lines) {
            val t = line.trim()
            if (t.startsWith("[")) {
                inInterface = t.equals("[Interface]", ignoreCase = true)
            }
            if (inInterface &&
                (t.startsWith("IncludedApplications", ignoreCase = true) ||
                    t.startsWith("ExcludedApplications", ignoreCase = true))
            ) {
                // قائمة تطبيقات من الإعداد نفسه: تُزال ليحكم
                // نطاق «التطبيق فقط» وحده.
                strippedLists = true
                continue
            }
            if (inInterface && t.startsWith("DNS", ignoreCase = true) &&
                t.substring(3).trimStart().startsWith("=")
            ) {
                hasDns = true
            }
            out.add(line)
            if (inInterface && !inserted &&
                t.equals("[Interface]", ignoreCase = true)
            ) {
                out.add("IncludedApplications = com.abd.oceanagents")
                inserted = true
            }
        }
        // DNS غائب: يُحقن بعد سطر القصر مباشرة (الموضع داخل
        // [Interface] مضمون لأن الحقن الأول هناك).
        var injectedDns = false
        if (inserted && !hasDns) {
            val idx = out.indexOf("IncludedApplications = com.abd.oceanagents")
            if (idx >= 0) {
                out.add(idx + 1, "DNS = 1.1.1.1")
                injectedDns = true
            }
        }
        val warning = when {
            !inserted -> "لم يُعثر على قسم [Interface] — قد يفشل الاتصال."
            strippedLists ->
                "أُزيلت قوائم التطبيقات من هذا الإعداد عند الاتصال — النطاق الآن هذا التطبيق فقط."
            injectedDns ->
                "لم يكن في الإعداد DNS — حُقن 1.1.1.1 حتى تمر استعلامات التطبيق عبر النفق."
            else -> null
        }
        return InjectResult(out.joinToString("\n"), warning)
    }

    // ---------- الاتصال ----------

    /** اتصل بإعداد محفوظ. إن احتاج إذن VPN تُستدعى
     * [onNeedPermission] بالنية ويُحفظ الاسم للمتابعة بعد
     * منح الإذن عبر [connectPending]. */
    fun connect(ctx: Context, configName: String, onNeedPermission: (Intent) -> Unit) {
        val raw = readConfig(ctx, configName) ?: run {
            lastError = "الإعداد غير موجود"
            status = "error"
            return
        }
        val injected = injectIncludedApps(raw)
        val parsed = try {
            Config.parse(ByteArrayInputStream(injected.text.toByteArray(Charsets.UTF_8)))
        } catch (e: Exception) {
            lastError = "إعداد WireGuard غير صالح: ${e.message ?: e.javaClass.simpleName}"
            status = "error"
            return
        }
        // نفق واحد فقط: أوقف كل محرك آخر أولاً.
        VpnEngineController.stopOtherEngines(ctx, VpnEngine.WIREGUARD)
        // إذن VpnService.
        val prepare = VpnService.prepare(ctx)
        if (prepare != null) {
            pendingConfigName = configName
            status = "connecting"
            lastError = ""
            onNeedPermission(prepare)
            return
        }
        doConnect(ctx, configName, parsed, injected.warning)
    }

    /** يُستدعى بعد منح إذن VPN (RESULT_OK) لمتابعة الاتصال. */
    fun connectPending(ctx: Context) {
        val name = pendingConfigName ?: return
        pendingConfigName = null
        connect(ctx, name) {}
    }

    private fun doConnect(ctx: Context, configName: String, parsed: Config, warning: String?) {
        status = "connecting"
        serverName = configName
        lastError = ""
        lastWarning = warning ?: ""
        userDisconnecting = false
        wasConnected = false
        val appCtx = ctx.applicationContext
        scope.launch {
            try {
                val be = backend ?: GoBackend(appCtx).also { backend = it }
                val t = WgTunnel(configName)
                tunnel = t
                // setState يحجب الخيط (محاولات DNS) — نحن على IO.
                val result = be.setState(t, Tunnel.State.UP, parsed)
                if (result == Tunnel.State.UP) {
                    status = "connected"
                    wasConnected = true
                    VpnEngineController.markEngine(
                        appCtx, VpnEngine.WIREGUARD, "connected",
                        configName, warning ?: "نفق WireGuard يعمل"
                    )
                    VpnEngineController.refreshPublicIpLater(appCtx)
                } else {
                    status = "error"
                    lastError = "تعذّر رفع النفق (الحالة: $result)"
                    VpnEngineController.markStopped(appCtx)
                }
            } catch (e: Exception) {
                status = "error"
                lastError = e.message ?: e.javaClass.simpleName
                android.util.Log.e("WireGuard", "setState UP failed", e)
                VpnEngineController.markStopped(appCtx)
            }
        }
    }

    fun disconnect() {
        if (status == "disconnected" && tunnel == null) return
        userDisconnecting = true
        val be = backend
        val t = tunnel
        scope.launch {
            try {
                if (be != null && t != null) {
                    be.setState(t, Tunnel.State.DOWN, null)
                }
            } catch (e: Exception) {
                android.util.Log.w("WireGuard", "setState DOWN failed", e)
            } finally {
                status = "disconnected"
                serverName = ""
                tunnel = null
            }
        }
    }

    private class WgTunnel(private val name: String) : Tunnel {
        override fun getName(): String = name

        override fun onStateChange(state: Tunnel.State) {
            if (state == Tunnel.State.DOWN) {
                if (!userDisconnecting && wasConnected) {
                    // سقوط غير متوقع — حارس Kill Switch.
                    status = "disconnected"
                    serverName = ""
                    tunnel = null
                }
            }
        }
    }
}
