package com.cake.screentranslate.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** โทนสีจากดีไซน์ Claude Design (ธีมมืด + ทองอำพัน) */
object WT {
    val Bg = Color(0xFF121110)
    val Surface = Color(0xFF1C1A17)
    val Surface2 = Color(0xFF26231F)
    val Border = Color(0xFF2E2A25)
    val BorderStrong = Color(0xFF3A352E)
    val Line = Color(0xFF4A443B)
    val Radio = Color(0xFF5A5348)
    val Text = Color(0xFFF2EDE4)
    val Text2 = Color(0xFFCFC7BA)
    val Muted = Color(0xFFA89F91)
    val Disabled = Color(0xFF8F887C)
    val Gold = Color(0xFFE4A93C)
    val OnGold = Color(0xFF1A1408)
    val GoldSoft = Color(0x24E4A93C)
    val Green = Color(0xFF8CC79A)
    val GreenLine = Color(0xFF3E5A44)
    val Red = Color(0xFFD9735F)
    val RedText = Color(0xFFF0A493)
    val Serif = FontFamily.Serif
}

@Composable
fun WagoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = WT.Gold, onPrimary = WT.OnGold, background = WT.Bg, surface = WT.Surface,
            onBackground = WT.Text, onSurface = WT.Text, outline = WT.BorderStrong
        ),
        content = content
    )
}

// ---------- ชิ้นส่วนที่ใช้ซ้ำ ----------

@Composable
fun T(
    text: String, size: Int = 15, color: Color = WT.Text, weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier, family: FontFamily? = null, lineHeight: Float = 1.4f, maxLines: Int = Int.MAX_VALUE
) {
    Text(
        text, modifier = modifier, maxLines = maxLines,
        style = TextStyle(
            fontSize = size.sp, color = color, fontWeight = weight, fontFamily = family,
            lineHeight = (size * lineHeight).sp
        )
    )
}

@Composable
fun Card(
    modifier: Modifier = Modifier, radius: Dp = 16.dp, border: Color = WT.Border, borderWidth: Dp = 1.dp,
    padding: Dp = 16.dp, gap: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(radius))
            .background(WT.Surface)
            .border(BorderStroke(borderWidth, border), RoundedCornerShape(radius))
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(gap),
        content = content
    )
}

@Composable
fun Pill(text: String, fg: Color = WT.Gold, bg: Color = WT.GoldSoft, border: Color? = null, size: Int = 12) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .then(if (border != null) Modifier.border(1.dp, border, RoundedCornerShape(999.dp)) else Modifier)
            .padding(horizontal = 9.dp, vertical = 2.dp)
    ) { T(text, size, fg, FontWeight.SemiBold) }
}

@Composable
fun SectionLabel(text: String) = T(text, 13, WT.Muted, FontWeight.SemiBold)

@Composable
fun IconCircle(icon: ImageVector, desc: String, bg: Color, fg: Color, size: Dp = 44.dp, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .clickableNoRipple(onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = fg, modifier = Modifier.size(22.dp)) }
}

@Composable
fun TopBar(title: String, icon: ImageVector = WIcons.Back, onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .size(44.dp)
                .clickableNoRipple(onBack),
            contentAlignment = Alignment.Center
        ) { Icon(icon, "กลับ", tint = WT.Text, modifier = Modifier.size(24.dp)) }
        Spacer(Modifier.width(4.dp))
        T(title, 22, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(WT.Border)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(WT.Gold)
        )
    }
}

@Composable
fun GoldButton(
    text: String, modifier: Modifier = Modifier, height: Dp = 52.dp, icon: ImageVector? = null,
    enabled: Boolean = true, onClick: () -> Unit
) {
    Row(
        modifier
            .height(height)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) WT.Gold else WT.Surface2)
            .clickableNoRipple { if (enabled) onClick() }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (enabled) WT.OnGold else WT.Disabled, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        T(text, 16, if (enabled) WT.OnGold else WT.Disabled, FontWeight.Bold)
    }
}

@Composable
fun OutlineButton(
    text: String, modifier: Modifier = Modifier, height: Dp = 48.dp, color: Color = WT.Text,
    border: Color = WT.BorderStrong, bg: Color = WT.Surface, icon: ImageVector? = null, onClick: () -> Unit
) {
    Row(
        modifier
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .clickableNoRipple(onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        T(text, 14, color, FontWeight.SemiBold)
    }
}

fun Modifier.vpad(v: Dp) = this.padding(vertical = v)
