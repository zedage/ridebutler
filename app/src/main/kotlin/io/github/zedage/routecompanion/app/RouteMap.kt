package io.github.zedage.routecompanion.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.zedage.routecompanion.core.Category
import io.github.zedage.routecompanion.core.RoutePlaces
import io.github.zedage.routecompanion.core.UpcomingPlace
import kotlin.math.hypot
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** Offline map with the route, the places of the list and the own position. */
@Composable
fun RouteMap(model: AppModel, region: Region, dark: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val view = remember {
        MapLibre.getInstance(context)
        MapView(context).apply {
            onCreate(null)
            getMapAsync { map = it }
        }
    }
    ForwardLifecycle(view)
    AndroidView({ view }, modifier)

    LaunchedEffect(map, dark, region) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.uiSettings.isRotateGesturesEnabled = false
        m.uiSettings.isTiltGesturesEnabled = false
        m.uiSettings.isLogoEnabled = false
        m.uiSettings.isAttributionEnabled = false // shown under "About" and in the corner of the map
        m.setMaxZoomPreference(18.0)
        val json = context.assets.open(if (dark) "style-dark.json" else "style-light.json").bufferedReader().use { it.readText() }
        m.setStyle(Style.Builder().fromJson(json.replace("MAP_FILE", region.map.absolutePath))) { s ->
            addLayers(context, s, dark)
            style = s
        }
    }
    // The view before a place was chosen, to return to it. Null after the map was moved by hand.
    var before by remember { mutableStateOf<CameraPosition?>(null) }
    DisposableEffect(map) {
        val listener = MapLibreMap.OnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                model.follow = false
                before = null
            }
        }
        val reach = 30 * resources.displayMetrics.density
        val click = MapLibreMap.OnMapClickListener { point ->
            val m = map ?: return@OnMapClickListener false
            val finger = m.projection.toScreenLocation(point)
            fun distance(p: UpcomingPlace) = m.projection.toScreenLocation(LatLng(p.place.lat, p.place.lon)).let { hypot(it.x - finger.x, it.y - finger.y) }
            // Beside every symbol: closes the details
            model.selected = model.list.minByOrNull(::distance)?.takeIf { distance(it) < reach }
            true
        }
        map?.addOnCameraMoveStartedListener(listener)
        map?.addOnMapClickListener(click)
        onDispose {
            map?.removeOnCameraMoveStartedListener(listener)
            map?.removeOnMapClickListener(click)
        }
    }

    val route = model.route
    var shown by remember { mutableStateOf<RoutePlaces?>(null) }
    LaunchedEffect(style, route) {
        val s = style ?: return@LaunchedEffect
        val points = route?.track?.points.orEmpty()
        s.source(ROUTE).setGeoJson(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) }))
        // Other colours load the style again, the map must stay where it is
        if (points.size >= 2 && shown !== route) {
            shown = route
            val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.lat, it.lon) }).build()
            map?.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, (32 * resources.displayMetrics.density).toInt()))
        }
    }

    val list = model.list
    val selected = model.selected
    LaunchedEffect(style, list, selected) {
        val s = style ?: return@LaunchedEffect
        // Places far ahead first, so that the next ones lie on top
        s.source(PLACES).setGeoJson(FeatureCollection.fromFeatures(list.filter { it.place != selected?.place }.asReversed().map { it.feature(resources) }))
        s.source(SELECTED).setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(selected?.feature(resources))))
    }
    var placeShown by remember { mutableStateOf(false) }
    LaunchedEffect(style, selected?.place) {
        if (style == null) return@LaunchedEffect
        if (selected == null) {
            before?.let { map?.moveCamera(CameraUpdateFactory.newCameraPosition(it)) }
            before = null
        } else {
            if (!placeShown) before = map?.cameraPosition
            map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(selected.place.lat, selected.place.lon), 14.0))
        }
        placeShown = selected != null
    }

    val location = model.location
    // A chosen place stays in view until it is closed
    val follow = model.follow && selected == null
    LaunchedEffect(style, location, follow) {
        val s = style ?: return@LaunchedEffect
        val here = location ?: return@LaunchedEffect
        s.source(POSITION).setGeoJson(Point.fromLngLat(here.longitude, here.latitude))
        if (follow) {
            val zoom = map?.cameraPosition?.zoom?.coerceAtLeast(11.0) ?: 11.0
            map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(here.latitude, here.longitude), zoom))
        }
    }
}

private const val ROUTE = "route"
private const val PLACES = "places-ahead"
private const val SELECTED = "place-selected"
private const val POSITION = "position"

private fun Style.source(id: String) = getSourceAs<GeoJsonSource>(id)!!

private fun UpcomingPlace.feature(resources: android.content.res.Resources) =
    Feature.fromGeometry(Point.fromLngLat(place.lon, place.lat)).apply {
        addStringProperty("icon", place.category.name)
        addStringProperty("distance", formatDistance(resources, aheadM))
    }

private fun addLayers(context: Context, style: Style, dark: Boolean) {
    val density = context.resources.displayMetrics.density
    for (c in Category.entries) {
        style.addImage(c.name, badge(context, c, (34 * density).toInt()))
        style.addImage(c.name + "-big", badge(context, c, (52 * density).toInt()))
    }
    for (id in listOf(ROUTE, PLACES, SELECTED, POSITION)) style.addSource(GeoJsonSource(id))
    val halo = if (dark) "#000000" else "#ffffff"
    val ink = if (dark) "#ffffff" else "#000000"
    val round = arrayOf(lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND))
    style.addLayer(LineLayer("route-edge", ROUTE).withProperties(lineColor("#ffffff"), lineWidth(9f), *round))
    style.addLayer(LineLayer("route-line", ROUTE).withProperties(lineColor("#0057ff"), lineWidth(5.5f), *round))
    for ((id, suffix) in listOf(PLACES to "", SELECTED to "-big")) {
        val icon = org.maplibre.android.style.expressions.Expression.concat(get("icon"), org.maplibre.android.style.expressions.Expression.literal(suffix))
        style.addLayer(
            SymbolLayer("$id-symbols", id).withProperties(
                iconImage(icon), iconAllowOverlap(true), iconIgnorePlacement(true),
                textField(get("distance")), textFont(arrayOf("Noto Sans Medium")), textSize(15f), textOffset(arrayOf(0f, if (suffix == "") 1.3f else 2f)),
                textAnchor(Property.TEXT_ANCHOR_TOP), textOptional(true), textColor(ink), textHaloColor(halo), textHaloWidth(2f),
            ),
        )
    }
    style.addLayer(
        CircleLayer("position-dot", POSITION)
            .withProperties(circleRadius(9f), circleColor("#00a86b"), circleStrokeColor("#ffffff"), circleStrokeWidth(4f)),
    )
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
