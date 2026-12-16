package moe.ouom.kantodo.core

/** 专注计时。只记结束时刻而不是逐秒递减，进程被杀后恢复仍然准确。时间单位为毫秒。 */
data class FocusTimer(
    val totalMs: Long,
    val leftMs: Long,
    val endsAt: Long? = null,
) {
    val running: Boolean get() = endsAt != null

    fun left(now: Long): Long = (endsAt?.minus(now) ?: leftMs).coerceIn(0, totalMs)
    fun progress(now: Long): Float = if (totalMs == 0L) 1f else 1f - left(now).toFloat() / totalMs
    fun finished(now: Long): Boolean = left(now) == 0L
    fun spent(now: Long): Long = totalMs - left(now)

    fun start(now: Long): FocusTimer = if (running || finished(now)) this else copy(endsAt = now + leftMs)
    fun pause(now: Long): FocusTimer = if (!running) this else copy(leftMs = left(now), endsAt = null)

    fun extend(ms: Long, now: Long): FocusTimer {
        val newLeft = left(now) + ms
        return FocusTimer(totalMs + ms, newLeft, if (running) now + newLeft else null)
    }

    companion object {
        fun ofMinutes(minutes: Int) = FocusTimer(minutes * 60_000L, minutes * 60_000L)
    }
}
