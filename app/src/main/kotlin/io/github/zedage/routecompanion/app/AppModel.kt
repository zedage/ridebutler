package io.github.zedage.routecompanion.app

import android.app.Application
import android.content.Context
import android.location.Location
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.zedage.routecompanion.core.Category
import io.github.zedage.routecompanion.core.Gpx
import io.github.zedage.routecompanion.core.GpxException
import io.github.zedage.routecompanion.core.Detour
import io.github.zedage.routecompanion.core.DetourRide
import io.github.zedage.routecompanion.core.Exit
import io.github.zedage.routecompanion.core.Heading
import io.github.zedage.routecompanion.core.LatLon
import io.github.zedage.routecompanion.core.Nearby
import io.github.zedage.routecompanion.core.Place
import io.github.zedage.routecompanion.core.distanceM
import io.github.zedage.routecompanion.core.RoutePlaces
import io.github.zedage.routecompanion.core.RouteProgress
import io.github.zedage.routecompanion.core.Section
import io.github.zedage.routecompanion.core.Surroundings
import io.github.zedage.routecompanion.core.Track
import io.github.zedage.routecompanion.core.UpcomingPlace
import io.github.zedage.routecompanion.core.upcoming
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

/** A part of the map: its centre and zoom. */
class MapSection(val lat: Double, val lon: Double, val zoom: Double)

class AppModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val store = RegionStore(app.filesDir)
    private val gpxFile = File(app.filesDir, "route.gpx")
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
    var computing by mutableStateOf(false)
        private set
    var trackChoice by mutableStateOf<List<Track>?>(null)
        private set
    var route by mutableStateOf<RoutePlaces?>(null)
        private set

    @get:StringRes
    var error by mutableStateOf<Int?>(null)

    var category by mutableStateOf(Category.entries[prefs.getInt("category", 0).coerceIn(Category.entries.indices)])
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
    val zoom: Double get() = (if (view3d) zoom3d else zoomFlat).toDouble()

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

    /** How far ahead the list is complete: the chosen distance, less while the next section is missing. Null if nothing is known. */
    val shownM: Double? by derivedStateOf { route?.reachM(positionM, corridorM.toDouble())?.coerceAtMost(lookAheadM.toDouble()) }

    /** The list goes to the end of the route. */
    val isToTheEnd: Boolean by derivedStateOf { (shownM ?: 0.0) >= (route?.track?.lengthM ?: 0.0) - positionM }

    /** There was not enough memory for the roads from here on. */
    val isStuck: Boolean by derivedStateOf { shownM == null && failedAtM != null }

    val list: List<UpcomingPlace> by derivedStateOf { upcoming(category) }

    private fun upcoming(category: Category): List<UpcomingPlace> {
        if (around) return nearby?.list(category).orEmpty()
        val r = route ?: return emptyList()
        return upcoming(r.places, category, positionM, corridorM.toDouble(), shownM ?: return emptyList())
    }

    /** The next place of each category, for the small symbols on the map. */
    val next: Map<Category, UpcomingPlace?> by derivedStateOf {
        Category.entries.associateWith { upcoming(it).firstOrNull() }
    }

    init {
        if (regions.isNotEmpty() && gpxFile.exists()) {
            launchWork { computeSaved() }
        }
    }

    /** Opens the list of a category, or closes it if it is already open. */
    fun toggleList(value: Category) {
        listOpen = !listOpen || selected != null || value != category
        category = value
        selected = null
        prefs.edit { putInt("category", value.ordinal) }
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
        lookAround()
    }

    private fun keep(corridor: Int, ahead: Int) {
        corridorM = corridor
        lookAheadM = ahead
        prefs.edit { putInt("corridor", corridor).putInt("ahead", ahead) }
    }

    fun chooseAround(value: Boolean) {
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

    fun keepZoom(value: Double) {
        if (view3d) zoom3d = value.toFloat() else zoomFlat = value.toFloat()
        prefs.edit { putFloat("zoom3d", zoom3d).putFloat("zoomFlat", zoomFlat) }
    }

    fun saveView() = prefs.edit { putString("view", view?.run { "$lat $lon $zoom" }) }

    /** Back to the own position, away from a chosen place. */
    fun followPosition() {
        selected = null
        startFollowing()
    }

    private fun startFollowing() {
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

    /** The way to a place and back to the route. Again for the same place: a new way from here. */
    fun routeTo(place: Place) = launchWork {
        if (around) {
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
        val roadM = nearby?.list(place.category)?.find { it.place == place }?.aheadM ?: corridorM.toDouble()
        val detour = here?.let { plan(route?.track, place, routeM, roadM, it) }
        if (detour == null) error = R.string.error_no_way else show(detour, routeM)
    }

    private fun show(detour: Detour, routeM: Double) {
        isDetourNew = true
        selected = null
        listOpen = false
        start(DetourRide(detour, routeM = routeM))
        location?.let(::locate)
    }

    private suspend fun plan(track: Track?, place: Place, leaveM: Double, detourM: Double, rider: LatLon?): Detour? {
        searching = true
        try {
            val dirs = regions.map { it.dir }
            return roads.withLock {
                withContext(Dispatchers.Default) {
                    Detour.plan(dirs, track, place, leaveM, detourM, rider)
                        ?: rider?.takeIf { !around }?.let { Detour.plan(dirs, track, place, leaveM, detourM) }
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

    fun importRegion(uri: Uri) = launchWork {
        importing = 0f
        try {
            withContext(Dispatchers.IO) {
                val size = size(uri)
                val input = app.contentResolver.openInputStream(uri) ?: throw IOException()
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
            regions = withContext(Dispatchers.IO) { store.load() }
        } finally {
            importing = null
        }
        forgetAround()
        if (gpxFile.exists()) computeSaved()
    }

    fun deleteRegion(region: Region) = launchWork {
        withContext(Dispatchers.IO) { store.delete(region) }
        regions -= region
        // The map still shows the deleted files
        route = null
        forgetAround()
        if (gpxFile.exists()) computeSaved()
    }

    fun openGpx(uri: Uri) = launchWork {
        val tracks = withContext(Dispatchers.IO) {
            val part = File(app.filesDir, "route.part")
            try {
                (app.contentResolver.openInputStream(uri) ?: throw IOException()).use { input ->
                    part.outputStream().use { input.copyTo(it) }
                }
                // Replaces the last route only if the new one can be read
                part.inputStream().use(Gpx::read).also { part.renameTo(gpxFile) }
            } finally {
                part.delete()
            }
        }
        if (tracks.size == 1) start(tracks, 0) else trackChoice = tracks
    }

    fun chooseTrack(index: Int) {
        val tracks = trackChoice ?: return
        trackChoice = null
        launchWork { start(tracks, index) }
    }

    private suspend fun start(tracks: List<Track>, index: Int) {
        prefs.edit { putInt("track", index) }
        endDetour()
        view = null
        around = false
        forgetAround()
        compute(tracks[index])
    }

    /** The last route again, with the regions there are now. */
    private suspend fun computeSaved() {
        val tracks = withContext(Dispatchers.IO) { gpxFile.inputStream().use(Gpx::read) }
        compute(tracks[prefs.getInt("track", 0).coerceIn(tracks.indices)])
    }

    private suspend fun compute(track: Track) {
        if (regions.isEmpty()) return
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
                return
            }
            progress = new
            positionM = 0.0
            onRoute = false
            wasOnRoute = false
            follow = locked
            movedByHand = false
            route = result
            ride = null
            isOnWayBack = false
            restoreDetour(result)
            location?.let(::locate)
        } finally {
            computing = false
        }
        loadAhead()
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

    fun locate(new: Location) {
        turn(new)
        followAgain(new)
        location = new
        lookAround()
        val p = progress
        val bearing = if (new.hasBearing() && new.hasSpeed() && new.speed > 3) new.bearing.toDouble() else null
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

    private fun size(uri: Uri): Long = app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
        ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else -1 } ?: -1

    /** One job at a time. Turns failures into a message. */
    private fun launchWork(block: suspend () -> Unit) {
        if (work?.isActive == true) return
        error = null
        work = viewModelScope.launch {
            try {
                block()
            } catch (e: GpxException) {
                error = when (e.reason) {
                    GpxException.Reason.UNREADABLE -> R.string.error_gpx
                    GpxException.Reason.EMPTY -> R.string.error_gpx_empty
                    GpxException.Reason.ROUTE_WITHOUT_SHAPE -> R.string.error_gpx_shape
                }
            } catch (_: NotTheSameRegionException) {
                error = R.string.error_update
            } catch (_: NotARegionException) {
                error = R.string.error_region
            } catch (_: IOException) {
                error = R.string.error_storage
            } catch (_: SecurityException) {
                error = R.string.error_storage
            } catch (_: OutOfMemoryError) {
                error = R.string.error_memory
            }
        }
    }
}
