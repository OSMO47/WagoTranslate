package com.cake.screentranslate

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    companion object {
        const val PREFS = "settings"
        const val KEY_ENGLISH = "translate_english"
    }

    private lateinit var status: TextView

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val svc = Intent(this, TranslateService::class.java).apply {
                    putExtra(TranslateService.EXTRA_CODE, result.resultCode)
                    putExtra(TranslateService.EXTRA_DATA, result.data)
                }
                ContextCompat.startForegroundService(this, svc)
                Toast.makeText(this, "เริ่มแล้ว: กดปุ่ม 訳 ลอยๆ เพื่อแปลหน้าจอ", Toast.LENGTH_LONG).show()
                moveTaskToBack(true)
            } else {
                Toast.makeText(this, "ไม่ได้อนุญาตให้จับภาพหน้าจอ", Toast.LENGTH_SHORT).show()
            }
        }

    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { askProjection() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad * 2, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "แปลหน้าจอ ญี่ปุ่น → ไทย"
            textSize = 22f
        })
        status = TextView(this).apply {
            textSize = 15f
            setPadding(0, pad, 0, pad)
        }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "เริ่ม"
            setOnClickListener { start() }
        })
        root.addView(Button(this).apply {
            text = "หยุด"
            setOnClickListener {
                stopService(Intent(this@MainActivity, TranslateService::class.java))
            }
        })
        root.addView(CheckBox(this).apply {
            text = "แปลภาษาอังกฤษด้วย (EN→TH)"
            isChecked = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_ENGLISH, true)
            setOnCheckedChangeListener { _, on ->
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ENGLISH, on).apply()
            }
        })
        root.addView(Button(this).apply {
            text = "📚 สมุดคำศัพท์ / ทบทวน"
            setOnClickListener { startActivity(Intent(this@MainActivity, VocabActivity::class.java)) }
        })
        root.addView(TextView(this).apply {
            textSize = 14f
            setPadding(0, pad, 0, 0)
            text = "วิธีใช้:\n" +
                "• กดปุ่ม 訳 → แปลข้อความญี่ปุ่นบนจอ\n" +
                "• แตะกล่องคำแปล → การ์ดเรียน: คำอ่าน, คำศัพท์, ฟังเสียง, บันทึก\n" +
                "• แตะที่ว่าง → ปิดคำแปล\n" +
                "• ลากปุ่ม 訳 ไปวางตรงไหนก็ได้\n" +
                "• กดปุ่ม 訳 ค้างไว้ → ปิดแอป"
        })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        status.text = if (Settings.canDrawOverlays(this))
            "✓ สิทธิ์แสดงทับแอปอื่น: อนุญาตแล้ว"
        else
            "✗ ยังไม่ได้อนุญาต 'แสดงทับแอปอื่น' (กดเริ่มเพื่อไปตั้งค่า)"
    }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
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
