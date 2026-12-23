package com.yohann69.mediaroulette.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.media.LibraryItem
import com.yohann69.mediaroulette.media.MediaKind
import com.yohann69.mediaroulette.net.GameSettings
import com.yohann69.mediaroulette.ui.GameMode
import com.yohann69.mediaroulette.ui.LocalApp
import com.yohann69.mediaroulette.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val PER_KIND = 20

/** Random picks from our gallery: take them all, or draw them all again. Tap one to look closer. */
@Composable
fun SelectionScreen(settings: GameSettings, onReady: (List<LibraryItem>) -> Unit, onLeave: () -> Unit) {
    val library = LocalApp.current.library
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val mode = GameMode.of(settings)
    // Mix: photos first, then videos.
    val steps = remember(mode) { mode.needs.keys.toList() }
    var step by remember { mutableIntStateOf(0) }
    val kind = steps[step]
    val kept = remember { mutableStateListOf<LibraryItem>() }
    val items = remember { mutableStateListOf<LibraryItem>() }
    /** Everything shown so far: a new draw starts with what we haven't seen. */
    val seen = remember { HashSet<android.net.Uri>() }
    var loading by remember { mutableStateOf(true) }
    var preview by remember { mutableStateOf<LibraryItem?>(null) }

    suspend fun draw() {
        loading = true
        val next = library.random(kind, PER_KIND, seen)
        seen += next.map { it.uri }
        if (items.size == next.size) next.forEachIndexed { i, item -> items[i] = item; haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick); delay(25) } // One by one, like cards.
        else { items.clear(); items += next }
        loading = false
    }
    fun ready() {
        if (loading || items.isEmpty()) return
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        kept += items
        if (step < steps.lastIndex) step++ else onReady(kept.toList())
    }
    LaunchedEffect(step) { items.clear(); draw() }

    Box(Modifier.fillMaxSize()) {
        BackHandler(preview != null) { preview = null }
        Page(
            stringResource(R.string.selection_title), onLeave, backIcon = Icons.Rounded.Close,
            footer = {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton(
                        stringResource(R.string.selection_reroll), { if (!loading) scope.launch { draw() } }, Modifier.weight(1f),
                        icon = Icons.Rounded.Shuffle, colors = quietButton(),
                    )
                    BigButton(
                        stringResource(R.string.selection_ready) + if (steps.size > 1) " · ${step + 1}/${steps.size}" else "",
                        ::ready, Modifier.weight(1f), enabled = !loading && items.isNotEmpty(),
                    )
                }
            },
        ) {
            Text(stringResource(R.string.selection_hide_hint), Modifier.fillMaxWidth().padding(20.dp, 0.dp, 20.dp, 12.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            if (items.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) {
                LoadingIndicator(Modifier.size(96.dp))
            }
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(items) { item -> Tile(item) { preview = item } }
            }
        }
        AnimatedVisibility(preview != null, enter = fadeIn() + scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec(), 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) {
            var shown by remember { mutableStateOf(preview) }
            if (preview != null) shown = preview
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.88f)).clickable(onClick = tap { preview = null }).safeDrawingPadding().padding(20.dp), Alignment.Center) {
                shown?.let { AsyncImage(it.uri, null, Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)), contentScale = ContentScale.Fit) }
                RoundIcon(Icons.Rounded.Close, stringResource(R.string.common_close), { preview = null }, Modifier.align(Alignment.TopEnd))
            }
        }
    }
}

@Composable
private fun Tile(item: LibraryItem, onTap: () -> Unit) {
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val hint = stringResource(R.string.selection_item_hint)
    AnimatedContent(item, transitionSpec = { (scaleIn(spec, 0.4f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut()) }, label = "tile") { shown ->
        Box(
            Modifier.aspectRatio(1f).clip(MaterialTheme.shapes.largeIncreased).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable(onClickLabel = hint, onClick = tap(onTap)),
        ) {
            AsyncImage(shown.uri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (shown.kind == MediaKind.Video) Row(
                Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp), tint = Color.White)
                Text(android.text.format.DateUtils.formatElapsedTime(shown.durationMs / 1000), color = Color.White, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
            }
        }
    }
}
