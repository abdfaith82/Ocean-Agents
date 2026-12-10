package com.abd.oceanagents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** مستشار VPN (v1.4 — dest 27): سؤالان يعطيان الحكم الجاهز
 * من منطق صفحة «بديل مجاني 100% للبروكسي». نصيحة فقط — لا
 * يغيّر أي إعداد بنفسه، والتطبيق يكون من حوار التبويب أو
 * بطاقة VPN. وما يُبنى أبداً: تضمين Proton أو Windscribe
 * كعملاء داخل التطبيق (تطبيقات منفصلة، ونفق VPN واحد على
 * الجهاز في المرة). أما WARP فصار مدمجاً في v1.5 عبر
 * البروتوكول نفسه (WarpClient + محرك WireGuard) لا عبر
 * تطبيق WARP الخارجي. */

/** أين الهاتف الاحتياطي؟ */
enum class SpareLocation { US_CA, JP_SG, OTHER }

/** ماذا تريد؟ */
enum class AdvisorPurpose { LOGGED_IN, GENERAL }

/** مفاتيح الحكم الستة — النصوص في الواجهة عبر tr() حتى
 * تبقى كل العربية في القاموس. */
enum class AdvisorVerdict {
    US_CA_LOGGED, US_CA_GENERAL,
    JP_SG_LOGGED, JP_SG_GENERAL,
    OTHER_LOGGED, OTHER_GENERAL
}

/** الحكم الجاهز من السؤالين (دالة نقية بلا Compose). */
fun adviseVpn(location: SpareLocation, purpose: AdvisorPurpose): AdvisorVerdict = when (location) {
    SpareLocation.US_CA -> if (purpose == AdvisorPurpose.LOGGED_IN) AdvisorVerdict.US_CA_LOGGED else AdvisorVerdict.US_CA_GENERAL
    SpareLocation.JP_SG -> if (purpose == AdvisorPurpose.LOGGED_IN) AdvisorVerdict.JP_SG_LOGGED else AdvisorVerdict.JP_SG_GENERAL
    SpareLocation.OTHER -> if (purpose == AdvisorPurpose.LOGGED_IN) AdvisorVerdict.OTHER_LOGGED else AdvisorVerdict.OTHER_GENERAL
}

private fun verdictTitle(v: AdvisorVerdict): String = when (v) {
    AdvisorVerdict.US_CA_LOGGED -> tr("Tailscale أولاً — أفضل طريق لجلسة مسجّلة")
    AdvisorVerdict.US_CA_GENERAL -> tr("Tailscale أولاً — وبدائل مجانية للتصفح العام")
    AdvisorVerdict.JP_SG_LOGGED -> tr("Tailscale ممكن — لكن الدعم غير مؤكد")
    AdvisorVerdict.JP_SG_GENERAL -> tr("Tailscale ممكن — وبدائل مجانية للتصفح العام")
    AdvisorVerdict.OTHER_LOGGED -> tr("تخطَّ Tailscale — ابدأ بـ Proton VPN Free ثم WARP المدمج")
    AdvisorVerdict.OTHER_GENERAL -> tr("Proton VPN Free ثم WARP المدمج — ومجاني للتصفح العام")
}

private fun verdictBody(v: AdvisorVerdict): String = when (v) {
    AdvisorVerdict.US_CA_LOGGED -> tr("الهاتف الاحتياطي في أمريكا/كندا يعطيك IP سكنياً حقيقياً عبر Tailscale (exit node) — أنظف طريق لجلسة muse.ai مسجّلة، لأن عناوين مراكز البيانات تُتحدّى غالباً. ثبّت Tailscale على الهاتف الاحتياطي وفعّل «Run as exit node»، ثم املأ إعداد التبويب بزر Tailscale في حوار التبويب.")
    AdvisorVerdict.US_CA_GENERAL -> tr("الهاتف الاحتياطي في أمريكا/كندا يعطيك IP سكنياً حقيقياً عبر Tailscale (exit node) — أفضل خيار. ولو كان تصفحاً عاماً فقط فخوادم VPNGate المجانية أو بروكسي SOCKS5 مجاني تكفي للصفحات العامة (لا لحسابات).")
    AdvisorVerdict.JP_SG_LOGGED -> tr("Tailscale ممكن من اليابان/سنغافورة، لكن دعم muse.ai من هناك غير مؤكد — جرّبه أولاً، فإن فشل فالبديل Proton VPN Free ثم WARP المدمج من بطاقة WARP في شاشة VPN. ولا تستخدم Tor أو قوائم البروكسي العامة لجلسة مسجّلة أبداً.")
    AdvisorVerdict.JP_SG_GENERAL -> tr("Tailscale ممكن من اليابان/سنغافورة، لكن دعمه غير مؤكد. وللتصفح العام فقط فخوادم VPNGate المجانية أو بروكسي SOCKS5 مجاني تكفي للصفحات العامة (لا لحسابات).")
    AdvisorVerdict.OTHER_LOGGED -> tr("تخطَّ Tailscale: الهاتف الاحتياطي خارج أمريكا/كندا لن يفيد muse.ai (محجوب جغرافياً إلا أمريكا/كندا). ابدأ بـ Proton VPN Free ثم WARP المدمج من بطاقة WARP في شاشة VPN — ولا تستخدم Tor أو قوائم البروكسي العامة لجلسة مسجّلة أبداً، فمخارجها تُحجب أو تُتحدّى وغالبها يموت خلال دقائق.")
    AdvisorVerdict.OTHER_GENERAL -> tr("تخطَّ Tailscale للتصفح العام: ابدأ بـ Proton VPN Free ثم WARP المدمج من بطاقة WARP في شاشة VPN. وخوادم VPNGate المجانية أو بروكسي SOCKS5 مجاني مقبولة للصفحات العامة فقط — لا تدخل حسابات أو كلمات سر أو مدفوعات عبرها أبداً.")
}

/** شاشة مستشار VPN (dest 27). */
@Composable
fun VpnAdvisorTab() {
    var location by remember { mutableStateOf(SpareLocation.US_CA) }
    var purpose by remember { mutableStateOf(AdvisorPurpose.LOGGED_IN) }
    val verdict = adviseVpn(location, purpose)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(tr("مستشار VPN"), style = MaterialTheme.typography.titleLarge)
        Text(
            tr("سؤالان يعطيان الحكم الجاهز — نصيحة فقط، لا يغيّر أي إعداد بنفسه."),
            style = MaterialTheme.typography.bodyMedium
        )
        Text(tr("أين الهاتف الاحتياطي؟"), style = MaterialTheme.typography.titleMedium)
        listOf(
            SpareLocation.US_CA to tr("أمريكا/كندا"),
            SpareLocation.JP_SG to tr("اليابان/سنغافورة"),
            SpareLocation.OTHER to tr("بلد آخر (مثل الأردن)")
        ).forEach { (value, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = location == value, onClick = { location = value })
                Text(label)
            }
        }
        Text(tr("ماذا تريد؟"), style = MaterialTheme.typography.titleMedium)
        listOf(
            AdvisorPurpose.LOGGED_IN to tr("جلسة مسجّلة على muse.ai"),
            AdvisorPurpose.GENERAL to tr("تصفح عام")
        ).forEach { (value, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = purpose == value, onClick = { purpose = value })
                Text(label)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(verdictTitle(verdict), style = MaterialTheme.typography.titleMedium)
                Text(verdictBody(verdict), style = MaterialTheme.typography.bodyMedium)
            }
        }
        SoftCard {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("⚠ عناوين مراكز البيانات تُتحدّى"), style = MaterialTheme.typography.titleMedium)
                Text(
                    tr("عناوين مراكز البيانات المشتركة (VPNGate وWebshare المجاني وWARP والبروكسيات العامة) تُتحدّى غالباً على مواقع الذكاء الاصطناعي — تحديات Cloudflare وصفحات تسجيل دخول — لأنها معروفة بأنها ليست سكنية. لجلسة مسجّلة يبقى IP سكني من هاتف احتياطي (Tailscale) أو VPN موثوق أفضل، واختبار DataImpulse بـ 5 دولارات هو الطريق الحاسم الأرخص إن لم يتوفر هاتف احتياطي."),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

/** بطاقة دليل Tailscale (v1.4) — تُعرض في حوار التبويب عند
 * اختيار إعداد Tailscale (127.0.0.1:1055). الخطوات كما في
 * صفحة البدائل، مع الحدود الصادقة في البطاقة نفسها. */
@Composable
fun TailscaleGuideCard() {
    SoftCard {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("دليل Tailscale — خطوات الإعداد"), style = MaterialTheme.typography.titleMedium)
            Text(tr("1) ثبّت Tailscale على الهاتف الاحتياطي وفعّل «Run as exit node» واعتمده في وحدة التحكم."), style = MaterialTheme.typography.bodySmall)
            Text(tr("2) في Termux على هذا الهاتف شغّل:"), style = MaterialTheme.typography.bodySmall)
            Text("tailscaled --tun=userspace-networking --socks5-server=127.0.0.1:1055", style = MaterialTheme.typography.bodySmall)
            Text(tr("3) ثم:"), style = MaterialTheme.typography.bodySmall)
            Text("tailscale up --exit-node=<اسم الهاتف>", style = MaterialTheme.typography.bodySmall)
            Text(
                tr("حدود صادقة: إن كان الهاتف الاحتياطي في الأردن (أو خارج أمريكا/كندا) فلن يفيد muse.ai — محجوب جغرافياً إلا أمريكا/كندا. والهاتف الاحتياطي يجب أن يبقى موصولاً بالشاحن وبطاريته غير مقيّدة، وقد يكون الاتصال بطيئاً."),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
