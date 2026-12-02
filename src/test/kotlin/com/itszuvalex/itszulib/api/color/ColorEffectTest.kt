package com.itszuvalex.itszulib.api.color

import io.netty.buffer.Unpooled
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ColorEffectTest {
    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()

    /** Each channel within one of [expected]'s (a quarter cycle is half way, give or take rounding). */
    private fun assertHalf(expected: Int, actual: Int) {
        for (shift in intArrayOf(0, 8, 16, 24)) {
            val d = ((expected ushr shift) and 255) - ((actual ushr shift) and 255)
            assertTrue(d in -1..1, "%08X vs %08X".format(expected, actual))
        }
    }

    @Test
    fun colorAt_SolidIsTheFirstColour() {
        val e = ColorEffect(first = red)
        assertEquals(red, e.colorAt(0.0, null))
        assertEquals(red, e.colorAt(1234.5, blue))
        assertFalse(e.animated)
    }

    @Test
    fun colorAt_PulseRunsFromBlackToTheColourAndBack() {
        val e = ColorEffect(ColorMode.PULSE, first = red, period = 40)
        assertEquals(ColorEffect.BLACK, e.colorAt(0.0, null))
        assertEquals(red, e.colorAt(20.0, null))
        assertEquals(ColorEffect.BLACK, e.colorAt(40.0, null))
        assertHalf(0xFF800000.toInt(), e.colorAt(10.0, null)!!)
        assertTrue(e.animated)
    }

    @Test
    fun colorAt_FadeRunsBetweenTheTwoColours() {
        val e = ColorEffect(ColorMode.FADE, first = red, second = blue, period = 100)
        assertEquals(red, e.colorAt(0.0, null))
        assertEquals(blue, e.colorAt(50.0, null))
        assertHalf(0xFF800080.toInt(), e.colorAt(25.0, null)!!)
        assertEquals(red, e.colorAt(-100.0, null))
    }

    @Test
    fun colorAt_SourceColoursFollowTheSourceAndAreNullWithoutOne() {
        val e = ColorEffect(ColorMode.FADE, first = red, secondFromSource = true, period = 20)
        assertEquals(blue, e.colorAt(10.0, blue))
        assertNull(e.colorAt(10.0, null))
        assertEquals(blue, ColorEffect.FROM_SOURCE.colorAt(3.0, blue))
        assertNull(ColorEffect.FROM_SOURCE.colorAt(3.0, null))
    }

    @Test
    fun normalized_MakesColoursOpaqueAndClampsThePeriod() {
        val n = ColorEffect(first = 0x123456, second = 0x00ABCDEF, period = 1).normalized()
        assertEquals(0xFF123456.toInt(), n.first)
        assertEquals(0xFFABCDEF.toInt(), n.second)
        assertEquals(ColorEffect.MIN_PERIOD, n.period)
        assertEquals(ColorEffect.MAX_PERIOD, ColorEffect(period = Int.MAX_VALUE).normalized().period)
    }

    @Test
    fun stepPeriod_StepsThroughThePresets() {
        assertEquals(60, ColorEffect.stepPeriod(40, 1))
        assertEquals(30, ColorEffect.stepPeriod(40, -1))
        assertEquals(40, ColorEffect.stepPeriod(35, 1))
        assertEquals(ColorEffect.PERIODS.first(), ColorEffect.stepPeriod(ColorEffect.PERIODS.first(), -1))
        assertEquals(ColorEffect.PERIODS.last(), ColorEffect.stepPeriod(ColorEffect.PERIODS.last(), 1))
    }

    @Test
    fun streamCodec_RoundTrips() {
        val e = ColorEffect(ColorMode.FADE, red, blue, firstFromSource = true, secondFromSource = false, period = 300)
        val buf = Unpooled.buffer()
        ColorEffect.STREAM_CODEC.encode(buf, e)
        assertEquals(e, ColorEffect.STREAM_CODEC.decode(buf))
    }

    @Test
    fun hsv_RoundTripsPrimariesAndGreys() {
        for (rgb in listOf(red, blue, 0xFF00FF00.toInt(), 0xFFFFFF00.toInt(), 0xFF808080.toInt(), ColorEffect.BLACK, ColorEffect.WHITE, 0xFF3A7FD0.toInt())) {
            val hsv = Hsv.fromRgb(rgb)
            assertEquals(rgb, Hsv.toRgb(hsv[0], hsv[1], hsv[2]), "%08X".format(rgb))
        }
        assertArrayEquals(floatArrayOf(2f / 3f, 1f, 1f), Hsv.fromRgb(blue), 1e-6f)
    }
}
