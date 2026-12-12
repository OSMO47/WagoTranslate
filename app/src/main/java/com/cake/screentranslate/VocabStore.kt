package com.cake.screentranslate

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** สมุดคำศัพท์ที่บันทึกไว้ (เก็บในเครื่อง) */
object VocabStore {

    data class Entry(
        val text: String,       // ต้นฉบับ (ญี่ปุ่น/อังกฤษ)
        val reading: String,    // คำอ่าน (ญี่ปุ่น) หรือว่าง
        val meaning: String,    // คำแปลไทย
        val lang: String,       // "ja" | "en"
        val kind: String,       // "word" | "sentence"
        val box: Int = 0,       // กล่อง Leitner 0..5 (ยิ่งสูงยิ่งจำได้)
        val added: Long = System.currentTimeMillis()
    )

    private const val PREFS = "vocab"
    private const val KEY = "items"

    fun all(ctx: Context): MutableList<Entry> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val list = mutableListOf<Entry>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list += Entry(
                o.optString("text"), o.optString("reading"), o.optString("meaning"),
                o.optString("lang", "ja"), o.optString("kind", "word"),
                o.optInt("box", 0), o.optLong("added", 0L)
            )
        }
        return list
    }

    /** ใช้ตอนซิงก์: แทนทั้งชุดโดยไม่สั่งซิงก์ซ้ำ */
    @Synchronized
    fun replaceAll(ctx: Context, list: List<Entry>) = save(ctx, list, notify = false)

    private fun save(ctx: Context, list: List<Entry>, notify: Boolean = true) {
        val arr = JSONArray()
        for (e in list) {
            arr.put(JSONObject().apply {
                put("text", e.text); put("reading", e.reading); put("meaning", e.meaning)
                put("lang", e.lang); put("kind", e.kind); put("box", e.box); put("added", e.added)
            })
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
        if (notify) GoogleSync.schedule(ctx)
    }

    /** คืนค่า false ถ้ามีอยู่แล้ว */
    @Synchronized
    fun add(ctx: Context, e: Entry): Boolean {
        val list = all(ctx)
        if (list.any { it.text == e.text }) return false
        list.add(0, e)
        save(ctx, list)
        return true
    }

    @Synchronized
    fun remove(ctx: Context, text: String) {
        save(ctx, all(ctx).filterNot { it.text == text })
    }

    @Synchronized
    fun setBox(ctx: Context, text: String, box: Int) {
        save(ctx, all(ctx).map { if (it.text == text) it.copy(box = box.coerceIn(0, 5)) else it })
    }

    /** ส่งออกแบบ TSV: วางใน Anki (Import) หรือ Google Sheets ได้ */
    fun exportTsv(ctx: Context): String =
        all(ctx).joinToString("\n") { e ->
            val front = e.text.replace('\t', ' ').replace('\n', ' ')
            val back = listOf(e.reading, e.meaning).filter { it.isNotBlank() }
                .joinToString("<br>").replace('\t', ' ').replace('\n', ' ')
            "$front\t$back"
        }
}
