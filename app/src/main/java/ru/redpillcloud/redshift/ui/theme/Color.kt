package ru.redpillcloud.redshift.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Design tokens of the "Liquid Glass Dark" design system (REDESIGN.md §5.2).
 *
 * Every colour used by the UI is declared here once. Screens and components must not
 * declare their own colours — they read these tokens (or the [VpnColors] grouping).
 *
 * The theme is dark by design: light values do not exist for this product.
 */

// ─── Scene background ───
val Background = Color(0xFF080D0B)
val BackgroundGradientTop = Color(0xFF102019)
val BackgroundGradientBottom = Color(0xFF080D0B)

// ─── Glass surfaces ───
val GlassFill = Color(0x12FFFFFF) // white, alpha 0.07
val GlassFillStrong = Color(0x1CFFFFFF) // white, alpha 0.11
val GlassBorder = Color(0x29FFFFFF) // white, alpha 0.16
val GlassBorderTop = Color(0x47FFFFFF) // white, alpha 0.28

// ─── Text ───
val TextPrimary = Color(0xFFFFFFFF)
val TextSecondary = Color(0xFFA2A2AF)
val TextTertiary = Color(0xFF6E6E78)

// ─── Accent ("red pill") ───
val Accent = Color(0xFF72F7B5)
val AccentSoft = Color(0x2472F7B5) // alpha 0.14
val AccentDark = Color(0xFF258C5B) // gradient partner of [Accent]

// ─── Semantic status ───
val Success = Color(0xFF72F7B5)
val SuccessSoft = Color(0x2430D158) // alpha 0.14
val Warning = Color(0xFFFFD60A)
val WarningSoft = Color(0x24FFD60A) // alpha 0.14
val Danger = Color(0xFFFF453A)
val DangerSoft = Color(0x24FF453A) // alpha 0.14

// ─── Chrome ───
val NavBarFill = Color(0xB30A0A0C) // #0A0A0C, alpha 0.7
val Divider = Color(0x14FFFFFF) // white, alpha 0.08

// ─── Floating nav bar (design/floating-nav-bar) ───
// The bar is a detached "pill" over the backdrop instead of a docked strip, so it reads
// as a glass object: darker and less transparent than NavBarFill (content scrolls behind
// it), hairline white edge, thin glint on the top edge and a soft drop shadow.
val NavBarFloatingFill = Color(0xED14201A) // #101013, alpha 0.95
val NavBarFloatingBorder = Color(0x1FFFFFFF) // white, alpha 0.12
val NavBarFloatingShadow = Color(0x73000000) // black, alpha 0.45
val NavBarItemActive = Color(0xFF72F7B5) // == Success, the "connected" green
val NavBarItemActiveFill = Color(0x2E30D158) // alpha 0.18 — disc fill
val NavBarItemActiveHalo = Color(0x2430D158) // alpha 0.14 — glow bleeding out of the disc
val NavBarItemActiveEdge = Color(0x6630D158) // alpha 0.40 — disc rim

/**
 * Single grouping object for the tokens above (REDESIGN.md §5.2 asks for the tokens to be
 * grouped in `VpnColors`). Prefer these members inside components/screens.
 */
object VpnColors {
    val Background = ru.redpillcloud.redshift.ui.theme.Background
    val BackgroundGradientTop = ru.redpillcloud.redshift.ui.theme.BackgroundGradientTop
    val BackgroundGradientBottom = ru.redpillcloud.redshift.ui.theme.BackgroundGradientBottom

    val GlassFill = ru.redpillcloud.redshift.ui.theme.GlassFill
    val GlassFillStrong = ru.redpillcloud.redshift.ui.theme.GlassFillStrong
    val GlassBorder = ru.redpillcloud.redshift.ui.theme.GlassBorder
    val GlassBorderTop = ru.redpillcloud.redshift.ui.theme.GlassBorderTop

    val TextPrimary = ru.redpillcloud.redshift.ui.theme.TextPrimary
    val TextSecondary = ru.redpillcloud.redshift.ui.theme.TextSecondary
    val TextTertiary = ru.redpillcloud.redshift.ui.theme.TextTertiary

    val Accent = ru.redpillcloud.redshift.ui.theme.Accent
    val AccentSoft = ru.redpillcloud.redshift.ui.theme.AccentSoft
    val AccentDark = ru.redpillcloud.redshift.ui.theme.AccentDark

    val Success = ru.redpillcloud.redshift.ui.theme.Success
    val SuccessSoft = ru.redpillcloud.redshift.ui.theme.SuccessSoft
    val Warning = ru.redpillcloud.redshift.ui.theme.Warning
    val WarningSoft = ru.redpillcloud.redshift.ui.theme.WarningSoft
    val Danger = ru.redpillcloud.redshift.ui.theme.Danger
    val DangerSoft = ru.redpillcloud.redshift.ui.theme.DangerSoft

    val NavBarFill = ru.redpillcloud.redshift.ui.theme.NavBarFill
    val Divider = ru.redpillcloud.redshift.ui.theme.Divider

    // Floating nav bar (design/floating-nav-bar).
    val NavBarFloatingFill = ru.redpillcloud.redshift.ui.theme.NavBarFloatingFill
    val NavBarFloatingBorder = ru.redpillcloud.redshift.ui.theme.NavBarFloatingBorder
    val NavBarFloatingShadow = ru.redpillcloud.redshift.ui.theme.NavBarFloatingShadow
    val NavBarItemActive = ru.redpillcloud.redshift.ui.theme.NavBarItemActive
    val NavBarItemActiveFill = ru.redpillcloud.redshift.ui.theme.NavBarItemActiveFill
    val NavBarItemActiveHalo = ru.redpillcloud.redshift.ui.theme.NavBarItemActiveHalo
    val NavBarItemActiveEdge = ru.redpillcloud.redshift.ui.theme.NavBarItemActiveEdge

    /** Glass edge highlight — the thin glint that sits on the top edge of a card. */
    val GlassGlint = Color(0x38FFFFFF) // white, alpha 0.22
}

/**
 * Latency → colour mapping shared by every screen (REDESIGN.md §5.2).
 * 0 means "not measured yet" and must render as "—", never as a number.
 */
fun pingColor(latencyMs: Int): Color = when {
    latencyMs <= 0 -> VpnColors.TextTertiary
    latencyMs < 100 -> VpnColors.Success
    latencyMs <= 250 -> VpnColors.Warning
    else -> VpnColors.Danger
}
