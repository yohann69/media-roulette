package com.yohann69.mediaroulette.ui.screens

import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material.icons.rounded.CalendarMonth
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.SentimentVeryDissatisfied
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.game.GameState
import com.yohann69.mediaroulette.net.GameStats
import com.yohann69.mediaroulette.net.LeaderboardEntry
import com.yohann69.mediaroulette.ui.LocalApp
import com.yohann69.mediaroulette.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PodiumScreen(state: GameState) {
    val game = LocalApp.current.game
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val finished = state.finished ?: return
    val board = finished.leaderboard.sortedByDescending { it.totalScore }
    val picture = rememberGraphicsLayer()
    val paper = MaterialTheme.colorScheme.surface
    var rematching by remember { mutableStateOf(false) }
    BackHandler { game.leave() }

    fun share() = scope.launch {
        val bitmap = picture.toImageBitmap().asAndroidBitmap()
        val file = withContext(Dispatchers.IO) {
            File(File(context.cacheDir, "share").apply { mkdirs() }, "media-roulette.png").also { f ->
                f.outputStream().use { bitmap.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, null))
    }

    val awards = finished.stats?.let { awards(it) }.orEmpty()
    val games = state.room?.gamesPlayed ?: 0
    val pages = buildList {
        add(PodiumPage.Podium)
        if (awards.isNotEmpty()) add(PodiumPage.Awards)
        if (board.size > 3) add(PodiumPage.Ranking)
        if (games >= 2) add(PodiumPage.Series)
    }
    val pager = rememberPagerState { pages.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.drop(1).collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) } }
    Box {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween) {
                RoundIcon(Icons.Rounded.Close, stringResource(R.string.common_go_back), game::leave)
                RoundIcon(Icons.Rounded.Share, stringResource(R.string.game_share_recap), { share() })
            }
            // The podium stays drawn while another page shows: it's the shared picture.
            HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = pages.size, verticalAlignment = Alignment.CenterVertically) { at ->
                when (pages[at]) {
                    PodiumPage.Podium -> Box(
                        Modifier.drawWithContent {
                            picture.record { drawRect(paper); this@drawWithContent.drawContent() }
                            drawContent()
                        }.padding(24.dp),
                    ) {
                        Row(Modifier.fillMaxWidth().height(400.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
                            Step(state, board.getOrNull(1), 2, 140.dp, 500)
                            Step(state, board.getOrNull(0), 1, 200.dp, 900)
                            Step(state, board.getOrNull(2), 3, 96.dp, 100)
                        }
                    }
                    PodiumPage.Awards -> ListPage(stringResource(R.string.awards)) { awards.forEach { AwardLine(it) } }
                    PodiumPage.Ranking -> ListPage(stringResource(R.string.leaderboard_full_leaderboard)) {
                        board.forEachIndexed { i, e -> Line(state, e.playerId, e.playerName, i + 1) { Text(e.totalScore.grouped(), style = MaterialTheme.typography.titleMediumEmphasized) } }
                    }
                    PodiumPage.Series -> ListPage(stringResource(R.string.stats_series_title)) {
                        state.room?.players.orEmpty().sortedWith(compareByDescending<com.yohann69.mediaroulette.net.RoomPlayer> { it.seriesWins }.thenByDescending { it.seriesScore }).forEachIndexed { i, p ->
                            Line(state, p.id, p.name, i + 1) {
                                Icon(Icons.Rounded.EmojiEvents, null, Modifier.size(20.dp), tint = Color(0xFFFFC53D))
                                Text("${p.seriesWins}", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                            }
                        }
                    }
                }
            }
            if (pages.size > 1) Row(Modifier.padding(16.dp).clearAndSetSemantics {}, Arrangement.spacedBy(8.dp)) {
                repeat(pages.size) { i ->
                    val width by animateDpAsState(if (i == pager.currentPage) 24.dp else 8.dp, label = "dot")
                    Box(Modifier.size(width, 8.dp).background(if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape))
                }
            }
            BigButton(
                state.rematchHost?.let { stringResource(R.string.game_join_rematch, it) } ?: stringResource(R.string.game_play_again),
                { rematching = true; scope.launch { try { if (!game.rematch()) haptics.performHapticFeedback(HapticFeedbackType.Reject) } finally { rematching = false } } },
                Modifier.fillMaxWidth().padding(24.dp, 0.dp, 24.dp, 24.dp), busy = rematching,
            )
        }
        Confetti("podium", count = 110, seconds = 4f)
    }
}

private enum class PodiumPage { Podium, Awards, Ranking, Series }

@Composable
private fun ListPage(title: String, lines: @Composable () -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
    Text(title, Modifier.fillMaxWidth().padding(bottom = 8.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineMediumEmphasized)
    lines()
}

/** One step of the podium: it grows out of the ground, third place first. */
@Composable
private fun RowScope.Step(state: GameState, e: LeaderboardEntry?, place: Int, height: Dp, wait: Long) {
    if (e == null) return Spacer(Modifier.weight(1f))
    val rise = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(Unit) {
        delay(wait)
        haptics.performHapticFeedback(if (place == 1) HapticFeedbackType.Confirm else HapticFeedbackType.LongPress)
        rise.animateTo(1f, spring(0.55f, 220f))
    }
    val c = MaterialTheme.colorScheme
    val (box, ink) = when (place) { 1 -> c.primary to c.onPrimary; else -> c.surfaceContainerHigh to c.onSurface }
    Column(Modifier.weight(if (place == 1) 1.2f else 1f).graphicsLayer { translationY = size.height * (1 - rise.value); alpha = rise.value.coerceIn(0f, 1f) }, horizontalAlignment = Alignment.CenterHorizontally) {
        PlayerAvatar(e.playerName, state.indexOf(e.playerId), size = if (place == 1) 92.dp else 68.dp, spinning = place == 1)
        Text(e.playerName, Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMediumEmphasized)
        Surface(Modifier.fillMaxWidth().padding(top = 6.dp).height(height), RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomStart = 8.dp, bottomEnd = 8.dp), box, ink) {
            Column(Modifier.padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$place", style = if (place == 1) MaterialTheme.typography.displayLargeEmphasized else MaterialTheme.typography.displaySmallEmphasized)
                Text(e.totalScore.grouped(), maxLines = 1, style = MaterialTheme.typography.titleMediumEmphasized)
            }
        }
    }
}

@Composable
private fun Line(state: GameState, id: String, name: String, rank: Int, end: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$rank", Modifier.width(30.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMediumEmphasized)
        PlayerAvatar(name, state.indexOf(id), size = 44.dp)
        Text(name, Modifier.weight(1f).padding(horizontal = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMediumEmphasized)
        end()
    }

private class Award(val icon: ImageVector, val color: Color, val title: String, val who: String)

@Composable
private fun AwardLine(a: Award) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Icon(a.icon, null, Modifier.size(32.dp), tint = a.color)
    Column {
        Text(a.title, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Text(a.who, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMediumEmphasized)
    }
}

@Composable
private fun awards(s: GameStats): List<Award> {
    @Composable fun time(ms: Double) = stringResource(R.string.seconds_short, answerTime(ms))
    return buildList {
        if (s.closestDate != null) add(Award(Icons.Rounded.CalendarMonth, Color(0xFF3FD9C6), stringResource(R.string.stats_closest_date), s.closestDate.playerName))
        if (s.bestCaption != null) add(Award(Icons.Rounded.RateReview, Color(0xFFFF7AB8), stringResource(R.string.stats_best_caption), "${s.bestCaption.playerName} · “${s.bestCaption.text}”"))
        if (s.longestStreak.streak > 0 && s.longestStreak.playerName != null) add(Award(Icons.Rounded.LocalFireDepartment, Color(0xFFFF8A3D), stringResource(R.string.stats_longest_streak), "${s.longestStreak.playerName} · ${s.longestStreak.streak}"))
        if (s.fastestAnswer.time != null && s.fastestAnswer.playerName != null) add(Award(Icons.Rounded.Bolt, Color(0xFFFFC53D), stringResource(R.string.stats_fastest_answer), "${s.fastestAnswer.playerName} · ${time(s.fastestAnswer.time)}"))
        if (s.masterOfDisguise.fooled > 0 && s.masterOfDisguise.playerName != null) add(Award(Icons.Rounded.TheaterComedy, Color(0xFFB79CFF), stringResource(R.string.stats_master_of_disguise), s.masterOfDisguise.playerName))
        if (s.hardestRound.round != null) add(Award(Icons.Rounded.Psychology, Color(0xFFFF8080), stringResource(R.string.stats_hardest_round), stringResource(R.string.stats_round_number, "${s.hardestRound.round}")))
        if (s.averageTime != null) add(Award(Icons.Rounded.Timer, Color(0xFF5CD6FF), stringResource(R.string.stats_average_time), time(s.averageTime)))
        if (s.worstPlayer.playerName != null && (s.worstPlayer.totalRounds ?: 0) > 0) add(Award(Icons.Rounded.SentimentVeryDissatisfied, Color(0xFF8CE99A), stringResource(R.string.stats_worst_player), s.worstPlayer.playerName))
    }
}
