package moe.ouom.kantodo.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SumsTest {
    @Test fun `出的题都在一百以内，两个数都是两位数`() {
        val random = Random(7)
        var plus = 0
        repeat(5000) {
            val s = Sums.next(random)
            assertTrue(s.a in 11..100 && s.b in 11..99, s.text)
            assertTrue(s.answer in 11..100, "${s.text} = ${s.answer}")
            if (s.plus) { assertEquals(s.a + s.b, s.answer); plus++ } else assertEquals(s.a - s.b, s.answer)
        }
        assertTrue(plus in 2000..3000, "$plus")
    }

    @Test fun `不会连着出同一道`() {
        val random = Random(1)
        var last = Sums.next(random)
        repeat(2000) {
            val s = Sums.next(random, last)
            assertNotEquals(last, s)
            last = s
        }
    }

    @Test fun `对错`() {
        val s = Sum(47, 38, true)
        assertEquals("47 + 38", s.text)
        assertTrue(Sums.right(s, "85"))
        assertFalse(Sums.right(s, "84"))
        assertFalse(Sums.right(s, ""))
        assertFalse(Sums.right(s, "8 5"))
        assertEquals("100 − 11", Sum(100, 11, false).text)
        assertTrue(Sums.right(Sum(100, 11, false), "89"))
        assertEquals(10, Sums.NEEDED)
    }
}
