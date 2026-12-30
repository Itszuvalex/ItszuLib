package com.itszuvalex.itszulib.api.utility

import com.itszuvalex.itszulib.TestIO
import com.itszuvalex.itszulib.TestableLevel
import net.minecraft.core.BlockPos
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AreaSweepTest {
    private val center = BlockPos(10, 64, -5)
    private val level = TestableLevel()

    private fun pass(sweep: AreaSweep, perTick: Int = 7): List<BlockPos> {
        val seen = ArrayList<BlockPos>()
        while (!sweep.next(level, center, perTick, seen::add)) { /* next batch */ }
        return seen
    }

    @Test
    fun Next_FullPass_VisitsEveryPositionOnce() {
        for (radius in listOf(0, 1, 2, 5, 8)) {
            val seen = pass(AreaSweep(radius))
            val side = 2 * radius + 1
            assertEquals(side * side * side, seen.size, "radius $radius")
            assertEquals(seen.size, seen.toSet().size, "radius $radius, no repeats")
            assertTrue(seen.all { maxOf(Math.abs(it.x - 10), Math.abs(it.y - 64), Math.abs(it.z + 5)) <= radius })
        }
    }

    @Test
    fun Next_AfterAPass_RepeatsTheSameOrder() {
        val sweep = AreaSweep(3)
        assertEquals(pass(sweep), pass(sweep))
    }

    @Test
    fun Next_Sphere_LeavesOutTheCorners() {
        val seen = pass(AreaSweep(4, AreaSweep.Shape.SPHERE))
        val expected = BlockPos.betweenClosed(center.offset(-4, -4, -4), center.offset(4, 4, 4)).map { it.immutable() }.filter { it.distSqr(center) <= 16.0 }
        assertEquals(expected.toSet(), seen.toSet())
        assertEquals(expected.size, seen.size)
    }

    @Test
    fun Next_CountsUnloadedPositionsWithoutVisitingThem() {
        val all = pass(AreaSweep(1))
        level.unloaded += all[0]
        level.unloaded += all[1]
        val seen = ArrayList<BlockPos>()
        assertFalse(AreaSweep(1).next(level, center, 3, seen::add))
        assertEquals(listOf(all[2]), seen)
    }

    @Test
    fun Next_SmallBatches_AreSpreadOut() {
        val seen = ArrayList<BlockPos>()
        AreaSweep(8).next(level, center, 40, seen::add)
        assertTrue(seen.any { it.y > 64 } && seen.any { it.y < 64 } && seen.any { it.x > 10 } && seen.any { it.x < 10 } && seen.any { it.z > -5 } && seen.any { it.z < -5 })
    }

    @Test
    fun Save_ContinuesWhereItWas_UnlessTheRadiusChanged() {
        val whole = pass(AreaSweep(2))
        val sweep = AreaSweep(2)
        sweep.next(level, center, 30) {}
        val tag = TestIO.write(sweep::serialize)
        val loaded = AreaSweep(2).also { it.deserialize(TestIO.read(tag)) }
        assertEquals(whole.drop(30), pass(loaded))
        val wider = AreaSweep(3).also { it.deserialize(TestIO.read(tag)) }
        assertEquals(343, pass(wider).size, "starts over")
        sweep.radius = 1
        assertEquals(27, pass(sweep).size, "a new radius starts over")
    }

    @Test
    fun Radius_OutOfRange_Refused() {
        assertThrows(IllegalArgumentException::class.java) { AreaSweep(-1) }
        assertThrows(IllegalArgumentException::class.java) { AreaSweep(AreaSweep.MAX_RADIUS + 1) }
    }
}
