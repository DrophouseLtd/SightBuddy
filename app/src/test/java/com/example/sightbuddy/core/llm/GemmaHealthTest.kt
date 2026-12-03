package com.example.sightbuddy.core.llm

import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import com.example.sightbuddy.core.llm.GemmaHealth.Notice
import com.example.sightbuddy.core.llm.GemmaHealth.Problem
import com.example.sightbuddy.core.llm.GemmaHealth.Record
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the phone seems to struggle with Gemma (issue #33): what counts as a
 * problem, and the one pop-up per app version that recommends turning local
 * AI off. Nothing is ever turned off by itself, and the pop-up must never
 * come back in the same version, however often a problem happens.
 */
class GemmaHealthTest {

    private val foreground = RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    private val visible = RunningAppProcessInfo.IMPORTANCE_VISIBLE
    private val cached = RunningAppProcessInfo.IMPORTANCE_CACHED

    // --- What an exit while Gemma was working means ---

    @Test
    fun aNativeCrashCountsWhereverTheAppWas() {
        assertTrue(GemmaHealth.diedOfGemma(ApplicationExitInfo.REASON_CRASH_NATIVE, foreground))
        assertTrue(GemmaHealth.diedOfGemma(ApplicationExitInfo.REASON_CRASH_NATIVE, cached))
    }

    @Test
    fun anAnrALowMemoryKillOrAForceStopCountOnlyInTheForeground() {
        for (reason in listOf(
            ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_LOW_MEMORY,
            ApplicationExitInfo.REASON_USER_REQUESTED,
        )) {
            assertTrue("reason $reason in the foreground", GemmaHealth.diedOfGemma(reason, foreground))
            assertTrue("reason $reason while visible", GemmaHealth.diedOfGemma(reason, visible))
            assertFalse("reason $reason in the background", GemmaHealth.diedOfGemma(reason, cached))
        }
    }

    @Test
    fun anUpdateAJavaCrashOrAnOrdinaryExitNeverCount() {
        for (reason in listOf(
            ApplicationExitInfo.REASON_PACKAGE_UPDATED,
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_EXIT_SELF,
            ApplicationExitInfo.REASON_OTHER,
            ApplicationExitInfo.REASON_UNKNOWN,
        )) {
            assertFalse("reason $reason", GemmaHealth.diedOfGemma(reason, foreground))
        }
    }

    // --- The mark an earlier run left ---

    @Test
    fun aMarkFromThisVersionAndAnExitAfterTheWorkBeganCounts() {
        assertTrue(
            GemmaHealth.lastRunDiedOfGemma(
                markVersion = 21, version = 21, workSince = 1_000, exitTimestamp = 5_000,
                reason = ApplicationExitInfo.REASON_CRASH_NATIVE, importance = foreground,
            )
        )
    }

    @Test
    fun aMarkFromAnotherVersionNeverCounts() {
        assertFalse(
            GemmaHealth.lastRunDiedOfGemma(
                markVersion = 20, version = 21, workSince = 1_000, exitTimestamp = 5_000,
                reason = ApplicationExitInfo.REASON_CRASH_NATIVE, importance = foreground,
            )
        )
    }

    @Test
    fun anExitFromBeforeTheWorkBeganIsNotAboutIt() {
        assertFalse(
            GemmaHealth.lastRunDiedOfGemma(
                markVersion = 21, version = 21, workSince = 5_000, exitTimestamp = 1_000,
                reason = ApplicationExitInfo.REASON_CRASH_NATIVE, importance = foreground,
            )
        )
    }

    @Test
    fun theExitRulesStillApplyToAMark() {
        assertFalse(
            GemmaHealth.lastRunDiedOfGemma(
                markVersion = 21, version = 21, workSince = 1_000, exitTimestamp = 5_000,
                reason = ApplicationExitInfo.REASON_ANR, importance = cached,
            )
        )
        assertFalse(
            GemmaHealth.lastRunDiedOfGemma(
                markVersion = 21, version = 21, workSince = 1_000, exitTimestamp = 5_000,
                reason = ApplicationExitInfo.REASON_PACKAGE_UPDATED, importance = foreground,
            )
        )
    }

    // --- TalkBack dropping out (the screen reader killed for memory and restarted) ---

    @Test
    fun theScreenReaderGoingOffWhileGemmaWorksAndComingBackSoonCounts() {
        assertTrue(GemmaHealth.screenReaderDropped(offAtMs = 10_000, onAtMs = 12_500, offWhileWorking = true))
    }

    @Test
    fun theScreenReaderGoingOffWhenGemmaIsNotWorkingDoesNotCount() {
        assertFalse(GemmaHealth.screenReaderDropped(offAtMs = 10_000, onAtMs = 12_500, offWhileWorking = false))
    }

    @Test
    fun aScreenReaderTurnedOffForLongerIsTheUsersChoice() {
        assertFalse(GemmaHealth.screenReaderDropped(offAtMs = 10_000, onAtMs = 10_000 + 30_001, offWhileWorking = true))
        assertTrue(GemmaHealth.screenReaderDropped(offAtMs = 10_000, onAtMs = 10_000 + 30_000, offWhileWorking = true))
    }

    @Test
    fun oneDropIsEnoughAndSaysThePhoneStruggles() {
        val r = GemmaHealth.record(Record(version = 21), Problem.SCREEN_READER_DROPPED)
        assertEquals(1, r.screenReaderDrops)
        assertTrue(GemmaHealth.shouldShow(r))
        assertEquals(Notice.STRUGGLES, GemmaHealth.notice(r))
    }

    @Test
    fun dropsAfterThePopUpDoNotBringItBackInTheSameVersion() {
        var r = GemmaHealth.shown(GemmaHealth.record(Record(version = 21), Problem.SCREEN_READER_DROPPED))
        repeat(4) { r = GemmaHealth.record(r, Problem.SCREEN_READER_DROPPED) }
        assertEquals(5, r.screenReaderDrops)
        assertFalse(GemmaHealth.shouldShow(r))
    }

    // --- Stalls ---

    @Test
    fun aStallIsThreeSecondsOrMore() {
        assertFalse(GemmaHealth.isStall(2_999))
        assertTrue(GemmaHealth.isStall(3_000))
    }

    @Test
    fun oneStallIsIgnoredTwoInTheSameVersionCount() {
        val one = GemmaHealth.record(Record(version = 21), Problem.STALL)
        assertFalse(GemmaHealth.shouldShow(one))
        val two = GemmaHealth.record(one, Problem.STALL)
        assertTrue(GemmaHealth.shouldShow(two))
    }

    @Test
    fun stallsFromAnEarlierVersionAreForgotten() {
        val stored = Record(version = 20, stalls = 1)
        val now = GemmaHealth.current(stored, version = 21)
        assertEquals(0, now.stalls)
        assertFalse(GemmaHealth.shouldShow(GemmaHealth.record(now, Problem.STALL)))
    }

    // --- Other problems ---

    @Test
    fun oneDeathOrOneFailedStartIsEnough() {
        assertTrue(GemmaHealth.shouldShow(GemmaHealth.record(Record(version = 21), Problem.DIED)))
        assertTrue(GemmaHealth.shouldShow(GemmaHealth.record(Record(version = 21), Problem.START_FAILED)))
    }

    @Test
    fun noProblemNoPopUp() {
        assertFalse(GemmaHealth.shouldShow(Record(version = 21)))
    }

    // --- Once per version ---

    @Test
    fun afterThePopUpNoProblemBringsItBackInTheSameVersion() {
        var r = GemmaHealth.shown(GemmaHealth.record(Record(version = 21), Problem.DIED))
        repeat(5) {
            r = GemmaHealth.record(r, Problem.DIED)
            r = GemmaHealth.record(r, Problem.STALL)
            r = GemmaHealth.record(r, Problem.START_FAILED)
            r = GemmaHealth.record(r, Problem.SCREEN_READER_DROPPED)
            assertFalse(GemmaHealth.shouldShow(r))
        }
    }

    @Test
    fun aNewVersionMayAskAgainButOnlyAfterANewProblem() {
        val old = GemmaHealth.shown(GemmaHealth.record(Record(version = 20), Problem.DIED))
        val now = GemmaHealth.current(old, version = 21)
        assertFalse(now.shown)
        assertFalse("A new version alone is no reason to ask", GemmaHealth.shouldShow(now))
        assertTrue(GemmaHealth.shouldShow(GemmaHealth.record(now, Problem.DIED)))
    }

    @Test
    fun theSameVersionKeepsItsRecord() {
        val stored = Record(version = 21, shown = true, deaths = 1)
        assertEquals(stored, GemmaHealth.current(stored, version = 21))
    }

    @Test
    fun nothingStoredStartsClean() {
        assertEquals(Record(version = 21), GemmaHealth.current(null, version = 21))
    }

    // --- Which message ---

    @Test
    fun aFailedStartOnItsOwnSaysItCouldNotStart() {
        assertEquals(Notice.COULD_NOT_START, GemmaHealth.notice(Record(version = 21, startFailures = 1)))
    }

    @Test
    fun aDeathOrStallsSayThePhoneStruggles() {
        assertEquals(Notice.STRUGGLES, GemmaHealth.notice(Record(version = 21, deaths = 1)))
        assertEquals(Notice.STRUGGLES, GemmaHealth.notice(Record(version = 21, stalls = 2)))
        assertEquals(Notice.STRUGGLES, GemmaHealth.notice(Record(version = 21, deaths = 1, startFailures = 1)))
    }

    @Test
    fun noProblemNoMessage() {
        assertNull(GemmaHealth.notice(Record(version = 21, stalls = 1)))
    }

    // --- The feedback email's words for an exit ---

    @Test
    fun exitReasonsHavePlainNames() {
        assertEquals("native crash", GemmaHealth.exitName(ApplicationExitInfo.REASON_CRASH_NATIVE))
        assertEquals("not responding (ANR)", GemmaHealth.exitName(ApplicationExitInfo.REASON_ANR))
        assertEquals("low memory", GemmaHealth.exitName(ApplicationExitInfo.REASON_LOW_MEMORY))
        assertEquals("app update", GemmaHealth.exitName(ApplicationExitInfo.REASON_PACKAGE_UPDATED))
        assertEquals("reason 999", GemmaHealth.exitName(999))
    }
}
