package com.m57.hermescontrol.assistant.panel

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.assistant.GestureScreen
import com.m57.hermescontrol.ui.common.ExpressiveFilledTonalButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val THUMBNAIL_EDGE_PX = 128

/** Only the button's bounds handle taps. Preview bytes and the sampled thumbnail are never written to disk here. */
@Composable
internal fun PanelScreenShortcut(
    picture: GestureScreen.Picture,
    onAdd: () -> Unit,
) {
    key(picture) {
        val thumbnail by produceState<ImageBitmap?>(null) {
            value = withContext(Dispatchers.Default) { screenThumbnail(picture.bytes) }
        }
        ScreenShortcutButton(thumbnail, onAdd)
    }
}

@Composable
internal fun ScreenShortcutButton(
    thumbnail: ImageBitmap?,
    onAdd: () -> Unit,
) {
    ExpressiveFilledTonalButton(
        onClick = onAdd,
        modifier = Modifier.heightIn(min = 48.dp).testTag("assistant_panel_add_this_screen"),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail,
                contentDescription = null,
                modifier = Modifier.size(28.dp).clip(RoundedCornerShape(4.dp)),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(stringResource(R.string.assistant_panel_add_this_screen))
    }
}

private fun screenThumbnail(bytes: ByteArray): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val edge = maxOf(options.outWidth, options.outHeight)
    if (edge <= 0) return null
    var sample = 1
    while (edge / sample > THUMBNAIL_EDGE_PX) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}
