package com.yohann69.mediaroulette.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.game.GameState
import com.yohann69.mediaroulette.game.Phase
import com.yohann69.mediaroulette.game.Round
import com.yohann69.mediaroulette.net.LeaderboardEntry
import com.yohann69.mediaroulette.net.PlayerResult
import com.yohann69.mediaroulette.net.RoundResult
import com.yohann69.mediaroulette.ui.LocalApp
import com.yohann69.mediaroulette.ui.components.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private fun now() = android.os.SystemClock.elapsedRealtime()

/** A player's shape and colour depend on their place in the room, the same on every screen. */
fun GameState.indexOf(playerId: String?): Int = room?.players?.indexOfFirst { it.id == playerId } ?: -1

@Composable
fun GameScreen(state: GameState) {
    val game = LocalApp.current.game
    var leaving by remember { mutableStateOf(false) }
    BackHandler { leaving = true }

    Box(Modifier.fillMaxSize()) {
        val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        AnimatedContent(
            // A new round is a new page, even when the phase is the same.
            state.phase to (state.round?.number.takeIf { state.phase == Phase.Reveal || state.phase == Phase.Caption }),
            transitionSpec = { (fadeIn(tween(250)) + scaleIn(spatial, 0.88f)) togetherWith (fadeOut(tween(150)) + scaleOut(targetScale = 1.08f)) },
            label = "phase",
        ) { (phase, number) ->
            val round = state.round
            when {
                phase == Phase.Reveal && round != null && round.number == number -> RevealView(state, round)
                phase == Phase.Results && state.result != null -> ResultsView(state, state.result)
                phase == Phase.Caption && round != null && round.number == number -> CaptionWriteView(state)
                phase == Phase.CaptionVote && state.caption != null -> CaptionVoteView(state, state.caption)
                phase == Phase.CaptionResults && state.caption != null -> CaptionResultsView(state, state.caption)
                phase == Phase.Skipped -> Interlude(Icons.Rounded.VisibilityOff, stringResource(R.string.game_skipped))
                else -> Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator(Modifier.size(120.dp)) }
            }
        }
        // "Show again", while its owner holds the button. It lets touches through: the finger
        // holding the button is under it.
        if (state.showingAgain && state.round != null) Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(12.dp)) {
            GameMedia(state.roundFile, state.round.media.mediaType == "video", Modifier.fillMaxSize(), sound = state.room?.settings?.playVideoWithSound != false)
        }
    }
    if (leaving) InfoDialog(
        Icons.AutoMirrored.Rounded.Logout, stringResource(R.string.lobby_exit_warning_title), stringResource(R.string.lobby_exit_warning_message),
        onDismiss = { leaving = false }, confirm = stringResource(R.string.lobby_confirm_leave), onConfirm = { leaving = false; game.leave() },
        cancel = stringResource(R.string.lobby_stay_in_game),
    )
}

@Composable
private fun Interlude(icon: ImageVector, text: String) = Column(
    Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Icon(icon, null, Modifier.size(88.dp), tint = MaterialTheme.colorScheme.primary)
    Text(text, style = MaterialTheme.typography.headlineMediumEmphasized, textAlign = TextAlign.Center)
}

// ── The round ───────────────────────────────────────────────────────────────

@Composable
private fun RevealView(state: GameState, round: Round) {
    val game = LocalApp.current.game
    val haptics = LocalHapticFeedback.current
    val video = round.media.mediaType == "video"
    LaunchedEffect(round.expired) { if (round.expired && round.shownAt != null) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val date = round.dateGuess
            if (date == null) Text(
                stringResource(if (video) R.string.game_who_took_video else R.string.game_who_took_photo),
                Modifier.weight(1f), style = MaterialTheme.typography.titleLargeEmphasized,
            ) else {
                val owner = state.nameOf(date.ownerId).orEmpty()
                PlayerAvatar(owner, state.indexOf(date.ownerId), size = 48.dp)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.game_when_was_it_taken), style = MaterialTheme.typography.titleLargeEmphasized)
                    Text(owner, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
                }
            }
            Countdown(round)
        }
        GameMedia(
            state.roundFile, video,
            Modifier.weight(1f).fillMaxWidth().pointerInput(state.roundIsMine) {
                // Nothing on screen says it's ours: we may well have forgotten, and we vote like everyone.
                detectTapGestures(onLongPress = {
                    if (state.roundIsMine) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); game.hideMine() }
                })
            },
            sound = state.room?.settings?.playVideoWithSound != false,
            slowReveal = if (round.slowReveal) SlowReveal(round.shownAt, round.endsAt?.minus(round.shownAt ?: 0) ?: round.remainingMs) else null,
            onShown = game::mediaShown,
        )
        if (round.dateGuess != null) {
            var turned by remember { mutableStateOf(round.takenAt) }
            val moment = turned ?: startingMoment(round.dateGuess.minYear, round.dateGuess.maxYear)
            // Sent once the dials rest, so that it counts even if time runs out before "confirm".
            LaunchedEffect(turned) { turned?.let { delay(150); game.guessDate(it, final = false) } }
            DateDials(round.dateGuess.minYear, round.dateGuess.maxYear, moment, !round.expired && !round.confirmed) { turned = it }
            BigButton(
                stringResource(R.string.game_confirm_date), { game.guessDate(moment, final = true) }, Modifier.fillMaxWidth().padding(bottom = 12.dp),
                icon = if (round.confirmed) Icons.Rounded.Check else null, enabled = !round.expired && !round.confirmed,
            )
            return@Column
        }
        // Servers that don't know dates yet ask for the person and the year.
        if (round.yearRange != null) YearPicker(round.yearRange.min, round.yearRange.max, round.year, !round.expired, game::guessYear)
        // Two columns, three when the party is big.
        val columns = if (round.options.size > 8) 3 else 2
        Column(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
            round.options.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { o ->
                        val picked = round.guess == o.id
                        val color = playerColor(state.indexOf(o.id))
                        ToggleButton(
                            picked,
                            { if (!round.expired) { haptics.performHapticFeedback(HapticFeedbackType.ToggleOn); game.guess(o.id) } },
                            Modifier.weight(1f).heightIn(min = if (round.options.size > 6) 52.dp else 64.dp),
                            enabled = !round.expired || picked,
                            shapes = ToggleButtonDefaults.shapesFor(64.dp),
                            colors = ToggleButtonDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface,
                                checkedContainerColor = color, checkedContentColor = Color(0xFF1B1036),
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                        ) {
                            if (picked) Icon(Icons.Rounded.Check, null, Modifier.size(32.dp)) else PlayerAvatar(o.name, state.indexOf(o.id), size = 36.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(o.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMediumEmphasized)
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** A wavy ring that empties, with the seconds inside. It gets nervous at the end. */
@Composable
private fun Countdown(round: Round) {
    var left by remember { mutableLongStateOf(round.remainingMs) }
    LaunchedEffect(round.endsAt) {
        val end = round.endsAt ?: return@LaunchedEffect
        do { withFrameMillis { left = (end - now()).coerceAtLeast(0) } } while (left > 0)
    }
    val seconds by remember { androidx.compose.runtime.derivedStateOf { ((left + 999) / 1000).toInt() } }
    val urgent = seconds <= 3
    val beat = remember { Animatable(1f) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(seconds) {
        if (!urgent || seconds == 0 || round.endsAt == null) return@LaunchedEffect
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        beat.snapTo(1.25f)
        beat.animateTo(1f, spring(0.4f, 500f))
    }
    val color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Box(Modifier.size(64.dp).graphicsLayer { scaleX = beat.value; scaleY = beat.value }, Alignment.Center) {
        CircularWavyProgressIndicator(
            { (left / round.remainingMs.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) }, Modifier.fillMaxSize(),
            color = color, trackColor = color.copy(alpha = 0.2f), amplitude = { 1f },
        )
        Text("$seconds", Modifier.clearAndSetSemantics {}, color = color, style = MaterialTheme.typography.titleLargeEmphasized)
    }
}

/** Time Machine: a slider is the fastest way to a year when seconds count. */
@Composable
private fun YearPicker(min: Int, max: Int, selected: Int?, enabled: Boolean, onYear: (Int) -> Unit) {
    val haptics = LocalHapticFeedback.current
    var value by remember { mutableFloatStateOf((selected ?: max).toFloat()) }
    var touched by remember { mutableStateOf(selected != null) }
    if (max <= min) return LaunchedEffect(Unit) { onYear(max) }
    val label = stringResource(R.string.game_when_was_it_taken)
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Slider(
            value,
            { v -> if (v.roundToInt() != value.roundToInt()) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick); value = v; touched = true },
            Modifier.weight(1f).semantics { contentDescription = label }, valueRange = min.toFloat()..max.toFloat(), enabled = enabled,
            onValueChangeFinished = { onYear(value.roundToInt()) },
        )
        Text(if (touched) "${value.roundToInt()}" else "?", Modifier.width(72.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmallEmphasized)
    }
}

// ── The answer ──────────────────────────────────────────────────────────────

@Composable
private fun ResultsView(state: GameState, result: RoundResult) {
    val game = LocalApp.current.game
    val haptics = LocalHapticFeedback.current
    val owner = result.actualOwnerId
    val mine = owner == state.myId
    val ownerName = state.nameOf(owner) ?: stringResource(R.string.game_owner)
    val me = result.results.find { it.playerId == state.myId }
    val won = me?.isCorrect == true

    LaunchedEffect(Unit) { if (me != null) haptics.performHapticFeedback(if (won) HapticFeedbackType.Confirm else HapticFeedbackType.Reject) }
    // First the answer alone, then the ranking. A tap skips ahead.
    var ranking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(2600); ranking = true }

    Box {
        AnimatedContent(ranking, transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) }, label = "results") { shown ->
            if (shown) Ranking(state, result, mine, ownerName)
            else Answer(state, owner, ownerName, momentText(result.actualTakenAt, result.actualYear), me) { ranking = true }
        }
        if (won) Confetti(state.round?.number, count = 50)
    }
}

/** Whose photo it was, and what it earned me. */
@Composable
private fun Answer(state: GameState, owner: String, name: String, date: String?, me: PlayerResult?, onSkip: () -> Unit) {
    val pop = remember { Animatable(0.3f) }
    // Time Machine: everyone knew who, the date is the answer.
    val dated = state.round?.dateGuess != null
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) { pop.animateTo(1f, spec) }
    Column(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onSkip).safeDrawingPadding().padding(24.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.it_was), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleLarge)
        PlayerAvatar(name, state.indexOf(owner), Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value; rotationZ = (1 - pop.value) * -90 }, if (dated) 96.dp else 176.dp, spinning = true)
        Text(name, style = if (dated) MaterialTheme.typography.titleLargeEmphasized else MaterialTheme.typography.displaySmallEmphasized, textAlign = TextAlign.Center)
        if (date != null) Text(date, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineMediumEmphasized)
        momentText(me?.dateGuess, null)?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PlayerAvatar(me?.playerName.orEmpty(), state.indexOf(state.myId), size = 28.dp)
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (me != null && me.roundScore > 0) Text("+${me.roundScore.grouped()}", color = GOOD, style = MaterialTheme.typography.headlineMediumEmphasized)
    }
}

@Composable
private fun Ranking(state: GameState, result: RoundResult, mine: Boolean, ownerName: String) {
    val game = LocalApp.current.game
    fun gained(e: LeaderboardEntry) = result.results.find { it.playerId == e.playerId }?.roundScore ?: 0
    // It first shows as it was, then everyone moves to their new place.
    var settled by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(Unit) { delay(500); settled = true; haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    val board = result.leaderboard.sortedByDescending { if (settled) it.totalScore else it.totalScore - gained(it) }
    Page(
        state.round?.let { stringResource(R.string.game_round, "${it.number}", "${it.total}") }, null,
        footer = {
            if (mine) {
                HoldButton(stringResource(R.string.hold_show_again), game::holdShowAgain, game::releaseShowAgain)
                BigButton(stringResource(R.string.common_continue), game::continueGame, Modifier.fillMaxWidth())
            } else WaitingFor(ownerName)
        },
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 8.dp)) {
            itemsIndexed(board, key = { _, e -> e.playerId }) { i, e ->
                ScoreRow(state, e, result.results.find { it.playerId == e.playerId }, i, settled, result.actualYear != null, state.round?.dateGuess != null, Modifier.animateItem(placementSpec = MaterialTheme.motionScheme.slowSpatialSpec()))
            }
        }
    }
}

/** Rank, name and score. A tap tells what they answered. */
@Composable
private fun ScoreRow(state: GameState, entry: LeaderboardEntry, r: PlayerResult?, rank: Int, settled: Boolean, withYear: Boolean, dated: Boolean, modifier: Modifier) {
    val gained = r?.roundScore ?: 0
    val total by animateIntAsState(if (settled) entry.totalScore else entry.totalScore - gained, tween(700), label = "score")
    val me = entry.playerId == state.myId
    var open by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).clickable(onClick = tap { open = !open }).padding(12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        PlayerAvatar(entry.playerName, state.indexOf(entry.playerId), size = 48.dp, spinning = rank == 0)
        Column(Modifier.weight(1f).animateContentSize()) {
            Text(entry.playerName, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (me) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMediumEmphasized)
            if (open) {
                val guessed = state.nameOf(r?.guessedPlayerId)
                if (dated) Unit // Nobody had to be named.
                else if (guessed != null && r != null) Detail(if (r.isCorrect) Icons.Rounded.Check else Icons.Rounded.Close, if (r.isCorrect) GOOD else MaterialTheme.colorScheme.error, guessed + (r.timeTaken?.let { " · " + stringResource(R.string.seconds_short, answerTime(it)) } ?: ""))
                else Detail(Icons.Rounded.TimerOff, MaterialTheme.colorScheme.outline, stringResource(R.string.leaderboard_too_slow))
                if (withYear) Detail(Icons.Rounded.CalendarMonth, MaterialTheme.colorScheme.tertiary, momentText(r?.dateGuess, r?.yearGuess)?.let { stringResource(R.string.leaderboard_year_guess, it, "${r?.yearBonus}") } ?: stringResource(R.string.leaderboard_no_year_guess))
            }
        }
        if ((r?.streak ?: 0) >= 3) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LocalFireDepartment, stringResource(R.string.stats_longest_streak), Modifier.size(20.dp), tint = Color(0xFFFF8A3D))
            Text("${r?.streak}", color = Color(0xFFFF8A3D), style = MaterialTheme.typography.labelLargeEmphasized)
        }
        if (gained > 0) Text("+${gained.grouped()}", color = GOOD, style = MaterialTheme.typography.labelLargeEmphasized)
        Text(total.grouped(), style = MaterialTheme.typography.titleLargeEmphasized)
    }
}

val GOOD = Color(0xFF5FD88A)

@Composable
private fun Detail(icon: ImageVector, tint: Color, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(16.dp), tint = tint)
    Text(text, Modifier.padding(start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun WaitingFor(name: String) = Text(
    stringResource(R.string.leaderboard_waiting_for_owner, name), Modifier.fillMaxWidth().padding(bottom = 16.dp),
    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium,
)

/** Active only while pressed. */
@Composable
private fun HoldButton(text: String, onHold: () -> Unit, onRelease: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(pressed) { if (pressed) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    LaunchedEffect(pressed) { if (pressed) onHold() else onRelease() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onRelease() } }
    Button({}, ButtonDefaults.shapesFor(56.dp), Modifier.fillMaxWidth().heightIn(min = 56.dp), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface), interactionSource = touches) {
        Icon(Icons.Rounded.Visibility, null)
        Text(text, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMediumEmphasized)
    }
}
