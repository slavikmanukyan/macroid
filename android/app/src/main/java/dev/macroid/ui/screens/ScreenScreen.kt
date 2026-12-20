package dev.macroid.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import dev.macroid.R
import dev.macroid.protocol.ScreenStatus
import dev.macroid.service.ConnectionStatus
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.theme.MacroidSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScreen(
    state: MacroidUiState,
    frameBytes: ByteArray?,
    onBack: () -> Unit
) {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.view_mac_screen)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(MacroidSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
        ) {
            ScreenStatusCard(state)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                val bitmap by produceState<ImageBitmap?>(null, state.screenFrameNonce, frameBytes) {
                    value = withContext(Dispatchers.Default) {
                        frameBytes?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }
                }
                val image = bitmap
                if (image != null && state.screenStatus == ScreenStatus.STREAMING) {
                    Image(
                        bitmap = image,
                        contentDescription = stringResource(R.string.mac_screen_frame),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    Text(
                        text = screenPlaceholder(state),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(MacroidSpacing.card)
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun ScreenStatusCard(state: MacroidUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(MacroidSpacing.card),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            Text(stringResource(R.string.mac_screen_status), style = MaterialTheme.typography.titleMedium)
            Text(
                text = screenStatusText(state),
                style = MaterialTheme.typography.bodyMedium,
                color = if (state.screenStatus == ScreenStatus.PERMISSION_REQUIRED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun screenStatusText(state: MacroidUiState): String {
    if (state.connection != ConnectionStatus.CONNECTED) {
        return stringResource(R.string.mac_screen_disconnected)
    }
    return when (state.screenStatus) {
        ScreenStatus.STREAMING -> stringResource(R.string.mac_screen_streaming)
        ScreenStatus.PERMISSION_REQUIRED -> stringResource(R.string.mac_screen_permission_required)
        ScreenStatus.UNAVAILABLE -> unavailableText(state.screenReason)
        ScreenStatus.ERROR -> stringResource(R.string.mac_screen_error)
        ScreenStatus.STOPPED -> stringResource(R.string.mac_screen_stopped)
        else -> stringResource(R.string.mac_screen_connecting)
    }
}

@Composable
private fun unavailableText(reason: String?): String {
    return if (reason == "disabled_on_host") {
        stringResource(R.string.mac_screen_disabled_on_host)
    } else {
        stringResource(R.string.mac_screen_unavailable)
    }
}

@Composable
private fun screenPlaceholder(state: MacroidUiState): String = screenStatusText(state)
