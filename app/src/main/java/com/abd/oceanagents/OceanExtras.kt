package com.abd.oceanagents

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** إضافات v2.3 — أفكار واجهة شرعية من دراسة Multi Muse
 * (وسوم، أفاتار، منصات جاهزة، مكتبة برومبتات عربية، ثيمات،
 * إشعار تحديث آمن) مبنية من الصفر بأسلوبنا: لا كود ولا
 * محتوى منسوخ، لا حساب وسيط، لا دفع ولا دعوات، لا إرسال
 * أسئلة لأي وسيط مجاني، لا حقن JS في أي موقع، ولا تحديث
 * صامت أو من مصدر قابل للتبديل. */

// ---------- منصات الخانات ----------

/** منصة بداية الخانة: اختصار رابط فقط — الجلسة المعزولة
 * والبروكسي وكشف التسرب كما هي لكل منصة، والدخول يدوي. */
enum class SlotPlatform(val id: String, val url: String, val label: String) {
    MUSE("muse", "https://muse.ai", "Muse"),
    CHATGPT("chatgpt", "https://chatgpt.com", "ChatGPT"),
    GEMINI("gemini", "https://gemini.google.com", "Gemini"),
    CLAUDE("claude", "https://claude.ai", "Claude"),
    DEEPSEEK("deepseek", "https://chat.deepseek.com", "DeepSeek"),
    GROK("grok", "https://grok.com", "Grok"),
    MANUS("manus", "https://manus.im", "Manus"),
    CUSTOM("custom", "", "مخصص");

    companion object {
        fun fromId(id: String): SlotPlatform =
            entries.firstOrNull { it.id == id } ?: MUSE
    }
}

fun platformLabel(account: MuseAccount): String {
    val platform = SlotPlatform.fromId(account.platform)
    return if (platform == SlotPlatform.CUSTOM) {
        tr("مخصص") + if (account.startUrl.isNotBlank()) {
            " • " + account.startUrl.removePrefix("https://").substringBefore("/")
        } else ""
    } else {
        platform.label
    }
}

/** رابط بداية جلسة الحساب — الخانات القديمة بلا منصة محفوظة
 * تبقى muse.ai كما كانت تماماً. */
fun accountStartUrl(account: MuseAccount): String {
    val platform = SlotPlatform.fromId(account.platform)
    return if (platform == SlotPlatform.CUSTOM) {
        validateHttpsUrl(account.startUrl) ?: MUSE_HOME_URL
    } else {
        platform.url
    }
}

/** تحقق رابط مخصص: HTTPS فقط مع مضيف حقيقي. يعيد الرابط
 * منظفاً أو null — لا HTTP ولا روابط داخلية. */
fun validateHttpsUrl(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val withScheme = if (text.contains("://")) text else "https://$text"
    val uri = runCatching { Uri.parse(withScheme) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() != "https") return null
    val host = uri.host?.trim().orEmpty()
    if (host.isEmpty() || !host.contains(".") || host.contains(" ")) return null
    return withScheme
}

// ---------- الوسوم والأفاتار ----------

/** وسوم جاهزة — تُعرض عبر tr فتُترجم، والمخصصة تُعرض كما كتبها. */
val TAG_PRESETS = listOf("شغل", "شخصي", "عميل", "دراسة")

val AVATAR_EMOJIS = listOf(
    "🦉", "🦊", "🐺", "🦁", "🐯", "🐼", "🦅", "🐬",
    "🌊", "⭐", "🔥", "💎", "🚀", "🎯", "🧠", "⚙️"
)

/** ألوان أفاتار الحرف — تُحفظ كقيمة hex نصية. */
val AVATAR_COLORS = listOf(
    "0B7285", "10B981", "2563EB", "7C3AED",
    "DB2777", "D97706", "DC2626", "475569"
)

fun avatarColorOf(account: MuseAccount): Color {
    val parsed = account.avatarColor.trim().removePrefix("#")
        .toLongOrNull(16)
    return if (parsed != null) Color(0xFF000000 or parsed)
    else Color(0xFF0B7285)
}

/** أفاتار الخانة: إيموجي إن اختير، وإلا أول حرف من الاسم
 * على لون مختار — تمييز بصري سريع بدل الأرقام. */
@Composable
fun AccountAvatar(account: MuseAccount, size: Int = 44) {
    Box(
        Modifier.size(size.dp)
            .clip(CircleShape)
            .background(avatarColorOf(account).copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center
    ) {
        if (account.avatarEmoji.isNotBlank()) {
            Text(account.avatarEmoji, fontSize = (size * 0.52f).sp)
        } else {
            Box(
                Modifier.size(size.dp).clip(CircleShape)
                    .background(avatarColorOf(account)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    account.name.trim().take(1).ifEmpty { "؟" },
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = (size * 0.44f).sp
                )
            }
        }
    }
}

/** شرائح وسوم الحساب على البطاقة/الدرج. */
@Composable
fun AccountTagChips(tags: List<String>) {
    if (tags.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        tags.forEach { tag ->
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    tr(tag),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

// ---------- مكتبة البرومبتات العربية ----------

data class PromptTemplate(
    val id: String,
    val category: String,
    val title: String,
    val body: String,
    val custom: Boolean = false
)

val PROMPT_CATEGORIES = listOf(
    "عناوين", "ريلات", "دراسة", "عمل حر", "سوشيال", "برمجة", "قوالبي"
)

/** قوالب عربية أصلية كتبناها لعبد (عناوين وريلات ودراسة
 * وعمل حر وسوشيال وبرمجة) — ليست منسوخة من أي تطبيق.
 * {…} مواضع يملؤها بنفسه قبل الإرسال. */
val BUILTIN_PROMPTS: List<PromptTemplate> = listOf(
    PromptTemplate(
        "b1", "عناوين", "عنوان ريل يشد من أول ثانية",
        "اقترح 10 عناوين قصيرة لريل عن {الموضوع}، كل عنوان أقل من 6 كلمات، يثير فضول المشاهد من أول ثانية دون مبالغة كاذبة. رتّبها من الأقوى، واشرح بسطر واحد لماذا اخترت الأول."
    ),
    PromptTemplate(
        "b2", "عناوين", "10 عناوين بديلة لنفس الفكرة",
        "هذه فكرتي: {الفكرة}. اكتب 10 عناوين بديلة لها بأساليب مختلفة: سؤال، رقم، تحذير، سر، مقارنة. كل عنوان بسطر مستقل دون شرح."
    ),
    PromptTemplate(
        "b3", "عناوين", "عنوان ووصف يوتيوب",
        "اكتب عنوان يوتيوب ووصفاً من 3 أسطر لفيديو عن {الموضوع} موجه لجمهور عربي مبتدئ. العنوان واضح وفيه الكلمة المفتاحية، والوصف فيه فائدة المشاهدة و3 وسوم مناسبة."
    ),
    PromptTemplate(
        "b4", "ريلات", "سكربت ريل 30 ثانية",
        "اكتب سكربت ريل مدته 30 ثانية باللهجة الشامية عن {الموضوع}: هوك قوي بأول 3 ثوانٍ، ثم الفكرة بمثال واحد بسيط، ثم خاتمة بسؤال للمتابعين. قسّمه لأسطر قصيرة تناسب التعليق الصوتي."
    ),
    PromptTemplate(
        "b5", "ريلات", "هوك أول 3 ثوانٍ",
        "أعطني 8 جمل افتتاحية (هوك) لريل عن {الموضوع}، كل جملة أقل من 8 كلمات وتوقف الإبهام عن التمرير. تجنب العبارات المستهلكة مثل «لن تصدق»."
    ),
    PromptTemplate(
        "b6", "ريلات", "كابشن وهاشتاغات",
        "اكتب كابشن قصيراً بالشامية لريل عن {الموضوع} ينتهي بسؤال يفتح النقاش، ثم 8 هاشتاغات عربية وإنجليزية مناسبة دون حشو."
    ),
    PromptTemplate(
        "b7", "دراسة", "اشرح لي ببساطة",
        "اشرح {المفهوم} كأنني أسمعه لأول مرة: مثال من الحياة اليومية أولاً، ثم التعريف الدقيق، ثم خطأ شائع يقع فيه المبتدئون وكيف أتجنبه."
    ),
    PromptTemplate(
        "b8", "دراسة", "أسئلة مراجعة مع الحلول",
        "ضع 10 أسئلة مراجعة عن {الدرس} بمستويات متدرجة، واكتب الحلول في نهاية الرد منفصلة حتى أختبر نفسي قبل قراءتها."
    ),
    PromptTemplate(
        "b9", "دراسة", "خطة مذاكرة أسبوع",
        "ضع خطة مذاكرة 7 أيام لموضوع {الموضوع}، ساعة واحدة يومياً من الهاتف. كل يوم: الهدف، وما أراجعه، واختبار قصير من 3 أسئلة."
    ),
    PromptTemplate(
        "b10", "عمل حر", "عرض خدمة مقنع",
        "اكتب وصف خدمة لصفحة عمل حر: خدمتي {الخدمة}. ابدأ بمشكلة العميل، ثم ما سيحصل عليه بالضبط، ثم لماذا أنا، واختم بدعوة لمراسلتي. لغة بسيطة بلا وعود مبالغ فيها."
    ),
    PromptTemplate(
        "b11", "عمل حر", "رد مهذب على عميل",
        "اكتب رداً مهذباً وقصيراً على عميل قال: «{رسالة العميل}». الرد يحافظ على العلاقة، يوضح حدود الخدمة، ويقترح خطوة تالية واضحة."
    ),
    PromptTemplate(
        "b12", "عمل حر", "تسعير خدمة",
        "ساعدني أُسعّر خدمة {الخدمة}: اسألني أولاً عن الوقت والخبرة والسوق، ثم اقترح 3 باقات (أساسية ومتوسطة وكاملة) وما تشمله كل باقة."
    ),
    PromptTemplate(
        "b13", "سوشيال", "منشور فيسبوك يفتح نقاشاً",
        "اكتب منشور فيسبوك قصيراً بالشامية عن {الموضوع} يبدأ بقصة أو ملاحظة من الحياة، وينتهي بسؤال واحد يسهل على المتابعين الإجابة عنه."
    ),
    PromptTemplate(
        "b14", "سوشيال", "رد على تعليق سلبي",
        "اكتب 3 ردود هادئة ومحترفة على هذا التعليق السلبي: «{التعليق}». رد يمتص الغضب، ورد يصحح معلومة، ورد قصير ينهي النقاش بأدب."
    ),
    PromptTemplate(
        "b15", "سوشيال", "أفكار محتوى أسبوع كامل",
        "اقترح خطة محتوى 7 أيام لصفحة عن {مجال الصفحة}: كل يوم فكرة ريل أو منشور، والهوك المقترح، وأفضل وقت للنشر. أفكار قابلة للتنفيذ من الهاتف فقط."
    ),
    PromptTemplate(
        "b16", "برمجة", "اشرح هذا الخطأ",
        "هذا خطأ ظهر لي: {نص الخطأ}. اشرح سببه بلغة بسيطة، ثم الحل خطوة بخطوة، ثم كيف أتجنبه مستقبلاً. إن نقصتك معلومة اسألني عنها أولاً."
    ),
    PromptTemplate(
        "b17", "برمجة", "راجع كودي",
        "راجع هذا الكود: {الكود}. اذكر الأخطاء أولاً مرتبة بالأهمية، ثم التحسينات، ثم نسخة مصححة كاملة مع شرح ما تغيّر ولماذا."
    ),
    PromptTemplate(
        "b18", "برمجة", "خطة بناء تطبيق",
        "ضع خطة لبناء تطبيق أندرويد فكرته {الفكرة}: الشاشات الأساسية، البيانات المحفوظة، أصعب جزء تقنياً وكيف يُحل، ونسخة أولى صغيرة قابلة للتجربة خلال أسبوع."
    )
)

/** قوالب عبد الخاصة — ملف محلي، تدخل نسخة المدير الاحتياطية. */
object PromptStore {
    private const val FILE = "prompt_library.json"

    fun loadCustom(ctx: Context): MutableList<PromptTemplate> {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<PromptTemplate>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title", "").trim()
                val body = o.optString("body", "").trim()
                if (title.isEmpty() || body.isEmpty()) continue
                out += PromptTemplate(
                    id = o.optString("id", "c$i"),
                    category = o.optString("category", "قوالبي"),
                    title = title,
                    body = body,
                    custom = true
                )
            }
            out
        }.getOrDefault(mutableListOf())
    }

    fun saveCustom(ctx: Context, prompts: List<PromptTemplate>) {
        runCatching {
            val arr = JSONArray()
            prompts.filter { it.custom }.forEach { p ->
                arr.put(JSONObject().apply {
                    put("id", p.id)
                    put("category", p.category)
                    put("title", p.title)
                    put("body", p.body)
                })
            }
            File(ctx.filesDir, FILE).writeText(arr.toString())
        }
    }

    fun promptsJson(ctx: Context): JSONArray {
        val arr = JSONArray()
        loadCustom(ctx).forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("category", p.category)
                put("title", p.title)
                put("body", p.body)
            })
        }
        return arr
    }

    /** دمج قوالب من نسخة احتياطية: الجديد يُضاف، والمكرر
     * (نفس العنوان والنص) يُتخطى. يعيد عدد المضاف. */
    fun importPrompts(ctx: Context, arr: JSONArray?): Int {
        if (arr == null) return 0
        val existing = loadCustom(ctx)
        val keys = existing.map { it.title + "\n" + it.body }.toMutableSet()
        var added = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("title", "").trim()
            val body = o.optString("body", "").trim()
            if (title.isEmpty() || body.isEmpty()) continue
            val key = title + "\n" + body
            if (key in keys) continue
            keys += key
            existing += PromptTemplate(
                id = "c" + System.currentTimeMillis() + "-" + i,
                category = o.optString("category", "قوالبي"),
                title = title,
                body = body,
                custom = true
            )
            added++
        }
        if (added > 0) saveCustom(ctx, existing)
        return added
    }
}

/** شاشة مكتبة البرومبتات العربية: بحث وتصنيفات ونسخ بلمسة
 * و«اسأل» = نسخ + فتح خانة يختارها فيلصق بنفسه. لا حقن في
 * أي موقع ولا إرسال لأي وسيط — مصرّح به أعلى الشاشة. */
@Composable
fun PromptLibraryScreen(ctx: Context, onBack: () -> Unit) {
    var custom by remember { mutableStateOf(PromptStore.loadCustom(ctx)) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf("") }
    var askFor by remember { mutableStateOf<PromptTemplate?>(null) }
    var editing by remember { mutableStateOf<PromptTemplate?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteFor by remember { mutableStateOf<PromptTemplate?>(null) }
    val clipboard = LocalClipboardManager.current

    fun refresh() {
        custom = PromptStore.loadCustom(ctx)
    }

    fun copyPrompt(prompt: PromptTemplate) {
        clipboard.setText(AnnotatedString(prompt.body))
        notice = trf("نُسخ قالب «%s» — الصقه حيث تريد.", prompt.title)
    }

    val all = BUILTIN_PROMPTS + custom
    val q = query.trim().lowercase()
    val visible = all.filter { p ->
        (category == null || p.category == category) &&
            (q.isEmpty() || p.title.lowercase().contains(q) ||
                p.body.lowercase().contains(q) ||
                p.category.lowercase().contains(q))
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OceanHeroHeader(
            title = "Ocean Agents",
            subtitle = tr("مكتبة البرومبتات العربية"),
            tagline = tr("قوالب جاهزة للعناوين والريلات والدراسة والعمل الحر"),
            compact = true
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = tr("رجوع"))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    tr("مكتبة البرومبتات"),
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    tr("«اسأل» ينسخ القالب ويفتح الخانة التي تختارها لتلصقه بنفسك — التطبيق لا يحقن نصاً في أي موقع ولا يرسل أسئلتك لأي وسيط."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (notice.isNotEmpty()) {
            Text(notice, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            label = { Text(tr("بحث في القوالب")) },
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = category == null,
                onClick = { category = null },
                label = { Text(trf("الكل (%s)", all.size.toString())) }
            )
            PROMPT_CATEGORIES.forEach { cat ->
                val count = all.count { it.category == cat }
                if (count > 0 || cat == "قوالبي") {
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = if (category == cat) null else cat },
                        label = { Text(trf("%s (%s)", tr(cat), count.toString())) }
                    )
                }
            }
        }
        if (visible.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    tr("لا قالب يطابق البحث أو التصنيف — غيّر كلمة البحث أو اختر «الكل»."),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(visible, key = { it.id }) { prompt ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    prompt.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    Modifier.clip(RoundedCornerShape(50))
                                        .background(
                                            MaterialTheme.colorScheme.secondaryContainer
                                        )
                                        .padding(horizontal = 10.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        tr(prompt.category),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme
                                            .onSecondaryContainer
                                    )
                                }
                            }
                            Text(
                                prompt.body,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { copyPrompt(prompt) }) {
                                    Icon(
                                        Icons.Filled.ContentCopy,
                                        contentDescription = null
                                    )
                                    Text(tr("نسخ"))
                                }
                                Button(onClick = { askFor = prompt }) {
                                    Icon(Icons.Filled.Send, contentDescription = null)
                                    Text(tr("اسأل"))
                                }
                                if (prompt.custom) {
                                    OutlinedButton(onClick = {
                                        editing = prompt
                                        showEditor = true
                                    }) {
                                        Icon(Icons.Filled.Edit, contentDescription = null)
                                        Text(tr("تعديل"))
                                    }
                                    OutlinedButton(onClick = { deleteFor = prompt }) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = null
                                        )
                                        Text(tr("حذف"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Button(
            onClick = { editing = null; showEditor = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text(tr("إضافة قالب خاص"), style = MaterialTheme.typography.titleMedium)
        }
    }

    askFor?.let { prompt ->
        val accounts = remember { MuseAccountStore.loadAccounts(ctx) }
        AlertDialog(
            onDismissRequest = { askFor = null },
            title = { Text(trf("اسأل بقالب «%s»", prompt.title)) },
            text = {
                Column(
                    Modifier.heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        tr("اختر الخانة: يُنسخ القالب أولاً ثم تُفتح جلستها المعزولة لتلصقه بنفسك وترسله. لا يُحقن أي نص في الموقع."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (accounts.isEmpty()) {
                        Text(
                            tr("لا حسابات بعد — أضف حساباً من مدير الحسابات أولاً، أو انسخ القالب والصقه حيث تريد."),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        accounts.forEach { account ->
                            Card(
                                Modifier.fillMaxWidth().clickable {
                                    clipboard.setText(AnnotatedString(prompt.body))
                                    askFor = null
                                    openMuseAccount(ctx, account.slot)
                                }
                            ) {
                                Row(
                                    Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    AccountAvatar(account, 40)
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            account.name,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            platformLabel(account),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    AccountStatusChip(account.status)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { askFor = null }) { Text(tr("إغلاق")) }
            }
        )
    }

    if (showEditor) {
        var title by remember(editing?.id) {
            mutableStateOf(editing?.title ?: "")
        }
        var body by remember(editing?.id) {
            mutableStateOf(editing?.body ?: "")
        }
        var cat by remember(editing?.id) {
            mutableStateOf(editing?.category ?: "قوالبي")
        }
        var error by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = {
                Text(
                    if (editing == null) tr("إضافة قالب خاص")
                    else tr("تعديل قالب خاص")
                )
            },
            text = {
                Column(
                    Modifier.heightIn(max = 540.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        label = { Text(tr("عنوان القالب")) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PROMPT_CATEGORIES.forEach { c ->
                            FilterChip(
                                selected = cat == c,
                                onClick = { cat = c },
                                label = { Text(tr(c)) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text(tr("نص القالب — استعمل {موضع} لما تملؤه لاحقاً")) },
                        modifier = Modifier.fillMaxWidth()
                            .heightIn(min = 110.dp, max = 220.dp)
                    )
                    if (error.isNotEmpty()) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isBlank() || body.isBlank()) {
                        error = tr("اكتب عنواناً ونصاً للقالب أولاً.")
                        return@Button
                    }
                    val list = PromptStore.loadCustom(ctx)
                    val current = editing
                    if (current == null) {
                        list += PromptTemplate(
                            id = "c" + System.currentTimeMillis(),
                            category = cat,
                            title = title.trim(),
                            body = body.trim(),
                            custom = true
                        )
                    } else {
                        val idx = list.indexOfFirst { it.id == current.id }
                        if (idx >= 0) {
                            list[idx] = current.copy(
                                category = cat,
                                title = title.trim(),
                                body = body.trim()
                            )
                        }
                    }
                    PromptStore.saveCustom(ctx, list)
                    notice = tr("حُفظ القالب في «قوالبي».")
                    showEditor = false
                    refresh()
                }) { Text(tr("حفظ")) }
            },
            dismissButton = {
                OutlinedButton(onClick = { showEditor = false }) {
                    Text(tr("إلغاء"))
                }
            }
        )
    }

    deleteFor?.let { prompt ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text(trf("حذف قالب «%s»؟", prompt.title)) },
            text = { Text(tr("يُحذف قالبك الخاص نهائياً. القوالب الجاهزة لا تُحذف.")) },
            confirmButton = {
                Button(onClick = {
                    PromptStore.saveCustom(
                        ctx,
                        PromptStore.loadCustom(ctx).filter { it.id != prompt.id }
                    )
                    notice = tr("حُذف القالب.")
                    deleteFor = null
                    refresh()
                }) { Text(tr("حذف")) }
            },
            dismissButton = {
                OutlinedButton(onClick = { deleteFor = null }) {
                    Text(tr("إلغاء"))
                }
            }
        )
    }
}

// ---------- منتقي الثيمات ----------

/** حوار اختيار لوحة الألوان: تُطبَّق فوراً على التطبيق كله
 * وتُحفظ، وشارة الإصدار أعلى الترويسة تبقى ظاهرة دائماً. */
@Composable
fun OceanThemePickerDialog(ctx: Context, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("ثيمات Ocean")) },
        text = {
            Column(
                Modifier.heightIn(max = 540.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    tr("اختر لوحة ألوان — تُطبَّق فوراً على التطبيق كله بفاتحه وداكنه، وشارة «الإصدار» أعلى الترويسة تبقى ظاهرة في كل ثيم."),
                    style = MaterialTheme.typography.bodySmall
                )
                OceanPaletteId.entries.forEach { id ->
                    val def = oceanPaletteDef(id)
                    Card(
                        Modifier.fillMaxWidth().clickable {
                            OceanPrefs.set(ctx, id)
                        }
                    ) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                def.swatch.forEach { color ->
                                    Box(
                                        Modifier.size(22.dp).clip(CircleShape)
                                            .background(color)
                                    )
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    tr(id.labelAr),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    tr(id.descAr),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (OceanPrefs.palette == id) {
                                Text(
                                    tr("الحالي"),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("إغلاق")) }
        }
    )
}

// ---------- إشعار تحديث آمن ----------

/** فحص تحديث من مستودع عبد نفسه على GitHub فقط: يعرض رقم
 * الإصدار الأحدث ورابط صفحة الإصدار، والتنزيل والتثبيت
 * بقرار عبد وحده. لا تحديث صامت ولا مصدر خارجي قابل
 * للتبديل — الفرق الجوهري عن قناة تحديث Bagamber. */
object OceanUpdate {
    private const val PREFS = "ocean_update"
    private const val LATEST_URL =
        "https://api.github.com/repos/abdfaith82/Ocean-Agents/releases/latest"
    const val RELEASES_PAGE =
        "https://github.com/abdfaith82/Ocean-Agents/releases"

    data class Latest(val tag: String, val pageUrl: String)

    sealed interface Result {
        data class Newer(val latest: Latest) : Result
        data object UpToDate : Result
        data object Failed : Result
    }

    /** فحص تلقائي مقتصد: مرة واحدة في اليوم كحد أقصى. */
    fun autoCheckDue(ctx: Context): Boolean {
        val last = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong("last_auto_check", 0L)
        return System.currentTimeMillis() - last >= 24L * 60L * 60L * 1000L
    }

    fun markAutoChecked(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("last_auto_check", System.currentTimeMillis())
            .apply()
    }

    /** مقارنة إصدارات رقمية: "v2.3" أكبر من "2.2". */
    fun isNewer(tag: String, current: String): Boolean {
        fun parts(v: String): List<Int> = v.trim().removePrefix("v")
            .removePrefix("V")
            .split(".")
            .map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(tag)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** طلب شبكة واحد صغير — يُستدعى من خيط IO فقط. */
    fun check(): Result {
        return runCatching {
            val conn = URL(LATEST_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "Ocean-Agents-Android")
            try {
                if (conn.responseCode != 200) return Result.Failed
                val text = conn.inputStream.bufferedReader()
                    .use { it.readText().take(100_000) }
                val json = JSONObject(text)
                val tag = json.optString("tag_name", "").trim()
                val page = json.optString("html_url", "").trim()
                if (tag.isEmpty()) return Result.Failed
                if (isNewer(tag, OCEAN_VERSION)) {
                    Result.Newer(
                        Latest(tag, page.ifEmpty { RELEASES_PAGE })
                    )
                } else {
                    Result.UpToDate
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(Result.Failed)
    }
}

/** حوار نتيجة فحص التحديث اليدوي — الفشل يُقال بصراحة هنا
 * فقط؛ الفحص التلقائي اليومي صامت عند الفشل أو عدم الجديد. */
@Composable
fun OceanUpdateDialog(ctx: Context, onDismiss: () -> Unit) {
    var checking by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<OceanUpdate.Result?>(null) }
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val r = withContext(Dispatchers.IO) { OceanUpdate.check() }
        result = r
        checking = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("فحص التحديثات")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    trf("إصدارك الحالي: %s", OCEAN_VERSION),
                    style = MaterialTheme.typography.bodyMedium
                )
                when {
                    checking -> Text(
                        tr("جارٍ الفحص من مستودعك على GitHub…"),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    result is OceanUpdate.Result.Newer -> {
                        val latest = (result as OceanUpdate.Result.Newer).latest
                        Text(
                            trf(
                                "يوجد إصدار أحدث: %s — التنزيل والتثبيت بقرارك وحدك من صفحة الإصدارات، لا تحديث صامت أبداً.",
                                latest.tag
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse(latest.pageUrl)
                                    )
                                )
                            }
                        }) { Text(tr("فتح صفحة الإصدار")) }
                    }
                    result is OceanUpdate.Result.UpToDate -> Text(
                        tr("أنت على أحدث إصدار منشور في مستودعك."),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    else -> Text(
                        tr("تعذّر الفحص — لا اتصال أو لم يرد GitHub. جرّب لاحقاً؛ التطبيق يعمل كما هو دون أي تغيير."),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (!checking) {
                    OutlinedButton(onClick = {
                        checking = true
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                OceanUpdate.check()
                            }
                            result = r
                            checking = false
                        }
                    }) { Text(tr("إعادة الفحص")) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("إغلاق")) }
        }
    )
}

/** تنبيه إصدار أحدث من الفحص التلقائي اليومي — يظهر فقط
 * عند وجود جديد فعلاً، وزرّه يفتح صفحة الإصدار لا أكثر. */
@Composable
fun OceanUpdateNoticeDialog(
    ctx: Context,
    latest: OceanUpdate.Latest,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("يوجد إصدار أحدث من Ocean")) },
        text = {
            Text(
                trf(
                    "إصدارك %s والأحدث في مستودعك %s. افتح صفحة الإصدار ونزّل المضغوط متى أردت — لا شيء يُثبَّت دون قرارك.",
                    OCEAN_VERSION,
                    latest.tag
                ),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(onClick = {
                runCatching {
                    ctx.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(latest.pageUrl))
                    )
                }
                onDismiss()
            }) { Text(tr("فتح صفحة الإصدار")) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text(tr("لاحقاً")) }
        }
    )
}
