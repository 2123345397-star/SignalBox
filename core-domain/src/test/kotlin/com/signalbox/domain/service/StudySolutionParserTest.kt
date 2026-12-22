package com.signalbox.domain.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StudySolutionParserTest {

    @Test
    fun `parses four standard sections cleanly`() {
        val raw = """
            【参考答案】B（8个）
            【知识点】二叉树第 i 层最多有 2^(i-1) 个结点。
            【解题思路】直接代入公式计算即可。
            【分步解析】1. 令 i = 4；2. 2^(4-1) = 8。
        """.trimIndent()

        val card = StudySolutionParser.parse(raw)
        assertTrue(card.isStructured)
        assertEquals("B（8个）", card.answer)
        assertEquals("二叉树第 i 层最多有 2^(i-1) 个结点。", card.knowledgePoint)
        assertEquals("直接代入公式计算即可。", card.approach)
        assertEquals("1. 令 i = 4；2. 2^(4-1) = 8。", card.steps)
    }

    @Test
    fun `falls back gracefully when response has no section tags`() {
        val card = StudySolutionParser.parse("本题考察链表插入复杂度，答案为 O(1)。")
        assertFalse(card.isStructured)
        assertEquals("本题考察链表插入复杂度，答案为 O(1)。", card.rawFallback)
    }

    @Test
    fun `preserves numbered multi-question response without mixing answers`() {
        val multi = """
            第1题：
            【参考答案】B
            【分步解析】栈是后进先出。

            第2题：
            【参考答案】A
            【分步解析】队列是先进先出。
        """.trimIndent()
        val card = StudySolutionParser.parse(multi)
        assertFalse(card.isStructured)
        assertTrue(card.rawFallback.contains("第1题"))
        assertTrue(card.rawFallback.contains("第2题"))
    }
}
