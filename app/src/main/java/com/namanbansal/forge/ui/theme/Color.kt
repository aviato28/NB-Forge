package com.namanbansal.forge.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val Ember = Color(0xFFFF6A1A)
val EmberPressed = Color(0xFFE0560C)
val Charcoal = Color(0xFF18181B)

/** Near-black used on top of ember: white on orange fails contrast, this does not. */
val OnEmber = Color(0xFF17100B)

/**
 * Forge design tokens (docs/mockups-r3, "Design rules"). Restraint is the system: [ember] is only for the one primary
 * action, the brand mark and the hero number. Everything that is merely "selected" or "active" uses [accent], which is
 * plain ink (the inverse of the background), with [onAccent] on top. Three surfaces: [bg], [surface] and [surface2].
 */
@Immutable
data class ForgeColors(
    val ember: Color,
    val emberPressed: Color,
    val onEmber: Color,
    val accent: Color,
    val onAccent: Color,
    val tint: Color,
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val border: Color,
    val text: Color,
    val text2: Color,
    val isDark: Boolean,
)

val LightForgeColors = ForgeColors(
    ember = Ember,
    emberPressed = EmberPressed,
    onEmber = OnEmber,
    accent = Color(0xFF151517),
    onAccent = Color(0xFFFFFFFF),
    tint = Color(0xFFECEAE6),
    bg = Color(0xFFF6F5F3),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFECEAE6),
    border = Color(0xFFE5E3DF),
    text = Color(0xFF151517),
    text2 = Color(0xFF66666C),
    isDark = false,
)

val DarkForgeColors = ForgeColors(
    ember = Ember,
    emberPressed = EmberPressed,
    onEmber = OnEmber,
    accent = Color(0xFFF4F4F5),
    onAccent = Color(0xFF151517),
    tint = Color(0xFF232327),
    bg = Color(0xFF0E0E10),
    surface = Color(0xFF18181B),
    surface2 = Color(0xFF232327),
    border = Color(0xFF2A2A2F),
    text = Color(0xFFF4F4F5),
    text2 = Color(0xFF9B9BA3),
    isDark = true,
)

val LocalForgeColors = staticCompositionLocalOf { LightForgeColors }
