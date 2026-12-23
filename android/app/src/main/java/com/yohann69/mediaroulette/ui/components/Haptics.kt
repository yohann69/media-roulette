package com.yohann69.mediaroulette.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.yohann69.mediaroulette.game.GameState
import com.yohann69.mediaroulette.game.Phase
import com.yohann69.mediaroulette.game.SyncStage

/** Anything that can be tapped answers under the finger. */
@Composable
fun tap(action: () -> Unit): () -> Unit {
    val haptics = LocalHapticFeedback.current
    val run by rememberUpdatedState(action)
    return remember(haptics) { { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); run() } }
}

/** What happens in the game without us touching anything is felt too. */
@Composable
fun GameHaptics(state: GameState) {
    val haptics = LocalHapticFeedback.current

    /** Calls [onChange] with the previous value, not for the first one. */
    @Composable
    fun <T> watch(value: T, onChange: (T) -> HapticFeedbackType?) {
        var before by remember { mutableStateOf(value) }
        LaunchedEffect(value) {
            if (value != before) onChange(before)?.let(haptics::performHapticFeedback)
            before = value
        }
    }

    // The lobby: someone joins, leaves or gets ready.
    val players = if (state.phase == Phase.Lobby) state.room?.players.orEmpty() else emptyList()
    watch(players.size) { before -> if (before == 0 || players.isEmpty()) null else if (players.size > before) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff }
    val ready = players.count { it.state == "ready" }
    watch(ready) { before -> if (ready > before) HapticFeedbackType.SegmentTick else null }
    watch(state.sync) { if (state.sync == SyncStage.Ready) HapticFeedbackType.Confirm else null }

    // The game: a thump when a new photo lands, a softer one when the page turns.
    watch(state.phase to state.round?.number) {
        when (state.phase) {
            Phase.Reveal, Phase.Caption -> HapticFeedbackType.LongPress
            Phase.CaptionVote, Phase.CaptionResults, Phase.Skipped, Phase.Waiting -> HapticFeedbackType.GestureThresholdActivate
            else -> null
        }
    }
    watch(state.showingAgain) { if (state.showingAgain) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff }
    watch(state.connected) { if (state.phase == Phase.None) null else if (state.connected) HapticFeedbackType.Confirm else HapticFeedbackType.Reject }
    watch(state.lost) { if (state.lost != null) HapticFeedbackType.Reject else null }
}
