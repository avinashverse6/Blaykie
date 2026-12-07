package org.blaykie.nativeapp.update

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.blaykie.nativeapp.BuildConfig
import org.blaykie.nativeapp.SettingsStore

/** Implementations of the optional version override live only in debug sources. */
internal interface UpdateDebugExtension {
    val overrideRelease: StateFlow<ReleaseInfo?>
    @Composable fun VersionSection()
}

internal class UpdateController(private val store: SettingsStore) : ViewModel() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client = UpdateClient(statusLog = { Log.i("BlaykieUpdate", it.toString()) })
    private var autoJob: Job? = null
    private var manualJob: Job? = null
    private val mutableStatus = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = mutableStatus
    private val mutableDebugSkipped = MutableStateFlow(false)
    val debugSkipped: StateFlow<Boolean> = mutableDebugSkipped
    private val mutableDebugLater = MutableStateFlow(false)
    val debugLater: StateFlow<Boolean> = mutableDebugLater

    fun resetDebug() { mutableDebugSkipped.value = false; mutableDebugLater.value = false }
    fun skip(version: String, debug: Boolean) {
        if (debug) mutableDebugSkipped.value = true else scope.launch { store.skipUpdate(version) }
    }
    fun later(debug: Boolean) {
        if (debug) mutableDebugLater.value = true else scope.launch { store.laterUpdate(System.currentTimeMillis()) }
    }
    fun setAutomatic(enabled: Boolean) {
        if (!enabled) cancelAutomatic()
        scope.launch { store.setUpdateAutomatic(enabled) }
    }
    fun checkAutomatic() {
        if (autoJob?.isActive == true || manualJob?.isActive == true) return
        autoJob = scope.launch { check(manual = false) }
    }
    fun cancelAutomatic() { autoJob?.cancel(); autoJob = null }
    fun cancelAll() { cancelAutomatic(); manualJob?.cancel(); manualJob = null }
    fun checkNow(override: ReleaseInfo?) {
        if (override != null) { mutableStatus.value = checkNowMessage(override, BuildConfig.VERSION_NAME); return }
        cancelAutomatic()
        if (manualJob?.isActive == true) return
        manualJob = scope.launch { check(manual = true) }
    }
    private suspend fun check(manual: Boolean) {
        val now = System.currentTimeMillis()
        if (!store.claimUpdateCheck(now, manual)) return
        var completed = false
        try {
            val release = withContext(Dispatchers.IO) { client.fetchCancellable() }
            if (release != null) store.saveUpdateRelease(release, now)
            if (manual || release != null) mutableStatus.value = checkNowMessage(release, BuildConfig.VERSION_NAME)
            completed = true
        } finally {
            if (!completed && !manual) withContext(NonCancellable) { store.releaseUpdateClaim(now) }
        }
    }
    override fun onCleared() { client.cancel(); scope.cancel() }
    class Factory(private val store: SettingsStore) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = UpdateController(store) as T
    }
}
