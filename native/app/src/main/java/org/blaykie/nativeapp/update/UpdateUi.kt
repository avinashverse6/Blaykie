package org.blaykie.nativeapp.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.blaykie.nativeapp.BuildConfig
import org.blaykie.nativeapp.SettingsCard
import org.blaykie.nativeapp.SettingsDivider
import org.blaykie.nativeapp.SettingsListRow
import org.blaykie.nativeapp.SettingsSectionTitle
import org.blaykie.nativeapp.SettingsSwitchRow
import org.blaykie.nativeapp.appearMotion

internal data class UpdatePresentation(
    val preferences: UpdatePreferences,
    val controller: UpdateController,
    val status: String?,
    val release: ReleaseInfo?,
    val showCard: Boolean,
    val debug: Boolean,
    val debugOverride: ReleaseInfo?,
)

internal fun openRelease(context: Context, url: String?) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeReleaseUrl(url)))) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdateNotice(version: String, url: String?, onLater: () -> Unit, onSkip: () -> Unit) {
    val context = LocalContext.current
    Surface(Modifier.fillMaxWidth().appearMotion(), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Blaykie $version is available", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("You are on ${BuildConfig.VERSION_NAME}.", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { openRelease(context, url) }, shape = CircleShape) { Text("Download") }
                TextButton(onClick = onLater) { Text("Later") }
                TextButton(onClick = onSkip) { Text("Skip this version") }
            }
        }
    }
}

@Composable
internal fun UpdatesGroup(prefs: UpdatePreferences, controller: UpdateController, status: String?, release: ReleaseInfo?, debugOverride: ReleaseInfo?) {
    val context = LocalContext.current
    SettingsSectionTitle("Updates")
    SettingsCard {
        SettingsSwitchRow("Check for updates automatically", "Blaykie asks GitHub for the latest release. Nothing about you or your documents is sent.", prefs.automatic) {
            controller.setAutomatic(it)
        }
        SettingsDivider()
        SettingsListRow("Check for updates", status ?: if (release != null) "Update available: ${release.version}" else "") { controller.checkNow(debugOverride) }
        if (release != null) {
            SettingsDivider()
            SettingsListRow("Update available: ${release.version}") { openRelease(context, release.url) }
        }
    }
}
