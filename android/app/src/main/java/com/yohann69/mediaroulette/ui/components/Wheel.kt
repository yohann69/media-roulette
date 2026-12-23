package com.yohann69.mediaroulette.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.yohann69.mediaroulette.R
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.random.Random

@Stable
class WheelState {
    val rotation = Animatable(0f)

    /** Spins a few turns and stops with [angle] under the pointer. */
    suspend fun spinTo(angle: Float, turns: Int = 2) {
        val now = rotation.value
        val ahead = ((angle - now) % 360 + 360) % 360
        rotation.animateTo(now + ahead + 360 * turns, tween(700 + 500 * turns, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)))
    }

    suspend fun spinFree() = rotation.animateTo(rotation.value + 720 + Random.nextInt(720), tween(3000, easing = CubicBezierEasing(0.15f, 0.8f, 0.2f, 1f)))
}

/** The logo, alive: spin it with a finger, a tap or from code. It ticks as the wedges go by. */
@Composable
fun RouletteWheel(state: WheelState, modifier: Modifier = Modifier, playable: Boolean = false) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val kick = remember { Animatable(0f) }

    LaunchedEffect(state) {
        snapshotFlow { floor(state.rotation.value / 60f) }.distinctUntilChanged().drop(1).collect {
            if (playable) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            launch {
                kick.snapTo(-13f)
                kick.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 700f))
            }
        }
    }

    val label = stringResource(R.string.spin_wheel)
    val touch = if (!playable) Modifier else Modifier
        .pointerInput(state) { detectTapGestures { scope.launch { state.spinFree() } } }
        .pointerInput(state) {
            val tracker = VelocityTracker()
            fun angle(p: Offset) = Math.toDegrees(atan2(p.y - size.height / 2.0, p.x - size.width / 2.0)).toFloat()
            var total = 0f
            detectDragGestures(
                onDragStart = { tracker.resetTracking(); total = 0f; scope.launch { state.rotation.stop() } },
                onDragEnd = { val v = tracker.calculateVelocity().x; scope.launch { state.rotation.animateDecay(v, exponentialDecay(0.35f)) } },
            ) { change, _ ->
                var d = angle(change.position) - angle(change.previousPosition)
                if (d > 180) d -= 360 else if (d < -180) d += 360
                total += d
                tracker.addPosition(change.uptimeMillis, Offset(total, 0f))
                change.consume()
                scope.launch { state.rotation.snapTo(state.rotation.value + d) }
            }
        }
        .semantics { contentDescription = label; onClick { scope.launch { state.spinFree() }; true } }

    Box(modifier.aspectRatio(1f).then(touch)) {
        Image(painterResource(R.drawable.ic_wheel_wheel), null, Modifier.fillMaxSize().graphicsLayer { rotationZ = state.rotation.value })
        Image(painterResource(R.drawable.ic_wheel_hub), null, Modifier.fillMaxSize())
        Image(
            painterResource(R.drawable.ic_wheel_pointer), null,
            Modifier.fillMaxSize().graphicsLayer { transformOrigin = TransformOrigin(0.5f, 0.09f); rotationZ = kick.value },
        )
    }
}
