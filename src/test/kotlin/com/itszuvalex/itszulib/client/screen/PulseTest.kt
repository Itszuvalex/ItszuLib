package com.itszuvalex.itszulib.client.screen

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PulseTest {
    @Test
    fun At_RisesAndFallsEveryPeriod() {
        assertEquals(Pulse.MIN, Pulse.at(0), 1e-4f)
        assertEquals(1f, Pulse.at(Pulse.PERIOD / 2), 1e-4f)
        assertEquals(Pulse.MIN, Pulse.at(Pulse.PERIOD), 1e-4f)
        assertTrue((0..Pulse.PERIOD).all { Pulse.at(it) in Pulse.MIN - 1e-4f..1.0001f }, "never out of sight")
    }

    @Test
    fun Color_StrengthIsOpacity() {
        assertEquals(0xFF123456.toInt(), Pulse.color(0x123456, 1f))
        assertEquals(0x80123456.toInt(), Pulse.color(0xFF123456.toInt(), .5f))
        assertEquals(0x00123456, Pulse.color(0x123456, -1f))
    }
}
