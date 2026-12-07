package org.blaykie.nativeapp.debugupdate

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.blaykie.nativeapp.BuildConfig
import org.blaykie.nativeapp.SettingsCard
import org.blaykie.nativeapp.SettingsSwitchRow
import org.blaykie.nativeapp.update.RELEASES_URL
import org.blaykie.nativeapp.update.ReleaseInfo
import org.blaykie.nativeapp.update.UpdateDebugExtension

internal object DebugUpdateExtension : UpdateDebugExtension {
    private val mutable = MutableStateFlow<ReleaseInfo?>(null)
    override val overrideRelease: StateFlow<ReleaseInfo?> = mutable
    @Composable override fun VersionSection() {
        var taps by rememberSaveable { mutableIntStateOf(0) }
        val enabled by mutable.collectAsState()
        Column(Modifier.fillMaxWidth()) {
            Text("Version ${BuildConfig.VERSION_NAME}", Modifier.clickable { taps++ },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (taps >= 7) SettingsCard {
                SettingsSwitchRow("Pretend an update exists", "", enabled != null) { on ->
                    mutable.value = if (on) ReleaseInfo("99.0.0", RELEASES_URL, "Debug", "") else null
                }
            }
        }
    }
}
