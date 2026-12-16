package moe.ouom.kantodo.data

import androidx.room3.AutoMigration
import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.Upsert
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import moe.ouom.kantodo.core.AppUse
import moe.ouom.kantodo.core.Awake
import moe.ouom.kantodo.core.Mark
import moe.ouom.kantodo.core.Nap
import moe.ouom.kantodo.core.Night
import moe.ouom.kantodo.core.Outcome
import moe.ouom.kantodo.core.Priority
import moe.ouom.kantodo.core.Repeat
import moe.ouom.kantodo.core.SleepNight
import moe.ouom.kantodo.core.Species
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.Tree
import moe.ouom.kantodo.core.Usual
import moe.ouom.kantodo.core.Wake

/** 软删除标记，供撤销和同步使用。 */
@Entity(tableName = "task")
data class TaskRow(
    @PrimaryKey val id: String,
    val title: String,
    val firstStep: String,
    val epochDay: Long?,
    val minute: Int?,
    val durationMin: Int?,
    val must: Boolean,
    val priority: Int,
    val tags: String,
    val createdAt: Long,
    val updatedAt: Long,
    val doneAt: Long?,
    val deletedAt: Long?,
    /** 见 Task.startedAt。 */
    val startedAt: Long? = null,
    @ColumnInfo(defaultValue = "") val note: String,
    /** RRULE，空串为不重复。 */
    @ColumnInfo(defaultValue = "") val repeat: String,
    val series: String?,
    /** 逗号分隔的分钟数。null 为自动，空串为不提醒。 */
    val alerts: String?,
    /**

     */
    val usual: String? = null,
)

/** 专注记录，id 为该轮专注的编号。 */
@Entity(tableName = "tree")
data class TreeRow(
    @PrimaryKey val id: String,
    val taskId: String?,
    val title: String,
    val species: Int,
    val startedAt: Long,
    val spentMs: Long,
)

/** 缺勤、请假和改期记录。 */
@Entity(tableName = "mark")
data class MarkRow(
    @PrimaryKey val id: String,
    val taskId: String,
    val series: String,
    val title: String,
    val epochDay: Long,
    val minute: Int?,
    val outcome: Int,
    val must: Boolean,
    val hourly: Boolean,
    val toDay: Long?,
)

/** 每晚锁屏次数，从守护进程日志提取，日志会轮转。 */
@Entity(tableName = "night")
data class NightRow(@PrimaryKey val epochDay: Long, val locks: Int, val awakeSec: Int, val lastMinute: Int?)

/** 识别出的睡眠，时间为 epoch 秒。系统原始记录只保留一周多。 */
@Entity(tableName = "sleep")
data class SleepRow(
    @PrimaryKey val epochDay: Long,
    val down: Long,
    val asleep: Long,
    val woke: Long,
    val awakeMin: Int,
    val lateMin: Int,
    /** 每行一次醒来：开始秒、分钟、种类、应用，逗号分隔。 */
    val wakes: String,
    /** 睡前使用的应用，每行：包名、分钟。 */
    val apps: String,
    val confidence: Int,
    val flags: Int,
    val planBed: Int?,
    val planWake: Int?,
    val edited: Boolean,
    val skipped: Boolean,
    val stirs: Int,
)

/** 小睡。[real] 为用户确认结果，未确认为 null。 */
@Entity(tableName = "nap", primaryKeys = ["epochDay", "asleep"])
data class NapRow(val epochDay: Long, val asleep: Long, val woke: Long, val confidence: Int, val flags: Int, val real: Boolean?)

/** 每天每个应用的前台时长。 */
@Entity(tableName = "usage", primaryKeys = ["epochDay", "app"])
data class UseRow(val epochDay: Long, val app: String, val seconds: Int)

@Dao
interface UseDao {
    @Query("SELECT * FROM usage ORDER BY epochDay")
    fun observe(): Flow<List<UseRow>>

    @Query("SELECT * FROM usage WHERE epochDay = :day")
    suspend fun on(day: Long): List<UseRow>

    @Query("SELECT DISTINCT epochDay FROM usage WHERE epochDay >= :from")
    suspend fun daysSince(from: Long): List<Long>

    @Upsert
    suspend fun put(rows: List<UseRow>)

    /** 删除重算后不再出现的应用。 */
    @Query("DELETE FROM usage WHERE epochDay = :day AND app NOT IN (:keep)")
    suspend fun trim(day: Long, keep: List<String>)
}

@Dao
interface NapDao {
    @Query("SELECT * FROM nap ORDER BY asleep")
    fun observe(): Flow<List<NapRow>>

    @Query("SELECT * FROM nap ORDER BY asleep")
    suspend fun all(): List<NapRow>

    @Upsert
    suspend fun put(rows: List<NapRow>)

    /** 清除当天未经用户确认的小睡。 */
    @Query("DELETE FROM nap WHERE epochDay = :day AND real IS NULL")
    suspend fun clear(day: Long)

    @Query("UPDATE nap SET real = :real WHERE epochDay = :day AND asleep = :asleep")
    suspend fun mark(day: Long, asleep: Long, real: Boolean?)
}

@Dao
interface SleepDao {
    @Query("SELECT * FROM sleep ORDER BY epochDay")
    fun observe(): Flow<List<SleepRow>>

    @Query("SELECT * FROM sleep ORDER BY epochDay")
    suspend fun all(): List<SleepRow>

    @Query("SELECT * FROM sleep WHERE epochDay = :day")
    suspend fun get(day: Long): SleepRow?

    @Upsert
    suspend fun put(rows: List<SleepRow>)

    @Query("DELETE FROM sleep WHERE epochDay = :day")
    suspend fun drop(day: Long)
}

@Dao
interface MarkDao {
    @Query("SELECT * FROM mark")
    fun observe(): Flow<List<MarkRow>>

    @Query("SELECT * FROM mark")
    suspend fun all(): List<MarkRow>

    /** 已存在的不覆盖，以保留补签和请假。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(rows: List<MarkRow>)

    @Upsert
    suspend fun put(rows: List<MarkRow>)

    @Query("UPDATE mark SET outcome = :outcome WHERE id = :id")
    suspend fun setOutcome(id: String, outcome: Int)

    /** 任务移回原日期时撤销对应记录。 */
    @Query("DELETE FROM mark WHERE taskId = :taskId AND epochDay = :day AND toDay IS :toDay")
    suspend fun undo(taskId: String, day: Long, toDay: Long?)

    @Query("SELECT * FROM night")
    fun observeNights(): Flow<List<NightRow>>

    @Query("SELECT * FROM night")
    suspend fun nights(): List<NightRow>

    @Upsert
    suspend fun putNights(rows: List<NightRow>)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM task WHERE deletedAt IS NULL")
    fun observe(): Flow<List<TaskRow>>

    @Query("SELECT * FROM task WHERE deletedAt IS NULL")
    suspend fun all(): List<TaskRow>

    @Query("SELECT * FROM task WHERE deletedAt IS NULL AND doneAt IS NULL AND epochDay IS NOT NULL")
    suspend fun dated(): List<TaskRow>

    @Query("SELECT * FROM task WHERE id = :id AND deletedAt IS NULL")
    suspend fun get(id: String): TaskRow?

    @Query("SELECT * FROM task WHERE (series = :series OR id = :series) AND id != :except AND doneAt IS NULL AND deletedAt IS NULL")
    suspend fun openInSeries(series: String, except: String): List<TaskRow>

    @Upsert
    suspend fun put(rows: List<TaskRow>)

    @Query("UPDATE task SET doneAt = :doneAt, updatedAt = :now WHERE id = :id")
    suspend fun setDone(id: String, doneAt: Long?, now: Long)

    @Query("UPDATE task SET startedAt = :startedAt, updatedAt = :now WHERE id = :id")
    suspend fun setStarted(id: String, startedAt: Long?, now: Long)

    /** 已签到但未完成。 */
    @Query("SELECT * FROM task WHERE startedAt IS NOT NULL AND doneAt IS NULL AND deletedAt IS NULL")
    suspend fun started(): List<TaskRow>

    @Query("UPDATE task SET deletedAt = :deletedAt, updatedAt = :now WHERE id IN (:ids)")
    suspend fun setDeleted(ids: List<String>, deletedAt: Long?, now: Long)
}

@Dao
interface TreeDao {
    @Query("SELECT * FROM tree ORDER BY startedAt")
    fun observe(): Flow<List<TreeRow>>

    @Query("SELECT * FROM tree WHERE startedAt >= :from")
    suspend fun since(from: Long): List<TreeRow>

    @Upsert
    suspend fun put(row: TreeRow)
}

@Database(
    entities = [TaskRow::class, TreeRow::class, MarkRow::class, NightRow::class, SleepRow::class, UseRow::class, NapRow::class],
    version = 6,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
    ],
)
abstract class KantodoDb : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun trees(): TreeDao
    abstract fun marks(): MarkDao
    abstract fun sleep(): SleepDao
    abstract fun uses(): UseDao
    abstract fun naps(): NapDao
}

fun TaskRow.toTask() = Task(
    id = id,
    title = title,
    firstStep = firstStep,
    date = epochDay?.let(LocalDate::ofEpochDay),
    time = minute?.let { LocalTime.of(it / 60, it % 60) },
    durationMin = durationMin,
    must = must,
    priority = Priority.entries.getOrElse(priority) { Priority.NONE },
    tags = tags.split('\n').filter { it.isNotEmpty() },
    createdAt = createdAt,
    doneAt = doneAt,
    note = note,
    repeat = if (repeat.isEmpty()) null else Repeat.parseRule(repeat),
    series = series,
    alerts = alerts?.split(',')?.mapNotNull { it.toIntOrNull() },
    startedAt = startedAt,
    usual = usual?.split('|')?.takeIf { it.size == 2 }?.let { (minute, length) ->
        Usual(minute.toIntOrNull()?.takeIf { it in 0..1439 }?.let { LocalTime.of(it / 60, it % 60) }, length.toIntOrNull())
    },
)

fun Task.toRow(now: Long) = TaskRow(
    id = id,
    title = title,
    firstStep = firstStep,
    epochDay = date?.toEpochDay(),
    minute = time?.let { it.hour * 60 + it.minute },
    durationMin = durationMin,
    must = must,
    priority = priority.ordinal,
    tags = tags.joinToString("\n"),
    createdAt = createdAt,
    updatedAt = now,
    doneAt = doneAt,
    startedAt = startedAt,
    deletedAt = null,
    note = note,
    repeat = repeat?.toRule().orEmpty(),
    series = series,
    alerts = alerts?.joinToString(","),
    usual = usual?.let { u -> "${u.time?.let { it.hour * 60 + it.minute } ?: ""}|${u.durationMin ?: ""}" },
)

fun MarkRow.toMark() = Mark(
    id, taskId, series, title, LocalDate.ofEpochDay(epochDay), minute?.let { LocalTime.of(it / 60, it % 60) },
    Outcome.entries.getOrElse(outcome) { Outcome.MISSED }, must, hourly, toDay?.let(LocalDate::ofEpochDay),
)

fun Mark.toRow() = MarkRow(id, taskId, series, title, day.toEpochDay(), time?.let { it.hour * 60 + it.minute }, outcome.ordinal, must, hourly, to?.toEpochDay())

fun NightRow.toNight() = Night(LocalDate.ofEpochDay(epochDay), locks, awakeSec, lastMinute?.let { LocalTime.of(it / 60, it % 60) })
fun Night.toRow() = NightRow(day.toEpochDay(), locks, awakeSec, last?.let { it.hour * 60 + it.minute })

fun TreeRow.toTree() = Tree(id, taskId, title, Species.entries.getOrElse(species) { Species.CAMPHOR }, startedAt, spentMs)
fun Tree.toRow() = TreeRow(id, taskId, title, species.ordinal, startedAt, spentMs)

fun NapRow.toNap() = Nap(LocalDate.ofEpochDay(epochDay), asleep, woke, confidence, flags, real)
fun Nap.toRow() = NapRow(day.toEpochDay(), asleep, woke, confidence, flags, real)

fun SleepRow.toNight() = SleepNight(
    LocalDate.ofEpochDay(epochDay), down, asleep, woke,
    wakes.lines().mapNotNull { l ->
        val p = l.split(',', limit = 4)
        if (p.size < 3) null else Wake(p[0].toLongOrNull() ?: return@mapNotNull null, p[1].toIntOrNull() ?: 1, Awake.entries.getOrElse(p[2].toIntOrNull() ?: 0) { Awake.USE }, p.getOrNull(3)?.ifEmpty { null })
    },
    awakeMin, lateMin,
    apps.lines().mapNotNull { l -> l.split(',', limit = 2).takeIf { it.size == 2 }?.let { AppUse(it[0], it[1].toIntOrNull() ?: 0) } },
    confidence, flags, planBed, planWake, edited, skipped, stirs,
)

fun SleepNight.toRow() = SleepRow(
    day.toEpochDay(), down, asleep, woke, awakeMin, lateMin,
    wakes.joinToString("\n") { "${it.at},${it.minutes},${it.kind.ordinal},${it.app.orEmpty()}" },
    apps.joinToString("\n") { "${it.app},${it.minutes}" },
    confidence, flags, planBed, planWake, edited, skipped, stirs,
)
