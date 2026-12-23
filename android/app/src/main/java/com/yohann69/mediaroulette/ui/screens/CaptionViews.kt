package com.yohann69.mediaroulette.ui.screens

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.game.CaptionPhase
import com.yohann69.mediaroulette.game.GameState
import com.yohann69.mediaroulette.ui.LocalApp
import com.yohann69.mediaroulette.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Must match the server's MAX_CAPTION_LENGTH. */
private const val MAX_CAPTION = 80

@Composable
private fun Header(title: String, endsAt: Long?) {
    var left by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(endsAt) {
        while (endsAt != null) { left = ((endsAt - android.os.SystemClock.elapsedRealtime() + 999) / 1000).coerceAtLeast(0); delay(250) }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLargeEmphasized)
        left?.let { Text(stringResource(R.string.seconds_short, "$it"), color = if (it <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleLargeEmphasized) }
    }
}

@Composable
fun CaptionWriteView(state: GameState) {
    val game = LocalApp.current.game
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val focus = LocalFocusManager.current
    val mine = state.caption?.mine
    var text by remember { mutableStateOf(mine.orEmpty()) }
    val canSend = text.isNotBlank() && text.trim() != mine
    fun send() {
        if (!canSend) return
        focus.clearFocus()
        scope.launch { haptics.performHapticFeedback(if (game.submitCaption(text)) HapticFeedbackType.Confirm else HapticFeedbackType.Reject) }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Header(stringResource(R.string.extras_caption_title), state.caption?.endsAt)
        GameMedia(state.roundFile, false, Modifier.weight(1f).fillMaxWidth().pointerInput(state.roundIsMine) {
            detectTapGestures(onTap = { focus.clearFocus() }, onLongPress = { if (state.roundIsMine) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); game.hideMine() } })
        })
        if (state.roundIsMine) Text(stringResource(R.string.own_media_hint), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelLargeEmphasized)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                text, { text = it.replace('\n', ' ').take(MAX_CAPTION) }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.extras_caption_placeholder)) },
                shape = MaterialTheme.shapes.extraLarge, maxLines = 3, textStyle = MaterialTheme.typography.titleMediumEmphasized,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions { send() },
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            )
            FilledIconButton(::send, IconButtonDefaults.shapes(), Modifier.size(56.dp), enabled = canSend) {
                if (mine != null && !canSend) Icon(Icons.Rounded.Check, stringResource(R.string.extras_caption_sent, mine), tint = GOOD)
                else Icon(Icons.AutoMirrored.Rounded.Send, stringResource(if (mine == null) R.string.extras_send_caption else R.string.extras_update_caption))
            }
        }
    }
}

@Composable
fun CaptionVoteView(state: GameState, caption: CaptionPhase) {
    val game = LocalApp.current.game
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
        Header(stringResource(R.string.extras_vote_title), caption.endsAt)
        GameMedia(state.roundFile, false, Modifier.weight(0.8f).fillMaxWidth())
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(caption.choices, key = { it.id }) { choice ->
                ToggleButton(
                    choice.id == caption.vote, { haptics.performHapticFeedback(HapticFeedbackType.ToggleOn); game.voteCaption(choice.id) },
                    Modifier.fillMaxWidth(), enabled = !choice.mine, shapes = ToggleButtonDefaults.shapesFor(64.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Text("“${choice.text}”", style = MaterialTheme.typography.titleLargeEmphasized)
                        if (choice.mine) Text(stringResource(R.string.extras_your_caption), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun CaptionResultsView(state: GameState, caption: CaptionPhase) {
    val game = LocalApp.current.game
    val haptics = LocalHapticFeedback.current
    val top = caption.results.maxOfOrNull { it.votes } ?: 0
    val won = top > 0 && caption.results.any { it.votes == top && it.authorId == state.myId }
    LaunchedEffect(Unit) { if (won) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    androidx.compose.foundation.layout.Box {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
            Header(stringResource(R.string.extras_caption_results_title), null)
            GameMedia(state.roundFile, false, Modifier.weight(0.8f).fillMaxWidth())
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (caption.results.isEmpty()) item { Text(stringResource(R.string.extras_no_captions), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium) }
                itemsIndexed(caption.results, key = { _, r -> r.authorId }) { _, r ->
                    val best = top > 0 && r.votes == top
                    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.extraLarge, if (best) MaterialTheme.colorScheme.primaryContainer else Color.Transparent) {
                        Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            PlayerAvatar(r.authorName, state.indexOf(r.authorId), size = 48.dp, spinning = best)
                            Column(Modifier.weight(1f)) {
                                Text("“${r.text}”", style = MaterialTheme.typography.titleLargeEmphasized)
                                Text(r.authorName, style = MaterialTheme.typography.bodyMedium)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (r.points > 0) Text("+${r.points}", color = GOOD, style = MaterialTheme.typography.titleMediumEmphasized)
                            }
                        }
                    }
                }
            }
            // The host moves on: whose photo it was stays secret in this mode.
            if (state.isHost) BigButton(stringResource(R.string.common_continue), game::continueGame, Modifier.fillMaxWidth())
            else WaitingFor(state.room?.players?.find { it.isHost }?.name ?: stringResource(R.string.lobby_host))
        }
        if (won) Confetti(state.round?.number, count = 60)
    }
}
