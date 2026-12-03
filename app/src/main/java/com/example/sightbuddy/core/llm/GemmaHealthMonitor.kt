package com.example.sightbuddy.core.llm

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.core.content.edit
import com.example.sightbuddy.core.llm.GemmaHealth.Problem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Notices when the phone struggles with Gemma (issue #33), with the rules in
 * [GemmaHealth]. [LocalGemma] marks its work with [begin] and [end]: the load
 * with its warm-up, and each answer.
 *
 * - While Gemma works, a mark with this process's id is on disk. If the
 *   process dies with it there, the next launch asks Android how it ended.
 * - While Gemma works, [MainThreadWatchdog] watches the main thread.
 * - [startFailed] when Gemma would not start on the GPU.
 * - The screen reader going off while Gemma works and coming back soon after
 *   (Android killed TalkBack for memory).
 *
 * [pending] holds the pop-up's text once one is due; the app shows it when
 * Gemma is not working ([busy] false) and calls [answered].
 */
class GemmaHealthMonitor(context: Context, private val version: Int) {

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var working = 0

    private val _busy = MutableStateFlow(false)

    /** Gemma is loading, warming up or answering. */
    val busy = _busy.asStateFlow()

    private val _pending = MutableStateFlow<GemmaHealth.Notice?>(null)

    /** The pop-up that is due, or null. */
    val pending = _pending.asStateFlow()

    private val lastExitChecked = CompletableDeferred<Unit>()

    private val watchdog = MainThreadWatchdog(
        post = { main.post(it) },
        inFront = ::inFront,
        onStall = { gap -> problem(Problem.STALL, "main thread did not answer for $gap ms") },
    )

    // The screen reader going off and coming back while Gemma works: Android killed
    // TalkBack for memory (seen on a test phone, 2026-11-21). Told on the main thread.
    private var readerOffAt: Long? = null
    private var readerOffWhileWorking = false
    private val readerListener = AccessibilityManager.TouchExplorationStateChangeListener { on -> readerChanged(on) }

    init {
        // A pop-up due from the last run that was never shown (the app was left first).
        val r = record()
        if (GemmaHealth.shouldShow(r)) _pending.value = GemmaHealth.notice(r)
        Thread({ checkLastExit() }, "gemma-health").start()
        app.getSystemService(AccessibilityManager::class.java)?.addTouchExplorationStateChangeListener(readerListener)
    }

    @Synchronized
    private fun readerChanged(on: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!on) {
            readerOffAt = now
            readerOffWhileWorking = working > 0
            return
        }
        val offAt = readerOffAt ?: return
        readerOffAt = null
        if (GemmaHealth.screenReaderDropped(offAt, now, readerOffWhileWorking)) {
            problem(Problem.SCREEN_READER_DROPPED, "the screen reader was off for ${now - offAt} ms while Gemma worked")
        }
    }

    /** Waits until the last run's end has been looked at, so a launch load can wait for the answer. */
    suspend fun awaitLastExitCheck() = lastExitChecked.await()

    @Synchronized
    fun begin() {
        if (working++ > 0) return
        // Written now, not later: if the process dies the next moment, the mark must be there.
        prefs.edit(commit = true) {
            putInt(KEY_WORKING_PID, Process.myPid())
            putLong(KEY_WORKING_SINCE, System.currentTimeMillis())
            putInt(KEY_WORKING_VERSION, version)
        }
        _busy.value = true
        watchdog.start()
    }

    @Synchronized
    fun end() {
        if (working == 0 || --working > 0) return
        watchdog.stop()
        prefs.edit {
            remove(KEY_WORKING_PID)
            remove(KEY_WORKING_SINCE)
            remove(KEY_WORKING_VERSION)
        }
        _busy.value = false
    }

    fun startFailed(why: String) = problem(Problem.START_FAILED, why)

    /** The pop-up was shown and answered, or passed over: not again in this version. */
    @Synchronized
    fun answered() {
        store(GemmaHealth.shown(record()))
        _pending.value = null
    }

    /** Debug builds: as if [problem] had happened, to try the pop-up. */
    fun simulate(problem: Problem) = problem(problem, "simulated")

    /** Debug builds: forget this version's record, so the pop-up can be tried again. */
    @Synchronized
    fun resetForDebug() {
        store(GemmaHealth.Record(version))
        _pending.value = null
    }

    /** What this version has seen, for the feedback email. */
    fun record(): GemmaHealth.Record {
        val stored = if (prefs.contains(KEY_VERSION)) {
            GemmaHealth.Record(
                version = prefs.getInt(KEY_VERSION, 0),
                shown = prefs.getBoolean(KEY_SHOWN, false),
                deaths = prefs.getInt(KEY_DEATHS, 0),
                stalls = prefs.getInt(KEY_STALLS, 0),
                startFailures = prefs.getInt(KEY_START_FAILURES, 0),
                screenReaderDrops = prefs.getInt(KEY_SCREEN_READER_DROPS, 0),
            )
        } else {
            null
        }
        return GemmaHealth.current(stored, version)
    }

    @Synchronized
    private fun problem(problem: Problem, detail: String) {
        Log.w(TAG, "Gemma problem: $problem ($detail)")
        val r = GemmaHealth.record(record(), problem)
        store(r)
        if (GemmaHealth.shouldShow(r)) _pending.value = GemmaHealth.notice(r)
    }

    private fun store(r: GemmaHealth.Record) = prefs.edit {
        putInt(KEY_VERSION, r.version)
        putBoolean(KEY_SHOWN, r.shown)
        putInt(KEY_DEATHS, r.deaths)
        putInt(KEY_STALLS, r.stalls)
        putInt(KEY_START_FAILURES, r.startFailures)
        putInt(KEY_SCREEN_READER_DROPS, r.screenReaderDrops)
    }

    /**
     * Whether the last process died while Gemma worked, and of it. Its mark is
     * cleared here; a mark of this very process (a new screen in the same run)
     * is left alone. A mark from another app version is dropped: the version
     * the problem belonged to is gone.
     */
    private fun checkLastExit() {
        try {
            val pid = prefs.getInt(KEY_WORKING_PID, 0)
            if (pid == 0 || pid == Process.myPid()) return
            val since = prefs.getLong(KEY_WORKING_SINCE, 0L)
            val markVersion = prefs.getInt(KEY_WORKING_VERSION, 0)
            prefs.edit(commit = true) {
                remove(KEY_WORKING_PID)
                remove(KEY_WORKING_SINCE)
                remove(KEY_WORKING_VERSION)
            }
            val manager = app.getSystemService(ActivityManager::class.java) ?: return
            val exit = manager.getHistoricalProcessExitReasons(app.packageName, pid, 1).firstOrNull() ?: return
            Log.i(TAG, "Last run ended while Gemma worked: ${GemmaHealth.exitName(exit.reason)}, importance ${exit.importance}")
            if (GemmaHealth.lastRunDiedOfGemma(markVersion, version, since, exit.timestamp, exit.reason, exit.importance)) {
                problem(Problem.DIED, GemmaHealth.exitName(exit.reason))
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Could not read how the last run ended", e)
        } finally {
            lastExitChecked.complete(Unit)
        }
    }

    private fun inFront(): Boolean {
        val info = RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance <= RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }

    private companion object {
        const val TAG = "GemmaHealth"
        const val PREFS = "sight_buddy_gemma_health"
        const val KEY_WORKING_PID = "working_pid"
        const val KEY_WORKING_SINCE = "working_since"
        const val KEY_WORKING_VERSION = "working_version"
        const val KEY_VERSION = "version"
        const val KEY_SHOWN = "shown"
        const val KEY_DEATHS = "deaths"
        const val KEY_STALLS = "stalls"
        const val KEY_START_FAILURES = "start_failures"
        const val KEY_SCREEN_READER_DROPS = "screen_reader_drops"
    }
}
