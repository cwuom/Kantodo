package moe.ouom.kantodo.ui.manage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import moe.ouom.kantodo.ExportFormat
import moe.ouom.kantodo.core.Briefs
import moe.ouom.kantodo.core.ImportPreview
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.ui.ActionRow
import moe.ouom.kantodo.ui.CheckCircle
import moe.ouom.kantodo.ui.Choice
import moe.ouom.kantodo.ui.FixRow
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.PrimaryButton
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
import moe.ouom.kantodo.ui.dayName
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
        listOf("今天" to today, "明天" to today.plusDays(1), "后天" to today.plusDays(2), "下周一" to monday).filter { it.second != task.date }.forEach { (name, d) -> Choice("移到$name", false, height = 40.dp) { onMove(d) } }
        Choice("选日期", false, height = 40.dp, onClick = onDate)
    }
    Column {
        if (!task.done) ActionRow(Icon.Focus, "开始专注", onClick = onFocus)
        ActionRow(Icon.Check, if (task.done) "改回没做完" else if (task.running) "还在进行" else if (task.lasting) "签到" else "做完了", onClick = onToggle)
        if (!task.done && (task.must || canMust)) ActionRow(Icon.Today, if (task.must) "不算必做了" else if (task.date == null) "设为今天的必做" else "设为当天必做", onClick = onMust)
        if (onFlex != null) ActionRow(Icon.Swap, "只改今天", if (task.repeat != null) "换个钟点，下次照旧" else "", onClick = onFlex)
        if (!task.done && task.repeat != null) ActionRow(Icon.Forward, "跳过这一次", onClick = onSkip)
        ActionRow(Icon.List, "编辑", onClick = onEdit)
        ActionRow(Icon.Close, if (task.repeat != null) "删除，以后也不再重复" else "删除", color = Palette.Accent, onClick = onDelete)
    }
}

@Composable
fun DateSheet(title: String, value: LocalDate?, today: LocalDate, busy: (LocalDate) -> Int, onPick: (LocalDate?) -> Unit) = SheetBody {
    SheetTitle(title)
    DatePicker(value, today, busy, onPick)
}

@Composable
fun PickSheet(queue: List<Task>, current: String?, today: LocalDate, onPick: (Task?) -> Unit) = SheetBody {
    SheetTitle("专注哪一件？")
    Column {
        queue.take(12).forEach { t ->
            Row(Modifier.fillMaxWidth().press(depth = .98f) { onPick(t) }.heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(t.title, 17.sp, Modifier.weight(1f), color = if (t.id == current) Palette.Accent else Palette.Ink, weight = FontWeight.Medium, maxLines = 1)
                Text(if (t.date != null && t.date != today) dayName(t.date!!, today) else t.time?.let(::clockText).orEmpty(), 14.sp, color = Palette.InkMuted)
            }
        }
        ActionRow(Icon.Focus, "自由专注", "不对应哪件任务") { onPick(null) }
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
    SheetTitle("导入")
    Column {
        ActionRow(Icon.Import, "从文件导入", "日历 .ics、表格 .csv、课程表、文本", onClick = onFile)
        ActionRow(Icon.Plan, "从剪贴板导入", "复制聊天里的日程或 Excel 里的格子，一次导进来", onClick = onPaste)
    }
    SheetTitle("导出")
    Segmented(ExportFormat.entries.map { it to it.label }, format, height = 44.dp) { format = it }
    SwapText("没做完的 $count 件。${format.about}。", 14.sp, color = Palette.InkSoft)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        SoftButton("存成文件", Modifier.weight(1f), count > 0) { onSave(format) }
        PrimaryButton("分享", Modifier.weight(1f), count > 0) { onShare(format) }
    }
    SheetTitle("提醒")
    Column {
        SwitchRow("强提醒", "到点直接弹出来，息屏时点亮屏幕", settings.strong) { v -> onChange { it.copy(strong = v) } }
        if (settings.strong && !canPop) FixRow("用着手机时还弹不出来", "去打开“显示在其他应用上层”", onPop)
        if (settings.strong && !canWake) FixRow("息屏时还点不亮", "去打开“全屏通知”", onWake)
        SwitchRow("早上汇总", "${clockText(Briefs.morningAt(settings.sleep))}，今天要做什么", settings.morning) { v -> onChange { it.copy(morning = v) } }
        SwitchRow("晚上汇总", "${clockText(Briefs.eveningAt(settings.sleep))}，还剩什么没做", settings.evening) { v -> onChange { it.copy(evening = v) } }
        SwitchRow("每周小结", "周一早上发，上周缺了几次、哪里该改", settings.weekly) { v -> onChange { it.copy(weekly = v) } }
        SwitchRow("没开始就再催", "普通的催一次，必做和高优先级催三次", settings.nudge) { v -> onChange { it.copy(nudge = v) } }
    }
}

/** 导入预览，勾选后导入。 */
@Composable
fun ImportSheet(preview: ImportPreview, today: LocalDate, onImport: (List<Task>) -> Unit) {
    var picked by remember(preview) { mutableStateOf(preview.items.indices.filter { !preview.items[it].known && !preview.items[it].past }.toSet()) }
    SheetBody(
        scrolls = false,
        footer = { PrimaryButton(if (picked.isEmpty()) "没有选中的" else "导入 ${picked.size} 件", Modifier.fillMaxWidth(), picked.isNotEmpty()) { onImport(picked.sorted().map { preview.items[it].task }) } },
    ) {
        val known = preview.items.count { it.known }
        val past = preview.items.count { it.past && !it.known }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SheetTitle("从${preview.source}读到 ${preview.items.size} 件") {
                val all = picked.size == preview.items.size
                Box(Modifier.press { picked = if (all) emptySet() else preview.items.indices.toSet() }.height(44.dp).padding(start = 12.dp), Alignment.Center) {
                    SwapText(if (all) "全不选" else "全选", 15.sp, color = Palette.Accent, weight = FontWeight.Medium)
                }
            }
            val notes = listOfNotNull("$known 件已经有了".takeIf { known > 0 }, "$past 件已经过期".takeIf { past > 0 }, "${preview.skipped} 件看不懂，跳过了".takeIf { preview.skipped > 0 })
            if (notes.isNotEmpty()) Text(notes.joinToString("，") + "。", 14.sp, color = Palette.InkSoft, line = 1.45.em)
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            itemsIndexed(preview.items) { i, item ->
                val t = item.task
                val flip = { picked = if (i in picked) picked - i else picked + i }
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                    CheckCircle(i in picked, "导入：${t.title}", onToggle = flip)
                    Column(Modifier.weight(1f).press(depth = .98f, onClick = flip).padding(vertical = 6.dp)) {
                        Text(t.title, 16.sp, weight = FontWeight.Medium, maxLines = 1)
                        val line = listOfNotNull(
                            t.date?.let { dayName(it, today) + (t.time?.let { c -> " " + clockText(c) } ?: "") } ?: "没日期",
                            t.repeat?.text,
                            if (item.known) "已经有了" else if (item.past) "已经过期" else null,
                        ).joinToString("，")
                        Text(line, 13.sp, color = if (item.known || item.past) Palette.InkMuted else Palette.InkSoft, maxLines = 1)
                    }
                }
            }
        }
    }
}
