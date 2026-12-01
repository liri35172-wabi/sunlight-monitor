package org.wabi.sunlight.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class SunlightMathTest {
    @Test fun creditsBrightOnWristSampleWithinOneInterval() {
        assertEquals(1_200L, SunlightMath.accumulate(300, 2_000f, 1_800, 900, true))
    }
    @Test fun doesNotCreditBelowThresholdOrOffWrist() {
        assertEquals(300L, SunlightMath.accumulate(300, 1_799f, 1_800, 900, true))
        assertEquals(300L, SunlightMath.accumulate(300, 2_000f, 1_800, 900, false))
    }
    @Test fun boundsIntervalsAndIgnoresNegativeTime() {
        assertEquals(900L, SunlightMath.accumulate(0, 2_000f, 1_800, 3_600, true))
        assertEquals(0L, SunlightMath.accumulate(-10, 2_000f, 1_800, -4, true))
    }
}
