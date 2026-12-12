package com.cake.screentranslate

import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** การตั้งค่าของแอป */
object Settings {
    const val PREFS = "settings"
    const val KEY_ENGLISH = "translate_english"
    const val KEY_ENGINE = "engine"        // auto | mlkit | nano | gemini
    const val KEY_API = "gemini_key"
    const val KEY_MODEL = "gemini_model"
    const val DEFAULT_MODEL = "gemini-flash-latest"

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun english(ctx: Context) = p(ctx).getBoolean(KEY_ENGLISH, true)
    fun engine(ctx: Context) = p(ctx).getString(KEY_ENGINE, "auto") ?: "auto"
    fun apiKey(ctx: Context) = (p(ctx).getString(KEY_API, "") ?: "").trim()
    fun model(ctx: Context) = (p(ctx).getString(KEY_MODEL, "") ?: "").trim().ifEmpty { DEFAULT_MODEL }
    fun put(ctx: Context, key: String, value: String) = p(ctx).edit().putString(key, value).apply()
    fun putBool(ctx: Context, key: String, value: Boolean) = p(ctx).edit().putBoolean(key, value).apply()
}

/** โมเดลภาษา (LLM) ที่ใช้แปลคุณภาพสูง / อธิบายไวยากรณ์ */
interface LlmEngine {
    val name: String
    suspend fun generate(prompt: String): String
}

/** Gemini Nano ในเครื่อง ผ่าน ML Kit GenAI Prompt API (ฟรี ออฟไลน์ เฉพาะเครื่องที่รองรับ) */
class NanoEngine : LlmEngine {
    override val name = "Gemini Nano"
    private val model by lazy { Generation.getClient() }

    suspend fun status(): Any = model.checkStatus()

    fun statusText(s: Any): String = when (s) {
        FeatureStatus.AVAILABLE -> "พร้อมใช้งาน ✓"
        FeatureStatus.DOWNLOADABLE -> "รองรับ แต่ต้องดาวน์โหลดโมเดล"
        FeatureStatus.DOWNLOADING -> "กำลังดาวน์โหลดโมเดล…"
        FeatureStatus.UNAVAILABLE -> "เครื่องนี้ใช้ไม่ได้ (หรือระบบยังไม่พร้อม)"
        else -> "ไม่ทราบสถานะ ($s)"
    }

    /** คืนค่า true ถ้าพร้อมใช้ (ดาวน์โหลดให้ถ้าจำเป็น) */
    suspend fun ensureReady(onProgress: (String) -> Unit = {}): Boolean {
        val s = status()
        if (s == FeatureStatus.AVAILABLE) return true
        if (s != FeatureStatus.DOWNLOADABLE) {
            onProgress(statusText(s))
            return false
        }
        var ok = false
        model.download().collect { st ->
            when (st) {
                is DownloadStatus.DownloadStarted -> onProgress("เริ่มดาวน์โหลด Gemini Nano…")
                is DownloadStatus.DownloadProgress ->
                    onProgress("ดาวน์โหลดแล้ว ${st.totalBytesDownloaded / 1_000_000} MB")
                is DownloadStatus.DownloadCompleted -> {
                    ok = true
                    onProgress("ดาวน์โหลดเสร็จ ✓")
                }
                is DownloadStatus.DownloadFailed -> onProgress("ดาวน์โหลดไม่สำเร็จ: ${st.e.message}")
                else -> {}
            }
        }
        return ok
    }

    override suspend fun generate(prompt: String): String {
        val r = model.generateContent(
            generateContentRequest(TextPart(prompt)) {
                temperature = 0.2f
                topK = 10
                candidateCount = 1
            }
        )
        return r.candidates.firstOrNull()?.text?.trim().orEmpty()
    }

    fun close() {
        try { (model as? AutoCloseable)?.close() } catch (_: Exception) {}
    }
}

/** Gemini API บนคลาวด์ (ใช้ API key ของผู้ใช้เอง มี free tier) */
class GeminiApiEngine(private val key: String, private val model: String) : LlmEngine {
    override val name = "Gemini API"

    override suspend fun generate(prompt: String): String = withContext(Dispatchers.IO) {
        val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("x-goog-api-key", key)
            val body = JSONObject()
                .put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                ))
                .put("generationConfig", JSONObject().put("temperature", 0.2))
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("Gemini API HTTP $code: ${txt.take(200)}")
            val parts = JSONObject(txt).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            buildString {
                for (i in 0 until parts.length()) append(parts.getJSONObject(i).optString("text"))
            }.trim()
        } finally {
            c.disconnect()
        }
    }
}

/** รวมตัวแปลทั้งหมด + cache */
class Translators(private val ctx: Context) {

    private fun mk(from: String, to: String): Translator = Translation.getClient(
        TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build()
    )
    private val jaTh by lazy { mk(TranslateLanguage.JAPANESE, TranslateLanguage.THAI) }
    private val enTh by lazy { mk(TranslateLanguage.ENGLISH, TranslateLanguage.THAI) }
    private val jaEn by lazy { mk(TranslateLanguage.JAPANESE, TranslateLanguage.ENGLISH) }

    val nano = NanoEngine()
    @Volatile var nanoReady = false
        private set
    @Volatile var mlkitReady = false
        private set

    private val cache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 500
    }

    private fun cached(key: String): String? = synchronized(cache) { cache[key] }
    private fun store(key: String, v: String) = synchronized(cache) { cache[key] = v }

    /** โหลดโมเดล ML Kit และเช็ก/โหลด Gemini Nano */
    suspend fun prepare(onMsg: (String) -> Unit) {
        val cond = DownloadConditions.Builder().build()
        try {
            jaTh.downloadModelIfNeeded(cond).await()
            enTh.downloadModelIfNeeded(cond).await()
            jaEn.downloadModelIfNeeded(cond).await()
            mlkitReady = true
            onMsg("ตัวแปลออฟไลน์พร้อม ✓")
        } catch (e: Exception) {
            onMsg("โหลดโมเดลแปลไม่สำเร็จ: ต่อเน็ตแล้วเปิดใหม่")
        }
        val eng = Settings.engine(ctx)
        if (eng == "auto" || eng == "nano") {
            nanoReady = try { nano.ensureReady { } } catch (e: Exception) { false }
            if (nanoReady) onMsg("Gemini Nano พร้อม ✓ (แปลคุณภาพสูง)")
        }
    }

    /** แปลเร็ว (ML Kit ออฟไลน์) */
    suspend fun fast(text: String, lang: String): String {
        val key = "f|$lang|$text"
        cached(key)?.let { return it }
        val t = if (lang == "ja") jaTh else enTh
        val r = try { t.translate(text).await() } catch (e: Exception) { return "(แปลไม่ได้)" }
        store(key, r)
        return r
    }

    suspend fun japaneseToEnglish(text: String): String {
        val key = "e|$text"
        cached(key)?.let { return it }
        val r = try { jaEn.translate(text).await() } catch (e: Exception) { return "" }
        store(key, r)
        return r
    }

    /** LLM ที่ใช้ได้ตอนนี้ตามการตั้งค่า (null = ใช้แค่ ML Kit) */
    fun llm(): LlmEngine? {
        val key = Settings.apiKey(ctx)
        val api = if (key.isNotEmpty()) GeminiApiEngine(key, Settings.model(ctx)) else null
        return when (Settings.engine(ctx)) {
            "mlkit" -> null
            "nano" -> if (nanoReady) nano else null
            "gemini" -> api
            else -> if (nanoReady) nano else api
        }
    }

    private fun langName(lang: String) = if (lang == "ja") "Japanese" else "English"

    /** แปลคุณภาพสูงด้วย LLM คืน null ถ้าไม่มี LLM หรือผิดพลาด */
    suspend fun quality(text: String, lang: String): String? {
        val e = llm() ?: return null
        val key = "q|${e.name}|$lang|$text"
        cached(key)?.let { return it }
        val prompt = "Translate this ${langName(lang)} text from a game or app screen into natural, " +
            "casual Thai. Keep names as they are. Reply with the Thai translation only, no notes.\n\n" +
            "Text: $text"
        return try {
            e.generate(prompt).takeIf { it.isNotBlank() }?.also { store(key, it) }
        } catch (ex: Exception) {
            null
        }
    }

    /** อธิบายไวยากรณ์เป็นภาษาไทย */
    suspend fun explain(text: String, lang: String): String {
        val e = llm() ?: return "ต้องใช้ Gemini Nano หรือใส่ Gemini API key ในหน้าตั้งค่าก่อน"
        val key = "x|${e.name}|$lang|$text"
        cached(key)?.let { return it }
        val prompt = if (lang == "ja")
            "คุณคือครูสอนภาษาญี่ปุ่นให้คนไทยระดับ JLPT N4 อธิบายประโยคนี้เป็นภาษาไทยแบบกระชับ:\n" +
                "1) คำแปลที่เป็นธรรมชาติ\n2) แยกไวยากรณ์และคำช่วยสำคัญทีละจุด\n" +
                "3) คำศัพท์สำคัญพร้อมคำอ่านฮิรางานะ\n\nประโยค: $text"
        else
            "You are an English teacher for Thai learners. Explain this sentence in Thai, briefly:\n" +
                "1) natural Thai translation\n2) key grammar points and idioms\n" +
                "3) important vocabulary with meanings\n\nSentence: $text"
        return try {
            e.generate(prompt).also { store(key, it) }
        } catch (ex: Exception) {
            "อธิบายไม่สำเร็จ (${e.name}): ${ex.message}"
        }
    }

    fun engineLabel(): String = llm()?.name ?: "ML Kit (ออฟไลน์)"

    fun close() {
        for (t in listOf(jaTh, enTh, jaEn)) try { t.close() } catch (_: Exception) {}
        nano.close()
    }
}
