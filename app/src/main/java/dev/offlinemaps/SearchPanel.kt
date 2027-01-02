package dev.offlinemaps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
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

/** The bar over the map. Shows [text], or a hint if there is none, with the icon of [category] if it is about one. */
@Composable
fun SearchBar(text: String?, category: Category?, onOpen: () -> Unit, onClear: () -> Unit, modifier: Modifier) {
    Surface(onOpen, modifier.fillMaxWidth().height(SEARCH_BAR_HEIGHT), shape = MaterialTheme.shapes.extraLarge, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (category != null) CategoryBadge(category, 28.dp)
            else Icon(painterResource(R.drawable.ic_search), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text ?: stringResource(R.string.search_hint),
                Modifier.weight(1f).padding(horizontal = 12.dp),
                color = if (text == null) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (text != null) IconButton(onClear) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search)) }
        }
    }
}

private val OfferSaver = Saver<CategoryOffer?, ArrayList<String?>>(
    save = { offer -> offer?.let { arrayListOf(it.category.name, it.area) } },
    restore = { CategoryOffer(Category.valueOf(it[0]!!), it[1]) },
)

/**
 * Covers the screen while the user types. Starts with [text], selected so that typing replaces it.
 * If it was opened for a category, that is [shown], it lists the places by distance to [near] until the
 * text is changed. [onPlace] also gets the category the place was listed under. Those of the [saved]
 * places that fit come first.
 */
@Composable
fun SearchPanel(
    search: PlaceSearch,
    near: GeoPoint,
    text: String,
    shown: CategoryOffer?,
    saved: List<SavedPlace>,
    onPlace: (Place, CategoryOffer?) -> Unit,
    onCategory: (CategoryOffer) -> Unit,
    onSaved: () -> Unit,
    onClose: () -> Unit,
) {
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(text, TextRange(0, text.length)))
    }
    var chosen by rememberSaveable(stateSaver = OfferSaver) { mutableStateOf(shown) }
    var result by remember { mutableStateOf<SearchResult?>(null) }
    var mine by remember { mutableStateOf(emptyList<SavedPlace>()) }
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()

    fun type(value: TextFieldValue) {
        if (value.text != query.text) chosen = null
        query = value
    }

    // The keyboard would cover the list of a category.
    LaunchedEffect(Unit) { if (chosen == null) focus.requestFocus() }
    // The first search runs even with no text, which opens the index before the first keystroke.
    LaunchedEffect(query.text, chosen, saved) {
        val matching = if (chosen == null) search.matching(query.text, saved).closest(near) else emptyList()
        val found = chosen?.let { search.nearby(it, near) } ?: search.search(query.text, near)
        mine = matching
        result = found.takeUnless { it is SearchResult.Found && query.text.isBlank() }
        list.scrollToItem(0)
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(WindowInsets.safeDrawing.asPaddingValues())) {
            TextField(
                query, ::type,
                Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = {
                    IconButton(onClose) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.close_search)) }
                },
                trailingIcon = {
                    if (query.text.isNotEmpty()) IconButton({ type(TextFieldValue()) }) {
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
            val r = result
            if (r == null) {
                if (query.text.isBlank()) Column(Modifier.verticalScroll(rememberScrollState())) {
                    SavedRow(onSaved)
                    CategoryButtons(onCategory)
                }
            } else LazyColumn(state = list) {
                items(mine, key = SavedPlace::id) { SavedPlaceRow(it, near) { onPlace(it.shown, null) } }
                when (r) {
                    is SearchResult.Found -> {
                        if (mine.isEmpty() && r.places.isEmpty() && r.offers.isEmpty()) item { Hint(stringResource(R.string.nothing_found)) }
                        items(r.offers) { OfferRow(it, onCategory) }
                        items(r.places.without(mine)) { place ->
                            PlaceRow(place, near.metersTo(place.point).takeIf { chosen != null }) { onPlace(place, chosen) }
                        }
                    }
                    is SearchResult.Failed -> {
                        // The saved places do not need the search data.
                        if (query.text.isBlank() && chosen == null) item { SavedRow(onSaved) }
                        item { Hint(stringResource(R.string.search_failed, r.reason)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryButtons(onChoose: (CategoryOffer) -> Unit) {
    FlowRow(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (category in Category.entries) {
            SuggestionChip(
                { onChoose(CategoryOffer(category)) },
                { Text(stringResource(category.look.label)) },
                icon = { CategoryBadge(category, 20.dp) },
            )
        }
    }
}

/** Opens the list of saved places. */
@Composable
private fun SavedRow(onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupBadge(Group.FAVOURITES, 32.dp)
        Text(stringResource(R.string.saved_places), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

/** For example "Cafés nearby" or "Cafés in Kreuzberg". */
@Composable
private fun OfferRow(offer: CategoryOffer, onChoose: (CategoryOffer) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { onChoose(offer) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(offer.category, 32.dp)
        Text(
            if (offer.area != null) offer.label() else stringResource(R.string.category_nearby, offer.label()),
            Modifier.padding(start = 12.dp),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** Shows [meters], the distance to the place, unless it is null. */
@Composable
private fun PlaceRow(place: Place, meters: Double?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(place.category, 32.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(place.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            PlaceDetails(place)
        }
        if (meters != null) Text(
            distanceText(meters),
            Modifier.padding(start = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** For example "Fast food · 10999 Kreuzberg, Friedrichshain-Kreuzberg". */
@Composable
fun PlaceDetails(place: Place) {
    val area = "${place.postcode} ${place.district}".trim()
    Text(
        // Without a name, the title says the kind. The area may be missing for a place tapped on the map.
        listOf(if (place.name.isEmpty()) "" else place.kindLabel, area).filter(String::isNotEmpty).joinToString(" · "),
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
