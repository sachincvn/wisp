package com.chavan.wisp.core.designsystem.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingTest {
    @Test fun tightensAsTextGrows() {
        assertEquals(-0.0128f, tracking(17), 0.0005f)
        assertEquals(-0.022f, tracking(34), 0.0005f)
        assertTrue(tracking(13) > tracking(17) && tracking(17) > tracking(34))
    }
}
