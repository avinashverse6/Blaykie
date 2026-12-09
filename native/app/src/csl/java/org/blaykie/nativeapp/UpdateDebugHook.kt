package org.blaykie.nativeapp

import org.blaykie.nativeapp.update.UpdateDebugExtension

internal object UpdateDebugHook {
    val extension: UpdateDebugExtension? by lazy {
        if (!BuildConfig.DEBUG) null else runCatching {
            Class.forName("org.blaykie.nativeapp.debugupdate.DebugUpdateExtension")
                .getField("INSTANCE").get(null) as UpdateDebugExtension
        }.getOrNull()
    }
}
