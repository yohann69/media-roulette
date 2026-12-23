package com.yohann69.mediaroulette.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.yohann69.mediaroulette.R
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val ROW = 44.dp

private data class Dials(val year: Int, val month: Int, val day: Int, val hour: Int) {
    /** What the game exchanges. A day the month doesn't have becomes its last one. */
    fun moment() = "%04d-%02d-%02dT%02d".format(Locale.ROOT, year, month, day.coerceAtMost(YearMonth.of(year, month).lengthOfMonth()), hour)
}

private fun dialsOf(moment: String) = Dials(moment.take(4).toInt(), moment.substring(5, 7).toInt(), moment.substring(8, 10).toInt(), moment.substring(11, 13).toInt())

/** Where the dials start: halfway, so that nobody has far to go. */
fun startingMoment(minYear: Int, maxYear: Int) = Dials((minYear + maxYear + 1) / 2, 6, 15, 12).moment()

/** "9 juin 2024 · 18:00", or just the year if that's all we know. */
@Composable
fun momentText(moment: String?, year: Int?): String? {
    val locale = LocalConfiguration.current.locales[0]
    if (moment == null) return year?.toString()
    return remember(moment, locale) {
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMMd")
        LocalDate.parse(moment.take(10)).format(DateTimeFormatter.ofPattern(pattern, locale)) + " · ${moment.substring(11, 13)}:00"
    }
}

/** Day, month, year and hour, each on its own dial, in the order the player's language writes them. */
@Composable
fun DateDials(minYear: Int, maxYear: Int, moment: String, enabled: Boolean, onChange: (String) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    var at by remember { mutableStateOf(dialsOf(moment)) }
    fun set(next: Dials) { if (next != at) { at = next; onChange(next.moment()) } }
    val years = remember(minYear, maxYear) { (minYear..maxYear).toList() }
    val months = remember(locale) { Month.entries.map { it.getDisplayName(TextStyle.SHORT_STANDALONE, locale) } }
    val order = remember(locale) {
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMd")
        listOf("y", "M", "d").sortedBy { c -> pattern.indexOfFirst { it == c[0] || (c == "M" && it == 'L') } }
    }
    val days = YearMonth.of(at.year, at.month).lengthOfMonth()
    Box(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f), Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(ROW).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
            order.forEach { part ->
                when (part) {
                    "d" -> Dial(stringResource(R.string.game_day), List(days) { "${it + 1}" }, at.day - 1, enabled, Modifier.weight(0.8f)) { set(at.copy(day = it + 1)) }
                    "M" -> Dial(stringResource(R.string.game_month), months, at.month - 1, enabled, Modifier.weight(1.1f)) { set(at.copy(month = it + 1)) }
                    else -> Dial(stringResource(R.string.game_year), years.map { "$it" }, years.indexOf(at.year), enabled, Modifier.weight(1f)) { set(at.copy(year = years[it])) }
                }
            }
            Dial(stringResource(R.string.game_hour), List(24) { "%02d:00".format(Locale.ROOT, it) }, at.hour, enabled, Modifier.weight(1.1f)) { set(at.copy(hour = it)) }
        }
    }
}

/** A list that stops on a value and ticks as the values go by. */
@Composable
private fun Dial(label: String, values: List<String>, start: Int, enabled: Boolean, modifier: Modifier, onPick: (Int) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val list = rememberLazyListState(start.coerceIn(values.indices))
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { ROW.toPx() }
    val centre by remember { derivedStateOf { list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > rowPx / 2) 1 else 0 } }
    val pick by rememberUpdatedState(onPick)
    LaunchedEffect(list) {
        snapshotFlow { centre }.distinctUntilChanged().drop(1).collect {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            pick(it)
        }
    }
    LazyColumn(
        modifier.height(ROW * 3).semantics { contentDescription = label; stateDescription = values.getOrElse(centre) { "" } },
        list, PaddingValues(vertical = ROW), flingBehavior = rememberSnapFlingBehavior(list), userScrollEnabled = enabled,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(values.size) { i ->
            Box(Modifier.fillMaxWidth().height(ROW), Alignment.Center) {
                Text(
                    values[i], maxLines = 1, softWrap = false,
                    color = if (i == centre) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    style = if (i == centre) MaterialTheme.typography.titleLargeEmphasized else MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}
