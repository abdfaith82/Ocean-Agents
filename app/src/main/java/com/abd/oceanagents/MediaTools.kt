package com.abd.oceanagents

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** مسودة مقطع ترجمة أثناء التحرير (أوقات نصية بصيغة HH:MM:SS,mmm). */
private data class CueDraft(val start: String, val end: String, val text: String)

private fun writeTextToUri(ctx: Context, uri: Uri?, text: String?) {
    if (uri == null || text == null) return
    val ok = runCatching {
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
    }.getOrDefault(false)
    Toast.makeText(ctx, if (ok) tr("تم حفظ ملف الترجمة") else tr("تعذّر الحفظ"), Toast.LENGTH_SHORT).show()
}

/**
 * أدوات الوسائط (v1.2): قص ودمج وضغط واستخراج صوت وترجمة وتدرج لوني
 * لملفات موجودة على الجهاز. لا تولّد فيديو جديداً، وتوليد الفيديو
 * من Muse غير متاح لهذا الحساب (403) — يُقال ذلك صراحة في الواجهة.
 */
@Composable
fun MediaToolsTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tool by remember { mutableIntStateOf(0) } // 0 قص، 1 دمج، 2 ضغط، 3 صوت، 4 ترجمة، 5 تدرج
    var video by remember { mutableStateOf<File?>(null) }
    var videoName by remember { mutableStateOf("") }
    var probe by remember { mutableStateOf<MediaProbe?>(null) }
    var video2 by remember { mutableStateOf<File?>(null) }
    var video2Name by remember { mutableStateOf("") }
    var probe2 by remember { mutableStateOf<MediaProbe?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var trimStart by remember { mutableStateOf("") }
    var trimEnd by remember { mutableStateOf("") }
    var preset by remember { mutableStateOf(CompressPreset.WEB) }
    var gradePreset by remember { mutableStateOf(GradePreset.CINEMATIC_WARM) }
    var drafts by remember { mutableStateOf<List<CueDraft>>(emptyList()) }
    var subFormat by remember { mutableStateOf("srt") }
    var subWarnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingSubText by remember { mutableStateOf<String?>(null) }
    var pendingSubName by remember { mutableStateOf("video.srt") }

    fun probeText(p: MediaProbe?): String {
        val pr = p ?: return ""
        val dur = "%.1f".format(pr.durationSec)
        val res = if (pr.width > 0) "${pr.width}×${pr.height}" else "—"
        return trf("المدة %s ث • %s • فيديو %s • صوت %s", dur, res, pr.videoMime ?: "—", pr.audioMime ?: "بلا صوت")
    }

    fun onVideoPicked(uri: Uri?) {
        if (uri == null) return
        busy = true
        status = tr("جارٍ نسخ الملف…")
        scope.launch {
            val file = withContext(Dispatchers.IO) { copyUriToCache(ctx, uri, "mediatools", ".mp4") }
            if (file == null) {
                status = tr("تعذّرت قراءة الفيديو")
            } else {
                video = file
                videoName = file.name
                probe = withContext(Dispatchers.IO) { probeVideo(file).getOrNull() }
                status = if (probe != null) tr("تم اختيار الفيديو") else tr("تم اختيار الفيديو لكن تعذّرت قراءة معلوماته")
            }
            busy = false
        }
    }

    fun onVideo2Picked(uri: Uri?) {
        if (uri == null) return
        busy = true
        status = tr("جارٍ نسخ الملف الثاني…")
        scope.launch {
            val file = withContext(Dispatchers.IO) { copyUriToCache(ctx, uri, "mediatools2", ".mp4") }
            if (file == null) {
                status = tr("تعذّرت قراءة الفيديو الثاني")
            } else {
                video2 = file
                video2Name = file.name
                probe2 = withContext(Dispatchers.IO) { probeVideo(file).getOrNull() }
                status = tr("تم اختيار الفيديو الثاني")
            }
            busy = false
        }
    }

    fun onSubLoaded(uri: Uri?) {
        if (uri == null) return
        busy = true
        status = tr("جارٍ قراءة ملف الترجمة…")
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            }
            if (text == null) {
                status = tr("تعذّر قراءة الملف")
            } else {
                parseSrt(text)
                    .onSuccess { list ->
                        drafts = list.map { CueDraft(formatSrtTime(it.startMs), formatSrtTime(it.endMs), it.text) }
                        status = trf("حُمّلت %s مقاطع ترجمة — راجعها ثم احفظ", list.size)
                    }
                    .onFailure { status = trf("تعذّر تحليل الملف: %s", it.message?.take(120)) }
            }
            busy = false
        }
    }

    fun savePickedVideo(name: String, file: File, onDone: (Boolean) -> Unit) {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { saveMediaToDownloads(ctx, file, name, "video/mp4") }
            onDone(saved)
        }
    }

    fun runTrim() {
        val f = video
        if (f == null) {
            status = tr("اختر فيديو أولاً")
            return
        }
        val sMs = ((trimStart.trim().toDoubleOrNull() ?: -1.0) * 1000).toLong()
        val eMs = ((trimEnd.trim().toDoubleOrNull() ?: -1.0) * 1000).toLong()
        if (sMs < 0 || eMs <= sMs) {
            status = tr("أدخل وقت بداية ونهاية صحيحين بالثواني (مثال: 5 و 12.5)")
            return
        }
        busy = true
        status = tr("جارٍ القص بلا إعادة ترميز…")
        scope.launch {
            val out = File(ctx.cacheDir, "trim-${System.currentTimeMillis()}.mp4")
            trimVideo(f, sMs, eMs, out)
                .onSuccess { file ->
                    val name = "ocean-trim-${System.currentTimeMillis()}.mp4"
                    val sizeMb = "%.1f".format(file.length() / 1048576.0)
                    savePickedVideo(name, file) { saved ->
                        status = if (saved) trf("تم القص وحُفظ في التنزيلات: %s (%s م.ب)", name, sizeMb)
                        else tr("تم القص لكن تعذّر الحفظ في التنزيلات")
                        busy = false
                    }
                }
                .onFailure {
                    status = trf("تعذّر القص: %s", it.message?.take(160))
                    busy = false
                }
        }
    }

    fun runJoin() {
        val f1 = video
        val f2 = video2
        if (f1 == null || f2 == null) {
            status = tr("اختر المقطعين أولاً")
            return
        }
        busy = true
        status = tr("جارٍ الدمج بلا إعادة ترميز…")
        scope.launch {
            val out = File(ctx.cacheDir, "join-${System.currentTimeMillis()}.mp4")
            joinVideos(f1, f2, out)
                .onSuccess { file ->
                    val name = "ocean-join-${System.currentTimeMillis()}.mp4"
                    val sizeMb = "%.1f".format(file.length() / 1048576.0)
                    savePickedVideo(name, file) { saved ->
                        status = if (saved) trf("تم الدمج وحُفظ في التنزيلات: %s (%s م.ب)", name, sizeMb)
                        else tr("تم الدمج لكن تعذّر الحفظ في التنزيلات")
                        busy = false
                    }
                }
                .onFailure {
                    status = trf("تعذّر الدمج: %s", it.message?.take(200))
                    busy = false
                }
        }
    }

    fun runCompress() {
        val f = video
        if (f == null) {
            status = tr("اختر فيديو أولاً")
            return
        }
        busy = true
        status = tr("جارٍ الضغط (إعادة ترميز H.264)… قد يستغرق دقائق للمقاطع الطويلة")
        scope.launch {
            val out = File(ctx.cacheDir, "compress-${System.currentTimeMillis()}.mp4")
            compressVideo(ctx, f, preset, out)
                .onSuccess { file ->
                    val name = "ocean-compress-${System.currentTimeMillis()}.mp4"
                    val sizeMb = "%.1f".format(file.length() / 1048576.0)
                    savePickedVideo(name, file) { saved ->
                        status = if (saved) trf("تم الضغط وحُفظ في التنزيلات: %s (%s م.ب)", name, sizeMb)
                        else tr("تم الضغط لكن تعذّر الحفظ في التنزيلات")
                        busy = false
                    }
                }
                .onFailure {
                    status = trf("تعذّر الضغط: %s", it.message?.take(200))
                    busy = false
                }
        }
    }

    fun runExtract() {
        val f = video
        if (f == null) {
            status = tr("اختر فيديو أولاً")
            return
        }
        busy = true
        status = tr("جارٍ استخراج الصوت بلا إعادة ترميز…")
        scope.launch {
            val out = File(ctx.cacheDir, "audio-${System.currentTimeMillis()}.m4a")
            extractAudio(f, out)
                .onSuccess { file ->
                    val name = "ocean-audio-${System.currentTimeMillis()}.m4a"
                    val saved = withContext(Dispatchers.IO) { saveMediaToDownloads(ctx, file, name, "audio/mp4") }
                    val sizeMb = "%.1f".format(file.length() / 1048576.0)
                    status = if (saved) trf("تم استخراج الصوت وحُفظ في التنزيلات: %s (%s م.ب)", name, sizeMb)
                    else tr("تم الاستخراج لكن تعذّر الحفظ في التنزيلات")
                    busy = false
                }
                .onFailure {
                    status = trf("تعذّر استخراج الصوت: %s", it.message?.take(200))
                    busy = false
                }
        }
    }

    fun runGrade() {
        val f = video
        if (f == null) {
            status = tr("اختر فيديو أولاً")
            return
        }
        busy = true
        status = tr("جارٍ التدرج اللوني (إعادة ترميز H.264)… قد يستغرق دقائق للمقاطع الطويلة")
        scope.launch {
            val out = File(ctx.cacheDir, "grade-${System.currentTimeMillis()}.mp4")
            gradeVideo(ctx, f, gradePreset, out)
                .onSuccess { file ->
                    val name = "ocean-grade-${System.currentTimeMillis()}.mp4"
                    val sizeMb = "%.1f".format(file.length() / 1048576.0)
                    savePickedVideo(name, file) { saved ->
                        status = if (saved) trf("تم التدرج وحُفظ في التنزيلات: %s (%s م.ب)", name, sizeMb)
                        else tr("تم التدرج لكن تعذّر الحفظ في التنزيلات")
                        busy = false
                    }
                }
                .onFailure {
                    status = trf("تعذّر التدرج: %s", it.message?.take(200))
                    busy = false
                }
        }
    }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> onVideoPicked(uri) }
    val pickVideo2 = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> onVideo2Picked(uri) }
    val loadSub = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> onSubLoaded(uri) }
    val saveSub = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        writeTextToUri(ctx, uri, pendingSubText)
        pendingSubText = null
    }

    fun addCue() {
        val lastEnd = drafts.lastOrNull()?.end?.let { parseTimeToMs(it) } ?: 0L
        drafts = drafts + CueDraft(formatSrtTime(lastEnd), formatSrtTime(lastEnd + 3000), "")
    }

    fun saveSubs() {
        val parsed = mutableListOf<SubCue>()
        for ((i, d) in drafts.withIndex()) {
            val s = parseTimeToMs(d.start)
            val e = parseTimeToMs(d.end)
            if (s == null || e == null) {
                status = trf("المقطع %s: وقت غير صحيح — استخدم HH:MM:SS,mmm", i + 1)
                return
            }
            parsed += SubCue(s, e, d.text)
        }
        val errors = validateCues(parsed)
        if (errors.isNotEmpty()) {
            status = tr("رفض الحفظ — صحّح الأخطاء أولاً:") + "\n" + errors.joinToString("\n")
            subWarnings = emptyList()
            return
        }
        subWarnings = validateCueWarnings(parsed)
        pendingSubText = if (subFormat == "vtt") cuesToVtt(parsed) else cuesToSrt(parsed)
        pendingSubName = if (subFormat == "vtt") "video.vtt" else "video.srt"
        saveSub.launch(pendingSubName)
        status = tr("اختر مكان حفظ ملف الترجمة")
    }

    val compressLabels = listOf(
        CompressPreset.HIGH to "عالية — فيديو 8 Mbps",
        CompressPreset.WEB to "ويب — فيديو 4 Mbps",
        CompressPreset.SMALL to "صغيرة — فيديو 1.5 Mbps"
    )
    val gradeLabels = listOf(
        GradePreset.BRIGHT_CLEAN to "نظيف ومشرق (0.8)",
        GradePreset.NEUTRAL to "محايد (1.0)",
        GradePreset.CINEMATIC_WARM to "سينمائي دافئ (0.85)",
        GradePreset.CINEMATIC_COOL to "سينمائي بارد (0.7)",
        GradePreset.MOODY_DARK to "داكن مزاجي (0.65)",
        GradePreset.HIGH_CONTRAST to "تباين عالٍ (0.8)",
        GradePreset.VINTAGE_FILM to "فيلم قديم (0.7)"
    )
    val toolLabels = listOf(
        0 to "✂️ قص",
        1 to "🔗 دمج",
        2 to "🗜️ ضغط",
        3 to "🎵 استخراج صوت",
        4 to "💬 ترجمة",
        5 to "🎨 تدرج لوني"
    )

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("🎞️ أدوات الوسائط"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        tr("تعالج هذه الأدوات ملفات وسائط موجودة على جهازك — قص ودمج وضغط واستخراج صوت وترجمة وتدرج لوني — ولا تولّد فيديو جديداً. توليد الفيديو من Muse غير متاح لهذا الحساب (يرجع 403)."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        tr("تُحفظ النتائج في مجلد التنزيلات. القص والدمج واستخراج الصوت بلا إعادة ترميز (نسخ تدفق)؛ الضغط والتدرج بإعادة ترميز H.264 عبر Media3 — بلا FFmpeg."),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                toolLabels.forEach { (id, label) ->
                    FilterChip(selected = tool == id, onClick = { tool = id; status = "" }, label = { Text(tr(label)) })
                }
            }
        }
        if (busy) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        if (tool != 4) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("الفيديو"), style = MaterialTheme.typography.titleSmall)
                        if (video == null) {
                            Text(tr("لم يُختر فيديو بعد"), style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text(videoName, style = MaterialTheme.typography.bodySmall)
                            Text(probeText(probe), style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedButton(onClick = { pickVideo.launch("video/*") }, enabled = !busy) {
                            Text(tr("📁 اختيار فيديو"))
                        }
                    }
                }
            }
        }
        when (tool) {
            0 -> {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("قص بلا إعادة ترميز"), style = MaterialTheme.typography.titleSmall)
                            Text(
                                tr("يبدأ المقطع من أقرب إطار مفتاحي قبل وقت البداية، فقد يبدأ قبل الوقت المطلوب بقليل — هذا قيد القص بلا إعادة ترميز."),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    trimStart, { trimStart = it },
                                    label = { Text(tr("البداية (ثوانٍ)")) },
                                    modifier = Modifier.weight(1f), singleLine = true
                                )
                                OutlinedTextField(
                                    trimEnd, { trimEnd = it },
                                    label = { Text(tr("النهاية (ثوانٍ)")) },
                                    modifier = Modifier.weight(1f), singleLine = true
                                )
                            }
                            Button(onClick = { runTrim() }, enabled = !busy && video != null, modifier = Modifier.fillMaxWidth()) {
                                Text(tr("قص واحفظ في التنزيلات"))
                            }
                        }
                    }
                }
            }
            1 -> {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("الفيديو الثاني"), style = MaterialTheme.typography.titleSmall)
                            if (video2 == null) {
                                Text(tr("لم يُختر الفيديو الثاني بعد"), style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text(video2Name, style = MaterialTheme.typography.bodySmall)
                                Text(probeText(probe2), style = MaterialTheme.typography.bodySmall)
                            }
                            OutlinedButton(onClick = { pickVideo2.launch("video/*") }, enabled = !busy) {
                                Text(tr("📁 اختيار الفيديو الثاني"))
                            }
                        }
                    }
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("دمج بلا إعادة ترميز"), style = MaterialTheme.typography.titleSmall)
                            Text(
                                tr("يتطلب الدمج نفس ترميز الفيديو والأبعاد والصوت؛ المدخلات غير المتطابقة تُرفض برسالة واضحة بدل إنتاج ملف معطوب."),
                                style = MaterialTheme.typography.bodySmall
                            )
                            val p1 = probe
                            val p2 = probe2
                            if (p1 != null && p2 != null) {
                                val mismatch = joinCompatibility(p1, p2)
                                Text(
                                    if (mismatch == null) tr("✓ المقطعان متطابقان — الدمج جاهز")
                                    else trf("✗ لا يمكن الدمج: %s", mismatch),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Button(onClick = { runJoin() }, enabled = !busy && video != null && video2 != null, modifier = Modifier.fillMaxWidth()) {
                                Text(tr("دمج واحفظ في التنزيلات"))
                            }
                        }
                    }
                }
            }
            2 -> {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("ضغط (إعادة ترميز H.264)"), style = MaterialTheme.typography.titleSmall)
                            Text(
                                tr("إعدادات على نمط CRF: الفيديو H.264 والصوت AAC. الصوت يستخدم إعدادات AAC الافتراضية للمنصة — إصدار Media3 المستخدم (1.4.0) لا يتيح ضبط معدل بت الصوت."),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                compressLabels.forEach { (p, label) ->
                                    FilterChip(selected = preset == p, onClick = { preset = p }, label = { Text(tr(label)) })
                                }
                            }
                            Button(onClick = { runCompress() }, enabled = !busy && video != null, modifier = Modifier.fillMaxWidth()) {
                                Text(tr("اضغط واحفظ في التنزيلات"))
                            }
                        }
                    }
                }
            }
            3 -> {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("استخراج الصوت"), style = MaterialTheme.typography.titleSmall)
                            Text(
                                tr("ينسخ مسار الصوت كما هو بلا إعادة ترميز إلى ملف .m4a مستقل. إن كان ترميز الصوت غير مدعوم في حاوية MP4 تظهر رسالة خطأ بدل ملف معطوب."),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Button(onClick = { runExtract() }, enabled = !busy && video != null, modifier = Modifier.fillMaxWidth()) {
                                Text(tr("استخرج الصوت واحفظه"))
                            }
                        }
                    }
                }
            }
            4 -> {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("الترجمة — ملف جانبي"), style = MaterialTheme.typography.titleSmall)
                            Text(
                                tr("ملف جانبي SRT/VTT افتراضياً — لا تُحرق الترجمة داخل الفيديو. القواعد: المقطع 1–7 ثوانٍ، سطران كحد أقصى، 42 حرفاً للسطر، وعند حدود العبارات، وسرعة قراءة ~20 حرفاً/ثانية. الحفظ يُرفض إن خالف مقطع القواعد."),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { loadSub.launch(arrayOf("text/plain", "application/x-subrip", "*/*")) }, enabled = !busy) {
                                    Text(tr("📂 فتح ملف ترجمة موجود"))
                                }
                                OutlinedButton(onClick = { addCue() }) { Text(tr("＋ إضافة مقطع")) }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = subFormat == "srt", onClick = { subFormat = "srt" }, label = { Text("SRT") })
                                FilterChip(selected = subFormat == "vtt", onClick = { subFormat = "vtt" }, label = { Text("WebVTT") })
                            }
                        }
                    }
                }
                if (drafts.isEmpty()) {
                    item { Text(tr("لا توجد مقاطع بعد — أضف مقطعاً أو افتح ملف ترجمة موجوداً."), style = MaterialTheme.typography.bodySmall) }
                } else {
                    drafts.forEachIndexed { i, d ->
                        item {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Text(trf("مقطع %s", i + 1), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { drafts = drafts.filterIndexed { j, _ -> j != i } }) { Text(tr("حذف")) }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            d.start, { v -> drafts = drafts.mapIndexed { j, old -> if (j == i) old.copy(start = v) else old } },
                                            label = { Text(tr("البداية")) },
                                            modifier = Modifier.weight(1f), singleLine = true
                                        )
                                        OutlinedTextField(
                                            d.end, { v -> drafts = drafts.mapIndexed { j, old -> if (j == i) old.copy(end = v) else old } },
                                            label = { Text(tr("النهاية")) },
                                            modifier = Modifier.weight(1f), singleLine = true
                                        )
                                    }
                                    OutlinedTextField(
                                        d.text, { v -> drafts = drafts.mapIndexed { j, old -> if (j == i) old.copy(text = v) else old } },
                                        label = { Text(tr("النص (سطران كحد أقصى)")) },
                                        modifier = Modifier.fillMaxWidth(), minLines = 2
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    if (subWarnings.isNotEmpty()) {
                        Text(subWarnings.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = { saveSubs() }, enabled = !busy && drafts.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                        Text(tr("حفظ ملف الترجمة"))
                    }
                }
            }
            5 -> {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("تدرج لوني"), style = MaterialTheme.typography.titleSmall)
                            Text(
                                tr("التصحيح أولاً (السطوع والتباين) ثم التدرج اللوني، بشدة مخففة. التشبع لا يتجاوز ×1.15 لحماية درجات البشرة. ملاحظة: إصدار Media3 المستخدم لا يحوي تصحيح غاما، فيُستخدم السطوع والتباين للتصحيح بدلاً منه."),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                gradeLabels.forEach { (g, label) ->
                                    FilterChip(selected = gradePreset == g, onClick = { gradePreset = g }, label = { Text(tr(label)) })
                                }
                            }
                            Button(onClick = { runGrade() }, enabled = !busy && video != null, modifier = Modifier.fillMaxWidth()) {
                                Text(tr("درّج واحفظ في التنزيلات"))
                            }
                        }
                    }
                }
            }
        }
        if (status.isNotEmpty()) {
            item { Text(status, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
