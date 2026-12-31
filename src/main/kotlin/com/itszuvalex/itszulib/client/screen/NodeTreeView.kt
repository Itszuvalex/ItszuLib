package com.itszuvalex.itszulib.client.screen

import com.itszuvalex.itszulib.research.TechTreeLayout
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundEvents
import net.minecraft.util.Util
import net.minecraft.world.item.ItemStack

/** How a [NodeTreeView] frames a node: done (green), available (yellow) or locked (grey, shaded). */
enum class NodeState { DONE, AVAILABLE, LOCKED }

/**
 * How a node is drawn: its [icon] in a frame for its [state], a bar under it filled to [progress] (0 to 1; drawn while
 * available and above 0), a [badge] at its top right (e.g. a queue place), if any, and a row of [requirements] under it
 * (over the progress bar), which the view also adds to the node's tooltip. Nodes that share an [exclusiveGroup] are
 * joined by a dashed bracket: only one of them can be had. A [glow] colour (RGB), if any, pulses around the frame (which
 * keeps its state's colour), for something about to happen to the node.
 */
data class NodeLook @JvmOverloads constructor(
    val icon: ItemStack,
    val state: NodeState,
    val progress: Float = 0f,
    val badge: String? = null,
    val requirements: List<NodeRequirement> = emptyList(),
    val exclusiveGroup: String? = null,
    val glow: Int? = null,
)

/**
 * Something a node needs besides the nodes before it: a small [icon] and [text] (keep it to a number), green once [met]
 * and red until then. [name] is what the tooltip calls it.
 */
data class NodeRequirement(val icon: ItemStack, val text: String, val met: Boolean, val name: Component)

/**
 * What a [NodeTreeView] shows: a laid-out graph ([TechTreeLayout.layoutGraph]), each node's look (null hides it and its
 * links) and tooltip. Read every frame, so keep it cheap or cache it.
 */
interface NodeTreeModel {
    val layout: TechTreeLayout.Result

    fun look(id: Identifier): NodeLook?

    fun tooltip(id: Identifier): List<Component>

    /** A colour (RGB) that pulses around the rim of the whole view, in time with the nodes' [NodeLook.glow]; null for none. */
    val rimGlow: Int? get() = null

    companion object {
        @JvmField
        val EMPTY: NodeTreeModel = object : NodeTreeModel {
            override val layout = TechTreeLayout.Result(emptyMap(), emptyList())
            override fun look(id: Identifier): NodeLook? = null
            override fun tooltip(id: Identifier): List<Component> = emptyList()
        }
    }
}

/**
 * A tree of unlockable things, laid out left to right ([TechTreeLayout]): each node as its icon in a frame coloured by
 * its [NodeState], progress under it, a badge, links from what it needs (green once that is done) and a tooltip. Drag
 * to pan, scroll to pan up and down (with shift, sideways); clicking a node calls [onSelect], right-clicking it
 * [onAlternate]. It opens centred on [selected], if any, which is drawn with a white frame, or else on what glows. [TechTreeView] shows tech
 * trees with it; mods can show their own trees (skills, talents) through a [NodeTreeModel]. An [expandable] one has a
 * button in its top right corner that lets it fill the screen, and puts it back ([ComponentHost.toggleExpanded]).
 */
open class NodeTreeView @JvmOverloads constructor(
    width: Int,
    height: Int,
    private val model: () -> NodeTreeModel,
    private val selected: () -> Identifier? = { null },
    private val onSelect: (Identifier) -> Unit = {},
    private val onAlternate: (Identifier) -> Unit = {},
    private val expandable: Boolean = false,
) : ScreenComponent(width, height) {
    private var panX = 0.0
    private var panY = 0.0
    private var pressed = false
    private var dragged = false

    /** Whether the player has clicked or scrolled in it, or it has opened on something: then it stays where it is. */
    private var settled = false

    private var host: ComponentHost? = null
    private var shownWidth = width
    private var shownHeight = height

    /** Keeps what was in the middle there when the view's size changes. */
    override fun init(host: ComponentHost) {
        this.host = host
        panX += (shownWidth - width) / 2.0
        panY += (shownHeight - height) / 2.0
        shownWidth = width
        shownHeight = height
    }

    private val buttonX get() = x + width - EXPAND_INSET - EXPAND_SIZE
    private val buttonY get() = y + EXPAND_INSET

    private fun onButton(mx: Double, my: Double) =
        expandable && mx >= buttonX && mx < buttonX + EXPAND_SIZE && my >= buttonY && my < buttonY + EXPAND_SIZE

    /** Two corners pointing apart, or towards each other once the view is expanded. */
    private fun drawButton(graphics: GuiGraphicsExtractor, hovered: Boolean, expanded: Boolean) {
        graphics.nextStratum()
        val bx = buttonX
        val by = buttonY
        val end = EXPAND_SIZE - 1
        ScreenStyle.button(graphics, bx, by, EXPAND_SIZE, EXPAND_SIZE, if (hovered) ScreenStyle.ButtonState.HOVERED else ScreenStyle.ButtonState.IDLE, null)
        // The top right corner's arrow; the other is the same turned half around.
        for (i in 0..3) {
            val (px, py) = if (expanded) (6 + i) to 5 else (5 + i) to 2
            val (qx, qy) = if (expanded) 6 to (2 + i) else 8 to (2 + i)
            for ((dx, dy) in listOf(px to py, qx to qy)) {
                graphics.fill(bx + dx, by + dy, bx + dx + 1, by + dy + 1, ScreenStyle.TEXT)
                graphics.fill(bx + end - dx, by + end - dy, bx + end - dx + 1, by + end - dy + 1, ScreenStyle.TEXT)
            }
        }
    }

    /** Forgets the pan, so the view opens again on [selected] (e.g. after switching to another tree). */
    fun recentre() {
        settled = false
    }

    /**
     * Pans so the view opens centred on [selected] if it has one, else on the middle of the nodes that glow, else at the
     * layout's top left. What a screen shows may arrive a moment after it opens, so it waits for one until it is [settled].
     */
    private fun clamp(layout: TechTreeLayout.Result, looks: Map<Identifier, NodeLook>) {
        if (!settled) {
            val on = selected()?.let(layout.positions::get)?.let(::listOf) ?: looks.filterValues { it.glow != null }.keys.map(layout.positions::getValue)
            settled = on.isNotEmpty()
            panX = if (on.isEmpty()) 0.0 else TechTreeGeometry.PAD + on.map { it.x.toDouble() }.average() * TechTreeGeometry.CELL_WIDTH + TechTreeGeometry.NODE / 2.0 - width / 2.0
            panY = if (on.isEmpty()) 0.0 else TechTreeGeometry.PAD + on.map { it.y.toDouble() }.average() * TechTreeGeometry.CELL_HEIGHT + TechTreeGeometry.NODE / 2.0 - height / 2.0
        }
        panX = TechTreeGeometry.clampPan(panX, TechTreeGeometry.contentWidth(layout), width)
        panY = TechTreeGeometry.clampPan(panY, TechTreeGeometry.contentHeight(layout), height)
    }

    override fun extract(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, host: ComponentHost) {
        val model = model()
        val layout = model.layout
        val looks = layout.positions.keys.mapNotNull { id -> model.look(id)?.let { id to it } }.toMap()
        clamp(layout, looks)

        ScreenStyle.frame(graphics, x, y, width, height)
        graphics.fill(x, y, x + width, y + height, BACKGROUND)
        graphics.enableScissor(x, y, x + width, y + height)
        for (edge in layout.edges) {
            val from = looks[edge.from] ?: continue
            if (edge.to !in looks) continue
            drawEdge(graphics, layout, edge, if (from.state == NodeState.DONE) EDGE_DONE else EDGE)
        }
        for ((a, b) in TechTreeGeometry.exclusiveLinks(layout, looks.mapValues { it.value.exclusiveGroup })) drawExclusive(graphics, layout, a, b)
        val chosen = selected()
        val pulse = Pulse.at(Util.getMillis())
        for ((id, look) in looks) {
            val point = layout.positions.getValue(id)
            val nx = x + TechTreeGeometry.nodeX(point, panX)
            val ny = y + TechTreeGeometry.nodeY(point, panY)
            val n = TechTreeGeometry.NODE
            if (id == chosen) graphics.fill(nx - 2, ny - 2, nx + n + 2, ny + n + 2, SELECTED)
            look.glow?.let { glow(graphics, nx, ny, n, if (id == chosen) 2 else 0, it, pulse) }
            graphics.fill(nx, ny, nx + n, ny + n, frameColor(look.state))
            graphics.fill(nx + 1, ny + 1, nx + n - 1, ny + n - 1, NODE_FILL)
            graphics.fakeItem(look.icon, nx + 2, ny + 2)
            if (look.state == NodeState.LOCKED) graphics.fill(nx + 1, ny + 1, nx + n - 1, ny + n - 1, LOCKED_SHADE)
            if (look.state == NodeState.AVAILABLE && look.progress > 0f) {
                graphics.fill(nx, ny + n + 1, nx + n, ny + n + 3, ScreenStyle.DARK)
                graphics.fill(nx, ny + n + 1, nx + (n * look.progress).toInt().coerceIn(0, n), ny + n + 3, ScreenStyle.PROGRESS)
            }
        }
        val badged = looks.filterValues { it.badge != null }
        if (badged.isNotEmpty()) {
            graphics.nextStratum()
            val font = host.hostFont
            for ((id, look) in badged) {
                val point = layout.positions.getValue(id)
                val label = look.badge!!
                val w = font.width(label) + 2
                val bx = x + TechTreeGeometry.nodeX(point, panX) + TechTreeGeometry.NODE - w + 1
                val by = y + TechTreeGeometry.nodeY(point, panY) - 2
                graphics.fill(bx, by, bx + w, by + 9, BADGE)
                graphics.text(font, label, bx + 1, by + 1, BADGE_TEXT, false)
            }
        }
        if (looks.values.any { it.requirements.isNotEmpty() }) {
            graphics.nextStratum()
            for ((id, look) in looks) drawRequirements(graphics, layout.positions.getValue(id), look.requirements, host)
        }
        graphics.disableScissor()
        model.rimGlow?.let { rim ->
            graphics.nextStratum()
            // Inwards from the frame, so it never covers what is beside the view.
            for (i in 0 until RIM) graphics.outline(x + i, y + i, width - 2 * i, height - 2 * i, Pulse.color(rim, pulse * (RIM - i) / RIM))
        }
        val onButton = onButton(mouseX.toDouble(), mouseY.toDouble())
        if (expandable) drawButton(graphics, onButton, host.isExpanded(this))
        if (onButton && !pressed) {
            graphics.setTooltipForNextFrame(host.hostFont, Component.translatable(if (host.isExpanded(this)) "gui.itszulib.tree.shrink" else "gui.itszulib.tree.expand"), mouseX, mouseY)
            return
        }

        if (!pressed && contains(mouseX.toDouble(), mouseY.toDouble())) {
            val hovered = TechTreeGeometry.nodeAt(layout, looks.keys, panX, panY, (mouseX - x).toDouble(), (mouseY - y).toDouble())
            if (hovered != null) graphics.setTooltipForNextFrame(host.hostFont, model.tooltip(hovered) + requirementLines(looks.getValue(hovered)), java.util.Optional.empty(), mouseX, mouseY)
        }
    }

    /**
     * Right-angled segments from the prerequisite's right side, through each waypoint's centre, to the node's left
     * side; each step turns halfway between columns.
     */
    private fun drawEdge(graphics: GuiGraphicsExtractor, layout: TechTreeLayout.Result, edge: TechTreeLayout.Edge, color: Int) {
        val half = TechTreeGeometry.NODE / 2
        val from = layout.positions[edge.from] ?: return
        val to = layout.positions[edge.to] ?: return
        val points = listOf(from) + edge.waypoints + to
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val ax = x + TechTreeGeometry.nodeX(a, panX) + if (i == 0) TechTreeGeometry.NODE else half
            val ay = y + TechTreeGeometry.nodeY(a, panY) + half
            val bx = x + TechTreeGeometry.nodeX(b, panX) + if (i == points.size - 2) 0 else half
            val by = y + TechTreeGeometry.nodeY(b, panY) + half
            val mid = (ax + bx) / 2
            hLine(graphics, ax, mid, ay, color)
            vLine(graphics, mid, ay, by, color)
            hLine(graphics, mid, bx, by, color)
        }
    }

    private fun requirementLines(look: NodeLook): List<Component> = look.requirements.map {
        it.name.copy().append(" ${it.text}").withStyle(if (it.met) ChatFormatting.GREEN else ChatFormatting.RED)
    }

    /** Half-size icons and numbers, centred in the gap below the node. */
    private fun drawRequirements(graphics: GuiGraphicsExtractor, point: TechTreeLayout.Point, requirements: List<NodeRequirement>, host: ComponentHost) {
        if (requirements.isEmpty()) return
        val font = host.hostFont
        val widths = requirements.map { REQUIREMENT_ICON + 1 + (font.width(it.text) * REQUIREMENT_TEXT_SCALE).toInt() }
        var rx = x + TechTreeGeometry.nodeX(point, panX) + (TechTreeGeometry.NODE - widths.sum() - (widths.size - 1) * 2) / 2
        val ry = y + TechTreeGeometry.nodeY(point, panY) + TechTreeGeometry.NODE
        requirements.forEachIndexed { i, r ->
            val pose = graphics.pose()
            graphics.fill(rx - 1, ry, rx + widths[i] + 1, ry + REQUIREMENT_ICON, BACKGROUND)
            pose.pushMatrix()
            pose.translate(rx.toFloat(), ry.toFloat())
            pose.scale(REQUIREMENT_ICON / 16f, REQUIREMENT_ICON / 16f)
            graphics.fakeItem(r.icon, 0, 0)
            pose.popMatrix()
            pose.pushMatrix()
            pose.translate(rx + REQUIREMENT_ICON + 1f, ry + 1.5f)
            pose.scale(REQUIREMENT_TEXT_SCALE, REQUIREMENT_TEXT_SCALE)
            graphics.text(font, r.text, 0, 0, if (r.met) MET else UNMET, false)
            pose.popMatrix()
            rx += widths[i] + 2
        }
    }

    /** A dashed bracket joining the left sides of two nodes that exclude each other, clear of any nodes between them. */
    private fun drawExclusive(graphics: GuiGraphicsExtractor, layout: TechTreeLayout.Result, a: Identifier, b: Identifier) {
        val half = TechTreeGeometry.NODE / 2
        val from = layout.positions.getValue(a)
        val to = layout.positions.getValue(b)
        val ax = x + TechTreeGeometry.nodeX(from, panX)
        val ay = y + TechTreeGeometry.nodeY(from, panY) + half - EXCLUSIVE_RISE
        val bx = x + TechTreeGeometry.nodeX(to, panX)
        val by = y + TechTreeGeometry.nodeY(to, panY) + half - EXCLUSIVE_RISE
        val side = minOf(ax, bx) - EXCLUSIVE_GAP
        hLine(graphics, side, ax, ay, EXCLUSIVE)
        hLine(graphics, side, bx, by, EXCLUSIVE)
        for (dy in minOf(ay, by)..maxOf(ay, by) step DASH * 2) vLine(graphics, side, dy, minOf(dy + DASH - 1, maxOf(ay, by)), EXCLUSIVE)
    }

    private fun hLine(graphics: GuiGraphicsExtractor, x0: Int, x1: Int, y: Int, color: Int) = graphics.fill(minOf(x0, x1), y, maxOf(x0, x1) + 1, y + 1, color)

    private fun vLine(graphics: GuiGraphicsExtractor, x: Int, y0: Int, y1: Int, color: Int) = graphics.fill(x, minOf(y0, y1), x + 1, maxOf(y0, y1) + 1, color)

    private fun nodeAt(mx: Double, my: Double): Identifier? {
        val model = model()
        val visible = model.layout.positions.keys.filterTo(HashSet()) { model.look(it) != null }
        return TechTreeGeometry.nodeAt(model.layout, visible, panX, panY, mx - x, my - y)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (!contains(event.x(), event.y())) return false
        if (onButton(event.x(), event.y())) {
            if (event.button() != 0) return true
            Minecraft.getInstance().soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f))
            host?.toggleExpanded(this)
            return true
        }
        settled = true
        if (event.button() == 1) {
            nodeAt(event.x(), event.y())?.let(onAlternate)
            return true
        }
        if (event.button() != 0) return false
        pressed = true
        dragged = false
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (!pressed) return false
        if (dx != 0.0 || dy != 0.0) dragged = true
        panX -= dx
        panY -= dy
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (!pressed) return false
        pressed = false
        if (dragged) return true
        nodeAt(event.x(), event.y())?.let(onSelect)
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (!contains(mouseX, mouseY)) return false
        settled = true
        val sideways = Minecraft.getInstance().hasShiftDown()
        if (sideways) panX -= scrollY * SCROLL else panY -= scrollY * SCROLL
        panX -= scrollX * SCROLL
        return true
    }

    /** A halo around the node at [nx], [ny], fainter further out, [gap] pixels off it. */
    private fun glow(graphics: GuiGraphicsExtractor, nx: Int, ny: Int, size: Int, gap: Int, color: Int, strength: Float) {
        for (i in 1..HALO) {
            val out = gap + i
            graphics.outline(nx - out, ny - out, size + 2 * out, size + 2 * out, Pulse.color(color, strength * (HALO + 1 - i) / HALO))
        }
    }

    private fun frameColor(state: NodeState) = when (state) {
        NodeState.DONE -> DONE
        NodeState.AVAILABLE -> AVAILABLE
        NodeState.LOCKED -> LOCKED
    }

    companion object {
        const val BACKGROUND = 0xFF1A1A1A.toInt()
        const val NODE_FILL = 0xFF303030.toInt()
        const val DONE = 0xFF55CC55.toInt()
        const val AVAILABLE = 0xFFDDCC44.toInt()
        const val LOCKED = 0xFF5A5A5A.toInt()
        const val LOCKED_SHADE = 0xA0000000.toInt()
        const val SELECTED = 0xFFFFFFFF.toInt()
        const val EDGE = 0xFF555555.toInt()
        const val EDGE_DONE = 0xFF55AA55.toInt()
        const val BADGE = 0xFF1E5A78.toInt()
        const val BADGE_TEXT = 0xFFFFFFFF.toInt()
        const val EXCLUSIVE = 0xFFCC7744.toInt()
        const val MET = 0xFF77DD77.toInt()
        const val UNMET = 0xFFEE6666.toInt()
        const val REQUIREMENT_ICON = 8
        const val REQUIREMENT_TEXT_SCALE = 0.75f
        const val DASH = 3

        /** How far left of the nodes the bracket runs (links turn further out), and how far above their middle it starts. */
        const val EXCLUSIVE_GAP = 5
        const val EXCLUSIVE_RISE = 4
        const val SCROLL = 16.0

        /** How many pixels a node's glow reaches out, and the rim's reaches in. */
        const val HALO = 3
        const val RIM = 3

        /** The expand button's size, and its distance from the corner (clear of the rim's glow). */
        const val EXPAND_SIZE = 11
        const val EXPAND_INSET = 4
    }
}
