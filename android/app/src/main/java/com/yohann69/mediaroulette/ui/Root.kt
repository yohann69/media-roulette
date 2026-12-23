package com.yohann69.mediaroulette.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohann69.mediaroulette.App
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.game.Lost
import com.yohann69.mediaroulette.game.Phase
import com.yohann69.mediaroulette.ui.components.GameHaptics
import com.yohann69.mediaroulette.ui.components.InfoDialog
import com.yohann69.mediaroulette.ui.screens.*
import com.yohann69.mediaroulette.ui.theme.BrandSeed
import com.yohann69.mediaroulette.ui.theme.GameTheme

val LocalApp = staticCompositionLocalOf<App> { error("No app") }

enum class Screen(val depth: Int) { Name(0), Home(0), NewGame(1), Join(1), Settings(1), Albums(2), Terms(2), Privacy(2), Lobby(3), Game(4), Podium(5) }

@Composable
fun Root(app: App, invite: String?, onInviteUsed: () -> Unit) {
    val state by app.game.state.collectAsStateWithLifecycle()
    var route by rememberSaveable { mutableStateOf(if (app.prefs.username.isBlank()) Screen.Name else Screen.Home) }
    var mode by rememberSaveable { mutableStateOf(GameMode.Photo) }
    var pin by rememberSaveable { mutableStateOf("") }

    // An invitation opens the join screen, unless we're already in a game.
    LaunchedEffect(invite) {
        if (invite == null) return@LaunchedEffect
        if (state.phase == Phase.None) { pin = invite; route = if (app.prefs.username.isBlank()) Screen.Name else Screen.Join }
        onInviteUsed()
    }
    val screen = when (state.phase) {
        Phase.None -> route
        Phase.Lobby -> Screen.Lobby
        Phase.Podium -> Screen.Podium
        else -> Screen.Game
    }
    LaunchedEffect(state.phase != Phase.None) { if (state.phase != Phase.None) { route = Screen.Home; pin = "" } }
    BackHandler(state.phase == Phase.None && route != Screen.Home && app.prefs.username.isNotBlank()) {
        route = if (route.depth == 2) Screen.Settings else Screen.Home
    }

    val roomMode = state.room?.let { GameMode.of(it.settings) }
    val seed = roomMode?.seed ?: if (route == Screen.NewGame) mode.seed else BrandSeed
    // During rounds the photo is the star: always on dark.
    val dark = isSystemInDarkTheme() || screen == Screen.Game
    val window = androidx.activity.compose.LocalActivity.current?.window
    LaunchedEffect(window, dark, isSystemInDarkTheme()) {
        if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalApp provides app) {
        GameTheme(seed, dark) {
            GameHaptics(state)
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Box {
                    val spatial = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
                    val slide = MaterialTheme.motionScheme.slowSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                    AnimatedContent(screen, transitionSpec = {
                        if (targetState.depth >= 3 || initialState.depth >= 3) (fadeIn(fade) + scaleIn(spatial, 0.85f)) togetherWith (fadeOut(fade) + scaleOut(spatial, 1.1f))
                        else {
                            val side = if (targetState.depth >= initialState.depth) 1 else -1
                            (fadeIn(fade) + slideInHorizontally(slide) { it / 3 * side }) togetherWith (fadeOut(fade) + slideOutHorizontally(slide) { -it / 3 * side })
                        }
                    }, label = "screen") { shown ->
                        when (shown) {
                            Screen.Name -> NameScreen { route = if (pin.length == 6) Screen.Join else Screen.Home }
                            Screen.Home -> HomeScreen({ route = Screen.NewGame }, { route = Screen.Join }, { route = Screen.Name }, { route = Screen.Settings })
                            Screen.NewGame -> NewGameScreen(mode, { mode = it }) { route = Screen.Home }
                            Screen.Join -> JoinScreen(pin, { pin = it }) { route = Screen.Home }
                            Screen.Settings -> SettingsScreen({ route = it }) { route = Screen.Home }
                            Screen.Albums -> AlbumsScreen { route = Screen.Settings }
                            Screen.Terms -> LegalScreen(terms = true) { route = Screen.Settings }
                            Screen.Privacy -> LegalScreen(terms = false) { route = Screen.Settings }
                            Screen.Lobby -> LobbyScreen(state)
                            Screen.Game -> GameScreen(state)
                            Screen.Podium -> PodiumScreen(state)
                        }
                    }
                    ReconnectingBanner(state)
                }
            }
            state.lost?.let { lost ->
                val removed = lost == Lost.RemovedByHost
                InfoDialog(
                    if (removed) Icons.Rounded.PersonRemove else Icons.Rounded.CloudOff,
                    stringResource(if (removed) R.string.lobby_removed_title else R.string.lobby_disconnected_title),
                    stringResource(if (removed) R.string.lobby_removed_message else R.string.lobby_disconnected_message),
                    onDismiss = app.game::dismissLost,
                )
            }
        }
    }
}
