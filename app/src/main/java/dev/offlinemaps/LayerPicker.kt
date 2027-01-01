package dev.offlinemaps

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

enum class MapLayer(@param:StringRes val label: Int) {
    MAP(R.string.layer_map),
    EXPLORED(R.string.layer_explored),
}

/**
 * A button that opens a small menu to choose what the map shows. [shown] is marked. If there is a
 * [problem] with the explored streets, they cannot be chosen and the menu says why.
 */
@Composable
fun LayerPicker(shown: MapLayer, problem: String?, open: Boolean, onOpen: () -> Unit, onPick: (MapLayer) -> Unit, onClose: () -> Unit) {
    // The menu is only made once it is needed, so the start of the app does not pay for it.
    var used by remember { mutableStateOf(false) }
    Box { // the menu opens next to this
        SmallFloatingActionButton(
            onClick = {
                used = true
                onOpen()
            },
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Icon(painterResource(R.drawable.ic_layers), stringResource(R.string.choose_layer))
        }
        if (used) DropdownMenu(open, onClose, shape = MaterialTheme.shapes.large) {
            Row(Modifier.padding(horizontal = 8.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (layer in MapLayer.entries) {
                    val enabled = layer != MapLayer.EXPLORED || problem == null
                    Tile(layer, layer == shown, enabled) { onPick(layer) }
                }
            }
            if (problem != null) Text(
                stringResource(R.string.explored_failed, problem),
                Modifier.width(TILE_WIDTH * 2 + 20.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Tile(layer: MapLayer, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Column(
        Modifier
            .clip(shape)
            .selectable(selected, enabled, Role.RadioButton, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .width(TILE_WIDTH)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val border = if (selected) Modifier.border(3.dp, colors.primary, shape) else Modifier.border(1.dp, colors.outlineVariant, shape)
        Box(Modifier.size(72.dp).clip(shape).then(border)) {
            Image(painterResource(R.drawable.layer_map), contentDescription = null)
            if (layer == MapLayer.EXPLORED) Image(painterResource(R.drawable.layer_explored), contentDescription = null)
        }
        Text(
            stringResource(layer.label),
            color = if (selected) colors.primary else colors.onSurface,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

private val TILE_WIDTH = 96.dp
