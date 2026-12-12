package com.cake.screentranslate

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SysSettings
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private lateinit var status: TextView

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val svc = Intent(this, TranslateService::class.java).apply {
                    putExtra(TranslateService.EXTRA_CODE, result.resultCode)
                    putExtra(TranslateService.EXTRA_DATA, result.data)
                }
                ContextCompat.startForegroundService(this, svc)
                Toast.makeText(this, "เริ่มแล้ว: แตะ 訳 = แปล · กดค้าง = เมนู", Toast.LENGTH_LONG).show()
                moveTaskToBack(true)
            } else {
                Toast.makeText(this, "ไม่ได้อนุญาตให้จับภาพหน้าจอ", Toast.LENGTH_SHORT).show()
            }
        }

    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { askProjection() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun header(t: String) = TextView(this).apply {
        text = t
        textSize = 17f
        setPadding(0, dp(20), 0, dp(6))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(36), dp(20), dp(24))
        }
        root.addView(TextView(this).apply { text = "แปลหน้าจอ + เรียนภาษา"; textSize = 24f })
        root.addView(TextView(this).apply { text = "ญี่ปุ่น/อังกฤษ → ไทย · v0.3"; textSize = 14f })
        status = TextView(this).apply {
            textSize = 14f
            setPadding(0, dp(12), 0, dp(8))
        }
        root.addView(status)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Button(this).apply { text = "▶ เริ่ม"; setOnClickListener { start() } })
        row.addView(Button(this).apply {
            text = "■ หยุด"
            setOnClickListener { stopService(Intent(this@MainActivity, TranslateService::class.java)) }
        })
        row.addView(Button(this).apply {
            text = "📚 สมุด"
            setOnClickListener { startActivity(Intent(this@MainActivity, VocabActivity::class.java)) }
        })
        root.addView(row)

        // ---- ตัวแปล ----
        root.addView(header("ตัวแปลคุณภาพสูง (AI)"))
        val engines = listOf(
            "auto" to "อัตโนมัติ (Nano → Gemini API → ML Kit)",
            "nano" to "Gemini Nano ในเครื่อง (ฟรี ออฟไลน์)",
            "gemini" to "Gemini API (ใช้ key ของตัวเอง)",
            "mlkit" to "ML Kit อย่างเดียว (เร็ว ออฟไลน์)"
        )
        val group = RadioGroup(this)
        val current = Settings.engine(this)
        engines.forEachIndexed { i, (key, label) ->
            group.addView(RadioButton(this).apply {
                id = 1000 + i
                text = label
                isChecked = key == current
            })
        }
        group.setOnCheckedChangeListener { _, id ->
            Settings.put(this, Settings.KEY_ENGINE, engines[id - 1000].first)
            Toast.makeText(this, "มีผลเมื่อกดเริ่มใหม่", Toast.LENGTH_SHORT).show()
        }
        root.addView(group)
        root.addView(Button(this).apply {
            text = "🧪 ทดสอบ Gemini Nano / ตัวแปล"
            setOnClickListener { startActivity(Intent(this@MainActivity, EngineTestActivity::class.java)) }
        })

        root.addView(header("Gemini API key (ไม่บังคับ)"))
        root.addView(TextView(this).apply {
            textSize = 13f
            text = "ขอ key ฟรีได้ที่ aistudio.google.com → Get API key (free tier มีโควตาต่อวัน)"
        })
        val keyBox = EditText(this).apply {
            hint = "วาง API key ที่นี่"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(Settings.apiKey(this@MainActivity))
        }
        root.addView(keyBox)
        val modelBox = EditText(this).apply {
            hint = "โมเดล (ค่าเริ่มต้น ${Settings.DEFAULT_MODEL})"
            setText(Settings.model(this@MainActivity))
        }
        root.addView(modelBox)
        root.addView(Button(this).apply {
            text = "บันทึก key"
            setOnClickListener {
                Settings.put(this@MainActivity, Settings.KEY_API, keyBox.text.toString().trim())
                Settings.put(this@MainActivity, Settings.KEY_MODEL, modelBox.text.toString().trim())
                Toast.makeText(this@MainActivity, "บันทึกแล้ว", Toast.LENGTH_SHORT).show()
            }
        })

        // ---- อื่นๆ ----
        root.addView(header("ตั้งค่าอื่น"))
        root.addView(CheckBox(this).apply {
            text = "แปลภาษาอังกฤษด้วย (EN→TH)"
            isChecked = Settings.english(this@MainActivity)
            setOnCheckedChangeListener { _, on -> Settings.putBool(this@MainActivity, Settings.KEY_ENGLISH, on) }
        })

        root.addView(header("วิธีใช้"))
        root.addView(TextView(this).apply {
            textSize = 14f
            text = "• แตะ 訳 → แปลทั้งจอ\n" +
                "• กด 訳 ค้าง → เมนู: ลากเลือกพื้นที่ / ⚡ Realtime / การ์ดเรียน / ปิด\n" +
                "• ⚡ Realtime: ลากกรอบกล่องบทพูด แอปจะแปลอัตโนมัติเมื่อข้อความเปลี่ยน " +
                "คำแปลขึ้นเป็นแถบใต้กรอบแบบไม่บังการแตะ เล่นต่อได้เลย (แตะ ⚡ = การ์ดเรียน)\n" +
                "• แตะกล่องคำแปล → การ์ดเรียน: คำอ่าน, คำศัพท์, คำแปล AI, อธิบายไวยากรณ์, ฟังเสียง, ⭐ บันทึก\n" +
                "• ✨ = คำแปลที่เกลาด้วย AI แล้ว"
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        status.text = if (SysSettings.canDrawOverlays(this))
            "✓ สิทธิ์แสดงทับแอปอื่น: อนุญาตแล้ว"
        else
            "✗ ยังไม่ได้อนุญาต 'แสดงทับแอปอื่น' (กดเริ่มเพื่อไปตั้งค่า)"
    }

    private fun start() {
        if (!SysSettings.canDrawOverlays(this)) {
            startActivity(
                Intent(SysSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            Toast.makeText(this, "เปิดสวิตช์ให้แอปนี้ แล้วกลับมากดเริ่มอีกครั้ง", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        askProjection()
    }

    private fun askProjection() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }
}
