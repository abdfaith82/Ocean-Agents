package com.abd.oceanagents

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** إعداد Webshare المجاني (v1.4).
 *
 * الخطة المجانية (مُتحقق منها 2026-12-10 من webshare.io):
 * 10 بروكسيات و1 غيغا شهرياً، بلا بطاقة وبلا حد زمني، عناوين
 * مراكز بيانات مشتركة، وتدعم HTTP وSOCKS5. نقطة النهاية
 * الافتراضية p.webshare.io:80 (المنافذ 1080 و3128 و9999–29999
 * تعمل أيضاً)؛ ولوحة التحكم تعطي أيضاً عناوين IP فردية.
 *
 * المصادقة (user:pass) لا تمر عبر Gecko إطلاقاً — تُحفظ هنا
 * مشفّرة عبر SecretStore، ويشغّل TabActivity مرحّلاً محلياً
 * (TabRelayManager) يحقنها عند فتح التبويب. */
object WebshareStore {
    private const val PREFS = "webshare"
    const val DEFAULT_HOST = "p.webshare.io"
    const val DEFAULT_PORT = 80

    data class Config(val host: String, val port: Int, val user: String, val pass: String)

    fun load(ctx: Context): Config {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Config(
            host = p.getString("host", DEFAULT_HOST) ?: DEFAULT_HOST,
            port = p.getInt("port", DEFAULT_PORT),
            user = SecretStore.decrypt(p.getString("user", "") ?: ""),
            pass = SecretStore.decrypt(p.getString("pass", "") ?: "")
        )
    }

    fun save(ctx: Context, host: String, port: Int, user: String, pass: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("host", host)
            .putInt("port", port)
            .putString("user", SecretStore.encrypt(user))
            .putString("pass", SecretStore.encrypt(pass))
            .apply()
    }

    fun hasCredentials(ctx: Context): Boolean = load(ctx).let { it.user.isNotBlank() && it.pass.isNotBlank() }
}

/** بطاقة Webshare في شاشة VPN/البروكسي (v1.4): رابط التسجيل +
 * حقول المضيف/المنفذ/المستخدم/كلمة السر (تُحفظ مشفّرة) + زر
 * «استخدام كإعداد التبويب» الذي يطبّقها على آخر تبويب مفتوح.
 * التطبيق يحتاج إعادة تشغيل التبويب — خيارات YAML تُقرأ عند
 * إنشاء المحرك فقط — والرسالة تقول ذلك بصراحة. */
@Composable
fun WebshareCard(
    ctx: Context,
    onOpenUrl: (String) -> Unit,
    onTabsChanged: () -> Unit
) {
    val saved = remember { WebshareStore.load(ctx) }
    var host by remember { mutableStateOf(saved.host) }
    var portText by remember { mutableStateOf(saved.port.toString()) }
    var user by remember { mutableStateOf(saved.user) }
    var pass by remember { mutableStateOf(saved.pass) }
    var msg by remember { mutableStateOf("") }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Webshare — بروكسي مجاني بحساب"), style = MaterialTheme.typography.titleMedium)
            Text(
                tr("الخطة المجانية: 10 بروكسيات و1 غيغا شهرياً، بلا بطاقة وبلا حد زمني. سجّل في webshare.io وانسخ بيانات البروكسي من لوحة التحكم (صفحة Proxy List)."),
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onOpenUrl("https://webshare.io") }) {
                    Text(tr("فتح التسجيل webshare.io"))
                }
            }
            OutlinedTextField(
                value = host, onValueChange = { host = it },
                label = { Text(tr("المضيف (مثال: p.webshare.io)")) },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text(tr("المنفذ")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f), singleLine = true
                )
                OutlinedTextField(
                    value = user, onValueChange = { user = it },
                    label = { Text(tr("اسم المستخدم")) },
                    modifier = Modifier.weight(1f), singleLine = true
                )
            }
            OutlinedTextField(
                value = pass, onValueChange = { pass = it },
                label = { Text(tr("كلمة المرور")) },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            Text(
                tr("تُحفظ بيانات الدخول مشفّرة على جهازك فقط (Android Keystore) ولا تُرسل إلى أي خادم من هذا التطبيق."),
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val port = portText.toIntOrNull() ?: WebshareStore.DEFAULT_PORT
                    WebshareStore.save(ctx, host.trim(), port, user.trim(), pass)
                    msg = tr("تم حفظ إعداد Webshare مشفّراً")
                }) { Text(tr("حفظ")) }
                OutlinedButton(
                    onClick = {
                        val port = portText.toIntOrNull() ?: WebshareStore.DEFAULT_PORT
                        if (host.isBlank() || user.isBlank() || pass.isBlank()) {
                            msg = tr("أدخل المضيف واسم المستخدم وكلمة المرور أولاً")
                            return@OutlinedButton
                        }
                        WebshareStore.save(ctx, host.trim(), port, user.trim(), pass)
                        val lastId = AppSettings.load(ctx).lastTabId.takeIf { it in 1..MAX_TABS } ?: 1
                        val tab = TabStore.find(ctx, lastId)
                        if (tab == null) {
                            msg = tr("لا يوجد تبويب لتطبيق الإعداد عليه")
                            return@OutlinedButton
                        }
                        TabStore.update(
                            ctx,
                            tab.copy(
                                proxyMode = ProxyMode.SOCKS5,
                                socksHost = host.trim(),
                                socksPort = port,
                                socksUser = user.trim(),
                                socksPass = pass
                            )
                        )
                        onTabsChanged()
                        msg = trf(
                            "طُبّق Webshare على «%s» عبر مرحّل محلي يحقن المصادقة — أعد تشغيل التبويب لتسري الإعدادات.",
                            tab.title
                        )
                    }
                ) { Text(tr("استخدام كإعداد التبويب")) }
            }
            if (msg.isNotEmpty()) Text(msg, style = MaterialTheme.typography.bodySmall)
            Text(
                tr("حد صادق: عناوين مراكز بيانات مشتركة — للاختبار فقط، وتوقّع تحديات Cloudflare على مواقع الذكاء الاصطناعي."),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
