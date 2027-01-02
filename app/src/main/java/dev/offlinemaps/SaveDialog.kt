package dev.offlinemaps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val GroupSaver = Saver<Group, String>(
    save = { group ->
        when (group) {
            Group.Home -> "home"
            Group.Work -> "work"
            is Group.Named -> "list ${group.name}"
        }
    },
    restore = {
        when (it) {
            "home" -> Group.Home
            "work" -> Group.Work
            else -> Group.Named(it.removePrefix("list "))
        }
    },
)

/**
 * Asks for the name and the group of [place], or lets the user change or delete it if it is one of [saved].
 * [onSaved] gets the place as it is called now, after deleting under its original name.
 */
@Composable
fun SaveDialog(
    place: Place,
    saved: List<SavedPlace>,
    store: PlaceStore,
    search: PlaceSearch,
    onSaved: (Place) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val before = remember { saved.of(place) }
    // Home and Work, and every list there is, with what they are called on screen.
    val known = (listOf(Group.FAVOURITES, Group.Home, Group.Work) + saved.grouped().map { it.first }).distinct().map { it.label() to it }
    var name by rememberSaveable { mutableStateOf(before?.name ?: place.title) }
    var chosen by rememberSaveable(stateSaver = GroupSaver) { mutableStateOf(before?.group ?: Group.FAVOURITES) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var newList by rememberSaveable { mutableStateOf("") }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    val group = if (naming) groupNamed(newList, known) else chosen
    val replaced = saved.find { group !is Group.Named && it.group == group && it.id != before?.id }
    val complete = name.clean().isNotEmpty() && (!naming || newList.clean().isNotEmpty())

    /** Closes the dialog only if [change] worked, so that nothing typed is lost. */
    fun run(failed: Int, change: suspend () -> Unit) {
        busy = true
        problem = null
        scope.launch {
            try {
                change()
            } catch (e: IOException) {
                problem = resources.getString(failed, e.message.orEmpty())
            }
            busy = false
        }
    }

    fun save() = run(R.string.not_saved) {
        // A long-pressed point is not in the search data, but the nearest place tells the district.
        val original = before?.place ?: if (place.name.isEmpty() && place.kind.isEmpty()) search.complete(place.copy(name = name)) else place
        val new = SavedPlace(before?.id ?: UUID.randomUUID().toString(), name, group, original)
        onSaved(withContext(Dispatchers.IO) { store.save(new) }.shown)
    }

    if (deleting && before != null) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.delete_place_question)) },
        text = { Text(problem ?: stringResource(R.string.delete_place_warning, before.name)) },
        confirmButton = {
            TextButton({
                run(R.string.not_deleted) {
                    withContext(Dispatchers.IO) { store.delete(before.id) }
                    onSaved(before.place) // or the user's name would look like its real one
                }
            }, enabled = !busy) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = { TextButton({ deleting = false }) { Text(stringResource(R.string.cancel)) } },
    )
    else AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (before == null) R.string.save_place else R.string.change_place)) },
        text = {
            val words = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.place_name)) }, keyboardOptions = words, singleLine = true,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, group) in known) FilterChip(
                        selected = !naming && group == chosen,
                        onClick = {
                            chosen = group
                            naming = false
                        },
                        label = { Text(label) },
                    )
                    FilterChip(naming, { naming = true }, { Text(stringResource(R.string.new_list)) })
                }
                if (naming) OutlinedTextField(
                    newList, { newList = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.list_name)) }, keyboardOptions = words, singleLine = true,
                )
                if (replaced != null) Text(stringResource(R.string.replaces_place, replaced.name))
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(::save, enabled = complete && !busy) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            Row {
                if (before != null) TextButton({ deleting = true }, enabled = !busy) { Text(stringResource(R.string.delete)) }
                TextButton(onClose) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
