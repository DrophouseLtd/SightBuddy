package com.example.sightbuddy.core.llm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The GPUs Gemma is no longer recommended on (issue #33): Mali-G3x and
 * Mali-G5x. The Play ANRs and the native crash came from Mali-G52/G57-class
 * phones. Everything else, and an unknown GPU, keeps today's behaviour.
 */
class GpuClassTest {

    @Test
    fun entryAndMainstreamMaliAreWeak() {
        for (renderer in listOf("Mali-G52 MC2", "Mali-G57 MC2", "Mali-G31 MP2", "Mali-G51", "mali-g52")) {
            assertTrue(renderer, GpuClass.isWeak(renderer))
        }
    }

    @Test
    fun aMaliBehindAngleIsStillFound() {
        assertTrue(GpuClass.isWeak("ANGLE (ARM, Mali-G57 MC2, OpenGL ES 3.2)"))
    }

    @Test
    fun newerThreeDigitMaliAreNotOnTheList() {
        for (renderer in listOf("Mali-G510", "Mali-G310", "Mali-G610 MC6", "Mali-G710 MC10", "Mali-G715-Immortalis MC11")) {
            assertFalse(renderer, GpuClass.isWeak(renderer))
        }
    }

    @Test
    fun otherMaliAndOtherMakersAreNotOnTheList() {
        for (renderer in listOf(
            "Mali-G76 MC4",
            "Mali-G68 MC4",
            "Mali-G78 MP14",
            "Adreno (TM) 660",
            "Adreno (TM) 619",
            "ANGLE (Samsung Xclipse 940) on Vulkan 1.3.279",
            "PowerVR Rogue GE8320",
        )) {
            assertFalse(renderer, GpuClass.isWeak(renderer))
        }
    }

    @Test
    fun anUnknownGpuIsNotWeak() {
        assertFalse(GpuClass.isWeak(null))
        assertFalse(GpuClass.isWeak(""))
    }
}
