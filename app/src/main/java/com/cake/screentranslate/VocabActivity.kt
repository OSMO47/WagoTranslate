package com.cake.screentranslate

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import java.util.Locale

/** สมุดคำศัพท์ + แฟลชการ์ดแบบ Leitner (คำที่จำไม่ได้จะกลับมาบ่อยกว่า) */
class VocabActivity : ComponentActivity() {

    private var tts: TextToSpeech? = null
    private var inReview = false
    private val pad by lazy { (16 * resources.displayMetrics.density).toInt() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this) {}
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (inReview) showList() else finish()
            }
        })
        showList()
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    private fun speak(e: VocabStore.Entry) {
        tts?.language = if (e.lang == "ja") Locale.JAPANESE else Locale.US
        tts?.speak(e.text, TextToSpeech.QUEUE_FLUSH, null, "v")
    }

    private fun text(t: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
    }

    // ---------- รายการ ----------

    private fun showList() {
        inReview = false
        val items = VocabStore.all(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        root.addView(text("📚 สมุดคำศัพท์ (${items.size})", 22f))
        val due = items.count { it.box < 3 }
        root.addView(text("ยังจำไม่แม่น: $due คำ", 14f, Color.LTGRAY))

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar.addView(Button(this).apply {
            text = "ทบทวน"
            isEnabled = items.isNotEmpty()
            setOnClickListener { showReview() }
        })
        bar.addView(Button(this).apply {
            text = "ส่งออก (Anki)"
            isEnabled = items.isNotEmpty()
            setOnClickListener { export() }
        })
        root.addView(bar)

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (items.isEmpty()) {
            list.addView(text("\nยังไม่มีคำศัพท์\nตอนเล่นเกม แตะกล่องคำแปล แล้วกด ⭐ เพื่อบันทึก", 15f, Color.LTGRAY))
        }
        for (e in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, pad / 2, 0, pad / 2)
                setOnClickListener { speak(e) }
                setOnLongClickListener {
                    AlertDialog.Builder(this@VocabActivity)
                        .setMessage("ลบ \"${e.text}\" ออกจากสมุด?")
                        .setPositiveButton("ลบ") { _, _ ->
                            VocabStore.remove(this@VocabActivity, e.text)
                            showList()
                        }
                        .setNegativeButton("ยกเลิก", null)
                        .show()
                    true
                }
            }
            val stars = "★".repeat(e.box) + "☆".repeat(5 - e.box)
            row.addView(text(e.text, 18f))
            if (e.reading.isNotBlank()) row.addView(text(e.reading, 14f, Color.rgb(255, 200, 80)))
            row.addView(text("${e.meaning}   $stars", 15f, Color.LTGRAY))
            list.addView(row)
            list.addView(View(this).apply {
                setBackgroundColor(Color.DKGRAY)
                minimumHeight = 1
            })
        }
        list.addView(text("\nแตะ = ฟังเสียง · กดค้าง = ลบ", 13f, Color.GRAY))
        root.addView(ScrollView(this).apply { addView(list) })
        setContentView(root)
    }

    private fun export() {
        val tsv = VocabStore.exportTsv(this)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "WagoTranslate vocab.tsv")
            putExtra(Intent.EXTRA_TEXT, tsv)
        }, "ส่งออกคำศัพท์"))
        Toast.makeText(this, "รูปแบบ: ด้านหน้า<TAB>ด้านหลัง ใช้ Import ใน Anki ได้", Toast.LENGTH_LONG).show()
    }

    // ---------- แฟลชการ์ด ----------

    private fun pickNext(): VocabStore.Entry? {
        val items = VocabStore.all(this)
        if (items.isEmpty()) return null
        // สุ่มแบบถ่วงน้ำหนัก: กล่อง 0 มีโอกาสออกมากสุด
        val weights = items.map { 1.0 / (1 shl it.box) }
        var r = Math.random() * weights.sum()
        for (i in items.indices) {
            r -= weights[i]
            if (r <= 0) return items[i]
        }
        return items.last()
    }

    private fun showReview() {
        inReview = true
        val e = pickNext() ?: return showList()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
        }
        root.addView(text(if (e.kind == "word") "คำศัพท์" else "ประโยค", 14f, Color.LTGRAY))
        root.addView(text(e.text, if (e.text.length <= 8) 40f else 24f).apply { gravity = Gravity.CENTER })
        val answer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.INVISIBLE
            setPadding(0, pad, 0, pad)
        }
        if (e.reading.isNotBlank()) {
            answer.addView(text(e.reading, 20f, Color.rgb(255, 200, 80)).apply { gravity = Gravity.CENTER })
        }
        answer.addView(text(e.meaning, 20f).apply { gravity = Gravity.CENTER })
        root.addView(answer)

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val reveal = Button(this).apply { text = "ดูคำตอบ" }
        val again = Button(this).apply {
            text = "❌ ยังไม่ได้"
            visibility = View.GONE
            setOnClickListener { VocabStore.setBox(this@VocabActivity, e.text, 0); showReview() }
        }
        val good = Button(this).apply {
            text = "✅ จำได้"
            visibility = View.GONE
            setOnClickListener { VocabStore.setBox(this@VocabActivity, e.text, e.box + 1); showReview() }
        }
        reveal.setOnClickListener {
            answer.visibility = View.VISIBLE
            reveal.visibility = View.GONE
            again.visibility = View.VISIBLE
            good.visibility = View.VISIBLE
            speak(e)
        }
        bar.addView(again); bar.addView(reveal); bar.addView(good)
        root.addView(bar)
        root.addView(Button(this).apply {
            text = "🔊 ฟัง"
            setOnClickListener { speak(e) }
        })
        root.addView(text("\nกดย้อนกลับเพื่อออก", 13f, Color.GRAY))
        setContentView(root)
    }
}
