package com.yohann69.mediaroulette.media

import java.util.Locale
import java.util.Date
import java.text.SimpleDateFormat
import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import com.yohann69.mediaroulette.data.ChatApp
import com.yohann69.mediaroulette.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

enum class MediaKind(val wire: String, val extension: String) { Photo("photo", "jpg"), Video("video", "mp4") }

data class LibraryItem(
    val uri: Uri,
    val kind: MediaKind,
    val albumId: String,
    val takenAt: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
) {
    val year: Int? get() = if (takenAt <= 0) null else Calendar.getInstance().apply { timeInMillis = takenAt }.get(Calendar.YEAR)
    /** Local date and hour, all that Time Machine ever shares: "2024-06-09T18". */
    val moment: String? get() = if (takenAt <= 0) null else SimpleDateFormat("yyyy-MM-dd'T'HH", Locale.ROOT).format(Date(takenAt))
}

data class Album(val id: String, val title: String, val count: Int, val cover: Uri, val chat: ChatApp?)

enum class LibraryAccess { None, Limited, Full }

/** The phone's photos and videos, as the game sees them. */
class MediaLibrary(private val context: Context, private val prefs: Prefs) {
    private val resolver: ContentResolver = context.contentResolver
    private val cache = HashMap<MediaKind, Pair<Long, List<LibraryItem>>>()

    val access: LibraryAccess
        get() {
            fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
            return when {
                Build.VERSION.SDK_INT < 33 -> if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) LibraryAccess.Full else LibraryAccess.None
                granted(Manifest.permission.READ_MEDIA_IMAGES) && granted(Manifest.permission.READ_MEDIA_VIDEO) -> LibraryAccess.Full
                Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> LibraryAccess.Limited
                else -> LibraryAccess.None
            }
        }

    fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT < 33 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        Build.VERSION.SDK_INT < 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    }

    /** Forgets what was read, e.g. after the player changed which photos we may see. */
    fun invalidate() = synchronized(cache) { cache.clear() }

    /**
     * The most recent items the game may use. Screenshots and screen recordings are left
     * out (dull rounds, often private conversations), as are clips too short or too long.
     */
    suspend fun candidates(kind: MediaKind): List<LibraryItem> = withContext(Dispatchers.IO) {
        synchronized(cache) {
            cache[kind]?.takeIf { SystemClock.elapsedRealtime() - it.first < CACHE_MS }?.second
                ?: query(kind).also { cache[kind] = SystemClock.elapsedRealtime() to it }
        }.let { items -> prefs.excludedAlbums.let { excluded -> items.filter { it.albumId !in excluded } } }
    }

    /** Random items, those not in [seen] first. */
    suspend fun random(kind: MediaKind, count: Int, seen: Set<Uri> = emptySet()): List<LibraryItem> =
        candidates(kind).shuffled().sortedBy { it.uri in seen }.take(count)

    private fun query(kind: MediaKind): List<LibraryItem> {
        if (access == LibraryAccess.None) return emptyList()
        val base = if (kind == MediaKind.Photo) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.BUCKET_ID, MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val args = Bundle().apply {
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.MediaColumns.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, POOL)
            // Left out here rather than afterwards, or a busy chat could fill the whole pool.
            val path = MediaStore.MediaColumns.RELATIVE_PATH
            val barred = ChatApp.entries - prefs.allowedChats
            if (barred.isNotEmpty()) {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "$path IS NULL OR (" + barred.joinToString(" AND ") { "$path NOT LIKE ?" } + ")")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, barred.map { "%${it.folder}%" }.toTypedArray())
            }
        }
        val items = ArrayList<LibraryItem>()
        resolver.query(base, columns, args, null)?.use { c ->
            while (c.moveToNext()) {
                val where = "${c.getString(7).orEmpty()}${c.getString(8).orEmpty()}"
                if (SCREEN_CAPTURE.containsMatchIn(where)) continue
                val duration = c.getLong(6)
                if (kind == MediaKind.Video && duration !in MIN_VIDEO_MS..MAX_VIDEO_MS) continue
                // No date in the photo itself: a copied file often keeps its own, older than the copy.
                val taken = c.getLong(2).takeIf { it > 0 } ?: (listOf(c.getLong(3), c.getLong(9)).filter { it > 0 }.minOrNull() ?: 0) * 1000
                items += LibraryItem(ContentUris.withAppendedId(base, c.getLong(0)), kind, c.getString(1).orEmpty(), taken, c.getInt(4), c.getInt(5), duration)
            }
        }
        return items
    }

    /** Every album with photos or videos, most filled first. */
    suspend fun albums(): List<Album> = withContext(Dispatchers.IO) {
        class Draft(val title: String, val cover: Uri, val chat: ChatApp?) { var count = 0 }
        val drafts = LinkedHashMap<String, Draft>()
        for (base in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
            resolver.query(
                base,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.BUCKET_ID, MediaStore.MediaColumns.BUCKET_DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH),
                null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(1) ?: continue
                    drafts.getOrPut(id) {
                        val path = c.getString(3).orEmpty()
                        Draft(c.getString(2).orEmpty(), ContentUris.withAppendedId(base, c.getLong(0)), ChatApp.entries.find { path.contains(it.folder, ignoreCase = true) })
                    }.count++
                }
            }
        }
        drafts.map { (id, d) -> Album(id, d.title, d.count, d.cover, d.chat) }.sortedByDescending { it.count }
    }

    private companion object {
        const val POOL = 5000
        const val CACHE_MS = 60_000L
        const val MIN_VIDEO_MS = 1000L
        const val MAX_VIDEO_MS = 10 * 60 * 1000L
        val SCREEN_CAPTURE = Regex("screen[ _-]?(shot|record|cap)", RegexOption.IGNORE_CASE)
    }
}
