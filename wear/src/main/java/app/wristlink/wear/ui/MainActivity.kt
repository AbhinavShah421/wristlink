package app.wristlink.wear.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.wear.compose.material.MaterialTheme
import app.wristlink.wear.WristlinkApp
import app.wristlink.wear.data.LinkState
import app.wristlink.wear.service.LinkService
import app.wristlink.wear.service.Permissions

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as WristlinkApp
        setContent {
            MaterialTheme {
                val state by app.store.state.collectAsState()
                val notifications by app.store.notifications.collectAsState()
                val lastError by app.store.lastError.collectAsState()
                var granted by remember { mutableStateOf(Permissions.bluetoothGranted(this)) }
                val launcher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) { granted = Permissions.bluetoothGranted(this@MainActivity) }

                LaunchedEffect(granted) {
                    if (granted) LinkService.start(this@MainActivity)
                }

                HomeScreen(
                    state = state,
                    notifications = notifications,
                    lastError = lastError,
                    permissionsGranted = granted,
                    hasPairedIphone = state is LinkState.Connected || app.link.savedIphoneAddress != null,
                    onGrantPermissions = { launcher.launch(Permissions.required()) },
                    onAction = app.link::performAction,
                    onForget = app.link::forget,
                )
            }
        }
    }
}
