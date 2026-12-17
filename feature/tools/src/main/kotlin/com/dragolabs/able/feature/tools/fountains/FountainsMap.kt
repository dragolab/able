package com.dragolabs.able.feature.tools.fountains

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.ColorMatrixColorFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dragolabs.able.feature.tools.R
import org.osmdroid.api.IGeoPoint
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.simplefastpoint.LabelledGeoPoint
import org.osmdroid.views.overlay.simplefastpoint.SimpleFastPointOverlay
import org.osmdroid.views.overlay.simplefastpoint.SimpleFastPointOverlayOptions
import org.osmdroid.views.overlay.simplefastpoint.SimplePointTheme
import java.io.File

/** Imperative zoom handle for the toolbar (keyboard / D-pad alternative to pinch). */
internal class FountainsMapHandle {
    var view: MapView? = null
    fun zoomIn() { view?.controller?.zoomIn() }
    fun zoomOut() { view?.controller?.zoomOut() }
}

/**
 * OpenStreetMap view (osmdroid) with drinking-water markers and the user's position. Same tile
 * source, user agent, private tile cache and lifecycle handling as the Fake GPS map. Attribution
 * is drawn by the caller in Compose.
 */
@Composable
internal fun FountainsMap(
    startCenter: GeoPos,
    startZoom: Double,
    fountains: List<Fountain>,
    selectedKey: String?,
    user: GeoPos?,
    camera: FountainsCamera?,
    darkTiles: Boolean,
    pointColor: Int,
    selectedPointColor: Int,
    handle: FountainsMapHandle,
    onViewport: (BoundingBox, Double) -> Unit,
    onSelect: (Fountain) -> Unit,
    onTapEmpty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnViewport by rememberUpdatedState(onViewport)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnTapEmpty by rememberUpdatedState(onTapEmpty)
    val holder = remember { FountainOverlays() }

    val mapView = remember {
        configureOsmdroid(context)
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 4.0
            maxZoomLevel = 19.0
            isHorizontalMapRepetitionEnabled = false
            isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(MapView.getTileSystem().maxLatitude, MapView.getTileSystem().minLatitude, 0)
            controller.setZoom(startZoom)
            controller.setCenter(GeoPoint(startCenter.latitude, startCenter.longitude))
            overlays.add(
                MapEventsOverlay(
                    object : MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                            currentOnTapEmpty()
                            return false
                        }

                        override fun longPressHelper(p: GeoPoint): Boolean = false
                    },
                ),
            )
            overlays.add(holder.folder)
            fun report() {
                val box = boundingBox ?: return
                if (width == 0 || height == 0) return
                currentOnViewport(
                    BoundingBox(
                        south = box.latSouth.coerceIn(-90.0, 90.0),
                        west = box.lonWest.coerceIn(-180.0, 180.0),
                        north = box.latNorth.coerceIn(-90.0, 90.0),
                        east = box.lonEast.coerceIn(-180.0, 180.0),
                    ),
                    zoomLevelDouble,
                )
            }
            // When the view stops moving, re-decide drop markers vs dots from the points on screen.
            val settle = Runnable { holder.onViewportSettled(this) }
            fun moved() {
                report()
                removeCallbacks(settle)
                postDelayed(settle, SETTLE_MS)
            }
            addMapListener(
                object : MapListener {
                    override fun onScroll(event: ScrollEvent?): Boolean { moved(); return false }
                    override fun onZoom(event: ZoomEvent?): Boolean { moved(); return false }
                },
            )
            // The first layout can run before the projection has the final size: report again once
            // laid out, and on later size changes, so loading starts without waiting for a gesture.
            addOnFirstLayoutListener { _, _, _, _, _ -> post { report() } }
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) post { report() }
            }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        handle.view = mapView
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onDetach()
            handle.view = null
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { map ->
            map.overlayManager.tilesOverlay.setColorFilter(if (darkTiles) DarkTilesFilter else null)
            holder.sync(map, context, fountains, selectedKey, user, pointColor, selectedPointColor) { currentOnSelect(it) }
            if (camera != null && camera.id != holder.lastCameraId) {
                holder.lastCameraId = camera.id
                val point = GeoPoint(camera.target.latitude, camera.target.longitude)
                if (camera.zoom != null) {
                    map.controller.animateTo(point, maxOf(camera.zoom, map.zoomLevelDouble), CAMERA_ANIMATION_MS)
                } else {
                    map.controller.animateTo(point)
                }
            }
        },
    )
}

/**
 * Keeps the overlays between recompositions. When at most [FountainRendering.MARKER_LIMIT] points
 * are inside the visible bounds, points near the view are drop markers, diffed by OSM key (only
 * added/removed points touch the overlay); otherwise all points are drawn by one osmdroid
 * [SimpleFastPointOverlay] (grid-thinned dots, still tappable) and only the selected point gets a
 * marker on top. The choice is re-evaluated on every data change and when the viewport settles.
 */
private class FountainOverlays {
    val folder = FolderOverlay()
    var lastCameraId: Long = -1
    private var lastFountains: List<Fountain>? = null
    private var lastSelected: String? = null
    private var lastColors: Pair<Int, Int>? = null
    private var lastDots: Boolean? = null
    private var lastMarkerBox: BoundingBox? = null
    private val markers = HashMap<String, Marker>()
    private var fastOverlay: SimpleFastPointOverlay? = null
    private var selectedMarker: Marker? = null
    private var userMarker: Marker? = null
    private var lastArgs: SyncArgs? = null

    private class SyncArgs(
        val context: Context,
        val fountains: List<Fountain>,
        val selectedKey: String?,
        val user: GeoPos?,
        val pointColor: Int,
        val selectedPointColor: Int,
        val onSelect: (Fountain) -> Unit,
    )

    /** Map stopped moving: switch mode if the number of on-screen points crossed the limit. */
    fun onViewportSettled(map: MapView) {
        val args = lastArgs ?: return
        sync(map, args.context, args.fountains, args.selectedKey, args.user, args.pointColor, args.selectedPointColor, args.onSelect)
    }

    fun sync(
        map: MapView,
        context: Context,
        fountains: List<Fountain>,
        selectedKey: String?,
        user: GeoPos?,
        pointColor: Int,
        selectedPointColor: Int,
        onSelect: (Fountain) -> Unit,
    ) {
        lastArgs = SyncArgs(context, fountains, selectedKey, user, pointColor, selectedPointColor, onSelect)
        val normal = ContextCompat.getDrawable(context, R.drawable.fountains_marker)
        val selectedIcon = ContextCompat.getDrawable(context, R.drawable.fountains_marker_selected)
        val colors = pointColor to selectedPointColor
        val visible = visibleBox(map)
        val dots = FountainRendering.useDots(fountains, visible)
        val dataChanged = fountains !== lastFountains || colors != lastColors || dots != lastDots
        // In marker mode, markers cover the view plus a margin: refresh them once the view leaves it.
        val markerBoxStale = !dots && visible != null && lastMarkerBox?.let { !it.contains(visible) } != false
        if (dataChanged || markerBoxStale) {
            lastFountains = fountains
            lastColors = colors
            lastDots = dots
            if (dots) {
                clearMarkers()
                installFast(map, context, fountains, pointColor, selectedPointColor, onSelect)
                lastMarkerBox = null
            } else {
                removeFast(map)
                diffMarkers(map, FountainRendering.markerSubset(fountains, visible, selectedKey), selectedKey, normal, selectedIcon, onSelect)
                lastMarkerBox = visible?.let { v ->
                    val dLat = v.latSpan * FountainRendering.MARGIN
                    val dLon = v.lonSpan * FountainRendering.MARGIN
                    BoundingBox(v.south - dLat, v.west - dLon, v.north + dLat, v.east + dLon)
                }
            }
            lastSelected = null
        }

        if (selectedKey != lastSelected) {
            if (dots) {
                updateSelectedMarker(map, fountains, selectedKey, selectedIcon, onSelect)
            } else {
                lastSelected?.let { markers[it]?.icon = normal }
                selectedKey?.let { markers[it]?.icon = selectedIcon }
                bringToFront(selectedKey)
            }
            lastSelected = selectedKey
        }

        if (user != null) {
            val marker = userMarker ?: Marker(map).apply {
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = ContextCompat.getDrawable(context, R.drawable.fountains_user_dot)
                setInfoWindow(null)
                setOnMarkerClickListener { _, _ -> false }
                userMarker = this
            }
            marker.position = GeoPoint(user.latitude, user.longitude)
            if (marker !in map.overlays) map.overlays.add(marker)
        } else {
            userMarker?.let { map.overlays.remove(it) }
        }
        map.invalidate()
    }

    /** Visible map bounds, or null before the first layout. */
    private fun visibleBox(map: MapView): BoundingBox? {
        if (map.width == 0 || map.height == 0) return null
        val b = map.boundingBox ?: return null
        return BoundingBox(b.latSouth, b.lonWest, b.latNorth, b.lonEast)
    }

    private fun diffMarkers(
        map: MapView,
        fountains: List<Fountain>,
        selectedKey: String?,
        normal: Drawable?,
        selectedIcon: Drawable?,
        onSelect: (Fountain) -> Unit,
    ) {
        val wanted = fountains.associateBy { it.key }
        val iterator = markers.entries.iterator()
        while (iterator.hasNext()) {
            val (key, marker) = iterator.next()
            if (key !in wanted) {
                folder.remove(marker)
                iterator.remove()
            }
        }
        wanted.forEach { (key, f) ->
            val existing = markers[key]
            if (existing != null) {
                // Same point, maybe re-downloaded: keep the marker, refresh what it shows.
                existing.relatedObject = f
                if (existing.position.latitude != f.position.latitude || existing.position.longitude != f.position.longitude) {
                    existing.position = GeoPoint(f.position.latitude, f.position.longitude)
                }
                existing.title = f.name
            } else {
                val marker = Marker(map).apply {
                    position = GeoPoint(f.position.latitude, f.position.longitude)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = if (key == selectedKey) selectedIcon else normal
                    title = f.name
                    relatedObject = f
                    setInfoWindow(null)
                    setOnMarkerClickListener { m, _ -> (m.relatedObject as? Fountain)?.let(onSelect); true }
                }
                markers[key] = marker
                folder.add(marker)
            }
        }
        markers.forEach { (key, marker) -> marker.icon = if (key == selectedKey) selectedIcon else normal }
        bringToFront(selectedKey)
    }

    private fun clearMarkers() {
        markers.values.forEach(folder::remove)
        markers.clear()
    }

    private fun installFast(
        map: MapView,
        context: Context,
        fountains: List<Fountain>,
        pointColor: Int,
        selectedPointColor: Int,
        onSelect: (Fountain) -> Unit,
    ) {
        removeFast(map)
        val density = context.resources.displayMetrics.density
        val points: List<IGeoPoint> = fountains.map { LabelledGeoPoint(it.position.latitude, it.position.longitude, it.name) }
        val options = SimpleFastPointOverlayOptions.getDefaultStyle()
            .setAlgorithm(SimpleFastPointOverlayOptions.RenderingAlgorithm.MAXIMUM_OPTIMIZATION)
            .setSymbol(SimpleFastPointOverlayOptions.Shape.CIRCLE)
            .setRadius(FAST_RADIUS_DP * density)
            .setSelectedRadius(FAST_RADIUS_DP * 1.6f * density)
            .setCellSize((FAST_CELL_DP * density).toInt())
            .setIsClickable(true)
            .setPointStyle(Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = pointColor })
            .setSelectedPointStyle(Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = selectedPointColor })
        val overlay = SimpleFastPointOverlay(SimplePointTheme(points, false), options).apply {
            setOnClickListener { _, index -> fountains.getOrNull(index)?.let(onSelect) }
        }
        fastOverlay = overlay
        // Below the folder (selected marker) and the user dot, above the tap-to-clear overlay.
        map.overlays.add(map.overlays.indexOf(folder).coerceAtLeast(0), overlay)
    }

    private fun removeFast(map: MapView) {
        fastOverlay?.let { map.overlays.remove(it) }
        fastOverlay = null
        selectedMarker?.let { folder.remove(it) }
        selectedMarker = null
    }

    private fun updateSelectedMarker(
        map: MapView,
        fountains: List<Fountain>,
        selectedKey: String?,
        selectedIcon: Drawable?,
        onSelect: (Fountain) -> Unit,
    ) {
        selectedMarker?.let { folder.remove(it) }
        selectedMarker = null
        val f = selectedKey?.let { key -> fountains.firstOrNull { it.key == key } } ?: return
        selectedMarker = Marker(map).apply {
            position = GeoPoint(f.position.latitude, f.position.longitude)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            icon = selectedIcon
            title = f.name
            setInfoWindow(null)
            setOnMarkerClickListener { _, _ -> onSelect(f); true }
        }.also(folder::add)
    }

    private fun bringToFront(key: String?) {
        val marker = key?.let { markers[it] } ?: return
        folder.remove(marker)
        folder.add(marker)
    }

    companion object {
        private const val FAST_RADIUS_DP = 5f
        private const val FAST_CELL_DP = 12f
    }
}

/** OSM tile usage policy: identify the app; keep the cache private to the app (no storage permission). */
private fun configureOsmdroid(context: Context) {
    val config = Configuration.getInstance()
    config.load(context, context.getSharedPreferences(OSMDROID_PREFS, Context.MODE_PRIVATE))
    val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    config.userAgentValue = if (version != null) "${context.packageName}/$version" else context.packageName
    val base = File(context.cacheDir, "osmdroid")
    config.osmdroidBasePath = base
    config.osmdroidTileCache = File(base, "tiles")
}

/** Inverted, slightly dimmed tiles for dark theme (same filter as the Fake GPS map). */
private val DarkTilesFilter = ColorMatrixColorFilter(
    ColorMatrix(
        floatArrayOf(
            -0.85f, 0f, 0f, 0f, 230f,
            0f, -0.85f, 0f, 0f, 230f,
            0f, 0f, -0.85f, 0f, 235f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

private const val OSMDROID_PREFS = "able_osmdroid"
private const val CAMERA_ANIMATION_MS = 600L

/** Pause after the last scroll/zoom event before the marker mode is re-evaluated. */
private const val SETTLE_MS = 250L
