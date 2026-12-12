package com.cake.screentranslate.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

// =====================================================================
// ให้ Compose ทำงานในหน้าต่างลอยของ Service ได้
// =====================================================================

class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    init {
        saved.performAttach()
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        store.clear()
    }
}

fun overlayCompose(ctx: Context, owner: OverlayOwner, content: @Composable () -> Unit): ComposeView =
    ComposeView(ctx).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setViewTreeViewModelStoreOwner(owner)
        setContent { WagoTheme(content) }
    }

// =====================================================================
// B2 · เมนูปุ่มลอย
// =====================================================================

class MenuActions(
    val full: () -> Unit,
    val region: () -> Unit,
    val realtimeNew: () -> Unit,
    val realtimeSame: () -> Unit,
    val stopRealtime: () -> Unit,
    val lastCard: () -> Unit,
    val vocab: () -> Unit,
    val quit: () -> Unit,
    val dismiss: () -> Unit
)

@Composable
fun QuickMenu(
    anchorX: Int, anchorY: Int, engine: String, aiReady: Boolean,
    realtimeOn: Boolean, hasRegion: Boolean, hasLast: Boolean, a: MenuActions
) {
    val density = LocalDensity.current
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0x52000000))
            .clickableNoRipple(a.dismiss)
    ) {
        val menuW = 300.dp
        val wPx = with(density) { maxWidth.toPx() }
        val menuWPx = with(density) { menuW.toPx() }
        val gapPx = with(density) { 12.dp.toPx() }
        val bubblePx = with(density) { 64.dp.toPx() }
        // วางเมนูฝั่งตรงข้ามกับขอบที่ปุ่มชิดอยู่
        val x = if (anchorX + bubblePx / 2 > wPx / 2) anchorX - menuWPx - gapPx else anchorX + bubblePx + gapPx
        val y = (anchorY - with(density) { 120.dp.toPx() }).coerceAtLeast(with(density) { 24.dp.toPx() })

        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 18.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xB3121110))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) { T("แตะนอกเมนูเพื่อปิด", 12) }

        Column(
            Modifier
                .offset { IntOffset(x.toInt().coerceAtLeast(0), y.toInt()) }
                .width(menuW)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xF2161412))
                .border(1.dp, WT.BorderStrong, RoundedCornerShape(18.dp))
                .clickableNoRipple { }
                .padding(8.dp)
        ) {
            Row(
                Modifier
                    .height(36.dp)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (aiReady) WT.Green else WT.Muted)
                )
                T("ตัวแปล:", 12, WT.Muted)
                T(engine, 12, weight = FontWeight.SemiBold, maxLines = 1)
            }
            MenuItem(WIcons.Screen, "แปลทั้งจอ", highlight = true, onClick = a.full)
            MenuItem(WIcons.Crop, "ลากเลือกพื้นที่", onClick = a.region)
            Row(
                Modifier
                    .height(50.dp)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(WIcons.Bolt, null, tint = WT.Gold, modifier = Modifier.size(20.dp))
                T("Realtime", 15, modifier = Modifier.weight(1f))
                MiniPill("เลือกพื้นที่", filled = false, onClick = a.realtimeNew)
                if (hasRegion) MiniPill("พื้นที่เดิม", filled = true, onClick = a.realtimeSame)
            }
            MenuItem(WIcons.Pause, "หยุด Realtime", enabled = realtimeOn, onClick = a.stopRealtime)
            Divider()
            MenuItem(WIcons.CardIc, "การ์ดเรียนล่าสุด", enabled = hasLast, onClick = a.lastCard)
            MenuItem(WIcons.Book, "สมุดคำศัพท์", onClick = a.vocab)
            Divider()
            MenuItem(WIcons.Power, "ปิดตัวแปล", color = WT.RedText, onClick = a.quit)
        }
    }
}

@Composable
private fun Divider() = Box(
    Modifier
        .padding(horizontal = 10.dp, vertical = 4.dp)
        .fillMaxWidth()
        .height(1.dp)
        .background(WT.Border)
)

@Composable
private fun MenuItem(
    icon: ImageVector, label: String, highlight: Boolean = false, enabled: Boolean = true,
    color: Color = WT.Text, onClick: () -> Unit
) {
    val c = if (enabled) color else WT.Disabled
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlight) Color(0x1FE4A93C) else Color.Transparent)
            .clickableNoRipple { if (enabled) onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, tint = if (enabled && color == WT.Text) WT.Gold else c, modifier = Modifier.size(20.dp))
        T(label, 15, c)
    }
}

@Composable
private fun MiniPill(text: String, filled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(if (filled) WT.Gold else Color.Transparent)
            .then(if (!filled) Modifier.border(1.dp, WT.Gold, RoundedCornerShape(17.dp)) else Modifier)
            .clickableNoRipple(onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) { T(text, 12, if (filled) WT.OnGold else WT.Gold, FontWeight.SemiBold) }
}

// =====================================================================
// B6 · การ์ดเรียน
// =====================================================================

data class WordUi(val base: String, val reading: String, val pos: String, val meaning: String, val saved: Boolean = false)

class CardState(val text: String, val lang: String, th: String, val kind: String = "ประโยค") {
    var th by mutableStateOf(th)
    var ai by mutableStateOf<String?>(null)
    var aiLoading by mutableStateOf(false)
    var segments by mutableStateOf<List<Pair<String, String?>>>(emptyList())
    var reading by mutableStateOf("")
    var en by mutableStateOf("")
    var analyzing by mutableStateOf(lang == "ja")
    val words = mutableStateListOf<WordUi>()
    var explain by mutableStateOf("")
    var saved by mutableStateOf(false)
}

class CardActions(
    val speak: (String, String) -> Unit,
    val saveSentence: () -> Unit,
    val saveWord: (Int) -> Unit,
    val explain: () -> Unit,
    val close: () -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudyCard(s: CardState, engine: String, aiAvailable: Boolean, a: CardActions) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0x8C08080A))
            .clickableNoRipple(a.close)
    ) {
        val sheetH = maxHeight * 0.6f
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetH)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(WT.Surface)
                .border(1.dp, WT.BorderStrong, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clickableNoRipple { }
                .padding(start = 20.dp, end = 20.dp, top = 10.dp)
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(WT.Line)
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                T("${s.kind} · ${s.lang.uppercase()}", 12, WT.Muted, modifier = Modifier.weight(1f))
                IconCircle(WIcons.Speaker, "ฟังเสียง", WT.GoldSoft, WT.Gold) { a.speak(s.text, s.lang) }
                IconCircle(
                    if (s.saved) WIcons.Check else WIcons.Bookmark, "บันทึกประโยค", WT.Surface2,
                    if (s.saved) WT.Green else WT.Text
                ) { a.saveSentence() }
                IconCircle(WIcons.Close, "ปิด", WT.Surface2, WT.Text, onClick = a.close)
            }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ต้นฉบับ + ฟุริงานะ
                if (s.lang == "ja" && s.segments.isNotEmpty()) {
                    FlowRow(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        s.segments.forEach { (surface, read) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(read ?: " ", style = TextStyle(fontSize = 11.sp, color = WT.Gold, lineHeight = 13.sp))
                                Text(surface, style = TextStyle(fontSize = 24.sp, color = WT.Text, fontWeight = FontWeight.Medium, lineHeight = 32.sp))
                            }
                        }
                    }
                } else {
                    T(s.text, if (s.lang == "ja") 24 else 20, weight = FontWeight.Medium, lineHeight = 1.5f)
                }
                if (s.analyzing) T("กำลังวิเคราะห์คำอ่าน…", 13, WT.Muted)

                // คำแปล
                Row(verticalAlignment = Alignment.Top) {
                    if (s.ai != null) {
                        Icon(WIcons.Sparkle, "AI", tint = WT.Gold, modifier = Modifier
                            .padding(top = 4.dp)
                            .size(16.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    T(s.ai ?: s.th, 17, lineHeight = 1.55f)
                }
                if (s.ai != null && s.ai != s.th) T("แปลด่วน: ${s.th}", 13, WT.Muted)
                if (s.aiLoading) T("✦ กำลังแปลด้วย $engine…", 13, WT.Gold)
                if (s.en.isNotBlank()) T("EN · ${s.en}", 13, WT.Muted)

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(WT.Border)
                )

                // คำศัพท์
                if (s.words.isNotEmpty()) {
                    SectionLabel("คำศัพท์ในประโยค · แตะ + เพื่อเก็บ")
                    s.words.withIndex().chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (i, w) ->
                                WordTile(w, Modifier.weight(1f), { a.speak(w.base, "ja") }) { a.saveWord(i) }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                // ไวยากรณ์
                SectionLabel("ไวยากรณ์")
                if (s.explain.isEmpty()) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, if (aiAvailable) WT.Gold else WT.BorderStrong, RoundedCornerShape(12.dp))
                            .clickableNoRipple(a.explain)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        T(
                            if (aiAvailable) "อธิบายไวยากรณ์ด้วย $engine" else "ต้องใช้ Gemini Nano หรือ API key",
                            14, if (aiAvailable) WT.Gold else WT.Muted, FontWeight.SemiBold
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, WT.BorderStrong, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) { T(s.explain, 14, WT.Text2, lineHeight = 1.6f) }
                }
            }
        }
    }
}

@Composable
private fun WordTile(w: WordUi, modifier: Modifier, onSpeak: () -> Unit, onSave: () -> Unit) {
    Row(
        modifier
            .height(56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(WT.Surface2)
            .clickableNoRipple(onSpeak)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                T(w.base, 16, maxLines = 1, lineHeight = 1.3f)
                if (w.reading.isNotBlank() && w.reading != w.base) {
                    Spacer(Modifier.width(4.dp))
                    T(w.reading, 12, WT.Gold, maxLines = 1, lineHeight = 1.3f)
                }
            }
            T(w.meaning, 12, WT.Text2, maxLines = 1, lineHeight = 1.3f)
        }
        Box(
            Modifier
                .size(40.dp)
                .clickableNoRipple { if (!w.saved) onSave() },
            contentAlignment = Alignment.Center
        ) {
            if (w.saved) Icon(WIcons.Check, "เก็บแล้ว", tint = WT.Green, modifier = Modifier.size(20.dp))
            else Icon(WIcons.Plus, "เก็บคำ ${w.base}", tint = WT.Gold, modifier = Modifier.size(22.dp))
        }
    }
}
