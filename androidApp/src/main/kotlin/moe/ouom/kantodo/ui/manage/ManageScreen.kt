package moe.ouom.kantodo.ui.manage

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.text.dateText
import moe.ouom.kantodo.text.dayName
import moe.ouom.kantodo.text.monthName
import moe.ouom.kantodo.text.monthYear
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.Appear
import moe.ouom.kantodo.ui.Choice
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Motion
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.Roll
import moe.ouom.kantodo.ui.Swap
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.TaskActions
import moe.ouom.kantodo.ui.TaskRow
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.add.Field
import moe.ouom.kantodo.ui.clockText
import moe.ouom.kantodo.ui.flow
import moe.ouom.kantodo.ui.glass.GlassStyle
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.backdropSource
import moe.ouom.kantodo.ui.glass.glass
import moe.ouom.kantodo.ui.glass.rememberBackdrop
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.segment

private const val OPEN = "open"
private const val REPEATING = "repeating"
private const val UNDATED = "undated"
private const val DONE = "done"

private fun filterName(f: String) = when (f) { OPEN -> str(R.string.filter_open); REPEATING -> str(R.string.filter_repeating); UNDATED -> str(R.string.no_date); DONE -> str(R.string.filter_done); else -> f }

/** 全部任务：搜索、筛选和批量操作。 */
@Composable
fun ManageScreen(
    tasks: List<Task>,
    today: LocalDate,
    actions: TaskActions,
    onBack: () -> Unit,
    onComplete: (List<Task>) -> Unit,
    onMove: (List<Task>) -> Unit,
    onDelete: (List<Task>) -> Unit,
) {
    val page = rememberBackdrop()
    val query = rememberSaveable(saver = TextFieldState.Saver) { TextFieldState() }
    var filter by rememberSaveable { mutableStateOf(OPEN) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    val focus = LocalFocusManager.current
    val words = query.text.toString().trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val tags = remember(tasks) { tasks.filterNot { it.done }.flatMap { it.tags }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { "#" + it.key } }
    // 当前标签已无任务时退回“未完成”
    if (filter.startsWith("#") && filter !in tags) filter = OPEN
    val found = remember(tasks, words, filter) {
        tasks.filter { t ->
            when (filter) {
                OPEN -> !t.done
                REPEATING -> !t.done && t.repeat != null
                UNDATED -> !t.done && t.date == null
                DONE -> t.done
                else -> !t.done && filter.removePrefix("#") in t.tags
            } && words.all { w -> w in t.title.lowercase() || w in t.note.lowercase() || w in t.firstStep.lowercase() || t.tags.any { w.removePrefix("#") in it.lowercase() } }
        }
    }
    val groups = remember(found, today, filter) { group(found, today, filter == DONE) }
    val chosen = found.filter { it.id in picked }
    fun stop() {
        selecting = false
        picked = emptyList()
    }
    BackHandler(selecting) { stop() }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // 键盘高度在布局阶段读取，避免逐帧重组
    val bottom = WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom)

    Box(Modifier.fillMaxSize().background(Palette.Paper)) {
        Column(Modifier.fillMaxSize().backdropSource(page).background(Palette.Paper)) {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 14.dp, top = top + 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Box(Modifier.press(onClick = onBack).semantics { contentDescription = str(R.string.back) }.size(46.dp), Alignment.Center) { IconView(Icon.Back, Palette.Ink, size = 22.dp) }
                Swap(selecting, Modifier.semantics { heading() }, align = Alignment.Center) { on ->
                    if (!on) Text(str(R.string.all_tasks), 18.sp, weight = FontWeight.SemiBold)
                    else Row {
                        Text(str(R.string.selected_before), 18.sp, weight = FontWeight.SemiBold)
                        Roll("${chosen.size}", 18.sp, weight = FontWeight.SemiBold)
                        Text(str(R.string.selected_after), 18.sp, weight = FontWeight.SemiBold)
                    }
                }
                Box(Modifier.press { if (selecting) stop() else selecting = true }.height(46.dp).padding(horizontal = 10.dp), Alignment.Center) {
                    SwapText(if (selecting) str(R.string.cancel) else str(R.string.select), 16.sp, color = Palette.Accent, weight = FontWeight.SemiBold, align = Alignment.Center)
                }
            }
            Field(query, str(R.string.search_hint), Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp), ImeAction.Search) { focus.clearFocus() }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                (listOf(OPEN, REPEATING, UNDATED, DONE) + tags).forEach { f -> Choice(filterName(f), f == filter, height = 38.dp) { filter = f } }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = bottom.add(WindowInsets(bottom = if (selecting) 110.dp else 30.dp)).asPaddingValues()) {
                if (groups.isEmpty()) item(key = "none") { SwapText(if (words.isEmpty()) str(R.string.no_tasks) else str(R.string.not_found), 16.sp, flow().fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), color = Palette.InkMuted, align = Alignment.Center) }
                groups.forEach { (name, list) ->
                    item(key = "head-$name") {
                        Row(flow().fillMaxWidth().padding(start = 24.dp, end = 14.dp, top = 12.dp).height(40.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(name, 17.sp, Modifier.semantics { heading() }, weight = FontWeight.SemiBold)
                            val ids = list.map { it.id }
                            val all = ids.all { it in picked }
                            Box(Modifier.press(enabled = selecting) { picked = if (all) picked - ids.toSet() else (picked + ids).distinct() }.height(40.dp).padding(horizontal = 10.dp), Alignment.Center) {
                                SwapText(if (!selecting) "${list.size}" else if (all) str(R.string.select_none) else str(R.string.select_all), 14.sp, color = if (selecting) Palette.Accent else Palette.InkMuted, weight = if (selecting) FontWeight.SemiBold else FontWeight.Normal, align = Alignment.CenterEnd)
                            }
                        }
                    }
                    itemsIndexed(list, key = { _, t -> t.id }) { i, t ->
                        val flip = { picked = if (t.id in picked) picked - t.id else picked + t.id }
                        val row = if (!selecting) actions else TaskActions({ flip() }, { flip() }, { flip() })
                        val bg by animateColorAsState(if (selecting && t.id in picked) lerp(Palette.Card, Palette.Teal, .10f) else Palette.Card, label = "bg")
                        TaskRow(t, whenText(t, today), row, flow().padding(horizontal = 16.dp).segment(i == 0, i == list.lastIndex, bg, 56.dp), checked = if (selecting) t.id in picked else t.done)
                    }
                }
            }
        }
        Appear(selecting, Modifier.align(Alignment.BottomCenter), enter = fadeIn(Motion.appear) + slideInVertically(Motion.offset) { it }, exit = fadeOut(Motion.vanish) + slideOutVertically(tween(180)) { it / 2 }) {
            Row(
                Modifier.padding(bottom.asPaddingValues()).padding(start = 20.dp, end = 20.dp, bottom = 12.dp).widthIn(max = 460.dp).fillMaxWidth().height(64.dp).glass(page, 32.dp, GlassStyle.Paper, LocalGlassEnabled.current).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val some = chosen.isNotEmpty()
                @Composable
                fun Act(text: String, hot: Boolean = false, block: (List<Task>) -> Unit) = Box(
                    Modifier.weight(1f).press(enabled = some) {
                        block(chosen)
                        stop()
                    }.height(64.dp),
                    Alignment.Center,
                ) {
                    val ink by animateColorAsState(if (!some) Palette.InkMuted else if (hot) Palette.Accent else Palette.Ink, label = "ink")
                    Text(text, 16.sp, color = ink, weight = FontWeight.SemiBold)
                }
                if (filter != DONE) {
                    Act(str(R.string.act_done), block = onComplete)
                    Act(str(R.string.act_date), block = onMove)
                }
                Act(str(R.string.delete), hot = true, block = onDelete)
            }
        }
    }
}

private fun whenText(t: Task, today: LocalDate): String = listOfNotNull(
    t.date?.takeIf { it < today || it > today.plusDays(1) }?.let { dateText(it, today) },
    t.time?.let(::clockText),
).joinToString(" ")

/** 按日期分组，无日期的在最后。 */
private fun group(tasks: List<Task>, today: LocalDate, done: Boolean): List<Pair<String, List<Task>>> {
    if (done) {
        val zone = ZoneId.systemDefault()
        return tasks.sortedByDescending { it.doneAt }.take(500).groupBy { it.doneDate(zone)!! }.map { (d, list) -> dayName(d, today) to list }.merged()
    }
    val sunday = today.plusDays(7L - today.dayOfWeek.value)
    return tasks.sortedWith(compareBy({ it.date ?: LocalDate.MAX }, { it.time ?: LocalTime.MAX }, { -it.priority.ordinal }, { it.createdAt })).groupBy { t ->
        val d = t.date
        when {
            d == null -> str(R.string.no_date)
            d < today -> str(R.string.overdue)
            d == today -> str(R.string.today)
            d == today.plusDays(1) -> str(R.string.tomorrow)
            d <= sunday -> str(R.string.this_week)
            d <= sunday.plusWeeks(1) -> str(R.string.next_week)
            d.year == today.year -> monthName(d)
            else -> monthYear(YearMonth.from(d))
        }
    }.toList()
}

/** 同名日期合并，避免列表键重复。 */
private fun List<Pair<String, List<Task>>>.merged() = groupBy({ it.first }, { it.second }).map { (k, v) -> k to v.flatten() }
