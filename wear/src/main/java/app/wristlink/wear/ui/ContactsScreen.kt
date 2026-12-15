package app.wristlink.wear.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import app.wristlink.wear.R
import app.wristlink.wear.contacts.Contact

@Composable
fun ContactsScreen(contacts: List<Contact>, onOpen: (index: Int) -> Unit) {
    val listState = rememberScalingLazyListState()
    Scaffold(positionIndicator = { PositionIndicator(scalingLazyListState = listState) }) {
        ScalingLazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text(stringResource(R.string.contacts)) } }
            itemsIndexed(contacts) { index, contact ->
                Chip(
                    onClick = { onOpen(index) },
                    label = { Text(contact.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = contact.phones.firstOrNull()?.let { phone ->
                        { Text(phone.number, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    },
                    colors = ChipDefaults.secondaryChipColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** [onDial] is null when the watch cannot place calls itself. */
@Composable
fun ContactDetailScreen(contact: Contact?, onDial: ((String) -> Unit)?) {
    val listState = rememberScalingLazyListState()
    Scaffold(positionIndicator = { PositionIndicator(scalingLazyListState = listState) }) {
        ScalingLazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            if (contact == null) return@ScalingLazyColumn
            item { ListHeader { Text(contact.name, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
            if (contact.phones.isEmpty()) {
                item { Text(stringResource(R.string.contacts_no_phone)) }
            }
            contact.phones.forEach { phone ->
                item {
                    Chip(
                        onClick = { onDial?.invoke(phone.number) },
                        enabled = onDial != null,
                        label = { Text(phone.number, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = phone.label.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (onDial != null && contact.phones.isNotEmpty()) {
                item { Text(stringResource(R.string.contacts_call_hint)) }
            }
        }
    }
}
