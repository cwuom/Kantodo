package moe.ouom.kantodo.ui.add

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalDateTime
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.AlertKind
import moe.ouom.kantodo.core.AlertPlan
import moe.ouom.kantodo.core.DayHint
import moe.ouom.kantodo.core.Draft
import moe.ouom.kantodo.core.Field
import moe.ouom.kantodo.core.Hit
import moe.ouom.kantodo.core.HitKind
import moe.ouom.kantodo.core.Lead
import moe.ouom.kantodo.core.MAX_MUST_PER_DAY
import moe.ouom.kantodo.core.Pick
import moe.ouom.kantodo.core.Planner
import moe.ouom.kantodo.core.Priority
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.clauses
import moe.ouom.kantodo.core.listing
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.text.dayName
import moe.ouom.kantodo.text.monthDay
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Motion
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.PrimaryButton
import moe.ouom.kantodo.ui.Reveal
import moe.ouom.kantodo.ui.RevealValue
import moe.ouom.kantodo.ui.SheetBody
import moe.ouom.kantodo.ui.SheetTitle
import moe.ouom.kantodo.ui.SoftButton
import moe.ouom.kantodo.ui.Swap
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.bleed
import moe.ouom.kantodo.ui.clockText
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.rememberLast
import moe.ouom.kantodo.ui.spanText
import moe.ouom.kantodo.ui.textStyle
import moe.ouom.kantodo.ui.usualText

/** 工具栏项。有 [field] 的可以单独清空。 */
private enum class Tool(@param:StringRes private val name_: Int, val field: Field?) {
    DATE(R.string.field_date, Field.DATE), TIME(R.string.field_time, Field.TIME), REPEAT(R.string.field_repeat, Field.REPEAT), ALERTS(R.string.field_alerts, Field.ALERTS), MUST(R.string.must_do, Field.MUST),
    DURATION(R.string.field_duration, Field.DURATION), STEP(R.string.field_step, null), NOTE(R.string.field_note, null), TAGS(R.string.field_tags, Field.TAGS), PRIORITY(R.string.field_priority, Field.PRIORITY);

    val label: String get() = str(name_)
    val panel: Boolean get() = this.field != null && this != MUST
}

/** 添加和编辑任务。识别结果在原文中高亮并列为标签，也可从工具栏手动设置。 */
@Composable
fun TaskSheet(
    start: Draft,
    tasks: List<Task>,
    now: LocalDateTime,
    settings: Settings,
    onDraft: (Draft) -> Unit,
    onSave: (Draft, another: Boolean) -> Unit,
    onSplit: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val sleep = settings.sleep
    val today = now.toLocalDate()
    val old = start.base
    val text = remember { TextFieldState(start.text) }
    val step = remember { TextFieldState(start.step) }
    val note = remember { TextFieldState(start.note) }
    var draft by remember { mutableStateOf(start) }
    var tool by remember { mutableStateOf<Tool?>(null) }
    var showStep by remember { mutableStateOf(start.step.isNotEmpty()) }
    var showNote by remember { mutableStateOf(start.note.isNotEmpty()) }
    val clock by rememberUpdatedState(now)
    val report by rememberUpdatedState(onDraft)
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val titleFocus = remember { FocusRequester() }
    val stepFocus = remember { FocusRequester() }
    val noteFocus = remember { FocusRequester() }

    fun latest() = draft.type(text.text.toString(), clock, sleep).copy(step = step.text.toString(), note = note.text.toString())
    fun change(block: (Draft) -> Draft) {
        draft = block(latest())
        report(draft)
    }
    LaunchedEffect(Unit) {
        snapshotFlow { Triple(text.text.toString(), step.text.toString(), note.text.toString()) }.collect { change { it } }
    }
    LaunchedEffect(Unit) { if (old == null) titleFocus.requestFocus() }

    val parsed = remember(draft.text, draft.ignored, now) { draft.parse(now, sleep) }
    val task = remember(draft, now) { draft.resolve(now, sleep, old?.id ?: "new") }
    val day = task.date ?: today
    val canMust = Planner.canAddMust(tasks, day, old?.id)
    val ready = task.title.isNotBlank()
    fun save(another: Boolean) {
        val d = latest()
        if (d.resolve(clock, sleep).title.isBlank()) return
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        onSave(if (canMust) d else d.copy(must = Pick(false)), another)
        if (another) {
            draft = Draft()
            listOf(text, step, note).forEach { it.clearText() }
            tool = null
            showStep = false
            showNote = false
            titleFocus.requestFocus()
            keyboard?.show()
        }
    }
    fun open(t: Tool) {
        when (t) {
            Tool.MUST -> if (task.must) change { it.clear(Field.MUST, clock, sleep) } else if (canMust) change { it.copy(must = Pick(true)) }
            Tool.STEP -> {
                showStep = true
                tool = t
            }
            Tool.NOTE -> {
                showNote = true
                tool = t
            }
            else -> {
                tool = if (tool == t) null else t
                // 选择面板占用键盘的位置
                if (tool != null) {
                    focusManager.clearFocus()
                    keyboard?.hide()
                }
            }
        }
    }

    SheetBody(
        gap = Arrangement.Top,
        footer = {
            Toolbar(tool, task, canMust, ::open)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                if (old == null) SoftButton(str(R.string.add_another), enabled = ready) { save(true) }
                PrimaryButton(if (old == null) str(R.string.add) else str(R.string.save), Modifier.weight(1f), ready) { save(false) }
            }
        },
    ) {
        if (old != null) Box(Modifier.padding(bottom = 14.dp)) {
            SheetTitle(str(R.string.edit_task)) {
                Box(Modifier.height(44.dp).press(onClick = onDelete).padding(horizontal = 6.dp), Alignment.Center) { Text(str(R.string.delete), 16.sp, color = Palette.Accent, weight = FontWeight.Medium) }
            }
        }
        // 在这里改时间是永久修改，需要提示
        old?.let(::usualText)?.let { Text(str(R.string.changed_today, it), 14.sp, Modifier.padding(bottom = 12.dp), color = Palette.InkSoft) }
        TitleField(text, parsed.hits, Modifier.focusRequester(titleFocus), onFocus = { tool = null }, onDone = { save(false) })
        val lines = draft.text.lines().count { it.isNotBlank() }
        RevealValue(lines.takeIf { old == null && it > 1 }) { Offer(qty(R.plurals.looks_like_many, it), str(R.string.split_up)) { onSplit(text.text.toString()) } }
        val several = draft.resolveAll(now, sleep).mapNotNull { it.time }
        RevealValue(several.takeIf { it.size > 1 }) { Text(qty(R.plurals.one_per_time, it.size) + " · " + listing(it.map(::clockText)), 14.sp, Modifier.padding(top = 12.dp, start = 4.dp), color = Palette.InkSoft) }
        val hint = if (old == null && draft.repeat == null && lines <= 1) DayHint.of(task.title, task.repeat) else null
        RevealValue(hint) { h -> Offer(h.ask, h.action) { change { it.copy(repeat = Pick(h.repeat)) } } }
        Values(task, draft, today, onOpen = ::open, onClear = { f -> change { it.clear(f, clock, sleep) } })
        // 预览放在选项上方，避免被挤出屏幕
        val explain = @Composable { Explain(task, tasks, now, settings, ready, wantsMust = task.must && !canMust, alerts = tool != Tool.REPEAT) }
        Reveal(tool == Tool.REPEAT) { explain() }
        // 面板之间直接切换，全部关闭才收起
        RevealValue(tool?.takeIf { it.panel }) { panel ->
            Swap(panel, Modifier.fillMaxWidth().padding(top = 14.dp), forward = { a, b -> b > a }) { shown ->
                when (shown) {
                    Tool.DATE -> DatePicker(task.date, today, { d -> tasks.count { !it.done && it.date == d } }) { d ->
                        change { if (d == null) it.clear(Field.DATE, clock, sleep) else it.copy(date = Pick(d)) }
                    }
                    Tool.TIME -> TimePicker(task.time) { t -> change { if (t == null) it.clear(Field.TIME, clock, sleep) else it.copy(time = Pick(t)) } }
                    Tool.REPEAT -> RepeatPicker(task.repeat, task.date ?: today) { r -> change { if (r == null) it.clear(Field.REPEAT, clock, sleep) else it.copy(repeat = Pick(r)) } }
                    Tool.ALERTS -> AlertPicker(task) { a -> change { it.copy(alerts = Pick(a)) } }
                    Tool.DURATION -> DurationPicker(task.durationMin) { m -> change { if (m == null) it.clear(Field.DURATION, clock, sleep) else it.copy(duration = Pick(m)) } }
                    Tool.TAGS -> TagPicker(task.tags, remember(tasks) { tasks.flatMap { it.tags }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }) { t -> change { it.copy(tags = Pick(t)) } }
                    Tool.PRIORITY -> PriorityPicker(task.priority) { p -> change { it.copy(priority = Pick(p)) } }
                    else -> Unit
                }
            }
        }
        Reveal(showStep) {
            Field(step, str(R.string.step_hint), Modifier.padding(top = 14.dp).focusRequester(stepFocus), ImeAction.Done) { save(false) }
            LaunchedEffect(tool == Tool.STEP) { if (tool == Tool.STEP) stepFocus.requestFocus() }
        }
        Reveal(showNote) {
            Field(note, str(R.string.field_note), Modifier.padding(top = 14.dp).focusRequester(noteFocus), ImeAction.Default, lines = 4)
            LaunchedEffect(tool == Tool.NOTE) { if (tool == Tool.NOTE) noteFocus.requestFocus() }
        }
        Reveal(tool != Tool.REPEAT) { explain() }
    }
}

@Composable
private fun Offer(text: String, action: String, onClick: () -> Unit) = Row(
    Modifier.padding(top = 14.dp).fillMaxWidth().press(depth = .98f, onClick = onClick).background(Palette.Teal.copy(alpha = .11f), RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
    Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    SwapText(text, 15.sp)
    SwapText(action, 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold)
}

/** 识别出的词语的底色。 */
@Composable
private fun TitleField(state: TextFieldState, hits: List<Hit>, modifier: Modifier, onFocus: () -> Unit, onDone: () -> Unit) {
    var layout by remember { mutableStateOf<(() -> TextLayoutResult?)?>(null) }
    BasicTextField(
        state,
        modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus() },
        textStyle = textStyle(20.sp, weight = FontWeight.Medium, line = 1.5.em),
        lineLimits = TextFieldLineLimits.MultiLine(1, 5),
        cursorBrush = SolidColor(Palette.Accent),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        onKeyboardAction = { onDone() },
        onTextLayout = { result -> layout = result },
        decorator = { inner ->
            Row(
                Modifier.heightIn(min = 56.dp).background(Color.White.copy(alpha = .72f), RoundedCornerShape(22.dp)).border(1.5.dp, Palette.Teal, RoundedCornerShape(22.dp)).padding(start = 18.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.weight(1f).padding(vertical = 12.dp).drawBehind {
                        val result = layout?.invoke() ?: return@drawBehind
                        val length = result.layoutInput.text.length
                        hits.forEach { h ->
                            if (h.range.last >= length) return@forEach
                            val color = if (h.kind == HitKind.MUST || h.kind == HitKind.PRIORITY) Palette.AccentWash else Color(0xFFC6E0E3)
                            for (line in result.getLineForOffset(h.range.first)..result.getLineForOffset(h.range.last)) {
                                val from = maxOf(h.range.first, result.getLineStart(line))
                                val to = minOf(h.range.last, result.getLineEnd(line) - 1)
                                if (from > to) continue
                                val a = result.getBoundingBox(from)
                                val b = result.getBoundingBox(to)
                                val pad = 3.dp.toPx()
                                drawRoundRect(color, Offset(a.left - 1.dp.toPx(), a.top + pad), Size(b.right - a.left + 2.dp.toPx(), a.height - pad * 2), CornerRadius(7.dp.toPx()))
                            }
                        }
                    },
                ) {
                    if (state.text.isEmpty()) Text(str(R.string.title_hint), 20.sp, color = Color(0xFF667D7F), line = 1.5.em, maxLines = 1, fit = true)
                    inner()
                }
                if (state.text.isNotEmpty()) Box(Modifier.press { state.clearText() }.semantics { contentDescription = str(R.string.clear) }.size(44.dp), Alignment.Center) { IconView(Icon.Close, Palette.InkMuted, size = 17.dp) }
                else Box(Modifier.size(14.dp))
            }
        },
    )
}

@Composable
internal fun Field(state: TextFieldState, hint: String, modifier: Modifier, action: ImeAction, lines: Int = 1, onDone: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    val line by animateColorAsState(if (focused) Palette.Teal else Palette.Ink.copy(alpha = .2f), label = "line")
    BasicTextField(
        state,
        modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        textStyle = textStyle(17.sp),
        lineLimits = if (lines == 1) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(1, lines),
        cursorBrush = SolidColor(Palette.Accent),
        keyboardOptions = KeyboardOptions(imeAction = action),
        onKeyboardAction = { default -> if (action == ImeAction.Done || action == ImeAction.Search) onDone() else default() },
        decorator = { inner ->
            Box(
                Modifier.heightIn(min = 48.dp).background(Color.White.copy(alpha = .72f), RoundedCornerShape(20.dp)).border(if (focused) 1.5.dp else 1.dp, line, RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (state.text.isEmpty()) Text(hint, 17.sp, color = Color(0xFF566F71), maxLines = 1, fit = true)
                inner()
            }
        },
    )
}

/** 已设置的字段，点击修改，点叉清除。 */
@Composable
private fun ColumnScope.Values(task: Task, draft: Draft, today: LocalDate, onOpen: (Tool) -> Unit, onClear: (Field) -> Unit) {
    fun label(t: Tool): String? = when (t) {
        Tool.DATE -> task.date?.let { dayName(it, today) }
        Tool.TIME -> task.time?.let(::clockText)
        Tool.REPEAT -> task.repeat?.let { r -> clauses(r.text, r.until?.let { str(R.string.until_date, monthDay(it)) }) }
        Tool.ALERTS -> task.alerts?.let { list -> if (list.isEmpty()) str(R.string.no_lead_set) else listing(list.map(Lead::text)) }
        Tool.MUST -> str(R.string.must_do).takeIf { task.must }
        Tool.DURATION -> task.durationMin?.let(::spanText)
        Tool.TAGS -> task.tags.joinToString(" ") { "#$it" }.ifEmpty { null }
        Tool.PRIORITY -> when (task.priority) { Priority.HIGH -> str(R.string.priority_high); Priority.MEDIUM -> str(R.string.priority_medium); Priority.LOW -> str(R.string.priority_low); Priority.NONE -> null }
        Tool.STEP -> str(R.string.first_step_is, task.firstStep).takeIf { draft.step.isEmpty() && task.firstStep.isNotEmpty() }
        Tool.NOTE -> str(R.string.note_is, task.note).takeIf { draft.note.isEmpty() && task.note.isNotEmpty() }
    }
    val labels = Tool.entries.associateWith(::label)
    Reveal(labels.values.any { it != null }) {
        FlowRow(Modifier.padding(top = 14.dp).animateContentSize(Motion.size), itemVerticalAlignment = Alignment.CenterVertically) {
            labels.forEach { (t, label) ->
                key(t) {
                    val shown = rememberLast(label).orEmpty()
                    AnimatedVisibility(
                        label != null,
                        enter = fadeIn(Motion.appear) + expandHorizontally(Motion.size) + scaleIn(spring(.7f, 420f), .8f),
                        exit = fadeOut(Motion.vanish) + shrinkHorizontally(Motion.size) + scaleOut(tween(140), .8f),
                    ) {
                        val strong = t == Tool.DATE || t == Tool.TIME
                        val hot = t == Tool.MUST || t == Tool.PRIORITY && shown == str(R.string.priority_high)
                        val bg by animateColorAsState(if (strong) Palette.Teal else if (hot) Palette.AccentWash else Palette.Teal.copy(alpha = .13f), label = "bg")
                        val ink by animateColorAsState(if (strong) Color.White else if (hot) Palette.AccentInk else Palette.Ink, label = "ink")
                        Row(Modifier.padding(end = 7.dp, bottom = 7.dp).height(36.dp).background(bg, CircleShape), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f, fill = false).press(label = str(R.string.change)) { onOpen(t) }.height(36.dp).padding(start = 14.dp, end = if (t.field == null) 14.dp else 4.dp), Alignment.Center) {
                                SwapText(shown, 15.sp, color = ink, weight = FontWeight.Medium, maxLines = 1)
                            }
                            if (t.field != null) Box(Modifier.press { onClear(t.field) }.semantics { contentDescription = str(R.string.remove_it, shown) }.size(32.dp, 36.dp), Alignment.Center) { IconView(Icon.Close, ink.copy(alpha = .75f), size = 13.dp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Toolbar(active: Tool?, task: Task, canMust: Boolean, onOpen: (Tool) -> Unit) = Row(
    Modifier.bleed(20.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
    Arrangement.spacedBy(7.dp),
) {
    Tool.entries.forEach { t ->
        val on = t == active || t == Tool.MUST && task.must
        val enabled = t != Tool.MUST || canMust || task.must
        val bg by animateColorAsState(if (on) Palette.Teal else Palette.Teal.copy(alpha = .10f), label = "tool")
        val ink by animateColorAsState(if (on) Color.White else if (enabled) Palette.Ink else Palette.InkMuted, label = "ink")
        Box(Modifier.press(enabled = enabled, depth = .94f) { onOpen(t) }.height(40.dp).background(bg, CircleShape).padding(horizontal = 14.dp), Alignment.Center) {
            Text(t.label, 15.sp, color = ink, weight = FontWeight.Medium)
        }
    }
}

/** 保存结果的说明，有时间冲突时提示。 */
@Composable
private fun Explain(task: Task, tasks: List<Task>, now: LocalDateTime, settings: Settings, ready: Boolean, wantsMust: Boolean, alerts: Boolean) {
    val date = task.date
    val time = task.time
    val today = now.toLocalDate()
    val rule = task.repeat
    val warn = buildList {
        if (date != null && time != null && rule == null && date.atTime(time) < now) add(str(R.string.warn_past))
        Planner.conflict(tasks, task)?.let { add(str(R.string.warn_overlap, it.title, clockText(it.time!!))) }
        if (time != null && settings.sleep?.contains(time) == true) add(str(R.string.warn_asleep, clockText(settings.sleep.bed)))
        if (wantsMust) add(str(R.string.warn_must_full, dayName(date ?: today, today), MAX_MUST_PER_DAY))
    }
    val info = buildList {
        if (rule != null && date != null) add(str(R.string.coming_next, upcomingText(rule, date.atTime(time ?: java.time.LocalTime.MIDNIGHT))))
        if (rule != null && date != null) holidayText(rule, date)?.let(::add)
        if (alerts && date != null && rule?.intraday != true) alertText(task, now, settings)?.let(::add)
        if (date == null && ready) add(str(R.string.info_undated))
        if (!ready) add(str(R.string.info_type))
    }
    Swap(warn to info, Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) { (bad, good) ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            bad.forEach { Text(it, 14.sp, color = Palette.Accent, weight = FontWeight.Medium, line = 1.45.em) }
            good.forEach { Text(it, 14.sp, color = Palette.InkSoft, line = 1.45.em) }
        }
    }
}

internal fun alertText(task: Task, now: LocalDateTime, settings: Settings): String? {
    val date = task.date ?: return null
    val today = now.toLocalDate()
    val all = AlertPlan.of(task, date, settings.sleep, settings.nudge).filter { it.at > now }
    if (all.isEmpty()) return if (task.time == null && task.repeat == null) str(R.string.info_no_time).takeIf { settings.morning } else null
    fun at(t: LocalDateTime) = (if (t.toLocalDate() == date) "" else dayName(t.toLocalDate(), today) + " ") + clockText(t.toLocalTime())
    val prep = all.filter { it.kind == AlertKind.PREP }
    val due = all.find { it.kind == AlertKind.DUE }
    val nudge = all.firstOrNull { it.kind == AlertKind.NUDGE }
    return str(R.string.sentence, clauses(
        if (prep.isEmpty()) null else str(R.string.alert_at_prep, listing(prep.map { at(it.at) })),
        due?.let { str(R.string.alert_at_due, at(it.at)) },
        nudge?.let { str(R.string.alert_at_nudge, at(it.at)) },
    ))
}
