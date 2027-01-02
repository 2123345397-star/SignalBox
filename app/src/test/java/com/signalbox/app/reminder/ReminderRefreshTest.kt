package com.signalbox.app.reminder

import kotlinx.coroutines.Job
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class ReminderRefreshTest {
    @Test
    fun editingDeadlineReplacesOldPlanOnceWithoutRestart() = runBlocking {
        val original = LocalDateTime.of(2027, 1, 1, 15, 0)
        val now = original.minusHours(2)
        var item = SignalItem(
            id = "assignment", title = "作业", normalizedTitle = "作业",
            primarySource = SignalSource.XUEXITONG, deadline = original,
            createdAt = now, updatedAt = now, reminderOffsetsHours = listOf(1)
        )
        val plans = mutableListOf<List<LocalDateTime>>()
        val refresh = ReminderRefresh(this) {
            yield() // Room suspends before the alarms can be replaced.
            plans.add(UrgencyAndConflictCalculator.buildEscalatingReminderPlan(item, now).map { it.triggerAt })
        }
        refresh.now(false)
        item = item.copy(deadline = original.plusHours(1))
        refresh.request()
        item = item.copy(deadline = original.plusHours(2))
        refresh.request()
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(listOf(listOf(original.minusHours(1)), listOf(original.plusHours(1))), plans)
    }

    @Test
    fun immediateRefreshSupersedesPendingRequestAndPreservesForce() = runBlocking {
        val calls = mutableListOf<Boolean>()
        val refresh = ReminderRefresh(this) { calls.add(it) }
        refresh.request()
        refresh.now(true)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(listOf(true), calls)
    }
}
