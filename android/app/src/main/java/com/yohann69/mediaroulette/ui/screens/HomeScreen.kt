package com.yohann69.mediaroulette.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.data.MAX_NAME_LENGTH
import com.yohann69.mediaroulette.game.GameState
import com.yohann69.mediaroulette.game.Phase
import com.yohann69.mediaroulette.ui.LocalApp
import com.yohann69.mediaroulette.ui.components.*

/** The wheel and two choices. The name has its own screen, one tap away. */
@Composable
fun HomeScreen(onCreate: () -> Unit, onJoin: () -> Unit, onName: () -> Unit, onSettings: () -> Unit) {
    val name = LocalApp.current.prefs.username
    val wheel = remember { WheelState() }
    LaunchedEffect(Unit) { wheel.spinTo(0f, 2) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val rename = stringResource(R.string.home_username)
            Box(Modifier.clip(CircleShape).clickable(onClickLabel = rename, onClick = tap(onName)).semantics { contentDescription = "$rename: $name" }) { PlayerAvatar(name, 0, size = 44.dp) }
            RoundIcon(Icons.Rounded.Settings, stringResource(R.string.settings_title), onSettings)
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Alignment.Center) { RouletteWheel(wheel, playable = true) }
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
            BigButton(stringResource(R.string.home_create_game), onCreate, Modifier.fillMaxWidth())
            BigButton(stringResource(R.string.home_join_game), onJoin, Modifier.fillMaxWidth(), colors = quietButton())
        }
    }
}

/** Who's playing? Asked once, then changed from the home screen. */
@Composable
fun NameScreen(onDone: () -> Unit) {
    val prefs = LocalApp.current.prefs
    var name by remember { mutableStateOf(prefs.username) }
    val focus = remember { FocusRequester() }
    fun done() { if (name.isNotBlank()) { prefs.username = name.trim(); onDone() } }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(24.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            PlayerAvatar(name, 0, size = 112.dp, spinning = true)
            TextField(
                name, { name = it.take(MAX_NAME_LENGTH) }, Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = { Text(stringResource(R.string.home_username), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineMediumEmphasized) },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineMediumEmphasized.copy(textAlign = TextAlign.Center),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions { done() },
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent, focusedContainerColor = Color.Transparent,
                ),
            )
        }
        BigButton(stringResource(R.string.common_continue), ::done, Modifier.fillMaxWidth(), enabled = name.isNotBlank())
    }
}

/** Shown over a game while the connection is coming back. */
@Composable
fun ReconnectingBanner(state: GameState) {
    Box(Modifier.fillMaxSize().statusBarsPadding(), Alignment.TopCenter) {
        AnimatedVisibility(state.phase != Phase.None && !state.connected) {
            Surface(Modifier.padding(8.dp).widthIn(max = 280.dp), shape = CircleShape, color = MaterialTheme.colorScheme.errorContainer) {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.reconnecting), style = MaterialTheme.typography.labelLargeEmphasized)
                    LinearWavyProgressIndicator(Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.onErrorContainer, trackColor = Color.Transparent)
                }
            }
        }
    }
}
