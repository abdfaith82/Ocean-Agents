package com.abd.oceanagents

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** بطاقة اختبار IP موسّعة (v1.4) في المدير: IP الخروج + البلد
 * + النوع لكل تبويب عبر مسار التبويب نفسه (ipinfo.io المجاني)،
 * مع قائمة تحقق: فتح chatgpt.com وclaude.ai بدون تسجيل دخول
 * أولاً — الزرّان يفتحان الرابطين في تبويب جديد فقط، بلا أي
 * أتمتة أو حقن أو كشط؛ وتسجيل الدخول فقط إن حمّلتا نظيفتين. */
@Composable
fun IpTestCard(
    ctx: Context,
    scope: CoroutineScope,
    tabs: List<TabRecord>,
    onOpenUrl: (String) -> Unit
) {
    // id التبويب ← نتيجته؛ غياب المفتاح = لم يُفحص بعد، وقيمة null
    // = فُحص وفشل (بخلاف عدم الفحص).
    var results by remember { mutableStateOf<Map<Int, IpInfo?>>(emptyMap()) }

    fun checkTab(tab: TabRecord) {
        scope.launch(Dispatchers.IO) {
            val info = IpCheck.fetchIpInfoForTab(ctx, tab)
            withContext(Dispatchers.Main) { results = results + (tab.id to info) }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("اختبار IP لكل تبويب"), style = MaterialTheme.typography.titleMedium)
            Text(
                tr("يفحص IP الخروج والبلد والنوع عبر مسار كل تبويب نفسه (ipinfo.io المجاني). النوع يُشتق من اسم الشبكة فقط — وإن لم يكن مؤكداً يظهر «غير مؤكد»."),
                style = MaterialTheme.typography.bodySmall
            )
            if (tabs.isEmpty()) {
                Text(tr("لا توجد تبويبات بعد."), style = MaterialTheme.typography.bodySmall)
            }
            tabs.forEach { tab ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            trf("%s • %s", tab.title, proxyModeLabel(tab.proxyMode)),
                            style = MaterialTheme.typography.titleSmall
                        )
                        val info = results[tab.id]
                        Text(
                            when {
                                !results.containsKey(tab.id) -> tr("لم يُفحص بعد")
                                info == null -> tr("تعذّر الفحص — تحقق من البروكسي والإنترنت")
                                else -> trf(
                                    "IP: %s • البلد: %s • النوع: %s",
                                    info.ip, info.country ?: "—", ipKindLabel(info.kind)
                                )
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedButton(onClick = { checkTab(tab) }) { Text(tr("فحص")) }
                }
            }
            Button(
                onClick = { tabs.forEach { checkTab(it) } },
                modifier = Modifier.fillMaxWidth()
            ) { Text(tr("فحص الكل")) }
            Text(tr("قائمة التحقق قبل تسجيل الدخول"), style = MaterialTheme.typography.titleSmall)
            Text(
                tr("افتح chatgpt.com وclaude.ai بدون تسجيل دخول أولاً — إن حمّلتا نظيفتين سجّل الدخول، وإن ظهر تحدٍّ أو حجب فلا تسجّل الدخول من هذا الـ IP."),
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onOpenUrl("https://chatgpt.com") }) {
                    Text(tr("فتح chatgpt.com"))
                }
                OutlinedButton(onClick = { onOpenUrl("https://claude.ai") }) {
                    Text(tr("فتح claude.ai"))
                }
            }
        }
    }
}
