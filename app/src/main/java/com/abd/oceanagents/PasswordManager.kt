package com.abd.oceanagents

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.LoginEntryFactory
import java.io.File
import java.util.UUID

/**
 * مدير كلمات المرور المدمج (v1.3).
 *
 * الاعتراض حقيقي في GeckoView 141 (مُتحقق من classes.jar):
 * PromptDelegate.onLoginSave يصل عند إرسال نموذج دخول، و
 * onLoginSelect يصل عند تركيز نموذج دخول. الحفظ مشفّر بـ
 * AndroidKeyStore عبر SecretStore (AES-256/GCM) وعلى
 * الجهاز فقط. الملء يبني LoginEntry عبر LoginEntryFactory
 * (حزمة org.mozilla.geckoview) لأن مُنشئه خاص بالحزمة.
 *
 * حدّ صادق: يعمل في تبويبات المتصفح الرئيسية فقط
 * (TabActivity) — متصفح الوكلاء (BrowserHub) بلا واجهة
 * الحوارات فيبقى بلا حفظ/ملء، والنظام (الملء التلقائي)
 * يبقى متاحاً من الإعدادات.
 */
data class SavedLogin(
    val guid: String,
    val origin: String,
    val usernameEnc: String,
    val passwordEnc: String,
    val formActionOrigin: String = "",
    val httpRealm: String = "",
    val time: Long
) {
    fun username(): String = SecretStore.decrypt(usernameEnc)
    fun password(): String = SecretStore.decrypt(passwordEnc)

    fun toJson(): JSONObject = JSONObject().apply {
        put("guid", guid)
        put("origin", origin)
        put("usernameEnc", usernameEnc)
        put("passwordEnc", passwordEnc)
        put("formActionOrigin", formActionOrigin)
        put("httpRealm", httpRealm)
        put("time", time)
    }
}

fun savedLoginFromJson(o: JSONObject): SavedLogin = SavedLogin(
    guid = o.optString("guid", ""),
    origin = o.optString("origin", ""),
    usernameEnc = o.optString("usernameEnc", ""),
    passwordEnc = o.optString("passwordEnc", ""),
    formActionOrigin = o.optString("formActionOrigin", ""),
    httpRealm = o.optString("httpRealm", ""),
    time = o.optLong("time", 0L)
)

object PasswordStore {
    private const val FILE = "logins.json"

    fun load(ctx: Context): MutableList<SavedLogin> {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<SavedLogin>()
            for (i in 0 until arr.length()) out += savedLoginFromJson(arr.getJSONObject(i))
            out
        }.getOrDefault(mutableListOf())
    }

    fun save(ctx: Context, list: List<SavedLogin>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            File(ctx.filesDir, FILE).writeText(arr.toString())
        }
    }

    /** يحفظ أو يحدّث بيانات دخول (نفس المصدر + المستخدم =
     * إدخال واحد يُحدَّث بكلمة المرور الجديدة). */
    fun saveLogin(
        ctx: Context,
        origin: String,
        username: String,
        password: String,
        formActionOrigin: String = "",
        httpRealm: String = ""
    ) {
        val list = load(ctx)
        val existing = list.firstOrNull { it.origin == origin && it.username() == username }
        if (existing != null) {
            val updated = existing.copy(
                passwordEnc = SecretStore.encrypt(password),
                formActionOrigin = formActionOrigin,
                httpRealm = httpRealm,
                time = System.currentTimeMillis()
            )
            save(ctx, list.map { if (it.guid == existing.guid) updated else it })
        } else {
            list.add(
                0,
                SavedLogin(
                    guid = UUID.randomUUID().toString(),
                    origin = origin,
                    usernameEnc = SecretStore.encrypt(username),
                    passwordEnc = SecretStore.encrypt(password),
                    formActionOrigin = formActionOrigin,
                    httpRealm = httpRealm,
                    time = System.currentTimeMillis()
                )
            )
            save(ctx, list)
        }
    }

    /** بيانات الدخول المحفوظة لمصدر ما (مطابقة المصدر أولاً،
     * ثم المضيف نفسه عند اختلاف المخطط http/https). */
    fun findForOrigin(ctx: Context, origin: String): List<SavedLogin> {
        val list = load(ctx)
        val exact = list.filter { it.origin == origin }
        if (exact.isNotEmpty()) return exact
        val host = Uri.parse(origin).host ?: return emptyList()
        return list.filter { Uri.parse(it.origin).host == host }
    }

    fun remove(ctx: Context, guid: String) {
        save(ctx, load(ctx).filter { it.guid != guid })
    }

    fun clear(ctx: Context) {
        runCatching { File(ctx.filesDir, FILE).delete() }
    }

    /** مصدر رابط (المخطط + المضيف) للمطابقة والتخزين. */
    fun originOf(url: String): String {
        return runCatching {
            val uri = Uri.parse(url.trim())
            val host = uri.host
            if (host.isNullOrBlank()) url.trim()
            else "${uri.scheme ?: "https"}://$host"
        }.getOrDefault(url.trim())
    }
}

/** طلب حفظ معلّق من Gecko (يُكمل نتيجته الحوار في TabActivity). */
data class LoginSaveRequest(
    val ctx: Context,
    val origin: String,
    val username: String,
    val password: String,
    val result: GeckoResult<GeckoSession.PromptDelegate.PromptResponse>,
    val request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.LoginSaveOption>
)

/** طلب ملء معلّق من Gecko (اختيار مستخدم محفوظ أو إلغاء). */
data class LoginSelectRequest(
    val origin: String,
    val logins: List<SavedLogin>,
    val result: GeckoResult<GeckoSession.PromptDelegate.PromptResponse>,
    val request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.LoginSelectOption>
)

/** جسر بين مندوب Gecko (خارج Compose) وحوارات TabActivity. */
object LoginPromptUi {
    /** true فقط داخل تركيب TabActivity (له واجهة الحوارات) —
     * بدونه يُرفض طلب الحفظ/الملء فوراً دون تعليق الصفحة. */
    @Volatile
    var attached: Boolean = false

    var saveRequest by mutableStateOf<LoginSaveRequest?>(null)
        private set
    var selectRequest by mutableStateOf<LoginSelectRequest?>(null)
        private set

    fun showSave(request: LoginSaveRequest) {
        saveRequest = request
    }

    fun showSelect(request: LoginSelectRequest) {
        selectRequest = request
    }

    fun confirmSave(request: LoginSaveRequest) {
        PasswordStore.saveLogin(
            request.ctx,
            request.origin,
            request.username,
            request.password
        )
        val option = request.request.options.firstOrNull()
        runCatching {
            if (option != null) request.result.complete(request.request.confirm(option))
            else request.result.complete(request.request.dismiss())
        }
        saveRequest = null
    }

    fun dismissSave(request: LoginSaveRequest) {
        runCatching { request.result.complete(request.request.dismiss()) }
        saveRequest = null
    }

    fun confirmSelect(request: LoginSelectRequest, login: SavedLogin) {
        runCatching {
            val entry = LoginEntryFactory.create(
                guid = login.guid,
                origin = login.origin,
                username = login.username(),
                password = login.password(),
                formActionOrigin = login.formActionOrigin.ifBlank { null },
                httpRealm = login.httpRealm.ifBlank { null }
            )
            request.result.complete(
                request.request.confirm(LoginEntryFactory.selectOption(entry))
            )
        }.onFailure {
            runCatching { request.result.complete(request.request.dismiss()) }
        }
        selectRequest = null
    }

    fun dismissSelect(request: LoginSelectRequest) {
        runCatching { request.result.complete(request.request.dismiss()) }
        selectRequest = null
    }
}

/** مندوب طلبات Gecko لكلمات المرور فقط (v1.3): حفظ عند
 * إرسال نموذج دخول، وملء عند تركيز نموذج دخول. يُركَّب
 * على جلسة التبويب في TabActivity؛ بلا واجهة مرفقة
 * يُرفض الطلب فوراً بدل تعليقه. */
class LoginPromptDelegate(
    private val ctx: Context,
    private val urlProvider: () -> String
) : GeckoSession.PromptDelegate {
    override fun onLoginSave(
        session: GeckoSession,
        request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.LoginSaveOption>
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
        if (!LoginPromptUi.attached) {
            return GeckoResult.fromValue(request.dismiss())
        }
        val entry = request.options.firstOrNull()?.value
            ?: return GeckoResult.fromValue(request.dismiss())
        if (entry.username.isBlank() && entry.password.isBlank()) {
            return GeckoResult.fromValue(request.dismiss())
        }
        val origin = entry.origin.ifBlank { PasswordStore.originOf(urlProvider()) }
        val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        LoginPromptUi.showSave(
            LoginSaveRequest(ctx, origin, entry.username, entry.password, result, request)
        )
        return result
    }

    override fun onLoginSelect(
        session: GeckoSession,
        request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.LoginSelectOption>
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
        if (!LoginPromptUi.attached) {
            return GeckoResult.fromValue(request.dismiss())
        }
        val origin = PasswordStore.originOf(urlProvider())
        val saved = PasswordStore.findForOrigin(ctx, origin)
        if (saved.isEmpty()) {
            return GeckoResult.fromValue(request.dismiss())
        }
        val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        LoginPromptUi.showSelect(LoginSelectRequest(origin, saved, result, request))
        return result
    }
}

/** حوارات الحفظ/الملء — تُرسم داخل تركيب TabActivity فقط. */
@Composable
fun LoginPromptDialogs() {
    val save = LoginPromptUi.saveRequest
    if (save != null) {
        AlertDialog(
            onDismissRequest = { LoginPromptUi.dismissSave(save) },
            title = { Text(tr("حفظ كلمة المرور؟")) },
            text = {
                Text(
                    trf(
                        "حفظ بيانات الدخول لـ %s (المستخدم: %s)؟ تُحفظ مشفّرة على جهازك فقط.",
                        save.origin,
                        save.username
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(onClick = { LoginPromptUi.confirmSave(save) }) { Text(tr("حفظ")) }
            },
            dismissButton = {
                OutlinedButton(onClick = { LoginPromptUi.dismissSave(save) }) { Text(tr("ليس الآن")) }
            }
        )
    }
    val select = LoginPromptUi.selectRequest
    if (select != null) {
        AlertDialog(
            onDismissRequest = { LoginPromptUi.dismissSelect(select) },
            title = { Text(tr("ملء بيانات الدخول")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        trf("بيانات محفوظة لـ %s — اختر حساباً للملء:", select.origin),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    select.logins.forEach { login ->
                        OutlinedButton(
                            onClick = { LoginPromptUi.confirmSelect(select, login) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(login.username()) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                OutlinedButton(onClick = { LoginPromptUi.dismissSelect(select) }) { Text(tr("إلغاء")) }
            }
        )
    }
}

/** شاشة إدارة كلمات المرور (v1.3): قائمة المحفوظة (المصدر
 * + المستخدم + كلمة مرور مخفية مع زر إظهار) + حذف كل
 * إدخال + مسح الكل. */
@Composable
fun PasswordsScreen(
    ctx: Context,
    onBack: () -> Unit
) {
    var logins by remember { mutableStateOf(PasswordStore.load(ctx)) }
    var visibleGuids by remember { mutableStateOf(setOf<String>()) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("كلمات المرور"), style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = tr("رجوع"))
            }
        }
        Text(
            tr("تُحفظ بيانات الدخول مشفّرة بـ AndroidKeyStore على جهازك فقط، وتُملأ تلقائياً في تبويبات المتصفح الرئيسية. لا مزامنة ولا إرسال لأي خادم."),
            style = MaterialTheme.typography.bodySmall
        )
        if (logins.isNotEmpty()) {
            OutlinedButton(onClick = {
                PasswordStore.clear(ctx)
                logins = mutableListOf()
                visibleGuids = emptySet()
            }) { Text(tr("مسح كل كلمات المرور")) }
        }
        if (logins.isEmpty()) {
            Text(
                tr("لا توجد كلمات مرور محفوظة بعد — سجّل دخولك في أي موقع داخل تبويب وسيعرض المتصفح حفظها."),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        logins.forEach { login ->
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(login.origin, style = MaterialTheme.typography.titleMedium)
                    Text(
                        trf("المستخدم: %s", login.username()),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        if (login.guid in visibleGuids) trf("كلمة المرور: %s", login.password())
                        else tr("كلمة المرور: ••••••••"),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(formatTime(login.time), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            visibleGuids = if (login.guid in visibleGuids) visibleGuids - login.guid
                            else visibleGuids + login.guid
                        }) {
                            Text(if (login.guid in visibleGuids) tr("إخفاء") else tr("إظهار"))
                        }
                        OutlinedButton(onClick = {
                            PasswordStore.remove(ctx, login.guid)
                            logins = PasswordStore.load(ctx)
                        }) { Text(tr("حذف")) }
                    }
                }
            }
        }
    }
}
