package ru.redpillcloud.redshift

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import ru.redpillcloud.redshift.service.AutoFailover

class AutoTimingTest {
    @Test fun stalledReserveDoesNotBlockAnotherAfterRegularsFail() = runBlocking {
        val probe = Probe {
            when (it) {
                "regular" -> null
                "reserve1" -> awaitCancellation()
                else -> 80
            }
        }
        val auto = AutoFailover("group", listOf("regular", "reserve1", "reserve2"), setOf("reserve1", "reserve2"), probe)
        assertEquals("reserve2", withTimeout(3_200) { auto.pickBest() })
        assertEquals(listOf("reserve2"), probe.choices)
    }

    @Test fun reserveGraceStartsOnlyAfterAllRegularChecksFail() = runBlocking {
        val probe = Probe {
            when (it) {
                "regular" -> { delay(1_750); null }
                "reserve1" -> { delay(1_950); 62 }
                else -> 45
            }
        }
        val auto = AutoFailover("group", listOf("regular", "reserve1", "reserve2"), setOf("reserve1", "reserve2"), probe)
        assertEquals("reserve1", auto.pickBest())
    }

    private class Probe(private val measure: suspend (String) -> Int?) : AutoFailover.Api {
        val choices = mutableListOf<String>()
        override suspend fun delay(tag: String) = measure(tag)
        override suspend fun select(group: String, tag: String): Boolean {
            choices.add(tag)
            return true
        }
    }

    @Test fun noWaitingForUnrelatedStalledRoute() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        val probe = Probe {
            if (it == "first") { started.await(); 75 }
            else try { started.complete(Unit); awaitCancellation() }
            finally { finished.complete(Unit) }
        }
        val auto = AutoFailover("group", listOf("first","slow"), emptySet(), probe)
        assertEquals("first", withTimeout(1_000) { auto.pickBest() })
        assertTrue(finished.isCompleted)
    }

    @Test fun stalledFirstDoesNotBlockWorkingCity() = runBlocking {
        val probe = Probe { if (it == "first") awaitCancellation() else 70 }
        val auto = AutoFailover("group", listOf("first","city","reserve"), setOf("reserve"), probe)
        assertEquals("city", withTimeout(3_000) { auto.pickBest() })
        assertEquals(listOf("city"), probe.choices)
    }

    @Test fun slowerPreferredHasTimeToRespond() = runBlocking {
        val probe = Probe { if (it == "first") delay(180); 50 }
        val auto = AutoFailover("group", listOf("first","city"), emptySet(), probe)
        assertEquals("first", auto.pickBest())
    }

    @Test fun reserveWaitsForOrdinaryProfiles() = runBlocking {
        val probe = Probe { if (it == "first") delay(1_750); 50 }
        val auto = AutoFailover("group", listOf("first","reserve"), setOf("reserve"), probe)
        assertEquals("first", auto.pickBest())
    }

    @Test fun independentProbeTimeoutDoesNotLoseAResult() = runBlocking {
        val probe = Probe { if (it == "first") withTimeout(20) { awaitCancellation() } else 50 }
        val auto = AutoFailover("group", listOf("first","reserve"), setOf("reserve"), probe)
        assertEquals("reserve", withTimeout(1_000) { auto.pickBest() })
    }

    @Test fun reconfirmQuicklyWithoutSwitchingOnASingleFailure() = runBlocking {
        var online = true
        val probe = Probe { if (online || it == "city") 10 else null }
        val auto = AutoFailover("group", listOf("first","city"), emptySet(), probe)
        assertEquals(10_000L, auto.nextCheckMs)
        assertEquals("first", auto.pickBest())
        assertEquals(30_000L, auto.nextCheckMs)
        online = false
        assertFalse(auto.tick())
        assertEquals(3_000L, auto.nextCheckMs)
        online = true
        assertFalse(auto.tick())
        assertEquals(30_000L, auto.nextCheckMs)
        online = false
        assertFalse(auto.tick())
        assertTrue(auto.tick())
        assertEquals(listOf("first", "city"), probe.choices)
        assertEquals(30_000L, auto.nextCheckMs)
    }

    @Test fun cancelledSelectionCannotCommit() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val probe = Probe { started.complete(Unit); awaitCancellation() }
        val auto = AutoFailover("group", listOf("first","city"), emptySet(), probe)
        val job = launch { auto.pickBest() }
        started.await()
        job.cancelAndJoin()
        assertTrue(probe.choices.isEmpty())
        assertNull(auto.current)
    }
}
