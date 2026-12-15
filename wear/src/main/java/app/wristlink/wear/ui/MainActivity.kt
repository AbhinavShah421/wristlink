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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import app.wristlink.wear.WristlinkApp
import app.wristlink.wear.data.LinkState
import app.wristlink.wear.health.HealthRecorder
import app.wristlink.wear.service.LinkService
import app.wristlink.wear.service.Permissions
import kotlinx.coroutines.launch

private const val ROUTE_HOME = "home"
private const val ROUTE_MEDIA = "media"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as WristlinkApp
        setContent {
            MaterialTheme {
                val state by app.store.state.collectAsState()
                val notifications by app.store.notifications.collectAsState()
                val media by app.store.media.collectAsState()
                val companionConnected by app.store.companionConnected.collectAsState()
                val findingIphone by app.store.findingIphone.collectAsState()
                val watchRinging by app.store.watchRinging.collectAsState()
                val healthPending by app.store.healthPending.collectAsState()
                var healthGranted by remember { mutableStateOf(HealthRecorder.granted(this)) }
                var healthBackgroundGranted by remember { mutableStateOf(HealthRecorder.backgroundGranted(this)) }
                val uiScope = rememberCoroutineScope()
                val healthLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) {
                    healthGranted = HealthRecorder.granted(this@MainActivity)
                    healthBackgroundGranted = HealthRecorder.backgroundGranted(this@MainActivity)
                    if (healthGranted) uiScope.launch { HealthRecorder.register(this@MainActivity) }
                }
                val lastError by app.store.lastError.collectAsState()
                val navController = rememberSwipeDismissableNavController()
                var granted by remember { mutableStateOf(Permissions.bluetoothGranted(this)) }
                val launcher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) { granted = Permissions.bluetoothGranted(this@MainActivity) }

                LaunchedEffect(granted) {
                    if (granted) LinkService.start(this@MainActivity)
                }

                SwipeDismissableNavHost(navController = navController, startDestination = ROUTE_HOME) {
                    composable(ROUTE_HOME) {
                        HomeScreen(
                            state = state,
                            notifications = notifications,
                            media = media,
                            companionConnected = companionConnected,
                            findingIphone = findingIphone,
                            watchRinging = watchRinging,
                            healthGranted = healthGranted,
                            healthBackgroundGranted = healthBackgroundGranted,
                            healthPending = healthPending,
                            lastError = lastError,
                            permissionsGranted = granted,
                            hasPairedIphone = state is LinkState.Connected || app.link.savedIphoneAddress != null,
                            onGrantPermissions = { launcher.launch(Permissions.required()) },
                            onOpenMedia = { navController.navigate(ROUTE_MEDIA) },
                            onFindIphone = app.link::findIphone,
                            onStopWatchRinging = app.link::stopWatchRinging,
                            onGrantHealth = { healthLauncher.launch(HealthRecorder.permissions) },
                            onGrantHealthBackground = {
                                HealthRecorder.backgroundPermission?.let { healthLauncher.launch(arrayOf(it)) }
                            },
                            onAction = app.link::performAction,
                            onForget = app.link::forget,
                        )
                    }
                    composable(ROUTE_MEDIA) {
                        NowPlayingScreen(media = media, onCommand = app.link::sendMediaCommand)
                    }
                }
            }
        }
    }
}
