package com.yohann69.mediaroulette.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Makes the copies that may be shared: smaller, and always re-encoded so that nothing but
 * the picture leaves the phone (no location, date or camera details).
 */
class MediaPrep(private val context: Context) {
    /** Items that can't be prepared are left out: originals are never shared. */
    suspend fun prepare(
        items: List<Pair<String, LibraryItem>>,
        output: File,
        roundSeconds: Int,
        keepSound: Boolean,
        onProgress: (Float) -> Unit,
    ): Map<String, Prepared> = coroutineScope {
        output.mkdirs()
        val photos = Semaphore(4)
        val videos = Semaphore(2)
        val done = AtomicInteger()
        items.map { (id, item) ->
            async {
                val file = File(output, "$id.${item.kind.extension}")
                val ok = try {
                    if (item.kind == MediaKind.Photo) photos.withPermit { photo(item, file) }
                    else videos.withPermit { video(item, file, roundSeconds, keepSound) }
                    file.length() > 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("MediaPrep", "Left out ${item.uri}", e)
                    false
                }
                onProgress(done.incrementAndGet() / items.size.toFloat())
                if (ok) id to Prepared(file, item.kind) else null
            }
        }.awaitAll().filterNotNull().toMap()
    }

    private suspend fun photo(item: LibraryItem, output: File) = withContext(Dispatchers.Default) {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, item.uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = PHOTO_EDGE / maxOf(info.size.width, info.size.height).toFloat()
            if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        }
        output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 75, it) }
        bitmap.recycle()
    }

    @OptIn(UnstableApi::class)
    private suspend fun video(item: LibraryItem, output: File, roundSeconds: Int, keepSound: Boolean) = withContext(Dispatchers.Main) {
        val clipMs = maxOf(6000L, roundSeconds * 1000L + 2000L)
        val short = minOf(item.width, item.height).takeIf { it > 0 } ?: VIDEO_SHORT_SIDE
        val long = maxOf(item.width, item.height).takeIf { it > 0 } ?: (VIDEO_SHORT_SIDE * 16 / 9)
        val target = minOf(short, VIDEO_SHORT_SIDE)
        val bitrate = (target.toLong() * (long.toLong() * target / short) * 30 * 0.07).toLong().coerceIn(200_000, 1_500_000).toInt()

        val source = MediaItem.Builder().setUri(item.uri)
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(minOf(clipMs, item.durationMs)).build())
            .build()
        val edited = EditedMediaItem.Builder(source)
            .setRemoveAudio(!keepSound)
            .setEffects(Effects(emptyList(), listOf(Presentation.createForShortSide(target))))
            .build()
        val tracks = if (keepSound) setOf(androidx.media3.common.C.TRACK_TYPE_AUDIO, androidx.media3.common.C.TRACK_TYPE_VIDEO) else setOf(androidx.media3.common.C.TRACK_TYPE_VIDEO)
        val composition = Composition.Builder(EditedMediaItemSequence.Builder(tracks).addItem(edited).build())
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()

        suspendCancellableCoroutine { waiting ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(
                    DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                        .setEnableFallback(true)
                        .build(),
                )
                // Drops the original's metadata: it can hold where the video was filmed.
                .setMuxerFactory(InAppMp4Muxer.Factory { entries -> entries.clear() })
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) = waiting.resume(Unit)
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) =
                        waiting.resumeWithException(exportException)
                })
                .build()
            transformer.start(composition, output.path)
            waiting.invokeOnCancellation { context.mainExecutor.execute { transformer.cancel() } }
        }
    }

    private companion object {
        const val PHOTO_EDGE = 1440
        const val VIDEO_SHORT_SIDE = 720
    }
}

/** Our own media, ready to be shared if it's drawn for the game. */
data class Prepared(val file: File, val kind: MediaKind)
