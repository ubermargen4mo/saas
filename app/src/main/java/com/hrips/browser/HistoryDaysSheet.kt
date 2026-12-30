package com.hrips.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/** Дни одного месяца. [title] = null у верхнего ряда, где «Все дни», «Сегодня» и «Вчера». */
internal class DaySection(val title: String?, val days: List<VisitDay>)

private fun localDate(day: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(day).atZone(zone).toLocalDate()

/** Сегодня и вчера отдельно, остальные по месяцам. Год пишется, только если он не текущий. */
internal fun daySections(days: List<VisitDay>, today: Long, locale: Locale = Locale.getDefault(), zone: ZoneId = ZoneId.systemDefault()): List<DaySection> {
    val now = localDate(today, zone)
    val (near, rest) = days.partition { localDate(it.start, zone) >= now.minusDays(1) }
    val months = rest.groupBy { day -> localDate(day.start, zone).withDayOfMonth(1) }
    return listOf(DaySection(null, near)) + months.map { (month, list) ->
        val name = month.format(DateTimeFormatter.ofPattern(if (month.year == now.year) "LLLL" else "LLLL yyyy", locale))
        DaySection(name.replaceFirstChar { it.titlecase(locale) }, list)
    }
}

/** Телефон: история и загрузки по дням. Дни пилюлями в шторке, выбранный день остаётся пилюлей над списком. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DaysSheet(
    title: String,
    days: List<VisitDay>,
    selected: Long?,
    today: Long,
    /** «2 страницы», «5 файлов»: для чтения вслух. */
    amount: (Int) -> String,
    onSelect: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val locale = Locale.getDefault()
    val sections = remember(days, today, locale) { daySections(days, today, locale, zone) }
    val short = remember(locale) { DateTimeFormatter.ofPattern("d, EEE", locale) }
    val full = remember(locale) { DateTimeFormatter.ofPattern("d MMMM, EEEE", locale) }
    val now = remember(today) { localDate(today, zone) }
    fun pick(day: Long?) {
        onSelect(day)
        scope.launch { state.hide() }.invokeOnCompletion { onDismiss() }
    }

    HripsSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                title, Modifier.padding(start = 22.dp, end = 22.dp, bottom = 12.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            LazyVerticalGrid(
                // При крупном шрифте колонок становится меньше, дата не обрезается.
                GridCells.Adaptive(104.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
                Modifier.heightIn(max = 480.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "all") { DayPill("Все дни", null, selected == null, "Все дни") { pick(null) } }
                sections.forEach { section ->
                    section.title?.let { title ->
                        item(key = title, span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                title, Modifier.padding(start = 6.dp, top = 12.dp).semantics { heading() },
                                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    items(section.days, key = { it.start }) { day ->
                        val date = localDate(day.start, zone)
                        val near = when (date) { now -> "Сегодня"; now.minusDays(1) -> "Вчера"; else -> null }
                        DayPill(
                            near ?: date.format(short), day.count, selected == day.start,
                            "${near ?: date.format(full)}, ${amount(day.count)}",
                        ) { pick(day.start) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayPill(label: String, count: Int?, selected: Boolean, description: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) cs.primary else menuTint(cs),
        contentColor = if (selected) cs.onPrimary else cs.onSurface,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
            role = Role.Button
            this.selected = selected
            contentDescription = description
        },
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Text(label, Modifier.weight(1f, fill = false), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            if (count != null) {
                Text(
                    count.toString(), maxLines = 1, style = MaterialTheme.typography.labelMedium,
                    color = if (selected) cs.onPrimary.copy(alpha = 0.8f) else cs.onSurfaceVariant,
                )
            }
        }
    }
}

/** Выбранный день над списком: нажатие меняет день, крестик возвращает весь список. */
@Composable
internal fun PickedDayPill(label: String, onOpen: () -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth().padding(top = 8.dp)) {
        Surface(onClick = onOpen, shape = CircleShape, color = cs.primaryContainer, contentColor = cs.onPrimaryContainer) {
            Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(HripsIcons.Calendar, null, Modifier.size(18.dp))
                Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = onClear, modifier = Modifier.size(44.dp)) { Icon(HripsIcons.Close, "Показать все дни", Modifier.size(18.dp)) }
            }
        }
    }
}
