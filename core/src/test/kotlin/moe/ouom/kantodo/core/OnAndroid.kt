package moe.ouom.kantodo.core

import java.lang.reflect.InvocationTargetException
import org.junit.jupiter.api.Test

/**
 * 在安卓运行时上跑同一套测试，由 core/android-test.sh 调用。
 * 安卓的正则引擎是 ICU，有些写法和桌面 Java 的结果不一样。
 */
object OnAndroid {
    @JvmStatic
    fun main(args: Array<String>) {
        var failed = 0
        for (name in args) {
            val type = Class.forName("moe.ouom.kantodo.core.$name")
            for (m in type.declaredMethods.filter { it.isAnnotationPresent(Test::class.java) }.sortedBy { it.name }) {
                Words.current = ResWords.of("zh-rCN")
                val from = System.nanoTime()
                val error = try {
                    m.invoke(type.getDeclaredConstructor().newInstance()); null
                } catch (e: InvocationTargetException) { e.targetException }
                println("${if (error == null) "ok  " else "FAIL"} $name.${m.name} ${(System.nanoTime() - from) / 1_000_000} ms")
                if (error != null) { failed++; println(error.toString().take(4000)); error.stackTrace.filter { "kantodo" in it.className }.take(4).forEach { println("    at $it") } }
            }
        }
        println(if (failed == 0) "全部通过" else "失败 $failed 项")
        Runtime.getRuntime().exit(if (failed == 0) 0 else 1)
    }
}
