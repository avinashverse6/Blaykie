package org.blaykie.nativeapp.session

import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable internal data class ExportRevision(val sourceName: String, val operations: List<String>)

// Runtime style selection may differ intentionally. Never export an unapplied draft.
internal fun Session.matchesExport(request: Session): Boolean =
    sourceName == request.sourceName && uri == request.uri &&
        draft == null && request.draft == null &&
        bibliography == request.bibliography && edits == request.edits

internal fun unexportedCount(current: List<String>, exported: List<String>): Int {
    var common = 0
    while (common < current.size && common < exported.size && current[common] == exported[common]) common++
    return current.size + exported.size - 2 * common
}

private const val HEX = "0123456789abcdef"

// Keep the original SHA-256 format so existing export markers remain valid.
internal fun Json.fingerprints(session: Session): List<String> {
    val digest = MessageDigest.getInstance("SHA-256")
    return session.edits.map { edit ->
        val bytes = digest.digest(encodeToString(edit).toByteArray(Charsets.UTF_8))
        buildString(64) {
            for (byte in bytes) {
                val value = byte.toInt() and 255
                append(HEX[value ushr 4])
                append(HEX[value and 15])
            }
        }
    }
}
