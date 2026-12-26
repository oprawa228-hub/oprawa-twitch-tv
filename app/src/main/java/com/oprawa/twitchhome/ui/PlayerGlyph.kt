package com.oprawa.twitchhome.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlin.math.cos
import kotlin.math.sin

internal enum class PlayerGlyph { PLAY, PAUSE, BACK, FORWARD, QUALITY, SPEED, CHAT, THEATER, CLOCK, VIEWERS, SETTINGS, CHANNEL, MUTE, SOUND }

/** Offline optical 24-unit family. Labels belong to the surrounding focusable button. */
@Composable
internal fun PlayerGlyph(kind: PlayerGlyph, color: Color, large: Boolean = false) {
    if (kind == PlayerGlyph.BACK || kind == PlayerGlyph.FORWARD) {
        SeekTenGlyph(color, forward = kind == PlayerGlyph.FORWARD)
        return
    }
    Canvas(Modifier.size(if (large) 30.dp else 24.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            fun line(x: Float, y: Float, x2: Float, y2: Float) =
                drawLine(color, Offset(x,y), Offset(x2,y2), 1.8f, StrokeCap.Round)
            when (kind) {
                PlayerGlyph.SPEED -> {
                    drawArc(color, 145f, 250f, false, Offset(2.5f, 3.5f), Size(19f, 19f),
                        style = Stroke(1.9f, cap = StrokeCap.Round))
                    line(12f, 13f, 17f, 8f)
                    drawCircle(color, 1.8f, Offset(12f, 13f))
                }
                PlayerGlyph.PLAY -> drawPath(Path().apply {
                    moveTo(6.5f, 5.3f)
                    quadraticTo(6.5f, 3.2f, 8.3f, 4.3f)
                    lineTo(19.2f, 10.9f)
                    quadraticTo(21f, 12f, 19.2f, 13.1f)
                    lineTo(8.3f, 19.7f)
                    quadraticTo(6.5f, 20.8f, 6.5f, 18.7f)
                    close()
                }, color)
                PlayerGlyph.CHANNEL -> {
                    drawCircle(color, 4.1f, Offset(12f, 7f), style = Stroke(1.8f))
                    drawPath(Path().apply { moveTo(3.5f,21f); cubicTo(4f,11.8f,20f,11.8f,20.5f,21f) },
                        color, style = Stroke(1.8f, cap=StrokeCap.Round))
                }
                PlayerGlyph.SOUND, PlayerGlyph.MUTE -> {
                    drawPath(Path().apply {
                        moveTo(2.5f,9f); lineTo(6.5f,9f); lineTo(12f,4f); lineTo(12f,20f)
                        lineTo(6.5f,15f); lineTo(2.5f,15f); close()
                    }, color, style=Stroke(1.8f, join=StrokeJoin.Round))
                    if (kind == PlayerGlyph.MUTE) {
                        line(16f,10f,21f,15f); line(21f,10f,16f,15f)
                    } else {
                        drawArc(color,-46f,92f,false,Offset(5f,5.5f),Size(13f,13f),style=Stroke(1.8f,cap=StrokeCap.Round))
                        drawArc(color,-46f,92f,false,Offset(1f,1.5f),Size(21f,21f),style=Stroke(1.8f,cap=StrokeCap.Round))
                    }
                }
                PlayerGlyph.PAUSE -> {
                    drawRoundRect(color, Offset(5.5f,4.5f), Size(4.5f,15f), CornerRadius(1.2f))
                    drawRoundRect(color, Offset(14f,4.5f), Size(4.5f,15f), CornerRadius(1.2f))
                }
                PlayerGlyph.BACK, PlayerGlyph.FORWARD -> Unit // The arrow wraps an upright numeral.
                PlayerGlyph.QUALITY -> {
                    drawRoundRect(color, Offset(3f,4f), Size(18f,13f), CornerRadius(2f), style=Stroke(1.8f))
                    line(8f,21f,16f,21f); line(12f,17f,12f,21f)
                    line(7f,8f,17f,8f); line(7f,12f,13f,12f)
                }
                PlayerGlyph.CHAT -> {
                    drawPath(Path().apply {
                        moveTo(6f, 3.5f)
                        lineTo(18f, 3.5f); quadraticTo(21f, 3.5f, 21f, 6.5f)
                        lineTo(21f, 14f); quadraticTo(21f, 17f, 18f, 17f)
                        lineTo(11f, 17f); lineTo(5.5f, 21f); lineTo(5.5f, 17f)
                        quadraticTo(3f, 16.8f, 3f, 14f)
                        lineTo(3f, 6.5f); quadraticTo(3f, 3.5f, 6f, 3.5f)
                        close()
                    }, color, style=Stroke(1.8f, join=StrokeJoin.Round))
                    line(7f,8f,17f,8f); line(7f,12f,13f,12f)
                }
                PlayerGlyph.THEATER -> {
                    drawRoundRect(color, Offset(2f,5f), Size(20f,14f), CornerRadius(2.4f), style=Stroke(1.8f))
                    line(15f,5f,15f,19f); line(18f,9f,19f,9f); line(18f,12f,19f,12f)
                }
                PlayerGlyph.CLOCK -> {
                    drawCircle(color,9f,Offset(12f,12f),style=Stroke(1.8f))
                    line(12f,6f,12f,12f); line(12f,12f,16f,14f)
                }
                PlayerGlyph.VIEWERS -> {
                    drawPath(Path().apply { moveTo(2f,12f); quadraticTo(12f,1f,22f,12f)
                        quadraticTo(12f,23f,2f,12f); close() }, color, style=Stroke(1.8f))
                    drawCircle(color,3f,Offset(12f,12f),style=Stroke(1.8f))
                }
                PlayerGlyph.SETTINGS -> {
                    drawPath(settingsGear, color)
                }
            }
        }
    }
}

private val settingsGear = Path().apply {
    fillType = PathFillType.EvenOdd
    repeat(8) { tooth ->
        val angle = tooth * Math.PI / 4
        fun point(offset: Double, radius: Float, first: Boolean = false) {
            val x = 12f + radius * cos(angle + offset).toFloat()
            val y = 12f + radius * sin(angle + offset).toFloat()
            if (first) moveTo(x, y) else lineTo(x, y)
        }
        point(-.26, 7.8f, first = tooth == 0)
        point(-.16, 10f)
        point(.16, 10f)
        point(.26, 7.8f)
    }
    close()
    addOval(Rect(8.4f, 8.4f, 15.6f, 15.6f))
}

@Composable
private fun SeekTenGlyph(color: Color, forward: Boolean) {
    Box(Modifier.size(24.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(24.dp)) {
            val unit = size.width / 24f
            scale(if (forward) unit else -unit, unit, pivot = center) {
                val origin = center - Offset(12f, 12f)
                val stroke = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawArc(color, -38f, 309f, false, origin + Offset(3f, 4f), Size(18f, 18f), style = stroke)
                drawPath(Path().apply {
                    moveTo(origin.x + 10f, origin.y + 1.5f)
                    lineTo(origin.x + 13.5f, origin.y + 4f)
                    lineTo(origin.x + 10f, origin.y + 6.5f)
                }, color, style = stroke)
            }
        }
        Text("10", color = color, fontSize = 9.sp, lineHeight = 11.sp,
            fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
