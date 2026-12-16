package moe.ouom.kantodo.core

import java.util.Locale

/** 界面文字的来源，由应用按当前语言提供。[Txt] 和 [Qty] 与应用的字符串资源一一对应。 */
interface Words {
    val locale: Locale
    fun text(key: Txt, args: Array<out Any?>): String
    fun count(key: Qty, n: Int, args: Array<out Any?>): String

    companion object {
        @Volatile
        lateinit var current: Words

        val chinese: Boolean get() = current.locale.language == "zh"
        val traditional: Boolean get() = chinese && (current.locale.script == "Hant" || current.locale.country in setOf("TW", "HK", "MO"))
    }
}

operator fun Txt.invoke(vararg args: Any?): String = Words.current.text(this, args)

/** [n] 决定单复数，同时是第一个参数。 */
operator fun Qty.invoke(n: Int, vararg args: Any?): String = Words.current.count(this, n, arrayOf(n, *args))

/** 用逗号连接，空的略过。 */
fun clauses(vararg parts: String?): String = parts.filterNot { it.isNullOrEmpty() }.joinToString(Txt.COMMA())

/** 用顿号连接。 */
fun listing(items: Iterable<String>): String = items.joinToString(Txt.LIST_COMMA())

/** 连接完整的句子。 */
fun sentences(vararg parts: String?): String = parts.filterNot { it.isNullOrEmpty() }.joinToString(Txt.SENTENCE_GAP())
