package com.cake.screentranslate

import com.atilika.kuromoji.ipadic.Token
import com.atilika.kuromoji.ipadic.Tokenizer

/** ตัดคำภาษาญี่ปุ่น + คำอ่าน (ฟุริงานะ) ด้วย Kuromoji (ออฟไลน์) */
object JpText {

    @Volatile
    private var tokenizer: Tokenizer? = null

    /** โหลดพจนานุกรม (~1-2 วินาที) เรียกจาก background thread */
    fun init() {
        if (tokenizer == null) {
            synchronized(this) {
                if (tokenizer == null) tokenizer = Tokenizer()
            }
        }
    }

    private fun tokens(text: String): List<Token> {
        init()
        return tokenizer!!.tokenize(text)
    }

    private val KANJI = Regex("[\\u3400-\\u4dbf\\u4e00-\\u9fff々]")

    fun hasKanji(s: String) = KANJI.containsMatchIn(s)

    fun toHiragana(s: String): String = buildString {
        for (c in s) append(if (c in 'ァ'..'ヶ') c - 0x60 else c)
    }

    private fun readingOf(t: Token): String =
        if (t.reading == null || t.reading == "*") t.surface else toHiragana(t.reading)

    /** "日本語を勉強する" -> "日本語(にほんご)を勉強(べんきょう)する" */
    fun furigana(text: String): String =
        tokens(text).joinToString("") { t ->
            if (hasKanji(t.surface) && t.reading != null && t.reading != "*")
                "${t.surface}(${readingOf(t)})"
            else t.surface
        }

    /** แยกเป็นช่วง (คำ, คำอ่าน) — คำอ่านมีเฉพาะคำที่มีคันจิ ใช้วาดฟุริงานะ */
    fun segments(text: String): List<Pair<String, String?>> =
        tokens(text).map { t ->
            if (hasKanji(t.surface) && t.reading != null && t.reading != "*") t.surface to readingOf(t)
            else t.surface to null
        }

    /** อ่านทั้งประโยคเป็นฮิรางานะ */
    fun reading(text: String): String = tokens(text).joinToString("") { readingOf(it) }

    data class Word(val base: String, val reading: String, val pos: String)

    private val POS_TH = mapOf(
        "名詞" to "คำนาม", "動詞" to "คำกริยา", "形容詞" to "คุณศัพท์ い",
        "副詞" to "คำวิเศษณ์", "形容動詞" to "คุณศัพท์ な"
    )

    /** คำศัพท์หลักในประโยค (นาม/กริยา/คุณศัพท์/วิเศษณ์) ในรูปพจนานุกรม */
    fun contentWords(text: String, max: Int = 10): List<Word> {
        val out = LinkedHashMap<String, Word>()
        for (t in tokens(text)) {
            val p1 = t.partOfSpeechLevel1
            val p2 = t.partOfSpeechLevel2
            if (p1 !in POS_TH.keys) continue
            if (p1 == "名詞" && (p2 == "数" || p2 == "代名詞" || p2 == "非自立" || p2 == "接尾")) continue
            if (p1 == "動詞" && p2 == "非自立") continue
            val base = if (t.baseForm == null || t.baseForm == "*") t.surface else t.baseForm
            if (base.length < 2 && !hasKanji(base)) continue
            if (out.containsKey(base)) continue
            val rd = if (base == t.surface) readingOf(t) else reading(base)
            val pos = if (p1 == "名詞" && p2 == "形容動詞語幹") POS_TH["形容動詞"]!! else POS_TH[p1]!!
            out[base] = Word(base, rd, pos)
            if (out.size >= max) break
        }
        return out.values.toList()
    }
}
