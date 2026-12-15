package app.wristlink.wear.ui

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactButton
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import app.wristlink.wear.R
import app.wristlink.wear.ams.Ams
import app.wristlink.wear.ams.MediaState
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/** Rotary distance (bezel / crown) that counts as one volume step. */
private const val ROTARY_STEP_PX = 48f

@Composable
fun NowPlayingScreen(media: MediaState?, artwork: ImageBitmap?, onCommand: (Int) -> Unit) {
    val focusRequester = remember { FocusRequester() }
    var rotary by remember { mutableFloatStateOf(0f) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1_000)
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            // Turning the bezel or crown changes the iPhone's volume.
            .onRotaryScrollEvent { event ->
                rotary += event.verticalScrollPixels
                if (abs(rotary) >= ROTARY_STEP_PX) {
                    onCommand(if (rotary > 0) Ams.CMD_VOLUME_UP else Ams.CMD_VOLUME_DOWN)
                    rotary = 0f
                }
                true
            }
            .focusRequester(focusRequester)
            .focusable(),
    ) {
        if (artwork != null && media?.hasPlayer == true) {
            Image(
                bitmap = artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(0.55f),
            )
            // Darken towards the middle so the text and buttons stay readable.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Black.copy(alpha = 0.35f)))),
            )
        }
        when {
            media == null -> Message(stringResource(R.string.media_unavailable))
            !media.hasPlayer -> Message(stringResource(R.string.media_nothing_playing))
            else -> Player(media, now, onCommand)
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text = text,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colors.onSurfaceVariant,
        modifier = Modifier.padding(24.dp),
    )
}

@Composable
private fun Player(media: MediaState, now: Long, onCommand: (Int) -> Unit) {
    // Before the iPhone lists supported commands, assume all are available.
    fun enabled(command: Int) = media.supportedCommands.isEmpty() || media.supports(command)

    val duration = media.durationSeconds
    if (duration != null && duration > 0f) {
        CircularProgressIndicator(
            progress = media.positionAt(now) / duration,
            strokeWidth = 4.dp,
            modifier = Modifier.fillMaxSize().padding(2.dp),
        )
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 26.dp),
    ) {
        Text(
            media.playerName,
            style = MaterialTheme.typography.caption2,
            color = MaterialTheme.colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            media.title.ifBlank { "—" },
            style = MaterialTheme.typography.title3,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (media.artist.isNotBlank()) {
            Text(
                media.artist,
                style = MaterialTheme.typography.body2,
                color = MaterialTheme.colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { onCommand(Ams.CMD_PREVIOUS_TRACK) },
                enabled = enabled(Ams.CMD_PREVIOUS_TRACK),
                colors = ButtonDefaults.secondaryButtonColors(),
                modifier = Modifier.size(ButtonDefaults.SmallButtonSize),
            ) { Icon(painterResource(R.drawable.ic_skip_previous), stringResource(R.string.media_previous)) }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { onCommand(Ams.CMD_TOGGLE_PLAY_PAUSE) },
                enabled = enabled(Ams.CMD_TOGGLE_PLAY_PAUSE),
                modifier = Modifier.size(ButtonDefaults.DefaultButtonSize),
            ) {
                if (media.isPlaying) {
                    Icon(painterResource(R.drawable.ic_pause), stringResource(R.string.media_pause))
                } else {
                    Icon(painterResource(R.drawable.ic_play), stringResource(R.string.media_play))
                }
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { onCommand(Ams.CMD_NEXT_TRACK) },
                enabled = enabled(Ams.CMD_NEXT_TRACK),
                colors = ButtonDefaults.secondaryButtonColors(),
                modifier = Modifier.size(ButtonDefaults.SmallButtonSize),
            ) { Icon(painterResource(R.drawable.ic_skip_next), stringResource(R.string.media_next)) }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            CompactButton(
                onClick = { onCommand(Ams.CMD_VOLUME_DOWN) },
                enabled = enabled(Ams.CMD_VOLUME_DOWN),
                colors = ButtonDefaults.secondaryButtonColors(),
            ) { Icon(painterResource(R.drawable.ic_volume_down), stringResource(R.string.media_volume_down)) }
            Text(
                media.volume?.let { "${(it * 100).roundToInt()}%" } ?: stringResource(R.string.media_volume),
                style = MaterialTheme.typography.caption2,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(44.dp),
            )
            CompactButton(
                onClick = { onCommand(Ams.CMD_VOLUME_UP) },
                enabled = enabled(Ams.CMD_VOLUME_UP),
                colors = ButtonDefaults.secondaryButtonColors(),
            ) { Icon(painterResource(R.drawable.ic_volume_up), stringResource(R.string.media_volume_up)) }
        }
    }
}
