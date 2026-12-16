package moe.ouom.kantodo.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/** 准备导入的一件事。[known] 表示清单里已经有了，[past] 表示已经过期，这两种默认不勾选。 */
data class ImportItem(val task: Task, val known: Boolean, val past: Boolean)

data class ImportPreview(val source: String, val items: List<ImportItem>, val skipped: Int)

/** 支持 ics、csv、课程表和纯文本，自动判断格式。 */
object Importer {
    const val MAX_ITEMS = 2000

    fun read(bytes: ByteArray, existing: List<Task>, now: LocalDateTime, zone: ZoneId, sleep: SleepWindow? = null): ImportPreview =
        read(decode(bytes), existing, now, zone, sleep)

    fun read(raw: String, existing: List<Task>, now: LocalDateTime, zone: ZoneId, sleep: SleepWindow? = null): ImportPreview {
        val text = raw.removePrefix("\uFEFF")
        val source: String
        val found: List<Task>
        var skipped = 0
        if ("BEGIN:VCALENDAR" in text || "BEGIN:VEVENT" in text) {
            source = Txt.FORMAT_CALENDAR()
            Ics.read(text, now, zone).let { (tasks, bad) ->
                found = tasks
                skipped = bad
            }
        } else {
            val table = Csv.read(text, now, sleep)
            source = if (table != null) Txt.FORMAT_TABLE() else Txt.FORMAT_TEXT()
            found = table ?: QuickAdd.parseLines(text, now, sleep).flatMap { p -> listOf(p.toTask(now)) + p.also.map { p.toTask(now).copy(date = it.toLocalDate(), time = it.toLocalTime()) } }
        }
        val today = now.toLocalDate()
        val ids = existing.mapTo(HashSet()) { it.id }
        // 用原定时间去重，重复导入才不会多出一条
        val keys = existing.filter { !it.done }.mapTo(HashSet()) { key(it.regular()) }
        val items = found.take(MAX_ITEMS).distinctBy(::key).map { t ->
            ImportItem(t, known = t.id in ids || key(t) in keys, past = t.done || t.date != null && t.date < today)
        }
        return ImportPreview(source, items, skipped + (found.size - MAX_ITEMS).coerceAtLeast(0))
    }

    private fun key(t: Task) = listOf(t.title, t.date, t.time, t.repeat?.copy(until = null))

    /** Windows 版 Excel 默认存 GBK，UTF-8 严格解码失败时退回。 */
    internal fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, Charsets.UTF_16LE).removePrefix("\uFEFF")
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName("GB18030"))
        }
    }
}

fun ParsedTask.toTask(now: LocalDateTime, id: String = UUID.randomUUID().toString()): Task = Task(
    id = id, title = title, firstStep = firstStep, date = date ?: if (must) now.toLocalDate() else null, time = time, durationMin = durationMin,
    must = must, priority = priority, tags = tags, note = note, repeat = repeat, alerts = alerts,
)

/** iCalendar，时间写成不带时区的本地时间。 */
object Ics {
    private val DATE = DateTimeFormatter.BASIC_ISO_DATE
    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    fun write(tasks: List<Task>, now: Instant): String {
        val out = StringBuilder()
        fun line(s: String) = out.append(fold(s)).append("\r\n").let {}
        line("BEGIN:VCALENDAR")
        line("VERSION:2.0")
        line("PRODID:-//Kantodo//Kantodo//EN")
        line("CALSCALE:GREGORIAN")
        line("X-WR-CALNAME:Kantodo")
        for (t in tasks) {
            val date = t.date
            val kind = if (date == null) "VTODO" else "VEVENT"
            line("BEGIN:$kind")
            line("UID:${t.id}@kantodo")
            line("DTSTAMP:${STAMP.format(now.atOffset(ZoneOffset.UTC))}Z")
            line("SUMMARY:${escape(t.title)}")
            if (date != null) {
                val time = t.time
                if (time == null) {
                    line("DTSTART;VALUE=DATE:${DATE.format(date)}")
                    line("DTEND;VALUE=DATE:${DATE.format(date.plusDays(1))}")
                } else {
                    val start = date.atTime(time)
                    line("DTSTART:${STAMP.format(start)}")
                    line("DTEND:${STAMP.format(start.plusMinutes((t.durationMin ?: 30).toLong()))}")
                }
            }
            t.repeat?.let { r ->
                val plain = plainRule(r)
                line("RRULE:" + plain.toRule().split(';').filterNot { it.startsWith("X-") }.joinToString(";"))
                if (date != null && r.except != Except.NONE && !r.intraday) dayChanges(r, plain, date).let { (skip, extra) ->
                    val form = t.time
                    fun days(x: List<LocalDate>) = if (form == null) ";VALUE=DATE:" + x.joinToString(",", transform = DATE::format) else ":" + x.joinToString(",") { STAMP.format(it.atTime(form)) }
                    if (skip.isNotEmpty()) line("EXDATE" + days(skip))
                    if (extra.isNotEmpty()) line("RDATE" + days(extra))
                }
                line("X-KANTODO-REPEAT:${r.toRule()}")
            }
            val about = listOfNotNull(t.firstStep.ifEmpty { null }?.let { Txt.FIRST_STEP_IS(it) }, t.note.ifEmpty { null }).joinToString("\n")
            if (about.isNotEmpty()) line("DESCRIPTION:${escape(about)}")
            if (t.tags.isNotEmpty()) line("CATEGORIES:" + t.tags.joinToString(",") { escape(it) })
            if (t.priority != Priority.NONE) line("PRIORITY:" + when (t.priority) { Priority.HIGH -> 1; Priority.MEDIUM -> 5; else -> 9 })
            if (t.firstStep.isNotEmpty()) line("X-KANTODO-STEP:${escape(t.firstStep)}")
            if (t.note.isNotEmpty()) line("X-KANTODO-NOTE:${escape(t.note)}")
            if (t.must) line("X-KANTODO-MUST:1")
            if (t.durationMin != null) line("X-KANTODO-DURATION:${t.durationMin}")
            t.alerts?.let { line("X-KANTODO-ALERTS:${it.joinToString(",")}") }
            if (date != null) for (lead in AlertPlan.leads(t)) {
                val before = Duration.between(AlertPlan.of(t.copy(alerts = listOf(lead)), date, null).first().at, date.atTime(t.time ?: LocalTime.MIDNIGHT)).toMinutes()
                line("BEGIN:VALARM")
                line("ACTION:DISPLAY")
                line("DESCRIPTION:${escape(t.title)}")
                line(if (before >= 0) "TRIGGER:-PT${before}M" else "TRIGGER:PT${-before}M")
                line("END:VALARM")
            }
            line("END:$kind")
        }
        line("END:VCALENDAR")
        return out.toString()
    }

    /** RRULE 没有工作日的概念，用最接近的标准规则加 EXDATE / RDATE 表达。 */
    private fun plainRule(r: Repeat): Repeat {
        val days = when (r.except) { Except.REST -> Repeat.WORKDAYS; Except.WORKDAY -> Repeat.WEEKEND; else -> null }
        val plain = r.copy(except = Except.NONE, shift = Shift.SKIP)
        return when {
            days == null || r.weekdays.isNotEmpty() || r.shiftable -> plain
            r.intraday -> plain.copy(weekdays = days)
            r.unit == RepeatUnit.DAY && r.every == 1 -> plain.copy(unit = RepeatUnit.WEEK, weekdays = days)
            else -> plain
        }
    }

    /** 到已公布的放假安排为止，至少一年。返回（去掉的日子，补上的日子）。 */
    private fun dayChanges(r: Repeat, plain: Repeat, start: LocalDate): Pair<List<LocalDate>, List<LocalDate>> {
        val end = listOfNotNull(maxOf(LocalDate.of(WorkCalendar.lastYear, 12, 31), start.plusYears(1)), r.until).min()
        fun dates(x: Repeat) = generateSequence(x.firstOnOrAfter(start)) { x.nextDate(it) }.takeWhile { it <= end }.toSortedSet()
        val real = dates(r)
        val rough = dates(plain)
        return (rough - real).toList() to (real - rough).toList()
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

    private fun unescape(s: String) = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i++]
            if (c != '\\' || i == s.length) append(c) else append(when (val n = s[i++]) { 'n', 'N' -> '\n'; else -> n })
        }
    }

    /** 每行不超过 75 字节，不能断在字符中间。 */
    private fun fold(s: String): String {
        val out = StringBuilder()
        var size = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val n = when { cp < 0x80 -> 1; cp < 0x800 -> 2; cp < 0x10000 -> 3; else -> 4 }
            if (size + n > 74) {
                out.append("\r\n ")
                size = 1
            }
            out.appendCodePoint(cp)
            size += n
            i += Character.charCount(cp)
        }
        return out.toString()
    }

    private class Prop(val params: Map<String, String>, val value: String)
    private class Block(val kind: String) {
        val props = mutableMapOf<String, MutableList<Prop>>()
        val alarms = mutableListOf<Block>()
        fun text(name: String) = props[name]?.firstOrNull()?.value?.let(::unescape)?.trim().orEmpty()
        fun raw(name: String) = props[name]?.firstOrNull()?.value
    }

    /** 返回读到的任务，以及看不懂而跳过的条数。 */
    fun read(text: String, now: LocalDateTime, zone: ZoneId): Pair<List<Task>, Int> {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').replace("\n ", "").replace("\n\t", "").lines()
        val blocks = mutableListOf<Block>()
        var block: Block? = null
        var alarm: Block? = null
        for (l in lines) {
            val p = property(l) ?: continue
            val (name, prop) = p
            when {
                name == "BEGIN" && prop.value in setOf("VEVENT", "VTODO") -> block = Block(prop.value)
                name == "BEGIN" && prop.value == "VALARM" -> alarm = Block("VALARM")
                name == "END" && prop.value == "VALARM" -> {
                    alarm?.let { block?.alarms?.add(it) }
                    alarm = null
                }
                block != null && name == "END" && prop.value == block.kind -> {
                    blocks += block
                    block = null
                }
                else -> (alarm ?: block)?.props?.getOrPut(name) { mutableListOf() }?.add(prop)
            }
        }
        var bad = 0
        val tasks = blocks.mapNotNull { b ->
            if (b.text("STATUS").uppercase() == "CANCELLED") return@mapNotNull null
            try {
                toTask(b, now, zone)
            } catch (_: DateTimeException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }.also { if (it == null) bad++ }
        }
        return tasks to bad
    }

    private fun property(line: String): Pair<String, Prop>? {
        var quoted = false
        val colon = line.indices.firstOrNull {
            if (line[it] == '"') quoted = !quoted
            line[it] == ':' && !quoted
        } ?: return null
        val head = line.substring(0, colon).split(';')
        val params = head.drop(1).associate { it.substringBefore('=').uppercase() to it.substringAfter('=', "").trim('"') }
        return head[0].trim().uppercase() to Prop(params, line.substring(colon + 1).trimEnd())
    }

    private class Moment(val date: LocalDate, val time: LocalTime?)

    private fun moment(p: Prop, zone: ZoneId): Moment {
        val v = p.value.trim()
        val date = LocalDate.parse(v.take(8), DATE)
        if (v.length < 13) return Moment(date, null)
        val time = LocalTime.of(v.substring(9, 11).toInt(), v.substring(11, 13).toInt())
        val from = when {
            v.endsWith("Z") -> ZoneOffset.UTC
            "TZID" in p.params -> try {
                ZoneId.of(p.params.getValue("TZID"))
            } catch (_: DateTimeException) {
                zone
            }
            else -> zone
        }
        val local = date.atTime(time).atZone(from).withZoneSameInstant(zone)
        return Moment(local.toLocalDate(), local.toLocalTime())
    }

    private fun toTask(b: Block, now: LocalDateTime, zone: ZoneId): Task? {
        val title = b.text("SUMMARY").replace(Regex("\\s+"), " ").ifEmpty { return null }
        val start = (b.props["DTSTART"] ?: b.props["DUE"])?.first()?.let { moment(it, zone) }
        val end = b.props["DTEND"]?.first()?.let { moment(it, zone) }
        val today = now.toLocalDate()
        var rule = (b.raw("X-KANTODO-REPEAT") ?: b.raw("RRULE"))?.let { Repeat.parseRule(it, start?.date) }
        var date = start?.date
        val time = start?.time
        var minutes = b.raw("X-KANTODO-DURATION")?.toIntOrNull()
        val ours = b.text("UID").endsWith("@kantodo")
        if (date != null && rule != null) {
            rule = rule.anchoredTo(date)
            // 早已开始的重复日程跳到最近一次
            val skip = b.props["EXDATE"].orEmpty().flatMap { p -> p.value.split(',').mapNotNull { v -> runCatching { moment(Prop(p.params, v), zone).date }.getOrNull() } }.toSet()
            var d: LocalDate = rule.firstOnOrAfter(date)
            while (d < today || d in skip) d = rule.nextDate(d) ?: break
            date = d
        } else if (date != null && time == null && end != null && end.date > date.plusDays(1)) {
            // 连着几天的全天日程
            rule = Repeat(RepeatUnit.DAY, until = end.date.minusDays(1))
            if (date < today && end.date > today) date = today
        }
        if (!ours && minutes == null && time != null) {
            val length = if (end?.time != null) ChronoUnit.MINUTES.between(start.date.atTime(time), end.date.atTime(end.time)).toInt()
            else b.raw("DURATION")?.let { runCatching { Duration.parse(it).toMinutes().toInt() }.getOrNull() }
            minutes = length?.takeIf { it in 1..720 }
        }
        val alarms = b.alarms.mapNotNull { a -> a.raw("TRIGGER")?.let { runCatching { -Duration.parse(it).toMinutes().toInt() }.getOrNull() } }.filter { it in 0..40320 }.distinct()
        val alerts = when {
            ours -> b.raw("X-KANTODO-ALERTS")?.split(',')?.mapNotNull { it.toIntOrNull() }
            time != null && alarms.isNotEmpty() -> alarms.sortedDescending()
            else -> null
        }
        val place = b.text("LOCATION")
        val uid = b.text("UID")
        return Task(
            id = if (ours) uid.removeSuffix("@kantodo") else if (uid.isEmpty()) UUID.randomUUID().toString() else "ics-$uid" + (b.raw("RECURRENCE-ID")?.let { "-$it" } ?: ""),
            title = title.take(200),
            firstStep = b.text("X-KANTODO-STEP"),
            date = date,
            time = time,
            durationMin = minutes,
            must = b.raw("X-KANTODO-MUST") == "1",
            priority = when (b.raw("PRIORITY")?.toIntOrNull() ?: 0) { in 1..4 -> Priority.HIGH; 5 -> Priority.MEDIUM; in 6..9 -> Priority.LOW; else -> Priority.NONE },
            tags = b.props["CATEGORIES"].orEmpty().flatMap { it.value.split(Regex("(?<!\\\\),")) }.map { unescape(it).trim().replace(' ', '_') }.filter { it.isNotEmpty() }.distinct(),
            note = if (ours) b.text("X-KANTODO-NOTE") else listOf(place, b.text("DESCRIPTION")).filter { it.isNotEmpty() }.distinct().joinToString("\n").take(2000),
            repeat = rule,
            alerts = alerts,
            doneAt = if (b.text("STATUS").uppercase() == "COMPLETED") now.atZone(zone).toInstant().toEpochMilli() else null,
        )
    }
}

/** 逗号、分号或制表符分隔，包括直接从 Excel 复制的内容。 */
object Csv {
    /** 表头去掉变音符号后整格匹配。 */
    private enum class Col(names: String) {
        TITLE("标题|任务.*|事项|名称|内容|课程.*|日程.*|待办.*|主题|title|subject|summary|task|name|event|todo|件名|タイトル|予定|タスク|제목|할 ?일|일정|작업|titulo|asunto|tarea|evento|titre|objet|tache|evenement|titel|betreff|aufgabe|termin|assunto|tarefa|название|заголовок|тема|задача|событие"),
        END_TIME("结束时间|结束|end ?time|end|終了時[刻間]|終了|종료 ?시간|종료|hora de (?:finalizacion|fin|termino)|fin|heure de fin|endzeit|ende|fim|время окончания|конец"),
        DATE("日期|开始日期|截止.*|到期.*|date|start ?date|due.*|day|日付|開始日|期限|締切|날짜|시작일|마감.*|fecha.*|date de debut|echeance|datum|startdatum|beginnt am|fallig.*|data.*|vencimento|дата.*|срок"),
        TIME("时间|开始时间|开始|时刻|time|start ?time|start|時刻|開始時[刻間]|時間|시간|시작 ?시간|시작|hora|hora de inicio|heure|heure de debut|debut|uhrzeit|zeit|beginn|startzeit|inicio|время|время начала|начало"),
        DURATION("时长.*|用时.*|duration.*|所要時間.*|長さ|소요 ?시간.*|기간|duracion.*|duree.*|dauer.*|duracao.*|длительность.*|продолжительность.*"),
        REPEAT("重复.*|频率|周期|repeat|recurrence|繰り返し|반복|repeticion|repetir|repetition|recurrence|wiederholung|repeticao|повтор.*"),
        TAGS("标签|分类|类别|清单|tags?|labels?|category|categories|list|タグ|ラベル|カテゴリー?|分類|リスト|태그|라벨|분류|카테고리|목록|etiquetas?|categorias?|lista|etiquettes?|liste|schlagworter|kategorien?|marcadores|метк[аи]|тег|теги|категори[яи]|список"),
        MUST("必做|must|必須|필수|imprescindible|obligatoire|pflicht|obrigatorio|essencial|обязательн.*"),
        PRIORITY("优先级|重要.*|priority|優先度|우선순위|prioridad|priorite|prioritat|prioridade|приоритет"),
        STEP("第一步|first ?step|最初の一歩|첫 ?단계|primer paso|premier pas|erster schritt|primeiro passo|первый шаг"),
        NOTE("备注|说明|描述|地点|教室|位置|description|notes?|location|メモ|備考|説明|場所|메모|비고|설명|장소|위치|notas?|descripcion|ubicacion|lugar|lieu|remarques?|notizen?|beschreibung|ort|descricao|local|заметк[аи]|примечание|описание|место"),
        ALERT("提醒|reminder|alerts?|リマインダー|通知|알림|recordatorio|aviso|rappel|alerte|erinnerung|lembrete|напоминание"),
        ;

        val names = Regex(names)
    }

    private val hourly = Regex("小[时時]|分[钟鐘]|hour|minute")
    private val chineseDay = Regex("(?:周|星期|礼拜)([一二三四五六日天])")
    private val YES = "是|はい|예|1|true|yes|y|√|✓|x|si|sí|oui|ja|sim|да".split('|').toSet()
    private val LEVELS = mapOf(
        Priority.HIGH to "高|high|1|重要|紧急|緊急|높음|상|alta|haute|hoch|высокий", Priority.MEDIUM to "中|medium|2|보통|중간|중|media|moyenne|mittel|média|средний", Priority.LOW to "低|low|3|낮음|하|baja|basse|niedrig|baixa|низкий",
    ).mapValues { it.value.split('|').toSet() }

    /** 开头带 BOM，Excel 打开才不会乱码。 */
    fun write(tasks: List<Task>): String = tasks.joinToString("\r\n", "\uFEFF" + Phrases.current.header.joinToString(",") + "\r\n", "\r\n") { t ->
        listOf(
            t.title, t.date?.toString().orEmpty(), t.time?.let { "%02d:%02d".format(it.hour, it.minute) }.orEmpty(), t.durationMin?.toString().orEmpty(),
            t.repeat?.let { r ->
                Phrases.current.repeat(r, t.date ?: LocalDate.MIN)
            }.orEmpty(),
            t.tags.joinToString(" "), if (t.must) Phrases.current.yes else "", Phrases.current.priority(t.priority),
            t.firstStep, t.note, t.alerts?.let(Phrases.current::alerts).orEmpty(),
        ).joinToString(",") { cell(it) }
    }

    /** 以 = + - @ 开头的单元格会被 Excel 当公式执行，前面加单引号。 */
    internal fun cell(s: String): String {
        val safe = if (s.isNotEmpty() && s[0] in "=+-@") "'$s" else s
        return if (safe.any { it in ",\"\n\r" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    /** 不像表格时返回 null。 */
    fun read(text: String, now: LocalDateTime, sleep: SleepWindow? = null): List<Task>? {
        val first = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return null
        val sep = listOf('\t', ',', ';').maxByOrNull { c -> first.count { it == c } }!!
        if (first.none { it == sep }) return null
        val rows = rows(text, sep).filter { r -> r.any { it.isNotBlank() } }
        val head = rows.first().map { it.trim() }
        grid(head, rows.drop(1), now, sleep)?.let { return it }
        val cols = head.map { h ->
            val forms = listOf(Parser.normalize(h), String(CharArray(h.length) { Tongue.fold(h[it]) }))
            Col.entries.firstOrNull { c -> forms.any { c.names.matches(it) } }
        }
        if (Col.TITLE !in cols) return null
        return rows.drop(1).mapNotNull { row ->
            fun get(c: Col) = cols.indices.filter { cols[it] == c }.mapNotNull { row.getOrNull(it)?.trim()?.ifEmpty { null } }.joinToString(" ")
            val title = get(Col.TITLE).removePrefix("'").ifEmpty { return@mapNotNull null }
            val time = clock(get(Col.TIME))
            val end = clock(get(Col.END_TIME))
            // 按小时重复的：时间列是下一次，重复列里另有起止时段
            val rule = get(Col.REPEAT)
            val intraday = hourly.containsMatchIn(rule.lowercase())
            // 标题原样保留，其余列拼成一句交给识别器
            val p = QuickAdd.parse(
                listOf(isoDate(get(Col.DATE)), if (intraday) "" else if (end.isNotEmpty() && time.isNotEmpty()) "$time-$end" else time, rule, get(Col.ALERT)).filter { it.isNotEmpty() }.joinToString(" ") + " 「$title」",
                now, sleep,
            )
            p.toTask(now).copy(
                title = title.take(200),
                time = if (intraday && time.isNotEmpty()) QuickAdd.parse("tomorrow $time", now).time else p.time,
                durationMin = get(Col.DURATION).let { d -> d.toIntOrNull() ?: QuickAdd.parse("x $d", now).durationMin }?.takeIf { it in 1..720 } ?: p.durationMin,
                tags = get(Col.TAGS).split(Regex("[\\s,，、;；#]+")).filter { it.isNotEmpty() },
                must = get(Col.MUST).lowercase() in YES,
                priority = get(Col.PRIORITY).lowercase().let { p -> LEVELS.entries.firstOrNull { p in it.value }?.key ?: Priority.NONE },
                firstStep = get(Col.STEP),
                note = get(Col.NOTE).take(2000),
            )
        }
    }

    /** 课程表：第一行是周一到周日，第一列是时间，格子里是课名。 */
    private fun grid(head: List<String>, rows: List<List<String>>, now: LocalDateTime, sleep: SleepWindow?): List<Task>? {
        val days = head.withIndex().mapNotNull { (i, h) -> chineseDay.find(Parser.normalize(h))?.let { i to DayOfWeek.of("一二三四五六日".indexOf(it.groupValues[1].replace('天', '日')) + 1) } }.ifEmpty { Tongue.weekdays(head) }
        if (days.size < 3) return null
        val firstDay = days.first().first
        return rows.flatMap { row ->
            val label = row.take(firstDay).joinToString(" ") { it.trim() }.trim()
            val slot = QuickAdd.parse("${now.toLocalDate().plusDays(1)} " + label.replace('\n', ' '), now, sleep)
            days.mapNotNull { (i, dow) ->
                val lines = row.getOrNull(i)?.trim()?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                val title = lines.firstOrNull() ?: return@mapNotNull null
                // 法定假期不上课
                val rule = Repeat(RepeatUnit.WEEK, weekdays = setOf(dow), except = Except.HOLIDAY)
                val passed = slot.time != null && slot.time <= now.toLocalTime()
                Task(
                    id = UUID.randomUUID().toString(), title = title.take(200),
                    date = rule.firstOnOrAfter(now.toLocalDate().plusDays(if (passed) 1 else 0)), time = slot.time, durationMin = slot.durationMin, repeat = rule,
                    note = (lines.drop(1) + if (slot.time == null && label.isNotEmpty()) listOf(label) else emptyList()).joinToString(" "),
                )
            }
        }
    }

    private fun isoDate(s: String) = Regex("(\\d{4})[/.](\\d{1,2})[/.](\\d{1,2})").replace(s, "$1-$2-$3")
    private fun clock(s: String) = Regex("^(\\d{1,2}:\\d{2}):\\d{2}").replace(s, "$1").let { if (Regex("\\d:\\d{2}").matches(it)) "0$it" else it }

    private fun rows(text: String, sep: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() {
            row += cell.toString()
            cell.clear()
        }
        fun endRow() {
            endCell()
            rows += row
            row = mutableListOf()
        }
        while (i < text.length) {
            val c = text[i++]
            when {
                quoted && c == '"' && text.getOrNull(i) == '"' -> cell.append(text[i++])
                c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
                quoted -> cell.append(c)
                c == sep -> endCell()
                c == '\n' -> endRow()
                c != '\r' -> cell.append(c)
            }
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }
}

object PlainText {
    fun write(tasks: List<Task>, today: LocalDate): String =
        tasks.sortedWith(compareBy({ it.date ?: LocalDate.MAX }, { it.time ?: LocalTime.MAX })).joinToString("\n") { QuickAdd.format(it, today) }
}
