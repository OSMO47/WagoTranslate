package com.cake.screentranslate

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** สถิติเล็กๆ สำหรับหน้าหลัก */
object Stats {
    private fun p(ctx: Context) = ctx.getSharedPreferences("stats", Context.MODE_PRIVATE)
    private fun todayKey() = "count_" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    fun addTranslated(ctx: Context, n: Int) {
        val k = todayKey()
        p(ctx).edit().putInt(k, p(ctx).getInt(k, 0) + n).apply()
    }

    fun today(ctx: Context) = p(ctx).getInt(todayKey(), 0)

    fun setLast(ctx: Context, src: String, th: String) =
        p(ctx).edit().putString("last_src", src).putString("last_th", th).apply()

    fun last(ctx: Context): Pair<String, String>? {
        val s = p(ctx).getString("last_src", null) ?: return null
        return s to (p(ctx).getString("last_th", "") ?: "")
    }

    fun setActiveEngine(ctx: Context, name: String) = p(ctx).edit().putString("engine", name).apply()
    fun activeEngine(ctx: Context) = p(ctx).getString("engine", null)

    fun onboarded(ctx: Context) = p(ctx).getBoolean("onboarded", false)
    fun setOnboarded(ctx: Context) = p(ctx).edit().putBoolean("onboarded", true).apply()
}
