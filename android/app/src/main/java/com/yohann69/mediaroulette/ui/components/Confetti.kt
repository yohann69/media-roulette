package com.yohann69.mediaroulette.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import kotlin.random.Random

/** A burst of Material shapes, once each time [key] changes. */
@Composable
fun Confetti(key: Any?, modifier: Modifier = Modifier, count: Int = 70, seconds: Float = 3f) {
    class Piece(val x: Float, val vx: Float, val vy: Float, val spin: Float, val size: Float, val color: Int, val shape: Int)
    val pieces = remember(key) {
        List(count) { Piece(Random.nextFloat(), Random.nextFloat() - 0.5f, 0.75f + Random.nextFloat() * 0.75f, Random.nextFloat() * 900 - 450, 8f + Random.nextFloat() * 14, it, Random.nextInt(4)) }
    }
    val paths = remember {
        listOf(MaterialShapes.Clover4Leaf, MaterialShapes.Pill, MaterialShapes.Sunny, MaterialShapes.Diamond).map { Morph(it, it).toPath(0f, Path()) }
    }
    val time = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { time.animateTo(seconds, tween((seconds * 1000).toInt(), easing = LinearEasing)) }
    Canvas(modifier.fillMaxSize()) {
        val t = time.value
        if (t <= 0f || t >= seconds) return@Canvas
        val fade = ((seconds - t) / 0.8f).coerceIn(0f, 1f)
        pieces.forEach { p ->
            // Thrown up from the bottom, then falling.
            val side = p.size.dp.toPx()
            val x = size.width * (0.5f + (p.x - 0.5f) * 0.5f + p.vx * t * 0.6f)
            val y = size.height * (1.02f - p.vy * 1.35f * t + 0.62f * t * t)
            translate(x, y) {
                rotate(p.spin * t, Offset(side / 2, side / 2)) {
                    scale(side, side, Offset.Zero) { drawPath(paths[p.shape], playerColor(p.color), alpha = fade) }
                }
            }
        }
    }
}
