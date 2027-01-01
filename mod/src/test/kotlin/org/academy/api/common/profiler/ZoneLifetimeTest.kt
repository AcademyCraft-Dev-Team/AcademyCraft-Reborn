package org.academy.api.common.profiler

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ZoneLifetimeTest {
    @AfterEach
    fun clear() {
        ZoneProfiler.setEnabled(false)
        ZoneProfiler.reset()
    }

    @Test
    fun completedThreadsAreMergedAndLastCaptureSurvivesStop() {
        ZoneProfiler.setEnabled(true)
        val threads = List(1000) {
            Thread.ofVirtual().name("same").start { AcademyProfiler.runZone("one") {} }
        }
        threads.forEach { it.join() }
        ZoneProfiler.setEnabled(false)
        val snapshot = ZoneProfiler.snapshot().getValue("same")
        assertEquals(1000L, snapshot.childrenOf(ZoneProfiler.ROOT).single().count())
        val field = ZoneProfiler::class.java.getDeclaredField("sessions").apply { isAccessible = true }
        assertTrue((field.get(null) as Map<*, *>).isEmpty())
        ZoneProfiler.reset()
        assertTrue(ZoneProfiler.snapshot().isEmpty())
    }

    @Test
    fun uniqueThreadHistoryIsBoundedAndExplicitUnregisterKeepsCounts() {
        ZoneProfiler.setEnabled(true)
        repeat(1000) { index ->
            val thread = Thread.ofVirtual().name("worker-$index").start {
                AcademyProfiler.runZone("job") {}
                AcademyProfiler.unregisterThread(Thread.currentThread())
            }
            thread.join()
        }
        ZoneProfiler.setEnabled(false)
        val snapshot = ZoneProfiler.snapshot()
        assertEquals(257, snapshot.size)
        assertEquals(744L, snapshot.getValue("Other threads").childrenOf(ZoneProfiler.ROOT).single().count())
        assertEquals(1000L, snapshot.values.sumOf { it.childrenOf(ZoneProfiler.ROOT).single().count() })
    }

    @Test
    fun persistentWorkerRebindsAfterResetAndStop() {
        repeat(3) {
            ZoneProfiler.setEnabled(true)
            ZoneProfiler.push("old")
            ZoneProfiler.reset()
            ZoneProfiler.pop()
            AcademyProfiler.runZone("fresh") {}
            ZoneProfiler.setEnabled(false)
            ZoneProfiler.setEnabled(false)
            val snapshot = ZoneProfiler.snapshot().getValue(Thread.currentThread().name)
            assertEquals("fresh", snapshot.childrenOf(ZoneProfiler.ROOT).single().name())
        }
    }
}
