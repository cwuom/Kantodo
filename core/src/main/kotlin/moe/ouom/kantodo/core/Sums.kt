package moe.ouom.kantodo.core

import kotlin.random.Random

data class Sum(val a: Int, val b: Int, val plus: Boolean) {
    val answer: Int get() = if (plus) a + b else a - b
    val text: String get() = "$a ${if (plus) "+" else "−"} $b"
}

/** 强制关闭灰屏前的口算。 */
object Sums {
    const val NEEDED = 10

    /** 出一道题，两个加数和结果都是两位数。[not] 是上一题，避免重复。 */
    fun next(random: Random = Random.Default, not: Sum? = null): Sum {
        while (true) {
            val s = if (random.nextBoolean()) {
                val a = random.nextInt(11, 90)
                Sum(a, random.nextInt(11, 101 - a), true)
            } else {
                val a = random.nextInt(22, 101)
                Sum(a, random.nextInt(11, a - 10), false)
            }
            if (s != not) return s
        }
    }

    fun right(sum: Sum, typed: String): Boolean = typed.toIntOrNull() == sum.answer
}
