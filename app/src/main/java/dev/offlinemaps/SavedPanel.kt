package dev.offlinemaps

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xml.sax.SAXException

/** Covers the map: all saved places by list, with the distance to [near], and their export and import. */
@Composable
fun SavedPanel(store: PlaceStore, near: GeoPoint, onPlace: (Place) -> Unit, onClose: () -> Unit) {
    val activity = LocalActivity.current!!
    val scope = rememberCoroutineScope()
    val places by store.places.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { store.load() } }

    // Closing this screen does not stop [work], it only hides the result.
    fun inBackground(work: () -> String) {
        message = null
        busy = true
        scope.launch {
            message = withContext(Dispatchers.IO) { work() }
            busy = false
        }
    }
    fun count(plural: Int, n: Int) = activity.resources.getQuantityString(plural, n, n)

    val export = rememberLauncherForActivityResult(CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null) inBackground {
            try {
                val out = activity.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                count(R.plurals.places_exported, store.exportGpx(out))
            } catch (e: IOException) {
                activity.getString(R.string.export_failed, e.message.orEmpty())
            }
        }
    }
    val import = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        fun failed(reason: String?) = activity.getString(R.string.places_import_failed, reason.orEmpty())
        if (uri != null) inBackground {
            try {
                val input = activity.contentResolver.openInputStream(uri)
                    ?: throw IOException(activity.getString(R.string.places_open_failed))
                val result = input.use(store::importGpx)
                listOfNotNull(
                    count(R.plurals.places_imported, result.added),
                    if (result.known > 0) count(R.plurals.places_known, result.known) else null,
                ).joinToString("\n")
            } catch (e: IOException) {
                failed(e.message)
            } catch (e: SAXException) {
                failed(e.message)
            }
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(WindowInsets.safeDrawing.asPaddingValues())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.close_saved)) }
                Text(stringResource(R.string.saved_places), style = MaterialTheme.typography.titleLarge)
            }
            HorizontalDivider()
            LazyColumn(Modifier.weight(1f)) {
                when (val p = places) {
                    null -> item { Note(stringResource(R.string.loading)) }
                    is SavedPlaces.Failed -> item { Note(stringResource(R.string.saved_failed, p.reason), MaterialTheme.colorScheme.error) }
                    is SavedPlaces.Found -> {
                        if (p.places.isEmpty()) item { Note(stringResource(R.string.no_saved_places)) }
                        for ((group, members) in p.places.grouped()) {
                            item { Text(group.label(), Modifier.padding(start = 16.dp, top = 16.dp), style = MaterialTheme.typography.titleSmall) }
                            items(members, key = SavedPlace::id) { SavedPlaceRow(it, near) { onPlace(it.shown) } }
                        }
                    }
                }
            }
            HorizontalDivider()
            message?.let { Text(it, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) }
            Row(Modifier.padding(horizontal = 4.dp)) {
                TextButton({ import.launch(arrayOf("*/*")) }, enabled = !busy && places is SavedPlaces.Found) {
                    Text(stringResource(R.string.import_rides))
                }
                TextButton({ export.launch("places-${LocalDate.now()}.gpx") }, enabled = !busy && places.list.isNotEmpty()) {
                    Text(stringResource(R.string.export_rides))
                }
            }
        }
    }
}

@Composable
private fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(text, Modifier.padding(16.dp), color = color)

/** A saved place in a list, with its distance to [near]. */
@Composable
fun SavedPlaceRow(saved: SavedPlace, near: GeoPoint, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupBadge(saved.group, 32.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(saved.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            PlaceDetails(saved.shown)
        }
        Text(
            distanceText(near.metersTo(saved.place.point)),
            Modifier.padding(start = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** A star, filled if the place [isSaved]. */
@Composable
fun SaveButton(isSaved: Boolean, onClick: () -> Unit) = IconButton(onClick) {
    Icon(
        painterResource(if (isSaved) R.drawable.ic_star_filled else R.drawable.ic_star),
        stringResource(if (isSaved) R.string.change_place else R.string.save_place),
    )
}

@Composable
fun Group.label(): String = when (this) {
    Group.Home -> stringResource(R.string.group_home)
    Group.Work -> stringResource(R.string.group_work)
    is Group.Named -> name.ifEmpty { stringResource(R.string.group_favourites) }
}

@get:DrawableRes
private val Group.icon get() = when (this) {
    Group.Home -> R.drawable.ic_home
    Group.Work -> R.drawable.ic_work
    is Group.Named -> R.drawable.ic_star_filled
}

@Composable
fun GroupBadge(group: Group, size: Dp) {
    Box(Modifier.size(size).background(Color(SAVED_COLOR), CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(group.icon), null, Modifier.size(size * ICON_SHARE), tint = Color(SAVED_ICON_COLOR))
    }
}

/** The same badge for the map. [size] is in dp. */
fun Group.marker(context: Context, size: Float): Bitmap = marker(context, icon, SAVED_COLOR, SAVED_ICON_COLOR, size)

// The categories are dark with white icons, so that this is different from all of them also without colour.
private const val SAVED_COLOR = 0xffffc531.toInt()
private const val SAVED_ICON_COLOR = 0xff1f2937.toInt()
