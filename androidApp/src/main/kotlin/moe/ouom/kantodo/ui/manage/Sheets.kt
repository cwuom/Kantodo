package moe.ouom.kantodo.ui.manage

import android.app.LocaleManager
import android.icu.util.ULocale
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.util.Locale
import moe.ouom.kantodo.ExportFormat
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.Briefs
import moe.ouom.kantodo.core.ImportPreview
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.clauses
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.text.dayInside
import moe.ouom.kantodo.text.dayName
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.ActionRow
import moe.ouom.kantodo.ui.CheckCircle
import moe.ouom.kantodo.ui.Choice
import moe.ouom.kantodo.ui.FixRow
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.PrimaryButton
import moe.ouom.kantodo.ui.Reveal
import moe.ouom.kantodo.ui.Segmented
import moe.ouom.kantodo.ui.SheetBody
import moe.ouom.kantodo.ui.SheetTitle
import moe.ouom.kantodo.ui.SoftButton
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.SwitchRow
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.aboutText
import moe.ouom.kantodo.ui.add.DatePicker
import moe.ouom.kantodo.ui.clockText
import moe.ouom.kantodo.ui.press

/** 长按任务的操作菜单。 */
@Composable
fun MenuSheet(
    task: Task,
    today: LocalDate,
    canMust: Boolean,
    onFocus: () -> Unit,
    onToggle: () -> Unit,
    onMust: () -> Unit,
    onMove: (LocalDate) -> Unit,
    onDate: () -> Unit,
    /** 不支持调整时为 null。 */
    onFlex: (() -> Unit)?,
    onSkip: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) = SheetBody {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        SheetTitle(task.title)
        val about = listOfNotNull(task.date?.let { dayName(it, today) + (task.time?.let { t -> " " + clockText(t) } ?: "") }, aboutText(task).ifEmpty { null }).joinToString("  ")
        if (about.isNotEmpty()) Text(about, 14.sp, color = Palette.InkSoft, maxLines = 2)
    }
    if (!task.done) FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        val monday = today.plusDays(8L - today.dayOfWeek.value)
        listOf(dayInside(today, today) to today, dayInside(today.plusDays(1), today) to today.plusDays(1), dayInside(today.plusDays(2), today) to today.plusDays(2), str(R.string.next_monday) to monday).distinctBy { it.second }.filter { it.second != task.date }.forEach { (name, d) -> Choice(str(R.string.move_to, name), false, height = 40.dp) { onMove(d) } }
        Choice(str(R.string.pick_date), false, height = 40.dp, onClick = onDate)
    }
    Column {
        if (!task.done) ActionRow(Icon.Focus, str(R.string.start_focus), onClick = onFocus)
        ActionRow(Icon.Check, if (task.done) str(R.string.mark_not_done) else if (task.running) str(R.string.still_running) else if (task.lasting) str(R.string.check_in) else str(R.string.mark_done), onClick = onToggle)
        if (!task.done && (task.must || canMust)) ActionRow(Icon.Today, if (task.must) str(R.string.not_must) else if (task.date == null) str(R.string.set_must_today) else str(R.string.set_must_day), onClick = onMust)
        if (onFlex != null) ActionRow(Icon.Swap, str(R.string.flex_title), if (task.repeat != null) str(R.string.flex_about) else "", onClick = onFlex)
        if (!task.done && task.repeat != null) ActionRow(Icon.Forward, str(R.string.skip_this_time), onClick = onSkip)
        ActionRow(Icon.List, str(R.string.edit), onClick = onEdit)
        ActionRow(Icon.Close, if (task.repeat != null) str(R.string.delete_series) else str(R.string.delete), color = Palette.Accent, onClick = onDelete)
    }
}

@Composable
fun DateSheet(title: String, value: LocalDate?, today: LocalDate, busy: (LocalDate) -> Int, onPick: (LocalDate?) -> Unit) = SheetBody {
    SheetTitle(title)
    DatePicker(value, today, busy, onPick)
}

@Composable
fun PickSheet(queue: List<Task>, current: String?, today: LocalDate, onPick: (Task?) -> Unit) = SheetBody {
    SheetTitle(str(R.string.focus_on_which))
    Column {
        queue.take(12).forEach { t ->
            Row(Modifier.fillMaxWidth().press(depth = .98f) { onPick(t) }.heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(t.title, 17.sp, Modifier.weight(1f), color = if (t.id == current) Palette.Accent else Palette.Ink, weight = FontWeight.Medium, maxLines = 1)
                Text(if (t.date != null && t.date != today) dayName(t.date!!, today) else t.time?.let(::clockText).orEmpty(), 14.sp, color = Palette.InkMuted)
            }
        }
        ActionRow(Icon.Focus, str(R.string.free_focus), str(R.string.focus_on_none)) { onPick(null) }
    }
}

/** 语言名用各自的写法。 */
private val languages = listOf(
    "en" to "English", "zh-CN" to "简体中文", "zh-TW" to "繁體中文", "ja" to "日本語", "ko" to "한국어",
    "es" to "Español", "fr" to "Français", "de" to "Deutsch", "pt-BR" to "Português", "ru" to "Русский",
)

/** 语言加文字，zh-Hant-TW 和 zh-TW 算同一种。 */
private fun written(l: Locale) = ULocale.addLikelySubtags(ULocale.forLocale(l)).let { it.language to it.script }

@RequiresApi(33)
@Composable
private fun ColumnScope.LanguageRow() {
    val manager = LocalContext.current.getSystemService(LocaleManager::class.java)
    val chosen = manager.applicationLocales.takeIf { !it.isEmpty }?.get(0)
    val own = chosen?.let { c -> languages.find { written(Locale.forLanguageTag(it.first)) == written(c) } }
    var open by rememberSaveable { mutableStateOf(false) }
    ActionRow(Icon.Globe, str(R.string.language), own?.second ?: str(R.string.language_system)) { open = !open }
    Reveal(open) {
        FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp), Arrangement.spacedBy(7.dp), Arrangement.spacedBy(7.dp)) {
            Choice(str(R.string.language_system), own == null, height = 38.dp) { manager.applicationLocales = LocaleList.getEmptyLocaleList() }
            languages.forEach { l -> Choice(l.second, l == own, height = 38.dp) { manager.applicationLocales = LocaleList.forLanguageTags(l.first) } }
        }
    }
}

@Composable
fun MoreSheet(
    settings: Settings,
    count: Int,
    onFile: () -> Unit,
    onPaste: () -> Unit,
    onShare: (ExportFormat) -> Unit,
    onSave: (ExportFormat) -> Unit,
    /** 强提醒缺少的权限。 */
    canPop: Boolean,
    canWake: Boolean,
    onPop: () -> Unit,
    onWake: () -> Unit,
    onChange: ((Settings) -> Settings) -> Unit,
) = SheetBody {
    var format by remember { mutableStateOf(ExportFormat.ICS) }
    SheetTitle(str(R.string.import_title))
    Column {
        ActionRow(Icon.Import, str(R.string.import_file), str(R.string.import_file_about), onClick = onFile)
        ActionRow(Icon.Plan, str(R.string.import_clipboard), str(R.string.import_clipboard_about), onClick = onPaste)
    }
    SheetTitle(str(R.string.export))
    Segmented(ExportFormat.entries.map { it to it.label }, format, height = 44.dp) { format = it }
    SwapText(qty(R.plurals.export_about, count, format.about), 14.sp, color = Palette.InkSoft)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        SoftButton(str(R.string.save_file), Modifier.weight(1f), count > 0) { onSave(format) }
        PrimaryButton(str(R.string.share), Modifier.weight(1f), count > 0) { onShare(format) }
    }
    SheetTitle(str(R.string.reminders_title))
    Column {
        SwitchRow(str(R.string.strong_reminder), str(R.string.strong_reminder_about), settings.strong) { v -> onChange { it.copy(strong = v) } }
        if (settings.strong && !canPop) FixRow(str(R.string.fix_overlay), str(R.string.fix_overlay_about), onPop)
        if (settings.strong && !canWake) FixRow(str(R.string.fix_wake), str(R.string.fix_wake_about), onWake)
        SwitchRow(str(R.string.morning_brief), str(R.string.morning_brief_about, clockText(Briefs.morningAt(settings.sleep))), settings.morning) { v -> onChange { it.copy(morning = v) } }
        SwitchRow(str(R.string.evening_brief), str(R.string.evening_brief_about, clockText(Briefs.eveningAt(settings.sleep))), settings.evening) { v -> onChange { it.copy(evening = v) } }
        SwitchRow(str(R.string.weekly_brief), str(R.string.weekly_brief_about), settings.weekly) { v -> onChange { it.copy(weekly = v) } }
        SwitchRow(str(R.string.nudge), str(R.string.nudge_about), settings.nudge) { v -> onChange { it.copy(nudge = v) } }
    }
    SheetTitle(str(R.string.general))
    Column {
        if (Build.VERSION.SDK_INT >= 33) LanguageRow()
        SwitchRow(str(R.string.holiday_calendar), str(R.string.holiday_calendar_about), settings.holidays) { v -> onChange { it.copy(holidays = v) } }
    }
}

/** 导入预览，勾选后导入。 */
@Composable
fun ImportSheet(preview: ImportPreview, today: LocalDate, onImport: (List<Task>) -> Unit) {
    var picked by remember(preview) { mutableStateOf(preview.items.indices.filter { !preview.items[it].known && !preview.items[it].past }.toSet()) }
    SheetBody(
        scrolls = false,
        footer = { PrimaryButton(if (picked.isEmpty()) str(R.string.nothing_selected) else qty(R.plurals.import_count, picked.size), Modifier.fillMaxWidth(), picked.isNotEmpty()) { onImport(picked.sorted().map { preview.items[it].task }) } },
    ) {
        val known = preview.items.count { it.known }
        val past = preview.items.count { it.past && !it.known }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SheetTitle(qty(R.plurals.import_found, preview.items.size, preview.source)) {
                val all = picked.size == preview.items.size
                Box(Modifier.press { picked = if (all) emptySet() else preview.items.indices.toSet() }.height(44.dp).padding(start = 12.dp), Alignment.Center) {
                    SwapText(if (all) str(R.string.select_none) else str(R.string.select_all), 15.sp, color = Palette.Accent, weight = FontWeight.Medium)
                }
            }
            val notes = listOfNotNull(qty(R.plurals.import_known, known).takeIf { known > 0 }, qty(R.plurals.import_past, past).takeIf { past > 0 }, qty(R.plurals.import_skipped, preview.skipped).takeIf { preview.skipped > 0 })
            if (notes.isNotEmpty()) Text(str(R.string.sentence, clauses(*notes.toTypedArray())), 14.sp, color = Palette.InkSoft, line = 1.45.em)
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            itemsIndexed(preview.items) { i, item ->
                val t = item.task
                val flip = { picked = if (i in picked) picked - i else picked + i }
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                    CheckCircle(i in picked, str(R.string.import_one, t.title), onToggle = flip)
                    Column(Modifier.weight(1f).press(depth = .98f, onClick = flip).padding(vertical = 6.dp)) {
                        Text(t.title, 16.sp, weight = FontWeight.Medium, maxLines = 1)
                        val line = listOfNotNull(
                            t.date?.let { dayName(it, today) + (t.time?.let { c -> " " + clockText(c) } ?: "") } ?: str(R.string.no_date),
                            t.repeat?.text,
                            if (item.known) str(R.string.already_here) else if (item.past) str(R.string.in_the_past) else null,
                        ).joinToString(str(R.string.comma))
                        Text(line, 13.sp, color = if (item.known || item.past) Palette.InkMuted else Palette.InkSoft, maxLines = 1)
                    }
                }
            }
        }
    }
}
