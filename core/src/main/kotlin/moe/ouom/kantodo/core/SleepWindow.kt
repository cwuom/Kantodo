package moe.ouom.kantodo.core

import java.time.LocalDateTime
import java.time.LocalTime

private const val DAY = 24 * 60

/** 睡眠时段，当天第几分钟。规则需与 guard/android-ksu/guard.sh 保持一致。 */
data class SleepWindow(val bed: Int, val wake: Int) {
    init {
        require(bed in 0 until DAY && wake in 0 until DAY)
    }

    val lengthMin: Int get() = Math.floorMod(wake - bed, DAY)
    val isValid: Boolean get() = lengthMin in MIN_LENGTH..MAX_LENGTH
    val bedTime: LocalTime get() = LocalTime.of(bed / 60, bed % 60)
    val wakeTime: LocalTime get() = LocalTime.of(wake / 60, wake % 60)

    fun contains(now: LocalTime): Boolean = Math.floorMod(now.minuteOfDay - bed, DAY) < lengthMin

    /** 距离睡觉的分钟数，时段内为 0。 */
    fun minutesUntilBed(now: LocalDateTime): Int =
        if (contains(now.toLocalTime())) 0 else Math.floorMod(bed - now.toLocalTime().minuteOfDay, DAY)

    /** 白天的进度，起床为 0，睡觉为 1，时段内恒为 1。 */
    fun dayProgress(now: LocalDateTime): Float {
        if (contains(now.toLocalTime())) return 1f
        val awake = DAY - lengthMin
        return 1f - minutesUntilBed(now).toFloat() / awake
    }

    /** 新时段完整覆盖旧时段才算更严，更严的修改立即生效。 */
    fun isAtLeastAsStrictAs(old: SleepWindow): Boolean =
        Math.floorMod(old.bed - bed, DAY) + old.lengthMin <= lengthMin

    fun shiftBed(minutes: Int): SleepWindow = copy(bed = Math.floorMod(bed + minutes, DAY))
    fun shiftWake(minutes: Int): SleepWindow = copy(wake = Math.floorMod(wake + minutes, DAY))

    companion object {
        const val MIN_LENGTH = 30
        const val MAX_LENGTH = 12 * 60
        val DEFAULT = SleepWindow(23 * 60, 7 * 60)
    }
}

val LocalTime.minuteOfDay: Int get() = hour * 60 + minute
