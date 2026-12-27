package dev.offlinemaps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

val SEARCH_BAR_HEIGHT = 56.dp

/** The bar over the map. Shows [placeName], or a hint if there is none. */
@Composable
fun SearchBar(placeName: String?, onOpen: () -> Unit, onClear: () -> Unit, modifier: Modifier) {
    Surface(onOpen, modifier.fillMaxWidth().height(SEARCH_BAR_HEIGHT), shape = MaterialTheme.shapes.extraLarge, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_search), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                placeName ?: stringResource(R.string.search_hint),
                Modifier.weight(1f).padding(horizontal = 12.dp),
                color = if (placeName == null) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (placeName != null) IconButton(onClear) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search)) }
        }
    }
}

/** Covers the screen while the user types. Starts with [text], selected so that typing replaces it. */
@Composable
fun SearchPanel(search: PlaceSearch, near: GeoPoint, text: String, onPlace: (Place) -> Unit, onClose: () -> Unit) {
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(text, TextRange(0, text.length)))
    }
    var result by remember { mutableStateOf<SearchResult?>(null) }
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()

    LaunchedEffect(Unit) { focus.requestFocus() }
    // The first search runs even with no text, which opens the index before the first keystroke.
    LaunchedEffect(query.text) {
        val found = search.search(query.text, near)
        result = found.takeUnless { it is SearchResult.Found && query.text.isBlank() }
        list.scrollToItem(0)
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(WindowInsets.safeDrawing.asPaddingValues())) {
            TextField(
                query, { query = it },
                Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = {
                    IconButton(onClose) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.close_search)) }
                },
                trailingIcon = {
                    if (query.text.isNotEmpty()) IconButton({ query = TextFieldValue() }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search))
                    }
                },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
            HorizontalDivider()
            when (val r = result) {
                is SearchResult.Found ->
                    if (r.places.isEmpty()) Hint(stringResource(R.string.nothing_found))
                    else LazyColumn(state = list) { items(r.places) { PlaceRow(it) { onPlace(it) } } }
                is SearchResult.Failed -> Hint(stringResource(R.string.search_failed, r.reason))
                null -> Unit
            }
        }
    }
}

@Composable
private fun PlaceRow(place: Place, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(place.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        PlaceDetails(place)
    }
}

/** For example "Fast food · 10999 Kreuzberg, Friedrichshain-Kreuzberg". */
@Composable
fun PlaceDetails(place: Place) {
    val kind = place.kind.replace('_', ' ').replace(";", ", ").replaceFirstChar(Char::uppercaseChar)
    Text(
        "$kind · ${"${place.postcode} ${place.district}".trim()}",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}
