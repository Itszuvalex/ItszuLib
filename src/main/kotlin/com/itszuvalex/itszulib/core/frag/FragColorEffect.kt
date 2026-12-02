package com.itszuvalex.itszulib.core.frag

import com.itszuvalex.itszulib.api.color.ColorEffect
import com.itszuvalex.itszulib.api.color.ColorMode
import com.itszuvalex.itszulib.api.color.IColorEffectHost

import com.itszuvalex.itszulib.api.Modules
import com.itszuvalex.itszulib.api.adapters.IBlockEntity
import com.itszuvalex.itszulib.api.adapters.IColorable
import com.itszuvalex.itszulib.api.adapters.ILevel
import com.itszuvalex.itszulib.api.adapters.IModule
import com.itszuvalex.itszulib.api.utility.NBTSerializationScope
import com.itszuvalex.itszulib.core.BlockEntityFragmentCollection
import com.itszuvalex.itszulib.core.IBlockEntityTickable
import com.itszuvalex.itszulib.util.Color
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

/**
 * A block's colour as a player-set [ColorEffect] (DECISIONS D23), exposed on every side through [Modules.COLORABLE] as
 * an [IColorEffectHost]. [source] is the block's own colour for "from source" colours (null: the block has none);
 * [sourceName] is what the colour tab calls it. The effect is saved (LEVEL) and synced (DESCRIPTION) as `effect`; it does
 * not stay with the block's item.
 *
 * [getColor] is the effect's colour at the level's game time, or [missing] (by default [Color.TRANSPARENT]) when a
 * source colour is wanted and there is none (a tint should use its default then).
 *
 * Block tints are baked into chunk meshes, so on the client the fragment asks for its section to be rebuilt when its
 * colour changes: every [ANIMATED_REFRESH_TICKS] ticks while animated, every [STATIC_REFRESH_TICKS] otherwise (a source
 * may change). Add it with [addColorEffect] on a block that ticks on the client, or call [refreshTint] yourself.
 * A block entity renderer can read [getColor] every frame instead, or [colorAt] with the partial tick.
 */
class FragColorEffect @JvmOverloads constructor(
    private val source: (() -> Color?)? = null,
    override val sourceName: Component? = if (source != null) Component.translatable("gui.itszulib.color.from_source") else null,
    private val initial: ColorEffect = if (source != null) ColorEffect.FROM_SOURCE else ColorEffect.DEFAULT,
    private val missing: Color = Color.TRANSPARENT,
) : BlockEntityFragment<IColorable>(), IColorEffectHost, IBlockEntityTickable {
    private var current: ColorEffect = initial.normalized()

    override val effect: ColorEffect get() = current

    private var lastTint: Int? = null

    override fun setEffect(effect: ColorEffect) {
        var next = effect.normalized()
        if (sourceName == null) next = next.copy(firstFromSource = false, secondFromSource = false)
        if (next == current) return
        current = next
        markDirtyAndSync()
    }

    override fun sourceColor(): Int? = source?.invoke()?.toInt()?.or(ColorEffect.OPAQUE)

    /** The colour at game time [time], or null when a source colour is wanted and there is none. */
    fun colorAt(time: Double): Int? = effect.colorAt(time, sourceColor())

    override fun getColor(): Color {
        val time = host?.blockEntity()?.toMinecraft()?.level?.gameTime ?: 0L
        return colorAt(time.toDouble())?.let(::Color) ?: missing
    }

    /** A solid chosen colour. */
    override fun setColor(color: Color) =
        setEffect(effect.copy(mode = ColorMode.SOLID, first = color.toInt(), firstFromSource = false))

    override fun tick(level: ILevel, blockPos: BlockPos, blockState: BlockState) {
        if (!level.isClientSide()) return
        val every = if (effect.animated) ANIMATED_REFRESH_TICKS else STATIC_REFRESH_TICKS
        val mc = level.toMinecraft()
        if ((mc.gameTime + blockPos.hashCode()) % every != 0L) return
        refreshTint()
    }

    /** Client side: rebuilds the block's chunk section if its colour changed since the last call. */
    fun refreshTint() {
        val be = host?.blockEntity()?.toMinecraft() ?: return
        val level = be.level ?: return
        val color = getColor().toInt()
        val last = lastTint
        lastTint = color
        if (last != null && last != color) level.sendBlockUpdated(be.blockPos, be.blockState, be.blockState, Block.UPDATE_CLIENTS)
    }

    override fun serializeTo(scope: NBTSerializationScope, output: ValueOutput) = output.store(EFFECT_TAG, ColorEffect.CODEC, effect)

    override fun deserialize(input: ValueInput, scope: NBTSerializationScope) {
        current = input.read(EFFECT_TAG, ColorEffect.CODEC).orElse(initial).normalized()
    }

    /** The block's world save and client sync; not its item (a broken block's lights start over). */
    override fun handlesScope(scope: NBTSerializationScope): Boolean = scope != NBTSerializationScope.ITEM

    override fun module(): IModule<IColorable> = Modules.COLORABLE

    override fun faceToModuleMapper(be: IBlockEntity): (Direction?) -> IColorable? = { this }

    override fun name(): String = NAME

    companion object {
        const val NAME = "Color"
        const val EFFECT_TAG = "effect"

        /** How often an animated colour is re-tinted: ten times a second. */
        const val ANIMATED_REFRESH_TICKS = 2

        const val STATIC_REFRESH_TICKS = 10
    }
}

/**
 * Adds [frag] as the block's colour, ticking so its tint follows the effect on the client.
 */
fun BlockEntityFragmentCollection.addColorEffect(frag: FragColorEffect): FragColorEffect {
    addFragment(frag)
    addTickable(frag)
    return frag
}
