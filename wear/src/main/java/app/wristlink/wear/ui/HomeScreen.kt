package app.wristlink.wear.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.TitleCard
import app.wristlink.wear.R
import app.wristlink.wear.ams.MediaState
import app.wristlink.wear.ancs.Ancs
import app.wristlink.wear.data.IphoneNotification
import app.wristlink.wear.data.LinkState
import java.util.Date

@Composable
fun HomeScreen(
    state: LinkState,
    notifications: List<IphoneNotification>,
    media: MediaState?,
    artwork: ImageBitmap?,
    companionConnected: Boolean,
    findingIphone: Boolean,
    watchRinging: Boolean,
    healthGranted: Boolean,
    healthBackgroundGranted: Boolean,
    healthPending: Long,
    contactCount: Int,
    lastError: String?,
    permissionsGranted: Boolean,
    hasPairedIphone: Boolean,
    onGrantPermissions: () -> Unit,
    onOpenMedia: () -> Unit,
    onFindIphone: (start: Boolean) -> Unit,
    onStopWatchRinging: () -> Unit,
    onGrantHealth: () -> Unit,
    onGrantHealthBackground: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenCamera: () -> Unit,
    onAction: (uid: Long, actionId: Int) -> Unit,
    onForget: () -> Unit,
) {
    val listState = rememberScalingLazyListState()
    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
    ) {
        ScalingLazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text(stringResource(R.string.app_name)) } }

            if (!permissionsGranted) {
                item {
                    Chip(
                        onClick = onGrantPermissions,
                        label = { Text(stringResource(R.string.grant_permissions)) },
                        secondaryLabel = { Text(stringResource(R.string.grant_permissions_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                item {
                    Chip(
                        onClick = {},
                        label = { Text(state.describe(), maxLines = 2) },
                        colors = if (state is LinkState.Connected) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (watchRinging) {
                item {
                    Chip(
                        onClick = onStopWatchRinging,
                        label = { Text(stringResource(R.string.find_watch_stop)) },
                        secondaryLabel = { Text(stringResource(R.string.find_watch_text), maxLines = 2) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (media != null) {
                item {
                    Chip(
                        onClick = onOpenMedia,
                        icon = {
                            if (artwork != null && media.hasPlayer) {
                                Image(
                                    bitmap = artwork,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(ChipDefaults.LargeIconSize).clip(CircleShape),
                                )
                            } else {
                                Icon(
                                    painterResource(if (media.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                                    contentDescription = null,
                                )
                            }
                        },
                        label = { Text(stringResource(R.string.media_now_playing)) },
                        secondaryLabel = {
                            Text(
                                if (media.hasPlayer) {
                                    listOf(media.title, media.artist).filter { it.isNotBlank() }.joinToString(" · ")
                                } else {
                                    stringResource(R.string.media_nothing_playing)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (contactCount > 0) {
                item {
                    Chip(
                        onClick = onOpenContacts,
                        icon = { Icon(painterResource(R.drawable.ic_contacts), contentDescription = null) },
                        label = { Text(stringResource(R.string.contacts)) },
                        secondaryLabel = { Text(pluralStringResource(R.plurals.contacts_count, contactCount, contactCount)) },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (companionConnected) {
                item {
                    Chip(
                        onClick = onOpenCamera,
                        icon = { Icon(painterResource(R.drawable.ic_camera), contentDescription = null) },
                        label = { Text(stringResource(R.string.camera_remote)) },
                        secondaryLabel = { Text(stringResource(R.string.camera_remote_hint)) },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (state is LinkState.Connected) {
                item {
                    if (companionConnected) {
                        Chip(
                            onClick = { onFindIphone(!findingIphone) },
                            label = {
                                Text(stringResource(if (findingIphone) R.string.find_iphone_stop else R.string.find_iphone))
                            },
                            colors = ChipDefaults.secondaryChipColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Hint(stringResource(R.string.find_iphone_hint))
                    }
                }
            }

            if (permissionsGranted) {
                when {
                    !healthGranted -> item {
                        Chip(
                            onClick = onGrantHealth,
                            label = { Text(stringResource(R.string.health_allow)) },
                            secondaryLabel = { Text(stringResource(R.string.health_allow_hint), maxLines = 2) },
                            colors = ChipDefaults.secondaryChipColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    !healthBackgroundGranted -> item {
                        Chip(
                            onClick = onGrantHealthBackground,
                            label = { Text(stringResource(R.string.health_background)) },
                            secondaryLabel = { Text(stringResource(R.string.health_background_hint), maxLines = 2) },
                            colors = ChipDefaults.secondaryChipColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    else -> item {
                        Hint(
                            if (healthPending > 0) {
                                pluralStringResource(R.plurals.health_pending, healthPending.toInt(), healthPending.toInt())
                            } else {
                                stringResource(R.string.health_synced)
                            },
                        )
                    }
                }
            }

            if (lastError != null) {
                item { Hint(lastError, error = true) }
            }

            if (permissionsGranted && state is LinkState.WaitingForIphone) {
                item { Hint(stringResource(R.string.pairing_hint)) }
            }

            if (state is LinkState.Connected && notifications.isEmpty()) {
                item { Hint(stringResource(R.string.no_notifications)) }
            }

            items(notifications, key = { it.uid }) { n -> NotificationCard(n, onAction) }

            if (hasPairedIphone) {
                item {
                    Chip(
                        onClick = onForget,
                        label = { Text(stringResource(R.string.forget_iphone)) },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String, error: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.caption3,
        color = if (error) MaterialTheme.colors.error else MaterialTheme.colors.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    )
}

@Composable
private fun NotificationCard(n: IphoneNotification, onAction: (Long, Int) -> Unit) {
    var expanded by remember(n.uid) { mutableStateOf(false) }
    val context = LocalContext.current
    TitleCard(
        onClick = { expanded = !expanded },
        title = { Text(n.appName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        time = n.timestampMillis?.let { millis -> { Text(DateFormat.getTimeFormat(context).format(Date(millis))) } },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Text(n.displayTitle, style = MaterialTheme.typography.title3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (n.body.isNotBlank()) {
                Text(n.body, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
            }
            if (expanded && (n.hasPositiveAction || n.hasNegativeAction)) {
                Row(modifier = Modifier.padding(top = 4.dp)) {
                    if (n.hasPositiveAction) {
                        CompactChip(
                            onClick = { onAction(n.uid, Ancs.ACTION_POSITIVE) },
                            label = { Text(n.positiveLabel ?: stringResource(R.string.action_positive)) },
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    if (n.hasNegativeAction) {
                        CompactChip(
                            onClick = { onAction(n.uid, Ancs.ACTION_NEGATIVE) },
                            label = { Text(n.negativeLabel ?: stringResource(R.string.action_negative)) },
                            colors = ChipDefaults.secondaryChipColors(),
                        )
                    }
                }
            }
        }
    }
}
