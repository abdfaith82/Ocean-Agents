package com.abd.oceanagents

import android.content.Context
import java.util.UUID

/**
 * تخزين تسجيل WARP (v1.5) — على نمط WebshareStore:
 * المفتاح الخاص ومعرّف التسجيل والـ token ثلاث سلاسل منفصلة
 * مشفّرة عبر SecretStore (Android Keystore)؛ وinstall_id
 * وإصدار الـ API والمنافذ قيم عادية غير سرية.
 *
 * لا يُخزَّن نص ‎.conf هنا — يُبنى في الذاكرة عند كل اتصال
 * ويُحفظ عبر WireGuardEngine.saveConfig باسم "warp". */
object WarpStore {
    private const val PREFS = "warp"

    data class SavedRegistration(val id: String, val token: String, val privateKeyB64: String)

    fun installId(ctx: Context): String {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = p.getString("install_id", "") ?: ""
        if (existing.isNotBlank()) return existing
        val fresh = UUID.randomUUID().toString()
        p.edit().putString("install_id", fresh).apply()
        return fresh
    }

    fun saveRegistration(ctx: Context, id: String, token: String, privateKeyB64: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("warp_id", SecretStore.encrypt(id))
            .putString("warp_token", SecretStore.encrypt(token))
            .putString("warp_privkey", SecretStore.encrypt(privateKeyB64))
            .apply()
    }

    fun registration(ctx: Context): SavedRegistration? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = SecretStore.decrypt(p.getString("warp_id", "") ?: "")
        val token = SecretStore.decrypt(p.getString("warp_token", "") ?: "")
        val priv = SecretStore.decrypt(p.getString("warp_privkey", "") ?: "")
        if (id.isBlank() || token.isBlank() || priv.isBlank()) return null
        return SavedRegistration(id, token, priv)
    }

    fun isRegistered(ctx: Context): Boolean = registration(ctx) != null

    fun saveWorkingVersion(ctx: Context, version: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("warp_version", version).apply()
    }

    fun workingVersion(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("warp_version", null)?.takeIf { it.isNotBlank() }

    fun savePorts(ctx: Context, ports: List<Int>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("warp_ports", ports.joinToString(",")).apply()
    }

    fun ports(ctx: Context): List<Int> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("warp_ports", "")?.split(",")
            ?.mapNotNull { it.toIntOrNull() }?.filter { it > 0 }
            ?: emptyList()

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("warp_id").remove("warp_token").remove("warp_privkey")
            .remove("warp_version").remove("warp_ports").apply()
    }
}
