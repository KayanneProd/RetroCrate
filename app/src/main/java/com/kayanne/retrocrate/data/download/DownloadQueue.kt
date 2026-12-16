package com.kayanne.retrocrate.data.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * Runs downloads one at a time, in the order they were asked for. One transfer gets the whole
 * connection and finishes sooner, and hosts that allow a single download per person don't refuse
 * the second. [onWaiting] gets the keys still waiting, front of the line first, whenever that
 * changes, so each can show its place. Stopping one that's waiting just takes it out of the line.
 */
internal class DownloadQueue(private val onWaiting: (List<String>) -> Unit) {
    private class Ticket(val key: String) {
        val turn = CompletableDeferred<Unit>()
    }

    private val lock = Any()
    private var running: Ticket? = null
    private val line = ArrayDeque<Ticket>()

    suspend fun <T> run(key: String, block: suspend () -> T): T {
        val ticket = Ticket(key)
        // Joining the line and taking a free slot happen under one lock, so the order shown is
        // exactly the order things run in.
        synchronized(lock) {
            if (running == null) {
                running = ticket
                ticket.turn.complete(Unit)
            } else {
                line.addLast(ticket)
            }
        }
        publish()
        try {
            ticket.turn.await()
        } catch (e: CancellationException) {
            synchronized(lock) {
                // Still waiting: just leave the line. Otherwise our turn came as we were stopped:
                // pass it straight on.
                if (!line.remove(ticket) && running === ticket) handOff()
            }
            publish()
            throw e
        }
        try {
            return block()
        } finally {
            synchronized(lock) { if (running === ticket) handOff() }
            publish()
        }
    }

    // Called under [lock]: the next in line gets the slot.
    private fun handOff() {
        val next = line.removeFirstOrNull()
        running = next
        next?.turn?.complete(Unit)
    }

    // Delivered under the lock so an older snapshot can never land after a newer one. [onWaiting]
    // only updates state, so it's quick.
    private fun publish() {
        synchronized(lock) { onWaiting(line.map { it.key }) }
    }
}
