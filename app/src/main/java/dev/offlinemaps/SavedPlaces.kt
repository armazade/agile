package dev.offlinemaps

/** Where a saved place belongs. */
sealed interface Group {
    /** At most one place. */
    data object Home : Group

    /** At most one place. */
    data object Work : Group

    /** A list, which exists as long as a place is in it. The one without a [name] is called "Favourites" on screen. */
    data class Named(val name: String) : Group

    companion object {
        val FAVOURITES = Named("")
    }
}

/**
 * [place] is a copy of what was saved, so it stays when the map data is rebuilt. [name] is what the user
 * calls it. [id] is random and identifies the place, also in an exported file.
 */
data class SavedPlace(val id: String, val name: String, val group: Group, val place: Place) {
    /** The place under the user's name for it. */
    val shown get() = place.copy(name = name)
}

/** Every name it can be found by, as one text. Home and Work in English and German, like the categories. */
val SavedPlace.searchNames get() = "$name ${place.name} " + when (group) {
    Group.Home -> "Home Zuhause"
    Group.Work -> "Work Arbeit"
    is Group.Named -> group.name
}

/** The list the user means by typing [name]: one of [known] if it is called that, however it is capitalised. */
fun groupNamed(name: String, known: List<Pair<String, Group>>): Group =
    known.find { (label, _) -> label.equals(name.clean(), ignoreCase = true) }?.second ?: Group.Named(name.clean())

sealed interface SavedPlaces {
    /** In the order they were saved. */
    data class Found(val places: List<SavedPlace>) : SavedPlaces

    /** The file is there but cannot be read, which must not look like an empty list. */
    data class Failed(val reason: String) : SavedPlaces
}

val SavedPlaces?.list get() = (this as? SavedPlaces.Found)?.places.orEmpty()

/** The saved place that [place] is, if any: shown as saved, or found again in the search or on the map. */
fun List<SavedPlace>.of(place: Place): SavedPlace? = find { it.shown == place } ?:
    filter { it.place.isSameAs(place) }.minByOrNull { it.place.point.metersTo(place.point) }

/** The position differs a little between the search index and the map tiles. */
private fun Place.isSameAs(other: Place) =
    name == other.name && kind == other.kind &&
        point.metersTo(other.point) < if (name.isEmpty()) SAME_UNNAMED_METERS else SAME_PLACE_METERS

/** Without those in [saved], which are listed above them. */
fun List<Place>.without(saved: List<SavedPlace>) = filter { saved.of(it) == null }

/** Home and Work first, then the others by distance to [near]. */
fun List<SavedPlace>.closest(near: GeoPoint) =
    sortedWith(compareBy<SavedPlace> { it.group.order }.thenBy { near.metersTo(it.place.point) })

/** Home, Work, the favourites, and then the lists by name, each with its places by name. */
fun List<SavedPlace>.grouped(): List<Pair<Group, List<SavedPlace>>> {
    val byName = compareBy(String.CASE_INSENSITIVE_ORDER, SavedPlace::name)
    return groupBy { it.group }.toList()
        .sortedWith(compareBy<Pair<Group, *>> { it.first.order }.thenBy(String.CASE_INSENSITIVE_ORDER) { (it.first as? Group.Named)?.name.orEmpty() })
        .map { (group, places) -> group to places.sortedWith(byName) }
}

private val Group.order get() = when (this) {
    Group.Home -> 0
    Group.Work -> 1
    is Group.Named -> 2
}

private const val SAME_PLACE_METERS = 50

/** Two cash machines or toilets can be close together. */
private const val SAME_UNNAMED_METERS = 10
