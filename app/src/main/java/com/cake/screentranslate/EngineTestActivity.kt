package com.cake.screentranslate

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** ทดสอบว่า Gemini Nano ใช้ได้ไหม และเทียบคำแปลแต่ละตัว */
class EngineTestActivity : ComponentActivity() {

    private lateinit var tr: Translators
    private lateinit var log: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun out(s: String) {
        log.append(s + "\n\n")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tr = Translators(applicationContext)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(36), dp(20), dp(24))
        }
        root.addView(TextView(this).apply { text = "🧪 ทดสอบตัวแปล"; textSize = 22f })
        val input = EditText(this).apply {
            setText("お前、まだそんなところで何をしているんだ？早く行こうぜ！")
            minLines = 2
        }
        root.addView(input)

        root.addView(Button(this).apply {
            text = "1) เช็ก/ดาวน์โหลด Gemini Nano"
            setOnClickListener {
                lifecycleScope.launch {
                    try {
                        out("สถานะ Nano: " + tr.nano.statusText(tr.nano.status()))
                        val ok = tr.nano.ensureReady { msg -> runOnUiThread { out(msg) } }
                        out(if (ok) "✅ Gemini Nano พร้อมใช้" else "❌ Nano ยังใช้ไม่ได้")
                    } catch (e: Exception) {
                        out("❌ เช็ก Nano ไม่ได้: ${e.message}")
                    }
                }
            }
        })
        root.addView(Button(this).apply {
            text = "2) เทียบคำแปลทุกตัว"
            setOnClickListener {
                val text = input.text.toString().trim()
                if (text.isEmpty()) return@setOnClickListener
                val lang = if (Regex("[\\u3040-\\u30ff\\u4e00-\\u9fff]").containsMatchIn(text)) "ja" else "en"
                lifecycleScope.launch {
                    out("กำลังโหลดโมเดล ML Kit…")
                    tr.prepare { msg -> out(msg) }
                    val t0 = System.currentTimeMillis()
                    val fast = tr.fast(text, lang)
                    out("ML Kit (${System.currentTimeMillis() - t0}ms):\n$fast")
                    try {
                        val t1 = System.currentTimeMillis()
                        val r = tr.nano.generate(
                            "Translate this text into natural, casual Thai. Reply with the Thai translation only.\n\nText: $text"
                        )
                        out("Gemini Nano (${System.currentTimeMillis() - t1}ms):\n$r")
                    } catch (e: Exception) {
                        out("Gemini Nano: ใช้ไม่ได้ (${e.message})")
                    }
                    val key = Settings.apiKey(this@EngineTestActivity)
                    if (key.isNotEmpty()) {
                        try {
                            val t2 = System.currentTimeMillis()
                            val r = GeminiApiEngine(key, Settings.model(this@EngineTestActivity)).generate(
                                "Translate this text into natural, casual Thai. Reply with the Thai translation only.\n\nText: $text"
                            )
                            out("Gemini API (${System.currentTimeMillis() - t2}ms):\n$r")
                        } catch (e: Exception) {
                            out("Gemini API: ผิดพลาด (${e.message})")
                        }
                    } else out("Gemini API: ยังไม่ได้ใส่ key")
                }
            }
        })
        root.addView(Button(this).apply {
            text = "3) ลองอธิบายไวยากรณ์"
            setOnClickListener {
                val text = input.text.toString().trim()
                lifecycleScope.launch {
                    tr.prepare { }
                    out("ใช้: ${tr.engineLabel()}")
                    out(tr.explain(text, "ja"))
                }
            }
        })
        log = TextView(this).apply { textSize = 15f; setPadding(0, dp(12), 0, 0) }
        root.addView(log)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onDestroy() {
        tr.close()
        super.onDestroy()
    }
}
