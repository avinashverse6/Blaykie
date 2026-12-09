package org.blaykie.nativeapp.export

import android.app.Application
import org.blaykie.nativeapp.EvidenceHook

/** A new application process clears only the private share-cache folder. */
class BlaykieApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        EvidenceHook.start(this)
        try { cleanExportCache(cacheDir) } catch (_: Exception) { /* Export reports cleanup failure. */ }
    }
}
