package moe.ouom.kantodo.core

import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.w3c.dom.Element

/** 从应用的字符串资源读取文字，[qualifier] 为空时是英文。 */
class ResWords private constructor(val qualifier: String) : Words {
    override val locale: Locale = if (qualifier.isEmpty()) Locale.ENGLISH else Locale.forLanguageTag(qualifier.replace("-r", "-"))

    /** 单复数条目的键是“名称:数量”。 */
    val texts: Map<String, String> = buildMap {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(RES, (if (qualifier.isEmpty()) "values" else "values-$qualifier") + "/strings.xml")).documentElement
        val nodes = root.childNodes
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as? Element ?: continue
            if (e.tagName == "string") put(e.getAttribute("name"), clean(e.textContent))
            else e.getElementsByTagName("item").let { items ->
                for (k in 0 until items.length) (items.item(k) as Element).let { put("${e.getAttribute("name")}:${it.getAttribute("quantity")}", clean(it.textContent)) }
            }
        }
    }

    override fun text(key: Txt, args: Array<out Any?>): String = texts.getValue(key.name.lowercase()).let { if (args.isEmpty()) it else it.format(locale, *args) }

    override fun count(key: Qty, n: Int, args: Array<out Any?>): String {
        val name = key.name.lowercase()
        return (texts["$name:one"].takeIf { n == 1 } ?: texts.getValue("$name:other")).format(locale, *args)
    }

    private fun clean(s: String) = s.removeSurrounding("\"").replace("\\n", "\n").replace("\\'", "'").replace("\\@", "@").replace("\\?", "?")

    companion object {
        private val RES = File("../androidApp/src/main/res")
        private val loaded = HashMap<String, ResWords>()

        /** 除英文以外的语言。 */
        val translated: List<String> = RES.listFiles().orEmpty().filter { File(it, "strings.xml").exists() && it.name != "values" }.map { it.name.removePrefix("values-") }.sorted()

        fun of(qualifier: String): ResWords = loaded.getOrPut(qualifier) { ResWords(qualifier) }

        fun <T> speaking(qualifier: String, block: () -> T): T {
            val before = Words.current
            Words.current = of(qualifier)
            try { return block() } finally { Words.current = before }
        }
    }
}

/** 测试默认使用中文。 */
class ChineseByDefault : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        Words.current = ResWords.of("zh-rCN")
    }
}
