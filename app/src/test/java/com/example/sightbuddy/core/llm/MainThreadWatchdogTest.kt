package com.example.sightbuddy.core.llm

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The watchdog that notices the main thread freezing while Gemma works (issue
 * #33): one long freeze is one stall per watch, a main thread that answers is
 * never a stall, and nothing counts while the app is not in front (Android may
 * freeze a background app, and that time must not read as a stall).
 *
 * The clock is fake and jumps a second at every reading, so a task that is not
 * run passes the 3 s limit within a few polls.
 */
class MainThreadWatchdogTest {

    private val jumpingClock = AtomicLong(0).let { t -> { t.addAndGet(1_000) } }

    @Test(timeout = 5_000)
    fun aMainThreadThatNeverAnswersIsOneStallPerWatch() {
        val stalls = AtomicInteger(0)
        val first = CountDownLatch(1)
        val dog = MainThreadWatchdog(post = {}, inFront = { true }, clock = jumpingClock) {
            stalls.incrementAndGet()
            first.countDown()
        }
        dog.start()
        try {
            assertTrue("No stall was told", first.await(3, TimeUnit.SECONDS))
            Thread.sleep(400) // many more polls of the same freeze
            assertEquals(1, stalls.get())
        } finally {
            dog.stop()
        }
    }

    @Test(timeout = 5_000)
    fun aNewWatchCanTellAgain() {
        val stalls = AtomicInteger(0)
        val told = CountDownLatch(2)
        val dog = MainThreadWatchdog(post = {}, inFront = { true }, clock = jumpingClock) {
            stalls.incrementAndGet()
            told.countDown()
        }
        dog.start()
        Thread.sleep(400)
        dog.stop()
        dog.start()
        try {
            assertTrue("The second watch told nothing", told.await(3, TimeUnit.SECONDS))
            assertEquals(2, stalls.get())
        } finally {
            dog.stop()
        }
    }

    @Test(timeout = 5_000)
    fun aMainThreadThatAnswersIsNeverAStall() {
        val stalls = AtomicInteger(0)
        val sent = AtomicInteger(0)
        val dog = MainThreadWatchdog(
            post = { sent.incrementAndGet(); it.run() },
            inFront = { true },
            clock = jumpingClock,
        ) { stalls.incrementAndGet() }
        dog.start()
        Thread.sleep(700)
        dog.stop()
        assertTrue("Nothing was sent", sent.get() > 0)
        assertEquals(0, stalls.get())
    }

    @Test(timeout = 5_000)
    fun outOfFrontNothingIsSentAndNothingCounts() {
        val stalls = AtomicInteger(0)
        val sent = AtomicInteger(0)
        val dog = MainThreadWatchdog(post = { sent.incrementAndGet() }, inFront = { false }, clock = jumpingClock) {
            stalls.incrementAndGet()
        }
        dog.start()
        Thread.sleep(600)
        dog.stop()
        assertEquals(0, sent.get())
        assertEquals(0, stalls.get())
    }

    @Test(timeout = 5_000)
    fun leavingTheFrontWhileWaitingDropsTheWait() {
        val stalls = AtomicInteger(0)
        val sent = AtomicInteger(0)
        val asked = AtomicInteger(0)
        // In front when the first task is sent, out of front from then on.
        val dog = MainThreadWatchdog(
            post = { sent.incrementAndGet() },
            inFront = { asked.incrementAndGet() == 1 },
            clock = jumpingClock,
        ) { stalls.incrementAndGet() }
        dog.start()
        Thread.sleep(600)
        dog.stop()
        assertEquals(1, sent.get())
        assertEquals(0, stalls.get())
    }
}
