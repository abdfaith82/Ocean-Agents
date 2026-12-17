package com.abd.oceanagents

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** الأوامر الفورية + وضع الإرشاد + بوابة الأمان (v1.9).
 *
 * مستوحاة من دراسة مستودع Freefall (وكيل صوت وشاشة للماك) —
 * الفكرة فقط، والتنفيذ كله بأسلوبنا داخل متصفحنا: قواعد محلية
 * حتمية بلا نموذج وبلا شبكة، تعمل على التبويب الحالي من
 * الشريط/القائمة، ولا تدخل جلسات حسابات Muse أبداً، ولا
 * تكتب كلمات مرور ولا ترسل نماذج. وضع الإرشاد يشرح ويشير
 * ولا ينفّذ إلا بزر «نفّذ الآن»، وبوابة الأمان تطلب تأكيداً
 * دائماً قبل الإغلاق الكلي ومسح السجل. */

/** تطبيع نص الأمر: حذف التشكيل والتطويل، توحيد ة/ه وى/ي
 * وهمزات الألف، حروف إنجليزية صغيرة، ومسافات مفردة. */
internal fun normalizeCommandText(raw: String): String {
    val sb = StringBuilder()
    for (ch in raw.lowercase(Locale.ROOT)) {
        when {
            ch in 'ً'..'ٟ' || ch == 'ٰ' || ch == 'ـ' -> Unit
            ch == 'ة' -> sb.append('ه')
            ch == 'ى' || ch == 'ئ' -> sb.append('ي')
            ch == 'إ' || ch == 'أ' || ch == 'آ' -> sb.append('ا')
            ch == 'ؤ' -> sb.append('و')
            ch in "؟?!.,،؛:\"'()[]«»" -> sb.append(' ')
            else -> sb.append(ch)
        }
    }
    return sb.toString().trim().replace(Regex("\\s+"), " ")
}

internal enum class CmdId {
    BACK, FORWARD, RELOAD, STOP, HOME, NEW_TAB, CLOSE_TAB, CLOSE_ALL,
    SEARCH, OPEN, COPY_LINK, SHARE, BOOKMARK_ADD, BOOKMARKS, HISTORY,
    DOWNLOADS, READING_LIST, READER, FIND, DESKTOP, MUSE_ACCOUNTS,
    AGENTS, VPN, LIBRARY, SETTINGS, SCROLL_DOWN, SCROLL_UP, CLEAR_HISTORY
}

internal data class ParsedCommand(val id: CmdId, val arg: String, val raw: String) {
    /** بوابة الأمان: تأكيد دائم حتى خارج وضع الإرشاد. */
    val needsConfirm: Boolean
        get() = id == CmdId.CLOSE_ALL || id == CmdId.CLEAR_HISTORY

    /** أوامر تُغلق ورقة الأوامر بعد تنفيذها لأن نتيجتها شاشة أخرى. */
    val closesSheet: Boolean
        get() = id in setOf(
            CmdId.NEW_TAB, CmdId.CLOSE_TAB, CmdId.CLOSE_ALL, CmdId.SHARE,
            CmdId.BOOKMARKS, CmdId.HISTORY, CmdId.DOWNLOADS,
            CmdId.READING_LIST, CmdId.FIND, CmdId.MUSE_ACCOUNTS,
            CmdId.AGENTS, CmdId.VPN, CmdId.LIBRARY, CmdId.SETTINGS
        )

    /** عنصر شريط الأدوات المقابل — يُبرَز نابضاً في وضع الإرشاد. */
    val toolbarTarget: String?
        get() = when (id) {
            CmdId.HOME -> "home"
            CmdId.BOOKMARK_ADD -> "bookmark"
            CmdId.READER -> "reader"
            CmdId.NEW_TAB -> "newtab"
            else -> null
        }
}

private data class CmdAlias(val phrase: String, val id: CmdId, val takesArg: Boolean)

/** مرادفات الأوامر بالعربية والإنجليزية. تُطبَّع كلها عند
 * البناء بنفس دالة تطبيع إدخال المستخدم. الأطول يُطابَق أولاً
 * حتى لا يبتلع «ابحث» أمر «ابحث في الصفحة عن». */
private val CMD_ALIASES: List<CmdAlias> = listOf(
    // بحث في الصفحة — قبل البحث العام
    CmdAlias("ابحث في الصفحة عن", CmdId.FIND, true),
    CmdAlias("ابحث في الصفحه عن", CmdId.FIND, true),
    CmdAlias("بحث في الصفحة عن", CmdId.FIND, true),
    CmdAlias("find in page", CmdId.FIND, true),
    CmdAlias("find", CmdId.FIND, true),
    // بحث عام
    CmdAlias("ابحث عن", CmdId.SEARCH, true),
    CmdAlias("بحث عن", CmdId.SEARCH, true),
    CmdAlias("ابحث", CmdId.SEARCH, true),
    CmdAlias("search for", CmdId.SEARCH, true),
    CmdAlias("search", CmdId.SEARCH, true),
    // فتح موقع/اختصار
    CmdAlias("افتح موقع", CmdId.OPEN, true),
    CmdAlias("افتح", CmdId.OPEN, true),
    CmdAlias("open", CmdId.OPEN, true),
    // تبويب جديد (معامل اختياري: بحث أو رابط)
    CmdAlias("تبويب جديد", CmdId.NEW_TAB, true),
    CmdAlias("افتح تبويب جديد", CmdId.NEW_TAB, true),
    CmdAlias("new tab", CmdId.NEW_TAB, true),
    // إغلاق الكل — قبل إغلاق التبويب المفرد
    CmdAlias("أغلق كل التبويبات", CmdId.CLOSE_ALL, false),
    CmdAlias("اغلق كل التبويبات", CmdId.CLOSE_ALL, false),
    CmdAlias("أغلق جميع التبويبات", CmdId.CLOSE_ALL, false),
    CmdAlias("close all tabs", CmdId.CLOSE_ALL, false),
    CmdAlias("أغلق التبويب", CmdId.CLOSE_TAB, false),
    CmdAlias("اغلق التبويب", CmdId.CLOSE_TAB, false),
    CmdAlias("close tab", CmdId.CLOSE_TAB, false),
    // مسح السجل (بوابة أمان)
    CmdAlias("امسح السجل", CmdId.CLEAR_HISTORY, false),
    CmdAlias("احذف السجل", CmdId.CLEAR_HISTORY, false),
    CmdAlias("clear history", CmdId.CLEAR_HISTORY, false),
    // تنقّل
    CmdAlias("ارجع", CmdId.BACK, false),
    CmdAlias("رجوع", CmdId.BACK, false),
    CmdAlias("back", CmdId.BACK, false),
    CmdAlias("تقدم", CmdId.FORWARD, false),
    CmdAlias("للأمام", CmdId.FORWARD, false),
    CmdAlias("forward", CmdId.FORWARD, false),
    CmdAlias("حدّث", CmdId.RELOAD, false),
    CmdAlias("حدث الصفحة", CmdId.RELOAD, false),
    CmdAlias("تحديث", CmdId.RELOAD, false),
    CmdAlias("reload", CmdId.RELOAD, false),
    CmdAlias("refresh", CmdId.RELOAD, false),
    CmdAlias("أوقف التحميل", CmdId.STOP, false),
    CmdAlias("أوقف", CmdId.STOP, false),
    CmdAlias("اوقف", CmdId.STOP, false),
    CmdAlias("stop", CmdId.STOP, false),
    CmdAlias("الصفحة الرئيسية", CmdId.HOME, false),
    CmdAlias("الرئيسية", CmdId.HOME, false),
    CmdAlias("home", CmdId.HOME, false),
    // تمرير
    CmdAlias("مرر لأسفل", CmdId.SCROLL_DOWN, false),
    CmdAlias("مرّر لأسفل", CmdId.SCROLL_DOWN, false),
    CmdAlias("انزل", CmdId.SCROLL_DOWN, false),
    CmdAlias("scroll down", CmdId.SCROLL_DOWN, false),
    CmdAlias("مرر لأعلى", CmdId.SCROLL_UP, false),
    CmdAlias("مرّر لأعلى", CmdId.SCROLL_UP, false),
    CmdAlias("اصعد", CmdId.SCROLL_UP, false),
    CmdAlias("scroll up", CmdId.SCROLL_UP, false),
    // صفحة حالية
    CmdAlias("انسخ الرابط", CmdId.COPY_LINK, false),
    CmdAlias("copy link", CmdId.COPY_LINK, false),
    CmdAlias("شارك الرابط", CmdId.SHARE, false),
    CmdAlias("شارك", CmdId.SHARE, false),
    CmdAlias("share", CmdId.SHARE, false),
    CmdAlias("أضف للمفضلة", CmdId.BOOKMARK_ADD, false),
    CmdAlias("اضف للمفضله", CmdId.BOOKMARK_ADD, false),
    CmdAlias("احفظ في الإشارات", CmdId.BOOKMARK_ADD, false),
    CmdAlias("bookmark this", CmdId.BOOKMARK_ADD, false),
    CmdAlias("وضع القراءة", CmdId.READER, false),
    CmdAlias("reader mode", CmdId.READER, false),
    CmdAlias("وضع سطح المكتب", CmdId.DESKTOP, false),
    CmdAlias("سطح المكتب", CmdId.DESKTOP, false),
    CmdAlias("desktop mode", CmdId.DESKTOP, false),
    // شاشات
    CmdAlias("المفضلة", CmdId.BOOKMARKS, false),
    CmdAlias("الإشارات", CmdId.BOOKMARKS, false),
    CmdAlias("bookmarks", CmdId.BOOKMARKS, false),
    CmdAlias("السجل", CmdId.HISTORY, false),
    CmdAlias("history", CmdId.HISTORY, false),
    CmdAlias("التنزيلات", CmdId.DOWNLOADS, false),
    CmdAlias("downloads", CmdId.DOWNLOADS, false),
    CmdAlias("قائمة القراءة", CmdId.READING_LIST, false),
    CmdAlias("reading list", CmdId.READING_LIST, false),
    CmdAlias("المكتبة", CmdId.LIBRARY, false),
    CmdAlias("library", CmdId.LIBRARY, false),
    CmdAlias("الإعدادات", CmdId.SETTINGS, false),
    CmdAlias("settings", CmdId.SETTINGS, false),
    CmdAlias("حسابات Muse", CmdId.MUSE_ACCOUNTS, false),
    CmdAlias("حسابات كلود", CmdId.MUSE_ACCOUNTS, false),
    CmdAlias("muse accounts", CmdId.MUSE_ACCOUNTS, false),
    CmdAlias("فريق الوكلاء", CmdId.AGENTS, false),
    CmdAlias("الوكلاء", CmdId.AGENTS, false),
    CmdAlias("agents", CmdId.AGENTS, false),
    CmdAlias("الشبكة الخاصة", CmdId.VPN, false),
    CmdAlias("في بي ان", CmdId.VPN, false),
    CmdAlias("vpn", CmdId.VPN, false),
    // «افتح + شاشة» — مطابقة تامة تسبق مرادف «افتح» العام
    CmdAlias("افتح حسابات Muse", CmdId.MUSE_ACCOUNTS, false),
    CmdAlias("افتح الوكلاء", CmdId.AGENTS, false),
    CmdAlias("افتح الإعدادات", CmdId.SETTINGS, false),
    CmdAlias("افتح السجل", CmdId.HISTORY, false),
    CmdAlias("افتح المفضلة", CmdId.BOOKMARKS, false),
    CmdAlias("افتح التنزيلات", CmdId.DOWNLOADS, false),
    CmdAlias("افتح المكتبة", CmdId.LIBRARY, false),
    CmdAlias("افتح قائمة القراءة", CmdId.READING_LIST, false)
).map { it.copy(phrase = normalizeCommandText(it.phrase)) }
    .sortedByDescending { it.phrase.length }

/** تحليل أمر نصي/صوتي. المعامل يُؤخذ من النص الأصلي بعد
 * عدد كلمات المرادف المطابق، حتى يبقى البحث كما كتبه
 * المستخدم بحروفه الأصلية. */
internal fun parseCommand(raw: String): ParsedCommand? {
    val norm = normalizeCommandText(raw)
    if (norm.isEmpty()) return null
    val rawWords = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    for (alias in CMD_ALIASES) {
        if (alias.takesArg) {
            if (norm == alias.phrase || norm.startsWith(alias.phrase + " ")) {
                val wordCount = alias.phrase.split(" ").size
                val arg = rawWords.drop(wordCount).joinToString(" ").trim()
                return ParsedCommand(alias.id, arg, raw.trim())
            }
        } else if (norm == alias.phrase) {
            return ParsedCommand(alias.id, "", raw.trim())
        }
    }
    return null
}

/** أقرب الأوامر المعروفة لنص غير مفهوم — اقتراحات لا صمت. */
internal fun commandSuggestions(raw: String): List<String> {
    val norm = normalizeCommandText(raw)
    if (norm.isEmpty()) return emptyList()
    val scored = CMD_ALIASES.map { alias ->
        var score = 0
        if (alias.phrase.contains(norm) || norm.contains(alias.phrase)) score += 4
        val common = norm.zip(alias.phrase).takeWhile { it.first == it.second }.size
        score += common
        alias.id to score
    }.filter { it.second > 2 }
        .sortedByDescending { it.second }
    val seen = mutableSetOf<CmdId>()
    val out = mutableListOf<String>()
    for ((id, _) in scored) {
        if (seen.add(id)) out += cmdExample(id)
        if (out.size >= 3) break
    }
    return out
}

/** اختصارات «افتح X» المعروفة. المفتاح مطبَّع. */
internal fun shortcutUrl(arg: String): String? =
    when (normalizeCommandText(arg)) {
        "يوتيوب", "youtube" -> "https://www.youtube.com"
        "جوجل", "google" -> "https://www.google.com"
        "فيسبوك", "facebook" -> "https://www.facebook.com"
        "انستغرام", "انستجرام", "instagram" -> "https://www.instagram.com"
        "تويتر", "twitter", "اكس" -> "https://x.com"
        "كلود", "claude" -> "https://claude.ai"
        "شات جي بي تي", "شات جبت", "chatgpt" -> "https://chatgpt.com"
        "ويكيبيديا", "wikipedia" -> "https://ar.wikipedia.org"
        "خرائط", "maps" -> "https://maps.google.com"
        "جيت هب", "github" -> "https://github.com"
        "تيليجرام", "telegram" -> "https://web.telegram.org"
        else -> null
    }

/** عنوان الأمر كما يظهر في الإرشاد والسجل. */
internal fun cmdTitle(id: CmdId): String = when (id) {
    CmdId.BACK -> tr("رجوع")
    CmdId.FORWARD -> tr("تقدم")
    CmdId.RELOAD -> tr("تحديث الصفحة")
    CmdId.STOP -> tr("إيقاف التحميل")
    CmdId.HOME -> tr("الصفحة الرئيسية")
    CmdId.NEW_TAB -> tr("تبويب جديد")
    CmdId.CLOSE_TAB -> tr("إغلاق التبويب")
    CmdId.CLOSE_ALL -> tr("إغلاق كل التبويبات")
    CmdId.SEARCH -> tr("بحث")
    CmdId.OPEN -> tr("فتح موقع")
    CmdId.COPY_LINK -> tr("نسخ الرابط")
    CmdId.SHARE -> tr("مشاركة")
    CmdId.BOOKMARK_ADD -> tr("إضافة للمفضلة")
    CmdId.BOOKMARKS -> tr("الإشارات")
    CmdId.HISTORY -> tr("السجل")
    CmdId.DOWNLOADS -> tr("التنزيلات")
    CmdId.READING_LIST -> tr("قائمة القراءة")
    CmdId.READER -> tr("وضع القراءة")
    CmdId.FIND -> tr("البحث في الصفحة")
    CmdId.DESKTOP -> tr("وضع سطح المكتب")
    CmdId.MUSE_ACCOUNTS -> tr("حسابات Muse")
    CmdId.AGENTS -> tr("فريق الوكلاء")
    CmdId.VPN -> tr("الشبكة الخاصة VPN")
    CmdId.LIBRARY -> tr("المكتبة")
    CmdId.SETTINGS -> tr("الإعدادات")
    CmdId.SCROLL_DOWN -> tr("تمرير لأسفل")
    CmdId.SCROLL_UP -> tr("تمرير لأعلى")
    CmdId.CLEAR_HISTORY -> tr("مسح السجل")
}

/** مثال يكتبه/يقوله المستخدم — للاقتراحات والرقائق. */
internal fun cmdExample(id: CmdId): String = when (id) {
    CmdId.BACK -> "ارجع"
    CmdId.FORWARD -> "تقدم"
    CmdId.RELOAD -> "حدّث"
    CmdId.STOP -> "أوقف"
    CmdId.HOME -> "الرئيسية"
    CmdId.NEW_TAB -> "تبويب جديد"
    CmdId.CLOSE_TAB -> "أغلق التبويب"
    CmdId.CLOSE_ALL -> "أغلق كل التبويبات"
    CmdId.SEARCH -> "ابحث عن الطقس"
    CmdId.OPEN -> "افتح يوتيوب"
    CmdId.COPY_LINK -> "انسخ الرابط"
    CmdId.SHARE -> "شارك"
    CmdId.BOOKMARK_ADD -> "أضف للمفضلة"
    CmdId.BOOKMARKS -> "المفضلة"
    CmdId.HISTORY -> "السجل"
    CmdId.DOWNLOADS -> "التنزيلات"
    CmdId.READING_LIST -> "قائمة القراءة"
    CmdId.READER -> "وضع القراءة"
    CmdId.FIND -> "ابحث في الصفحة عن سعر"
    CmdId.DESKTOP -> "وضع سطح المكتب"
    CmdId.MUSE_ACCOUNTS -> "حسابات Muse"
    CmdId.AGENTS -> "الوكلاء"
    CmdId.VPN -> "في بي ان"
    CmdId.LIBRARY -> "المكتبة"
    CmdId.SETTINGS -> "الإعدادات"
    CmdId.SCROLL_DOWN -> "مرر لأسفل"
    CmdId.SCROLL_UP -> "مرر لأعلى"
    CmdId.CLEAR_HISTORY -> "امسح السجل"
}

/** ماذا سيفعل الأمر — بطاقة وضع الإرشاد. */
internal fun cmdWhat(id: CmdId): String = when (id) {
    CmdId.BACK -> tr("يرجع بالتبويب الحالي إلى الصفحة السابقة في سجل تصفحه.")
    CmdId.FORWARD -> tr("يتقدم بالتبويب الحالي إلى الصفحة التالية إن كنت رجعت منها.")
    CmdId.RELOAD -> tr("يعيد تحميل الصفحة الحالية من الشبكة.")
    CmdId.STOP -> tr("يوقف تحميل الصفحة الجاري الآن.")
    CmdId.HOME -> tr("يحمّل صفحة البدء في التبويب الحالي.")
    CmdId.NEW_TAB -> tr("ينشئ تبويباً جديداً معزولاً بعملية وبروفايل خاصين. إن كتبت بعده كلمة أو رابطاً فُتح فيه مباشرة.")
    CmdId.CLOSE_TAB -> tr("يغلق هذا التبويب ويمسح بياناته (كوكيز وتخزين وبروفايل)، ويُسجَّل في «المغلقة مؤخراً».")
    CmdId.CLOSE_ALL -> tr("يغلق كل التبويبات ويمسح بياناتها كلها. لا يمكن التراجع — لذلك يطلب تأكيداً دائماً.")
    CmdId.SEARCH -> tr("يبحث عن كلماتك بمحرك البحث المختار في الإعدادات، في التبويب الحالي.")
    CmdId.OPEN -> tr("يفتح موقعاً بالاسم (يوتيوب، جوجل، فيسبوك، كلود…) أو رابطاً تكتبه، في التبويب الحالي.")
    CmdId.COPY_LINK -> tr("ينسخ رابط الصفحة الحالية إلى حافظة الهاتف.")
    CmdId.SHARE -> tr("يفتح قائمة مشاركة النظام لرابط الصفحة الحالية.")
    CmdId.BOOKMARK_ADD -> tr("يحفظ الصفحة الحالية في الإشارات المرجعية.")
    CmdId.BOOKMARKS -> tr("يفتح شاشة الإشارات المرجعية في مدير التبويبات.")
    CmdId.HISTORY -> tr("يفتح شاشة سجل التصفح في مدير التبويبات.")
    CmdId.DOWNLOADS -> tr("يفتح شاشة التنزيلات في مدير التبويبات.")
    CmdId.READING_LIST -> tr("يفتح قائمة القراءة المحلية في مدير التبويبات.")
    CmdId.READER -> tr("يحوّل الصفحة الحالية إلى نسخة قراءة نظيفة، ويعود منها إن كنت فيها.")
    CmdId.FIND -> tr("يبحث عن كلمة داخل الصفحة الحالية ويظلّل نتائجها.")
    CmdId.DESKTOP -> tr("يبدّل بين نسخة سطح المكتب ونسخة الهاتف لهذا التبويب ويعيد التحميل.")
    CmdId.MUSE_ACCOUNTS -> tr("يفتح مدير حسابات Muse — كل حساب بجلسة وبروكسي معزولين.")
    CmdId.AGENTS -> tr("يفتح شاشة فريق الوكلاء والدردشة والفيديو.")
    CmdId.VPN -> tr("يفتح الشاشة الرئيسية حيث بطاقة VPN وحالة النفق وتبديله.")
    CmdId.LIBRARY -> tr("يفتح المكتبة: الإشارات والسجل والتنزيلات وقائمة القراءة بعدّاداتها.")
    CmdId.SETTINGS -> tr("يفتح إعدادات المتصفح في مدير التبويبات.")
    CmdId.SCROLL_DOWN -> tr("يمرّر الصفحة الحالية لأسفل بمقدار شاشة تقريباً.")
    CmdId.SCROLL_UP -> tr("يمرّر الصفحة الحالية لأعلى بمقدار شاشة تقريباً.")
    CmdId.CLEAR_HISTORY -> tr("يمسح سجل التصفح المحلي كله. لا يمكن التراجع — لذلك يطلب تأكيداً دائماً.")
}

/** أين الزر المقابل في الواجهة — بطاقة وضع الإرشاد. */
internal fun cmdWhere(id: CmdId): String = when (id) {
    CmdId.BACK -> tr("قائمة ⋮ أعلى التبويب ← سهم «رجوع» في الصف الأول.")
    CmdId.FORWARD -> tr("قائمة ⋮ أعلى التبويب ← سهم «تقدم» في الصف الأول.")
    CmdId.RELOAD -> tr("قائمة ⋮ أعلى التبويب ← زر «تحديث» في الصف الأول.")
    CmdId.STOP -> tr("لا زر مخصص له في الشريط — الأمر الفوري هو طريقه.")
    CmdId.HOME -> tr("أيقونة البيت في شريط الأدوات أعلى التبويب، بجانب الدرع.")
    CmdId.NEW_TAB -> tr("زر + في شريط الأدوات أعلى التبويب.")
    CmdId.CLOSE_TAB -> tr("من مدير التبويبات: زر الحذف على بطاقة التبويب.")
    CmdId.CLOSE_ALL -> tr("لا زر واحد له في الواجهة — الأمر الفوري مع التأكيد هو طريقه.")
    CmdId.SEARCH -> tr("حبة العنوان في شريط الأدوات: اكتب كلماتك واضغط Go.")
    CmdId.OPEN -> tr("حبة العنوان في شريط الأدوات: اكتب الرابط واضغط Go.")
    CmdId.COPY_LINK -> tr("قائمة ⋮ ← «مشاركة» ثم نسخ، أو انسخ من حبة العنوان.")
    CmdId.SHARE -> tr("قائمة ⋮ أعلى التبويب ← زر «مشاركة» في الصف الأول.")
    CmdId.BOOKMARK_ADD -> tr("أيقونة النجمة في شريط الأدوات أعلى التبويب.")
    CmdId.BOOKMARKS -> tr("قائمة ⋮ ← صف «الإشارات» في الأسفل.")
    CmdId.HISTORY -> tr("قائمة ⋮ ← صف «السجل» في الأسفل.")
    CmdId.DOWNLOADS -> tr("قائمة ⋮ ← صف «التنزيلات» في الأسفل.")
    CmdId.READING_LIST -> tr("المكتبة في مدير التبويبات ← «قائمة القراءة».")
    CmdId.READER -> tr("أيقونة كتاب القراءة في شريط الأدوات أعلى التبويب.")
    CmdId.FIND -> tr("قائمة ⋮ ← «البحث في الصفحة».")
    CmdId.DESKTOP -> tr("قائمة ⋮ ← صف «موقع سطح المكتب» مع حبة التبديل.")
    CmdId.MUSE_ACCOUNTS -> tr("قائمة ⋮ ← صف «حسابات Muse»، أو بطاقتها في مدير التبويبات.")
    CmdId.AGENTS -> tr("قائمة ⋮ ← صف «فريق الوكلاء 🤖» في الأسفل.")
    CmdId.VPN -> tr("قائمة ⋮ ← صف VPN مع حبة التبديل، أو بطاقة VPN في الشاشة الرئيسية.")
    CmdId.LIBRARY -> tr("زر «المكتبة» في مدير التبويبات.")
    CmdId.SETTINGS -> tr("قائمة ⋮ ← صف «الإعدادات».")
    CmdId.SCROLL_DOWN -> tr("اسحب الصفحة بإصبعك لأعلى، أو قل الأمر.")
    CmdId.SCROLL_UP -> tr("اسحب الصفحة بإصبعك لأسفل، أو قل الأمر.")
    CmdId.CLEAR_HISTORY -> tr("شاشة السجل في مدير التبويبات ← زر مسح السجل هناك.")
}

/** نص بوابة الأمان قبل التنفيذ. */
internal fun cmdConfirmText(id: CmdId): String = when (id) {
    CmdId.CLOSE_ALL -> tr("سيُغلق كل التبويبات وتُمسح بياناتها (كوكيز وتخزين وبروفايلات). لا يمكن التراجع. متأكد؟")
    CmdId.CLEAR_HISTORY -> tr("سيُمسح سجل التصفح المحلي كله. لا يمكن التراجع. متأكد؟")
    else -> tr("متأكد من تنفيذ هذا الأمر؟")
}

/** وضع الإرشاد محفوظ في ملف JSON مشترك بين العمليات
 * (SharedPreferences تُخزَّن مؤقتاً لكل عملية فتتقادم). */
internal object GuideModePref {
    private fun file(ctx: Context) = File(ctx.filesDir, "instant_commands.json")

    fun load(ctx: Context): Boolean = runCatching {
        JSONObject(file(ctx).readText()).optBoolean("guide", false)
    }.getOrDefault(false)

    fun save(ctx: Context, on: Boolean) {
        runCatching { file(ctx).writeText(JSONObject().put("guide", on).toString()) }
    }
}

/** ورقة الأوامر الفورية السفلية: كتابة أو صوت، أمثلة قابلة
 * للضغط، مفتاح وضع الإرشاد، وسجل آخر الأوامر المنفذة
 * بزمنها. التنفيذ نفسه عند المستدعي (TabActivity) لأنه
 * يملك الجلسة والتبويب. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InstantCommandSheet(
    ctx: Context,
    guideMode: Boolean,
    onGuideModeChange: (Boolean) -> Unit,
    log: List<String>,
    onLog: (String) -> Unit,
    onExecute: (ParsedCommand) -> String,
    onShowTarget: (String) -> Unit,
    onClose: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var guideCmd by remember { mutableStateOf<ParsedCommand?>(null) }
    var confirmCmd by remember { mutableStateOf<ParsedCommand?>(null) }
    var listening by remember { mutableStateOf(false) }

    val runCommand: (ParsedCommand) -> Unit = { cmd ->
        val started = System.nanoTime()
        val feedback = onExecute(cmd)
        val ms = (System.nanoTime() - started) / 1_000_000
        status = trf("نُفّذ: %s", feedback)
        onLog(trf("«%s» — %s مللي ثانية", cmd.raw, ms.toString()))
        guideCmd = null
        confirmCmd = null
        if (cmd.closesSheet) onClose()
    }
    val submit: (String) -> Unit = { raw ->
        val cmd = parseCommand(raw)
        if (cmd == null) {
            val near = commandSuggestions(raw)
            status = if (near.isEmpty()) {
                tr("لم أفهم هذا الأمر. جرّب: ارجع، حدّث، ابحث عن كذا، افتح يوتيوب، تبويب جديد.")
            } else {
                trf("لم أفهم هذا الأمر. هل تقصد: %s؟", near.joinToString("، "))
            }
            guideCmd = null
        } else if (guideMode) {
            // وضع الإرشاد: شرح وإشارة فقط — لا تنفيذ إلا بزر صريح.
            guideCmd = cmd
            status = ""
        } else if (cmd.needsConfirm) {
            confirmCmd = cmd
        } else {
            runCommand(cmd)
        }
    }

    // التعرف على الصوت: خدمة أندرويد على هاتف المستخدم نفسه.
    // الإذن يُطلب عند ضغط الميكروفون فقط، وغياب الخدمة رسالة
    // صادقة والكتابة تبقى تعمل.
    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(ctx)) {
            SpeechRecognizer.createSpeechRecognizer(ctx)
        } else null
    }
    DisposableEffect(Unit) {
        onDispose { runCatching { recognizer?.destroy() } }
    }
    val startListening: () -> Unit = {
        val rec = recognizer
        if (rec == null) {
            status = tr("التعرف على الصوت غير متاح على هذا الهاتف — اكتب الأمر كتابة.")
        } else {
            rec.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { listening = true }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false }
                override fun onError(error: Int) {
                    listening = false
                    status = tr("تعذّر سماع الأمر — قرّب الهاتف وجرّب مجدداً، أو اكتبه كتابة.")
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    val heard = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (heard.isNotBlank()) {
                        text = heard
                        submit(heard)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val heard = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (heard.isNotBlank()) text = heard
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-JO")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            runCatching { rec.startListening(intent) }
                .onFailure {
                    listening = false
                    status = tr("تعذّر بدء التعرف على الصوت — اكتب الأمر كتابة.")
                }
        }
    }
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startListening()
        else status = tr("بلا إذن الميكروفون لا أستطيع السماع — اكتب الأمر كتابة، أو امنح الإذن من إعدادات الهاتف.")
    }
    val onMic: () -> Unit = {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) startListening() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    val examples = listOf(
        "ارجع", "حدّث", "ابحث عن الطقس", "افتح يوتيوب", "تبويب جديد",
        "مرر لأسفل", "أضف للمفضلة", "حسابات Muse", "الوكلاء", "في بي ان"
    )

    Box(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable { onClose() }
    ) {
        Card(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(
                topStart = 24.dp, topEnd = 24.dp,
                bottomStart = 0.dp, bottomEnd = 0.dp
            ),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally)
                        .size(width = 40.dp, height = 4.dp)
                        .background(MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tr("الأوامر الفورية"),
                        style = MaterialTheme.typography.titleLarge
                    )
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = tr("إغلاق"))
                    }
                }
                Text(
                    tr("أوامر محلية تُنفَّذ فوراً — بلا نموذج وبلا شبكة وبلا بيانات. قلها أو اكتبها بالعربية أو الإنجليزية."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text(tr("الأمر")) },
                        placeholder = { Text(tr("مثال: ابحث عن الطقس")) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submit(text) })
                    )
                    IconButton(
                        onClick = onMic,
                        modifier = Modifier
                            .background(
                                if (listening) Brand.Red.copy(alpha = 0.25f)
                                else Brand.Green.copy(alpha = 0.18f),
                                RoundedCornerShape(50)
                            )
                    ) {
                        Icon(
                            Icons.Filled.Mic,
                            contentDescription = tr("أمر صوتي"),
                            tint = if (listening) Brand.Red else Brand.GreenDark
                        )
                    }
                    Button(onClick = { submit(text) }) { Text(tr("نفّذ")) }
                }
                if (listening) {
                    Text(
                        tr("أسمعك الآن… قل الأمر."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Brand.Red
                    )
                }
                Text(
                    tr("التعرف على الصوت خدمة أندرويد على هاتفك — قد يمر الصوت بخدمة Google حسب إعدادات هاتفك. الكتابة تبقى على جهازك."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    examples.forEach { ex ->
                        Box(
                            Modifier.background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(50)
                            ).clickable {
                                text = ex
                                submit(ex)
                            }.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(ex, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr("وضع الإرشاد"),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            tr("يشرح الأمر ويريك مكان الزر، ولا ينفّذ إلا بزر «نفّذ الآن»."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = guideMode, onCheckedChange = onGuideModeChange)
                }
                val guide = guideCmd
                if (guide != null) {
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = Brand.Green.copy(alpha = 0.12f)
                        )
                    ) {
                        Column(
                            Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                trf("إرشاد: %s", cmdTitle(guide.id)),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(cmdWhat(guide.id), style = MaterialTheme.typography.bodyMedium)
                            if (guide.arg.isNotBlank()) {
                                Text(
                                    trf("معامل الأمر: «%s»", guide.arg),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(
                                trf("مكان الزر: %s", cmdWhere(guide.id)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    if (guide.needsConfirm) confirmCmd = guide
                                    else runCommand(guide)
                                }) { Text(tr("نفّذ الآن")) }
                                val target = guide.toolbarTarget
                                if (target != null) {
                                    OutlinedButton(onClick = {
                                        onClose()
                                        onShowTarget(target)
                                    }) { Text(tr("أرني مكانه")) }
                                }
                                OutlinedButton(onClick = { guideCmd = null }) {
                                    Text(tr("إلغاء"))
                                }
                            }
                        }
                    }
                }
                if (status.isNotEmpty()) {
                    Text(status, style = MaterialTheme.typography.bodyMedium)
                }
                if (log.isNotEmpty()) {
                    Text(
                        tr("آخر الأوامر المنفذة"),
                        style = MaterialTheme.typography.titleSmall
                    )
                    log.takeLast(5).reversed().forEach { line ->
                        Text(
                            line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    val confirm = confirmCmd
    if (confirm != null) {
        AlertDialog(
            onDismissRequest = { confirmCmd = null },
            title = { Text(cmdTitle(confirm.id)) },
            text = { Text(cmdConfirmText(confirm.id)) },
            confirmButton = {
                Button(onClick = { runCommand(confirm) }) { Text(tr("تأكيد")) }
            },
            dismissButton = {
                OutlinedButton(onClick = { confirmCmd = null }) { Text(tr("إلغاء")) }
            }
        )
    }
}
