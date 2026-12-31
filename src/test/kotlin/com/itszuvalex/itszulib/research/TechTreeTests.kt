package com.itszuvalex.itszulib.research

import com.itszuvalex.itszulib.client.screen.NodeState
import com.itszuvalex.itszulib.client.screen.TechTreeGeometry
import com.itszuvalex.itszulib.team.Research
import net.minecraft.SharedConstants
import net.minecraft.resources.Identifier
import net.minecraft.server.Bootstrap
import net.minecraft.world.item.Items
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.util.Optional

private val TREE = Identifier.fromNamespaceAndPath("itszulib_test", "tree")

private fun id(path: String) = Identifier.fromNamespaceAndPath("itszulib_test", path)

private fun tech(vararg prerequisites: String, cost: Long = 10L, hidden: Boolean = false, default: Boolean = false, position: TechTreeLayout.Point? = null) =
    Technology(TREE, prerequisites.map(::id), cost, Items.BOOK, Optional.empty(), Optional.empty(), Optional.ofNullable(position), hidden, default)

private fun techs(vararg entries: Pair<String, Technology>) = Technologies(entries.associate { id(it.first) to it.second })

class TechTreeTests {
    companion object {
        @BeforeAll
        @JvmStatic
        fun bootstrap() {
            SharedConstants.tryDetectVersion()
            Bootstrap.bootStrap()
        }
    }

    @Test
    fun State_FollowsPrerequisites() {
        val t = techs("root" to tech(), "mid" to tech("root"), "leaf" to tech("mid"), "secret" to tech("mid", hidden = true))
        val none = Research.EMPTY
        Assertions.assertEquals(TechnologyState.AVAILABLE, t.state(id("root"), none))
        Assertions.assertEquals(TechnologyState.LOCKED, t.state(id("mid"), none))
        Assertions.assertEquals(TechnologyState.HIDDEN, t.state(id("secret"), none))
        val some = Research(setOf(id("root"), id("mid")))
        Assertions.assertEquals(TechnologyState.RESEARCHED, t.state(id("mid"), some))
        Assertions.assertEquals(TechnologyState.AVAILABLE, t.state(id("leaf"), some))
        Assertions.assertEquals(TechnologyState.AVAILABLE, t.state(id("secret"), some))
        Assertions.assertNull(t.state(id("nope"), some))
    }

    @Test
    fun State_UnlockedByDefault_CountsAsResearched() {
        val t = techs("free" to tech(default = true), "next" to tech("free"))
        Assertions.assertEquals(TechnologyState.RESEARCHED, t.state(id("free"), Research.EMPTY))
        Assertions.assertEquals(TechnologyState.AVAILABLE, t.state(id("next"), Research.EMPTY))
    }

    @Test
    fun State_UnknownPrerequisite_NeverAvailable() {
        val t = techs("orphan" to tech("missing"))
        Assertions.assertEquals(TechnologyState.LOCKED, t.state(id("orphan"), Research(setOf(id("missing")))))
        Assertions.assertEquals(listOf(id("missing")), t.missingPrerequisites(id("orphan"), Research.EMPTY))
    }

    @Test
    fun PathTo_PrerequisitesFirst_SkipsResearched() {
        val t = techs("root" to tech(), "a" to tech("root"), "b" to tech("root"), "goal" to tech("a", "b"))
        Assertions.assertEquals(listOf("root", "a", "b", "goal").map(::id), t.pathTo(id("goal"), Research.EMPTY))
        Assertions.assertEquals(listOf("b", "goal").map(::id), t.pathTo(id("goal"), Research(setOf(id("root"), id("a")))))
        Assertions.assertEquals(emptyList<Identifier>(), t.pathTo(id("root"), Research(setOf(id("root")))))
    }

    @Test
    fun PathTo_Unreachable_IsEmpty() {
        val t = techs("orphan" to tech("missing"), "x" to tech("y"), "y" to tech("x"), "after" to tech("orphan"))
        Assertions.assertEquals(emptyList<Identifier>(), t.pathTo(id("after"), Research.EMPTY))
        Assertions.assertEquals(emptyList<Identifier>(), t.pathTo(id("x"), Research.EMPTY))
        Assertions.assertEquals(emptyList<Identifier>(), t.pathTo(id("nope"), Research.EMPTY))
    }

    @Test
    fun Focus_FirstQueuedAvailableInTree() {
        val other = Technology(id("other_tree"), emptyList(), 10L, Items.BOOK, Optional.empty(), Optional.empty(), Optional.empty(), false, false)
        val t = Technologies(mapOf(id("root") to tech(), id("next") to tech("root"), id("elsewhere") to other))
        Assertions.assertNull(t.focus(TREE, Research.EMPTY))
        // "next" is locked, "elsewhere" is another tree: "root" is the focus.
        Assertions.assertEquals(id("root"), t.focus(TREE, Research.EMPTY.withQueue(listOf(id("next"), id("elsewhere"), id("root")))))
        Assertions.assertEquals(id("elsewhere"), t.focus(id("other_tree"), Research.EMPTY.withQueue(listOf(id("elsewhere")))))
    }

    @Test
    fun Unqueue_TakesDependentsAlong() {
        val t = techs("root" to tech(), "a" to tech("root"), "b" to tech("a"), "side" to tech("root"))
        val queued = Research.EMPTY.withQueue(listOf("root", "a", "side", "b").map(::id))
        Assertions.assertEquals(listOf(id("root"), id("side")), t.unqueue(id("a"), queued).queue)
        Assertions.assertEquals(emptyList<Identifier>(), t.unqueue(id("root"), queued).queue)
        Assertions.assertEquals(listOf("root", "a", "b").map(::id), t.unqueue(id("side"), queued).queue)
    }

    @Test
    fun Problems_ReportsMissingPrerequisitesAndCycles() {
        val t = techs("a" to tech("c"), "b" to tech("a"), "c" to tech("b"), "d" to tech("ghost"), "ok" to tech())
        val problems = t.problems()
        Assertions.assertTrue(problems.any { "ghost" in it }, problems.toString())
        Assertions.assertEquals(1, problems.count { "cycle" in it }, problems.toString())
        Assertions.assertTrue(techs("ok" to tech(), "next" to tech("ok")).problems().isEmpty())
    }

    @Test
    fun Layout_ColumnsAreLongestPathFromARoot() {
        val t = techs("a" to tech(), "b" to tech("a"), "c" to tech("b"), "d" to tech("a", "c"))
        val layout = TechTreeLayout.layout(t.all)
        Assertions.assertEquals(listOf(0f, 1f, 2f, 3f), listOf("a", "b", "c", "d").map { layout.positions.getValue(id(it)).x })
    }

    @Test
    fun Layout_LinkSkippingColumns_GetsAWaypointPerColumn() {
        val t = techs("a" to tech(), "b" to tech("a"), "c" to tech("b"), "d" to tech("a", "c"))
        val edge = TechTreeLayout.layout(t.all).edges.single { it.from == id("a") && it.to == id("d") }
        Assertions.assertEquals(listOf(1f, 2f), edge.waypoints.map { it.x })
    }

    @Test
    fun Layout_NodesInAColumnAreAtLeastOneRowApart() {
        val entries = (1..6).map { "root$it" to tech() } + (1..6).map { "child$it" to tech("root${(it % 3) + 1}", "root${7 - it}") }
        val layout = TechTreeLayout.layout(techs(*entries.toTypedArray()).all)
        for ((_, column) in layout.positions.values.groupBy { it.x }) {
            val rows = column.map { it.y }.sorted()
            for (i in 1 until rows.size) Assertions.assertTrue(rows[i] - rows[i - 1] >= 0.999f, "rows $rows")
        }
        Assertions.assertEquals(0f, layout.positions.values.minOf { it.y })
    }

    @Test
    fun Layout_OrderingRemovesAvoidableCrossings() {
        // a1 -> b2 and a2 -> b1 cross unless the second column is reordered.
        val t = techs("a1" to tech(), "a2" to tech(), "b1" to tech("a2"), "b2" to tech("a1"))
        val p = TechTreeLayout.layout(t.all).positions
        val aAbove = p.getValue(id("a1")).y < p.getValue(id("a2")).y
        val bAbove = p.getValue(id("b2")).y < p.getValue(id("b1")).y
        Assertions.assertEquals(aAbove, bAbove)
    }

    @Test
    fun Layout_IsDeterministicAndHonoursFixedPositions() {
        val fixed = TechTreeLayout.Point(5f, 7f)
        val t = techs("a" to tech(), "b" to tech("a"), "c" to tech("a", position = fixed))
        Assertions.assertEquals(TechTreeLayout.layout(t.all), TechTreeLayout.layout(t.all))
        Assertions.assertEquals(fixed, TechTreeLayout.layout(t.all).positions.getValue(id("c")))
    }

    @Test
    fun LayoutGraph_MatchesTheTechnologyLayout_AndDropsLinksOutsideTheGraph() {
        val fixed = TechTreeLayout.Point(5f, 7f)
        val t = techs("a" to tech(), "b" to tech("a"), "c" to tech("a", "b", position = fixed), "d" to tech("c"))
        val graph = TechTreeLayout.layoutGraph(
            mapOf(id("a") to listOf(), id("b") to listOf(id("a")), id("c") to listOf(id("a"), id("b")), id("d") to listOf(id("c"), id("elsewhere"))),
            mapOf(id("c") to fixed),
        )
        Assertions.assertEquals(TechTreeLayout.layout(t.all), graph, "a technology layout is the graph layout of its prerequisites")
        Assertions.assertTrue(graph.edges.none { it.from == id("elsewhere") }, "links from nodes outside the graph are not drawn")
        Assertions.assertTrue(TechTreeLayout.layoutGraph(emptyMap()).positions.isEmpty())
    }

    @Test
    fun Layout_Cycle_StillPlacesEveryNode() {
        val t = techs("a" to tech("b"), "b" to tech("a"), "c" to tech("a"))
        Assertions.assertEquals(3, TechTreeLayout.layout(t.all).positions.size)
    }

    @Test
    fun Geometry_NodeAt_FindsOnlyVisibleNodesUnderThePoint() {
        val t = techs("a" to tech(), "b" to tech("a"))
        val layout = TechTreeLayout.layout(t.all)
        val b = layout.positions.getValue(id("b"))
        val bx = TechTreeGeometry.nodeX(b, 0.0) + 1.0
        val by = TechTreeGeometry.nodeY(b, 0.0) + 1.0
        Assertions.assertEquals(id("b"), TechTreeGeometry.nodeAt(layout, setOf(id("a"), id("b")), 0.0, 0.0, bx, by))
        Assertions.assertNull(TechTreeGeometry.nodeAt(layout, setOf(id("a")), 0.0, 0.0, bx, by))
        Assertions.assertNull(TechTreeGeometry.nodeAt(layout, setOf(id("a"), id("b")), 0.0, 0.0, bx + TechTreeGeometry.CELL_WIDTH, by))
    }

    @Test
    fun Geometry_ClampPan_CentresSmallContentAndClampsLarge() {
        Assertions.assertEquals(-50.0, TechTreeGeometry.clampPan(30.0, 100, 200))
        Assertions.assertEquals(0.0, TechTreeGeometry.clampPan(-30.0, 300, 200))
        Assertions.assertEquals(100.0, TechTreeGeometry.clampPan(500.0, 300, 200))
    }

    @Test
    fun ExclusiveLinks_ChainEachGroupTopToBottom() {
        val at = { x: Float, y: Float -> TechTreeLayout.Point(x, y) }
        val layout = TechTreeLayout.Result(mapOf(id("low") to at(1f, 2f), id("top") to at(1f, 0f), id("mid") to at(1f, 1f), id("alone") to at(2f, 0f), id("free") to at(0f, 0f)), emptyList())
        val groups = mapOf(id("low") to "g", id("top") to "g", id("mid") to "g", id("alone") to "h", id("free") to null, id("not_laid_out") to "g")
        Assertions.assertEquals(listOf(id("top") to id("mid"), id("mid") to id("low")), TechTreeGeometry.exclusiveLinks(layout, groups))
    }

    @Test
    fun EdgesToDraw_DoneLinksComeLast() {
        val layout = TechTreeLayout.layout(techs("a" to tech(), "b" to tech(), "c" to tech(), "hidden" to tech(), "node" to tech("a", "b", "c", "hidden")).all)
        val states = mapOf(id("a") to NodeState.DONE, id("b") to NodeState.AVAILABLE, id("c") to NodeState.LOCKED, id("node") to NodeState.DONE)
        val drawn = TechTreeGeometry.edgesToDraw(layout, states).map { (edge, done) -> edge.from to done }
        Assertions.assertEquals(listOf(id("b") to false, id("c") to false, id("a") to true), drawn)
    }

    @Test
    fun EdgesToDraw_GreenOnlyOnceAllPrerequisitesAreDone() {
        val layout = TechTreeLayout.layout(techs("a" to tech(), "b" to tech(), "locked" to tech("a", "b"), "ready" to tech("a"), "costly" to tech("a")).all)
        val states = mapOf(id("a") to NodeState.DONE, id("b") to NodeState.AVAILABLE, id("locked") to NodeState.LOCKED, id("ready") to NodeState.AVAILABLE, id("costly") to NodeState.LOCKED)
        val green = TechTreeGeometry.edgesToDraw(layout, states).filter { it.second }.map { (edge, _) -> edge.from to edge.to }
        Assertions.assertEquals(listOf(id("a") to id("costly"), id("a") to id("ready")), green)
    }
}
