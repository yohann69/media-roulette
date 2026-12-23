package com.yohann69.mediaroulette.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlin.math.roundToInt

/** Somewhere between two Material shapes, possibly turned. */
class MorphShape(private val morph: Morph, private val progress: Float, private val degrees: Float = 0f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress)
        val m = Matrix()
        m.translate(size.width / 2, size.height / 2)
        m.rotateZ(degrees)
        m.scale(size.width, size.height)
        m.translate(-0.5f, -0.5f)
        path.transform(m)
        return Outline.Generic(path)
    }
}

/** A shape that springs into another when [active], with half a twist. */
@Composable
fun morphingShape(from: RoundedPolygon, to: RoundedPolygon, active: Boolean, twist: Float = 90f): Shape {
    val morph = remember(from, to) { Morph(from, to) }
    val p by animateFloatAsState(if (active) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "morph")
    return MorphShape(morph, p.coerceIn(-0.1f, 1.1f), p * twist)
}

/** Each player keeps the same shape and colour from the lobby to the podium. */
private val PlayerShapes = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Pentagon,
    MaterialShapes.Flower, MaterialShapes.Cookie4Sided, MaterialShapes.SoftBurst, MaterialShapes.Gem,
    MaterialShapes.Clover8Leaf, MaterialShapes.Cookie6Sided, MaterialShapes.PuffyDiamond, MaterialShapes.Slanted,
)
private val PlayerColors = listOf(
    Color(0xFFFFC53D), Color(0xFF5CD6FF), Color(0xFFFF7AB8), Color(0xFF8CE99A), Color(0xFFB79CFF), Color(0xFFFF9B6A),
    Color(0xFF6EE7D8), Color(0xFFFF8080), Color(0xFFD4E157), Color(0xFF90B4FF), Color(0xFFF0A6FF), Color(0xFFE0C49A),
)

fun playerColor(index: Int): Color = PlayerColors[index.coerceAtLeast(0) % PlayerColors.size]

@Composable
fun PlayerAvatar(name: String, index: Int, modifier: Modifier = Modifier, size: Dp = 44.dp, spinning: Boolean = false) {
    val shape = PlayerShapes[index.coerceAtLeast(0) % PlayerShapes.size]
    val angle = if (spinning) {
        rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(12_000, easing = LinearEasing)), label = "angle").value
    } else 0f
    val morph = remember(shape) { Morph(shape, shape) }
    Box(modifier.size(size).background(playerColor(index), MorphShape(morph, 0f, angle)).clearAndSetSemantics {}, Alignment.Center) {
        Text(
            name.trim().firstOrNull()?.uppercase() ?: "?",
            color = Color(0xFF1B1036),
            fontSize = (size.value * 0.42f).sp,
            style = MaterialTheme.typography.titleLargeEmphasized,
        )
    }
}

fun Int.grouped(): String = java.text.NumberFormat.getIntegerInstance().format(this)

fun answerTime(ms: Double): String = String.format(java.util.Locale.getDefault(), "%.1f", (ms / 100).roundToInt() / 10.0)
