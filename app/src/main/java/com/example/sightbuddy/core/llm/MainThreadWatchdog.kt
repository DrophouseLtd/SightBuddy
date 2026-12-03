package com.example.sightbuddy.core.llm

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Watches the main thread while Gemma works (issue #33). Every [INTERVAL_MS] it
 * posts an empty task to the main thread and waits for it to run; if it has
 * not run after [GemmaHealth.STALL_MS], [onStall] is told, once per watch:
 * one long freeze is one stall. A slow answer does not block the main thread
 * and is never a stall.
 *
 * Only while the app is in front ([inFront], asked before each task is sent
 * and while waiting for it): in the background Android may freeze the whole
 * process, and the time frozen must not read as a stall. The clock leaves out
 * deep sleep for the same reason.
 */
class MainThreadWatchdog(
    private val post: (Runnable) -> Unit,
    private val inFront: () -> Boolean,
    private val clock: () -> Long = SystemClock::uptimeMillis,
    private val onStall: (gapMs: Long) -> Unit,
) {
    @Volatile
    private var watching: Thread? = null

    @Synchronized
    fun start() {
        if (watching != null) return
        // Set before it runs: the thread stops as soon as it is no longer the one set.
        val thread = Thread({ watch() }, "gemma-watchdog").apply { isDaemon = true }
        watching = thread
        thread.start()
    }

    @Synchronized
    fun stop() {
        watching?.interrupt()
        watching = null
    }

    private fun watch() {
        val me = Thread.currentThread()
        var told = false
        try {
            while (watching === me) {
                if (!inFront()) {
                    Thread.sleep(INTERVAL_MS)
                    continue
                }
                val sent = clock()
                val ran = AtomicBoolean(false)
                post(Runnable { ran.set(true) })
                while (watching === me && !ran.get()) {
                    // Out of front while waiting: the process may be frozen next, and the
                    // time frozen would read as a stall. This wait is dropped.
                    if (!inFront()) break
                    val gap = clock() - sent
                    if (!told && GemmaHealth.isStall(gap)) {
                        told = true
                        onStall(gap)
                    }
                    Thread.sleep(POLL_MS)
                }
                Thread.sleep(INTERVAL_MS)
            }
        } catch (_: InterruptedException) {
            // Stopped.
        }
    }

    private companion object {
        const val INTERVAL_MS = 250L
        const val POLL_MS = 50L
    }
}
