package com.yohann69.mediaroulette.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** A round's photo or video, as large as it fits, with rounded corners. */
@Composable
fun GameMedia(
    file: File?,
    isVideo: Boolean,
    modifier: Modifier = Modifier,
    sound: Boolean = true,
    slowReveal: SlowReveal? = null,
    onShown: () -> Unit = {},
) {
    val shown by rememberUpdatedState(onShown)
    var ratio by remember(file) { mutableFloatStateOf(0f) }
    Box(modifier, Alignment.Center) {
        val frame = (if (ratio > 0) Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1) else Modifier.fillMaxSize()).clip(RoundedCornerShape(32.dp))
        when {
            file == null -> LoadingIndicator()
            isVideo -> Video(file, sound, frame, onSize = { ratio = it }, onShown = { shown() })
            slowReveal != null -> Pixelated(file, slowReveal, frame, onSize = { ratio = it }, onShown = { shown() })
            else -> AsyncImage(
                ImageRequest.Builder(LocalContext.current).data(file).size(Size.ORIGINAL).build(), null, frame,
                contentScale = ContentScale.Fit,
                onSuccess = { ratio = it.result.image.run { width.toFloat() / height }; shown() },
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Video(file: File, sound: Boolean, modifier: Modifier, onSize: (Float) -> Unit, onShown: () -> Unit) {
    val context = LocalContext.current
    val player = remember(file) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (sound) 1f else 0f
            prepare()
        }
    }
    DisposableEffect(player) {
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) { if (size.height > 0) onSize(size.width * size.pixelWidthHeightRatio / size.height) }
            override fun onRenderedFirstFrame() = onShown()
        })
        onDispose { player.release() }
    }
    LifecycleStartEffect(player) { player.play(); onStopOrDispose { player.pause() } }
    AndroidView({ TextureView(it).also(player::setVideoTextureView) }, modifier)
}

/** Drives a Slow Reveal round: the photo sharpens between these two moments. */
data class SlowReveal(val startsAt: Long?, val durationMs: Long)

/** Block sizes in dp, from very coarse to sharp. Sharp at 80% of the round. */
private val Blocks = listOf(48, 32, 24, 16, 12, 8, 5, 3, 0)

@Composable
private fun Pixelated(file: File, reveal: SlowReveal, modifier: Modifier, onSize: (Float) -> Unit, onShown: () -> Unit) {
    val widthDp = LocalConfiguration.current.screenWidthDp
    var steps by remember(file) { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var step by remember(file) { mutableIntStateOf(0) }
    LaunchedEffect(file) {
        steps = withContext(Dispatchers.Default) {
            val full = BitmapFactory.decodeFile(file.path) ?: return@withContext emptyList()
            Blocks.map { block ->
                if (block == 0) full.asImageBitmap()
                else {
                    val columns = (widthDp / block).coerceAtLeast(2)
                    Bitmap.createScaledBitmap(full, columns, (columns * full.height / full.width).coerceAtLeast(2), true).asImageBitmap()
                }
            }
        }
        steps.lastOrNull()?.let { onSize(it.width.toFloat() / it.height); onShown() }
    }
    LaunchedEffect(file, reveal.startsAt) {
        val start = reveal.startsAt ?: return@LaunchedEffect
        val each = (reveal.durationMs * 0.8 / Blocks.lastIndex).coerceAtLeast(1.0)
        while (step < Blocks.lastIndex) {
            step = ((android.os.SystemClock.elapsedRealtime() - start) / each).toInt().coerceIn(0, Blocks.lastIndex)
            delay(50)
        }
    }
    steps.getOrNull(step)?.let {
        Image(it, null, modifier, contentScale = ContentScale.FillBounds, filterQuality = if (step == Blocks.lastIndex) FilterQuality.Low else FilterQuality.None)
    }
}
