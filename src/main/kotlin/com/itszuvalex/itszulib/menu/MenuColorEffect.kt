package com.itszuvalex.itszulib.menu

import com.itszuvalex.itszulib.api.color.ColorEffect
import com.itszuvalex.itszulib.api.color.ColorMode
import com.itszuvalex.itszulib.api.color.IColorEffectHost
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.StreamCodec

/**
 * What the colour tab shows, kept in step with the server ([MenuColorEffect.sync]): the block's effect, whether it has
 * a source colour, and that colour now (null if it has none at the moment).
 */
data class ColorEffectView(val effect: ColorEffect, val hasSource: Boolean, val sourceColor: Int?) {
    companion object {
        @JvmField
        val EMPTY = ColorEffectView(ColorEffect.DEFAULT, false, null)

        @JvmField
        val CODEC: StreamCodec<ByteBuf, ColorEffectView> = StreamCodec.of(
            { buf, v ->
                ColorEffect.STREAM_CODEC.encode(buf, v.effect)
                buf.writeBoolean(v.hasSource)
                buf.writeBoolean(v.sourceColor != null)
                v.sourceColor?.let(buf::writeInt)
            },
            { buf -> ColorEffectView(ColorEffect.STREAM_CODEC.decode(buf), buf.readBoolean(), if (buf.readBoolean()) buf.readInt() else null) },
        )
    }
}

/**
 * Lets a menu's screen set its block's [ColorEffect] ([MenuCore.enableColorEffect]; DECISIONS D23). The server checks
 * and applies each action; the screen draws [view] and sends actions.
 *
 * Actions: [ACTION_MODE] (a [ColorMode] ordinal), [ACTION_FIRST] and [ACTION_SECOND] (a chosen RGB colour, which stops
 * that colour coming from the source), [ACTION_SOURCE] (bit 0: the first colour from the source, bit 1: the second),
 * [ACTION_PERIOD] (cycle length in ticks, clamped).
 */
class MenuColorEffect(private val host: () -> IColorEffectHost?) {
    /** The client's copy, set by [sync]. */
    @JvmField
    var view: ColorEffectView = ColorEffectView.EMPTY

    @JvmField
    val sync: MenuSync<ColorEffectView> = MenuSync({ compute() }, { view = it }, ColorEffectView.CODEC)

    /** The block's host, if it is there (on the client too). */
    fun host(): IColorEffectHost? = host.invoke()

    fun compute(): ColorEffectView {
        val h = host() ?: return ColorEffectView.EMPTY
        return ColorEffectView(h.effect, h.sourceName != null, h.sourceColor())
    }

    /** Server side: one of [ACTIONS]. */
    fun handle(action: Int, data: Int): Boolean {
        val h = host() ?: return false
        val e = h.effect
        val next = when (action) {
            ACTION_MODE -> e.copy(mode = ColorMode.entries.getOrNull(data) ?: return false)
            ACTION_FIRST -> e.copy(first = data or ColorEffect.OPAQUE, firstFromSource = false)
            ACTION_SECOND -> e.copy(second = data or ColorEffect.OPAQUE, secondFromSource = false)
            ACTION_SOURCE -> e.copy(firstFromSource = data and 1 != 0, secondFromSource = data and 2 != 0)
            ACTION_PERIOD -> e.copy(period = data)
            else -> return false
        }
        h.setEffect(next)
        return true
    }

    companion object {
        const val ACTION_MODE = -20
        const val ACTION_FIRST = -21
        const val ACTION_SECOND = -22
        const val ACTION_SOURCE = -23
        const val ACTION_PERIOD = -24

        @JvmField
        val ACTIONS = setOf(ACTION_MODE, ACTION_FIRST, ACTION_SECOND, ACTION_SOURCE, ACTION_PERIOD)
    }
}
