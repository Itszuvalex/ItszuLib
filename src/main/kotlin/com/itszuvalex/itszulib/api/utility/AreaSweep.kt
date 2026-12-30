package com.itszuvalex.itszulib.api.utility

import com.itszuvalex.itszulib.api.adapters.ILevel
import net.minecraft.core.BlockPos
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.neoforged.neoforge.common.util.ValueIOSerializable

/**
 * Goes over every position within [radius] of a center a few at a time, for a block that keeps an eye on its
 * surroundings. The order is fixed but scattered over the whole area, so a scan does not favour one side. Positions in
 * unloaded chunks are passed over without loading them. Saves where it is, and starts over after a full pass or when the
 * radius changes.
 *
 * @param shape [Shape.CUBE], or [Shape.SPHERE] to leave out what is further than [radius] from the center.
 */
class AreaSweep @JvmOverloads constructor(radius: Int, private val shape: Shape = Shape.CUBE) : ValueIOSerializable {
    enum class Shape { CUBE, SPHERE }

    var radius: Int = checked(radius)
        set(value) {
            if (field == value) return
            field = checked(value)
            cursor = 0
        }

    private val side: Int get() = 2 * radius + 1

    /** Positions in the cube around the center, which [cursor] counts through. */
    private val size: Int get() = side * side * side

    private var cursor = 0

    /** How far through the current pass it is, from 0 to 1. */
    val progress: Float get() = cursor.toFloat() / size

    /**
     * Visits the next [count] positions around [center], fewer when that ends the pass. A position in an unloaded chunk
     * counts but is not passed to [visit].
     *
     * @return True if this ended a full pass; the next call starts a new one.
     */
    fun next(level: ILevel, center: BlockPos, count: Int, visit: (BlockPos) -> Unit): Boolean {
        var left = count
        while (left > 0) {
            val index = scattered(cursor)
            val x = index % side - radius
            val z = index / side % side - radius
            val y = index / side / side - radius
            cursor++
            if (shape == Shape.CUBE || x * x + y * y + z * z <= radius * radius) {
                left--
                val pos = center.offset(x, y, z)
                if (level.isLoaded(pos)) visit(pos)
            }
            if (cursor >= size) {
                cursor = 0
                return true
            }
        }
        return false
    }

    /** Starts the pass over. */
    fun restart() {
        cursor = 0
    }

    /**
     * Where the [i]th step lands: multiples of a step that shares no factor with the size reach every index once. A
     * step near the golden ratio of the size keeps any run of them spread out.
     */
    private fun scattered(i: Int): Int = (i.toLong() * step() % size).toInt()

    private var stepSize = 0
    private var stepValue = 1

    private fun step(): Int {
        if (stepSize != size) {
            stepSize = size
            stepValue = maxOf(1, (size * GOLDEN).toInt())
            while (gcd(stepValue, size) != 1) stepValue++
        }
        return stepValue
    }

    override fun serialize(output: ValueOutput) {
        output.putInt(RADIUS_KEY, radius)
        output.putInt(CURSOR_KEY, cursor)
    }

    /** Keeps its own radius: a place saved in an area of another size means nothing here, so it starts over. */
    override fun deserialize(input: ValueInput) {
        val saved = input.getIntOr(CURSOR_KEY, 0)
        cursor = if (input.getIntOr(RADIUS_KEY, -1) == radius && saved in 0 until size) saved else 0
    }

    companion object {
        const val MAX_RADIUS = 128
        const val RADIUS_KEY = "Radius"
        const val CURSOR_KEY = "Cursor"
        private const val GOLDEN = 0.6180339887498949

        private fun checked(radius: Int): Int {
            require(radius in 0..MAX_RADIUS) { "Radius must be between 0 and $MAX_RADIUS: $radius" }
            return radius
        }

        private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    }
}
