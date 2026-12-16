package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 面板里手动选的值，与未改动（null）区分，这样才能表示清空。 */
data class Pick<out T>(val value: T)

enum class Field { DATE, TIME, REPEAT, ALERTS, DURATION, TAGS, PRIORITY, MUST }

/** 添加和编辑时的草稿。字段来源有三个：手动选择、文字识别、原任务，以最后一次改动为准。 */
data class Draft(
    val text: String = "",
    val base: Task? = null,
    val ignored: Set<String> = emptySet(),
    val step: String = "",
    val note: String = "",
    val date: Pick<LocalDate?>? = null,
    val time: Pick<LocalTime?>? = null,
    val repeat: Pick<Repeat?>? = null,
    val alerts: Pick<List<Int>?>? = null,
    val duration: Pick<Int?>? = null,
    val tags: Pick<List<String>>? = null,
    val priority: Pick<Priority>? = null,
    val must: Pick<Boolean>? = null,
) {
    val blank: Boolean get() = text.isBlank() && step.isBlank() && note.isBlank()

    fun parse(now: LocalDateTime, sleep: SleepWindow?): ParsedTask = QuickAdd.parse(text, now, sleep, ignored)

    /** 新识别出的字段覆盖之前手动选的。 */
    fun type(new: String, now: LocalDateTime, sleep: SleepWindow?): Draft {
        if (new == text) return this
        val a = parse(now, sleep)
        val next = copy(text = new)
        val b = next.parse(now, sleep)
        return next.copy(
            date = date.takeUnless { b.date != null && b.date != a.date },
            time = time.takeUnless { b.time != null && b.time != a.time },
            repeat = repeat.takeUnless { b.repeat != null && b.repeat != a.repeat },
            alerts = alerts.takeUnless { b.alerts != null && b.alerts != a.alerts },
            duration = duration.takeUnless { b.durationMin != null && b.durationMin != a.durationMin },
            tags = tags.takeUnless { b.tags.isNotEmpty() && b.tags != a.tags },
            priority = priority.takeUnless { b.priority != Priority.NONE && b.priority != a.priority },
            must = must.takeUnless { b.must && !a.must },
        )
    }

    /** 点掉一个标签。识别来的退回标题，手动选的和原来就有的直接清空。 */
    fun clear(field: Field, now: LocalDateTime, sleep: SleepWindow?): Draft {
        val kind = when (field) {
            Field.DATE -> HitKind.DATE
            Field.TIME -> HitKind.TIME
            Field.REPEAT -> HitKind.REPEAT
            Field.ALERTS -> HitKind.ALERT
            Field.DURATION -> HitKind.DURATION
            Field.TAGS -> HitKind.TAG
            Field.PRIORITY -> HitKind.PRIORITY
            Field.MUST -> HitKind.MUST
        }
        val phrases = parse(now, sleep).hits.filter { it.kind == kind }.map { it.text }
        val next = copy(ignored = ignored + phrases)
        return when (field) {
            Field.DATE -> next.copy(date = Pick(null), time = Pick(null), repeat = Pick(null))
            Field.TIME -> next.copy(time = Pick(null))
            Field.REPEAT -> next.copy(repeat = Pick(null))
            Field.ALERTS -> next.copy(alerts = Pick(null))
            Field.DURATION -> next.copy(duration = Pick(null))
            Field.TAGS -> next.copy(tags = Pick(emptyList()))
            Field.PRIORITY -> next.copy(priority = Pick(Priority.NONE))
            Field.MUST -> next.copy(must = Pick(false))
        }
    }

    /** 合成最后的任务。[id] 只在新建时用。 */
    fun resolve(now: LocalDateTime, sleep: SleepWindow?, id: String = "new", createdAt: Long = 0): Task {
        val p = parse(now, sleep)
        val today = now.toLocalDate()
        val isMust = must?.value ?: (p.must || base?.must == true)
        var d = if (date != null) date.value else p.date ?: base?.date
        val t = if (time != null) time.value else p.time ?: base?.time
        var r = if (repeat != null) repeat.value else p.repeat ?: base?.repeat
        if (d == null && (t != null || r != null || isMust) && (date == null || isMust || time?.value != null || repeat?.value != null)) {
            d = if (t != null && r == null && t <= now.toLocalTime()) today.plusDays(1) else today
        }
        if (d == null) r = null
        if (r != null && d != null) {
            val rule = if (date != null && repeat == null && p.repeat == null && base?.repeat != null && date.value != base.date) r.moveTo(d) else r
            r = rule.anchoredTo(d)
            d = r.firstOnOrAfter(d)
        }
        val ruleTime = if (r?.intraday == true && t == null) r.from else t
        val made = Task(
            id = base?.id ?: id,
            title = p.title.take(MAX_TITLE),
            firstStep = step.trim().ifEmpty { p.firstStep },
            date = d,
            time = if (d == null) null else ruleTime,
            durationMin = if (duration != null) duration.value else p.durationMin ?: base?.durationMin,
            must = isMust,
            priority = priority?.value ?: p.priority.takeIf { it != Priority.NONE } ?: base?.priority ?: Priority.NONE,
            tags = tags?.value ?: p.tags.ifEmpty { base?.tags.orEmpty() },
            createdAt = base?.createdAt ?: createdAt,
            doneAt = base?.doneAt,
            startedAt = base?.startedAt,
            note = note.trim().ifEmpty { p.note },
            repeat = r,
            series = base?.series,
            alerts = if (alerts != null) alerts.value else p.alerts ?: base?.alerts,
        )
        val usual = base?.usual?.takeIf { made.repeat?.intraday != true } ?: return made
        val sameSlot = made.time == base.time && made.durationMin == base.durationMin
        return when {
            // 改了时间或时长视为永久修改，丢弃 usual
            !sameSlot -> made
            made.date == base.date -> made.copy(usual = usual)
            // 只改日期时恢复原定时间
            else -> made.copy(time = if (made.date == null) null else usual.time, durationMin = usual.durationMin)
        }
    }

    /** 一句话写了几个时间时，每个时间一个任务。编辑已有的或者另选了时间时只有一个。 */
    fun resolveAll(now: LocalDateTime, sleep: SleepWindow?, createdAt: Long = 0, id: (Int) -> String = { "new$it" }): List<Task> {
        val first = resolve(now, sleep, id(0), createdAt)
        if (base != null || time != null || first.time == null) return listOf(first)
        return listOf(first) + parse(now, sleep).also.mapIndexed { i, at ->
            // 手动选过日期或重复时，以选的为准
            first.copy(id = id(i + 1), time = at.toLocalTime(), date = if (date != null || repeat != null) first.date else at.toLocalDate())
        }
    }

    /** 每周五改到周六，就变成每周六；每周好几天的不动。 */
    private fun Repeat.moveTo(d: LocalDate): Repeat = when {
        unit == RepeatUnit.WEEK && weekdays.size == 1 -> copy(weekdays = setOf(d.dayOfWeek))
        unit == RepeatUnit.MONTH && monthDays.size == 1 -> copy(monthDays = setOf(d.dayOfMonth))
        else -> this
    }

    companion object {
        const val MAX_TITLE = 200

        /** 编辑已有的任务。标题里原来就有的“明天”之类的词不再识别。 */
        fun of(task: Task, now: LocalDateTime): Draft = Draft(
            text = task.title,
            base = task,
            ignored = QuickAdd.parse(task.title, now).hits.map { it.text }.toSet(),
            step = task.firstStep,
            note = task.note,
        )
    }
}
