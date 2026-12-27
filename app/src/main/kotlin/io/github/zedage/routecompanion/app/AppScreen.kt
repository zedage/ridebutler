package io.github.zedage.routecompanion.app

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zedage.routecompanion.core.Category
import io.github.zedage.routecompanion.core.UpcomingPlace
import java.text.NumberFormat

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
fun AppScreen(model: AppModel, onLock: () -> Unit) {
    val pickRegion = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::importRegion) }
    val pickGpx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::openGpx) }
    val region = model.region
    // Phones know no type for GPX, so every file can be chosen
    val openGpx = { pickGpx.launch(arrayOf("*/*")) }
    val openRegion = { pickRegion.launch(arrayOf("application/zip", "application/octet-stream")) }

    Surface(Modifier.fillMaxSize()) {
        if (region == null || model.route == null) {
            Welcome(model, openRegion, openGpx)
        } else {
            Main(model, region, openRegion, openGpx, onLock)
        }
    }
    model.trackChoice?.let { tracks ->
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
    if (model.locked) TouchGuard()
}

@Composable
private fun Welcome(model: AppModel, openRegion: () -> Unit, openGpx: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(stringResource(R.string.app_name), fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.welcome), Modifier.padding(top = 8.dp, bottom = 40.dp), fontSize = 18.sp, textAlign = TextAlign.Center)
        val copied = model.importing
        when {
            copied != null -> {
                Text(stringResource(R.string.importing, NumberFormat.getPercentInstance().format(copied)), fontSize = 18.sp)
                LinearProgressIndicator({ copied }, Modifier.fillMaxWidth().padding(top = 16.dp))
            }
            model.computing -> {
                Text(stringResource(R.string.computing), fontSize = 18.sp, textAlign = TextAlign.Center)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp))
            }
            model.region == null -> Step(R.string.need_region, R.string.choose_region, openRegion)
            else -> Step(R.string.need_route, R.string.open_gpx, openGpx)
        }
    }
}

@Composable
private fun Step(text: Int, button: Int, onClick: () -> Unit) {
    Text(stringResource(text), Modifier.padding(bottom = 24.dp), fontSize = 18.sp, textAlign = TextAlign.Center)
    Button(onClick, Modifier.fillMaxWidth().height(64.dp)) { Text(stringResource(button), fontSize = 20.sp) }
}

@Composable
private fun Main(model: AppModel, region: Region, openRegion: () -> Unit, openGpx: () -> Unit, onLock: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The map stays the same one when the phone is turned
        val map = remember { movableContentOf { modifier: Modifier -> MapArea(model, region, openRegion, openGpx, onLock, modifier) } }
        if (maxWidth > maxHeight) {
            Row {
                map(Modifier.weight(1f).fillMaxHeight())
                Panel(model, Modifier.width(380.dp).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)))
            }
        } else {
            Column {
                map(Modifier.weight(1.1f).fillMaxWidth())
                Panel(model, Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)))
            }
        }
    }
}

@Composable
private fun MapArea(model: AppModel, region: Region, openRegion: () -> Unit, openGpx: () -> Unit, onLock: () -> Unit, modifier: Modifier) {
    var follow by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    Box(modifier) {
        RouteMap(model, region, follow, onMoved = { follow = false }, Modifier.fillMaxSize())
        Text(
            "© OpenStreetMap", Modifier.align(Alignment.BottomStart).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)).padding(horizontal = 4.dp),
            fontSize = 11.sp,
        )
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start)).padding(12.dp)) {
            if (!model.locked) {
                Box {
                    RoundButton(R.drawable.ic_menu, R.string.menu) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        MenuItem(R.string.open_gpx) { menu = false; openGpx() }
                        MenuItem(R.string.choose_region) { menu = false; openRegion() }
                        MenuItem(R.string.about) { menu = false; about = true }
                    }
                }
                Column(Modifier.align(Alignment.BottomEnd), Arrangement.spacedBy(12.dp)) {
                    if (model.location != null) {
                        RoundButton(R.drawable.ic_position, R.string.my_position, active = follow) {
                            model.selected = null
                            follow = true
                        }
                    }
                    RoundButton(R.drawable.ic_lock, R.string.lock) {
                        // While riding the map has to follow, nobody can move it
                        follow = model.location != null
                        onLock()
                    }
                }
            }
            val gaps = model.route?.gaps.orEmpty().sumOf { it.toM - it.fromM }
            Column(Modifier.align(Alignment.TopCenter).padding(horizontal = 64.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                if (model.locked) Banner(stringResource(R.string.locked))
                if (model.computing) Banner(stringResource(R.string.computing))
                model.importing?.let { Banner(stringResource(R.string.importing, NumberFormat.getPercentInstance().format(it))) }
                if (model.wasOnRoute && !model.onRoute) Banner(stringResource(R.string.off_route))
                if (!model.wasOnRoute && gaps > 0) Banner(stringResource(R.string.gaps, distance(gaps)))
            }
        }
    }
    if (about) {
        AlertDialog(
            onDismissRequest = { about = false },
            confirmButton = { TextButton({ about = false }) { Text(stringResource(R.string.close)) } },
            title = { Text(stringResource(R.string.app_name)) },
            text = { Text(stringResource(R.string.about_text, region.name, region.date)) },
        )
    }
}

@Composable
private fun MenuItem(text: Int, onClick: () -> Unit) =
    DropdownMenuItem({ Text(stringResource(text), fontSize = 18.sp) }, onClick, Modifier.height(60.dp))

@Composable
private fun Banner(text: String) = Text(
    text, Modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
    color = MaterialTheme.colorScheme.onPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
)

/** 60 dp: can be hit with gloves. */
@Composable
private fun RoundButton(@DrawableRes icon: Int, label: Int, active: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick, Modifier.size(60.dp), shape = CircleShape, color = if (active) colors.primaryContainer else colors.primary, shadowElevation = 4.dp) {
        Icon(painterResource(icon), stringResource(label), Modifier.padding(16.dp), tint = if (active) colors.onPrimaryContainer else colors.onPrimary)
    }
}

@Composable
private fun Panel(model: AppModel, modifier: Modifier) {
    Column(modifier) {
        Row(Modifier.padding(8.dp), Arrangement.spacedBy(8.dp)) {
            for (c in Category.entries) CategoryButton(c, c == model.category, Modifier.weight(1f)) { model.choose(c) }
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (model.wasOnRoute) "" else stringResource(R.string.from_start), Modifier.weight(1f),
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Corridor(model)
        }
        val list = model.list
        if (list.isEmpty()) {
            Text(stringResource(R.string.nothing_ahead), Modifier.padding(24.dp), fontSize = 20.sp)
        } else {
            LazyColumn {
                items(list) { p ->
                    val open = p.place == model.selected?.place
                    PlaceRow(p, open) { model.selected = if (open) null else p }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun CategoryButton(category: Category, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val content = if (active) Color.White else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick, modifier.height(60.dp), shape = RoundedCornerShape(14.dp),
        color = if (active) category.color else MaterialTheme.colorScheme.surfaceVariant, contentColor = content,
    ) {
        Row(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterVertically) {
            Icon(painterResource(category.icon), null, Modifier.size(26.dp), tint = content)
            Text(stringResource(category.label), Modifier.padding(start = 8.dp), fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Corridor(model: AppModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }, Modifier.height(48.dp)) {
            Text(stringResource(R.string.corridor, distance(model.corridorM.toDouble())) + " ▾", fontSize = 17.sp)
        }
        DropdownMenu(open, { open = false }) {
            for (m in CORRIDORS_M) {
                DropdownMenuItem({ Text(distance(m.toDouble()), fontSize = 20.sp) }, { open = false; model.chooseCorridor(m) }, Modifier.height(56.dp))
            }
        }
    }
}

@Composable
private fun PlaceRow(p: UpcomingPlace, open: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(distance(p.aheadM), Modifier.width(112.dp), fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Column(Modifier.weight(1f)) {
            Text(
                p.place.name ?: stringResource(R.string.unnamed), fontSize = 19.sp, fontWeight = FontWeight.Medium,
                maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (p.detourM < 100) stringResource(R.string.on_the_way) else stringResource(R.string.detour, distance(p.detourM)),
                fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (open) {
                val back = p.backM
                if (back != null && back >= 100) Text(stringResource(R.string.back, distance(back)), fontSize = 17.sp)
                p.place.openingHours?.let { Text(stringResource(R.string.opening_hours, it), fontSize = 17.sp) }
                p.place.phone?.let { Text(it, fontSize = 17.sp) }
            }
        }
    }
}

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
