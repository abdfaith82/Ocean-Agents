package com.abd.oceanagents

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** بطاقة Cloudflare WARP المدمجة (v1.5) — تُعرض في
 * VpnEnginesSection بعد قسم WireGuard.
 *
 * نقرة واحدة: يسجّل في WARP إن لزم (مفاتيح Curve25519 تُولَّد
 * على الجهاز وتُحفظ مشفّرة)، يبني إعداد WireGuard في الذاكرة،
 * يحفظه باسم "warp" عبر WireGuardEngine، يتصل به، ثم يتحقق
 * من warp=on عبر cdn-cgi/trace. عند فشل التحقق يجرّب المنفذ
 * التالي من ports؛ وإن فشلت كل المنافذ يقطع ويقترح VPNGate.
 *
 * حدود صادقة في البطاقة نفسها: بلا اختيار بلد، وليس إخفاء
 * هوية، والـ API غير رسمي وقد ينكسر — وليس شراكة مع Cloudflare.
 * إعداد "warp" يُدار من هنا فقط ويُستثنى من قائمة إعدادات
 * WireGuard اليدوية القابلة للحذف. */
@Composable
fun WarpCard(
    ctx: Context,
    onNeedPermission: (Intent) -> Unit
) {
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf("idle") }
    var message by remember { mutableStateOf("") }
    var warpOn by remember { mutableStateOf(false) }
    var lastSaveError by remember { mutableStateOf("") }

    val engineConnected = WireGuardEngine.status == "connected" && WireGuardEngine.serverName == "warp"
    val busy = phase == "registering" || phase == "connecting" || phase == "verifying"

    // الدوال المحلية أولاً (القاعدة: المُستخدَم يُصرَّح قبل مستخدِمه).
    suspend fun waitForWarpConnected(): Boolean {
        var waited = 0
        while (waited < 20_000) {
            delay(500)
            waited += 500
            if (WireGuardEngine.status == "connected" && WireGuardEngine.serverName == "warp") return true
            if (WireGuardEngine.status == "error") return false
        }
        return false
    }

    suspend fun tryPort(privateKeyB64: String, cfg: WarpClient.WarpConfig, portIndex: Int): Boolean {
        val conf = WarpClient.buildConf(privateKeyB64, cfg, portIndex)
        val saveErr = WireGuardEngine.saveConfig(ctx, "warp", conf)
        if (saveErr != null) {
            lastSaveError = saveErr
            return false
        }
        WireGuardEngine.connect(ctx, "warp", onNeedPermission)
        if (!waitForWarpConnected()) return false
        phase = "verifying"
        return when (WarpClient.verifyWarp()) {
            WarpClient.WarpVerify.ON -> true
            else -> {
                WireGuardEngine.disconnect()
                delay(500)
                false
            }
        }
    }

    suspend fun verifyNow() {
        phase = "verifying"
        message = tr("جارٍ التحقق من warp…")
        when (WarpClient.verifyWarp()) {
            WarpClient.WarpVerify.ON -> {
                warpOn = true
                phase = "connected"
                message = tr("متصل عبر WARP — تم التحقق: warp=on")
            }
            WarpClient.WarpVerify.OFF -> {
                warpOn = false
                phase = "error"
                message = tr("التحقق: warp=off — النفق لا يمرر WARP؛ أعد التفعيل")
            }
            WarpClient.WarpVerify.UNKNOWN -> {
                warpOn = false
                phase = "error"
                message = tr("تعذّر التحقق من warp — تحقق من الإنترنت ثم أعد المحاولة")
            }
        }
    }

    fun activate() {
        if (busy) return
        warpOn = false
        lastSaveError = ""
        scope.launch {
            phase = "registering"
            message = tr("جارٍ التسجيل في WARP…")
            var reg = WarpStore.registration(ctx)
            var privateKeyB64 = reg?.privateKeyB64 ?: ""
            if (reg == null) {
                val keys = WarpClient.generateKeyPair()
                privateKeyB64 = keys.first
                val result = WarpClient.register(WarpStore.installId(ctx), keys.second)
                if (result.isFailure) {
                    phase = "error"
                    message = result.exceptionOrNull()?.message
                        ?: tr("تعذّر التسجيل في WARP — تحقق من الإنترنت ثم أعد المحاولة")
                    return@launch
                }
                val saved = result.getOrThrow()
                WarpStore.saveRegistration(ctx, saved.id, saved.token, privateKeyB64)
                reg = WarpStore.registration(ctx)
                if (reg == null) {
                    phase = "error"
                    message = tr("تعذّر حفظ تسجيل WARP على الجهاز")
                    return@launch
                }
            }
            val cfgResult = WarpClient.fetchConfig(reg.id, reg.token, WarpStore.workingVersion(ctx))
            if (cfgResult.isFailure) {
                phase = "error"
                message = cfgResult.exceptionOrNull()?.message
                    ?: tr("تعذّر جلب إعداد WARP — تحقق من الإنترنت ثم أعد المحاولة")
                return@launch
            }
            val cfg = cfgResult.getOrThrow()
            WarpStore.saveWorkingVersion(ctx, cfg.version)
            WarpStore.savePorts(ctx, cfg.endpoint.ports)
            val ports = cfg.endpoint.ports.ifEmpty { listOf(WarpClient.DEFAULT_PORT) }
            phase = "connecting"
            var ok = false
            for ((portIndex, port) in ports.withIndex()) {
                if (portIndex > 0) {
                    message = trf("جارٍ تجربة المنفذ %s…", port.toString())
                } else {
                    message = tr("جارٍ الاتصال…")
                }
                if (tryPort(privateKeyB64, cfg, portIndex)) {
                    ok = true
                    break
                }
            }
            if (ok) {
                warpOn = true
                phase = "connected"
                message = tr("متصل عبر WARP — تم التحقق: warp=on")
            } else {
                WireGuardEngine.disconnect()
                phase = "error"
                message = if (lastSaveError.isNotEmpty()) lastSaveError
                else tr("تعذّر تفعيل WARP عبر كل المنافذ — جرّب VPNGate من بطاقة «IP متجدد مجاناً»")
            }
        }
    }

    fun disconnectWarp() {
        WireGuardEngine.disconnect()
        VpnEngineController.markStopped(ctx)
        warpOn = false
        phase = "idle"
        message = ""
    }

    fun reregister() {
        if (busy) return
        scope.launch {
            val reg = WarpStore.registration(ctx)
            if (reg != null) {
                WarpClient.deleteRegistration(reg.id, reg.token, WarpStore.workingVersion(ctx))
            }
            WarpStore.clear(ctx)
            WireGuardEngine.deleteConfig(ctx, "warp")
            warpOn = false
            phase = "idle"
            message = tr("تم مسح تسجيل WARP — اضغط «تفعيل» لتسجيل جديد")
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Cloudflare WARP — مجاني بلا حساب"), style = MaterialTheme.typography.titleMedium)
            Text(
                tr("نفق WireGuard إلى أقرب نقطة Cloudflare — يُفعَّل بنقرة واحدة وبلا حساب أو بطاقة، وتُحفظ مفاتيحه مشفّرة على جهازك فقط."),
                style = MaterialTheme.typography.bodySmall
            )
            val statusLine = when {
                busy -> message.ifEmpty { tr("جارٍ الاتصال…") }
                phase == "error" -> message.ifEmpty { tr("خطأ في WARP") }
                phase == "connected" || engineConnected ->
                    if (warpOn) tr("متصل عبر WARP — تم التحقق: warp=on")
                    else tr("متصل عبر WARP (لم يُتحقق من warp بعد)")
                WarpStore.isRegistered(ctx) -> tr("WARP مسجَّل — اضغط «تفعيل» للاتصال")
                else -> tr("غير مفعّل")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) CircularProgressIndicator()
                Text(statusLine, style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { activate() }, enabled = !busy) {
                    Text(tr("تفعيل WARP المجاني"))
                }
                if (phase == "connected" || engineConnected) {
                    OutlinedButton(onClick = { disconnectWarp() }) { Text(tr("قطع")) }
                    OutlinedButton(onClick = { scope.launch { verifyNow() } }, enabled = !busy) {
                        Text(tr("تحقق من warp"))
                    }
                }
                OutlinedButton(onClick = { reregister() }, enabled = !busy) {
                    Text(tr("إعادة تسجيل"))
                }
            }
            if (phase == "idle" && message.isNotEmpty()) {
                Text(message, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                tr("النطاق: هذا التطبيق فقط (IncludedApplications) — بقية تطبيقات الجهاز لا تمر عبر WARP."),
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                tr("حدود صادقة: بلا اختيار بلد (أقرب نقطة Cloudflare فقط)، وليس إخفاء هوية — عناوين IP مشتركة وقابلة للكشف (warp=on)، وقد تتحدى مواقع الذكاء الاصطناعي. والـ API غير رسمي وقد ينكسر في أي وقت — هذا ليس شراكة مع Cloudflare."),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
