package com.yohann69.mediaroulette.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.media.LibraryAccess
import com.yohann69.mediaroulette.media.MediaKind
import com.yohann69.mediaroulette.ui.GameMode
import com.yohann69.mediaroulette.ui.LocalApp
import kotlinx.coroutines.CompletableDeferred

/** Makes sure the player's gallery is readable, and full enough for a mode, before playing. */
class LibraryGate internal constructor(
    private val ask: suspend () -> Boolean,
    private val check: suspend (GameMode) -> Boolean,
) {
    /** Explains why, then shows the system's question. */
    suspend fun allowed(): Boolean = ask()
    suspend fun hasEnough(mode: GameMode): Boolean = check(mode)
}

@Composable
fun rememberLibraryGate(): LibraryGate {
    val library = LocalApp.current.library
    var explaining by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    var missing by remember { mutableStateOf<Triple<GameMode, Map<MediaKind, Int>, CompletableDeferred<Boolean>>?>(null) }
    var answer by remember { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        library.invalidate()
        answer?.complete(Unit)
    }
    suspend fun systemPrompt(): Boolean {
        val done = CompletableDeferred<Unit>()
        answer = done
        system.launch(library.permissions())
        done.await()
        return library.access != LibraryAccess.None
    }

    explaining?.let { choice ->
        InfoDialog(
            Icons.Rounded.VerifiedUser, stringResource(R.string.permission_info_title),
            listOf(R.string.permission_info_point1, R.string.permission_info_point2, R.string.permission_info_point3, R.string.permission_info_point4)
                .map { stringResource(it) }.joinToString("\n\n"),
            onDismiss = { choice.complete(false) },
            confirm = stringResource(R.string.common_continue), onConfirm = { choice.complete(true) },
            cancel = stringResource(R.string.common_cancel),
        )
    }
    missing?.let { (mode, counts, choice) ->
        val limited = library.access == LibraryAccess.Limited
        val names = mapOf(MediaKind.Photo to stringResource(R.string.game_settings_photo), MediaKind.Video to stringResource(R.string.game_settings_video))
        fun lines(values: Map<MediaKind, Int>) = values.entries.joinToString("\n") { (k, n) -> "${names[k]} : $n" }
        InfoDialog(
            Icons.Rounded.PhotoLibrary, stringResource(R.string.warning_insufficient_media),
            (if (limited) stringResource(R.string.permission_info_limited_access) + "\n\n" else "") +
                stringResource(R.string.warning_not_enough_media_for_mode, lines(mode.needs), lines(counts)),
            onDismiss = { choice.complete(false) },
            confirm = stringResource(if (limited) R.string.permission_info_choose_more else R.string.common_close),
            onConfirm = { choice.complete(limited) },
            cancel = if (limited) stringResource(R.string.common_cancel) else null,
        )
    }

    return remember(library) {
        LibraryGate(
            ask = {
                if (library.access != LibraryAccess.None) true
                else {
                    val choice = CompletableDeferred<Boolean>().also { explaining = it }
                    val ok = try { choice.await() } finally { explaining = null }
                    ok && systemPrompt()
                }
            },
            check = check@{ mode ->
                while (true) {
                    val counts = mode.needs.mapValues { library.candidates(it.key).size }
                    if (mode.needs.all { (kind, n) -> counts.getValue(kind) >= n }) return@check true
                    val choice = CompletableDeferred<Boolean>()
                    missing = Triple(mode, counts, choice)
                    val again = try { choice.await() } finally { missing = null }
                    if (!again) return@check false
                    systemPrompt()
                }
                @Suppress("UNREACHABLE_CODE") false
            },
        )
    }
}
