package org.blaykie.nativeapp

import android.content.Context

/** Debug implementation lives exclusively in the debug source set. */
internal object EvidenceHook {
    private val bridge by lazy {
        if (!BuildConfig.DEBUG) null else runCatching {
            Class.forName("org.blaykie.nativeapp.debugdiag.EvidenceLog")
        }.getOrNull()
    }
    fun start(context: Context) { runCatching { bridge?.getMethod("start", Context::class.java)?.invoke(null, context.applicationContext) } }
    fun event(name: String) { runCatching { bridge?.getMethod("event", String::class.java)?.invoke(null, name) } }
}
