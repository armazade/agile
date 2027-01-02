package dev.offlinemaps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Shows the place the user picked from the search results or on the map. [group] is where it is saved, if it is. */
@Composable
fun PlacePanel(place: Place, group: Group?, onSave: () -> Unit, onRoute: () -> Unit, onClose: () -> Unit, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.large, shadowElevation = 4.dp) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) {
            Row {
                if (place.category != null) CategoryBadge(place.category, 36.dp, Modifier.padding(top = 12.dp, end = 12.dp))
                Column(Modifier.weight(1f).padding(top = 8.dp, bottom = 12.dp)) {
                    Text(place.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                    PlaceDetails(place)
                    if (group != null) Text(group.label(), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                }
                SaveButton(group != null, onSave)
                IconButton(onClose) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close_place)) }
            }
            Button(onRoute, Modifier.fillMaxWidth()) { Text(stringResource(R.string.route_here)) }
        }
    }
}
