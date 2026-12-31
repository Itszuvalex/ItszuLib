package com.itszuvalex.itszulib.client.screen

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.InputWithModifiers
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/**
 * What a [SelectorList] shows for an entry: its [name], a muted second line, a tooltip, and a [picture] drawn at the
 * button's left end into the square of the given size (x, y, size).
 */
class SelectorEntry @JvmOverloads constructor(
    @JvmField val name: Component,
    @JvmField val detail: Component? = null,
    @JvmField val tooltip: Component? = null,
    @JvmField val picture: ((GuiGraphicsExtractor, Int, Int, Int) -> Unit)? = null,
)

/**
 * Picks one of any number of [entries]: a column of [rows] buttons, each [rowHeight] tall, that scrolls when there are
 * more entries than rows (mouse wheel, scrollbar, or the arrow keys past the first and last button). The [selected]
 * entry's index (-1: none) is drawn pressed in and tinted, and is in view when the list opens. [onSelect] gets the clicked index.
 */
class SelectorList @JvmOverloads constructor(
    width: Int,
    private val rowHeight: Int,
    private val rows: Int,
    private val entries: List<SelectorEntry>,
    private val selected: () -> Int = { -1 },
    private val onSelect: (Int) -> Unit,
) : ScreenComponent(width, rowHeight * rows) {
    /** The index of the first entry shown. */
    var scroll = 0
        private set
    private var revealed = false
    private var dragging = false
    private var dragOffset = 0
    private val buttons = ArrayList<RowButton>()

    private val needsBar get() = ListScroll.needsBar(entries.size, rows)
    /** The scrollbar ends where the last button does. */
    private val trackHeight get() = height - ROW_GAP
    private val thumbHeight get() = ListScroll.thumbHeight(trackHeight, entries.size, rows)
    private val thumbTop get() = y + ListScroll.thumbTop(trackHeight, thumbHeight, scroll, entries.size, rows)

    /** Scrolls so entry [index] is the first shown, as far as the list allows. */
    fun scrollTo(index: Int) {
        scroll = ListScroll.clamp(index, entries.size, rows)
        buttons.forEach { it.refresh() }
    }

    override fun init(host: ComponentHost) {
        if (!revealed) {
            revealed = true
            selected().takeIf { it >= 0 }?.let { scroll = ListScroll.reveal(it, scroll, entries.size, rows) }
        }
        buttons.clear()
        val buttonWidth = width - if (needsBar) BAR + BAR_GAP else 0
        for (row in 0 until minOf(rows, entries.size)) buttons += host.addHostWidget(RowButton(row, x, y + row * rowHeight, buttonWidth, rowHeight - ROW_GAP))
    }

    override fun extract(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, host: ComponentHost) {
        if (!needsBar) return
        val trackX = x + width - BAR
        graphics.fill(trackX, y, trackX + BAR, y + trackHeight, ScreenStyle.DARK)
        val hot = dragging || (mouseX in trackX until trackX + BAR && mouseY in thumbTop until thumbTop + thumbHeight)
        graphics.fill(trackX, thumbTop, trackX + BAR, thumbTop + thumbHeight, if (hot) ScreenStyle.TEXT else ScreenStyle.TEXT_MUTED)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (!needsBar || !contains(event.x(), event.y()) || event.x() < x + width - BAR) return false
        // Grab the thumb, or click the track beside it to move a page that way.
        val top = thumbTop
        if (event.y() >= top && event.y() < top + thumbHeight) {
            dragging = true
            dragOffset = (event.y() - top).toInt()
        } else scrollTo(ListScroll.page(scroll, if (event.y() < top) -1 else 1, entries.size, rows))
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (!dragging) return false
        scrollTo(ListScroll.scrollForThumbTop(trackHeight, thumbHeight, (event.y() - dragOffset - y).toInt(), entries.size, rows))
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (!dragging) return false
        dragging = false
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (!contains(mouseX, mouseY) || scrollY == 0.0) return false
        scrollTo(scroll + if (scrollY < 0) 1 else -1)
        return true
    }

    /** The button of the [row]th entry shown; which entry that is follows [scroll]. */
    private inner class RowButton(private val row: Int, x: Int, y: Int, width: Int, height: Int) : AbstractButton(x, y, width, height, Component.empty()) {
        private val entry get() = entries[scroll + row]

        init {
            refresh()
        }

        fun refresh() {
            message = entry.detail?.let { Component.empty().append(entry.name).append(", ").append(it) } ?: entry.name
            setTooltip(entry.tooltip?.let(Tooltip::create))
        }

        override fun onPress(input: InputWithModifiers) = onSelect(scroll + row)

        /** The arrow keys go on through the entries past the first and last button. */
        override fun keyPressed(event: KeyEvent): Boolean {
            val before = scroll
            if (event.isUp && row == 0) scrollTo(scroll - 1)
            if (event.isDown && row == buttons.lastIndex) scrollTo(scroll + 1)
            return scroll != before || super.keyPressed(event)
        }

        override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
            // A clicked button keeps the focus, which would light a row the mouse has left (or scrolled away from).
            val lit = isHovered || (isFocused && Minecraft.getInstance().lastInputType.isKeyboard)
            val state = when {
                selected() == scroll + row -> ScreenStyle.ButtonState.SELECTED
                lit -> ScreenStyle.ButtonState.HOVERED
                else -> ScreenStyle.ButtonState.IDLE
            }
            ScreenStyle.button(graphics, x, y, width, height, state, null)
            if (state == ScreenStyle.ButtonState.SELECTED) graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, (ScreenStyle.PROGRESS and 0xFFFFFF) or (0x55 shl 24))
            val shown = entry
            val size = height - 2 * PAD
            shown.picture?.invoke(graphics, x + PAD, y + PAD, size)
            val font = Minecraft.getInstance().font
            val textX = x + PAD + if (shown.picture != null) size + TEXT_GAP else TEXT_GAP
            val textWidth = x + width - PAD - textX
            val textHeight = if (shown.detail == null) font.lineHeight else 2 * font.lineHeight + LINE_GAP
            val textY = y + (height - textHeight) / 2 + 1
            fun line(text: Component, at: Int, color: Int) =
                graphics.text(font, ListScroll.ellipsize(text.string, textWidth) { font.width(it) }, textX, at, color, false)
            line(shown.name, textY, ScreenStyle.TEXT)
            shown.detail?.let { line(it, textY + font.lineHeight + LINE_GAP, ScreenStyle.TEXT_MUTED) }
        }

        override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
    }

    companion object {
        private const val BAR = 6
        private const val BAR_GAP = 2
        private const val ROW_GAP = 2
        private const val PAD = 2
        private const val TEXT_GAP = 4
        private const val LINE_GAP = 2
    }
}
