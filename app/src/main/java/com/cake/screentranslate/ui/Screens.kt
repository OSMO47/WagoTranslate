package com.cake.screentranslate.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cake.screentranslate.GeminiApiEngine
import com.cake.screentranslate.GoogleSync
import com.cake.screentranslate.Settings
import com.cake.screentranslate.Stats
import com.cake.screentranslate.Translators
import com.cake.screentranslate.VocabStore
import kotlinx.coroutines.launch

enum class Screen { Home, Onboarding, Settings, Test, Vocab, Review }

private val pagePad = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 20.dp)

fun engineName(key: String) = when (key) {
    "nano" -> "Gemini Nano"
    "gemini" -> "Gemini API"
    "mlkit" -> "ML Kit"
    else -> "อัตโนมัติ"
}

// =====================================================================
// A1 · หน้าหลัก
// =====================================================================

@Composable
fun HomeScreen(
    refresh: Int, running: Boolean, overlayOk: Boolean,
    onToggle: () -> Unit, go: (Screen) -> Unit
) {
    val ctx = LocalContext.current
    val items = remember(refresh) { VocabStore.all(ctx) }
    val due = items.count { it.box < 3 }
    val learnedPct = if (items.isEmpty()) 0f else items.count { it.box >= 3 }.toFloat() / items.size
    val today = remember(refresh) { Stats.today(ctx) }
    val last = remember(refresh) { Stats.last(ctx) }
    val active = remember(refresh) { Stats.activeEngine(ctx) }

    Column(
        Modifier
            .fillMaxSize()
            .background(WT.Bg)
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(WT.Gold),
                contentAlignment = Alignment.Center
            ) { T("訳", 24, WT.OnGold, FontWeight.Bold, family = WT.Serif, lineHeight = 1.1f) }
            Column(Modifier.weight(1f)) {
                T("WagoTranslate", 20, weight = FontWeight.Bold)
                T("แปลจอ · เรียนญี่ปุ่น", 13, WT.Muted)
            }
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(WT.Surface)
                    .border(1.dp, WT.BorderStrong, CircleShape)
                    .clickableNoRipple { go(Screen.Settings) },
                contentAlignment = Alignment.Center
            ) { Icon(WIcons.Sliders, "ตั้งค่า", tint = WT.Text, modifier = Modifier.size(22.dp)) }
        }

        Card(padding = 0.dp) {
            Row(
                Modifier
                    .padding(horizontal = 16.dp)
                    .vpad(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                T("แสดงทับแอปอื่น", 14, WT.Muted, modifier = Modifier.weight(1f))
                if (overlayOk) {
                    Icon(WIcons.Check, null, tint = WT.Green, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    T("อนุญาตแล้ว", 14, WT.Green, FontWeight.SemiBold)
                } else T("ยังไม่อนุญาต", 14, WT.RedText, FontWeight.SemiBold)
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(WT.Border)
            )
            Row(
                Modifier
                    .padding(horizontal = 16.dp)
                    .vpad(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                T("ตัวแปลตอนนี้", 14, WT.Muted, modifier = Modifier.weight(1f))
                T(engineName(Settings.engine(ctx)), 14, weight = FontWeight.SemiBold)
                if (active != null && running) Pill(active)
            }
        }

        // ปุ่มเริ่ม / หยุด
        Row(
            Modifier
                .fillMaxWidth()
                .height(96.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(if (running) WT.Surface else WT.Gold)
                .then(if (running) Modifier.border(1.5.dp, WT.Gold, RoundedCornerShape(20.dp)) else Modifier)
                .clickableNoRipple(onToggle)
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(if (running) WT.GoldSoft else WT.OnGold),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (running) WIcons.StopSq else WIcons.Play, null, tint = WT.Gold,
                    modifier = Modifier.size(if (running) 20.dp else 24.dp)
                )
            }
            Column {
                T(if (running) "หยุดตัวแปล" else "เริ่มตัวแปล", 22, if (running) WT.Text else WT.OnGold, FontWeight.Bold)
                T(
                    if (running) "กำลังทำงาน · แตะปุ่ม 訳 บนจอเพื่อแปล" else "ปุ่มลอย 訳 จะขึ้นบนทุกแอป",
                    13, if (running) WT.Muted else WT.OnGold, FontWeight.Medium
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Shortcut(WIcons.Book, "สมุดคำศัพท์", Modifier.weight(1f)) { go(Screen.Vocab) }
            Shortcut(WIcons.Flask, "ทดสอบตัวแปล", Modifier.weight(1f)) { go(Screen.Test) }
            Shortcut(WIcons.Sliders, "ตั้งค่า", Modifier.weight(1f)) { go(Screen.Settings) }
        }

        Card(radius = 20.dp, padding = 20.dp, gap = 16.dp) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    T("ต้องทบทวนวันนี้", 13, WT.Muted)
                    Row(verticalAlignment = Alignment.Bottom) {
                        T("$due", 40, weight = FontWeight.Bold, lineHeight = 1.1f)
                        Spacer(Modifier.width(6.dp))
                        T("คำ", 16, WT.Muted, FontWeight.Medium, modifier = Modifier.padding(bottom = 6.dp))
                    }
                }
                Box(
                    Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(WT.GoldSoft)
                        .clickableNoRipple { if (items.isNotEmpty()) go(Screen.Review) }
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) { T("เริ่มทบทวน", 14, WT.Gold, FontWeight.SemiBold) }
            }
            ProgressBar(learnedPct)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("คำในสมุด", "${items.size}", null, Modifier.weight(1f))
                StatTile("แปลวันนี้", "$today", "ประโยค", Modifier.weight(1f))
            }
        }

        if (last != null) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                T("แปลล่าสุด", 13, WT.Muted)
                Card(padding = 14.dp, gap = 4.dp) {
                    T(last.first, 17, weight = FontWeight.Medium, maxLines = 3)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(WIcons.Sparkle, null, tint = WT.Gold, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        T(last.second, 14, WT.Text2, maxLines = 3)
                    }
                }
            }
        }
    }
}

@Composable
private fun Shortcut(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .height(84.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(WT.Surface)
            .border(1.dp, WT.Border, RoundedCornerShape(16.dp))
            .clickableNoRipple(onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = WT.Gold, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(8.dp))
        T(label, 13, weight = FontWeight.Medium)
    }
}

@Composable
private fun StatTile(label: String, value: String, unit: String?, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(WT.Surface2)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        T(label, 12, WT.Muted)
        Row(verticalAlignment = Alignment.Bottom) {
            T(value, 22, weight = FontWeight.Bold)
            if (unit != null) {
                Spacer(Modifier.width(4.dp))
                T(unit, 13, WT.Muted, FontWeight.Medium, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
    }
}

// =====================================================================
// A1 · Onboarding 4 ขั้น
// =====================================================================

data class OnboardStep(val title: String, val body: String, val button: String)

val ONBOARD = listOf(
    OnboardStep(
        "อนุญาตให้แสดงทับแอปอื่น",
        "ปุ่มลอย 訳 ต้องใช้สิทธิ์นี้เพื่ออยู่บนเกม มังงะ หรือเว็บที่คุณเปิดอยู่ เราไม่เก็บภาพหน้าจอไว้",
        "ไปที่การตั้งค่า"
    ),
    OnboardStep(
        "อนุญาตการแจ้งเตือน",
        "ระหว่างตัวแปลทำงานจะมีการแจ้งเตือนค้างไว้ พร้อมปุ่มหยุด เพื่อให้ระบบไม่ปิดแอปกลางคัน",
        "อนุญาต"
    ),
    OnboardStep(
        "แคสต์หน้าจอ (อ่านข้อความบนจอ)",
        "ตอนกดเริ่มตัวแปล Android จะถามสิทธิ์แคสต์หน้าจอ ใช้เพื่ออ่านข้อความเท่านั้น ประมวลผลในเครื่อง ไม่ส่งภาพออกไป",
        "เข้าใจแล้ว"
    ),
    OnboardStep(
        "โหลดโมเดลแปลในเครื่อง",
        "ครั้งแรกต้องโหลดโมเดลแปล ญี่ปุ่น/อังกฤษ → ไทย ราว 90MB หลังจากนั้นแปลแบบออฟไลน์ได้เลย",
        "เริ่มโหลด"
    )
)

@Composable
fun OnboardingScreen(
    step: Int, status: String, onAction: (Int) -> Unit, onSkip: () -> Unit
) {
    val s = ONBOARD[step.coerceIn(0, 3)]
    Column(
        Modifier
            .fillMaxSize()
            .background(WT.Bg)
            .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(4) { i ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (i <= step) WT.Gold else WT.BorderStrong)
                    )
                }
            }
            Box(
                Modifier
                    .height(44.dp)
                    .clickableNoRipple(onSkip)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) { T("ข้าม", 14, WT.Muted) }
        }

        // ภาพประกอบ: มือถือจำลองพร้อมปุ่มลอย
        Box(
            Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(WT.Surface)
                .border(1.dp, WT.Border, RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .width(140.dp)
                    .height(230.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF1F2A36))
                    .border(2.dp, WT.Line, RoundedCornerShape(22.dp))
            ) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(90.dp)
                        .background(Color(0xFF26392F))
                )
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp)
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFF4EFE3))
                        .padding(8.dp)
                ) { T("旅人さん、こんにちは。", 10, Color(0xFF2A2420)) }
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 4.dp, y = 84.dp)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0xE0121110))
                        .border(2.dp, WT.Gold, CircleShape),
                    contentAlignment = Alignment.Center
                ) { T("訳", 19, WT.Gold, FontWeight.Bold, family = WT.Serif, lineHeight = 1.1f) }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("ขั้นที่ ${step + 1} จาก 4", 13, WT.Gold, FontWeight.SemiBold)
            T(s.title, 26, weight = FontWeight.Bold, lineHeight = 1.35f)
            T(s.body, 15, WT.Text2, lineHeight = 1.6f)
            if (status.isNotEmpty()) T(status, 14, WT.Gold)
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ONBOARD.forEachIndexed { i, st ->
                Row(
                    Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val active = i <= step
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(if (active) WT.Gold else Color.Transparent)
                            .then(if (!active) Modifier.border(1.5.dp, WT.Line, CircleShape) else Modifier),
                        contentAlignment = Alignment.Center
                    ) {
                        if (i < step) Icon(WIcons.Check, null, tint = WT.OnGold, modifier = Modifier.size(14.dp))
                        else T("${i + 1}", 13, if (active) WT.OnGold else WT.Muted, FontWeight.Bold)
                    }
                    T(
                        listOf("แสดงทับแอปอื่น", "การแจ้งเตือน", "แคสต์หน้าจอ (อ่านข้อความบนจอ)", "โหลดโมเดลแปลในเครื่อง")[i],
                        15, if (active) WT.Text else WT.Muted, if (i == step) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        GoldButton(s.button, Modifier.fillMaxWidth(), height = 56.dp) { onAction(step) }
    }
}

// =====================================================================
// A2 · ตั้งค่า
// =====================================================================

class AccountActions(
    val signIn: () -> Unit,
    val signOut: () -> Unit,
    val syncNow: () -> Unit,
    val openSheet: () -> Unit
)

@Composable
fun AccountCard(a: AccountActions) {
    val email by GoogleSync.email.collectAsState()
    val status by GoogleSync.status.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("บัญชี Google · ซิงก์สมุดคำศัพท์")
        Card(gap = 12.dp) {
            if (email == null) {
                T("ล็อกอินเพื่อเก็บคำศัพท์ไว้ใน Google Sheet ใน Drive ของคุณ เปิดแก้บนคอมได้ และใช้ข้ามเครื่องได้", 14, WT.Text2, lineHeight = 1.5f)
                GoldButton("ล็อกอินด้วย Google", Modifier.fillMaxWidth(), height = 48.dp, onClick = a.signIn)
                if (status.isNotEmpty()) T(status, 12, WT.RedText)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(WT.GoldSoft),
                        contentAlignment = Alignment.Center
                    ) { T(email!!.take(1).uppercase(), 17, WT.Gold, FontWeight.Bold) }
                    Column(Modifier.weight(1f)) {
                        T(email!!, 15, weight = FontWeight.SemiBold, maxLines = 1)
                        T(status.ifEmpty { "พร้อมซิงก์" }, 12, if (status.startsWith("ซิงก์ไม่สำเร็จ") || status.startsWith("ต้องล็อกอิน")) WT.RedText else WT.Muted)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineButton("ซิงก์ตอนนี้", Modifier.weight(1f), height = 44.dp, onClick = a.syncNow)
                    OutlineButton("เปิด Sheet", Modifier.weight(1f), height = 44.dp, icon = WIcons.External, color = WT.Gold, border = WT.Gold, onClick = a.openSheet)
                }
                Row(
                    Modifier.clickableNoRipple(a.signOut).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) { T("ออกจากระบบ", 13, WT.RedText, FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, openUrl: (String) -> Unit, account: AccountActions) {
    val ctx = LocalContext.current
    var engine by remember { mutableStateOf(Settings.engine(ctx)) }
    var key by remember { mutableStateOf(Settings.apiKey(ctx)) }
    var model by remember { mutableStateOf(Settings.model(ctx)) }
    var showKey by remember { mutableStateOf(false) }
    var english by remember { mutableStateOf(Settings.english(ctx)) }

    Column(
        Modifier
            .fillMaxSize()
            .background(WT.Bg)
            .verticalScroll(rememberScrollState())
            .then(pagePad),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        TopBar("ตั้งค่า", onBack = {
            Settings.put(ctx, Settings.KEY_API, key.trim())
            Settings.put(ctx, Settings.KEY_MODEL, model.trim())
            onBack()
        })

        AccountCard(account)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("ตัวแปล AI")
            Card(padding = 0.dp) {
                val opts = listOf(
                    Triple("auto", "อัตโนมัติ", "Nano → Gemini API → ML Kit"),
                    Triple("nano", "Gemini Nano ในเครื่อง", "ออฟไลน์ ไม่ส่งข้อมูลออก"),
                    Triple("gemini", "Gemini API", "ใช้ key ของคุณเอง แปลเนียนสุด"),
                    Triple("mlkit", "ML Kit อย่างเดียว", "เร็วที่สุด คำแปลตรงตัว")
                )
                opts.forEachIndexed { i, (k, title, sub) ->
                    val sel = engine == k
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .clickableNoRipple {
                                engine = k
                                Settings.put(ctx, Settings.KEY_ENGINE, k)
                            }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .border(2.dp, if (sel) WT.Gold else WT.Radio, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (sel) Box(
                                Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(WT.Gold)
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            T(title, 15, weight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                            T(sub, 12, WT.Muted)
                        }
                        if (k == "auto") Pill("แนะนำ", size = 11)
                    }
                    if (i < opts.lastIndex) Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(WT.Border)
                    )
                }
            }
            T("เปลี่ยนตัวแปลแล้ว กดหยุดแล้วเริ่มตัวแปลใหม่เพื่อให้มีผล", 12, WT.Muted)
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Gemini API")
            Card(gap = 12.dp) {
                T("API key", 13, WT.Text2)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(WT.Bg)
                        .border(1.dp, WT.BorderStrong, RoundedCornerShape(10.dp))
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        key, { key = it }, singleLine = true,
                        textStyle = TextStyle(color = WT.Text, fontSize = 15.sp),
                        cursorBrush = SolidColor(WT.Gold),
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (key.isEmpty()) T("วาง API key ที่นี่", 15, WT.Disabled)
                            inner()
                        }
                    )
                    Box(
                        Modifier
                            .size(36.dp)
                            .clickableNoRipple { showKey = !showKey },
                        contentAlignment = Alignment.Center
                    ) { Icon(WIcons.Eye, "แสดง key", tint = WT.Muted, modifier = Modifier.size(20.dp)) }
                }
                T("ชื่อโมเดล", 13, WT.Text2)
                Field(model, { model = it }, "เช่น ${Settings.DEFAULT_MODEL}")
                Row(
                    Modifier.clickableNoRipple { openUrl("https://aistudio.google.com/app/apikey") },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    T("ขอ key ฟรี", 14, WT.Gold, FontWeight.SemiBold)
                    Spacer(Modifier.width(6.dp))
                    Icon(WIcons.External, null, tint = WT.Gold, modifier = Modifier.size(16.dp))
                }
            }
        }

        Card(padding = 16.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("แปลภาษาอังกฤษด้วย", 15)
                    T("EN → ไทย นอกจาก JA", 12, WT.Muted)
                }
                Switch(english) {
                    english = it
                    Settings.putBool(ctx, Settings.KEY_ENGLISH, it)
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("การแสดงผล")
                Pill("เร็วๆ นี้", WT.Muted, Color.Transparent, WT.BorderStrong, 11)
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(WT.Surface)
                    .border(1.dp, WT.BorderStrong, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                listOf(
                    "ขนาดตัวอักษรคำแปล" to "กลาง", "ความโปร่งใส" to "85%",
                    "ความถี่ Realtime" to "ทุก 0.7 วิ", "ตำแหน่งแถบซับ" to "ใต้กรอบ"
                ).forEach { (a, b) ->
                    Row(Modifier.height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                        T(a, 14, WT.Disabled, modifier = Modifier.weight(1f))
                        T(b, 14, WT.Disabled)
                    }
                }
            }
        }
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, minHeight: Int = 44, jp: Boolean = false) {
    BasicTextField(
        value, onChange,
        singleLine = minHeight <= 44,
        textStyle = TextStyle(color = WT.Text, fontSize = if (jp) 17.sp else 15.sp, lineHeight = if (jp) 27.sp else 20.sp),
        cursorBrush = SolidColor(WT.Gold),
        modifier = Modifier
            .fillMaxWidth()
            .height(minHeight.dp)
            .clip(RoundedCornerShape(if (jp) 14.dp else 10.dp))
            .background(if (jp) WT.Surface else WT.Bg)
            .border(1.dp, WT.BorderStrong, RoundedCornerShape(if (jp) 14.dp else 10.dp))
            .padding(horizontal = 12.dp, vertical = if (jp) 12.dp else 12.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) T(hint, 15, WT.Disabled)
            inner()
        }
    )
}

@Composable
fun Switch(on: Boolean, onChange: (Boolean) -> Unit) {
    Box(
        Modifier
            .width(52.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (on) WT.Gold else WT.BorderStrong)
            .clickableNoRipple { onChange(!on) }
            .padding(3.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(if (on) WT.OnGold else WT.Muted)
        )
    }
}

// =====================================================================
// A3 · ทดสอบตัวแปล
// =====================================================================

private data class TestResult(val name: String, val ms: Long, val text: String, val ai: Boolean, val error: Boolean = false)

@Composable
fun EngineTestScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tr = remember { Translators(ctx.applicationContext) }
    DisposableEffect(Unit) { onDispose { tr.close() } }

    var input by remember { mutableStateOf("日本語を勉強しています。明日も頑張ります。") }
    var nanoStatus by remember { mutableStateOf("แตะ \"เช็ก\" เพื่อดูสถานะ") }
    var nanoProgress by remember { mutableStateOf<Float?>(null) }
    val results = remember { mutableStateListOf<TestResult>() }
    var grammar by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun langOf(t: String) = if (Regex("[\\u3040-\\u30ff\\u4e00-\\u9fff]").containsMatchIn(t)) "ja" else "en"
    val prompt = { t: String ->
        "Translate this text into natural, casual Thai. Reply with the Thai translation only.\n\nText: $t"
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(WT.Bg)
            .verticalScroll(rememberScrollState())
            .then(pagePad),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        TopBar("ทดสอบตัวแปล", onBack = onBack)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel("ข้อความตัวอย่าง")
            Field(input, { input = it }, "พิมพ์ข้อความญี่ปุ่นหรืออังกฤษ", minHeight = 96, jp = true)
        }

        Card(padding = 14.dp, gap = 10.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Gemini Nano", 15, weight = FontWeight.SemiBold)
                    T(nanoStatus, 12, WT.Muted)
                }
                OutlineButton("เช็ก / โหลด", height = 40.dp, bg = WT.Surface2) {
                    scope.launch {
                        try {
                            nanoStatus = tr.nano.statusText(tr.nano.status())
                            val ok = tr.nano.ensureReady { msg ->
                                nanoStatus = msg
                                Regex("(\\d+) MB").find(msg)?.groupValues?.get(1)?.toFloatOrNull()?.let {
                                    nanoProgress = (it / 3000f).coerceAtMost(0.99f)
                                }
                            }
                            nanoProgress = if (ok) 1f else null
                            nanoStatus = if (ok) "พร้อมใช้งาน ✓" else nanoStatus
                        } catch (e: Exception) {
                            nanoStatus = "เช็กไม่ได้: ${e.message}"
                        }
                    }
                }
            }
            nanoProgress?.let { ProgressBar(it) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GoldButton(if (busy) "กำลังแปล…" else "เทียบคำแปลทุกตัว", Modifier.weight(1f), enabled = !busy) {
                val text = input.trim()
                if (text.isEmpty()) return@GoldButton
                busy = true
                results.clear()
                scope.launch {
                    val lang = langOf(text)
                    tr.prepare { }
                    val t0 = System.currentTimeMillis()
                    val f = tr.fast(text, lang)
                    results += TestResult("ML Kit", System.currentTimeMillis() - t0, f, false)
                    try {
                        val t1 = System.currentTimeMillis()
                        val r = tr.nano.generate(prompt(text))
                        results += TestResult("Gemini Nano", System.currentTimeMillis() - t1, r, true)
                    } catch (e: Exception) {
                        results += TestResult("Gemini Nano", 0, "ใช้ไม่ได้: ${e.message}", true, true)
                    }
                    val key = Settings.apiKey(ctx)
                    if (key.isNotEmpty()) {
                        try {
                            val t2 = System.currentTimeMillis()
                            val r = GeminiApiEngine(key, Settings.model(ctx)).generate(prompt(text))
                            results += TestResult("Gemini API", System.currentTimeMillis() - t2, r, true)
                        } catch (e: Exception) {
                            results += TestResult("Gemini API", 0, "ผิดพลาด: ${e.message}", true, true)
                        }
                    } else results += TestResult("Gemini API", 0, "ยังไม่ได้ใส่ key ในหน้าตั้งค่า", true, true)
                    busy = false
                }
            }
            OutlineButton("อธิบายไวยากรณ์", height = 52.dp, color = WT.Gold, border = WT.Gold, bg = Color.Transparent) {
                grammar = "กำลังอธิบาย…"
                scope.launch {
                    tr.prepare { }
                    grammar = tr.explain(input.trim(), langOf(input))
                }
            }
        }

        if (results.isNotEmpty()) {
            SectionLabel("ผลลัพธ์")
            val fastest = results.filter { !it.error }.minByOrNull { it.ms }?.name
            results.forEach { r ->
                Card(padding = 14.dp, gap = 6.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (r.ai) Icon(WIcons.Sparkle, null, tint = WT.Gold, modifier = Modifier.size(16.dp))
                        T(r.name, 14, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (r.name == fastest) Pill("เร็วสุด", WT.Green, Color.Transparent, WT.GreenLine, 11)
                        if (!r.error) T("${"%,d".format(r.ms)} ms", 13, WT.Muted)
                    }
                    T(r.text, 15, if (r.error) WT.Muted else if (r.ai) WT.Text else WT.Text2, lineHeight = 1.55f)
                }
            }
        }
        if (grammar.isNotEmpty()) {
            Card(padding = 14.dp, gap = 6.dp) {
                T("ไวยากรณ์", 13, WT.Gold, FontWeight.SemiBold)
                T(grammar, 14, WT.Text2, lineHeight = 1.6f)
            }
        }
    }
}

// =====================================================================
// A4 · สมุดคำศัพท์
// =====================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VocabScreen(onBack: () -> Unit, onReview: () -> Unit, onExport: () -> Unit, speak: (String, String) -> Unit) {
    val ctx = LocalContext.current
    val list = remember { mutableStateListOf<VocabStore.Entry>().apply { addAll(VocabStore.all(ctx)) } }
    val due = list.count { it.box < 3 }
    val syncStatus by GoogleSync.status.collectAsState()
    val syncEmail by GoogleSync.email.collectAsState()
    LaunchedEffect(syncStatus) {
        if (syncStatus.startsWith("ซิงก์แล้ว")) {
            list.clear()
            list.addAll(VocabStore.all(ctx))
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(WT.Bg)
            .then(pagePad),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TopBar("สมุดคำศัพท์", onBack = onBack)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            T("${list.size}", 30, weight = FontWeight.Bold, lineHeight = 1.1f)
            T("คำ", 15, WT.Muted, FontWeight.Medium, modifier = Modifier.padding(bottom = 3.dp))
            T("· ยังจำไม่แม่น $due คำ", 14, WT.Gold, modifier = Modifier.padding(bottom = 3.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GoldButton("ทบทวน", Modifier.weight(1f), height = 48.dp, icon = WIcons.CardIc, enabled = list.isNotEmpty(), onClick = onReview)
            OutlineButton("ส่งออก Anki / TSV", icon = WIcons.Export, onClick = onExport)
        }
        if (list.isEmpty()) {
            Spacer(Modifier.height(40.dp))
            T(
                "ยังไม่มีคำศัพท์\nตอนเล่นเกม แตะกล่องคำแปลเพื่อเปิดการ์ดเรียน แล้วกด + หรือ บันทึก",
                15, WT.Muted, modifier = Modifier.fillMaxWidth(), lineHeight = 1.6f
            )
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.text }) { e ->
                key(e.text) {
                    val state = rememberSwipeToDismissBoxState(confirmValueChange = {
                        if (it == SwipeToDismissBoxValue.EndToStart) {
                            VocabStore.remove(ctx, e.text)
                            list.remove(e)
                            true
                        } else false
                    })
                    SwipeToDismissBox(
                        state = state,
                        enableDismissFromStartToEnd = false,
                        backgroundContent = {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(WT.Red)
                                    .padding(end = 24.dp),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(WIcons.Trash, null, tint = Color(0xFFFFF4F0), modifier = Modifier.size(20.dp))
                                    T("ลบ", 12, Color(0xFFFFF4F0), FontWeight.SemiBold)
                                }
                            }
                        }
                    ) { VocabRow(e) { speak(e.text, e.lang) } }
                }
            }
        }
        T(
            (if (syncEmail != null) "☁ $syncStatus · " else "") + "แตะเพื่อฟังเสียง · ปัดซ้ายเพื่อลบ",
            12, WT.Muted, modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun VocabRow(e: VocabStore.Entry, onTap: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(WT.Surface)
            .border(1.dp, WT.Border, RoundedCornerShape(16.dp))
            .clickableNoRipple(onTap)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text1(e.text, if (e.kind == "word") 20 else 16, WT.Text, FontWeight.Medium)
            if (e.reading.isNotBlank()) Text1(e.reading, 13, WT.Gold)
            Text1(e.meaning, 14, WT.Text2)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                T("★".repeat(e.box), 13, WT.Gold)
                T("★".repeat(5 - e.box), 13, WT.Line)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(WT.Surface2)
                        .padding(horizontal = 7.dp, vertical = 1.dp)
                ) { T(if (e.kind == "word") "คำ" else "ประโยค", 11, WT.Text2, FontWeight.SemiBold) }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .border(1.dp, WT.BorderStrong, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp)
                ) { T(e.lang.uppercase(), 11, WT.Muted, FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun Text1(t: String, size: Int, color: Color, weight: FontWeight = FontWeight.Normal) {
    androidx.compose.material3.Text(
        t, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = TextStyle(fontSize = size.sp, color = color, fontWeight = weight, lineHeight = (size * 1.3f).sp)
    )
}

// =====================================================================
// A5 · แฟลชการ์ด
// =====================================================================

fun buildSession(ctx: Context, max: Int = 20): List<VocabStore.Entry> =
    VocabStore.all(ctx).shuffled().sortedBy { it.box }.take(max).shuffled()

@Composable
fun ReviewScreen(onClose: () -> Unit, speak: (String, String) -> Unit) {
    val ctx = LocalContext.current
    var session by remember { mutableStateOf(buildSession(ctx)) }
    var idx by remember { mutableIntStateOf(0) }
    var flipped by remember { mutableStateOf(false) }
    var hits by remember { mutableIntStateOf(0) }
    val total = session.size
    val finished = idx >= total

    Column(
        Modifier
            .fillMaxSize()
            .background(WT.Bg)
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .size(44.dp)
                    .clickableNoRipple(onClose),
                contentAlignment = Alignment.Center
            ) { Icon(WIcons.Close, "ปิด", tint = WT.Text, modifier = Modifier.size(24.dp)) }
            ProgressBar(if (total == 0) 0f else idx.toFloat() / total, Modifier.weight(1f))
            T("${minOf(idx + 1, total)} / $total", 14, WT.Muted)
        }

        if (!finished) {
            val c = session[idx]
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(WT.Surface)
                    .border(1.dp, WT.BorderStrong, RoundedCornerShape(28.dp))
                    .padding(24.dp)
            ) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(6.dp))
                        .background(WT.Surface2)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) { T("${if (c.kind == "word") "คำ" else "ประโยค"} · ${c.lang.uppercase()}", 12, WT.Muted, FontWeight.SemiBold) }
                Box(Modifier.align(Alignment.TopEnd)) {
                    IconCircle(WIcons.Speaker, "ฟังเสียง", WT.GoldSoft, WT.Gold, 48.dp) { speak(c.text, c.lang) }
                }
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    androidx.compose.material3.Text(
                        c.text, textAlign = TextAlign.Center,
                        style = TextStyle(
                            fontFamily = WT.Serif, fontWeight = FontWeight.Bold, color = WT.Text,
                            fontSize = (if (c.text.length <= 6) 48 else if (c.text.length <= 14) 32 else 24).sp,
                            lineHeight = (if (c.text.length <= 6) 60 else if (c.text.length <= 14) 42 else 34).sp
                        )
                    )
                    if (flipped) {
                        if (c.reading.isNotBlank()) {
                            androidx.compose.material3.Text(
                                c.reading, textAlign = TextAlign.Center,
                                style = TextStyle(fontSize = 20.sp, color = WT.Gold)
                            )
                        }
                        Box(
                            Modifier
                                .width(48.dp)
                                .height(1.dp)
                                .background(WT.BorderStrong)
                        )
                        androidx.compose.material3.Text(
                            c.meaning, textAlign = TextAlign.Center,
                            style = TextStyle(fontSize = 22.sp, color = WT.Text, fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }
            if (!flipped) {
                GoldButton("ดูคำตอบ", Modifier.fillMaxWidth(), height = 60.dp) {
                    flipped = true
                    speak(c.text, c.lang)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        Modifier
                            .weight(1f)
                            .height(60.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0x1AD9735F))
                            .border(1.5.dp, WT.Red, RoundedCornerShape(18.dp))
                            .clickableNoRipple {
                                VocabStore.setBox(ctx, c.text, 0)
                                flipped = false; idx++
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(WIcons.Close, null, tint = WT.RedText, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        T("ยังไม่ได้", 17, WT.RedText, FontWeight.Bold)
                    }
                    GoldButton("จำได้", Modifier.weight(1f), height = 60.dp, icon = WIcons.Check) {
                        VocabStore.setBox(ctx, c.text, c.box + 1)
                        hits++; flipped = false; idx++
                    }
                }
            }
        } else {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
            ) {
                Box(
                    Modifier
                        .size(96.dp)
                        .border(2.dp, WT.Gold, CircleShape),
                    contentAlignment = Alignment.Center
                ) { T("済", 40, WT.Gold, FontWeight.Bold, family = WT.Serif, lineHeight = 1.1f) }
                T("จบรอบนี้แล้ว", 26, weight = FontWeight.Bold)
                T("จำได้ $hits จาก $total · ยังไม่ได้ ${total - hits}", 16, WT.Text2)
                T("คำที่ยังไม่ได้จะกลับมาให้ทบทวนบ่อยขึ้น", 14, WT.Muted)
                Spacer(Modifier.height(12.dp))
                GoldButton("ทบทวนอีกรอบ") {
                    session = buildSession(ctx); idx = 0; hits = 0; flipped = false
                }
            }
        }
    }
}
