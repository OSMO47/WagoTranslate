package com.cake.screentranslate

import android.animation.ValueAnimator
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
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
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
import com.cake.screentranslate.ui.CardActions
import com.cake.screentranslate.ui.CardState
import com.cake.screentranslate.ui.MenuActions
import com.cake.screentranslate.ui.OverlayOwner
import com.cake.screentranslate.ui.QuickMenu
import com.cake.screentranslate.ui.StudyCard
import com.cake.screentranslate.ui.WordUi
import com.cake.screentranslate.ui.overlayCompose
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

        /** หน้าหลักใช้เช็กว่าตัวแปลทำงานอยู่ไหม */
        @Volatile
        var running = false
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
    private var bubble: BubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var boxesView: FrameLayout? = null
    private var cardView: View? = null
    private var menuView: View? = null
    private var selectView: View? = null
    private var subtitleView: View? = null
    private var subtitleText: TextView? = null
    private var subtitleTag: TextView? = null
    private var watchView: View? = null
    private val owner = OverlayOwner()
    private var aiCount: TextView? = null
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

        running = true
        setupCapture()
        showBubble()
        toast("กำลังเตรียมตัวแปล… (ครั้งแรกต้องโหลดโมเดล)")
        scope.launch {
            tr.prepare { toast(it) }
            Stats.setActiveEngine(applicationContext, tr.engineLabel())
        }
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
                bubble?.visibility = View.VISIBLE
                bubble?.mode = BubbleView.Mode.BUSY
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
                Stats.addTranslated(applicationContext, items.size)
                lastItem?.let { Stats.setLast(applicationContext, it.text, it.th) }
                showBoxes(items)
            } catch (e: Exception) {
                toast("เกิดข้อผิดพลาด: ${e.message}")
            } finally {
                busy = false
                bubble?.mode = BubbleView.Mode.NORMAL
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
        showWatchFrame(area)
        showSubtitle(area, "Realtime เริ่มแล้ว · รอข้อความ…")
        bubble?.mode = BubbleView.Mode.REALTIME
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
                Stats.addTranslated(applicationContext, 1)
                Stats.setLast(applicationContext, joined, item.th)
                setSubtitle(item.th, false)
                // เกลาคำแปลด้วย AI ถ้ามี (ไม่บล็อกลูป)
                launch {
                    val q = tr.quality(joined, lang)
                    if (q != null && lastText == joined) {
                        item.th = q
                        Stats.setLast(applicationContext, joined, q)
                        setSubtitle(q, true)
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
        safeRemove(watchView)
        watchView = null
        bubble?.mode = BubbleView.Mode.NORMAL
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
    // หน้าต่างลอย: พื้นฐาน (สีตามดีไซน์)
    // =====================================================================

    private val C_TEXT = Color.parseColor("#F2EDE4")
    private val C_TEXT2 = Color.parseColor("#DCD5C8")
    private val C_PANEL = Color.argb(240, 20, 18, 16)
    private val C_MUTED_LINE = Color.parseColor("#8A7656")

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

    private fun fullParams(touchable: Boolean = true) = overlayParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, touchable
    )

    private fun safeRemove(v: View?) {
        v?.let { try { wm.removeView(it) } catch (_: Exception) {} }
    }

    private fun rounded(color: Int, radius: Float, stroke: Int? = null, strokeW: Float = 1f) =
        GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(color)
            if (stroke != null) setStroke(dp(strokeW), stroke)
        }

    private fun pill(t: String, fg: Int = C_TEXT, bg: Int = Color.argb(209, 18, 17, 16)) = TextView(this).apply {
        text = t
        textSize = 13f
        setTextColor(fg)
        setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
        background = rounded(bg, 999f)
    }

    // =====================================================================
    // B1 · ปุ่มลอย 訳
    // =====================================================================

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        val size = dp(64f)
        val v = BubbleView(this)
        val (sw, _) = screenSize()
        val lp = overlayParams(size, size).apply {
            x = sw - size
            y = dp(180f)
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var moved = false; var longFired = false
        val longPress = Runnable {
            longFired = true
            showMenu()
        }
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    moved = false; longFired = false
                    main.postDelayed(longPress, 500)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!moved && (abs(dx) > dp(8f) || abs(dy) > dp(8f))) {
                        moved = true
                        main.removeCallbacks(longPress)
                    }
                    if (moved) {
                        lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPress)
                    if (moved) snapToEdge(v, lp)
                    else if (!longFired && e.action == MotionEvent.ACTION_UP) onBubbleTap()
                }
            }
            true
        }
        wm.addView(v, lp)
        bubble = v
        bubbleParams = lp
    }

    /** ปล่อยแล้วดูดชิดขอบจอ */
    private fun snapToEdge(v: View, lp: WindowManager.LayoutParams) {
        val (sw, sh) = screenSize()
        val target = if (lp.x + lp.width / 2 < sw / 2) 0 else sw - lp.width
        lp.y = lp.y.coerceIn(0, maxOf(0, sh - lp.height))
        ValueAnimator.ofInt(lp.x, target).apply {
            duration = 180
            addUpdateListener {
                lp.x = it.animatedValue as Int
                try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
            }
            start()
        }
    }

    private fun onBubbleTap() {
        if (realtimeJob != null) {
            lastItem?.let { showCard(it) } ?: toast("ยังไม่มีข้อความ")
        } else {
            translateOnce(null)
        }
    }

    // =====================================================================
    // B2 · เมนู
    // =====================================================================

    private fun showMenu() {
        safeRemove(menuView)
        val bp = bubbleParams
        val close = { safeRemove(menuView); menuView = null }
        val actions = MenuActions(
            full = { close(); stopRealtime(); translateOnce(null) },
            region = { close(); stopRealtime(); selectRegion { translateOnce(region) } },
            realtimeNew = { close(); stopRealtime(); selectRegion { startRealtime() } },
            realtimeSame = { close(); startRealtime() },
            stopRealtime = { close(); stopRealtime() },
            lastCard = { close(); lastItem?.let { showCard(it) } },
            vocab = {
                close()
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_SCREEN, "vocab")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            },
            quit = { close(); stopSelf() },
            dismiss = { close() }
        )
        val v = overlayCompose(this, owner) {
            QuickMenu(
                anchorX = bp?.x ?: 0, anchorY = bp?.y ?: 0,
                engine = engineText(), aiReady = tr.llm() != null,
                realtimeOn = realtimeJob != null, hasRegion = region != null,
                hasLast = lastItem != null, a = actions
            )
        }
        wm.addView(v, fullParams())
        menuView = v
    }

    private fun engineText(): String {
        val sel = when (Settings.engine(this)) {
            "nano" -> "Gemini Nano"; "gemini" -> "Gemini API"; "mlkit" -> "ML Kit"; else -> "อัตโนมัติ"
        }
        val act = tr.engineLabel()
        return if (sel == act) sel else "$sel · $act"
    }

    // =====================================================================
    // B3 · ลากเลือกพื้นที่
    // =====================================================================

    @SuppressLint("ClickableViewAccessibility")
    private fun selectRegion(then: () -> Unit) {
        safeRemove(selectView)
        removeBoxes()
        bubble?.visibility = View.INVISIBLE
        val gold = GOLD
        val dim = Paint().apply { color = Color.argb(158, 8, 8, 10) }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = gold; style = Paint.Style.STROKE; strokeWidth = dp(2f).toFloat()
        }
        val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold }
        val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold }
        val labelTx = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1A1408"); textSize = dp(12f).toFloat(); isFakeBoldText = true
        }
        var sx = 0f; var sy = 0f; var ex = 0f; var ey = 0f; var dragging = false
        val origin = IntArray(2)
        val v = object : View(this) {
            override fun onDraw(c: Canvas) {
                if (!dragging) {
                    c.drawColor(dim.color)
                    return
                }
                val r = RectF(minOf(sx, ex), minOf(sy, ey), maxOf(sx, ex), maxOf(sy, ey))
                val p = Path().apply {
                    fillType = Path.FillType.EVEN_ODD
                    addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                    addRoundRect(r, dp(6f).toFloat(), dp(6f).toFloat(), Path.Direction.CW)
                }
                c.drawPath(p, dim)
                c.drawRoundRect(r, dp(6f).toFloat(), dp(6f).toFloat(), line)
                val h = dp(6f).toFloat()
                for ((hx, hy) in listOf(r.left to r.top, r.right to r.top, r.left to r.bottom, r.right to r.bottom)) {
                    c.drawRoundRect(hx - h, hy - h, hx + h, hy + h, dp(3f).toFloat(), dp(3f).toFloat(), handle)
                }
                val txt = "${r.width().toInt()} × ${r.height().toInt()}"
                val tw = labelTx.measureText(txt)
                val ly = (r.top - dp(26f)).coerceAtLeast(0f)
                c.drawRoundRect(r.left, ly, r.left + tw + dp(16f), ly + dp(20f), dp(6f).toFloat(), dp(6f).toFloat(), labelBg)
                c.drawText(txt, r.left + dp(8f), ly + dp(14.5f), labelTx)
            }
        }
        val hint = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(TextView(this@TranslateService).apply {
                text = "⌗  ลากกรอบรอบข้อความ"
                textSize = 16f
                setTextColor(C_TEXT)
                paint.isFakeBoldText = true
                setPadding(dp(20f), dp(10f), dp(20f), dp(10f))
                background = rounded(Color.argb(242, 22, 20, 18), 999f, gold)
            })
            addView(TextView(this@TranslateService).apply {
                text = "แตะเฉยๆ เพื่อยกเลิก"
                textSize = 13f
                setTextColor(C_TEXT2)
                setPadding(0, dp(6f), 0, 0)
            })
        }
        val root = FrameLayout(this)
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(36f)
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
    // B4 · กล่องคำแปล
    // =====================================================================

    private fun styleBox(tv: TextView, refined: Boolean) {
        tv.background = rounded(C_PANEL, 8f, if (refined) GOLD else C_MUTED_LINE, 1.5f)
        tv.setTextColor(if (refined) C_TEXT else Color.parseColor("#E8E1D4"))
    }

    private fun showBoxes(items: List<Item>) {
        removeBoxes()
        bubble?.visibility = View.INVISIBLE
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(40, 0, 0, 0))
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
                    textSize = 15f
                    paint.isFakeBoldText = true
                    setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
                    setOnClickListener { showCard(item) }
                }
                styleBox(tv, false)
                val w = maxOf(item.box.width() + dp(12f), dp(90f))
                val p = FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT)
                p.leftMargin = (item.box.left - loc[0] - dp(6f)).coerceAtLeast(0)
                p.topMargin = (item.box.top - loc[1] - dp(3f)).coerceAtLeast(0)
                root.addView(tv, p)
                views += tv
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(16f), dp(14f), dp(16f), 0)
            }
            val useAi = tr.llm() != null
            if (useAi) {
                aiCount = pill("✦ AI กำลังเกลา 0 / ${items.size}").also {
                    top.addView(it)
                    top.addView(Space(this).apply { minimumWidth = dp(8f) })
                }
            }
            top.addView(pill("แตะกล่อง = การ์ดเรียน · แตะที่ว่าง = ปิด", C_TEXT2))
            root.addView(top, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))

            if (useAi) {
                scope.launch {
                    var done = 0
                    for ((i, item) in items.withIndex()) {
                        if (boxesView !== root) break
                        val q = tr.quality(item.text, item.lang)
                        done++
                        if (q != null) {
                            item.th = q
                            views[i].text = "✦ $q"
                            styleBox(views[i], true)
                        }
                        aiCount?.text = "✦ AI เกลาแล้ว $done / ${items.size}"
                    }
                }
            }
        }
    }

    private fun removeBoxes() {
        safeRemove(boxesView)
        boxesView = null
        aiCount = null
        if (selectView == null && cardView == null) bubble?.visibility = View.VISIBLE
    }

    // =====================================================================
    // B5 · Realtime: กรอบเฝ้า + แถบซับไตเติล (ไม่รับการแตะ)
    // =====================================================================

    private fun showWatchFrame(area: Rect) {
        safeRemove(watchView)
        val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 228, 169, 60); style = Paint.Style.STROKE
            strokeWidth = dp(1.5f).toFloat()
            pathEffect = DashPathEffect(floatArrayOf(dp(6f).toFloat(), dp(4f).toFloat()), 0f)
        }
        val tagBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GOLD }
        val tagTx = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1A1408"); textSize = dp(11f).toFloat(); isFakeBoldText = true
        }
        val loc = IntArray(2)
        val v = object : View(this) {
            override fun onDraw(c: Canvas) {
                getLocationOnScreen(loc)
                val m = dp(6f).toFloat() // วาดนอกกรอบ ไม่ให้ OCR อ่านเส้น
                val r = RectF(
                    area.left - loc[0] - m, area.top - loc[1] - m,
                    area.right - loc[0] + m, area.bottom - loc[1] + m
                )
                c.drawRoundRect(r, dp(8f).toFloat(), dp(8f).toFloat(), dash)
                val t = "● กำลังเฝ้า"
                val tw = tagTx.measureText(t)
                val ty = (r.top - dp(20f)).coerceAtLeast(0f)
                c.drawRoundRect(r.right - tw - dp(12f), ty, r.right, ty + dp(17f), dp(4f).toFloat(), dp(4f).toFloat(), tagBg)
                c.drawText(t, r.right - tw - dp(6f), ty + dp(12.5f), tagTx)
            }
        }
        wm.addView(v, fullParams(touchable = false))
        watchView = v
    }

    private fun showSubtitle(area: Rect, initial: String) {
        removeSubtitle()
        val (sw, sh) = screenSize()
        val w = maxOf(area.width(), dp(260f)).coerceAtMost(sw - dp(16f))
        val text = TextView(this).apply {
            this.text = initial
            textSize = 18f
            setTextColor(C_TEXT)
            maxLines = 3
        }
        val tag = TextView(this).apply {
            this.text = "✦ AI"
            textSize = 12f
            setTextColor(GOLD)
            paint.isFakeBoldText = true
            visibility = View.GONE
            setPadding(dp(10f), 0, 0, 0)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
            background = rounded(Color.argb(214, 14, 13, 12), 12f)
            addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            addView(tag)
        }
        val lp = overlayParams(w, WindowManager.LayoutParams.WRAP_CONTENT, touchable = false)
        lp.x = area.left.coerceIn(0, maxOf(0, sw - w))
        // วางเหนือกรอบถ้ามีที่ ไม่งั้นวางใต้ (ห้ามทับพื้นที่ที่เฝ้า)
        lp.y = if (area.top - dp(100f) > 0) area.top - dp(96f)
        else (area.bottom + dp(14f)).coerceAtMost(sh - dp(80f))
        wm.addView(box, lp)
        subtitleView = box
        subtitleText = text
        subtitleTag = tag
    }

    private fun setSubtitle(t: String, ai: Boolean) {
        subtitleText?.text = t
        subtitleTag?.visibility = if (ai) View.VISIBLE else View.GONE
    }

    private fun removeSubtitle() {
        safeRemove(subtitleView)
        subtitleView = null
        subtitleText = null
        subtitleTag = null
    }

    // =====================================================================
    // B6 · การ์ดเรียน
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

    private fun saveEntry(e: VocabStore.Entry): Boolean {
        val ok = VocabStore.add(applicationContext, e)
        toast(if (ok) "บันทึกลงสมุดคำศัพท์แล้ว" else "มีในสมุดแล้ว")
        return true
    }

    private fun closeCard() {
        safeRemove(cardView)
        cardView = null
        if (boxesView == null && selectView == null) bubble?.visibility = View.VISIBLE
    }

    private fun showCard(item: Item) {
        closeCard()
        bubble?.visibility = View.INVISIBLE
        val st = CardState(item.text, item.lang, item.th)
        val actions = CardActions(
            speak = { t, l -> speak(t, l) },
            saveSentence = {
                st.saved = saveEntry(VocabStore.Entry(item.text, st.reading, st.ai ?: st.th, item.lang, "sentence"))
            },
            saveWord = { i ->
                val w = st.words[i]
                if (saveEntry(VocabStore.Entry(w.base, w.reading, w.meaning, "ja", "word"))) {
                    st.words[i] = w.copy(saved = true)
                }
            },
            explain = {
                if (tr.llm() == null) toast("ต้องใช้ Gemini Nano หรือใส่ Gemini API key ในหน้าตั้งค่า")
                else {
                    st.explain = "กำลังอธิบาย…"
                    scope.launch { st.explain = tr.explain(item.text, item.lang) }
                }
            },
            close = { closeCard() }
        )
        val v = overlayCompose(this, owner) {
            StudyCard(st, tr.engineLabel(), tr.llm() != null, actions)
        }
        wm.addView(v, fullParams())
        cardView = v

        // คำแปล AI
        if (tr.llm() != null) {
            scope.launch {
                st.aiLoading = true
                val q = tr.quality(item.text, item.lang)
                st.aiLoading = false
                if (q != null) {
                    st.ai = q
                    item.th = q
                }
            }
        }
        if (item.lang != "ja") return
        scope.launch {
            try {
                val (segs, words) = withContext(Dispatchers.Default) {
                    JpText.segments(item.text) to JpText.contentWords(item.text, 8)
                }
                st.segments = segs
                st.reading = segs.joinToString("") { (s, r) -> if (r != null) "$s($r)" else s }
                st.analyzing = false
                st.en = tr.japaneseToEnglish(item.text)
                for (w in words) {
                    st.words += WordUi(w.base, w.reading, w.pos, tr.fast(w.base, "ja"))
                }
            } catch (e: Exception) {
                st.analyzing = false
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
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("แปลหน้าจอกำลังทำงาน")
            .setContentText("แตะ 訳 = แปล · กดค้าง = เมนู")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "หยุด", stop)
            .build()
    }

    private fun toast(msg: String) {
        main.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show() }
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        realtimeJob = null
        for (v in listOf(boxesView, cardView, menuView, selectView, subtitleView, watchView, bubble)) safeRemove(v)
        owner.destroy()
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
