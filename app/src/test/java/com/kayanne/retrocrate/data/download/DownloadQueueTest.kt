package com.kayanne.retrocrate.data.download

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class DownloadQueueTest {

    @Test
    fun runsOneAtATimeInTheOrderAsked() = runBlocking {
        val lines = CopyOnWriteArrayList<List<String>>()
        val queue = DownloadQueue { lines += it }
        val log = CopyOnWriteArrayList<String>()
        val gates = listOf("a", "b", "c").associateWith { CompletableDeferred<Unit>() }
        val jobs = listOf("a", "b", "c").map { key ->
            async(Dispatchers.Default) {
                queue.run(key) {
                    log += "start $key"
                    gates.getValue(key).await()
                    log += "end $key"
                }
            }.also { while (lines.none { key in it } && log.none { it == "start $key" }) yield() }
        }
        // a runs; b and c wait, in order.
        while (lines.lastOrNull() != listOf("b", "c")) yield()
        assertEquals(listOf("start a"), log.toList())
        gates.getValue("a").complete(Unit)
        while (log.size < 3) yield()
        assertEquals(listOf("start a", "end a", "start b"), log.toList())
        gates.getValue("b").complete(Unit)
        gates.getValue("c").complete(Unit)
        jobs.forEach { it.await() }
        assertEquals(listOf("start a", "end a", "start b", "end b", "start c", "end c"), log.toList())
        assertEquals(emptyList<String>(), lines.last())
    }

    @Test
    fun stoppingOneThatsWaitingTakesItOutOfLine() = runBlocking {
        val lines = CopyOnWriteArrayList<List<String>>()
        val queue = DownloadQueue { lines += it }
        val gate = CompletableDeferred<Unit>()
        val ran = CopyOnWriteArrayList<String>()
        val a = launch(Dispatchers.Default) { queue.run("a") { ran += "a"; gate.await() } }
        while (ran.isEmpty()) yield()
        val b = launch(Dispatchers.Default) { queue.run("b") { ran += "b" } }
        val c = launch(Dispatchers.Default) { queue.run("c") { ran += "c" } }
        while (lines.lastOrNull()?.size != 2) yield()
        b.cancelAndJoin()
        assertEquals(listOf("c"), lines.last())
        gate.complete(Unit)
        a.join(); c.join()
        assertEquals(listOf("a", "c"), ran.toList())
    }
}
