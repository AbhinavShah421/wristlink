package app.wristlink.wear.ui

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.wristlink.wear.ams.TrackArtwork

/** Decodes the cover JPEG once per album; null if there is none or it is not a valid image. */
@Composable
fun rememberArtwork(artwork: TrackArtwork?): ImageBitmap? = remember(artwork) {
    artwork?.let { a ->
        runCatching { BitmapFactory.decodeByteArray(a.jpeg, 0, a.jpeg.size)?.asImageBitmap() }.getOrNull()
    }
}
