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

    @Test
    fun `splits raw numbered questions preserving original indices`() {
        val raw = """
            5. 栈的特点是什么？
            A. FIFO B. LIFO
            6. 队列的特点是什么？
            A. FIFO B. LIFO
            7. 二叉树第4层最多几个结点？
            A. 4 B. 8
        """.trimIndent()
        val blocks = StudySolutionParser.splitRawTextIntoQuestionBlocks(raw)
        assertEquals(3, blocks.size)
        assertTrue(blocks[0].startsWith("5."))
        assertTrue(blocks[1].startsWith("6."))
        assertTrue(blocks[2].startsWith("7."))
    }

    @Test
    fun `batches 12 questions into 5-5-2 chunks within char cap`() {
        val blocks = (1..12).map { idx -> "$idx. 示例题干内容，请选出正确答案 A 或 B。" }
        val batches = StudySolutionParser.splitQuestionBatches(blocks, maxQuestionsPerBatch = 5, maxBatchChars = 3000)
        assertEquals(3, batches.size)
        assertEquals(5, batches[0].size)
        assertEquals(5, batches[1].size)
        assertEquals(2, batches[2].size)
        assertTrue(batches[2][1].startsWith("12."))
    }

    @Test
    fun `parses compact fast-mode answer lines preserving original numbers`() {
        val raw = """
            第7题｜B
            第8题｜A,C
            第12题｜正确
        """.trimIndent()
        val parsed = StudySolutionParser.parseCompactAnswers(raw)
        assertEquals(listOf("7" to "B", "8" to "A,C", "12" to "正确"), parsed)
        assertTrue(StudySolutionParser.parseCompactAnswers("第7题｜B\n解析：这是详细说明").isEmpty())
    }
}
