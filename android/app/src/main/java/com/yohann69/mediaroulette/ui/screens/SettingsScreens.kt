package com.yohann69.mediaroulette.ui.screens

import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.yohann69.mediaroulette.data.ChatApp
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PhotoAlbum
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.yohann69.mediaroulette.R
import com.yohann69.mediaroulette.media.Album
import com.yohann69.mediaroulette.ui.LocalApp
import com.yohann69.mediaroulette.ui.Screen
import com.yohann69.mediaroulette.ui.components.*
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onOpen: (Screen) -> Unit, onBack: () -> Unit) = Page(stringResource(R.string.settings_title), onBack) {
    Column(Modifier.padding(20.dp), Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        Link(0, 3, Icons.Rounded.PhotoAlbum, stringResource(R.string.settings_media_sources_title)) { onOpen(Screen.Albums) }
        Link(1, 3, Icons.Rounded.Description, stringResource(R.string.settings_terms)) { onOpen(Screen.Terms) }
        Link(2, 3, Icons.Rounded.Shield, stringResource(R.string.settings_privacy)) { onOpen(Screen.Privacy) }
    }
}

@Composable
private fun Link(index: Int, count: Int, icon: ImageVector, title: String, onClick: () -> Unit) = SegmentedListItem(
    onClick = tap(onClick),
    shapes = ListItemDefaults.segmentedShapes(index, count),
    leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
    trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
    contentPadding = PaddingValues(20.dp),
) { Text(title, style = MaterialTheme.typography.titleMediumEmphasized) }

/** Which albums the game may pick from. Saved at once, on this phone only. */
@Composable
fun AlbumsScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val gate = rememberLibraryGate()
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }
    var albums by remember { mutableStateOf<List<Album>?>(null) }
    var denied by remember { mutableStateOf(false) }
    var excluded by remember { mutableStateOf(app.prefs.excludedAlbums) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(attempt) {
        denied = !gate.allowed()
        if (!denied) albums = app.library.albums()
    }
    var chats by remember { mutableStateOf(app.prefs.allowedChats) }
    val haptics = LocalHapticFeedback.current
    fun toggled(on: Boolean) = haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
    fun allow(chat: ChatApp, on: Boolean) {
        toggled(on)
        chats = if (on) chats + chat else chats - chat
        app.prefs.allowedChats = chats
        app.library.invalidate()
    }
    fun save(next: Set<String>) { excluded = next; app.prefs.excludedAlbums = next }

    Page(stringResource(R.string.albums_title), onBack) {
        val all = albums
        when {
            denied -> Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(24.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.settings_permission_explanation), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                BigButton(stringResource(R.string.settings_grant_permission), { scope.launch { attempt++ } })
            }
            all == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator(Modifier.size(96.dp)) }
            else -> {
                // A chat app that is off hides its albums: one switch is enough.
                val visible = all.filter { it.chat == null || it.chat in chats }.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    itemsIndexed(ChatApp.entries, key = { _, c -> c.name }) { i, chat ->
                        val used = chat in chats
                        SegmentedListItem(
                            checked = used,
                            onCheckedChange = { allow(chat, it) },
                            shapes = ListItemDefaults.segmentedShapes(i, ChatApp.entries.size),
                            leadingContent = { Icon(Icons.AutoMirrored.Rounded.Chat, null, tint = MaterialTheme.colorScheme.primary) },
                            trailingContent = { Switch(used, null, thumbContent = if (used) ({ Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }) else null) },
                            supportingContent = { Text(stringResource(if (used) R.string.albums_chat_folders_used else R.string.albums_chat_folders_excluded)) },
                        ) { Text(chat.name, style = MaterialTheme.typography.titleMediumEmphasized) }
                    }
                    item {
                        Column(Modifier.padding(top = 24.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
                            Text(stringResource(R.string.albums_explanation), style = MaterialTheme.typography.bodyLarge)
                            if (all.size > 10) TextField(
                                query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.albums_search)) },
                                leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = CircleShape,
                                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                            )
                            // Applies to the albums shown: all of them, or the search results.
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(tap { save(excluded - visible.map { it.id }.toSet()) }, ButtonDefaults.shapes()) { Text(stringResource(R.string.albums_use_all)) }
                                TextButton(tap { save(excluded + visible.map { it.id }) }, ButtonDefaults.shapes()) { Text(stringResource(R.string.albums_exclude_all)) }
                            }
                            if (visible.isEmpty()) Text(stringResource(if (all.isEmpty()) R.string.settings_no_albums else R.string.albums_no_results))
                        }
                    }
                    itemsIndexed(visible, key = { _, a -> a.id }) { i, album ->
                        val used = album.id !in excluded
                        SegmentedListItem(
                            checked = used,
                            onCheckedChange = { on -> toggled(on); save(if (on) excluded - album.id else excluded + album.id) },
                            shapes = ListItemDefaults.segmentedShapes(i, visible.size),
                            modifier = Modifier.animateItem(),
                            leadingContent = { AsyncImage(album.cover, null, Modifier.size(56.dp).clip(MaterialTheme.shapes.large), contentScale = ContentScale.Crop, alpha = if (used) 1f else 0.4f) },
                            trailingContent = { Switch(used, null, thumbContent = if (used) ({ Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }) else null) },
                            supportingContent = { Text("${album.count.grouped()} ${stringResource(R.string.settings_items_label)}") },
                        ) { Text(album.title.ifBlank { stringResource(R.string.settings_untitled_album) }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMediumEmphasized) }
                    }
                }
            }
        }
    }
}

@Composable
fun LegalScreen(terms: Boolean, onBack: () -> Unit) {
    val sections = if (terms) listOf(
        R.string.terms_section1_title to R.string.terms_section1_body, R.string.terms_section2_title to R.string.terms_section2_body,
        R.string.terms_section3_title to R.string.terms_section3_body, R.string.terms_section4_title to R.string.terms_section4_body,
        R.string.terms_section5_title to R.string.terms_section5_body,
    ) else listOf(
        R.string.privacy_section1_title to R.string.privacy_section1_body, R.string.privacy_section2_title to R.string.privacy_section2_body,
        R.string.privacy_section3_title to R.string.privacy_section3_body, R.string.privacy_section4_title to R.string.privacy_section4_body,
        R.string.privacy_section5_title to R.string.privacy_section5_body,
    )
    Page(stringResource(if (terms) R.string.terms_title else R.string.privacy_title), onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (terms) R.string.terms_last_updated else R.string.privacy_last_updated), color = MaterialTheme.colorScheme.onSurfaceVariant)
            sections.forEach { (title, body) ->
                Text(stringResource(title), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                Text(stringResource(body), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            }
            Text(stringResource(if (terms) R.string.terms_disclaimer else R.string.privacy_disclaimer), style = MaterialTheme.typography.bodySmall)
        }
    }
}
