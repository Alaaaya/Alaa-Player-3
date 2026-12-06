package com.streamvault.feature.settings.presentation

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.streamvault.core.ui.components.dialogs.PremiumDialog
import com.streamvault.core.ui.components.dialogs.PremiumDialogFooterButton
import com.streamvault.feature.settings.R
import com.streamvault.feature.settings.adhan.*

/** Self-contained section; no startup permission dialogs or audio preview. */
@Composable
fun SettingsAdhanSection() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(AdhanSettings.enabled(context)) }
    var voice by remember { mutableIntStateOf(AdhanSettings.voice(context)) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var showVoices by rememberSaveable { mutableStateOf(false) }
    var showCredits by rememberSaveable { mutableStateOf(false) }
    var awaitingEnable by rememberSaveable { mutableStateOf(false) }

    fun completeEnable() {
        val allowed = AdhanSettings.notificationsAllowed(context) && AdhanSettings.exactAllowed(context)
        denied = !allowed
        if (allowed) {
            AdhanSettings.setEnabled(context, true)
            enabled = true
            PrayerTimes.refresh(context) {}
        }
        awaitingEnable = false
    }
    val exactLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (awaitingEnable) completeEnable()
    }
    fun requestExactOrEnable() {
        if (!AdhanSettings.exactAllowed(context) && Build.VERSION.SDK_INT >= 31) {
            try {
                exactLauncher.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + context.packageName)))
            } catch (_: Exception) { denied = true; awaitingEnable = false }
        } else completeEnable()
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (awaitingEnable && granted) requestExactOrEnable()
        else { denied = true; awaitingEnable = false }
    }
    Column {
        SwitchSettingsRow(
            label = stringResource(R.string.adhan_title),
            value = stringResource(if (denied || (enabled &&
                (!AdhanSettings.notificationsAllowed(context) || !AdhanSettings.exactAllowed(context))))
                R.string.adhan_permission else R.string.adhan_source),
            checked = enabled,
            onCheckedChange = { selected ->
                if (!selected) {
                    awaitingEnable = false
                    enabled = false
                    denied = false
                    AdhanSettings.setEnabled(context, false)
                } else {
                    awaitingEnable = true
                    if (Build.VERSION.SDK_INT >= 33 && !AdhanSettings.notificationsAllowed(context)) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else requestExactOrEnable()
                }
            })
        ClickableSettingsRow(label = stringResource(R.string.adhan_voice),
            value = stringResource(R.string.adhan_voice_number, voice + 1),
            onClick = { showVoices = true })
        ClickableSettingsRow(label = stringResource(R.string.adhan_credits),
            value = "Wikimedia Commons", onClick = { showCredits = true })
    }
    if (showVoices) PremiumDialog(title = stringResource(R.string.adhan_voice),
        onDismissRequest = { showVoices = false },
        content = {
            Column {
                AdhanVoices.assets.indices.forEach { index ->
                    SwitchSettingsRow(label = stringResource(R.string.adhan_voice_number, index + 1),
                        value = "", checked = voice == index, onCheckedChange = {
                            AdhanSettings.setVoice(context, index)
                            voice = index
                            showVoices = false
                        })
                }
            }
        }, footer = {
            PremiumDialogFooterButton(label = stringResource(R.string.settings_cancel),
                onClick = { showVoices = false })
        })
    if (showCredits) PremiumDialog(title = stringResource(R.string.adhan_credits),
        onDismissRequest = { showCredits = false }, content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ClickableSettingsRow(label = stringResource(R.string.adhan_mawaqit),
                    value = AdhanSettings.mosqueUrl(context), onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AdhanSettings.mosqueUrl(context)))) }
                    })
                AdhanAudioCredits.entries.forEachIndexed { index, entry ->
                    ClickableSettingsRow(label = stringResource(R.string.adhan_voice_number, index + 1),
                        value = entry.attribution + (if (index == 2) "\n" + stringResource(R.string.adhan_recited_uploaded, "Aaqib Azeez", "Atcovi") else "") +
                            "\n" + stringResource(R.string.adhan_modified) + " · MP3 · mono · " + (if (index == 0) "22.05" else "44.1") + " kHz · " +
                            (if (index == 0) "48" else "64") + " kbps" + (if (index == 3) " · +8 dB" else ""), onClick = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(entry.source))) }
                        })
                    ClickableSettingsRow(label = entry.license, value = entry.licenseUrl,
                        onClick = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(entry.licenseUrl))) }
                        })
                }
            }
        }, footer = {
            PremiumDialogFooterButton(label = stringResource(R.string.settings_cancel),
                onClick = { showCredits = false })
        })
}
