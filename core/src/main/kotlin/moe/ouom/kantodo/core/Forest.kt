package moe.ouom.kantodo.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.exp

data class Tree(
    val id: String,
    val taskId: String?,
    val title: String,
    val species: Species,
    val startedAt: Long,
    val spentMs: Long,
) {
    val minutes: Int get() = (spentMs / 60_000).toInt()
}

/** 树种，按累计专注时长解锁。 */
enum class Species(private val key: Txt, val unlockMinutes: Int) {
    CAMPHOR(Txt.TREE_CAMPHOR, 0), CHERRY(Txt.TREE_CHERRY, 60), MAPLE(Txt.TREE_MAPLE, 300), GINKGO(Txt.TREE_GINKGO, 900);

    val label: String get() = key()
}

object Forest {
    /** 短于此时长不留记录。 */
    const val MIN_MINUTES = 3

    /** 树的大小，0 到 1，前半小时增长较快。 */
    fun size(spentMs: Long): Float {
        val m = spentMs / 60_000f
        return ((1 - exp(-m / 48f)) / (1 - exp(-180f / 48f))).coerceIn(0f, 1f)
    }

    fun unlocked(totalMinutes: Int): List<Species> = Species.entries.filter { totalMinutes >= it.unlockMinutes }

    fun minutesOn(trees: List<Tree>, day: LocalDate, zone: ZoneId): Int =
        (trees.filter { it.day(zone) == day }.sumOf { it.spentMs } / 60_000).toInt()

    /** 连续种树的天数，今天还没种不算中断。 */
    fun streak(trees: List<Tree>, today: LocalDate, zone: ZoneId): Int {
        val days = trees.mapTo(HashSet()) { it.day(zone) }
        val from = if (today in days) today else today.minusDays(1)
        return generateSequence(from) { it.minusDays(1) }.takeWhile { it in days }.count()
    }

    fun Tree.day(zone: ZoneId): LocalDate = Instant.ofEpochMilli(startedAt).atZone(zone).toLocalDate()
}
