package com.yohann69.mediaroulette.ui.screens

import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableIntStateOf
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.game.GameState
import com.yohann69.mediaroulette.game.SyncStage
import com.yohann69.mediaroulette.net.GameSettings
import com.yohann69.mediaroulette.net.RoomPlayer
import com.yohann69.mediaroulette.ui.GameMode
import com.yohann69.mediaroulette.ui.LocalApp
import com.yohann69.mediaroulette.ui.components.*

@Composable
fun LobbyScreen(state: GameState) {
    val game = LocalApp.current.game
    val room = state.room ?: return
    var leaving by remember { mutableStateOf(false) }
    var kicking by remember { mutableStateOf<RoomPlayer?>(null) }
    var tooFew by remember { mutableStateOf(false) }
    val gate = rememberLibraryGate()
    val mode = GameMode.of(room.settings)
    BackHandler { leaving = true }

    // Someone who joined only learns the mode here: without enough media, they can't play it.
    val library = LocalApp.current.library
    val choosing = state.me?.state == "selecting" && state.preparing == null
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(choosing) {
        if (!choosing) return@LaunchedEffect
        if (tries == 0 && !gate.hasEnough(mode)) return@LaunchedEffect game.leave()
        // Blind mode: drawn at random and never shown, so the photos are a surprise for everyone.
        if (mode == GameMode.Blind) {
            if (tries++ > 0) delay(2000)
            game.confirmSelection(mode.needs.keys.flatMap { library.random(it, PER_KIND) })
        }
    }
    AnimatedContent(choosing && mode != GameMode.Blind, label = "lobby") { select ->
        if (select) SelectionScreen(room.settings, onReady = game::confirmSelection) { leaving = true }
        else Waiting(state, onLeave = { leaving = true }, onKick = { kicking = it }) {
            if (room.players.sumOf { it.mediaCount } < room.settings.rounds) tooFew = true else game.start()
        }
    }

    if (leaving) InfoDialog(
        Icons.AutoMirrored.Rounded.Logout, stringResource(R.string.lobby_exit_warning_title),
        stringResource(if (state.isHost && room.players.size > 1) R.string.lobby_exit_warning_host_message else R.string.lobby_exit_warning_message),
        onDismiss = { leaving = false }, confirm = stringResource(R.string.lobby_confirm_leave), onConfirm = { leaving = false; game.leave() },
        cancel = stringResource(R.string.lobby_stay_in_game),
    )
    kicking?.let { p ->
        InfoDialog(
            Icons.Rounded.PersonRemove, stringResource(R.string.lobby_remove_player_title, p.name), stringResource(R.string.lobby_remove_player_message),
            onDismiss = { kicking = null }, confirm = stringResource(R.string.lobby_remove), onConfirm = { game.kick(p.id); kicking = null },
            cancel = stringResource(R.string.common_cancel),
        )
    }
    if (tooFew) {
        val total = room.players.sumOf { it.mediaCount }
        InfoDialog(
            Icons.Rounded.PhotoLibrary, stringResource(R.string.warning_insufficient_media),
            stringResource(R.string.warning_not_enough_media_banner, "$total", "${room.settings.rounds}"),
            onDismiss = { tooFew = false }, confirm = stringResource(R.string.warning_proceed_reduce_rounds), onConfirm = { tooFew = false; game.start(total) },
            cancel = stringResource(R.string.warning_wait_for_more_players),
        )
    }
}

@Composable
private fun Waiting(state: GameState, onLeave: () -> Unit, onKick: (RoomPlayer) -> Unit, onStart: () -> Unit) {
    val room = state.room ?: return
    var inviting by remember { mutableStateOf(false) }
    if (inviting) return InviteScreen(room.pin) { inviting = false }
    val canStart = room.players.size >= 2 && room.players.all { it.state == "ready" && it.hasRoomKey }
    val canKick = state.isHost && state.sync == null
    Page(
        stringResource(GameMode.of(room.settings).title), onLeave, backIcon = Icons.Rounded.Close,
        footer = {
            val sync = state.sync
            val host = room.players.find { it.isHost }?.name.orEmpty()
            when {
                sync != null -> Status(stringResource(when (sync) {
                    SyncStage.Preparing -> R.string.lobby_preparing_game
                    SyncStage.Downloading -> R.string.lobby_syncing_media
                    SyncStage.WaitingForOthers -> R.string.lobby_waiting_for_others
                    SyncStage.Ready -> R.string.lobby_all_ready
                }), state.syncProgress.takeIf { sync == SyncStage.Preparing })
                state.preparing != null -> Status(stringResource(if (room.settings.blindMode) R.string.selection_blind_mode_message else R.string.lobby_compressing_media), state.preparing)
                room.gameState == "syncing" -> Status(stringResource(R.string.lobby_preparing_game), null)
                state.isHost && canStart -> BigButton(stringResource(R.string.lobby_start_game), onStart, Modifier.fillMaxWidth())
                else -> Status(
                    if (room.players.size < 2) stringResource(R.string.waiting_players)
                    else if (state.isHost) stringResource(R.string.lobby_waiting_for_others)
                    else stringResource(R.string.lobby_waiting_for_host, host), null,
                )
            }
        },
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Pin(room.pin)
            Button(tap { inviting = true }, ButtonDefaults.shapes(), colors = quietButton()) {
                Icon(Icons.Rounded.QrCode2, null, Modifier.padding(end = 8.dp).size(20.dp))
                Text(stringResource(R.string.invite), style = MaterialTheme.typography.labelLargeEmphasized)
            }
            FlowRow(Modifier.fillMaxWidth().padding(top = 48.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(24.dp)) {
                room.players.forEachIndexed { i, p -> Seat(p, i, if (canKick && p.id != state.myId) ({ onKick(p) }) else null) }
            }
        }
    }
}

@Composable
private fun Pin(pin: String) = Text(
    "${pin.take(3)} ${pin.drop(3)}", Modifier.semantics { contentDescription = "PIN " + pin.toList().joinToString(" ") },
    style = MaterialTheme.typography.displayMediumEmphasized, maxLines = 1,
)

@Composable
private fun Status(text: String, progress: Float?) = Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    val width = Modifier.width(160.dp)
    if (progress != null) LinearWavyProgressIndicator({ progress }, width) else LinearWavyProgressIndicator(width)
}

/** The QR code to show around, or a link to send. */
@Composable
private fun InviteScreen(pin: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val url = LocalApp.current.game.inviteUrl ?: return onBack()
    val invitation = stringResource(R.string.invite_text, pin, url)
    BackHandler(onBack = onBack)
    Page(null, onBack, footer = {
        BigButton(stringResource(R.string.invite), {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, invitation), null))
        }, Modifier.fillMaxWidth(), Icons.Rounded.Share)
    }) {
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(32.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            QrCode(url, Modifier.size(280.dp))
            Pin(pin)
        }
    }
}

/** A QR code with round dots, always dark on white so every camera reads it. */
@Composable
private fun QrCode(text: String, modifier: Modifier) {
    val matrix = remember(text) { Encoder.encode(text, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix }
    Surface(modifier, MaterialTheme.shapes.extraLarge, Color.White) {
        Canvas(Modifier.padding(12.dp).fillMaxSize()) {
            val n = matrix.width
            val cell = size.width / n
            val ink = Color(0xFF160D3A)
            fun finder(x: Int, y: Int) = (x < 7 && y < 7) || (x >= n - 7 && y < 7) || (x < 7 && y >= n - 7)
            for (y in 0 until n) for (x in 0 until n) if (matrix[x, y].toInt() == 1 && !finder(x, y)) drawCircle(ink, cell * 0.48f, Offset((x + 0.5f) * cell, (y + 0.5f) * cell))
            for ((x, y) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
                val at = Offset(x * cell, y * cell)
                drawRoundRect(ink, at, Size(7 * cell, 7 * cell), CornerRadius(2.2f * cell))
                drawRoundRect(Color.White, at + Offset(cell, cell), Size(5 * cell, 5 * cell), CornerRadius(1.5f * cell))
                drawRoundRect(ink, at + Offset(2 * cell, 2 * cell), Size(3 * cell, 3 * cell), CornerRadius(1f * cell))
            }
        }
    }
}

/** A player around the table: turning while they choose, still and ticked once ready. */
@Composable
private fun Seat(p: RoomPlayer, index: Int, onKick: (() -> Unit)?) {
    val ready = p.state == "ready"
    val remove = stringResource(R.string.lobby_remove_player, p.name)
    val status = stringResource(if (!p.connected) R.string.reconnecting else if (ready) R.string.selection_ready else R.string.lobby_waiting_for_others)
    Column(
        Modifier.width(88.dp).clip(MaterialTheme.shapes.extraLarge)
            .then(if (onKick != null) Modifier.clickable(onClickLabel = remove, onClick = tap(onKick)) else Modifier)
            .semantics(mergeDescendants = true) { stateDescription = status },
        Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
    ) {
        Box {
            PlayerAvatar(p.name, index, Modifier.alpha(if (ready && p.connected) 1f else 0.4f), 72.dp, spinning = !ready)
            if (!p.connected) Icon(Icons.Rounded.CloudOff, null, Modifier.align(Alignment.Center), tint = MaterialTheme.colorScheme.error)
        }
        Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmallEmphasized)
    }
}
