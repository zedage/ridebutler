package io.github.zedage.ridebutler.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.location.Location
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.zedage.ridebutler.core.Category
import io.github.zedage.ridebutler.core.LatLon
import io.github.zedage.ridebutler.core.SmoothRide
import io.github.zedage.ridebutler.core.Track
import io.github.zedage.ridebutler.core.UpcomingPlace
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.gestures.StandardScaleGestureDetector
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.expressions.Expression.product
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.concat
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Offline map with the route, the places of the list and the own position. In 3D the position is [clearPx] above the lower
 * edge, so that as much as possible of what comes is visible.
 */
@Composable
fun RouteMap(model: AppModel, dark: Boolean, zoomer: Zoomer, clearPx: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val view = remember {
        MapLibre.getInstance(context)
        // The tiles come from files: without this MapLibre waits for the network and keeps copies
        MapLibre.setConnected(true)
        HttpRequestUtil.setOkHttpClient(MapSource.client)
        OfflineManager.getInstance(context).setMaximumAmbientCacheSize(0, null)
        MapView(context).apply {
            onCreate(null)
            getMapAsync { map = it }
        }
    }
    ForwardLifecycle(view)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val height = size.height
    AndroidView({ view }, modifier.onSizeChanged { size = it })

    // All of them and not only those on the route: people also look around on the map
    val maps = model.regions.map { it.map }
    LaunchedEffect(map, dark, maps) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.uiSettings.isRotateGesturesEnabled = false
        m.uiSettings.isTiltGesturesEnabled = false
        m.uiSettings.isCompassEnabled = false
        m.uiSettings.isLogoEnabled = false
        m.uiSettings.isAttributionEnabled = false // shown under "About" and in the corner of the map
        m.setMaxZoomPreference(20.0)
        val json = withContext(Dispatchers.IO) {
            styleOf(context.assets.open(if (dark) "style-dark.json" else "style-light.json").bufferedReader().use { it.readText() }, maps)
        }
        m.setStyle(Style.Builder().fromJson(json)) { s ->
            addLayers(context, s, dark)
            showPosition(context, m, s)
            style = s
        }
    }
    // The view before a place was chosen, to return to it. Null after the map was moved by hand.
    var shown by remember { mutableStateOf<Track?>(null) }
    var before by remember { mutableStateOf<CameraPosition?>(null) }
    DisposableEffect(map) {
        val listener = MapLibreMap.OnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                before = null
                zoomer.isPlaced = true
            }
        }
        val reach = 30 * resources.displayMetrics.density
        val click = MapLibreMap.OnMapClickListener { point ->
            val m = map ?: return@OnMapClickListener false
            val finger = m.projection.toScreenLocation(point)
            fun distance(p: UpcomingPlace) = m.projection.toScreenLocation(LatLng(p.place.lat, p.place.lon)).let { hypot(it.x - finger.x, it.y - finger.y) }
            // Beside every symbol: closes the details
            model.selected = (model.list + listOfNotNull(model.targetEntry())).minByOrNull(::distance)?.takeIf { distance(it) < reach }
            true
        }
        // Holding and not tapping: gloves and drops tap by accident
        val hold = MapLibreMap.OnMapLongClickListener { point ->
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            model.placePin(LatLon(point.latitude, point.longitude))
            true
        }
        // Zooming with two fingers keeps following, moving the map ends it. A chosen place only pauses it.
        val tracking = object : OnCameraTrackingChangedListener {
            override fun onCameraTrackingChanged(mode: Int) = Unit
            override fun onCameraTrackingDismissed() {
                if (!zoomer.isApp && style != null && model.selected == null) model.pauseFollowing()
            }
        }
        map?.locationComponent?.addOnCameraTrackingChangedListener(tracking)
        map?.addOnCameraMoveStartedListener(listener)
        map?.addOnMapClickListener(click)
        map?.addOnMapLongClickListener(hold)
        // Every zoom that the app did not make itself is the choice of the rider
        val idle = MapLibreMap.OnCameraIdleListener {
            val at = map?.cameraPosition ?: return@OnCameraIdleListener
            if (model.selected != null || shown == null && (model.route != null || model.location == null)) {
                zoomer.last = at.zoom
                return@OnCameraIdleListener
            }
            if (!zoomer.isPlaced) {
                zoomer.last = at.zoom
                zoomer.isPlaced = abs(at.zoom - model.zoom) < 0.05
                return@OnCameraIdleListener
            }
            if (!zoomer.isWatching) {
                if (!zoomer.isMoving && abs(at.zoom - zoomer.last) > 0.05) model.keepZoom(at.zoom)
                zoomer.last = at.zoom
            }
            at.target?.let { model.view = MapSection(it.latitude, it.longitude, at.zoom) }
        }
        map?.addOnCameraIdleListener(idle)
        val fingers = object : MapLibreMap.OnScaleListener {
            override fun onScaleBegin(detector: StandardScaleGestureDetector) = zoomer.touched()
            override fun onScale(detector: StandardScaleGestureDetector) = Unit
            override fun onScaleEnd(detector: StandardScaleGestureDetector) = Unit
        }
        map?.addOnScaleListener(fingers)
        zoomer.map = map
        onDispose {
            map?.removeOnCameraMoveStartedListener(listener)
            map?.removeOnMapClickListener(click)
            map?.removeOnMapLongClickListener(hold)
            map?.removeOnCameraIdleListener(idle)
            map?.removeOnScaleListener(fingers)
            zoomer.map = null
            map?.locationComponent?.removeOnCameraTrackingChangedListener(tracking)
        }
    }

    // The track stays the same one while the places further on are loaded
    val route = model.route?.track
    LaunchedEffect(style, route) {
        val s = style ?: return@LaunchedEffect
        val points = route?.points.orEmpty()
        s.source(ROUTE).setGeoJson(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) }))
        // Other colours load the style again, the map must stay where it is
        if (points.size >= 2 && shown !== route) {
            shown = route
            val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.lat, it.lon) }).build()
            val m = map ?: return@LaunchedEffect
            val last = model.view
            zoomer.isApp = true
            if (last != null) {
                m.moveCamera(CameraUpdateFactory.newCameraPosition(flat(last.lat, last.lon, last.zoom)))
            } else {
                m.moveCamera(CameraUpdateFactory.paddingTo(0.0, 0.0, 0.0, 0.0))
                m.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 0.0, 0.0, (32 * resources.displayMetrics.density).toInt()))
            }
            zoomer.isApp = false
            zoomer.last = m.cameraPosition.zoom
            zoomer.isPlaced = true
        }
    }

    val others = model.routes.filter { it.track !== route }.map { it.track }
    LaunchedEffect(style, others) {
        val s = style ?: return@LaunchedEffect
        s.source(OTHERS).setGeoJson(FeatureCollection.fromFeatures(others.map { t -> Feature.fromGeometry(LineString.fromLngLats(t.points.map { Point.fromLngLat(it.lon, it.lat) })) }))
    }

    val list = model.list
    val selected = model.selected
    val target = model.targetEntry()
    LaunchedEffect(style, list, selected, target?.place, target?.aheadM) {
        val s = style ?: return@LaunchedEffect
        // Places far ahead first, so that the next ones lie on top. Fuel above all: a shop beside it must not hide it
        s.source(PLACES).setGeoJson(FeatureCollection.fromFeatures(list.filter { it.place != selected?.place && it.place != target?.place }.asReversed().sortedBy { it.place.category == Category.FUEL }.mapIndexed { i, p -> p.feature(resources, i) }))
        s.source(SELECTED).setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(selected?.takeIf { it.place != target?.place }?.let { s -> list.find { it.place == s.place } ?: s }, target).map { it.feature(resources) }))
    }
    var placeShown by remember { mutableStateOf(false) }
    LaunchedEffect(style, selected?.place) {
        if (style == null) return@LaunchedEffect
        if (selected == null) {
            before?.let {
                zoomer.last = it.zoom
                map?.moveCamera(CameraUpdateFactory.newCameraPosition(it))
            }
            before = null
        } else {
            if (!placeShown) before = map?.cameraPosition
            map?.animateCamera(CameraUpdateFactory.newCameraPosition(flat(selected.place.lat, selected.place.lon, 14.0)))
        }
        placeShown = selected != null
    }

    val detour = model.ride?.detour
    val isOnWayBack = model.isOnWayBack
    LaunchedEffect(style, detour, isOnWayBack) {
        val s = style ?: return@LaunchedEffect
        fun line(track: Track?) = LineString.fromLngLats(track?.points.orEmpty().map { Point.fromLngLat(it.lon, it.lat) })
        s.source(DETOUR).setGeoJson(line(if (isOnWayBack) detour?.back else detour?.there))
        s.source(DETOUR_BACK).setGeoJson(line(if (isOnWayBack) null else detour?.back))
        if (detour == null || !model.isDetourNew) return@LaunchedEffect
        model.isDetourNew = false
        // Planning beforehand: show all of it. On the way the map keeps following.
        if (model.follow && model.location != null) return@LaunchedEffect
        val points = detour.there.points + detour.back?.points.orEmpty()
        val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.lat, it.lon) }).build()
        val d = resources.displayMetrics.density
        fun px(dp: Int) = (dp * d).toInt()
        zoomer.isMovingFor(FOLLOW_MS)
        map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 0.0, 0.0, px(48), px(190), px(88), px(130)), FOLLOW_MS.toInt())
    }

    val location = model.location
    LaunchedEffect(style) {
        val m = map?.takeIf { style != null } ?: return@LaunchedEffect
        // Compose gives no pictures while the app is not visible
        drawRide(m, model, zoomer) { size }
    }

    // A chosen place stays in view until it is closed
    val follow = model.follow && selected == null && location != null
    val view3d = model.view3d
    LaunchedEffect(style, route, follow, view3d, height, clearPx) {
        val m = map?.takeIf { style != null } ?: return@LaunchedEffect
        if (!follow) {
            m.locationComponent.cameraMode = CameraMode.NONE
            return@LaunchedEffect
        }
        // Without a position MapLibre does not fly to the rider. It would only move the map of the whole world, which has no room to go
        // north, and zoom in at the equator. So it was after the first map was loaded.
        if (m.locationComponent.lastKnownLocation == null) m.locationComponent.forceLocationUpdate(location)
        zoomer.isMovingFor(FOLLOW_MS)
        zoomer.isApp = true
        m.moveCamera(CameraUpdateFactory.paddingTo(0.0, if (view3d) maxOf(0.0, height - 2.0 * clearPx) else 0.0, 0.0, 0.0))
        m.locationComponent.setCameraMode(
            if (view3d) CameraMode.TRACKING_GPS else CameraMode.TRACKING_GPS_NORTH, FOLLOW_MS, model.zoom, null, if (view3d) TILT_3D else 0.0, null,
        )
        zoomer.isApp = false
    }

    // After the following, which would stop the movement to the pin
    val pin = model.pin
    LaunchedEffect(style, pin) {
        val s = style ?: return@LaunchedEffect
        s.source(PIN).setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(pin?.let { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) })))
        if (pin == null || !model.isPinNew) return@LaunchedEffect
        model.isPinNew = false
        before = null
        val m = map ?: return@LaunchedEffect
        // The list covers a part of the map now: the pin must not be below it
        m.animateCamera(CameraUpdateFactory.newCameraPosition(flat(pin.lat, pin.lon, m.cameraPosition.zoom)))
    }
}

/** Moves the arrow and with it the map for every picture, and zooms with the speed. Waits while nothing moves: this spares the battery. */
private suspend fun drawRide(map: MapLibreMap, model: AppModel, zoomer: Zoomer, size: () -> IntSize) {
    val component = map.locationComponent
    val ride = SmoothRide()
    var seen: Shown? = null
    var lastNs = 0L
    var drawnNs = 0L
    var clocksNs = 0L
    zoomer.isWatching = false
    var isStill = true
    while (true) {
        if (isStill) snapshotFlow { model.shown }.first { it != null && it !== seen }
        val ns = withFrameNanos { it }
        // Every second picture of a fast screen: even steps, and enough for the eye
        if (ns - lastNs < MIN_PICTURE_NS) continue
        val seconds = ((ns - lastNs) / 1e9).coerceAtMost(1.0)
        lastNs = ns
        model.shown?.let {
            if (it !== seen) ride.see(it.sighting)
            seen = it
        }
        // Pictures and positions use two clocks. Their difference only changes when the phone sleeps, everything else is noise.
        val between = SystemClock.elapsedRealtimeNanos() - System.nanoTime()
        if (abs(between - clocksNs) > 50_000_000) clocksNs = between
        val isMoving = ride.moveTo((ns + clocksNs) / 1e6)
        val isZooming = component.cameraMode != CameraMode.NONE && zoomer.follow(seen?.sighting?.speedMs, seconds, ns)
        isStill = !isMoving && !isZooming
        // The map reports a stop after every single picture, so [Zoomer.follow] looks after the fingers meanwhile
        zoomer.isWatching = !isStill && component.cameraMode != CameraMode.NONE
        val at = ride.at ?: continue
        if (!isMoving) continue
        val here = LatLng(at.lat, at.lon)
        // The map is somewhere else: nobody sees the arrow
        if (component.cameraMode == CameraMode.NONE && ns - drawnNs < 1_000_000_000) {
            val point = map.projection.toScreenLocation(here)
            if (point.x < -100 || point.y < -100 || point.x > size().width + 100 || point.y > size().height + 100) continue
        }
        drawnNs = ns
        val heading = ride.heading
        val mode = if (heading == null) RenderMode.NORMAL else RenderMode.GPS
        if (component.renderMode != mode) component.renderMode = mode
        component.forceLocationUpdate(Location("").apply { latitude = at.lat; longitude = at.lon; bearing = heading?.toFloat() ?: 0f })
    }
}

/** The style with the maps of all regions as its one source. */
private fun styleOf(json: String, maps: List<File>): String {
    val tiles = JSONArray().put("${MapSource.open(maps)}/{z}/{x}/{y}")
    val source = JSONObject().put("type", "vector").put("tiles", tiles).put("maxzoom", 14)
    return JSONObject(json).put("sources", JSONObject().put("protomaps", source)).toString()
}

private const val TILT_3D = 55.0
private const val FOLLOW_MS = 700L

/** At most 60 pictures a second, with some room for uneven ones. */
private const val MIN_PICTURE_NS = 15_000_000L

/** The buttons + and -. Knows which changes of the zoom come from the app itself. */
class Zoomer(private val model: AppModel) {
    var map: MapLibreMap? = null
    var last = 0.0

    /** MapLibre ends the following when the app moves the map, as if the rider had done it. */
    var isApp = false

    /** False while the map still shows the whole world after the start: that is no choice of the rider. */
    var isPlaced = false
    private var target = 0.0
    private var until = 0L

    val isMoving get() = SystemClock.uptimeMillis() < until

    /** The app moves the map, and nobody has checked yet that it arrived. */
    private var isUnchecked = false

    fun isMovingFor(ms: Long) {
        target = model.zoom
        until = SystemClock.uptimeMillis() + ms + 100
        isUnchecked = true
    }

    /** Fingers win over a movement of the app. */
    fun touched() {
        until = 0
        isUnchecked = false
    }

    /** While the map moves with the rider, [follow] notices what the fingers do. */
    var isWatching = false
    private var ownZoom = 0.0
    private var ownSinceNs = 0L

    /** For one picture: the zoom of the fingers counts as soon as they rest, otherwise the auto zoom goes on. False if nothing changes. */
    fun follow(speedMs: Double?, seconds: Double, ns: Long): Boolean {
        val m = map ?: return false
        val now = m.cameraPosition.zoom
        if (isMoving) {
            last = now
            return true
        }
        // MapLibre drops a movement when another one comes in between, such as the first position after the start
        if (isUnchecked) {
            isUnchecked = false
            if (abs(now - model.zoom.coerceIn(m.minZoomLevel, m.maxZoomLevel)) > 0.05) {
                settle()
                return true
            }
        }
        if (abs(now - last) > 0.01) {
            if (abs(now - ownZoom) > 0.001) {
                ownZoom = now
                ownSinceNs = ns
            } else if (ns - ownSinceNs > REST_NS) {
                model.keepZoom(now)
                last = now
            }
            return true
        }
        if (!model.view3d || !model.isAutoZoom || !model.autoZoom.update(speedMs, seconds)) return false
        last = model.zoom.coerceAtMost(m.maxZoomLevel)
        m.locationComponent.zoomWhileTracking(last, 0)
        return true
    }

    /** To the zoom of the model, such as after switching the auto zoom. */
    fun settle() {
        val component = map?.locationComponent ?: return
        if (component.cameraMode == CameraMode.NONE) return
        isMovingFor(ZOOM_MS)
        component.zoomWhileTracking(model.zoom, ZOOM_MS)
        component.tiltWhileTracking(if (model.view3d) TILT_3D else 0.0, ZOOM_MS)
    }

    /** Quick taps add up. */
    fun by(steps: Int) {
        val m = map ?: return
        val from = if (isMoving) target else m.cameraPosition.zoom
        val to = (from + steps).coerceIn(5.0, m.maxZoomLevel)
        if (model.selected == null) model.keepZoom(to)
        isMovingFor(ZOOM_MS)
        target = to
        if (m.locationComponent.cameraMode == CameraMode.NONE) m.animateCamera(CameraUpdateFactory.zoomTo(to), ZOOM_MS.toInt())
        else m.locationComponent.zoomWhileTracking(to, ZOOM_MS)
    }

    private companion object {
        const val ZOOM_MS = 300L
        const val REST_NS = 300_000_000L
    }
}

private fun flat(lat: Double, lon: Double, zoom: Double) =
    CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).tilt(0.0).bearing(0.0).padding(0.0, 0.0, 0.0, 0.0).build()

/** The app gives every single position, see [drawRide]: the map asks for no location and adds no movement of its own. */
@SuppressLint("MissingPermission")
private fun showPosition(context: Context, map: MapLibreMap, style: Style) {
    val look = LocationComponentOptions.builder(context)
        .foregroundDrawable(R.drawable.position_dot).gpsDrawable(R.drawable.position_arrow).backgroundDrawable(R.drawable.position_none)
        .accuracyAlpha(0f).elevation(0f).enableStaleState(false).trackingGesturesManagement(true)
        .trackingAnimationDurationMultiplier(0f)
        .build()
    map.locationComponent.apply {
        activateLocationComponent(
            LocationComponentActivationOptions.builder(context, style).useDefaultLocationEngine(false).locationComponentOptions(look).build(),
        )
        isLocationComponentEnabled = true
    }
}

private const val ROUTE = "route"
private const val OTHERS = "routes-other"
val DETOUR_COLOR = androidx.compose.ui.graphics.Color(0xFFFF7A00)
private const val DETOUR = "detour"
private const val DETOUR_BACK = "detour-back"
private const val PLACES = "places-ahead"
val PIN_COLOR = androidx.compose.ui.graphics.Color(0xFF8E24AA)
private const val PIN = "pin"
private const val SELECTED = "place-selected"

private fun Style.source(id: String) = getSourceAs<GeoJsonSource>(id)!!

/** The place on the detour, also when it is not ahead on the route any more. */
private fun AppModel.targetEntry() = target?.let { UpcomingPlace(it, detourLeftM, 0.0, null) }

/** Without [order] MapLibre puts on top what is lower on the screen. */
private fun UpcomingPlace.feature(resources: android.content.res.Resources, order: Int = 0) =
    Feature.fromGeometry(Point.fromLngLat(place.lon, place.lat)).apply {
        addStringProperty("icon", place.category.name)
        addStringProperty("distance", formatDistance(resources, aheadM))
        addNumberProperty("order", order)
    }

private fun addLayers(context: Context, style: Style, dark: Boolean) {
    val density = context.resources.displayMetrics.density
    for (c in Category.entries) {
        style.addImage(c.name, badge(context, c, (34 * density).toInt()))
        style.addImage(c.name + "-big", badge(context, c, (52 * density).toInt()))
    }
    for (id in listOf(OTHERS, ROUTE, DETOUR, DETOUR_BACK, PIN, PLACES, SELECTED)) style.addSource(GeoJsonSource(id))
    val halo = if (dark) "#000000" else "#ffffff"
    val ink = if (dark) "#ffffff" else "#000000"
    // With new colours MapLibre has already put the own position back: it has to stay on top. The layers still have their old names.
    val position = style.layers.firstOrNull { it.id.startsWith("mapbox-location") }?.id
    fun add(layer: Layer) = if (position == null) style.addLayer(layer) else style.addLayerBelow(layer, position)
    val round = arrayOf(lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND))
    add(LineLayer("routes-other-line", OTHERS).withProperties(lineColor(if (dark) "#a8a8a8" else "#6b6b6b"), lineWidth(3.5f), lineOpacity(0.8f), *round))
    add(LineLayer("route-edge", ROUTE).withProperties(lineColor("#ffffff"), lineWidth(9f), *round))
    add(LineLayer("route-line", ROUTE).withProperties(lineColor("#0057ff"), lineWidth(5.5f), *round))
    add(LineLayer("detour-back", DETOUR_BACK).withProperties(lineColor(DETOUR_COLOR.toArgb()), lineWidth(5.5f), lineDasharray(arrayOf(1.6f, 1.2f))))
    add(LineLayer("detour-edge", DETOUR).withProperties(lineColor("#000000"), lineWidth(9f), *round))
    add(LineLayer("detour-line", DETOUR).withProperties(lineColor(DETOUR_COLOR.toArgb()), lineWidth(6f), *round))
    val size = (48 * density).toInt()
    style.addImage(PIN, ContextCompat.getDrawable(context, R.drawable.pin)!!.toBitmap(size, size))
    for ((id, suffix) in listOf(PLACES to "", SELECTED to "-big")) {
        val icon = concat(get("icon"), literal(suffix))
        add(
            SymbolLayer("$id-symbols", id)
                .withProperties(iconImage(icon), iconAllowOverlap(true), iconIgnorePlacement(true), symbolSortKey(get("order"))),
        )
        // The distances from the top symbol down. The invisible symbol keeps its room free, otherwise the distance of a hidden
        // place would stand below the symbol of another one.
        add(
            SymbolLayer("$id-distances", id).withProperties(
                iconImage(icon), iconOpacity(0f), iconAllowOverlap(true), symbolSortKey(product(get("order"), literal(-1))),
                textField(get("distance")), textFont(arrayOf("Noto Sans Medium")), textSize(15f), textOffset(arrayOf(0f, if (suffix == "") 1.3f else 2f)),
                textAnchor(Property.TEXT_ANCHOR_TOP), textOptional(true), textColor(ink), textHaloColor(halo), textHaloWidth(2f),
            ),
        )
    }
    add(SymbolLayer("pin-symbol", PIN).withProperties(iconImage(PIN), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconIgnorePlacement(true)))
}

/** White symbol on a coloured disc. */
private fun badge(context: Context, category: Category, size: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val r = size / 2f
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(r, r, r, paint)
    paint.color = category.color.toArgb()
    canvas.drawCircle(r, r, r * 0.9f, paint)
    val inset = (size * 0.22f).toInt()
    ContextCompat.getDrawable(context, category.icon)!!.apply { setBounds(inset, inset, size - inset, size - inset) }.draw(canvas)
    return bitmap
}

@Composable
private fun ForwardLifecycle(view: MapView) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.onPause()
            view.onStop()
            view.onDestroy()
        }
    }
}
