package io.github.zedage.ridebutler.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.zedage.ridebutler.core.Category
import io.github.zedage.ridebutler.core.Nearby
import io.github.zedage.ridebutler.core.Offer
import io.github.zedage.ridebutler.core.OpeningHours
import io.github.zedage.ridebutler.core.Place
import io.github.zedage.ridebutler.core.Region
import io.github.zedage.ridebutler.core.UpcomingPlace
import java.text.Collator
import java.text.NumberFormat
import java.time.LocalDateTime
import kotlinx.coroutines.delay

/** Below 10 km with one decimal, above without: more is noise at a glance. */
fun formatDistance(resources: Resources, metres: Double): String {
    val format = NumberFormat.getInstance(resources.configuration.locales[0])
    if (metres < 950) {
        return resources.getString(R.string.metres, format.format(Math.round(metres / 50) * 50))
    }
    format.maximumFractionDigits = if (metres < 9_950) 1 else 0
    return resources.getString(R.string.kilometres, format.format(metres / 1000))
}

@Composable
private fun distance(metres: Double) = formatDistance(LocalResources.current, metres)

@Composable
fun AppScreen(model: AppModel, dark: Boolean, onLock: () -> Unit) {
    val pickGpx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::openGpx) }
    // Phones know no type for GPX, so every file can be chosen
    val openGpx = { pickGpx.launch(arrayOf("*/*")) }

    var routes by remember { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize()) {
        if (model.regions.isEmpty() || model.route == null && !model.around) {
            Welcome(model)
        } else {
            Main(model, dark, openGpx, { routes = true }, onLock)
        }
    }
    // After closing the last one there is nothing to choose
    LaunchedEffect(model.routes.isEmpty()) { if (model.routes.isEmpty()) routes = false }
    if (routes) Routes(model, { routes = false }) { routes = false; openGpx() }
    model.trackChoice?.tracks?.let { tracks ->
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text(stringResource(R.string.choose_track)) },
            text = {
                LazyColumn {
                    items(tracks.size) { i ->
                        Text(
                            (tracks[i].name ?: stringResource(R.string.track_unnamed, i + 1)) + " · " + distance(tracks[i].lengthM),
                            Modifier.fillMaxWidth().clickable { model.chooseTrack(i) }.padding(vertical = 18.dp), fontSize = 18.sp,
                        )
                    }
                }
            },
        )
    }
    model.error?.let { message ->
        AlertDialog(
            onDismissRequest = { model.error = null },
            confirmButton = { TextButton({ model.error = null }) { Text(stringResource(R.string.close)) } },
            text = { Text(stringResource(message), fontSize = 18.sp) },
        )
    }
    Questions(model)
    if (model.locked) TouchGuard()
}

/** What the app asks by itself after looking for updates. Never while riding. */
@Composable
private fun Questions(model: AppModel) {
    if (model.locked || (model.speedKmh ?: 0) > 5) return
    val context = LocalContext.current
    val updates = model.updates
    val places = updates.placesQuestion
    if (places != null) {
        Question(
            stringResource(R.string.places_question, Formatter.formatShortFileSize(context, places.sumOf { it.bytes })),
            R.string.download, { updates.answerPlaces(true) }, { updates.answerPlaces(false) },
        )
    } else if (updates.isVersionNews) {
        Question(
            stringResource(R.string.version_question, updates.newVersion.orEmpty()),
            R.string.show, { updates.toldVersion(); openNewVersion(context) }, updates::toldVersion,
        )
    }
}

@Composable
private fun Question(text: String, yes: Int, onYes: () -> Unit, onNo: () -> Unit) = AlertDialog(
    onDismissRequest = onNo,
    confirmButton = { TextButton(onYes) { Text(stringResource(yes), fontSize = 18.sp) } },
    dismissButton = { TextButton(onNo) { Text(stringResource(R.string.not_now), fontSize = 18.sp) } },
    text = { Text(text, fontSize = 18.sp) },
)

private fun openNewVersion(context: Context) {
    start(context, Intent(Intent.ACTION_VIEW, Downloads.NEWEST_APP.toUri()))
}

/** Before anything can be shown: without a map the countries to choose from, otherwise what the app is doing. */
@Composable
private fun Welcome(model: AppModel) {
    val title = @Composable {
        // The name below says the same
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)).background(colorResource(R.color.launcher)))
        Text(stringResource(R.string.app_name), Modifier.padding(top = 12.dp), fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.welcome), Modifier.padding(top = 8.dp, bottom = 32.dp), fontSize = 18.sp, textAlign = TextAlign.Center)
        model.importing?.let {
            Text(stringResource(R.string.importing, NumberFormat.getPercentInstance().format(it)), fontSize = 18.sp)
            LinearProgressIndicator({ it }, Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp))
        }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding(), Alignment.Center) {
        if (model.regions.isEmpty()) {
            MapList(model, Modifier.widthIn(max = 560.dp).fillMaxHeight(), PaddingValues(horizontal = 24.dp, vertical = 32.dp)) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    title()
                    Text(stringResource(R.string.need_region), Modifier.padding(bottom = 16.dp), fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                }
            }
        } else Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            title()
            if (model.computing) {
                Text(stringResource(R.string.computing), fontSize = 18.sp, textAlign = TextAlign.Center)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp))
            }
        }
    }
}

@Composable
private fun Main(
    model: AppModel, dark: Boolean, openGpx: () -> Unit, openRoutes: () -> Unit, onLock: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        // The map stays the same one when the phone is turned
        val map = remember {
            movableContentOf { isDark: Boolean, isWide: Boolean, modifier: Modifier ->
                MapArea(model, isDark, isWide, openGpx, openRoutes, onLock, modifier)
            }
        }
        val selected = model.selected
        BackHandler(selected != null || model.listOpen || model.pin != null) {
            if (model.selected != null) model.selected = null else if (model.pin != null) model.removePin() else model.listOpen = false
        }
        if (wide) {
            Row {
                map(dark, true, Modifier.weight(1f).fillMaxHeight())
                val side = Modifier.width(380.dp).fillMaxHeight().edges(WindowInsetsSides.Vertical + WindowInsetsSides.End)
                if (selected != null) PlaceDetails(model, selected, side) else if (model.listOpen) PlaceList(model, side)
            }
        } else {
            val half = this.maxHeight / 2
            Column {
                map(dark, false, Modifier.weight(1f).fillMaxWidth())
                val below = Modifier.fillMaxWidth().edges(WindowInsetsSides.Bottom)
                if (selected != null) PlaceDetails(model, selected, Modifier.heightIn(max = half).then(below))
                else if (model.listOpen) PlaceList(model, Modifier.height(half).then(below))
            }
        }
    }
}

/** Like windowInsetsPadding, which keeps the edges of the other direction when the phone is turned. */
@Composable
private fun Modifier.edges(sides: WindowInsetsSides): Modifier {
    val insets = WindowInsets.safeDrawing.only(sides)
    val direction = LocalLayoutDirection.current
    return with(LocalDensity.current) {
        absolutePadding(
            insets.getLeft(this, direction).toDp(), insets.getTop(this).toDp(), insets.getRight(this, direction).toDp(), insets.getBottom(this).toDp(),
        )
    }
}

@Composable
private fun MapArea(
    model: AppModel, dark: Boolean, wide: Boolean, openGpx: () -> Unit, openRoutes: () -> Unit, onLock: () -> Unit,
    modifier: Modifier,
) {
    val zoomer = remember { Zoomer(model) }
    var menu by remember { mutableStateOf(false) }
    var corridor by remember { mutableStateOf(false) }
    var ahead by remember { mutableStateOf(false) }
    var colors by remember { mutableStateOf(false) }
    var maps by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    Box(modifier) {
        // The edges of the phone, except where the list or the details follow
        val panel = model.listOpen || model.selected != null
        // Upright the arrow stays above the symbols, in landscape nothing is in its way
        val clear = with(LocalDensity.current) {
            (if (wide) 56.dp else 140.dp).roundToPx() + if (panel && !wide) 0 else WindowInsets.safeDrawing.getBottom(this)
        }
        RouteMap(model, dark, zoomer, clear, Modifier.fillMaxSize())
        var sides = WindowInsetsSides.Top + WindowInsetsSides.Start
        if (!panel || wide) sides += WindowInsetsSides.Bottom
        if (!panel || !wide) sides += WindowInsetsSides.End
        Box(Modifier.fillMaxSize().edges(sides).padding(12.dp)) {
            if (!model.locked) {
                Box {
                    RoundButton(R.drawable.ic_menu, R.string.menu) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        MenuItem(R.string.open_gpx) { menu = false; openGpx() }
                        model.routes.find { it.id == model.activeRoute }?.let { active ->
                            MenuItem(R.string.close_gpx) {
                                menu = false
                                if (model.routes.size > 1) openRoutes()
                                model.closeRoute(active)
                            }
                        }
                        if (model.routes.isNotEmpty()) MenuItem(R.string.my_routes) { menu = false; openRoutes() }
                        MenuItem(R.string.maps) { menu = false; maps = true }
                        MenuItem(R.string.longest_detour) { menu = false; corridor = true }
                        if (model.route != null) MenuItem(R.string.look_ahead) { menu = false; ahead = true }
                        DropdownMenuItem(
                            { Text(stringResource(R.string.auto_zoom), fontSize = 18.sp) },
                            { model.switchAutoZoom(!model.isAutoZoom); zoomer.settle() },
                            Modifier.height(60.dp).semantics { toggleableState = ToggleableState(model.isAutoZoom) },
                            trailingIcon = { Switch(model.isAutoZoom, onCheckedChange = null) },
                        )
                        MenuItem(R.string.colors) { menu = false; colors = true }
                        model.updates.newVersion?.let { new ->
                            val context = LocalContext.current
                            MenuItem(stringResource(R.string.new_version, new)) { menu = false; openNewVersion(context) }
                        }
                        MenuItem(R.string.about) { menu = false; about = true }
                    }
                }
            }
            val list = @Composable {
                if (!model.locked && !panel && model.categories.isNotEmpty()) RoundButton(R.drawable.ic_list, R.string.list) { model.listOpen = true }
            }
            val zoom = @Composable {
                if (!model.locked) {
                    RoundButton(R.drawable.ic_zoom_in, R.string.zoom_in) { zoomer.by(1) }
                    RoundButton(R.drawable.ic_zoom_out, R.string.zoom_out) { zoomer.by(-1) }
                }
            }
            val buttons = @Composable {
                if (!model.locked) {
                    val follows = model.follow && model.selected == null
                    if (follows && model.location != null) View3dButton(model.view3d, model::toggleView3d)
                    RoundButton(R.drawable.ic_position, R.string.my_position, follows, model::followPosition)
                    RoundButton(R.drawable.ic_lock, R.string.lock) {
                        // While riding the map has to follow, nobody can move it
                        model.followPosition()
                        onLock()
                    }
                }
            }
            val categories = @Composable { width: Dp ->
                for (c in Category.entries) CategoryButton(c, c in model.categories, model.next[c], width, model.pin != null) { model.toggle(c) }
            }
            if (wide) {
                Column(Modifier.align(Alignment.CenterEnd), Arrangement.spacedBy(12.dp)) { categories(72.dp) }
                Column(Modifier.align(Alignment.BottomStart), Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { buttons() }
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            list()
                            zoom()
                        }
                    }
                    Attribution()
                }
            } else {
                Column(Modifier.align(Alignment.BottomEnd), Arrangement.spacedBy(12.dp)) {
                    zoom()
                    buttons()
                }
                Column(Modifier.align(Alignment.BottomStart), Arrangement.spacedBy(8.dp)) {
                    list()
                    // Beside the round buttons, also on a small phone
                    BoxWithConstraints(Modifier.padding(end = 68.dp)) {
                        val width = ((maxWidth - 18.dp) / 4).coerceAtMost(72.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { categories(width) }
                    }
                    Attribution()
                }
            }
            // Upright with an open panel the buttons need all of the right side
            val speedAt = when {
                wide -> Modifier.align(Alignment.TopEnd).padding(end = 84.dp) // beside the categories
                panel -> Modifier.align(Alignment.TopStart).padding(top = 72.dp)
                else -> Modifier.align(Alignment.TopEnd)
            }
            var speedWidth by remember { mutableIntStateOf(0) }
            model.speedKmh?.let { Speed(it, model.limitKmh, wide, speedAt.onSizeChanged { size -> speedWidth = size.width }) }
            // In landscape the speed is on the same height as the notices, which must never cover it
            val besideSpeed = if (wide && model.speedKmh != null) 92.dp + with(LocalDensity.current) { speedWidth.toDp() } else 64.dp
            val gaps = model.route?.unknownM ?: 0.0
            Column(Modifier.align(Alignment.TopCenter).padding(start = 64.dp, end = besideSpeed), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                if (model.locked) Banner(stringResource(R.string.locked))
                if (model.follow && model.location == null) Banner(stringResource(R.string.no_position))
                if (model.shown?.isGuessed == true) Banner(stringResource(R.string.tunnel))
                val isMeasuring = if (model.around) model.location != null && model.nearby == null && model.aroundFailed == null else model.shownM == null
                if (model.around && model.route != null && model.ride == null && model.pin == null) Banner(stringResource(R.string.around_hint))
                if (model.computing || isMeasuring) {
                    Banner(stringResource(if (!model.around && model.isStuck) R.string.stuck else if (model.computing || !model.around) R.string.computing else R.string.around_measuring))
                }
                // Otherwise the map would only be empty
                if (model.route == null && model.pin == null && model.nearby?.state == Nearby.State.NO_MAP) Banner(stringResource(R.string.around_no_map))
                model.importing?.let { Banner(stringResource(R.string.importing, NumberFormat.getPercentInstance().format(it))) }
                model.ride?.let { DetourBanner(model, it.detour.place) }
                if (model.pin != null) PinBanner(model)
                if (!model.around && model.ride == null && model.wasOnRoute && !model.onRoute) Banner(stringResource(R.string.off_route))
                if (!model.around && model.ride == null && !model.wasOnRoute && gaps > 0) Banner(stringResource(R.string.gaps, distance(gaps)))
            }
        }
    }
    if (corridor) {
        ChoiceDialog(R.string.longest_detour, CORRIDORS_M, model.corridorM, { distance(it.toDouble()) }, model::chooseCorridor) { corridor = false }
    }
    if (ahead) {
        val label = @Composable { m: Int -> if (m == WHOLE_TOUR) stringResource(R.string.whole_tour) else distance(m.toDouble()) }
        ChoiceDialog(R.string.look_ahead, LOOK_AHEADS_M, model.lookAheadM, label, model::chooseLookAhead) { ahead = false }
    }
    if (colors) {
        ChoiceDialog(R.string.colors, ColorMode.entries, model.colorMode, { stringResource(it.label) }, model::chooseColors) { colors = false }
    }
    if (maps) MapFiles(model) { maps = false }
    if (about) {
        val context = LocalContext.current
        val resources = LocalResources.current
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
        AlertDialog(
            onDismissRequest = { about = false },
            confirmButton = { TextButton({ about = false }) { Text(stringResource(R.string.close)) } },
            dismissButton = { TextButton({ start(context, Intent(Intent.ACTION_VIEW, Downloads.PRIVACY.toUri())) }) { Text(stringResource(R.string.privacy)) } },
            title = { Text(stringResource(R.string.about_title, version)) },
            text = { Text(stringResource(R.string.about_text, model.regions.joinToString { "${mapName(resources, it.name)} (${it.date})" })) },
        )
    }
}

/** One of several values, applied at once. */
@Composable
private fun <T> ChoiceDialog(title: Int, values: List<T>, chosen: T, label: @Composable (T) -> String, onChoose: (T) -> Unit, onClose: () -> Unit) =
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (value in values) {
                    Row(
                        Modifier.fillMaxWidth().height(60.dp).selectable(value == chosen, role = Role.RadioButton) { onChoose(value) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(value == chosen, onClick = null)
                        Text(label(value), Modifier.padding(start = 16.dp), fontSize = 20.sp)
                    }
                }
            }
        },
    )

/** The open GPX files. A tap makes one the active one. */
@Composable
private fun Routes(model: AppModel, onClose: () -> Unit, onAdd: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(R.string.my_routes)) },
    confirmButton = { TextButton(onAdd) { Text(stringResource(R.string.open_gpx), fontSize = 18.sp) } },
    dismissButton = { TextButton(onClose) { Text(stringResource(R.string.close), fontSize = 18.sp) } },
    text = {
        LazyColumn {
            items(model.routes, { it.id }) { r ->
                val isActive = r.id == model.activeRoute
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp).selectable(isActive, role = Role.RadioButton) { onClose(); model.chooseRoute(r) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(isActive, onClick = null)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(r.name ?: stringResource(R.string.unnamed), fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(distance(r.track.lengthM), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ model.closeRoute(r) }, Modifier.size(60.dp)) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close_gpx), Modifier.size(28.dp))
                    }
                }
            }
        }
    },
)

@Composable
private fun MapFiles(model: AppModel, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(R.string.maps)) },
    confirmButton = { TextButton(onClose) { Text(stringResource(R.string.close), fontSize = 18.sp) } },
    text = { MapList(model) },
)

/** The countries on this phone, and those that can be loaded. [first] scrolls with them. */
@Composable
private fun MapList(model: AppModel, modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(), first: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val updates = model.updates
    var delete by remember { mutableStateOf<Region?>(null) }
    var costly by remember { mutableStateOf<Offer?>(null) }
    LaunchedEffect(Unit) { if (updates.isOn) updates.look() }
    delete?.let { region ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text(stringResource(R.string.delete_question, mapName(resources, region.name))) },
            confirmButton = { TextButton({ delete = null; model.deleteRegion(region) }) { Text(stringResource(R.string.delete), fontSize = 18.sp) } },
            dismissButton = { TextButton({ delete = null }) { Text(stringResource(R.string.cancel), fontSize = 18.sp) } },
            text = { Text(stringResource(R.string.delete_hint), fontSize = 18.sp) },
        )
    }
    costly?.let { offer ->
        val size = Formatter.formatShortFileSize(context, offer.bytes)
        Question(stringResource(R.string.mobile_question, mapName(resources, offer.name), size), R.string.download, { costly = null; updates.load(offer, true) }) { costly = null }
    }
    val load = { offer: Offer -> if (updates.isMetered) costly = offer else updates.load(offer, false) }
    val here = model.regions.map { it.id }.toSet()
    val offers = updates.catalog?.maps?.values.orEmpty().filter { it.id !in here }
    LazyColumn(modifier, contentPadding = padding) {
        item { first() }
        items(model.regions.sortedWith(compareBy(Collator.getInstance()) { mapName(resources, it.name) }), { it.id }) { region ->
            val size = remember(region) { Formatter.formatShortFileSize(context, region.bytes) }
            val dates = if (region.placesDate == region.date) region.date else stringResource(R.string.map_and_places, region.date, region.placesDate)
            MapRow(mapName(resources, region.name), "$dates · $size", updates, region.id, updates.catalog?.newMap(region)?.let { { load(it) } }) {
                IconButton({ delete = region }, Modifier.size(60.dp)) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.delete), Modifier.size(28.dp)) }
            }
        }
        items(offers.sortedWith(compareBy(Collator.getInstance()) { mapName(resources, it.name) }), { it.id }) { offer ->
            MapRow(mapName(resources, offer.name), "${offer.date} · ${Formatter.formatShortFileSize(context, offer.bytes)}", updates, offer.id) {
                TextButton({ load(offer) }) { Text(stringResource(R.string.download), fontSize = 18.sp) }
            }
        }
        item {
            val problem = updates.problem
            if (updates.isLooking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp))
            else if (problem != null) Text(stringResource(problem), Modifier.padding(vertical = 8.dp), fontSize = 16.sp)
            else if (updates.catalog != null && offers.isEmpty()) Text(stringResource(R.string.all_maps), Modifier.padding(vertical = 8.dp), fontSize = 16.sp)
            if (!updates.isLooking && updates.catalog == null) TextButton(updates::look) { Text(stringResource(R.string.show_maps), fontSize = 18.sp) }
        }
        item {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).toggleable(updates.isOn, role = Role.Switch, onValueChange = updates::switch),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(stringResource(R.string.check_updates), fontSize = 18.sp)
                    Text(stringResource(R.string.check_updates_hint), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(updates.isOn, onCheckedChange = null)
            }
        }
    }
}

/** A country with its buttons, or how much of it is loaded. The update is below the name, beside it both would not fit. */
@Composable
private fun MapRow(name: String, details: String, updates: Updates, id: String, onUpdate: (() -> Unit)? = null, buttons: @Composable () -> Unit) {
    val progress = updates.progress(id)
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            if (progress == null) Text(details, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else {
                val percent = NumberFormat.getPercentInstance().format(progress)
                Text(if (updates.isInstalling(id)) stringResource(R.string.installing) else stringResource(R.string.loading, percent), fontSize = 15.sp)
                LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().padding(top = 4.dp, end = 12.dp))
            }
            if (progress == null && onUpdate != null) {
                TextButton(onUpdate, contentPadding = PaddingValues(end = 12.dp)) { Text(stringResource(R.string.update), fontSize = 18.sp) }
            }
        }
        if (progress == null) buttons()
        else if (!updates.isInstalling(id)) TextButton({ updates.forget(id) }) { Text(stringResource(R.string.cancel), fontSize = 18.sp) }
    }
}

@Composable
private fun MenuItem(text: Int, onClick: () -> Unit) = MenuItem(stringResource(text), onClick)

@Composable
private fun MenuItem(text: String, onClick: () -> Unit) =
    DropdownMenuItem({ Text(text, fontSize = 18.sp) }, onClick, Modifier.height(60.dp))

@Composable
private fun Banner(text: String) = Text(
    text, Modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
    color = MaterialTheme.colorScheme.onPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
)

/** How far it still is on the detour. */
@Composable
private fun DetourBanner(model: AppModel, place: Place) = Surface(shape = RoundedCornerShape(12.dp), color = DETOUR_COLOR, contentColor = Color.Black, shadowElevation = 4.dp) {
    Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f, fill = false).padding(vertical = 8.dp)) {
            Text(distance(model.detourLeftM), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            val name = place.name ?: stringResource(place.category.label)
            Text(if (model.isOnWayBack) stringResource(R.string.way_back) else name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (model.locked) Spacer(Modifier.width(14.dp)) else {
            IconButton(model::endDetour, Modifier.size(60.dp)) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.end_detour), Modifier.size(30.dp)) }
        }
    }
}

/** Says from where the list counts now, and brings it back to the rider. */
@Composable
private fun PinBanner(model: AppModel) = Surface(shape = RoundedCornerShape(12.dp), color = PIN_COLOR, contentColor = Color.White, shadowElevation = 4.dp) {
    Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.pin_hint), Modifier.weight(1f, fill = false).padding(vertical = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.Medium)
        IconButton(model::removePin, Modifier.size(60.dp)) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.remove_pin), Modifier.size(30.dp)) }
    }
}

/** The speed measured by GPS, and the limit as a small sign if it is known. Only the colour tells that it is too fast. */
@Composable
private fun Speed(kmh: Int, limit: Int?, wide: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val isTooFast = limit != null && kmh > limit + SPEED_TOLERANCE_KMH
    val sign = @Composable {
        if (limit != null) {
            val description = stringResource(R.string.speed_limit, limit)
            Box(
                Modifier.size(40.dp).background(Color.White, CircleShape).border(5.dp, Color(0xFFC62828), CircleShape).clearAndSetSemantics { contentDescription = description },
                Alignment.Center,
            ) { Text(number(limit), fontSize = if (limit < 100) 17.sp else 14.sp, fontWeight = FontWeight.Bold, color = Color.Black, maxLines = 1) }
        }
    }
    val speed = @Composable {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(number(kmh), fontSize = 24.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = if (isTooFast) colors.error else colors.onSurface, maxLines = 1)
            Text(stringResource(R.string.kmh), fontSize = 12.sp, lineHeight = 14.sp, color = colors.onSurfaceVariant, maxLines = 1)
        }
    }
    Surface(modifier, RoundedCornerShape(14.dp), colors.surface.copy(alpha = 0.85f), colors.onSurface) {
        if (wide) Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { speed(); sign() }
        else Column(Modifier.width(60.dp).padding(vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { sign(); speed() }
    }
}

private fun number(value: Int) = NumberFormat.getIntegerInstance().format(value)

/** GPS is not that exact, and the colour must not flicker at the limit. */
private const val SPEED_TOLERANCE_KMH = 2

/** Smaller only where a language or a large font of the phone would not fit. */
private val SHRINK = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 17.sp, stepSize = 0.5.sp)

private val SHRINK_SMALL = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 15.sp, stepSize = 0.5.sp)

/** 60 dp: can be hit with gloves. */
@Composable
private fun RoundButton(@DrawableRes icon: Int, label: Int, active: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick, Modifier.size(60.dp), shape = CircleShape, color = if (active) colors.primaryContainer else colors.primary, shadowElevation = 4.dp) {
        Icon(painterResource(icon), stringResource(label), Modifier.padding(16.dp), tint = if (active) colors.onPrimaryContainer else colors.onPrimary)
    }
}

@Composable
private fun Attribution() = Text(
    "© OpenStreetMap", Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)).padding(horizontal = 4.dp), fontSize = 11.sp,
)

/** Small symbol on the map with the distance to the next place. Switches these places on and off. With the colour of the pin it counts from there. */
@Composable
private fun CategoryButton(category: Category, active: Boolean, next: UpcomingPlace?, width: Dp, isFromPin: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val content = if (active) Color.White else colors.onSurface
    Surface(
        checked = active, onCheckedChange = { onToggle() }, modifier = Modifier.size(width, 60.dp), shape = RoundedCornerShape(14.dp),
        color = if (active) category.color else colors.surface, contentColor = content, shadowElevation = 4.dp,
        border = if (isFromPin) BorderStroke(3.dp, PIN_COLOR) else null,
    ) {
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(painterResource(category.icon), stringResource(category.label), Modifier.size(26.dp), tint = content)
            Text(next?.let { distance(it.aheadM) } ?: "–", fontWeight = FontWeight.Bold, autoSize = SHRINK_SMALL, maxLines = 1)
        }
    }
}

/** Shown while the map follows: tilted with the direction of travel on top, or flat with north on top. */
@Composable
private fun View3dButton(active: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick, Modifier.size(60.dp), shape = CircleShape, color = if (active) colors.primaryContainer else colors.primary, shadowElevation = 4.dp) {
        Box(contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.view_3d), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (active) colors.onPrimaryContainer else colors.onPrimary)
        }
    }
}

@Composable
private fun CloseButton(onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(60.dp)) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close), Modifier.size(30.dp)) }

@Composable
private fun PlaceList(model: AppModel, modifier: Modifier) {
    Column(modifier) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(model.categories.singleOrNull()?.label ?: R.string.places), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Corridor(model, Modifier.weight(1f))
            CloseButton { model.listOpen = false }
        }
        if (model.route != null) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                for ((i, label) in listOf(R.string.on_the_route, R.string.around_me).withIndex()) {
                    SegmentedButton(model.pin == null && model.around == (i == 1), { model.chooseAround(i == 1) }, SegmentedButtonDefaults.itemShape(i, 2), Modifier.height(56.dp)) {
                        Text(stringResource(label), autoSize = SHRINK, maxLines = 1)
                    }
                }
            }
        }
        val hint = when {
            model.pin != null -> R.string.from_pin
            model.around -> R.string.hold_map
            !model.wasOnRoute -> R.string.from_start
            else -> null
        }
        if (hint != null) {
            val color = if (model.pin != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            Text(stringResource(hint), Modifier.padding(horizontal = 16.dp, vertical = 2.dp), fontSize = if (model.pin != null) 17.sp else 14.sp, color = color)
        }
        if (model.isWithoutShops) Text(stringResource(R.string.shops_missing), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), fontSize = 17.sp)
        val list = model.list
        val shown = model.shownM
        if (list.isEmpty()) {
            // Not known must never look like nothing there
            val text = when {
                model.categories.isEmpty() -> stringResource(R.string.choose_places)
                model.isWithoutShops && model.categories.size == 1 -> "" // said above
                model.pin != null -> pinText(model)
                model.around -> aroundText(model)
                shown == null -> stringResource(if (model.isStuck) R.string.stuck else R.string.computing)
                model.isToTheEnd -> stringResource(R.string.nothing_ahead)
                else -> stringResource(R.string.nothing_within, distance(shown))
            }
            Text(text, Modifier.padding(24.dp), fontSize = 20.sp)
        } else {
            val now = minuteNow()
            LazyColumn {
                items(list) { p ->
                    PlaceRow(p, model.around || model.pin != null, now, model.categories.size > 1) { model.selected = p }
                    HorizontalDivider()
                }
                if (!model.around && model.pin == null && shown != null && !model.isToTheEnd) item {
                    Text(
                        stringResource(R.string.shown_within, distance(shown)), Modifier.padding(16.dp),
                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Why there are no places around the rider. */
@Composable
private fun aroundText(model: AppModel): String {
    val nearby = model.nearby
    return when {
        model.location == null -> stringResource(R.string.no_position)
        model.aroundFailed != null -> stringResource(R.string.around_stuck)
        nearby == null -> stringResource(R.string.around_measuring)
        nearby.state == Nearby.State.NO_MAP -> stringResource(R.string.around_no_map)
        nearby.state == Nearby.State.NO_ROAD -> stringResource(R.string.around_no_road)
        else -> stringResource(R.string.around_nothing, distance(nearby.limitM))
    }
}

/** Why there are no places around the pin. */
@Composable
private fun pinText(model: AppModel): String {
    val pinned = model.pinned
    return when {
        model.pinFailed -> stringResource(R.string.pin_stuck)
        pinned == null -> stringResource(R.string.pin_measuring)
        pinned.state == Nearby.State.NO_MAP -> stringResource(R.string.around_no_map)
        pinned.state == Nearby.State.NO_ROAD -> stringResource(R.string.pin_no_road)
        else -> stringResource(R.string.pin_nothing, distance(pinned.limitM))
    }
}

/** What is known without internet. Photos, ratings and prices only exist in Google Maps, which opens on request. */
@Composable
private fun PlaceDetails(model: AppModel, chosen: UpcomingPlace, modifier: Modifier) {
    val context = LocalContext.current
    val place = chosen.place
    // Counts on while riding
    val listed = model.list.find { it.place == place }
    val p = listed ?: chosen
    val name = place.name ?: stringResource(R.string.unnamed)
    Column(modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(place.category.icon), null, Modifier.size(28.dp))
            Text(name, Modifier.weight(1f).padding(start = 12.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            CloseButton { model.selected = null }
        }
        Column(Modifier.padding(end = 16.dp), Arrangement.spacedBy(4.dp)) {
            place.town?.let { Text(it, fontSize = 17.sp) }
            val isTarget = place == model.target
            // Around the rider an old distance is wrong as soon as it does not count on
            if (isTarget || !model.around && model.pin == null || listed != null) {
                Text(distance(if (isTarget) model.detourLeftM else p.aheadM), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
            if (!isTarget) {
                val from = if (model.pin != null) R.string.from_pin else if (model.around) R.string.from_here else null
                if (from != null) Text(stringResource(from), fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) else Detour(p)
            }
            val back = p.backM
            if (!isTarget && back != null && back >= 100) Text(stringResource(R.string.back, distance(back)), fontSize = 17.sp)
            val resources = LocalResources.current
            val hours = remember(place) { place.openingHours?.let(OpeningHours::parse) }
            listOfNotNull(kindText(resources, place), openText(resources, place, hours, minuteNow())).ifEmpty { null }?.let {
                Text(it.joinToString(DOT), fontSize = 19.sp, fontWeight = FontWeight.Medium)
            }
            if (hours != null) {
                for (line in weekTexts(resources, hours)) Text(line, fontSize = 17.sp)
                if (!hours.isAlways) Text(stringResource(R.string.hours_holidays), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                place.openingHours?.let { Text(stringResource(R.string.opening_hours, it), fontSize = 17.sp) }
            }
            if (isTarget || (if (model.pin != null) model.isInReach(place) else model.around || p.detourM >= 100)) {
                Button({ model.routeTo(place) }, Modifier.padding(top = 8.dp).fillMaxWidth().height(60.dp), enabled = !model.searching, colors = ButtonDefaults.buttonColors(DETOUR_COLOR, Color.Black)) {
                    Text(stringResource(if (model.searching) R.string.searching else if (isTarget) R.string.route_again else R.string.route_there), fontSize = 18.sp)
                }
            }
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
                Button({ openInGoogleMaps(context, place) }, Modifier.weight(1f).height(60.dp), contentPadding = PaddingValues(8.dp)) { Text(stringResource(R.string.google_maps), fontSize = 18.sp) }
                if (place.kind in BOOKABLE && place.name != null) {
                    Button({ openInBooking(context, place) }, Modifier.weight(1f).height(60.dp), contentPadding = PaddingValues(8.dp)) {
                        Text(stringResource(R.string.booking), fontSize = 18.sp)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Without a name the other button already shows the spot
                if (place.name != null) {
                    OutlinedButton({ openSpot(context, place) }, Modifier.weight(1f).height(60.dp), contentPadding = PaddingValues(8.dp)) {
                        Text(stringResource(R.string.exact_spot), fontSize = 18.sp)
                    }
                }
                place.phone?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() }?.let { phone ->
                    OutlinedButton({ start(context, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null))) }, Modifier.weight(1f).height(60.dp)) {
                        Text(stringResource(R.string.call), fontSize = 18.sp)
                    }
                }
            }
            Text(stringResource(R.string.needs_internet), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Searches name and town, close around the place, so that Google shows its details. The name alone gives a list of everything
 * that is called like that. A bare coordinate would show a pin without any details.
 */
private fun openInGoogleMaps(context: Context, place: Place) {
    if (place.name == null) return openSpot(context, place)
    openMap(context, place, listOfNotNull(place.name, place.town).joinToString(", "))
}

/** A pin at the coordinates: always the right spot, but without details. */
private fun openSpot(context: Context, place: Place) {
    // Brackets end the label
    val label = place.name?.replace(Regex("[()]"), " ")?.let { "($it)" }.orEmpty()
    openMap(context, place, "${place.lat},${place.lon}$label")
}

private fun openMap(context: Context, place: Place, query: String) {
    val intent = Intent(Intent.ACTION_VIEW, "geo:${place.lat},${place.lon}?z=19&q=${Uri.encode(query)}".toUri())
    // Another map app if Google Maps is missing
    if (!start(context, Intent(intent).setPackage("com.google.android.apps.maps"))) start(context, intent)
}

/** Kinds of places that Booking.com offers, unlike most mountain huts and camp sites. */
private val BOOKABLE = setOf("hotel", "guest_house", "motel", "hostel")

/** A search, because the map data has no link to the page of the hotel. Opens the app of Booking.com if it is installed. */
private fun openInBooking(context: Context, place: Place) {
    val search = listOfNotNull(place.name, place.town).joinToString(", ")
    start(context, Intent(Intent.ACTION_VIEW, "https://www.booking.com/searchresults.html?ss=${Uri.encode(search)}".toUri()))
}

private fun start(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

@Composable
private fun Corridor(model: AppModel, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier, Alignment.CenterEnd) {
        TextButton({ open = true }, Modifier.height(48.dp)) {
            Text(stringResource(if (model.around || model.pin != null) R.string.up_to else R.string.corridor, distance(model.corridorM.toDouble())) + " ▾", autoSize = SHRINK, maxLines = 1)
        }
        DropdownMenu(open, { open = false }) {
            for (m in CORRIDORS_M) {
                DropdownMenuItem({ Text(distance(m.toDouble()), fontSize = 20.sp) }, { open = false; model.chooseCorridor(m) }, Modifier.height(56.dp))
            }
        }
    }
}

@Composable
private fun Detour(p: UpcomingPlace) = Text(
    if (p.detourM < 100) stringResource(R.string.on_the_way) else stringResource(R.string.detour, distance(p.detourM)),
    fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun PlaceRow(p: UpcomingPlace, around: Boolean, now: LocalDateTime, isMixed: Boolean, onClick: () -> Unit) {
    val resources = LocalResources.current
    val hours = remember(p.place) { p.place.openingHours?.let(OpeningHours::parse) }
    val about = listOfNotNull(kindText(resources, p.place), openText(resources, p.place, hours, now)).joinToString(DOT)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(distance(p.aheadM), Modifier.width(112.dp), fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        if (isMixed) Icon(
            painterResource(p.place.category.icon), stringResource(p.place.category.label),
            Modifier.padding(end = 12.dp).size(32.dp).background(p.place.category.color, CircleShape).padding(6.dp), tint = Color.White,
        )
        Column(Modifier.weight(1f)) {
            Text(p.place.name ?: stringResource(R.string.unnamed), fontSize = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (around) p.place.town?.let { Text(it, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) } else Detour(p)
            if (about.isNotEmpty()) Text(about, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

private const val DOT = " · "

/** The time of the phone, new with every minute. */
@Composable
private fun minuteNow(): LocalDateTime = produceState(LocalDateTime.now()) {
    while (true) {
        delay(60_000L - System.currentTimeMillis() % 60_000)
        value = LocalDateTime.now()
    }
}.value

/** Takes every touch before anything below it. The way out is the volume key, see MainActivity. */
@Composable
private fun TouchGuard() {
    BackHandler {}
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        },
    )
}
