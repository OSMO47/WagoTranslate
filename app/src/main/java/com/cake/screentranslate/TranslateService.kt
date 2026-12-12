package com.cake.screentranslate

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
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
import android.speech.tts.TextToSpeech
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
        private val GOLD = Color.argb(255, 255, 200, 80)
        private val SOFT = Color.argb(255, 190, 200, 225)
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var wm: WindowManager
    private lateinit var tr: Translators

    // ---- จับภาพ ----
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val captureThread = HandlerThread("capture").apply { start() }
    private val captureHandler = Handler(captureThread.looper)
    private var latestImage: Image? = null
    private val imageLock = Any()

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    // ---- UI ลอย ----
    private var bubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var boxesView: FrameLayout? = null
    private var cardView: View? = null
    private var menuView: View? = null
    private var selectView: View? = null
    private var subtitleView: TextView? = null
    private var busy = false

    // ---- Realtime ----
    private var region: Rect? = null
    private var realtimeJob: Job? = null
    private var lastItem: Item? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    data class Item(val box: Rect, val text: String, var th: String, val lang: String)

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

        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        )

        wm = getSystemService(WindowManager::class.java)
        tr = Translators(applicationContext)
        val proj = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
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
        toast("กำลังเตรียมตัวแปล… (ครั้งแรกต้องโหลดโมเดล)")
        scope.launch { tr.prepare { toast(it) } }
        scope.launch(Dispatchers.Default) { try { JpText.init() } catch (_: Exception) {} }
        tts = TextToSpeech(applicationContext) { ttsReady = it == TextToSpeech.SUCCESS }
        return START_NOT_STICKY
    }

    // =====================================================================
    // จับภาพหน้าจอ
    // =====================================================================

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
            val img = try { rd.acquireLatestImage() } catch (e: Exception) { null }
                ?: return@setOnImageAvailableListener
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

    /** ถ้าหมุนจอ ปรับขนาด virtual display ตาม */
    private fun resizeIfNeeded(): Boolean {
        val (w, h) = screenSize()
        val r = reader ?: return false
        if (r.width == w && r.height == h) return false
        val nr = newReader(w, h)
        virtualDisplay?.resize(w, h, resources.displayMetrics.densityDpi)
        virtualDisplay?.surface = nr.surface
        reader = nr
        region = null // พื้นที่เดิมใช้ไม่ได้แล้วหลังหมุนจอ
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
            val bmp = synchronized(imageLock) { latestImage?.let { imageToBitmap(it) } }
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

    private fun crop(bmp: Bitmap, r: Rect): Bitmap? {
        val c = Rect(r)
        if (!c.intersect(0, 0, bmp.width, bmp.height) || c.width() < 8 || c.height() < 8) return null
        return Bitmap.createBitmap(bmp, c.left, c.top, c.width(), c.height())
    }

    /** OCR แล้วคืนรายการข้อความ (ตำแหน่งเป็นพิกัดจอ) */
    private suspend fun recognize(bmp: Bitmap, offsetX: Int, offsetY: Int): List<Item> {
        val text: Text = recognizer.process(InputImage.fromBitmap(bmp, 0)).await()
        val withEnglish = Settings.english(this)
        val out = mutableListOf<Item>()
        for (block in text.textBlocks) {
            val b = block.boundingBox ?: continue
            val box = Rect(b.left + offsetX, b.top + offsetY, b.right + offsetX, b.bottom + offsetY)
            if (JAPANESE.containsMatchIn(block.text)) {
                val jp = block.lines.joinToString("") { it.text }.trim()
                out += Item(box, jp, "", "ja")
            } else if (withEnglish && ENGLISH.containsMatchIn(block.text)) {
                val en = block.lines.joinToString(" ") { it.text }.trim()
                out += Item(box, en, "", "en")
            }
        }
        return out
    }

    // =====================================================================
    // โหมดแปลครั้งเดียว (ทั้งจอ หรือ เฉพาะพื้นที่)
    // =====================================================================

    private fun translateOnce(area: Rect?) {
        if (busy) return
        if (!tr.mlkitReady) {
            toast("ตัวแปลยังไม่พร้อม รอสักครู่")
            return
        }
        busy = true
        removeBoxes()
        bubble?.visibility = View.INVISIBLE
        scope.launch {
            try {
                val resized = resizeIfNeeded()
                delay(if (resized) 600 else 250)
                val full = grabBitmap() ?: run { toast("จับภาพไม่ได้ ลองอีกครั้ง"); return@launch }
                val part = if (area != null) crop(full, area) else full
                if (part == null) { toast("พื้นที่ที่เลือกไม่ถูกต้อง"); return@launch }
                val items = recognize(part, area?.left ?: 0, area?.top ?: 0)
                if (part !== full) part.recycle()
                full.recycle()
                if (items.isEmpty()) {
                    toast("ไม่เจอข้อความที่แปลได้")
                    return@launch
                }
                for (it in items) it.th = tr.fast(it.text, it.lang)
                lastItem = items.maxByOrNull { it.text.length }
                showBoxes(items)
            } catch (e: Exception) {
                toast("เกิดข้อผิดพลาด: ${e.message}")
            } finally {
                busy = false
                if (boxesView == null) bubble?.visibility = View.VISIBLE
            }
        }
    }

    // =====================================================================
    // โหมด Realtime (เฝ้าพื้นที่ที่เลือก แปลอัตโนมัติเมื่อข้อความเปลี่ยน)
    // =====================================================================

    private fun startRealtime() {
        val area = region ?: run {
            selectRegion { startRealtime() }
            return
        }
        if (!tr.mlkitReady) {
            toast("ตัวแปลยังไม่พร้อม รอสักครู่")
            return
        }
        stopRealtime()
        removeBoxes()
        showSubtitle(area, "⚡ Realtime เริ่มแล้ว: รอข้อความ…")
        bubble?.text = "⚡"
        realtimeJob = scope.launch {
            var prevHash: LongArray? = null
            var doneHash: LongArray? = null
            var lastText = ""
            while (isActive) {
                delay(700)
                if (resizeIfNeeded()) {
                    toast("หมุนจอแล้ว เลือกพื้นที่ใหม่อีกครั้ง")
                    stopRealtime()
                    break
                }
                val full = grabBitmap() ?: continue
                val part = crop(full, area)
                full.recycle()
                if (part == null) continue
                val h = aHash(part)
                // รอให้ภาพนิ่ง 1 รอบ (ข้อความพิมพ์ทีละตัวจะได้ไม่แปลครึ่งๆ)
                val stable = prevHash != null && hamming(h, prevHash!!) <= 4
                prevHash = h
                val changed = doneHash == null || hamming(h, doneHash!!) > 6
                if (!stable || !changed) { part.recycle(); continue }
                doneHash = h
                val items = try { recognize(part, area.left, area.top) } catch (e: Exception) { emptyList() }
                part.recycle()
                if (items.isEmpty()) continue
                val lang = if (items.any { it.lang == "ja" }) "ja" else "en"
                val joined = items.filter { it.lang == lang }
                    .joinToString(if (lang == "ja") "" else " ") { it.text }
                if (joined == lastText) continue
                lastText = joined
                val item = Item(Rect(area), joined, tr.fast(joined, lang), lang)
                lastItem = item
                subtitleView?.text = item.th
                // เกลาคำแปลด้วย AI ถ้ามี (ไม่บล็อกลูป)
                launch {
                    val q = tr.quality(joined, lang)
                    if (q != null && lastText == joined) {
                        item.th = q
                        subtitleView?.text = "✨ $q"
                    }
                }
            }
        }
        toast("Realtime เปิดแล้ว · แตะ ⚡ = การ์ดเรียน · กดค้าง = เมนู")
    }

    private fun stopRealtime() {
        realtimeJob?.cancel()
        realtimeJob = null
        removeSubtitle()
        bubble?.text = "訳"
    }

    /** average hash 16x16 (256 bit) ไว้ตรวจว่าภาพเปลี่ยนไหม */
    private fun aHash(b: Bitmap): LongArray {
        val s = Bitmap.createScaledBitmap(b, 16, 16, true)
        val px = IntArray(256)
        s.getPixels(px, 0, 16, 0, 0, 16, 16)
        if (s !== b) s.recycle()
        val g = IntArray(256) { i ->
            val c = px[i]
            ((c shr 16 and 0xff) * 30 + (c shr 8 and 0xff) * 59 + (c and 0xff) * 11) / 100
        }
        val avg = g.average()
        val out = LongArray(4)
        for (i in 0 until 256) if (g[i] > avg) out[i / 64] = out[i / 64] or (1L shl (i % 64))
        return out
    }

    private fun hamming(a: LongArray, b: LongArray): Int =
        (0 until 4).sumOf { java.lang.Long.bitCount(a[it] xor b[it]) }

    // =====================================================================
    // หน้าต่างลอย: พื้นฐาน
    // =====================================================================

    private fun dp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    private fun overlayParams(
        w: Int, h: Int, touchable: Boolean = true
    ): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun fullParams() = overlayParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT
    )

    private fun safeRemove(v: View?) {
        v?.let { try { wm.removeView(it) } catch (_: Exception) {} }
    }

    private fun rounded(color: Int, radius: Float, stroke: Int? = null) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(color)
        if (stroke != null) setStroke(dp(1f), stroke)
    }

    private fun label(t: String, size: Float, color: Int) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        setPadding(0, dp(4f), 0, dp(4f))
    }

    private fun chip(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Color.WHITE)
        setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        background = rounded(Color.argb(255, 60, 70, 110), 14f)
        setOnClickListener { onClick() }
    }

    private fun gap(w: Float) = Space(this).apply { minimumWidth = dp(w) }

    // =====================================================================
    // ปุ่มลอย + เมนู
    // =====================================================================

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
        val lp = overlayParams(size, size).apply {
            x = dp(8f)
            y = dp(160f)
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var moved = false; var longFired = false
        val longPress = Runnable {
            longFired = true
            showMenu()
        }
        tv.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    moved = false; longFired = false
                    main.postDelayed(longPress, 550)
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
                    if (!moved && !longFired && e.action == MotionEvent.ACTION_UP) onBubbleTap()
                }
            }
            true
        }
        wm.addView(tv, lp)
        bubble = tv
        bubbleParams = lp
    }

    private fun onBubbleTap() {
        if (realtimeJob != null) {
            lastItem?.let { showCard(it) } ?: toast("ยังไม่มีข้อความ")
        } else {
            translateOnce(null)
        }
    }

    private fun showMenu() {
        safeRemove(menuView)
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(80, 0, 0, 0))
            setOnClickListener { safeRemove(this); menuView = null }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = rounded(Color.argb(245, 18, 20, 34), 14f, GOLD)
            isClickable = true
        }
        fun item(t: String, action: () -> Unit) {
            box.addView(label(t, 17f, Color.WHITE).apply {
                setPadding(dp(8f), dp(10f), dp(24f), dp(10f))
                setOnClickListener { safeRemove(root); menuView = null; action() }
            })
        }
        box.addView(label("ตัวแปล: ${tr.engineLabel()}", 13f, SOFT).apply { setPadding(dp(8f), 0, 0, dp(4f)) })
        item("📱 แปลทั้งจอ") { stopRealtime(); translateOnce(null) }
        item("✂️ ลากเลือกพื้นที่แปล") { stopRealtime(); selectRegion { translateOnce(region) } }
        if (realtimeJob == null) {
            item("⚡ Realtime (เลือกพื้นที่)") { selectRegion { startRealtime() } }
            if (region != null) item("⚡ Realtime พื้นที่เดิม") { startRealtime() }
        } else {
            item("⏸ หยุด Realtime") { stopRealtime() }
        }
        lastItem?.let { li -> item("📖 การ์ดเรียน (ล่าสุด)") { showCard(li) } }
        item("📚 สมุดคำศัพท์") {
            startActivity(Intent(this, VocabActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        item("⏹ ปิดตัวแปล") { stopSelf() }

        val bp = bubbleParams
        val p = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        )
        p.leftMargin = ((bp?.x ?: 0) + dp(56f)).coerceAtMost(screenSize().first - dp(240f)).coerceAtLeast(0)
        p.topMargin = ((bp?.y ?: 0) - dp(40f)).coerceAtLeast(dp(24f))
        root.addView(box, p)
        wm.addView(root, fullParams())
        menuView = root
    }

    // =====================================================================
    // ลากเลือกพื้นที่
    // =====================================================================

    @SuppressLint("ClickableViewAccessibility")
    private fun selectRegion(then: () -> Unit) {
        safeRemove(selectView)
        removeBoxes()
        bubble?.visibility = View.INVISIBLE
        val paintFill = Paint().apply { color = Color.argb(60, 255, 200, 80) }
        val paintLine = Paint().apply {
            color = GOLD; style = Paint.Style.STROKE; strokeWidth = dp(2f).toFloat()
        }
        var sx = 0f; var sy = 0f; var ex = 0f; var ey = 0f; var dragging = false
        val origin = IntArray(2)
        val v = object : View(this) {
            override fun onDraw(c: Canvas) {
                c.drawColor(Color.argb(110, 0, 0, 0))
                if (dragging) {
                    val r = RectF(minOf(sx, ex), minOf(sy, ey), maxOf(sx, ex), maxOf(sy, ey))
                    c.drawRect(r, paintFill)
                    c.drawRect(r, paintLine)
                }
            }
        }
        val hint = label("ลากกรอบรอบข้อความ (แตะเฉยๆ = ยกเลิก)", 16f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            background = rounded(Color.argb(200, 0, 0, 0), 10f)
        }
        val root = FrameLayout(this)
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(60f)
        })
        v.setOnTouchListener { view, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    view.getLocationOnScreen(origin)
                    sx = e.x; sy = e.y; ex = sx; ey = sy; dragging = true
                    hint.visibility = View.GONE
                }
                MotionEvent.ACTION_MOVE -> { ex = e.x; ey = e.y; view.invalidate() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    safeRemove(root); selectView = null
                    bubble?.visibility = View.VISIBLE
                    val r = Rect(
                        minOf(sx, ex).toInt() + origin[0], minOf(sy, ey).toInt() + origin[1],
                        maxOf(sx, ex).toInt() + origin[0], maxOf(sy, ey).toInt() + origin[1]
                    )
                    if (r.width() > dp(40f) && r.height() > dp(20f)) {
                        region = r
                        main.postDelayed({ then() }, 150)
                    } else toast("ยกเลิก")
                }
            }
            true
        }
        wm.addView(root, fullParams())
        selectView = root
    }

    // =====================================================================
    // แสดงผล: กล่องคำแปล (โหมดครั้งเดียว)
    // =====================================================================

    private fun showBoxes(items: List<Item>) {
        removeBoxes()
        bubble?.visibility = View.INVISIBLE
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(50, 0, 0, 0))
            setOnClickListener { removeBoxes() }
        }
        wm.addView(root, fullParams())
        boxesView = root
        root.post {
            val loc = IntArray(2)
            root.getLocationOnScreen(loc)
            val views = mutableListOf<TextView>()
            for (item in items) {
                val tv = TextView(this).apply {
                    text = item.th
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    setPadding(dp(6f), dp(3f), dp(6f), dp(3f))
                    background = rounded(Color.argb(235, 20, 24, 40), 6f, GOLD)
                    setOnClickListener { showCard(item) }
                }
                val w = maxOf(item.box.width() + dp(12f), dp(90f))
                val p = FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT)
                p.leftMargin = (item.box.left - loc[0] - dp(6f)).coerceAtLeast(0)
                p.topMargin = (item.box.top - loc[1] - dp(3f)).coerceAtLeast(0)
                root.addView(tv, p)
                views += tv
            }
            root.addView(label("แตะกล่อง = การ์ดเรียน · แตะที่ว่าง = ปิด", 12f, Color.WHITE).apply {
                setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
                background = rounded(Color.argb(170, 0, 0, 0), 8f)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(24f)
            })
            // เกลาคำแปลด้วย AI ทีละกล่อง (ถ้ามี Nano/API)
            if (tr.llm() != null) {
                scope.launch {
                    for ((i, item) in items.withIndex()) {
                        if (boxesView !== root) break
                        val q = tr.quality(item.text, item.lang) ?: continue
                        item.th = q
                        views[i].text = "✨ $q"
                    }
                }
            }
        }
    }

    private fun removeBoxes() {
        safeRemove(boxesView)
        boxesView = null
        if (selectView == null && cardView == null) bubble?.visibility = View.VISIBLE
    }

    // =====================================================================
    // แถบซับไตเติล (Realtime) ไม่รับการแตะ เล่นต่อได้
    // =====================================================================

    private fun showSubtitle(area: Rect, initial: String) {
        removeSubtitle()
        val (sw, sh) = screenSize()
        val w = maxOf(area.width(), dp(220f)).coerceAtMost(sw)
        val tv = TextView(this).apply {
            text = initial
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            background = rounded(Color.argb(225, 15, 18, 30), 10f, GOLD)
        }
        val lp = overlayParams(w, WindowManager.LayoutParams.WRAP_CONTENT, touchable = false)
        lp.x = area.left.coerceIn(0, maxOf(0, sw - w))
        // วางใต้พื้นที่ ถ้าไม่พอวางด้านบน (ห้ามทับพื้นที่ที่เฝ้า ไม่งั้น OCR จะอ่านคำแปลตัวเอง)
        lp.y = if (area.bottom + dp(90f) < sh) area.bottom + dp(6f)
        else (area.top - dp(90f)).coerceAtLeast(0)
        wm.addView(tv, lp)
        subtitleView = tv
    }

    private fun removeSubtitle() {
        safeRemove(subtitleView)
        subtitleView = null
    }

    // =====================================================================
    // การ์ดเรียน
    // =====================================================================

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

    private fun closeCard() {
        safeRemove(cardView)
        cardView = null
        if (boxesView == null && selectView == null) bubble?.visibility = View.VISIBLE
    }

    private fun showCard(item: Item) {
        closeCard()
        bubble?.visibility = View.INVISIBLE
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(90, 0, 0, 0))
            setOnClickListener { closeCard() }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(14f))
        }
        val scroll = ScrollView(this).apply {
            background = rounded(Color.argb(248, 18, 20, 34), 14f, GOLD)
            isClickable = true
            addView(content)
        }

        var readingText = ""
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(chip("🔊 ฟัง") { speak(item.text, item.lang) })
            addView(gap(8f))
            addView(chip("⭐ บันทึก") {
                saveEntry(VocabStore.Entry(item.text, readingText, item.th, item.lang, "sentence"))
            })
            addView(gap(8f))
            addView(chip("✕") { closeCard() })
        }
        content.addView(buttons)
        content.addView(label(item.text, 19f, Color.WHITE))
        val readingView = label("กำลังวิเคราะห์คำอ่าน…", 15f, GOLD)
        if (item.lang == "ja") content.addView(readingView)
        val thView = label("🇹🇭 ${item.th}", 16f, Color.WHITE)
        content.addView(thView)
        val aiView = label("", 16f, Color.rgb(170, 240, 190))
        content.addView(aiView)
        val enView = label("", 14f, SOFT)
        if (item.lang == "ja") content.addView(enView)

        val explainView = label("", 15f, Color.WHITE)
        content.addView(chip("📝 อธิบายไวยากรณ์ (${tr.engineLabel()})") {
            explainView.text = "กำลังอธิบาย…"
            scope.launch { explainView.text = tr.explain(item.text, item.lang) }
        }.apply { (layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(6f) })
        content.addView(explainView)

        val wordsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(wordsBox)

        val (_, sh) = screenSize()
        val p = FrameLayout.LayoutParams(-1, (sh * 0.55f).toInt(), Gravity.BOTTOM)
        root.addView(scroll, p)
        wm.addView(root, fullParams())
        cardView = root

        // คำแปล AI
        scope.launch {
            if (tr.llm() != null) {
                aiView.text = "✨ กำลังแปลด้วย ${tr.engineLabel()}…"
                val q = tr.quality(item.text, item.lang)
                aiView.text = if (q != null) "✨ $q" else ""
                if (q != null) item.th = q
            }
        }
        if (item.lang != "ja") return
        scope.launch {
            try {
                val (furi, words) = withContext(Dispatchers.Default) {
                    JpText.furigana(item.text) to JpText.contentWords(item.text)
                }
                readingText = furi
                readingView.text = furi
                enView.text = "🇬🇧 " + tr.japaneseToEnglish(item.text)
                if (words.isNotEmpty()) wordsBox.addView(label("คำศัพท์ในประโยค", 14f, SOFT))
                for (w in words) {
                    val meaning = tr.fast(w.base, "ja")
                    val row = LinearLayout(this@TranslateService).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(3f), 0, dp(3f))
                    }
                    val readPart = if (w.reading != w.base) "【${w.reading}】" else ""
                    row.addView(
                        label("${w.base} $readPart · ${w.pos}\n= $meaning", 15f, Color.WHITE),
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    )
                    row.addView(chip("🔊") { speak(w.base, "ja") })
                    row.addView(gap(6f))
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

    // =====================================================================
    // อื่นๆ
    // =====================================================================

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "แปลหน้าจอ", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, TranslateService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("แปลหน้าจอกำลังทำงาน")
            .setContentText("แตะ 訳 = แปล · กดค้าง = เมนู")
            .setOngoing(true)
            .addAction(0, "หยุด", stop)
            .build()
    }

    private fun toast(msg: String) {
        main.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show() }
    }

    override fun onDestroy() {
        scope.cancel()
        realtimeJob = null
        for (v in listOf(boxesView, cardView, menuView, selectView, subtitleView, bubble)) safeRemove(v)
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
        if (::tr.isInitialized) tr.close()
        tts?.shutdown()
        super.onDestroy()
    }
}
