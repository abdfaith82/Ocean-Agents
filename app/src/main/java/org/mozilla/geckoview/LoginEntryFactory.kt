package org.mozilla.geckoview

import org.mozilla.gecko.util.GeckoBundle

/**
 * مصنع إدخالات تسجيل الدخول (v1.3).
 *
 * يعيش في حزمة GeckoView نفسها عمداً: مُنشئ
 * Autocomplete.LoginEntry(GeckoBundle) خاص بالحزمة
 * (package-private) بلا مُنشئ عام ولا مصنع عام في
 * GeckoView 141، وحقوله final بلا setters. أسماء مفاتيح
 * الحزمة («guid» و«origin» و«formActionOrigin» و
 * «httpRealm» و«username» و«password») مُتحقق منها من
 * ثوابت الصنف نفسه في classes.jar (javap -constants)،
 * والمُنشئ يقرأها عبر GeckoBundle.getString — فإن غيّرت
 * موزيلا المفاتيح في إصدار لاحق، يفشل الملء بهدوء
 * (يُرفض الطلب) دون انهيار ودون تسريب.
 */
object LoginEntryFactory {
    fun create(
        guid: String,
        origin: String,
        username: String,
        password: String,
        formActionOrigin: String? = null,
        httpRealm: String? = null
    ): Autocomplete.LoginEntry {
        val bundle = GeckoBundle()
        bundle.putString("guid", guid)
        bundle.putString("origin", origin)
        if (formActionOrigin != null) bundle.putString("formActionOrigin", formActionOrigin)
        if (httpRealm != null) bundle.putString("httpRealm", httpRealm)
        bundle.putString("username", username)
        bundle.putString("password", password)
        return Autocomplete.LoginEntry(bundle)
    }

    fun selectOption(entry: Autocomplete.LoginEntry): Autocomplete.LoginSelectOption =
        Autocomplete.LoginSelectOption(entry)
}
