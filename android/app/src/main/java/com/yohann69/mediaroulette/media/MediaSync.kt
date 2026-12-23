package com.yohann69.mediaroulette.media

import com.yohann69.mediaroulette.net.MediaApi
import com.yohann69.mediaroulette.net.SyncItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Downloads a game's media in round order while the game plays. The first round comes alone,
 * with all the bandwidth, so the game starts as soon as possible; the rest follows a few at a
 * time, and a media a round needs right now skips the queue.
 *
 * Runs on [scope]'s (main) thread; the transfers themselves don't.
 */
class MediaSync(
    parent: CoroutineScope,
    val pin: String,
    media: List<SyncItem>,
    private val api: MediaApi,
    private val token: String,
    private val roomKey: ByteArray,
    private val folder: File,
    /** Our own media: already on the phone, never downloaded. */
    private val own: (SyncItem) -> File?,
    private val onReady: (Int, File) -> Unit,
) {
    private val job = Job(parent.coroutineContext[Job])
    private val scope = CoroutineScope(parent.coroutineContext + job)
    private val items = media.sortedBy { it.index }
    private val pending = HashMap<Int, Deferred<File?>>()
    private val queue = ArrayDeque(items)
    val files = LinkedHashMap<Int, File>()

    /** Completes once the first round can be shown. */
    val started: Job = scope.launch {
        items.take(NEEDED_TO_START).forEach { fetch(it).await() }
        repeat(WORKERS) { scope.launch { while (true) fetch(queue.removeFirstOrNull() ?: break).await() } }
    }

    fun ensure(index: Int) { items.find { it.index == index }?.let(::fetch) }

    fun stop() = job.cancel()

    private fun fetch(item: SyncItem): Deferred<File?> = pending.getOrPut(item.index) {
        scope.async {
            val file = own(item) ?: download(item)
            if (file == null) pending.remove(item.index) // A later round can ask again.
            else { files[item.index] = file; onReady(item.index, file) }
            file
        }
    }

    private suspend fun download(item: SyncItem): File? {
        val output = File(folder, "${item.index}.${if (item.mediaType == "video") "mp4" else "jpg"}")
        for (wait in RETRY_MS + null) {
            try {
                api.download(pin, item, roomKey, token, output)
                return output
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("MediaSync", "Media ${item.index} failed: ${e.message}")
                delay(wait ?: break)
            }
        }
        return null
    }

    private companion object {
        const val NEEDED_TO_START = 1
        const val WORKERS = 4
        val RETRY_MS = listOf(400L, 1500L, 4000L)
    }
}
