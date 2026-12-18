package com.dragolabs.able.core.designsystem.theme

import androidx.compose.material3.MaterialShapes
import androidx.graphics.shapes.RoundedPolygon

/**
 * Expressive icon container shapes by category (design system rule, 0.12). The shape tells the
 * user which area a tile or card belongs to; the container color tells its state (enabled,
 * selected, unavailable). Every tile/card icon in a category uses the same shape, so shapes are
 * no longer picked per screen. Heroes may switch to [active] while their feature is running
 * (for example the torch while lit). Do not use a category shape for a different category.
 */
object AbleIconShapes {
    /** Device hardware and system controls (torch, screen lock, toggles, button shortcuts). */
    val device: RoundedPolygon get() = MaterialShapes.Cookie9Sided

    /** Network and connectivity (speed test, hotspot, private DNS, outages). */
    val network: RoundedPolygon get() = MaterialShapes.Clover4Leaf

    /** Files, storage, memory and app utilities (storage, shortcuts, activities). */
    val filesAndApps: RoundedPolygon get() = MaterialShapes.Square

    /** Measurement and location (GPS, level, ruler, compass, maps). */
    val measure: RoundedPolygon get() = MaterialShapes.Circle

    /** Advanced and privileged tools (shell, app lock, Shizuku). */
    val advanced: RoundedPolygon get() = MaterialShapes.Gem

    /** Battery and power. */
    val battery: RoundedPolygon get() = MaterialShapes.Pill

    /** Apps and packages. */
    val apps: RoundedPolygon get() = MaterialShapes.Cookie4Sided

    /** Neutral status, empty and informational states. */
    val status: RoundedPolygon get() = MaterialShapes.Cookie12Sided

    /** Active/running state of a hero (lit torch, running test). */
    val active: RoundedPolygon get() = MaterialShapes.Sunny
}
