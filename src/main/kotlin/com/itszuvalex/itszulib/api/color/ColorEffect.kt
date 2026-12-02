package com.itszuvalex.itszulib.api.color

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.util.StringRepresentable
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * How a block's colour changes over time (DECISIONS D23).
 */
enum class ColorMode : StringRepresentable {
    /** The first colour, unchanging. */
    SOLID,

    /** Black to the first colour and back, once a cycle. */
    PULSE,

    /** The first colour to the second and back, once a cycle. */
    FADE;

    override fun getSerializedName(): String = name.lowercase()

    companion object {
        @JvmField
        val CODEC: Codec<ColorMode> = StringRepresentable.fromEnum { entries.toTypedArray() }
    }
}

/**
 * A block's light-strip colour (DECISIONS D23): a [mode], two colours (opaque `0xFFRRGGBB`), each either chosen or
 * taken from the block's own source colour ([firstFromSource], [secondFromSource]: a crystal, a fluid, whatever the
 * block offers through [IColorEffectHost.sourceName]), and how long a cycle takes in ticks ([period]).
 *
 * Colours ease with a cosine, so a cycle starts on the first colour (black for a pulse), reaches the other halfway and
 * comes back. Time is the level's game time, so every block with the same period runs in step.
 */
data class ColorEffect(
    val mode: ColorMode = ColorMode.SOLID,
    val first: Int = WHITE,
    val second: Int = BLACK,
    val firstFromSource: Boolean = false,
    val secondFromSource: Boolean = false,
    val period: Int = DEFAULT_PERIOD,
) {
    /** True if the colour changes over time. */
    val animated: Boolean get() = mode != ColorMode.SOLID

    /** This effect with its colours opaque and its period in range. */
    fun normalized(): ColorEffect = copy(first = first or OPAQUE, second = second or OPAQUE, period = period.coerceIn(MIN_PERIOD, MAX_PERIOD))

    /**
     * The colour at game time [time] (ticks; fractions are fine), with the block's source colour [source] (null when
     * it has none now). Null if a colour comes from the source and there is none.
     */
    fun colorAt(time: Double, source: Int?): Int? {
        val a = (if (firstFromSource) source else first) ?: return null
        return when (mode) {
            ColorMode.SOLID -> a or OPAQUE
            ColorMode.PULSE -> lerp(BLACK, a, wave(time))
            ColorMode.FADE -> lerp(a, (if (secondFromSource) source else second) ?: return null, wave(time))
        }
    }

    /** How far through the cycle's swing [time] is: 0 at its start and end, 1 halfway. */
    fun wave(time: Double): Double {
        val p = period.coerceIn(MIN_PERIOD, MAX_PERIOD).toDouble()
        val phase = ((time % p) + p) % p / p
        return (1 - cos(2 * Math.PI * phase)) / 2
    }

    companion object {
        const val OPAQUE = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()

        /** Shortest cycle: half a second. */
        const val MIN_PERIOD = 10

        /** Longest cycle: five minutes. */
        const val MAX_PERIOD = 6000
        const val DEFAULT_PERIOD = 40

        /** The cycle lengths a screen steps through, in ticks. */
        @JvmField
        val PERIODS = intArrayOf(10, 20, 30, 40, 60, 80, 100, 140, 200, 300, 400, 600, 900, 1200, 2400, 3600, 6000)

        /** Plain white. */
        @JvmField
        val DEFAULT = ColorEffect()

        /** The block's source colour, unchanging. */
        @JvmField
        val FROM_SOURCE = ColorEffect(firstFromSource = true)

        /** The next (or, with [by] negative, previous) of [PERIODS] from [period]. */
        @JvmStatic
        fun stepPeriod(period: Int, by: Int): Int {
            if (by > 0) return PERIODS.firstOrNull { it > period } ?: PERIODS.last()
            if (by < 0) return PERIODS.lastOrNull { it < period } ?: PERIODS.first()
            return period
        }

        /** Mixes opaque ARGB colours channel by channel: [a] at 0, [b] at 1. */
        @JvmStatic
        fun lerp(a: Int, b: Int, t: Double): Int {
            fun ch(shift: Int): Int {
                val x = (a ushr shift) and 255
                val y = (b ushr shift) and 255
                return (x + (y - x) * t).roundToInt().coerceIn(0, 255)
            }
            return OPAQUE or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        @JvmField
        val CODEC: Codec<ColorEffect> = RecordCodecBuilder.create { i ->
            i.group(
                ColorMode.CODEC.optionalFieldOf("mode", ColorMode.SOLID).forGetter(ColorEffect::mode),
                Codec.INT.optionalFieldOf("first", WHITE).forGetter(ColorEffect::first),
                Codec.INT.optionalFieldOf("second", BLACK).forGetter(ColorEffect::second),
                Codec.BOOL.optionalFieldOf("first_from_source", false).forGetter(ColorEffect::firstFromSource),
                Codec.BOOL.optionalFieldOf("second_from_source", false).forGetter(ColorEffect::secondFromSource),
                Codec.INT.optionalFieldOf("period", DEFAULT_PERIOD).forGetter(ColorEffect::period),
            ).apply(i) { m, a, b, fa, fb, p -> ColorEffect(m, a, b, fa, fb, p).normalized() }
        }

        @JvmField
        val STREAM_CODEC: StreamCodec<ByteBuf, ColorEffect> = StreamCodec.of(
            { buf, e ->
                buf.writeByte(e.mode.ordinal)
                buf.writeInt(e.first)
                buf.writeInt(e.second)
                buf.writeByte((if (e.firstFromSource) 1 else 0) or (if (e.secondFromSource) 2 else 0))
                ByteBufCodecs.VAR_INT.encode(buf, e.period)
            },
            { buf ->
                val mode = ColorMode.entries.getOrElse(buf.readByte().toInt()) { ColorMode.SOLID }
                val first = buf.readInt()
                val second = buf.readInt()
                val flags = buf.readByte().toInt()
                ColorEffect(mode, first, second, flags and 1 != 0, flags and 2 != 0, ByteBufCodecs.VAR_INT.decode(buf)).normalized()
            },
        )
    }
}

/**
 * Hue, saturation and value (each 0 to 1) to and from opaque RGB, for colour pickers.
 */
object Hsv {
    @JvmStatic
    fun toRgb(h: Float, s: Float, v: Float): Int {
        val hh = ((h % 1f) + 1f) % 1f * 6f
        val sector = hh.toInt().coerceIn(0, 5)
        val f = hh - sector
        val p = v * (1 - s)
        val q = v * (1 - s * f)
        val t = v * (1 - s * (1 - f))
        val (r, g, b) = when (sector) {
            0 -> Triple(v, t, p)
            1 -> Triple(q, v, p)
            2 -> Triple(p, v, t)
            3 -> Triple(p, q, v)
            4 -> Triple(t, p, v)
            else -> Triple(v, p, q)
        }
        fun c(x: Float) = (x * 255).roundToInt().coerceIn(0, 255)
        return ColorEffect.OPAQUE or (c(r) shl 16) or (c(g) shl 8) or c(b)
    }

    /** `[hue, saturation, value]`; hue is 0 for greys. */
    @JvmStatic
    fun fromRgb(rgb: Int): FloatArray {
        val r = ((rgb ushr 16) and 255) / 255f
        val g = ((rgb ushr 8) and 255) / 255f
        val b = (rgb and 255) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        val h = when {
            d == 0f -> 0f
            max == r -> ((g - b) / d / 6f + 1f) % 1f
            max == g -> ((b - r) / d + 2f) / 6f
            else -> ((r - g) / d + 4f) / 6f
        }
        return floatArrayOf(h, if (max == 0f) 0f else d / max, max)
    }
}
