package org.blaykie.nativeapp.citation.style

import org.blaykie.nativeapp.session.Session
import org.blaykie.nativeapp.citationStylesAvailable

/** Tracks every session and preview host so disabling closes all of them. Main-thread use only. */
internal class CustomStylesGate<H>(private val destroy: (H) -> Unit) {
    var enabled: Boolean = false
        private set
    private val hosts = mutableSetOf<H>()

    fun setEnabled(importsEnabled: Boolean, bundledStylesAvailable: Boolean = false) {
        enabled = citationStylesAvailable(importsEnabled, bundledStylesAvailable)
        if (!enabled) closeAll()
    }
    fun open(factory: () -> H): H? {
        if (!enabled) return null
        return factory().also { hosts.add(it) }
    }
    /** Built-in APA never needs a session host, even when the feature is enabled. */
    fun openForStyle(styleId: String?, factory: () -> H): H? =
        if (styleId == null) null else open(factory)
    /** A different style must never inherit the previous style's session host. */
    fun retainForStyle(host: H?, previous: String?, next: String?): H? {
        if (host == null) return null
        if (next == null || previous != next) {
            close(host)
            return null
        }
        return host
    }
    fun close(host: H) { if (hosts.remove(host)) destroy(host) }
    fun closeAll() {
        val closing = hosts.toList(); hosts.clear()
        closing.forEach(destroy)
    }
}

/** Do not even evaluate the optional factory while the switch is off. */
internal inline fun <T> whenCustomStylesEnabled(enabled: Boolean, factory: () -> T): T? =
    if (enabled) factory() else null

internal fun builtInSession(session: Session): Session = session.copy(
    debugCitationStyleId = null, debugCitationLanguage = "en-US", debugCitationLanguageExplicit = false,
)
