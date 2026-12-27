package dev.offlinemaps

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

@Composable
fun MapScreen(map: MapSource, gps: GpsPositions, region: Region) {
    val activity = LocalActivity.current!!
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var permitted by remember { mutableStateOf(gps.permitted()) }
    var state by remember { mutableStateOf(GpsState(enabled = true)) }
    var following by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(permitted) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            permitted = gps.permitted() // may have changed in Android's settings
            if (permitted) gps.updates().collect { state = it }
        }
    }

    fun offerSettings(message: Int, button: Int, intent: Intent) {
        scope.launch {
            val result = snackbar.showSnackbar(activity.getString(message), activity.getString(button), withDismissAction = true)
            if (result == SnackbarResult.ActionPerformed) activity.startActivity(intent)
        }
    }

    fun follow() {
        if (gps.enabled()) following = true
        else offerSettings(R.string.location_off, R.string.turn_on, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    }

    val askPermission = rememberLauncherForActivityResult(RequestMultiplePermissions()) { _ ->
        permitted = gps.permitted()
        // No rationale after a refusal means Android will not show its dialog again.
        val blocked = GpsPositions.PERMISSIONS.none(activity::shouldShowRequestPermissionRationale)
        if (permitted) follow()
        else if (blocked) offerSettings(
            R.string.permission_blocked, R.string.settings,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
        )
    }

    val position = state.position.takeIf { permitted && state.enabled }
    val outside = position != null && position.point !in region

    Box(Modifier.fillMaxSize()) {
        map.Map(
            position = position,
            following = following && !outside,
            onFollowingLost = { following = false },
            onError = { error = it },
            padding = WindowInsets.safeDrawing.asPaddingValues(),
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().padding(WindowInsets.safeDrawing.asPaddingValues())) {
            val message = error ?: when {
                !following || !permitted || !state.enabled -> null
                position == null -> stringResource(R.string.waiting_for_gps)
                outside -> stringResource(R.string.outside_region, region.displayName)
                else -> null
            }
            if (message != null) Message(message, Modifier.align(Alignment.TopCenter).padding(12.dp))

            Column(Modifier.align(Alignment.BottomEnd), horizontalAlignment = Alignment.End) {
                val active = following && position != null && !outside
                FloatingActionButton(
                    onClick = { if (permitted) follow() else askPermission.launch(GpsPositions.PERMISSIONS) },
                    modifier = Modifier.padding(16.dp),
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Icon(painterResource(R.drawable.ic_my_location), stringResource(R.string.show_my_location))
                }
                SnackbarHost(snackbar)
            }
            Text(
                map.attribution,
                Modifier.align(Alignment.BottomStart)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)).padding(horizontal = 4.dp),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun Message(text: String, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp) {
        Text(text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
