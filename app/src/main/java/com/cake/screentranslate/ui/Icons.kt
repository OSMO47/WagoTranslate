package com.cake.screentranslate.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** ไอคอนเส้นแบบในดีไซน์ (วาดเอง ไม่ต้องพึ่งชุดไอคอนใหญ่) */
object WIcons {
    private fun stroke(name: String, width: Float = 1.8f, block: PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black), strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block
            )
        }.build()

    private fun fill(name: String, block: PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black), pathBuilder = block)
        }.build()

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcTo(r, r, 0f, true, true, cx - r, cy)
        arcTo(r, r, 0f, true, true, cx + r, cy)
        close()
    }

    val Back = stroke("back", 2f) { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) }
    val Close = stroke("close", 2f) { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
    val Check = stroke("check", 2.4f) { moveTo(5f, 12f); lineTo(10f, 17f); lineTo(19f, 7f) }
    val Plus = stroke("plus", 2f) { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    val Sliders = stroke("sliders") {
        moveTo(4f, 7f); lineTo(14f, 7f); moveTo(18f, 7f); lineTo(20f, 7f)
        moveTo(4f, 17f); lineTo(8f, 17f); moveTo(12f, 17f); lineTo(20f, 17f)
        circle(16f, 7f, 2f); circle(10f, 17f, 2f)
    }
    val Book = stroke("book") {
        moveTo(5f, 19.5f); lineTo(5f, 4.5f)
        curveTo(5f, 3.7f, 5.7f, 3f, 6.5f, 3f); lineTo(19f, 3f); lineTo(19f, 18f); lineTo(6.5f, 18f)
        curveTo(5.7f, 18f, 5f, 18.7f, 5f, 19.5f); curveTo(5f, 20.3f, 5.7f, 21f, 6.5f, 21f); lineTo(19f, 21f)
    }
    val Flask = stroke("flask") {
        moveTo(9f, 3f); lineTo(15f, 3f)
        moveTo(10f, 3f); lineTo(10f, 9f); lineTo(4.8f, 18.2f)
        curveTo(4.2f, 19.5f, 5.1f, 21f, 6.5f, 21f); lineTo(17.5f, 21f)
        curveTo(18.9f, 21f, 19.8f, 19.5f, 19.2f, 18.2f); lineTo(14f, 9f); lineTo(14f, 3f)
        moveTo(7.5f, 15f); lineTo(16.5f, 15f)
    }
    val Play = fill("play") { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }
    val StopSq = fill("stop") { moveTo(6f, 5f); lineTo(18f, 5f); lineTo(19f, 6f); lineTo(19f, 18f); lineTo(18f, 19f); lineTo(6f, 19f); lineTo(5f, 18f); lineTo(5f, 6f); close() }
    val Speaker = stroke("speaker") {
        moveTo(4f, 9f); lineTo(8f, 9f); lineTo(13f, 5f); lineTo(13f, 19f); lineTo(8f, 15f); lineTo(4f, 15f); close()
        moveTo(16.5f, 8.5f); curveTo(18.5f, 10.5f, 18.5f, 13.5f, 16.5f, 15.5f)
        moveTo(19f, 6f); curveTo(22.3f, 9.4f, 22.3f, 14.6f, 19f, 18f)
    }
    val Bookmark = stroke("bookmark") { moveTo(6f, 3f); lineTo(18f, 3f); lineTo(18f, 21f); lineTo(12f, 16.5f); lineTo(6f, 21f); close() }
    val Bolt = fill("bolt") { moveTo(13f, 2f); lineTo(4f, 14f); lineTo(11f, 14f); lineTo(10f, 22f); lineTo(20f, 9f); lineTo(13f, 9f); close() }
    val Sparkle = fill("sparkle") {
        moveTo(12f, 2f); lineTo(14.2f, 8.6f); lineTo(21f, 11f); lineTo(14.2f, 13.4f); lineTo(12f, 20f)
        lineTo(9.8f, 13.4f); lineTo(3f, 11f); lineTo(9.8f, 8.6f); close()
    }
    val Crop = stroke("crop", 2f) {
        moveTo(4f, 9f); lineTo(4f, 4f); lineTo(9f, 4f); moveTo(15f, 4f); lineTo(20f, 4f); lineTo(20f, 9f)
        moveTo(20f, 15f); lineTo(20f, 20f); lineTo(15f, 20f); moveTo(9f, 20f); lineTo(4f, 20f); lineTo(4f, 15f)
    }
    val Screen = stroke("screen") {
        moveTo(8f, 2.5f); lineTo(16f, 2.5f); curveTo(17f, 2.5f, 17.5f, 3f, 17.5f, 4f); lineTo(17.5f, 20f)
        curveTo(17.5f, 21f, 17f, 21.5f, 16f, 21.5f); lineTo(8f, 21.5f); curveTo(7f, 21.5f, 6.5f, 21f, 6.5f, 20f)
        lineTo(6.5f, 4f); curveTo(6.5f, 3f, 7f, 2.5f, 8f, 2.5f); close(); moveTo(11f, 18.5f); lineTo(13f, 18.5f)
    }
    val CardIc = stroke("card") {
        moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 19f); lineTo(4f, 19f); close()
        moveTo(8f, 10f); lineTo(16f, 10f); moveTo(8f, 14f); lineTo(13f, 14f)
    }
    val Power = stroke("power", 2f) {
        moveTo(12f, 3f); lineTo(12f, 11f)
        moveTo(7f, 6.5f); curveTo(3.5f, 9.5f, 4f, 16f, 7.5f, 18.5f); curveTo(10f, 20.5f, 14f, 20.5f, 16.5f, 18.5f)
        curveTo(20f, 16f, 20.5f, 9.5f, 17f, 6.5f)
    }
    val Pause = stroke("pause", 2.4f) { moveTo(9f, 6f); lineTo(9f, 18f); moveTo(15f, 6f); lineTo(15f, 18f) }
    val Eye = stroke("eye") {
        moveTo(2f, 12f); curveTo(5f, 6f, 19f, 6f, 22f, 12f); curveTo(19f, 18f, 5f, 18f, 2f, 12f); close()
        circle(12f, 12f, 3f)
    }
    val Export = stroke("export") {
        moveTo(12f, 15f); lineTo(12f, 3f); moveTo(7f, 8f); lineTo(12f, 3f); lineTo(17f, 8f)
        moveTo(5f, 14f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 14f)
    }
    val External = stroke("external") {
        moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f); moveTo(20f, 4f); lineTo(11f, 13f)
        moveTo(18f, 14f); lineTo(18f, 20f); lineTo(4f, 20f); lineTo(4f, 6f); lineTo(10f, 6f)
    }
    val Trash = stroke("trash") {
        moveTo(4f, 7f); lineTo(20f, 7f); moveTo(9f, 7f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 7f)
        moveTo(6f, 7f); lineTo(7f, 20f); lineTo(17f, 20f); lineTo(18f, 7f)
    }
}

/** คลิกได้แบบไม่มีเอฟเฟกต์ ripple (ดีไซน์เรียบ) */
@Composable
fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick
    )
