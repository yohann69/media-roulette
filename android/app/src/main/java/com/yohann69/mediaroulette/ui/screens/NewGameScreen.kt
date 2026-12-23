package com.yohann69.mediaroulette.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.ui.GameMode
import com.yohann69.mediaroulette.ui.LocalApp
import com.yohann69.mediaroulette.ui.components.*
import kotlinx.coroutines.launch

private enum class Step { Mode, Special, Rounds, Sound, Timer }

/** Sets up a game one question at a time: an answer leads straight to the next question. */
@Composable
fun NewGameScreen(mode: GameMode, onMode: (GameMode) -> Unit, onBack: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val gate = rememberLibraryGate()
    val wheel = remember { WheelState() }
    var step by rememberSaveable { mutableStateOf(Step.Mode) }
    var rounds by rememberSaveable { mutableIntStateOf(10) }
    var sound by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val choosing = step == Step.Mode || step == Step.Special

    LaunchedEffect(mode, choosing) { if (!choosing) wheel.spinTo(mode.wheelAngle, 2) else if (wheel.rotation.value != 0f) wheel.spinTo(0f, 0) }

    fun create(timer: Int) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                if (gate.allowed() && gate.hasEnough(mode)) failed = !app.game.create(app.prefs.username, mode.settings(rounds, timer, sound))
            } finally { busy = false }
        }
    }
    fun pick(m: GameMode) {
        onMode(m)
        rounds = m.roundChoices.first()
        step = if (m.roundChoices.size > 1) Step.Rounds else Step.Sound
    }
    fun back() {
        if (busy) return
        step = when (step) {
            Step.Mode -> return onBack()
            Step.Special -> Step.Mode
            Step.Rounds -> if (mode.special) Step.Special else Step.Mode
            Step.Sound -> if (mode.roundChoices.size > 1) Step.Rounds else Step.Mode
            Step.Timer -> if (mode.hasVideo) Step.Sound else Step.Rounds
        }
    }
    BackHandler(onBack = ::back)

    Page(null, ::back) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            RouletteWheel(wheel, Modifier.size(168.dp))
            if (busy) Box(Modifier.weight(1f), Alignment.Center) { LoadingIndicator(Modifier.size(96.dp)) }
            else {
                val slide = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
                AnimatedContent(
                    step, Modifier.weight(1f),
                    transitionSpec = {
                        val side = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(slide) { it / 2 * side } + fadeIn()) togetherWith (slideOutHorizontally(slide) { -it / 2 * side } + fadeOut())
                    },
                    label = "step",
                ) { shown ->
                    // A page on its way out no longer takes taps.
                    fun choose(action: () -> Unit) { if (shown == step) action() }
                    when (shown) {
                        Step.Mode -> Question(stringResource(R.string.choose_mode)) {
                            GameMode.entries.filter { !it.special }.forEach { ModeOption(it) { choose { pick(it) } } }
                            Option(stringResource(R.string.mode_special)) { choose { step = Step.Special } }
                        }
                        Step.Special -> Question(stringResource(R.string.mode_special)) {
                            GameMode.entries.filter { it.special }.forEach { ModeOption(it) { choose { pick(it) } } }
                        }
                        Step.Rounds -> Question(stringResource(R.string.game_settings_rounds)) {
                            mode.roundChoices.forEach { n ->
                                Option("$n") {
                                    choose {
                                        rounds = n
                                        if (mode.hasVideo) step = Step.Sound else if (mode.timerChoices.isEmpty()) create(0) else step = Step.Timer
                                    }
                                }
                            }
                        }
                        Step.Sound -> Question(stringResource(R.string.game_settings_play_video_with_sound)) {
                            Option(stringResource(R.string.game_settings_with_sound)) { choose { sound = true; step = Step.Timer } }
                            Option(stringResource(R.string.game_settings_without_sound)) { choose { sound = false; step = Step.Timer } }
                        }
                        Step.Timer -> Question(stringResource(R.string.game_settings_round_duration)) {
                            mode.timerChoices.forEach { s -> Option(stringResource(R.string.seconds_short, "$s")) { choose { create(s) } } }
                        }
                    }
                }
            }
        }
    }
    if (failed) ConnectionDialog { failed = false }
}

@Composable
fun ConnectionDialog(onDismiss: () -> Unit) = InfoDialog(
    Icons.Rounded.CloudOff, stringResource(R.string.common_connection_error), stringResource(R.string.common_connection_failed), onDismiss,
)

@Composable
private fun Question(title: String, options: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
) {
    Text(title, Modifier.padding(bottom = 16.dp).semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineMediumEmphasized)
    options()
}

@Composable
private fun ModeOption(mode: GameMode, onClick: () -> Unit) = Option(stringResource(mode.title), mode, onClick)

@Composable
private fun Option(text: String, mode: GameMode? = null, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Button(
        { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); onClick() }, ButtonDefaults.shapesFor(72.dp),
        Modifier.fillMaxWidth().heightIn(min = 72.dp), colors = quietButton(),
    ) {
        if (mode != null) Icon(mode.icon, null, Modifier.padding(end = 12.dp).size(28.dp), tint = mode.seed)
        Text(text, style = MaterialTheme.typography.titleLargeEmphasized, textAlign = TextAlign.Center)
    }
}
