package com.cake.screentranslate

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.speech.tts.TextToSpeech
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs

class TranslateService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val ACTION_STOP = "com.cake.screentranslate.STOP"
        private const val CHANNEL_ID = "screen_translate"
        private const val NOTIF_ID = 1
        private val ENGLISH = Regex("[A-Za-z]{2,}")
        private val JAPANESE = Regex("[\\u3040-\\u30ff\\u3400-\\u4dbf\\u4e00-\\u9fff\\uff66-\\uff9f]")
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var wm: WindowManager

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val captureThread = HandlerThread("capture").apply { start() }
    private val captureHandler = Handler(captureThread.looper)

    // เก็บเฟรมล่าสุดไว้เสมอ (หน้าจอนิ่งจะไม่มีเฟรมใหม่ส่งมา)
    private var latestImage: Image? = null
    private val imageLock = Any()

    private var bubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var resultView: FrameLayout? = null
    private var busy = false

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private fun makeTranslator(from: String, to: String): Translator = Translation.getClient(
        TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build()
    )
    private val jaTh by lazy { makeTranslator(TranslateLanguage.JAPANESE, TranslateLanguage.THAI) }
    private val enTh by lazy { makeTranslator(TranslateLanguage.ENGLISH, TranslateLanguage.THAI) }
    private val jaEn by lazy { makeTranslator(TranslateLanguage.JAPANESE, TranslateLanguage.ENGLISH) }
    private var modelReady = false

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (projection != null) return START_NOT_STICKY

        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        // ต้องขึ้น foreground ก่อนขอ MediaProjection (Android 10+ / 14+)
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        )

        wm = getSystemService(WindowManager::class.java)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val proj = mpm.getMediaProjection(code, data)
        if (proj == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                main.post { stopSelf() }
            }
        }, main)
        projection = proj

        setupCapture()
        showBubble()
        prepareModel()
        return START_NOT_STICKY
    }

    // ---------- จับภาพหน้าจอ ----------

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
    }

    @SuppressLint("WrongConstant")
    private fun newReader(w: Int, h: Int): ImageReader {
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        r.setOnImageAvailableListener({ rd ->
            val img = try { rd.acquireLatestImage() } catch (e: Exception) { null } ?: return@setOnImageAvailableListener
            synchronized(imageLock) {
                latestImage?.close()
                latestImage = img
            }
        }, captureHandler)
        return r
    }

    private fun setupCapture() {
        val (w, h) = screenSize()
        val r = newReader(w, h)
        reader = r
        virtualDisplay = projection?.createVirtualDisplay(
            "screen-translate", w, h, resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, captureHandler
        )
    }

    /** ถ้าหมุนจอ (เกมแนวนอน) ให้ปรับขนาด virtual display ตาม คืนค่า true ถ้ามีการปรับ */
    private fun resizeIfNeeded(): Boolean {
        val (w, h) = screenSize()
        val r = reader ?: return false
        if (r.width == w && r.height == h) return false
        val nr = newReader(w, h)
        virtualDisplay?.resize(w, h, resources.displayMetrics.densityDpi)
        virtualDisplay?.surface = nr.surface
        reader = nr
        captureHandler.post {
            synchronized(imageLock) {
                latestImage?.close()
                latestImage = null
            }
            r.close()
        }
        return true
    }

    private suspend fun grabBitmap(): Bitmap? = suspendCancellableCoroutine { cont ->
        captureHandler.post {
            val bmp = synchronized(imageLock) {
                latestImage?.let { imageToBitmap(it) }
            }
            cont.resume(bmp)
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? = try {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * image.width
        val padded = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888
        )
        plane.buffer.rewind()
        padded.copyPixelsFromBuffer(plane.buffer)
        if (rowPadding == 0) padded
        else Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also { padded.recycle() }
    } catch (e: Exception) {
        null
    }

    // ---------- โมเดลแปล ----------

    private fun prepareModel() {
        toast("กำลังเตรียมโมเดลแปล ญี่ปุ่น/อังกฤษ→ไทย (ครั้งแรกโหลดราว 90MB)")
        val cond = DownloadConditions.Builder().build()
        scope.launch {
            try {
                jaTh.downloadModelIfNeeded(cond).await()
                enTh.downloadModelIfNeeded(cond).await()
                jaEn.downloadModelIfNeeded(cond).await()
                modelReady = true
                toast("พร้อมแปลแล้ว ✓")
            } catch (e: Exception) {
                toast("โหลดโมเดลไม่สำเร็จ: ต่อเน็ตแล้วเปิดแอปใหม่")
            }
        }
        // โหลดพจนานุกรมตัดคำล่วงหน้า
        scope.launch(Dispatchers.Default) { try { JpText.init() } catch (_: Exception) {} }
        tts = TextToSpeech(applicationContext) { status -> ttsReady = status == TextToSpeech.SUCCESS }
    }

    private fun englishEnabled() =
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).getBoolean(MainActivity.KEY_ENGLISH, true)

    // ---------- ขั้นตอนแปล ----------

    private fun runTranslate() {
        if (busy) return
        if (!modelReady) {
            toast("โมเดลแปลยังโหลดไม่เสร็จ รอสักครู่")
            return
        }
        busy = true
        bubble?.visibility = View.INVISIBLE
        val withEnglish = englishEnabled()
        scope.launch {
            try {
                val resized = resizeIfNeeded()
                delay(if (resized) 600 else 250) // รอให้เฟรมใหม่ (ไม่มีปุ่ม) มาถึง
                val bmp = grabBitmap()
                if (bmp == null) {
                    toast("จับภาพไม่ได้ ลองอีกครั้ง")
                    return@launch
                }
                val text = recognizer.process(InputImage.fromBitmap(bmp, 0)).await()
                val items = mutableListOf<Item>()
                for (block in text.textBlocks) {
                    val box = block.boundingBox ?: continue
                    val item = if (JAPANESE.containsMatchIn(block.text)) {
                        val jp = block.lines.joinToString("") { it.text }.trim()
                        Item(box, jp, translate(jaTh, jp), "ja")
                    } else if (withEnglish && ENGLISH.containsMatchIn(block.text)) {
                        val en = block.lines.joinToString(" ") { it.text }.trim()
                        Item(box, en, translate(enTh, en), "en")
                    } else null
                    if (item != null) items += item
                }
                bmp.recycle()
                if (items.isEmpty()) toast("ไม่เจอข้อความที่แปลได้บนจอ")
                else showResults(items)
            } catch (e: Exception) {
                toast("เกิดข้อผิดพลาด: ${e.message}")
            } finally {
                busy = false
                if (resultView == null) bubble?.visibility = View.VISIBLE
            }
        }
    }

    private suspend fun translate(t: Translator, text: String): String =
        try { t.translate(text).await() } catch (e: Exception) { "(แปลไม่ได้)" }

    private data class Item(val box: Rect, val text: String, val th: String, val lang: String)

    // ---------- หน้าต่างลอย ----------

    private fun overlayType() = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    private fun dp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        val size = dp(52f)
        val tv = TextView(this).apply {
            text = "訳"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(210, 220, 50, 60))
                setStroke(dp(2f), Color.WHITE)
            }
        }
        val lp = WindowManager.LayoutParams(
            size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(8f)
            y = dp(160f)
        }

        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var moved = false; var longFired = false
        val longPress = Runnable {
            longFired = true
            toast("ปิดตัวแปลหน้าจอแล้ว")
            stopSelf()
        }
        tv.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    moved = false; longFired = false
                    main.postDelayed(longPress, 900)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!moved && (abs(dx) > dp(8f) || abs(dy) > dp(8f))) {
                        moved = true
                        main.removeCallbacks(longPress)
                    }
                    if (moved) {
                        lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                        try { wm.updateViewLayout(tv, lp) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPress)
                    if (!moved && !longFired && e.action == MotionEvent.ACTION_UP) runTranslate()
                }
            }
            true
        }
        wm.addView(tv, lp)
        bubble = tv
        bubbleParams = lp
    }

    private fun showResults(items: List<Item>) {
        removeResults()
        bubble?.visibility = View.INVISIBLE
        detailView = null
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(60, 0, 0, 0))
            setOnClickListener { removeResults() }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        wm.addView(root, lp)
        resultView = root

        // วางกล่องหลังรู้ตำแหน่งจริงของ overlay บนจอ (เผื่อแถบสถานะ/รอยบาก)
        root.post {
            val loc = IntArray(2)
            root.getLocationOnScreen(loc)
            val minW = dp(90f)
            for (item in items) {
                val box = item.box
                val tv = TextView(this).apply {
                    text = item.th
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    setPadding(dp(6f), dp(3f), dp(6f), dp(3f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(6f).toFloat()
                        setColor(Color.argb(235, 20, 24, 40))
                        setStroke(dp(1f), Color.argb(255, 255, 200, 80))
                    }
                    setOnClickListener { showDetail(item, root) }
                }
                val w = maxOf(box.width() + dp(12f), minW)
                val p = FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT)
                p.leftMargin = (box.left - loc[0] - dp(6f)).coerceAtLeast(0)
                p.topMargin = (box.top - loc[1] - dp(3f)).coerceAtLeast(0)
                root.addView(tv, p)
            }
        }
    }

    // ---------- การ์ดเรียน (แตะกล่องคำแปล) ----------

    private var detailView: View? = null

    private fun chip(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        setTextColor(Color.WHITE)
        setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        background = GradientDrawable().apply {
            cornerRadius = dp(14f).toFloat()
            setColor(Color.argb(255, 60, 70, 110))
        }
        setOnClickListener { onClick() }
    }

    private fun label(t: String, size: Float, color: Int) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        setPadding(0, dp(4f), 0, dp(4f))
        setTextIsSelectable(false)
    }

    private fun speak(text: String, lang: String) {
        val t = tts
        if (t == null || !ttsReady) { toast("ระบบเสียงยังไม่พร้อม"); return }
        val r = t.setLanguage(if (lang == "ja") Locale.JAPANESE else Locale.US)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            toast("ยังไม่มีเสียงภาษานี้: ติดตั้งใน ตั้งค่า > การแปลงข้อความเป็นเสียง")
            return
        }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "say")
    }

    private fun saveEntry(e: VocabStore.Entry) {
        toast(if (VocabStore.add(applicationContext, e)) "บันทึกลงสมุดคำศัพท์แล้ว ⭐" else "มีในสมุดแล้ว")
    }

    private fun showDetail(item: Item, root: FrameLayout) {
        detailView?.let { root.removeView(it) }
        val gold = Color.argb(255, 255, 200, 80)
        val soft = Color.argb(255, 190, 200, 225)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(14f))
        }
        val scroll = ScrollView(this).apply {
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(
                    dp(14f).toFloat(), dp(14f).toFloat(), dp(14f).toFloat(), dp(14f).toFloat(), 0f, 0f, 0f, 0f
                )
                setColor(Color.argb(245, 18, 20, 34))
                setStroke(dp(1f), gold)
            }
            isClickable = true // กันไม่ให้แตะทะลุไปปิด overlay
            addView(content)
        }

        var readingText = ""
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(chip("🔊 ฟัง") { speak(item.text, item.lang) })
            addView(Space(this@TranslateService).apply { minimumWidth = dp(8f) })
            addView(chip("⭐ บันทึก") {
                saveEntry(VocabStore.Entry(item.text, readingText, item.th, item.lang, "sentence"))
            })
            addView(Space(this@TranslateService).apply { minimumWidth = dp(8f) })
            addView(chip("✕") { root.removeView(scroll); detailView = null })
        }
        content.addView(buttons)
        content.addView(label(item.text, 19f, Color.WHITE))
        val readingView = label(if (item.lang == "ja") "กำลังวิเคราะห์คำอ่าน…" else "", 15f, gold)
        if (item.lang == "ja") content.addView(readingView)
        content.addView(label("🇹🇭 ${item.th}", 16f, Color.WHITE))
        val enView = label("", 14f, soft)
        if (item.lang == "ja") content.addView(enView)
        val wordsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(wordsBox)

        val h = (root.height * 0.5f).toInt().coerceAtLeast(dp(220f))
        val p = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, h, Gravity.BOTTOM)
        root.addView(scroll, p)
        detailView = scroll

        if (item.lang != "ja") return
        scope.launch {
            try {
                val (furi, words) = withContext(Dispatchers.Default) {
                    JpText.furigana(item.text) to JpText.contentWords(item.text)
                }
                readingText = furi
                readingView.text = furi
                enView.text = "🇬🇧 " + translate(jaEn, item.text)
                if (words.isNotEmpty()) {
                    wordsBox.addView(label("คำศัพท์ในประโยค", 14f, soft))
                }
                for (w in words) {
                    val meaning = translate(jaTh, w.base)
                    val row = LinearLayout(this@TranslateService).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(3f), 0, dp(3f))
                    }
                    val readPart = if (w.reading != w.base) "【${w.reading}】" else ""
                    row.addView(label("${w.base} $readPart · ${w.pos}\n= $meaning", 15f, Color.WHITE),
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    row.addView(chip("🔊") { speak(w.base, "ja") })
                    row.addView(Space(this@TranslateService).apply { minimumWidth = dp(6f) })
                    row.addView(chip("⭐") {
                        saveEntry(VocabStore.Entry(w.base, w.reading, meaning, "ja", "word"))
                    })
                    wordsBox.addView(row)
                }
            } catch (e: Exception) {
                readingView.text = "(วิเคราะห์คำไม่ได้)"
            }
        }
    }

    private fun removeResults() {
        resultView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        resultView = null
        bubble?.visibility = View.VISIBLE
    }

    // ---------- อื่นๆ ----------

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "แปลหน้าจอ", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val stop = PendingIntent.getService(
            this, 0, Intent(this, TranslateService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("แปลหน้าจอ JP→TH กำลังทำงาน")
            .setContentText("กดปุ่ม 訳 เพื่อแปล")
            .setOngoing(true)
            .addAction(0, "หยุด", stop)
            .build()
    }

    private fun toast(msg: String) {
        main.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show() }
    }

    override fun onDestroy() {
        scope.cancel()
        removeResults()
        bubble?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        bubble = null
        virtualDisplay?.release()
        projection?.stop()
        projection = null
        captureHandler.post {
            synchronized(imageLock) {
                latestImage?.close()
                latestImage = null
            }
            reader?.close()
            captureThread.quitSafely()
        }
        try { recognizer.close() } catch (_: Exception) {}
        for (t in listOf(jaTh, enTh, jaEn)) try { t.close() } catch (_: Exception) {}
        tts?.shutdown()
        super.onDestroy()
    }
}
