package org.academy.internal.client.gui.chrome

import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.widget.Widget

/**
 * Shared visual tokens for all AcademyCraft-Reborn skill GUIs.
 *
 * Aligned with the monochrome translucent-glass visual language of Data Terminal
 * (`TerminalHud`) and Item GUIs (`ControlTerminalScreen`, `MisakaNetworkPanelScreen`, `TutorialUi`).
 */
object SkillGuiTokens {
    // Surfaces (translucent neutral black glass layers)
    const val SURFACE_PANEL: Int = 0xA0000000.toInt()
    const val SURFACE_PANEL_SOFT: Int = 0x80000000.toInt()
    const val SURFACE_SECTION: Int = 0x38000000
    const val SURFACE_CANVAS: Int = 0x55000000
    const val SURFACE_ROW: Int = 0x28000000
    const val SURFACE_INPUT: Int = 0x55000000
    const val SURFACE_POPUP: Int = 0xD80A0C0E.toInt()

    // Plane Ladder control states (matching ControlTerminalScreen / MisakaNetworkPanelScreen)
    const val CONTROL_REST: Int = 0x24FFFFFF
    const val CONTROL_HOVER: Int = 0x42FFFFFF
    const val CONTROL_SELECTED: Int = 0x58FFFFFF
    const val CONTROL_PRESSED: Int = 0x6EFFFFFF
    const val CONTROL_DISABLED: Int = 0x12FFFFFF
    const val CONTROL_PRIMARY_REST: Int = 0x34FFFFFF
    const val CONTROL_PRIMARY_HOVER: Int = 0x4EFFFFFF

    // Borders & rules
    const val BORDER_OUTER: Int = 0x40FFFFFF
    const val BORDER_TOP_ACCENT: Int = 0xCCFFFFFF.toInt()
    const val BORDER_CORNER: Int = 0xEBFFFFFF.toInt()
    const val BORDER_PRIMARY: Int = 0xB8FFFFFF.toInt()
    const val DIVIDER_STRONG: Int = 0xB0FFFFFF.toInt()
    const val DIVIDER_INNER: Int = 0x38FFFFFF
    const val INPUT_RULE: Int = 0x70FFFFFF
    const val INPUT_RULE_FOCUS: Int = 0xFFFFFFFF.toInt()

    // Text hierarchy
    const val TEXT_PRIMARY: Int = 0xFFFFFFFF.toInt()
    const val TEXT_SECONDARY: Int = 0xBFFFFFFF.toInt()
    const val TEXT_MUTED: Int = 0x80FFFFFF.toInt()
    const val TEXT_DISABLED: Int = 0x55FFFFFF

    // Semantic feedback
    const val SEMANTIC_OK: Int = 0xFF79C58D.toInt()
    const val SEMANTIC_OK_BG: Int = 0x3379C58D
    const val SEMANTIC_WARN: Int = 0xFFE5B54F.toInt()
    const val SEMANTIC_WARN_BG: Int = 0x33E5B54F
    const val SEMANTIC_DANGER: Int = 0xFFE16F68.toInt()
    const val SEMANTIC_DANGER_BG: Int = 0x38E16F68

    // Restrained category accents (used only for 2dp title bar tick / active bar / step pills)
    const val ACCENT_NEUTRAL: Int = 0xFFFFFFFF.toInt()
    const val ACCENT_ELECTROMASTER: Int = 0xFF4FC3F7.toInt()
    const val ACCENT_TELEPORT: Int = 0xFFC77DFF.toInt()
    const val ACCENT_MELTDOWNER: Int = 0xFF7FE8B6.toInt()
    const val ACCENT_ACCELERATOR: Int = 0xFFE8ECEF.toInt()
    const val ACCENT_MENTALOUT: Int = 0xFFF5B041.toInt()
    const val ACCENT_DARKMATTER: Int = 0xFF8E99F3.toInt()

    // Scrollbar & slider tokens
    const val SCROLL_TRACK: Int = 0x28000000
    const val SCROLL_THUMB: Int = 0x99FFFFFF.toInt()
    const val SLIDER_TRACK: Int = 0x40FFFFFF
    const val SLIDER_FILL: Int = 0xFFFFFFFF.toInt()

    // Toggle switch tokens (matching Academy ToggleButtonWidget)
    const val TOGGLE_TRACK_OFF: Int = 0x38FFFFFF
    const val TOGGLE_TRACK_ON: Int = 0xD8FFFFFF.toInt()
    const val TOGGLE_THUMB_OFF: Int = 0xFFFFFFFF.toInt()
    const val TOGGLE_THUMB_ON: Int = 0xFF101214.toInt()

    // 4-tier typography sizes (logical dp/sp, never scaled below FONT_MIN_READABLE)
    const val FONT_TITLE: Float = 9.5f
    const val FONT_HEADING: Float = 8.5f
    const val FONT_BODY: Float = 8.0f
    const val FONT_CAPTION: Float = 6.75f
    const val FONT_MIN_READABLE: Float = 6.5f

    // Layout geometry constants
    const val HEADER_HEIGHT: Int = 26
    const val FOOTER_HEIGHT: Int = 28
    const val CONTROL_HEIGHT: Int = 18
    const val ROW_HEIGHT: Int = 20
    const val CORNER_BRACKET_LEN: Int = 6
    const val INSET_STANDARD: Int = 8
    const val GAP_STANDARD: Int = 4

    /**
     * Builds a unified monochrome plane-ladder [StateListDrawable] for Academy `ButtonWidget` controls,
     * visually identical to `ControlTerminalScreen` and `MisakaNetworkPanelScreen`.
     */
    @JvmStatic
    @JvmOverloads
    fun planeDrawable(selected: Boolean = false, primary: Boolean = false, danger: Boolean = false): StateListDrawable {
        val restColor = when {
            danger -> SEMANTIC_DANGER_BG
            selected -> CONTROL_SELECTED
            primary -> CONTROL_PRIMARY_REST
            else -> CONTROL_REST
        }
        val hoverColor = when {
            danger -> 0x55E16F68
            selected -> CONTROL_PRESSED
            primary -> CONTROL_PRIMARY_HOVER
            else -> CONTROL_HOVER
        }
        return StateListDrawable().apply {
            setDefault(ColorDrawable(restColor))
            addState(Widget.HOVERED, ColorDrawable(hoverColor))
            addState(Widget.FOCUSED, ColorDrawable(hoverColor))
            addState(Widget.PRESSED, ColorDrawable(CONTROL_PRESSED))
            addState(Widget.SELECTED, ColorDrawable(CONTROL_SELECTED))
        }
    }

    @JvmStatic
    fun inputDrawable(): StateListDrawable = StateListDrawable().apply {
        setDefault(ColorDrawable(SURFACE_INPUT))
        addState(Widget.FOCUSED, ColorDrawable(0x38FFFFFF))
    }
}
