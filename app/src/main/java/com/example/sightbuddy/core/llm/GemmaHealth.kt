package com.example.sightbuddy.core.llm

import android.annotation.SuppressLint
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo

/**
 * When the phone seems to struggle with Gemma, and when to say so (issue #33).
 *
 * On weak GPUs Gemma's GPU work starved the screen: Play showed ANRs with the
 * main thread waiting on a GPU fence while Gemma warmed up, and a native crash
 * on LiteRT-LM's own GPU thread. Nothing here turns anything off. One pop-up
 * recommends turning local AI off, at most once per app version whatever
 * happened: "Keep it on" means silence until the next version, so a phone that
 * is only slow is never nagged.
 *
 * What counts: the app died while Gemma was working ([diedOfGemma]); the main
 * thread did not answer for [STALL_MS] while Gemma worked, [STALLS_TO_COUNT]
 * times in the version; Gemma would not start on the GPU; the screen reader
 * dropped out while Gemma worked ([screenReaderDropped]: on a phone short of
 * memory Android killed TalkBack while Gemma loaded). A slow answer is not
 * measured and never counts.
 */
object GemmaHealth {

    enum class Problem { DIED, STALL, START_FAILED, SCREEN_READER_DROPPED }

    /** Which pop-up text fits what happened. */
    enum class Notice { STRUGGLES, COULD_NOT_START }

    /** The main thread not answering this long while Gemma works is a stall. */
    const val STALL_MS = 3_000L

    /** One stall is ignored: a single hiccup must not ask anything. */
    const val STALLS_TO_COUNT = 2

    /**
     * The screen reader off for at most this long, gone off while Gemma worked:
     * Android killed it for memory and it came back. Off for longer was the
     * user's own choice.
     */
    const val SCREEN_READER_BACK_MS = 30_000L

    /** What happened in one app version, and whether the pop-up was shown in it. */
    data class Record(
        val version: Int,
        val shown: Boolean = false,
        val deaths: Int = 0,
        val stalls: Int = 0,
        val startFailures: Int = 0,
        val screenReaderDrops: Int = 0,
    )

    /** The record for [version]: the stored one if it is for this version, else a clean one. */
    fun current(stored: Record?, version: Int): Record =
        if (stored?.version == version) stored else Record(version)

    fun record(r: Record, problem: Problem): Record = when (problem) {
        Problem.DIED -> r.copy(deaths = r.deaths + 1)
        Problem.STALL -> r.copy(stalls = r.stalls + 1)
        Problem.START_FAILED -> r.copy(startFailures = r.startFailures + 1)
        Problem.SCREEN_READER_DROPPED -> r.copy(screenReaderDrops = r.screenReaderDrops + 1)
    }

    /** The pop-up was shown (and answered or passed over) in this version. */
    fun shown(r: Record): Record = r.copy(shown = true)

    fun shouldShow(r: Record): Boolean = notice(r) != null && !r.shown

    /** The text that fits, or null when nothing counts yet. */
    fun notice(r: Record): Notice? = when {
        r.deaths > 0 || r.screenReaderDrops > 0 || r.stalls >= STALLS_TO_COUNT -> Notice.STRUGGLES
        r.startFailures > 0 -> Notice.COULD_NOT_START
        else -> null
    }

    fun isStall(gapMs: Long): Boolean = gapMs >= STALL_MS

    /**
     * Whether the screen reader dropped out because of Gemma: it went off while
     * Gemma worked and came back within [SCREEN_READER_BACK_MS]. On a phone short
     * of memory Android kills TalkBack while Gemma loads, and the user hears
     * TalkBack stop and start again; that is the report this guards against.
     */
    fun screenReaderDropped(offAtMs: Long, onAtMs: Long, offWhileWorking: Boolean): Boolean =
        offWhileWorking && onAtMs - offAtMs in 0..SCREEN_READER_BACK_MS

    /**
     * Whether a process that died while Gemma was working died of it, from
     * Android's exit record. A native crash counts wherever the app was; an ANR,
     * a low-memory kill or a force-stop only while the user had the app in front
     * (in the background they are ordinary). Updates, our own Java crashes and
     * ordinary exits never count.
     */
    fun diedOfGemma(reason: Int, importance: Int): Boolean = when (reason) {
        ApplicationExitInfo.REASON_CRASH_NATIVE -> true
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_USER_REQUESTED -> importance <= RunningAppProcessInfo.IMPORTANCE_VISIBLE
        else -> false
    }

    /**
     * Whether the work mark an earlier run left, and how that run ended, mean
     * it died of Gemma: the mark is from this app version (a problem of another
     * version belongs to that version), the exit came after the work began, and
     * the exit counts ([diedOfGemma]).
     */
    fun lastRunDiedOfGemma(
        markVersion: Int,
        version: Int,
        workSince: Long,
        exitTimestamp: Long,
        reason: Int,
        importance: Int,
    ): Boolean = markVersion == version && exitTimestamp >= workSince && diedOfGemma(reason, importance)

    /** Plain words for an exit reason, for the feedback email. Newer reasons are plain numbers on older Androids. */
    @SuppressLint("InlinedApi")
    fun exitName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_ANR -> "not responding (ANR)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped by the user"
        ApplicationExitInfo.REASON_USER_STOPPED -> "stopped by the user"
        ApplicationExitInfo.REASON_EXIT_SELF -> "closed normally"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by the system"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "too much resource use"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission change"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency died"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "app update"
        ApplicationExitInfo.REASON_OTHER -> "other"
        ApplicationExitInfo.REASON_UNKNOWN -> "unknown"
        else -> "reason $reason"
    }
}

/**
 * The GPUs Gemma is not recommended on (issue #33), from the GL renderer
 * string: Mali-G3x and Mali-G5x, two digits, so the newer Mali-G310 and G510
 * are not caught. Unknown means not weak: nothing changes for it.
 */
object GpuClass {
    private val WEAK_MALI = Regex("""\bMali-G[35]\d(?!\d)""", RegexOption.IGNORE_CASE)

    fun isWeak(renderer: String?): Boolean = renderer != null && WEAK_MALI.containsMatchIn(renderer)
}
