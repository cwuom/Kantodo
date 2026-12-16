package moe.ouom.kantodo.ui.stats

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.AppClass
import moe.ouom.kantodo.core.AppShare
import moe.ouom.kantodo.core.DayUse
import moe.ouom.kantodo.core.Period
import moe.ouom.kantodo.core.Usage
import moe.ouom.kantodo.core.UseLimit
import moe.ouom.kantodo.core.UseReport
import moe.ouom.kantodo.core.UseShare
import moe.ouom.kantodo.core.clauses
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.text.dayShort
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.shortDate
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.PrimaryButton
import moe.ouom.kantodo.ui.Reveal
import moe.ouom.kantodo.ui.Roll
import moe.ouom.kantodo.ui.Segmented
import moe.ouom.kantodo.ui.SheetBody
import moe.ouom.kantodo.ui.SheetTitle
import moe.ouom.kantodo.ui.Slide
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.SwitchRow
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.flow
import moe.ouom.kantodo.ui.press

class UseActions(
    val allowed: Boolean,
    val label: (String) -> String,
    val icon: (String, Int) -> Bitmap?,
    /** 应用分类，用户修改优先。 */
    val kind: (String) -> AppClass,
    val onAllow: () -> Unit,
)

internal fun inkOf(k: AppClass): Color = when (k) {
    AppClass.FUN -> Ink.Missed
    AppClass.STUDY -> Ink.OnTime
    AppClass.OTHER -> Ink.Leave
}

private fun percent(part: Int, all: Int): Int = if (all <= 0) 0 else (part * 100.0 / all).roundToInt()

/** 统计页的应用部分：分类占比、每日和各应用用时。 */
internal fun LazyListScope.useSection(b: Board, state: StatsState, settings: Settings, today: LocalDate, swing: Modifier, use: UseActions) {
    if (!use.allowed) item(key = "use-off") {
        Sheet(flow().then(swing).padding(top = 8.dp)) {
            Text(str(R.string.usage_title), 18.sp, weight = FontWeight.SemiBold)
            Text(str(R.string.usage_about), 15.sp, Modifier.padding(top = 6.dp, bottom = 16.dp), color = Palette.InkSoft, line = 1.5.em)
            PrimaryButton(str(R.string.turn_on), onClick = use.onAllow)
        }
    }
    val picked = state.picked
    val r = if (picked != null) b.useOf(picked) else b.use
    if (r.days.isEmpty()) {
        item(key = "use-none") {
            Nothing(if (picked != null) str(R.string.nothing_this_day) else if (use.allowed) str(R.string.usage_none) else str(R.string.usage_off), flow().then(swing))
        }
        return
    }
    val limit = settings.useLimit
    item(key = "use-share") {
        Column(flow().then(swing)) {
            Head(if (picked != null) spell(picked, today) else str(R.string.share_of_time), top = 8.dp)
            ShareCard(r, limit) { state.sheet = StatsSheet.LIMIT }
        }
    }
    if (picked == null && r.days.size > 1 && r.period.days <= 31) item(key = "use-days") {
        Column(flow().then(swing)) {
            Head(str(R.string.daily))
            DaysCard(r.days.asReversed(), today) { state.picked = Period(it, it) }
        }
    }
    item(key = "use-apps") {
        Column(flow().then(swing)) {
            Head(str(R.string.apps))
            AppsCard(r, use, state::retag)
        }
    }
    item(key = "use-how") { UseHow(limit, flow().then(swing)) }
}

/** 分类占比和时长。 */
@Composable
private fun ShareCard(r: UseReport, limit: UseLimit, onLimit: () -> Unit) = Sheet {
    val s = r.share
    val hot = Usage.over(s, limit)
    Share(AppClass.entries.map { s.of(it) to inkOf(it) })
    Row(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        AppClass.entries.forEach { k ->
            Column(Modifier.weight(1f).padding(end = 6.dp).semantics(mergeDescendants = true) {}) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Roll("${percent(s.of(k), s.total)}", 28.sp, color = if (k == AppClass.FUN && hot) HOT else Palette.Ink, weight = FontWeight.SemiBold, line = 1.2.em)
                    Text("%", 15.sp, Modifier.padding(start = 1.dp, bottom = 5.dp), color = if (k == AppClass.FUN && hot) HOT else Palette.InkSoft, weight = FontWeight.Medium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(inkOf(k), RoundedCornerShape(3.dp)))
                    Text(k.label, 14.sp, color = Palette.InkSoft, maxLines = 1, fit = true)
                }
                SwapText(Usage.span(s.of(k)), 13.sp, Modifier.padding(top = 3.dp), color = Palette.InkMuted, maxLines = 1)
            }
        }
    }
    Box(Modifier.padding(top = 16.dp)) { Line() }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        val text = when {
            r.days.size > 1 -> if (r.overDays > 0) qty(R.plurals.over_days, r.overDays) else str(R.string.never_over)
            hot -> str(R.string.too_much_fun)
            else -> str(R.string.not_over)
        }
        SwapText(text, 15.sp, color = if (hot || r.overDays > 0) HOT else Palette.InkSoft, weight = if (hot || r.overDays > 0) FontWeight.Medium else FontWeight.Normal)
        Link(str(R.string.limit_is, limit.percent), onClick = onLimit)
    }
}

/** 单日用时，点击筛选。 */
@Composable
private fun DaysCard(days: List<DayUse>, today: LocalDate, onPick: (LocalDate) -> Unit) = Sheet {
    val most = days.maxOf { it.share.total }.coerceAtLeast(1)
    days.forEach { d ->
        val name = when (d.day) {
            today -> str(R.string.today)
            today.minusDays(1) -> str(R.string.yesterday)
            else -> "${shortDate(d.day)} ${dayShort(d.day.dayOfWeek)}"
        }
        Row(
            Modifier.fillMaxWidth().press(label = str(R.string.only_this_day), depth = .98f) { onPick(d.day) }.heightIn(min = 46.dp)
                .clearAndSetSemantics { contentDescription = clauses(str(R.string.use_day_spoken, name, Usage.span(d.share.total), d.share.percent ?: 0), if (d.over) str(R.string.over_limit) else null) },
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Text(name, 15.sp, Modifier.width(78.dp), color = Palette.InkSoft, maxLines = 1)
            Strip(d.share, d.share.total / most.toFloat(), Modifier.weight(1f).height(10.dp))
            Text("${d.share.percent ?: 0}%", 15.sp, Modifier.width(44.dp), color = if (d.over) HOT else Palette.Ink, weight = FontWeight.Medium, align = TextAlign.End, maxLines = 1)
        }
    }
}

/** 分段时长条。 */
@Composable
private fun Strip(s: UseShare, part: Float, modifier: Modifier) {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ready = true }
    val grow by animateFloatAsState(if (ready) part else 0f, spring(.9f, 140f), label = "strip")
    Canvas(modifier) {
        val all = s.total.coerceAtLeast(1).toFloat()
        val gap = 2.dp.toPx()
        var x = 0f
        AppClass.entries.forEach { k ->
            val w = size.width * grow * s.of(k) / all
            if (w > gap + 1f) drawRoundRect(inkOf(k), Offset(x, 0f), Size(w - gap, size.height), CornerRadius(minOf(size.height, w) / 2))
            x += w
        }
    }
}

private const val FIRST = 8

/** 单个应用的用时，点击修改分类。 */
@Composable
private fun AppsCard(r: UseReport, use: UseActions, onPick: (String) -> Unit) = Sheet {
    var all by rememberSaveable { mutableStateOf(false) }
    val top = r.apps.firstOrNull()?.seconds?.coerceAtLeast(1) ?: 1
    val total = r.share.total
    r.apps.take(FIRST).forEach { AppRow(it, top, total, use, onPick) }
    val rest = r.apps.drop(FIRST)
    if (rest.isNotEmpty()) {
        Reveal(all) { Column { rest.forEach { AppRow(it, top, total, use, onPick) } } }
        Row(Modifier.press(depth = .98f) { all = !all }.heightIn(min = 44.dp).padding(top = 4.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            val turn by animateFloatAsState(if (all) 180f else 0f, spring(.8f, 400f), label = "turn")
            Text(if (all) str(R.string.collapse) else qty(R.plurals.rest_apps, rest.size), 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
            IconView(Icon.Down, Palette.InkMuted, Modifier.graphicsLayer { rotationZ = turn }, 13.dp)
        }
    }
}

@Composable
private fun AppRow(a: AppShare, top: Int, total: Int, use: UseActions, onPick: (String) -> Unit) {
    val name = remember(a.app) { use.label(a.app) }
    Row(
        Modifier.fillMaxWidth().press(label = str(R.string.change_class), depth = .98f) { onPick(a.app) }.padding(vertical = 10.dp)
            .clearAndSetSemantics { contentDescription = clauses(name, a.kind.label, Usage.span(a.seconds), "${percent(a.seconds, total)}%") },
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        AppIcon(a.app, name, use, 38.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                Text(name, 16.sp, Modifier.weight(1f), maxLines = 1)
                SwapText(Usage.span(a.seconds), 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium, maxLines = 1)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Bar(a.seconds / top.toFloat(), inkOf(a.kind), Modifier.weight(1f).height(6.dp))
                Text("${percent(a.seconds, total)}%", 13.sp, Modifier.width(34.dp), color = Palette.InkMuted, align = TextAlign.End, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Bar(part: Float, color: Color, modifier: Modifier) {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ready = true }
    val w by animateFloatAsState(if (ready) part else 0f, spring(.9f, 140f), label = "bar")
    Canvas(modifier) {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(Palette.Ink.copy(alpha = .06f), cornerRadius = round)
        drawRoundRect(color, size = Size((size.width * w).coerceAtLeast(size.height), size.height), cornerRadius = round)
    }
}

/** 应用图标，已卸载的显示首字。 */
@Composable
internal fun AppIcon(app: String, name: String, use: UseActions, size: Dp) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(null, app, px) { value = withContext(Dispatchers.IO) { runCatching { use.icon(app, px)?.asImageBitmap() }.getOrNull() } }
    val b = bitmap
    if (b != null) Image(b, null, Modifier.size(size))
    else Box(Modifier.size(size).background(Palette.Ink.copy(alpha = .06f), RoundedCornerShape(size * .28f)), Alignment.Center) {
        Text(name.take(1).uppercase(), 15.sp, color = Palette.InkMuted, weight = FontWeight.Medium)
    }
}

@Composable
private fun UseHow(limit: UseLimit, modifier: Modifier) = Column(modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp)) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.press(depth = .98f) { open = !open }.heightIn(min = 44.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        val turn by animateFloatAsState(if (open) 180f else 0f, spring(.8f, 400f), label = "turn")
        Text(str(R.string.how_counted), 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
        IconView(Icon.Down, Palette.InkMuted, Modifier.graphicsLayer { rotationZ = turn }, 13.dp)
    }
    Reveal(open) {
        Text(
            str(R.string.usage_how_1) +
                str(R.string.usage_how_2, limit.percent, limit.floorMin) +
                str(R.string.usage_how_3),
            14.sp, Modifier.padding(top = 4.dp), color = Palette.InkMuted, line = 1.6.em,
        )
    }
}

/** 娱乐上限和提醒。 */
@Composable
internal fun LimitSheet(settings: Settings, onChange: ((Settings) -> Settings) -> Unit) = SheetBody {
    SheetTitle(str(R.string.fun_limit))
    Row(Modifier.fillMaxWidth(), Arrangement.Center) {
        Roll("${settings.funLimit}", 64.sp, Modifier.alignByBaseline(), weight = FontWeight.SemiBold, line = 1.1.em)
        Text("%", 22.sp, Modifier.alignByBaseline().padding(start = 4.dp), color = Palette.InkSoft, weight = FontWeight.Medium)
    }
    Slide(settings.funLimit, 20..80, str(R.string.fun_limit_spoken, settings.funLimit), step = 5) { v -> onChange { it.copy(funLimit = v) } }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(str(R.string.fun_floor), 16.sp)
        SwapText(Usage.span(settings.funFloor * 60), 16.sp, color = Palette.InkSoft)
    }
    Slide(settings.funFloor.coerceIn(30, 180), 30..180, str(R.string.fun_floor_spoken, settings.funFloor), step = 15) { v -> onChange { it.copy(funFloor = v) } }
    SwitchRow(str(R.string.warn_over), str(R.string.warn_over_about), settings.funWarn, icon = Icon.Bell) { v -> onChange { it.copy(funWarn = v) } }
}

/** 修改应用分类。 */
@Composable
internal fun AppSheet(app: String, use: UseActions, settings: Settings, onChange: ((Settings) -> Settings) -> Unit) = SheetBody {
    val name = remember(app) { use.label(app) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        AppIcon(app, name, use, 44.dp)
        Text(name, 24.sp, Modifier.weight(1f), weight = FontWeight.SemiBold, maxLines = 2)
    }
    val now = settings.kinds[app] ?: remember(app) { use.kind(app) }
    Segmented(AppClass.entries.map { it to it.label }, now, height = 46.dp) { k -> onChange { it.copy(kinds = it.kinds + (app to k)) } }
    Text(str(R.string.class_about), 15.sp, color = Palette.InkSoft, line = 1.5.em)
}
