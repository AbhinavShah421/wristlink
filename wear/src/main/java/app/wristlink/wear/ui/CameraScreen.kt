package app.wristlink.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.CompactButton
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.ToggleChipDefaults
import app.wristlink.wear.R
import app.wristlink.wear.data.PhotoResult
import kotlinx.coroutines.delay

@Composable
fun CameraScreen(
    cameraOpen: Boolean,
    photoResult: PhotoResult?,
    onShutter: (delaySeconds: Int) -> Unit,
    onSwitchCamera: () -> Unit,
) {
    var timer by rememberSaveable { mutableStateOf(false) }

    // Show the result of a shutter press for a few seconds.
    var showResult by remember { mutableStateOf<PhotoResult?>(null) }
    LaunchedEffect(photoResult) {
        val r = photoResult ?: return@LaunchedEffect
        if (System.currentTimeMillis() - r.atMillis > RESULT_VISIBLE_MS) return@LaunchedEffect
        showResult = r
        delay(RESULT_VISIBLE_MS)
        showResult = null
    }

    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
        if (!cameraOpen) {
            Text(
                stringResource(R.string.camera_open_on_iphone),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
            return@Box
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when (showResult?.ok) {
                    true -> stringResource(R.string.camera_saved)
                    false -> stringResource(R.string.camera_failed)
                    null -> stringResource(R.string.camera_remote)
                },
                style = MaterialTheme.typography.caption1,
                color = if (showResult?.ok == false) MaterialTheme.colors.error else MaterialTheme.colors.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Spacer(Modifier.width(ButtonDefaults.SmallButtonSize))
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onShutter(if (timer) TIMER_SECONDS else 0) },
                    modifier = Modifier.size(ButtonDefaults.LargeButtonSize),
                ) { Icon(painterResource(R.drawable.ic_camera), stringResource(R.string.camera_shutter)) }
                Spacer(Modifier.width(8.dp))
                CompactButton(
                    onClick = onSwitchCamera,
                    colors = ButtonDefaults.secondaryButtonColors(),
                ) { Icon(painterResource(R.drawable.ic_switch_camera), stringResource(R.string.camera_switch)) }
            }
            Spacer(Modifier.height(6.dp))
            ToggleChip(
                checked = timer,
                onCheckedChange = { timer = it },
                label = { Text(stringResource(R.string.camera_timer)) },
                toggleControl = {
                    Icon(
                        imageVector = ToggleChipDefaults.switchIcon(checked = timer),
                        contentDescription = null,
                    )
                },
                modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
    }
}

private const val TIMER_SECONDS = 3
private const val RESULT_VISIBLE_MS = 3_000L
