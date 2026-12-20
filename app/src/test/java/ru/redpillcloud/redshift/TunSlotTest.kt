package ru.redpillcloud.redshift

import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.junit.Assert.*
import org.junit.Test
import ru.redpillcloud.redshift.service.*

class TunSlotTest {
    private class Handle : Closeable {
        var closed = false
        fun duplicate(): Handle { check(!closed); return Handle() }
        override fun close() { check(!closed); closed = true }
    }
    @Test fun activeLeaseSurvivesRevocationWithoutReusingOldSession() {
        val slot = TunSlot(Handle::duplicate)
        val owner = Any()
        val key = slot.begin(owner)
        val tun = Handle()
        assertTrue(slot.publish(owner, key, tun))
        repeat(200) { slot.borrow(key)!!.use { assertFalse(it.closed) } }
        val lease = slot.borrow(key)!!
        slot.release(owner)
        slot.release(owner)
        assertTrue(tun.closed)
        assertFalse(lease.closed)
        lease.close()
        val fresh = slot.begin(owner)
        assertTrue(slot.publish(owner, fresh, Handle()))
        assertNull(slot.borrow(key))
        slot.release(owner, key)
        assertEquals(fresh, slot.ready())
    }
    @Test fun staleEstablishmentAndOldServiceCannotReplaceNewOne() {
        val slot = TunSlot(Handle::duplicate)
        val old = Any()
        val newer = Any()
        val key = slot.begin(old)
        val ok = slot.begin(newer)
        val stale = Handle()
        assertFalse(slot.publish(old, key, stale))
        assertTrue(stale.closed)
        assertTrue(slot.publish(newer, ok, Handle()))
        slot.release(old)
        assertEquals(ok, slot.ready())
        slot.release()
        assertNull(slot.borrow(ok))
    }
    @Test fun simultaneousStopDestroyAndRestart() {
        val pool = Executors.newFixedThreadPool(3)
        try {
            val slot = TunSlot(Handle::duplicate)
            val owner = Any()
            repeat(500) {
                val key = slot.begin(owner)
                val tun = Handle()
                assertTrue(slot.publish(owner, key, tun))
                val ready = CountDownLatch(1)
                val tasks = listOf(
                    pool.submit { ready.await(); slot.release(owner) },
                    pool.submit { ready.await(); slot.release() },
                    pool.submit { ready.await(); slot.borrow(key)?.use { check(!it.closed) } }
                )
                ready.countDown()
                tasks.forEach { it.get() }
                assertTrue(tun.closed)
                assertEquals(-1L, slot.ready())
            }
        } finally { pool.shutdownNow() }
    }
    @Test fun successfulStartKeepsSourceChoice() {
        val choice = AUTO_SERVER_ID + ".scope"
        assertEquals(choice, preserveAutoChoice(choice, AUTO_SERVER_ID))
        assertEquals("manual", preserveAutoChoice(choice, "manual"))
        assertEquals(AUTO_SERVER_ID, preserveAutoChoice(AUTO_SERVER_ID, AUTO_SERVER_ID))
    }
}
