package com.streamvault.feature.provider.panel

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.streamvault.core.ui.design.BrowseShapes
import com.streamvault.core.ui.design.LocalAppSpacing
import com.streamvault.core.ui.design.browse.TextSecondary
import com.streamvault.core.ui.design.browse.Surface as SurfaceColor
import com.streamvault.core.ui.design.browse.SurfaceElevated
import com.streamvault.core.ui.design.browse.TextPrimary
import com.streamvault.feature.provider.R
import com.streamvault.feature.provider.setup.ActionButton
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.EnumMap
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class PanelViewModel @Inject constructor(private val manager: PanelSyncManager) : ViewModel() {
    val state: StateFlow<PanelUiState> = manager.state

    init {
        // Enrolls this install on first open; the app keeps syncing in the background afterwards.
        manager.enroll()
    }
}

private const val QR_SIZE = 320

private fun qrBitmap(value: String): Bitmap {
    val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java)
    hints[EncodeHintType.MARGIN] = 4
    val m = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE, hints)
    val px = IntArray(QR_SIZE * QR_SIZE) { i ->
        if (m[i % QR_SIZE, i / QR_SIZE]) AndroidColor.BLACK else AndroidColor.WHITE
    }
    return Bitmap.createBitmap(QR_SIZE, QR_SIZE, Bitmap.Config.ARGB_8888).apply {
        setPixels(px, 0, QR_SIZE, 0, 0, QR_SIZE, QR_SIZE)
    }
}

/** Code + QR activation card. No manual entry: the admin assigns playlists to the code. */
@Composable
fun PanelActivationContent(
    modifier: Modifier = Modifier,
    onDone: () -> Unit = {},
    viewModel: PanelViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val active = state.status == PanelUiStatus.ACTIVE && state.providerCount > 0
    LaunchedEffect(active) { if (active) runCatching { focus.requestFocus() } }

    val statusText = when (state.status) {
        PanelUiStatus.STARTING -> stringResource(R.string.panel_status_starting)
        PanelUiStatus.WAITING -> stringResource(R.string.panel_status_waiting)
        PanelUiStatus.ACTIVE -> if (state.providerCount > 0) {
            stringResource(R.string.panel_status_active)
        } else {
            stringResource(R.string.panel_status_waiting)
        }
        PanelUiStatus.STOPPED -> stringResource(R.string.panel_status_stopped)
        PanelUiStatus.OFFLINE -> stringResource(R.string.panel_status_offline)
        PanelUiStatus.ERROR -> stringResource(R.string.panel_status_error)
    }
    val qr = remember(state.displayCode) {
        state.displayCode.takeIf { it.isNotEmpty() }?.let { qrBitmap(it.replace("-", "")).asImageBitmap() }
    }

    val spacing = LocalAppSpacing.current
    Column(
        modifier = modifier
            .background(SurfaceColor.copy(alpha = 0.92f), BrowseShapes.Panel)
            .verticalScroll(rememberScrollState())
            .padding(spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.sm)
    ) {
        Text(stringResource(R.string.panel_title), style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
        Text(
            stringResource(R.string.panel_body),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
        Text(
            text = state.displayCode.ifEmpty { "\u2026" },
            style = MaterialTheme.typography.displaySmall.copy(
                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold
            ),
            color = TextPrimary
        )
        qr?.let {
            Image(
                bitmap = it,
                contentDescription = stringResource(R.string.panel_qr_description),
                modifier = Modifier
                    .widthIn(max = spacing.channelListOverlayWidth / 2)
                    .fillMaxWidth(0.6f)
                    .aspectRatio(1f)
                    .background(SurfaceElevated, BrowseShapes.Artwork)
                    .padding(spacing.xs)
            )
        }
        Text(statusText, style = MaterialTheme.typography.bodyLarge, color = TextPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(spacing.xs))
        if (active) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().focusRequester(focus)) {
                ActionButton(text = stringResource(R.string.panel_continue), onClick = onDone)
            }
        }
    }
}
