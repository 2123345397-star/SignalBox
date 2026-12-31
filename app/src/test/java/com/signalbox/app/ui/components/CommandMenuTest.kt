package com.signalbox.app.ui.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CommandMenuTest {
    @Test
    fun bridgeStartsBeforeContact() {
        val justJoined = halfSeparation(0.65f)
        assertEquals(18f, 2 * (justJoined - GlassRadius))
        assertTrue(innerEdge(halfSeparation(0.64f) / GlassRadius) > 0)
        assertEquals(0f, innerEdge(justJoined / GlassRadius))
        assertEquals(0f, innerEdge(halfSeparation(1f) / GlassRadius))
    }

    @Test
    fun springOvershootsOnceAndSettles() {
        val samples = (0..1000).map { SingleRebound.transform(it / 1000f) }
        val peak = samples.indexOf(samples.max())
        assertEquals(0f, samples.first())
        assertTrue(samples[peak] in 1.06f..1.07f)
        assertTrue(samples.take(peak + 1).zipWithNext().all { (a, b) -> a <= b })
        assertTrue(samples.drop(peak).zipWithNext().all { (a, b) -> a >= b })
        assertEquals(1f, samples.last())
    }

    @Test
    fun searchUsesLabelsGroupsAndAliases() {
        fun search(query: String) = Command.entries.filter { it.matches(query, showCompleted = true) }
        assertEquals(Command.entries, search("   "))
        assertEquals(listOf(Command.IMPORT), search("  qq "))
        assertEquals(listOf(Command.COURSES, Command.NOTIFICATIONS), search("学习与提醒"))
        assertEquals(listOf(Command.COMPLETED), search("隐藏已完成"))
        assertTrue(search("显示已完成").isEmpty())
        assertTrue(Command.COMPLETED.matches("显示已完成", showCompleted = false))
        assertTrue(search("不存在").isEmpty())
    }

    @Test
    fun eachShortcutSelectsOneCommand() {
        assertEquals(Command.entries.size, Command.entries.distinctBy { it.key }.size)
    }
}
