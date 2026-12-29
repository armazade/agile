package dev.offlinemaps

import androidx.annotation.StringRes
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
import androidx.compose.ui.platform.LocalFocusManager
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

@get:StringRes
private val Category.label get() = when (this) {
    Category.COFFEE -> R.string.category_coffee
    Category.RESTAURANT -> R.string.category_restaurant
    Category.FAST_FOOD -> R.string.category_fast_food
    Category.BAR -> R.string.category_bar
    Category.SUPERMARKET -> R.string.category_supermarket
    Category.BAKERY -> R.string.category_bakery
    Category.PHARMACY -> R.string.category_pharmacy
    Category.DOCTOR -> R.string.category_doctor
    Category.CASH -> R.string.category_cash
    Category.TOILET -> R.string.category_toilet
    Category.DRINKING_WATER -> R.string.category_drinking_water
    Category.HOTEL -> R.string.category_hotel
    Category.PARK -> R.string.category_park
    Category.CULTURE -> R.string.category_culture
    Category.BIKE -> R.string.category_bike
}

private val OfferSaver = Saver<CategoryOffer?, ArrayList<String?>>(
    save = { offer -> offer?.let { arrayListOf(it.category.name, it.area) } },
    restore = { CategoryOffer(Category.valueOf(it[0]!!), it[1]) },
)

/**
 * Covers the screen while the user types. Starts with [text], selected so that typing replaces it.
 * Choosing a category lists its places by distance to [near] until the text is changed.
 */
@Composable
fun SearchPanel(search: PlaceSearch, near: GeoPoint, text: String, onPlace: (Place) -> Unit, onClose: () -> Unit) {
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(text, TextRange(0, text.length)))
    }
    var chosen by rememberSaveable(stateSaver = OfferSaver) { mutableStateOf(null) }
    var result by remember { mutableStateOf<SearchResult?>(null) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val list = rememberLazyListState()

    fun type(value: TextFieldValue) {
        if (value.text != query.text) chosen = null
        query = value
    }

    fun choose(offer: CategoryOffer, label: String) {
        // Hides the keyboard, which would cover the list. This comes first: when the field loses
        // focus it reports its old text once more, which would undo the choice.
        focusManager.clearFocus()
        query = TextFieldValue(label, TextRange(label.length))
        chosen = offer
    }

    LaunchedEffect(Unit) { focus.requestFocus() }
    // The first search runs even with no text, which opens the index before the first keystroke.
    LaunchedEffect(query.text, chosen) {
        val found = chosen?.let { search.nearby(it, near) } ?: search.search(query.text, near)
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
            when (val r = result) {
                is SearchResult.Found ->
                    if (r.places.isEmpty() && r.offers.isEmpty()) Hint(stringResource(R.string.nothing_found))
                    else LazyColumn(state = list) {
                        items(r.offers) { OfferRow(it, ::choose) }
                        items(r.places) { place ->
                            PlaceRow(place, near.metersTo(place.point).takeIf { chosen != null }) { onPlace(place) }
                        }
                    }
                is SearchResult.Failed -> Hint(stringResource(R.string.search_failed, r.reason))
                null -> if (query.text.isBlank()) CategoryButtons(::choose)
            }
        }
    }
}

@Composable
private fun CategoryButtons(onChoose: (CategoryOffer, String) -> Unit) {
    FlowRow(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (category in Category.entries) {
            val label = stringResource(category.label)
            SuggestionChip({ onChoose(CategoryOffer(category), label) }, { Text(label) })
        }
    }
}

/** For example "Cafés nearby" or "Cafés in Kreuzberg". */
@Composable
private fun OfferRow(offer: CategoryOffer, onChoose: (CategoryOffer, String) -> Unit) {
    val category = stringResource(offer.category.label)
    val inArea = offer.area?.let { stringResource(R.string.category_in, category, it) }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { onChoose(offer, inArea ?: category) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_search), null, tint = MaterialTheme.colorScheme.primary)
        Text(
            inArea ?: stringResource(R.string.category_nearby, category),
            Modifier.padding(start = 12.dp),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** Shows [meters], the distance to the place, unless it is null. */
@Composable
private fun PlaceRow(place: Place, meters: Double?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Column(Modifier.weight(1f)) {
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
        if (place.name.isEmpty()) area else "${place.kindLabel} · $area", // without a name, the title says the kind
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
