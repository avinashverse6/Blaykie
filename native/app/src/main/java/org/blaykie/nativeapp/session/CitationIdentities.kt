package org.blaykie.nativeapp.session

import org.blaykie.nativeapp.docx.CitationItem

/**
 * Zotero keys are library-local. The session keeps the original item snapshots
 * and library labels. Derive the same document keys in insertion order on live
 * insert, replay and redo, without writing account or group IDs into bookmarks.
 * The first library keeps its old key. A collision uses a local suffix within
 * Word's existing 12-character marker slot. Unlabelled old entries keep their key.
 */
internal class CitationIdentities {
    private val owners = mutableMapOf<String, MutableMap<String, String>>()

    fun resolve(items: List<CitationItem>, libraries: List<String>): List<CitationItem> =
        items.mapIndexed { index, item ->
            val library = libraries.getOrNull(index).orEmpty().ifBlank { "user" }
            val raw = item.key
            if (raw.length != 8) return@mapIndexed item
            val byLibrary = owners.getOrPut(raw) { mutableMapOf() }
            val key = byLibrary.getOrPut(library) {
                if (byLibrary.isEmpty()) raw else {
                    val ordinal = byLibrary.size.toString(36).uppercase()
                    require(ordinal.length <= 3)
                    raw + "L" + ordinal.padStart(3, '0')
                }
            }
            if (key == raw) item else item.copy(key = key)
        }
}

internal fun Session.citationIdentities(): CitationIdentities = CitationIdentities().also { ids ->
    for (op in edits) if (op.type == "citation") ids.resolve(op.items, op.itemLibraries)
}

// Re-imported bookmarks have lost the local library map. Never send an
// alias to Zotero or bind the ambiguous first item to a personal namesake.
private val scopedMarker = Regex("[A-Z0-9]{8}L[A-Z0-9]{3}")
// The home index intentionally stores only raw eight-character Zotero keys.
internal fun originalItemKey(marker: String) = if (scopedMarker.matches(marker)) marker.take(8) else marker

internal fun Set<String>.recoverableKeys(): List<String> {
    val ambiguous = filter(scopedMarker::matches).mapTo(hashSetOf()) { it.take(8) }
    return filterNot { it.take(8) in ambiguous }.sorted()
}

/** A new journal has no owner information for bookmarks already in the source.
 * Reserve those slots on every replay, even after a deletion or Undo. */
internal class ImportedMarkers(markers: Set<String>) {
    private val reserved = markers.groupBy(::originalItemKey).mapValues { it.value.toHashSet() }

    fun allocate(item: CitationItem): CitationItem {
        val raw = originalItemKey(item.key)
        val slots = reserved[raw] ?: return item
        if (raw.length != 8) return item
        // Pick the nth free alias, where n is the session's library ordinal.
        var ordinal = if (item.key == raw) 0 else item.key.takeLast(3).toInt(36)
        for (i in 1 until 36 * 36 * 36) {
            val alias = raw + "L" + i.toString(36).uppercase().padStart(3, '0')
            if (alias !in slots && ordinal-- == 0) return item.copy(key = alias)
        }
        throw org.blaykie.nativeapp.docx.NotEditable("Too many libraries share this reference key.")
    }
}

// A new alias may already be resolved while the imported raw key is missing.
// Check all live markers before asking a personal or group library to fill it.
internal fun org.blaykie.nativeapp.docx.DocxProject.recoverableMissingKeys(): List<String> {
    val missing = missingKeys()
    if (missing.isEmpty()) return emptyList()
    return presentKeys().recoverableKeys().filter { it in missing }
}
