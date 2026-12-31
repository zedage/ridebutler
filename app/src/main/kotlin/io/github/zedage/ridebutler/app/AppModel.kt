package io.github.zedage.ridebutler.app

import android.app.Application
import android.content.Context
import android.location.Location
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.zedage.ridebutler.core.AutoZoom
import io.github.zedage.ridebutler.core.Category
import io.github.zedage.ridebutler.core.Detour
import io.github.zedage.ridebutler.core.DetourRide
import io.github.zedage.ridebutler.core.Exit
import io.github.zedage.ridebutler.core.Gpx
import io.github.zedage.ridebutler.core.GpxException
import io.github.zedage.ridebutler.core.Heading
import io.github.zedage.ridebutler.core.LatLon
import io.github.zedage.ridebutler.core.MapTiles
import io.github.zedage.ridebutler.core.Nearby
import io.github.zedage.ridebutler.core.NotARegionException
import io.github.zedage.ridebutler.core.NotTheSameRegionException
import io.github.zedage.ridebutler.core.Offer
import io.github.zedage.ridebutler.core.Place
import io.github.zedage.ridebutler.core.Region
import io.github.zedage.ridebutler.core.RegionStore
import io.github.zedage.ridebutler.core.RoutePlaces
import io.github.zedage.ridebutler.core.RouteProgress
import io.github.zedage.ridebutler.core.Section
import io.github.zedage.ridebutler.core.Sighting
import io.github.zedage.ridebutler.core.SpeedLimits
import io.github.zedage.ridebutler.core.Surroundings
import io.github.zedage.ridebutler.core.Track
import io.github.zedage.ridebutler.core.Tunnel
import io.github.zedage.ridebutler.core.TunnelRide
import io.github.zedage.ridebutler.core.Tunnels
import io.github.zedage.ridebutler.core.UpcomingPlace
import io.github.zedage.ridebutler.core.distanceM
import io.github.zedage.ridebutler.core.upcoming
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.Collections
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val FOLLOW_AGAIN_MS = 20_000L
private const val MAX_FROM_RIDER_M = 30_000.0

val CORRIDORS_M = listOf(1_000, 2_000, 5_000, 10_000, 20_000)

const val WHOLE_TOUR = Int.MAX_VALUE
val LOOK_AHEADS_M = listOf(50_000, 100_000, 200_000, WHOLE_TOUR)
private const val RETRY_M = 10_000

/** New distances around the rider after this way. */
private const val AROUND_STEP_M = 100.0

/** Tunnels are searched so far ahead, and again when less than half of it is left. */
private const val TUNNELS_M = 40_000.0

/** An older speed is not shown any more, such as in a tunnel. */
private const val SPEED_VALID_MS = 3_000L

/** Slower than this GPS does not know the direction, or reports noise while standing. */
private const val STANDING_MS = 1.0
private const val SLOW_MS = 3.0

/** Until the first guess in a tunnel. */
private const val TUNNEL_GO_ON_MS = 4_000L

/** What the map draws as the own position. [isGuessed] in a tunnel. */
class Shown(val sighting: Sighting, val isGuessed: Boolean)

/** A GPX file with several tracks, while the rider chooses one. */
class TrackChoice(val file: File, val name: String?, val tracks: List<Track>)

/** A loaded file is not the one that was published. */
private class DamagedException : IOException()

/** A part of the map: its centre and zoom. */
class MapSection(val lat: Double, val lon: Double, val zoom: Double)

class AppModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val store = RegionStore(app.filesDir)
    private val routeStore = RouteStore(app.filesDir)
    private var progress: RouteProgress? = null
    private var work: Job? = null

    /** Loads the next section while riding. Beside [work], so that the buttons still do something meanwhile. */
    private var loading: Job? = null

    /** Only one road network at a time fits into the memory. */
    private val roads = Mutex()

    /** Position where loading failed. Not tried again before riding on. */
    private var failedAtM by mutableStateOf<Double?>(null)

    /** Corridor and look ahead before a choice that still has to be loaded. */
    private var before: Pair<Int, Int>? = null

    /** The roads around the rider, only while [around]. */
    private var surroundings: Surroundings? = null
    private var looking: Job? = null

    var regions by mutableStateOf(store.load())
        private set

    /** Copied part of the map file, null if nothing is copied. */
    var importing by mutableStateOf<Float?>(null)
        private set
    val updates = Updates(app, prefs, viewModelScope, { regions }, { error = it }, ::installMap) {
        // Never while there is a list: it must not change on the way. Then the next start takes them over
        if (route == null && !around) launchWork { installWaiting() }
    }
    var computing by mutableStateOf(false)
        private set
    var trackChoice by mutableStateOf<TrackChoice?>(null)
        private set

    /** All open GPX files. Everything is measured only for the active one. */
    var routes by mutableStateOf<List<OpenRoute>>(emptyList())
        private set
    var activeRoute by mutableStateOf(prefs.getString("active", null))
        private set
    var route by mutableStateOf<RoutePlaces?>(null)
        private set

    @get:StringRes
    var error by mutableStateOf<Int?>(null)

    /** What the map and the list show. Versions before 0.17 had one of the first three. */
    var categories by mutableStateOf(
        prefs.getStringSet("categories", null)?.mapNotNull { name -> Category.entries.find { it.name == name } }?.toSet()
            ?: setOf(listOf(Category.FUEL, Category.FOOD, Category.SLEEP)[prefs.getInt("category", 0).coerceIn(0..2)]),
    )
        private set

    /** Older versions also had 500 m, which becomes the shortest one. */
    var corridorM by mutableStateOf(prefs.getInt("corridor", 5_000).coerceAtLeast(CORRIDORS_M.first()).takeIf { it in CORRIDORS_M } ?: 5_000)
        private set

    /** The list shows places up to this distance on the route. */
    var lookAheadM by mutableStateOf(prefs.getInt("ahead", 100_000).takeIf { it in LOOK_AHEADS_M } ?: 100_000)
        private set

    var colorMode by mutableStateOf(ColorMode.entries.find { it.name == prefs.getString("colors", null) } ?: ColorMode.LIGHT)
        private set

    var location by mutableStateOf<Location?>(null)
        private set

    /** Only for drawing: on the line if the rider is on it, and guessed in a tunnel. Null until there is a position. */
    var shown by mutableStateOf<Shown?>(null)
        private set
    private val tunnelRide = TunnelRide()

    /** Measured by GPS, in km/h. Null while it is not known. */
    var speedKmh by mutableStateOf<Int?>(null)
        private set

    /** The speed limit here, null if it is not known. */
    var limitKmh by mutableStateOf<Int?>(null)
        private set
    private var limits: Pair<List<Region>, SpeedLimits>? = null
    private var readingLimits: Job? = null

    /** The tunnels of a track, known up to a route metre. */
    private class KnownTunnels(val track: Track, val fromM: Double, val toM: Double, val list: List<Tunnel>)

    private var tunnels: KnownTunnels? = null
    private var digging: Job? = null
    private var ticking: Job? = null

    /** Direction of travel in degrees, null until known. Stays while standing, so that the map does not turn at a red light. */
    var heading by mutableStateOf<Float?>(null)
        private set
    private val direction = Heading()

    /** While following: map tilted, direction of travel on top. Otherwise flat with north on top. */
    var view3d by mutableStateOf(prefs.getBoolean("3d", true))
        private set

    /** The zoom the rider chose last, for each of the two views. */
    private var zoom3d = prefs.getFloat("zoom3d", 14f)
    private var zoomFlat = prefs.getFloat("zoomFlat", 11f)

    /** The slower, the nearer: only in 3D, where it replaces [zoom3d]. */
    var isAutoZoom by mutableStateOf(prefs.getBoolean("autoZoom", true))
        private set
    val autoZoom = AutoZoom()

    /** How much nearer than the auto zoom the rider wants it. */
    private var autoShift = prefs.getFloat("autoShift", 0f)
    private val isZoomAuto get() = view3d && isAutoZoom

    /** What the map should have now. */
    val zoom: Double get() = if (isZoomAuto) autoZoom.zoom + autoShift else (if (view3d) zoom3d else zoomFlat).toDouble()

    /** What the map showed last, to continue there after a restart. Null for a new route. */
    var view: MapSection? = prefs.getString("view", null)?.split(' ')?.mapNotNull(String::toDoubleOrNull)
        ?.takeIf { it.size == 3 }?.let { MapSection(it[0], it[1], it[2]) }

    /** Position on the route, rounded down to 100 m so that the list does not change every second. */
    var positionM by mutableStateOf(0.0)
        private set
    var onRoute by mutableStateOf(false)
        private set
    var wasOnRoute by mutableStateOf(false)
        private set
    var locked by mutableStateOf(false)

    /** The map moves with the position. Starts by itself on the route, ends when the map is moved by hand. */
    var follow by mutableStateOf(false)
        private set
    private var movedByHand = false
    private var untouchedMs = 0L
    var listOpen by mutableStateOf(false)
    var selected by mutableStateOf<UpcomingPlace?>(null)

    /** The way to a place and back, while there is one. */
    var ride by mutableStateOf<DetourRide?>(null)
        private set
    var isOnWayBack by mutableStateOf(false)
        private set
    var detourLeftM by mutableStateOf(0.0)
        private set
    var searching by mutableStateOf(false)
        private set

    /** A new detour has to be shown on the map once. */
    var isDetourNew = false

    /** The place the rider is on the way to. */
    val target: Place? by derivedStateOf { ride?.detour?.place?.takeIf { !isOnWayBack } }

    /** The list shows the places around the rider in all directions, and not those ahead on the route. Needs no route. */
    var around by mutableStateOf(false)
        private set
    var nearby by mutableStateOf<Nearby?>(null)
        private set

    /** Where the memory was too small for the roads around the rider, and with which distance. */
    var aroundFailed by mutableStateOf<Pair<LatLon, Int>?>(null)
        private set

    /** A spot on the map, set by holding it. The list then shows the places around it. Null most of the time. */
    var pin by mutableStateOf<LatLon?>(null)
        private set

    /** The places around the [pin], null while they are measured. */
    var pinned by mutableStateOf<Nearby?>(null)
        private set

    /** The memory was too small for the roads around the pin. */
    var pinFailed by mutableStateOf(false)
        private set
    private var pinning: Job? = null

    /** A new pin has to be shown on the map once. */
    var isPinNew = false

    /** How far ahead the list is complete: the chosen distance, less while the next section is missing. Null if nothing is known. */
    val shownM: Double? by derivedStateOf { route?.reachM(positionM, corridorM.toDouble())?.coerceAtMost(lookAheadM.toDouble()) }

    /** The list goes to the end of the route. */
    val isToTheEnd: Boolean by derivedStateOf { (shownM ?: 0.0) >= (route?.track?.lengthM ?: 0.0) - positionM }

    /** There was not enough memory for the roads from here on. */
    val isStuck: Boolean by derivedStateOf { shownM == null && failedAtM != null }

    val list: List<UpcomingPlace> by derivedStateOf { if (pin != null) pinned?.list(categories).orEmpty() else upcoming(categories) }

    /** Shops are switched on, but a map here is from before there were any. */
    val isWithoutShops: Boolean by derivedStateOf {
        Category.SHOP in categories && (if (pin != null) pinned?.isWithoutShops else if (around) nearby?.isWithoutShops else route?.isWithoutShops) == true
    }

    private fun upcoming(categories: Set<Category>): List<UpcomingPlace> {
        if (around) return nearby?.list(categories).orEmpty()
        val r = route ?: return emptyList()
        return upcoming(r.places, categories, positionM, corridorM.toDouble(), shownM ?: return emptyList())
    }

    /** The next place of each category, for the small symbols on the map. Counts from the same point as the list, with a pin from there. */
    val next: Map<Category, UpcomingPlace?> by derivedStateOf {
        Category.entries.associateWith { (if (pin != null) pinned?.list(setOf(it)).orEmpty() else upcoming(setOf(it))).firstOrNull() }
    }

    init {
        launchWork {
            installWaiting()
            computeSaved()
        }
    }

    /** Switches a category on or off. The chosen place stays, for example a hotel while looking for food. */
    fun toggle(value: Category) {
        categories = if (value in categories) categories - value else categories + value
        if (selected?.place?.category == value) selected = null
        if (categories.isEmpty() && pin == null) listOpen = false
        prefs.edit { putStringSet("categories", categories.map { it.name }.toSet()) }
    }

    fun chooseCorridor(metres: Int) = choose(metres, lookAheadM)

    fun chooseLookAhead(metres: Int) = choose(corridorM, metres)

    /** Valid at once. What is missing is loaded, and if the memory is too small the earlier choice comes back. */
    private fun choose(corridor: Int, ahead: Int) {
        val old = before ?: (corridorM to lookAheadM)
        selected = null
        keep(corridor, ahead)
        failedAtM = null
        before = old.takeIf { !isLoaded() }
        loadAhead()
        // First what the rider is waiting for
        pin?.let(::lookAroundPin)
        lookAround()
    }

    private fun keep(corridor: Int, ahead: Int) {
        corridorM = corridor
        lookAheadM = ahead
        prefs.edit { putInt("corridor", corridor).putInt("ahead", ahead) }
    }

    fun chooseAround(value: Boolean) {
        removePin()
        if (value == around) return
        around = value
        selected = null
        surroundings = null
        nearby = null
        aroundFailed = null
        // Without a route nothing else would bring the map to the rider
        if (value && route == null) startFollowing()
        lookAround()
        loadAhead()
    }

    fun placePin(at: LatLon) {
        pin = at
        isPinNew = true
        selected = null
        listOpen = true
        pauseFollowing()
        lookAroundPin(at)
    }

    fun removePin() {
        if (pin == null) return
        pinning?.cancel()
        pin = null
        pinned = null
        pinFailed = false
        selected = null
    }

    /** Measures once: a pin does not move. The roads are not kept, for the sake of the memory. */
    private fun lookAroundPin(at: LatLon) {
        pinning?.cancel()
        pinned = null
        pinFailed = false
        surroundings = null
        val limitM = corridorM.toDouble()
        val dirs = regions.map { it.dir }
        pinning = viewModelScope.launch {
            val result = try {
                roads.withLock {
                    withContext(Dispatchers.Default) {
                        val s = Surroundings.load(dirs, at, limitM)
                        s.from(s.onRoad(at) ?: at, limitM)
                    }
                }
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: IOException) {
                null
            }
            pinFailed = result == null
            pinned = result
            if (result != null) pin = result.at
        }
    }

    private fun here() = location?.let { LatLon(it.latitude, it.longitude) }

    private fun isAroundKnown(at: LatLon): Boolean {
        aroundFailed?.let { (where, limit) -> if (limit == corridorM && distanceM(where, at) < RETRY_M) return true }
        return nearby?.let { it.limitM == corridorM.toDouble() && distanceM(it.at, at) < AROUND_STEP_M } == true
    }

    /** Measures again from the position of the rider. Files are read only after some kilometres. */
    private fun lookAround() {
        if (!around || looking?.isActive == true) return
        looking = viewModelScope.launch {
            while (around) {
                val at = here() ?: return@launch
                if (isAroundKnown(at)) return@launch
                val limit = corridorM
                val maps = regions
                // Distances from too far away are worse than none
                if (nearby?.let { distanceM(it.at, at) > 5 * AROUND_STEP_M } == true) nearby = null
                val known = surroundings?.takeIf { it.covers(at, limit.toDouble()) }
                if (known == null) surroundings = null
                val result = try {
                    val s = known ?: roads.withLock { withContext(Dispatchers.Default) { Surroundings.load(maps.map { it.dir }, at, limit.toDouble()) } }
                    s to withContext(Dispatchers.Default) { s.from(at, limit.toDouble()) }
                } catch (_: OutOfMemoryError) {
                    null
                } catch (_: IOException) {
                    null
                }
                if (!around || regions != maps) continue
                surroundings = result?.first
                nearby = result?.second
                aroundFailed = if (result == null) at to limit else null
            }
        }
    }

    /** Other map files: what was read from the old ones does not count any more. */
    private fun forgetAround() {
        surroundings = null
        nearby = null
        aroundFailed = null
        // First what the rider is waiting for
        pin?.let(::lookAroundPin)
        lookAround()
    }

    fun chooseColors(mode: ColorMode) {
        colorMode = mode
        prefs.edit { putString("colors", mode.name) }
    }

    fun toggleView3d() {
        view3d = !view3d
        prefs.edit { putBoolean("3d", view3d) }
    }

    fun switchAutoZoom(value: Boolean) {
        isAutoZoom = value
        autoZoom.start(speedMs())
        prefs.edit { putBoolean("autoZoom", value) }
    }

    /** The rider chose this zoom of the map. */
    fun keepZoom(value: Double) {
        if (isZoomAuto) {
            // Looking around somewhere else says nothing about riding
            if (!follow) return
            autoShift = (value - autoZoom.zoom).toFloat()
        } else if (view3d) zoom3d = value.toFloat() else zoomFlat = value.toFloat()
        prefs.edit { putFloat("zoom3d", zoom3d).putFloat("zoomFlat", zoomFlat).putFloat("autoShift", autoShift) }
    }

    fun saveView() = prefs.edit { putString("view", view?.run { "$lat $lon $zoom" }) }

    /** Back to the own position, away from a chosen place or a pin. */
    fun followPosition() {
        removePin()
        selected = null
        startFollowing()
    }

    private fun speedMs() = location?.takeIf { it.hasSpeed() }?.speed?.toDouble()

    private fun startFollowing() {
        if (!follow) autoZoom.start(speedMs())
        follow = true
        movedByHand = false
    }

    /** The map was moved by hand. It follows again after riding for a while without touching the screen. */
    fun pauseFollowing() {
        follow = false
        movedByHand = true
        untouchedMs = 0
    }

    fun touched() {
        untouchedMs = 0
    }

    /** Counts only time in motion: at a red light the rider can look at the map as long as it takes. */
    private fun followAgain(new: Location) {
        val last = location ?: return
        if (!movedByHand) return
        val ms = (new.elapsedRealtimeNanos - last.elapsedRealtimeNanos) / 1_000_000
        if (ms <= 0) return
        val speed = if (new.hasSpeed()) new.speed else last.distanceTo(new) * 1000 / ms
        if (speed > 3) untouchedMs += ms.coerceAtMost(3_000)
        if (untouchedMs >= FOLLOW_AGAIN_MS) startFollowing()
    }

    /** Whether a way can be drawn to a place around the pin: it may be far away from the rider and the route. */
    fun isInReach(place: Place) = !around && route?.places?.any { it.place == place } == true ||
        here()?.let { distanceM(it, LatLon(place.lat, place.lon)) <= MAX_FROM_RIDER_M } == true

    /** The way to a place and back to the route. Again for the same place: a new way from here. */
    fun routeTo(place: Place) = launchWork {
        if (around || pin != null && route?.places?.none { it.place == place } == true) {
            routeFromHere(place)
            return@launchWork
        }
        val r = route ?: return@launchWork
        val p = progress ?: return@launchWork
        // The place of a long detour may not be in the section any more
        val current = ride?.detour?.takeIf { it.place == place }
        val exit = r.places.find { it.place == place }?.let { it.nextExit(positionM, corridorM.toDouble()) ?: it.exits.last() }
            ?: current?.let { Exit(it.leaveM, it.there.lengthM) }
        if (exit == null) {
            error = R.string.error_no_way
            return@launchWork
        }
        val here = here()
        val leaveM = current?.leaveM ?: exit.routeM
        // Before the exit the way starts there. Far away, such as at home, too.
        val isBeside = if (p.onRoute) p.positionM > leaveM + 50 else leaveM - p.positionM <= Detour.MAX_MISSED_M
        val rider = here?.takeIf { isBeside && distanceM(it, LatLon(place.lat, place.lon)) <= MAX_FROM_RIDER_M }
        val detour = plan(r.track, place, if (rider != null) maxOf(leaveM, p.positionM) else leaveM, exit.detourM, rider)
        if (detour == null) {
            error = R.string.error_no_way
            return@launchWork
        }
        show(detour, p.positionM)
    }

    /** From the rider to a place around, and back to the route if it is near. */
    private suspend fun routeFromHere(place: Place) {
        val here = here()
        val routeM = progress?.positionM ?: 0.0
        val roadM = nearby?.list(setOf(place.category))?.find { it.place == place }?.aheadM ?: corridorM.toDouble()
        val detour = here?.let { plan(route?.track, place, routeM, roadM, it, isFromRider = true) }
        if (detour == null) error = R.string.error_no_way else show(detour, routeM)
    }

    private fun show(detour: Detour, routeM: Double) {
        isDetourNew = true
        removePin()
        selected = null
        listOpen = false
        start(DetourRide(detour, routeM = routeM))
        location?.let(::locate)
    }

    private suspend fun plan(track: Track?, place: Place, leaveM: Double, detourM: Double, rider: LatLon?, isFromRider: Boolean = false): Detour? {
        searching = true
        try {
            val dirs = regions.map { it.dir }
            return roads.withLock {
                withContext(Dispatchers.Default) {
                    Detour.plan(dirs, track, place, leaveM, detourM, rider)
                        ?: rider?.takeIf { !isFromRider }?.let { Detour.plan(dirs, track, place, leaveM, detourM) }
                }
            }
        } finally {
            searching = false
        }
    }

    private fun start(value: DetourRide) {
        ride = value
        showDetour(value)
    }

    fun endDetour() {
        ride = null
        isOnWayBack = false
        prefs.edit { remove("detour") }
    }

    /** Also saves it: Android may end the app during a night in a hotel. */
    private fun showDetour(value: DetourRide) {
        val isNew = isOnWayBack != value.visited || value.detour.key() != prefs.getString("detour", null)?.substringBeforeLast(' ')
        isOnWayBack = value.visited
        detourLeftM = Math.ceil(value.remainingM / 50) * 50
        // Without a route there is nothing to restore it with
        if (isNew && route != null) prefs.edit { putString("detour", "${value.detour.key()} ${value.visited}") }
    }

    private fun Detour.key() = "${place.lat} ${place.lon} $leaveM"

    private suspend fun restoreDetour(r: RoutePlaces) {
        val saved = prefs.getString("detour", null)?.split(' ')?.takeIf { it.size == 4 } ?: return
        val reachable = r.places.find { it.place.lat.toString() == saved[0] && it.place.lon.toString() == saved[1] }
        val detour = reachable?.let { plan(r.track, it.place, saved[2].toDouble(), it.exits.maxOf(Exit::detourM), null) }
        val isBack = saved[3].toBoolean()
        if (detour == null || isBack && detour.back == null) endDetour() else start(DetourRide(detour, isBack, routeM = 0.0))
    }

    /** A map from the internet, in one or more files. */
    private fun installMap(offer: Offer, files: List<File>) {
        launchWork(isUrgent = true) {
            try {
                copy {
                    if (!offer.parts.zip(files).all { (part, file) -> part.matches(file) }) throw DamagedException()
                    offer.bytes to SequenceInputStream(Collections.enumeration(files.map { it.inputStream() }))
                }
            } catch (e: CancellationException) {
                // The app was closed: the files are still there the next time
                throw e
            } catch (e: Exception) {
                updates.forget(offer.id)
                throw e
            }
            updates.forget(offer.id)
            useRegions()
        }
    }

    /** Adds a map file. [open] gives its size and content. */
    private suspend fun copy(open: () -> Pair<Long, InputStream>) {
        importing = 0f
        try {
            withContext(Dispatchers.IO) {
                val (size, input) = open()
                input.use {
                    var shown = 0L
                    store.import(it) { copied ->
                        val percent = if (size > 0) (copied * 100 / size).coerceAtMost(100) else 0
                        if (percent != shown) {
                            shown = percent
                            importing = percent / 100f
                        }
                    }
                }
            }
        } finally {
            importing = null
        }
    }

    private suspend fun useRegions() {
        regions = withContext(Dispatchers.IO) { store.load() }
        forgetAround()
        tunnels = null
        computeSaved()
    }

    /** Places that were loaded the last time. A file that does not fit is only forgotten, the older places stay. */
    private suspend fun installWaiting() {
        regions = withContext(Dispatchers.IO) {
            val files = updates.waiting()
            if (files.isEmpty()) return@withContext null
            for (file in files) {
                val (id, date) = file.name.split('.')
                try {
                    // A map that came later has newer places
                    if (store.load().any { it.id == id && it.placesDate < date }) file.inputStream().use { store.import(it) {} }
                } catch (_: NotTheSameRegionException) {
                } catch (_: NotARegionException) {
                } catch (_: IOException) {
                } finally {
                    file.delete()
                }
            }
            store.load()
        } ?: return
    }

    fun deleteRegion(region: Region) = launchWork {
        withContext(Dispatchers.IO) { store.delete(region) }
        regions -= region
        // The map still shows the deleted files
        route = null
        forgetAround()
        tunnels = null
        computeSaved()
    }

    /** Adds the file to the open ones and makes it the active one. */
    fun openGpx(uri: Uri) {
        viewModelScope.launch {
            attempt {
                val part = withContext(Dispatchers.IO) { File.createTempFile("route", ".gpx", app.cacheDir) }
                var isKept = false
                try {
                    val new = withContext(Dispatchers.IO) {
                        (app.contentResolver.openInputStream(uri) ?: throw IOException()).use { input ->
                            part.outputStream().use { input.copyTo(it) }
                        }
                        TrackChoice(part, name(uri), part.inputStream().use(Gpx::read))
                    }
                    isKept = true
                    trackChoice?.file?.delete()
                    trackChoice = new
                    if (new.tracks.size == 1) chooseTrack(0)
                } finally {
                    if (!isKept) part.delete()
                }
            }
        }
    }

    fun chooseTrack(index: Int) {
        val choice = trackChoice ?: return
        trackChoice = null
        launchWork(isUrgent = true) {
            val id = withContext(Dispatchers.IO) { routeStore.add(choice.file, choice.name, index) }
            readRoutes()
            start(id)
        }
    }

    fun chooseRoute(value: OpenRoute) {
        if (value.id == activeRoute && value === shownRoute()) {
            // Nothing to measure again
            chooseAround(false)
            return
        }
        launchWork(isUrgent = true) { start(value.id) }
    }

    /** Only the copy inside the app is deleted. */
    fun closeRoute(value: OpenRoute) = launchWork(isUrgent = true) {
        withContext(Dispatchers.IO) { routeStore.delete(value) }
        routes -= value
        if (value.id != activeRoute) {
            // Closing may have interrupted the measuring of the active one
            if (route == null || shownRoute()?.id != activeRoute) computeSaved()
            return@launchWork
        }
        activate(null)
        endDetour()
        removePin()
        progress = null
        route = null
        view = null
        selected = null
        failedAtM = null
        positionM = 0.0
        onRoute = false
        wasOnRoute = false
        tunnels = null
        tunnelRide.reset()
        draw()
        if (around) startFollowing() else listOpen = false
    }

    /** The one on the screen. Not yet the active one while that is being measured. */
    private fun shownRoute() = route?.let { r -> routes.find { it.track === r.track } }

    private fun activate(id: String?) {
        activeRoute = id
        prefs.edit { if (id == null) remove("active") else putString("active", id) }
    }

    private suspend fun readRoutes() {
        val known = routes
        routes = withContext(Dispatchers.IO) { routeStore.load(known) }
    }

    private suspend fun start(id: String) {
        val new = routes.find { it.id == id } ?: return
        // Without a map file for the new one the earlier one stays, if it is still open
        val old = shownRoute()?.id
        activate(id)
        endDetour()
        removePin()
        listOpen = false
        around = false
        forgetAround()
        if (!compute(new.track, isNew = true) && old != null) {
            activate(old)
            loadAhead()
        }
    }

    /** The active route again, with the regions there are now. */
    private suspend fun computeSaved() {
        withContext(Dispatchers.IO) { routeStore.takeOver(prefs.getInt("track", 0)) }?.let(::activate)
        readRoutes()
        routes.find { it.id == activeRoute }?.let { compute(it.track) }
    }

    /** False if there is no map file for this track. A new one is shown as a whole, otherwise the map stays where it was. */
    private suspend fun compute(track: Track, isNew: Boolean = false): Boolean {
        if (regions.isEmpty()) return false
        computing = true
        selected = null
        try {
            val new = RouteProgress(track)
            location?.let { new.update(it.latitude, it.longitude, it.elapsedRealtimeNanos / 1_000_000) }
            // The place of a saved detour must be in the first section, also if the rider was past the exit
            val saved = prefs.getString("detour", null)?.split(' ')?.getOrNull(2)?.toDoubleOrNull()
            val result = firstSection(track, saved?.let { maxOf(0.0, it - RoutePlaces.MAX_DETOUR_M) } ?: new.positionM)
            if (result.unknownM > track.lengthM * 0.95) {
                error = R.string.error_no_road
                return false
            }
            progress = new
            positionM = 0.0
            onRoute = false
            wasOnRoute = false
            follow = locked
            movedByHand = false
            // Only now: until here the map still moved with the earlier route
            if (isNew) {
                view = null
                saveView()
            }
            route = result
            ride = null
            isOnWayBack = false
            restoreDetour(result)
            location?.let(::locate)
        } finally {
            computing = false
        }
        loadAhead()
        return true
    }

    /** Looks less far ahead if the memory is too small: a part of the places is better than none. */
    private suspend fun firstSection(track: Track, fromM: Double): RoutePlaces {
        before = null
        failedAtM = null
        while (true) {
            try {
                return measure(track, fromM)
            } catch (e: OutOfMemoryError) {
                val less = LOOK_AHEADS_M.lastOrNull { it < lookAheadM } ?: throw e
                keep(corridorM, less)
                error = R.string.error_look_ahead
            }
        }
    }

    private suspend fun measure(track: Track, fromM: Double): RoutePlaces {
        val dirs = regions.map { it.dir }
        val section = Section.ahead(track, fromM, lookAheadM.toDouble(), corridorM.toDouble())
        return roads.withLock { withContext(Dispatchers.Default) { RoutePlaces.compute(dirs, track, section) } }
    }

    private fun isLoaded(): Boolean {
        val r = route ?: return true
        return (r.reachM(positionM, corridorM.toDouble()) ?: return false) >= lookAheadM
    }

    /** Loads the roads further on, in time before the list gets shorter. Only the places change, nothing else on the screen. */
    private fun loadAhead() {
        // Around the rider the route waits: one road network less in the memory
        if (around || computing || loading?.isActive == true || isLoaded()) return
        failedAtM?.let { if (abs(positionM - it) < RETRY_M) return }
        loading = viewModelScope.launch {
            while (!around && !isLoaded()) {
                val r = route ?: return@launch
                val maps = regions
                val atM = positionM
                val result = try {
                    measure(r.track, atM)
                } catch (_: OutOfMemoryError) {
                    null
                } catch (_: IOException) {
                    null
                }
                // Meanwhile another route was opened, or a map deleted
                if (route !== r || regions != maps) continue
                if (result != null) {
                    route = result
                    failedAtM = null
                    continue
                }
                val old = before
                before = null
                if (old == null) {
                    // No message while riding: the known places stay
                    failedAtM = atM
                    return@launch
                }
                keep(old.first, old.second)
                error = R.string.error_look_ahead
            }
            before = null
        }
    }

    /** GPS is on only while the app is visible. Time without it says nothing about tunnels. */
    fun setVisible(value: Boolean) {
        ticking?.cancel()
        tunnelRide.reset()
        if (value) updates.check()
        if (value) ticking = viewModelScope.launch {
            while (true) {
                delay(1000)
                updates.poll()
                drawGuess()
                val age = SystemClock.elapsedRealtime() - (location?.elapsedRealtimeNanos ?: 0) / 1_000_000
                if (age > SPEED_VALID_MS) {
                    speedKmh = null
                    limitKmh = null
                }
            }
        }
    }

    private fun showSpeed(new: Location) {
        if (!new.hasSpeed()) {
            speedKmh = null
            limitKmh = null
            return
        }
        speedKmh = if (new.speed < STANDING_MS) 0 else Math.round(new.speed * 3.6f)
        val at = LatLon(new.latitude, new.longitude)
        val known = limits?.takeIf { it.first === regions }?.second
        // While standing the limit stays: the direction is not known
        if (new.speed >= SLOW_MS || known == null) {
            limitKmh = if (known != null && new.hasBearing() && new.accuracy <= 30) known.at(at, new.bearing.toDouble(), limitKmh) else null
        }
        if (known?.covers(at) != true) readLimits(at)
    }

    /** Only the roads near the rider, beside everything else. */
    private fun readLimits(at: LatLon) {
        val maps = regions
        if (readingLimits?.isActive == true || maps.none { File(it.dir, Region.SPEEDS).isFile }) return
        readingLimits = viewModelScope.launch {
            val new = withContext(Dispatchers.Default) {
                // Without them nothing is shown, and the next try is some kilometres further on
                val none = SpeedLimits(emptyList(), at)
                try {
                    SpeedLimits.load(maps.map { it.dir }, at)
                } catch (_: IOException) {
                    none
                } catch (_: OutOfMemoryError) {
                    none
                }
            }
            if (regions === maps) limits = maps to new
        }
    }

    /** The line the rider is on, the detour first. */
    private fun line(): RouteProgress? = ride?.line ?: progress?.takeIf { it.onRoute }

    private fun tunnelsOf(track: Track) = tunnels?.takeIf { it.track === track }?.list.orEmpty()

    /** Moves the own position on the map. Nothing else may use it: distances count only from measured positions. */
    private fun draw() {
        val here = location ?: return
        val at = LatLon(here.latitude, here.longitude)
        val timeMs = here.elapsedRealtimeNanos / 1_000_000
        val speed = if (here.hasSpeed()) here.speed.toDouble() else null
        val on = line()
        val drawn = on?.onLine(at, bearing(here))
        shown = if (on == null || drawn == null) Shown(Sighting(at, heading?.toDouble(), speed, timeMs), false) else {
            val tunnel = tunnelRide.near(on.track, tunnelsOf(on.track))
            val sighting = if (tunnel == null) Sighting(drawn, heading?.toDouble(), speed, timeMs, on.track, on.positionM)
            else Sighting(drawn, heading?.toDouble(), speed, timeMs, on.track, on.positionM, TUNNEL_GO_ON_MS, tunnel.toM)
            Shown(sighting, false)
        }
    }

    /** Without GPS in a tunnel. Otherwise the arrow stays where it is. */
    private fun drawGuess() {
        val on = line() ?: return
        val now = SystemClock.elapsedRealtime()
        val guess = tunnelRide.guess(on.track, tunnelsOf(on.track), now) ?: return
        val at = on.track.at(guess.routeM)
        val end = tunnelRide.near(on.track, tunnelsOf(on.track))?.toM ?: guess.routeM
        if (shown?.isGuessed == true && shown?.sighting?.at == at) return
        shown = Shown(Sighting(at, on.track.direction(guess.routeM), guess.speedMs, now, on.track, guess.routeM, endM = end), true)
    }

    /** Looks for the tunnels ahead in the map files, beside everything else. */
    private fun findTunnels() {
        val on = line() ?: return
        val end = minOf(on.track.lengthM, on.positionM + TUNNELS_M / 2)
        if (digging?.isActive == true || tunnels?.let { it.track === on.track && it.fromM <= on.positionM && it.toM >= end } == true) return
        // Some metres back: the position can jump, or be in a tunnel already
        val fromM = maxOf(0.0, on.positionM - 2_000)
        val toM = minOf(on.track.lengthM, on.positionM + TUNNELS_M)
        val maps = regions
        digging = viewModelScope.launch {
            val list = withContext(Dispatchers.Default) {
                try {
                    MapTiles(maps.map { it.map }).use { Tunnels(it::tile).along(on.track, fromM, toM) }
                } catch (_: IOException) {
                    emptyList() // Without them the arrow waits, as without a map
                }
            }
            if (regions == maps) tunnels = KnownTunnels(on.track, fromM, toM, list)
        }
    }

    private fun bearing(of: Location) = if (of.hasBearing() && of.hasSpeed() && of.speed > 3) of.bearing.toDouble() else null

    fun locate(new: Location) {
        val on = line()
        val timeMs = new.elapsedRealtimeNanos / 1_000_000
        if (on != null && tunnelRide.isTooVague(on.track, tunnelsOf(on.track), new.accuracy.toDouble(), timeMs)) {
            drawGuess()
            return
        }
        measure(new)
        showSpeed(new)
        val now = line()
        if (now == null) tunnelRide.reset() else tunnelRide.measured(now.track, now.positionM, if (new.hasSpeed()) new.speed.toDouble() else null, timeMs)
        findTunnels()
        draw()
    }

    private fun measure(new: Location) {
        turn(new)
        followAgain(new)
        location = new
        lookAround()
        val p = progress
        val bearing = bearing(new)
        if (p == null) {
            ride?.let {
                it.update(LatLon(new.latitude, new.longitude), new.elapsedRealtimeNanos / 1_000_000, bearing, 0.0, false)
                if (it.isDone) endDetour() else showDetour(it)
            }
            return
        }
        p.update(new.latitude, new.longitude, new.elapsedRealtimeNanos / 1_000_000, bearing)
        onRoute = p.onRoute
        if (p.onRoute) {
            if (!wasOnRoute) startFollowing()
            wasOnRoute = true
            positionM = Math.floor(p.positionM / 100) * 100
        }
        ride?.let {
            it.update(LatLon(new.latitude, new.longitude), new.elapsedRealtimeNanos / 1_000_000, bearing, p.positionM, p.onRoute)
            // Started again in the middle of a detour, such as in the morning at the hotel
            if (!wasOnRoute && it.isOnWay) {
                wasOnRoute = true
                positionM = Math.floor(it.detour.leaveM / 100) * 100
                startFollowing()
            }
            if (it.isDone) endDetour() else showDetour(it)
        }
        loadAhead()
    }

    private fun turn(new: Location) {
        direction.update(
            LatLon(new.latitude, new.longitude), new.accuracy.toDouble(), if (new.hasSpeed()) new.speed.toDouble() else null,
            if (new.hasBearing()) new.bearing.toDouble() else null, if (new.hasBearingAccuracy()) new.bearingAccuracyDegrees.toDouble() else null,
        )
        heading = direction.degrees?.toFloat()
    }

    private fun name(uri: Uri): String? = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null }?.replace(Regex("\\.gpx$", RegexOption.IGNORE_CASE), "")?.ifBlank { null }

    /**
     * One job at a time. While one runs, others are ignored, but not an [isUrgent] one: opening a file must never do nothing. It
     * stops the measuring of the earlier route and waits for everything else, such as copying a map.
     */
    private fun launchWork(isUrgent: Boolean = false, block: suspend () -> Unit) {
        val old = work?.takeIf { it.isActive }
        if (old != null && !isUrgent) return
        if (computing || searching) old?.cancel()
        work = viewModelScope.launch {
            old?.join()
            attempt(block)
            // Without a tour there is only one thing to show
            if (route == null && !around && regions.isNotEmpty()) chooseAround(true)
        }
    }

    /** Turns failures into a message. */
    private suspend fun attempt(block: suspend () -> Unit) {
        error = null
        try {
            block()
        } catch (e: GpxException) {
            error = when (e.reason) {
                GpxException.Reason.UNREADABLE -> R.string.error_gpx
                GpxException.Reason.EMPTY -> R.string.error_gpx_empty
                GpxException.Reason.ROUTE_WITHOUT_SHAPE -> R.string.error_gpx_shape
            }
        } catch (_: NotARegionException) {
            error = R.string.error_region
        } catch (_: NotTheSameRegionException) {
            error = R.string.error_region
        } catch (_: DamagedException) {
            error = R.string.error_download
        } catch (_: IOException) {
            error = R.string.error_storage
        } catch (_: SecurityException) {
            error = R.string.error_storage
        } catch (_: OutOfMemoryError) {
            error = R.string.error_memory
        }
    }
}
