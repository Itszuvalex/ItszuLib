package com.itszuvalex.itszulib.client.screen

import com.itszuvalex.itszulib.api.color.ColorEffect
import com.itszuvalex.itszulib.api.color.ColorMode
import com.itszuvalex.itszulib.api.color.Hsv
import com.itszuvalex.itszulib.client.ScreenHelpers
import com.itszuvalex.itszulib.menu.MenuActionPayload
import com.itszuvalex.itszulib.menu.MenuColorEffect
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.neoforged.neoforge.client.network.ClientPacketDistributor
import java.util.Locale

/**
 * The colour tab ([MenuColorEffect]; DECISIONS D23): a block's light-strip colour. Pick the mode (solid, a pulse from
 * black, or a fade between two colours), which colour to edit, whether it is chosen or taken from the block's source
 * (a crystal, say), a colour (saturation and brightness square, hue bar, hex code) and the cycle length. A preview
 * strip runs the effect as the block shows it. Changes are sent when a click or drag ends; the server applies them.
 */
class ColorEffectPanel(private val color: MenuColorEffect, private val containerId: Int) : ScreenComponent(WIDTH, HEIGHT) {
    /** Which colour is being edited: 0 the first, 1 the second. */
    private var slot = 0

    private var hue = 0f
    private var sat = 0f
    private var value = 1f

    /** The colour last loaded into the picker from the block (per slot), so a change from elsewhere reloads it. */
    private var loaded: Int? = null
    private var loadedSlot = -1

    /** What is being dragged: the square, the hue bar, or nothing. */
    private var dragging = Drag.NONE

    private var hexBox: EditBox? = null
    private var hexTyped: String? = null

    private enum class Drag { NONE, SQUARE, HUE }

    private val view get() = color.view

    private val effect get() = view.effect

    override fun init(host: ComponentHost) {
        val x0 = x + PAD
        val third = (INNER - 2 * GAP) / 3
        for ((i, mode) in ColorMode.entries.withIndex()) {
            val key = mode.serializedName
            host.addHostWidget(ThemedButton(x0 + i * (third + GAP), y + MODE_Y, third, ROW_H, Component.translatable("gui.itszulib.color.mode.$key"),
                { send(MenuColorEffect.ACTION_MODE, mode.ordinal) }, Component.translatable("gui.itszulib.color.mode.$key.tooltip"), selected = { effect.mode == mode }))
        }
        val half = (INNER - GAP) / 2
        val slotW = half - SWATCH_GAP
        host.addHostWidget(ThemedButton(x0, y + SLOT_Y, slotW, ROW_H, Component.translatable("gui.itszulib.color.first"), { slot = 0 },
            Component.translatable("gui.itszulib.color.first.tooltip"), selected = { slot == 0 }))
        val second = host.addHostWidget(ThemedButton(x0 + half + GAP, y + SLOT_Y, slotW, ROW_H, Component.translatable("gui.itszulib.color.second"), { slot = 1 },
            Component.translatable("gui.itszulib.color.second.tooltip"), selected = { slot == 1 }))
        second.active = effect.mode == ColorMode.FADE
        secondButton = second
        val custom = host.addHostWidget(ThemedButton(x0, y + SOURCE_Y, half, ROW_H, Component.translatable("gui.itszulib.color.custom"), { setFromSource(false) },
            Component.translatable("gui.itszulib.color.custom.tooltip"), selected = { !fromSource() }))
        val sourceLabel = color.host()?.sourceName ?: Component.translatable("gui.itszulib.color.from_source")
        val source = host.addHostWidget(ThemedButton(x0 + half + GAP, y + SOURCE_Y, half, ROW_H, sourceLabel, { setFromSource(true) },
            Component.translatable("gui.itszulib.color.from_source.tooltip"), selected = { fromSource() }))
        sourceButtons = listOf(custom, source)
        val box = EditBox(host.hostFont, x0 + SWATCH + GAP + 1, y + HEX_Y, HEX_W, ROW_H, hexBox, Component.translatable("gui.itszulib.color.hex"))
        box.setMaxLength(7)
        box.setValue(hexTyped ?: hex(picked()))
        box.setResponder(::typedHex)
        hexBox = host.addHostWidget(box)
        host.addHostWidget(ThemedButton(x0 + INNER - 2 * ARROW - GAP, y + PERIOD_Y, ARROW, ROW_H, Component.literal("-"), { stepPeriod(-1) },
            Component.translatable("gui.itszulib.color.period.shorter")))
            .also { periodButtons = listOf(it) }
        host.addHostWidget(ThemedButton(x0 + INNER - ARROW, y + PERIOD_Y, ARROW, ROW_H, Component.literal("+"), { stepPeriod(1) },
            Component.translatable("gui.itszulib.color.period.longer")))
            .also { periodButtons = periodButtons + it }
    }

    private var secondButton: ThemedButton? = null
    private var sourceButtons: List<ThemedButton> = emptyList()
    private var periodButtons: List<ThemedButton> = emptyList()

    private fun send(action: Int, data: Int) = ClientPacketDistributor.sendToServer(MenuActionPayload(containerId, action, data))

    private fun fromSource(): Boolean = if (slot == 0) effect.firstFromSource else effect.secondFromSource

    private fun setFromSource(on: Boolean) {
        val first = if (slot == 0) on else effect.firstFromSource
        val second = if (slot == 1) on else effect.secondFromSource
        send(MenuColorEffect.ACTION_SOURCE, (if (first) 1 else 0) or (if (second) 2 else 0))
    }

    private fun stepPeriod(by: Int) = send(MenuColorEffect.ACTION_PERIOD, ColorEffect.stepPeriod(effect.period, by))

    /** The chosen colour of the slot being edited, as the block has it. */
    private fun storedColor(): Int = if (slot == 0) effect.first else effect.second

    /** The picker's colour. */
    private fun picked(): Int = Hsv.toRgb(hue, sat, value)

    private fun load(rgb: Int) {
        val hsv = Hsv.fromRgb(rgb)
        // Greys and black have no hue: keep the bar where it was.
        if (hsv[1] > 0f && hsv[2] > 0f) hue = hsv[0]
        if (hsv[2] > 0f) sat = hsv[1]
        value = hsv[2]
    }

    /** Sends the picker's colour for the slot being edited (it then stops coming from the source). */
    private fun commit() {
        val rgb = picked()
        loaded = rgb or ColorEffect.OPAQUE
        send(if (slot == 0) MenuColorEffect.ACTION_FIRST else MenuColorEffect.ACTION_SECOND, rgb and 0xFFFFFF)
        hexTyped = null
        hexBox?.let { if (!it.isFocused) it.value = hex(rgb) }
    }

    private fun typedHex(text: String) {
        hexTyped = text
        val digits = text.removePrefix("#")
        if (digits.length != 6) return
        val rgb = digits.toIntOrNull(16) ?: return
        load(rgb or ColorEffect.OPAQUE)
        loaded = rgb or ColorEffect.OPAQUE
        loadedSlot = slot
        send(if (slot == 0) MenuColorEffect.ACTION_FIRST else MenuColorEffect.ACTION_SECOND, rgb)
    }

    /** Reloads the picker when the block's colour for the slot changed elsewhere, or another slot is chosen. */
    private fun follow() {
        if (dragging != Drag.NONE) return
        // Following the source shows its colour, so a click starts from it.
        val shown = if (fromSource()) view.sourceColor ?: storedColor() else storedColor()
        if (slot == loadedSlot && shown == loaded) return
        loadedSlot = slot
        loaded = shown
        load(shown)
        hexTyped = null
        hexBox?.let { if (!it.isFocused) it.value = hex(shown) }
    }

    /** The effect as it would be with the picker's colour while it is being dragged. */
    private fun previewEffect(): ColorEffect {
        if (dragging == Drag.NONE) return effect
        return if (slot == 0) effect.copy(first = picked(), firstFromSource = false) else effect.copy(second = picked(), secondFromSource = false)
    }

    override fun extract(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, host: ComponentHost) {
        follow()
        ScreenStyle.panel(graphics, x, y, width, height)
        val font = host.hostFont
        val x0 = x + PAD
        val e = effect
        val fade = e.mode == ColorMode.FADE
        if (!fade && slot == 1) slot = 0
        secondButton?.active = fade
        sourceButtons.forEach { it.visible = view.hasSource }
        periodButtons.forEach { it.active = e.animated }

        // The effect as the block shows it, running.
        val level = Minecraft.getInstance().level
        val time = (level?.gameTime ?: 0L) + Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(false)
        val shown = previewEffect().colorAt(time.toDouble(), view.sourceColor)
        ScreenStyle.inset(graphics, x0, y + PREVIEW_Y, INNER, PREVIEW_H)
        if (shown != null) graphics.fill(x0 + 1, y + PREVIEW_Y + 1, x0 + INNER - 1, y + PREVIEW_Y + PREVIEW_H - 1, shown)
        else graphics.centeredText(font, Component.translatable("gui.itszulib.color.no_source"), x0 + INNER / 2, y + PREVIEW_Y + 2, ScreenStyle.TEXT_MUTED)

        // A swatch of each colour beside its button.
        val half = (INNER - GAP) / 2
        for (s in 0..1) {
            val sx = x0 + s * (half + GAP) + half - SWATCH_GAP + 2
            ScreenStyle.inset(graphics, sx, y + SLOT_Y, SWATCH_GAP - 2, ROW_H)
            val c = if (s == 1 && !fade) null else slotColor(s)
            if (c != null) graphics.fill(sx + 1, y + SLOT_Y + 1, sx + SWATCH_GAP - 3, y + SLOT_Y + ROW_H - 1, c)
        }
        if (!view.hasSource) graphics.text(font, Component.translatable("gui.itszulib.color.chosen"), x0, y + SOURCE_Y + 2, ScreenStyle.TEXT_MUTED, false)

        drawSquare(graphics)
        drawHue(graphics)

        ScreenStyle.inset(graphics, x0, y + HEX_Y, SWATCH, ROW_H)
        graphics.fill(x0 + 1, y + HEX_Y + 1, x0 + SWATCH - 1, y + HEX_Y + ROW_H - 1, picked())
        if (fromSource()) graphics.text(font, Component.translatable("gui.itszulib.color.following"), x0 + SWATCH + GAP + HEX_W + 2 * GAP, y + HEX_Y + 2, ScreenStyle.TEXT_MUTED, false)

        graphics.text(font, Component.translatable("gui.itszulib.color.period"), x0, y + PERIOD_Y + 2, if (e.animated) ScreenStyle.TEXT else ScreenStyle.TEXT_MUTED, false)
        val seconds = Component.translatable("gui.itszulib.color.seconds", seconds(e.period))
        graphics.text(font, seconds, x0 + INNER - 2 * ARROW - 2 * GAP - font.width(seconds), y + PERIOD_Y + 2, if (e.animated) ScreenStyle.TEXT else ScreenStyle.TEXT_MUTED, false)

        ScreenHelpers.tooltipIfHovered(graphics, mouseX, mouseY, x0, y + PICK_Y, INNER, SQUARE_H, listOf(Component.translatable("gui.itszulib.color.square.tooltip").withStyle(ChatFormatting.GRAY)))
        ScreenHelpers.tooltipIfHovered(graphics, mouseX, mouseY, x0, y + HUE_Y, INNER, HUE_H, listOf(Component.translatable("gui.itszulib.color.hue.tooltip").withStyle(ChatFormatting.GRAY)))
    }

    /** Slot [s]'s colour as the block shows it, or null for a source colour with no source now. */
    private fun slotColor(s: Int): Int? {
        val e = effect
        if (dragging != Drag.NONE && s == slot) return picked()
        val fromSource = if (s == 0) e.firstFromSource else e.secondFromSource
        return if (fromSource) view.sourceColor else if (s == 0) e.first else e.second
    }

    /** Saturation across, brightness down, at the picker's hue, with a ring at the picked point. */
    private fun drawSquare(graphics: GuiGraphicsExtractor) {
        val x0 = x + PAD
        val top = y + PICK_Y
        ScreenStyle.inset(graphics, x0, top, INNER, SQUARE_H)
        val w = INNER - 2
        val h = SQUARE_H - 2
        var cx = 0
        while (cx < w) {
            var cy = 0
            val s = (cx + CELL / 2f) / w
            while (cy < h) {
                val v = 1f - (cy + CELL / 2f) / h
                graphics.fill(x0 + 1 + cx, top + 1 + cy, x0 + 1 + minOf(cx + CELL, w), top + 1 + minOf(cy + CELL, h), Hsv.toRgb(hue, s, v))
                cy += CELL
            }
            cx += CELL
        }
        val px = x0 + 1 + (sat * (w - 1)).toInt()
        val py = top + 1 + ((1f - value) * (h - 1)).toInt()
        val ring = if (value > 0.5f) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        graphics.fill(px - 2, py - 2, px + 3, py - 1, ring)
        graphics.fill(px - 2, py + 2, px + 3, py + 3, ring)
        graphics.fill(px - 2, py - 1, px - 1, py + 2, ring)
        graphics.fill(px + 2, py - 1, px + 3, py + 2, ring)
    }

    private fun drawHue(graphics: GuiGraphicsExtractor) {
        val x0 = x + PAD
        val top = y + HUE_Y
        ScreenStyle.inset(graphics, x0, top, INNER, HUE_H)
        val w = INNER - 2
        for (i in 0 until w) graphics.fill(x0 + 1 + i, top + 1, x0 + 2 + i, top + HUE_H - 1, Hsv.toRgb(i.toFloat() / w, 1f, 1f))
        val hx = x0 + 1 + (hue * (w - 1)).toInt()
        graphics.fill(hx - 1, top, hx + 2, top + HUE_H, 0xFFFFFFFF.toInt())
        graphics.fill(hx, top + 1, hx + 1, top + HUE_H - 1, 0xFF000000.toInt())
    }

    private fun inSquare(mx: Double, my: Double) = mx >= x + PAD && mx < x + PAD + INNER && my >= y + PICK_Y && my < y + PICK_Y + SQUARE_H

    private fun inHue(mx: Double, my: Double) = mx >= x + PAD && mx < x + PAD + INNER && my >= y + HUE_Y && my < y + HUE_Y + HUE_H

    private fun dragTo(mx: Double, my: Double) {
        val w = INNER - 2
        when (dragging) {
            Drag.SQUARE -> {
                sat = ((mx - (x + PAD + 1)) / (w - 1)).toFloat().coerceIn(0f, 1f)
                value = (1f - ((my - (y + PICK_Y + 1)) / (SQUARE_H - 3)).toFloat()).coerceIn(0f, 1f)
            }
            Drag.HUE -> hue = ((mx - (x + PAD + 1)) / (w - 1)).toFloat().coerceIn(0f, 1f)
            Drag.NONE -> return
        }
        hexBox?.let { if (!it.isFocused) it.value = hex(picked()) }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val mx = event.x()
        val my = event.y()
        dragging = when {
            inSquare(mx, my) -> Drag.SQUARE
            inHue(mx, my) -> Drag.HUE
            else -> return false
        }
        hexBox?.isFocused = false
        dragTo(mx, my)
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (dragging == Drag.NONE) return false
        dragTo(event.x(), event.y())
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (dragging == Drag.NONE) return false
        dragTo(event.x(), event.y())
        dragging = Drag.NONE
        commit()
        return true
    }

    /** Edits slot [s] (for the showcase). */
    fun selectSlot(s: Int) {
        slot = s.coerceIn(0, 1)
    }

    companion object {
        const val WIDTH = 150
        const val PAD = 6
        const val GAP = 3
        const val INNER = WIDTH - 2 * PAD
        const val ROW_H = 12
        const val ARROW = 12
        const val CELL = 2
        const val SWATCH = 18
        const val SWATCH_GAP = 14
        const val HEX_W = 56
        const val PREVIEW_H = 12
        const val SQUARE_H = 44
        const val HUE_H = 9
        const val MODE_Y = PAD
        const val PREVIEW_Y = MODE_Y + ROW_H + 5
        const val SLOT_Y = PREVIEW_Y + PREVIEW_H + 5
        const val SOURCE_Y = SLOT_Y + ROW_H + 3
        const val PICK_Y = SOURCE_Y + ROW_H + 5
        const val HUE_Y = PICK_Y + SQUARE_H + 3
        const val HEX_Y = HUE_Y + HUE_H + 5
        const val PERIOD_Y = HEX_Y + ROW_H + 5
        const val HEIGHT = PERIOD_Y + ROW_H + PAD

        @JvmStatic
        fun hex(rgb: Int): String = "#%06X".format(Locale.ROOT, rgb and 0xFFFFFF)

        /** Ticks as seconds, without a trailing ".0" past ten. */
        @JvmStatic
        fun seconds(ticks: Int): String {
            val s = ticks / 20.0
            return if (s >= 10 && s % 1.0 == 0.0) "%.0f".format(Locale.ROOT, s) else "%.1f".format(Locale.ROOT, s)
        }
    }
}
