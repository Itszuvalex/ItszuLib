package com.itszuvalex.itszulib.api.color

import com.itszuvalex.itszulib.api.adapters.IColorable
import net.minecraft.network.chat.Component

/**
 * A colourable block whose colour follows a [ColorEffect] the player sets (DECISIONS D23), usually [com.itszuvalex.itszulib.core.frag.FragColorEffect]
 * exposed as [com.itszuvalex.itszulib.api.Modules.COLORABLE]. A menu over it calls
 * [com.itszuvalex.itszulib.menu.MenuCore.enableColorEffect], and its screen gets the colour tab.
 *
 * [getColor] is the effect's colour now; [setColor] sets a solid chosen colour.
 */
interface IColorEffectHost : IColorable {
    val effect: ColorEffect

    /** Sets the effect ([ColorEffect.normalized]); saves and syncs it. Source colours are dropped if [sourceName] is null. */
    fun setEffect(effect: ColorEffect)

    /**
     * What the block's own colour is called on the colour tab (e.g. "From crystal"), or null if it has none: then
     * every colour is chosen.
     */
    val sourceName: Component?

    /** The block's own colour now (opaque ARGB), or null if it has none at the moment (no crystal fitted, say). */
    fun sourceColor(): Int?
}
