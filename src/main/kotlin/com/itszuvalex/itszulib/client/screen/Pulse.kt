package com.itszuvalex.itszulib.client.screen

/** A slow glow for things on a screen that are about to change. Everything that uses it pulses together. */
object Pulse {
    /** How long one pulse takes, in milliseconds. */
    const val PERIOD = 1600L

    /** The faintest it gets, so that what glows can be found at any moment. */
    const val MIN = .3f

    /** The strength at [millis]: from [MIN] to 1 and back every [PERIOD]. */
    @JvmStatic
    fun at(millis: Long): Float {
        val phase = Math.floorMod(millis, PERIOD).toDouble() / PERIOD
        return (MIN + (1 - MIN) * (1 - Math.cos(phase * 2 * Math.PI)) / 2).toFloat()
    }

    /** [rgb] with [strength] (0 to 1) as its opacity. */
    @JvmStatic
    fun color(rgb: Int, strength: Float): Int = (Math.round(strength.coerceIn(0f, 1f) * 255) shl 24) or (rgb and 0xFFFFFF)
}
