package ru.redpillcloud.redshift.service

import java.io.Closeable

/** A session key, not an OS descriptor, identifies the current TUN. Never reuse
 * a detached number after stop. The caller owns each short-lived borrow. */
internal class TunSlot<T : Closeable>(private val duplicate: (T) -> T) {
    private var owner: Any? = null
    private var current: T? = null
    private var epoch = 0L
    @Synchronized fun begin(service: Any): Long {
        release()
        owner = service
        return ++epoch
    }
    @Synchronized fun publish(service: Any, ticket: Long, handle: T): Boolean {
        if (owner !== service || epoch != ticket || current != null) {
            handle.close()
            return false
        }
        current = handle
        return true
    }
    @Synchronized fun ready(): Long = if (current != null) epoch else -1
    @Synchronized fun borrow(ticket: Long): T? =
        if (epoch == ticket) current?.let(duplicate) else null
    @Synchronized fun release(service: Any? = null, ticket: Long? = null) {
        if (service != null && service !== owner) return
        if (ticket != null && ticket != epoch) return
        val old = current
        current = null
        owner = null
        old?.close()
    }
}
