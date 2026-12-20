package org.blaykie.nativeapp.export

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.blaykie.nativeapp.R
import org.blaykie.nativeapp.docx.DocxProject
import org.blaykie.nativeapp.documentCount

private data class ExportSummary(val references: Int, val heading: Boolean, val tracked: Boolean, val zotero: Boolean)

internal val ExportState.canShare: Boolean get() = phase == ExportPhase.DONE && shareFile != null

@Composable
internal fun ExportScreen(project: DocxProject, state: ExportState, controller: ExportController, onExport: () -> Unit, onClose: () -> Unit, onAddKey: () -> Unit, onShare: () -> Unit, onOpen: () -> Unit) {
    val idle = state.phase == ExportPhase.IDLE || state.phase == ExportPhase.DONE
    val exported = state.canShare
    val (removed, added) = project.editSummary()
    val citationCount = remember(project) { project.citations().size }
    // Inspect a stable snapshot once per visit, independent of line-spacing changes.
    val summary by produceState<ExportSummary?>(null, project) {
        val snapshot = project.copyForBibliographyPreview()
        value = withContext(Dispatchers.Default) {
            ExportSummary(snapshot.presentKeys().size,
                !snapshot.hasBlaykieBibliography() && snapshot.existingReferenceHeadings().isNotEmpty(),
                snapshot.hasTrackedChanges(), snapshot.hasZoteroFields())
        }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(state.message) {
        if (state.message.isNotEmpty()) scroll.scrollTo(0)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val footerLimit = maxHeight * 0.5f
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, enabled = idle, modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                }
                Text("Export a DOCX copy", style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.message.isNotEmpty() && state.phase != ExportPhase.FALLBACK) {
                    Text(if (state.message == "Zotero error: 404") "User ID not found. Check your Zotero User ID." else state.message,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                }
                if (!idle && state.phase != ExportPhase.FALLBACK) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.phase == ExportPhase.PREPARING) TextButton(onClick = controller::cancelLookup) { Text("Cancel lookup") }
                if (state.needsKey) OutlinedButton(onClick = onAddKey) { Text("Add Zotero key") }
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(documentCount(citationCount, "citation") + " added", style = MaterialTheme.typography.titleSmall)
                        Text(summary?.let { documentCount(it.references, "reference") + " in the document" } ?: "Checking references…",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (removed != 0 || added != 0) {
                            Text(documentCount(added, "character") + " added · " + documentCount(removed, "character") + " removed",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (summary?.heading == true) ExportNote("This document already has a References heading. Check for duplicate lists after export.")
                if (summary?.tracked == true) ExportNote("The file has tracked changes. Citations are inserted as normal text.")
                if (summary?.zotero == true) ExportNote("Zotero plugin citations are left untouched.")
                if (state.omitted > 0) ExportNote("References not found: ${state.omitted}")
                Text("References line spacing", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                Column(Modifier.selectableGroup()) {
                    HorizontalDivider()
                    listOf("match" to "Like my document", "1.5" to "1.5 lines", "double" to "Double").forEach { (value, label) ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = state.line == value,
                            enabled = idle, role = Role.RadioButton, onClick = { controller.setLine(value) }).padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(label, modifier = Modifier.weight(1f))
                            if (state.line == value) Icon(Icons.Filled.Check, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        }
                        HorizontalDivider()
                    }
                }
                PlatformExportHook.Summary(state)
                Spacer(Modifier.height(4.dp))
            }
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().heightIn(max = footerLimit).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (exported) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onShare, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Share") }
                        OutlinedButton(onClick = onOpen, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Open") }
                    }
                    state.shareFile?.let { file ->
                        org.blaykie.nativeapp.render.PdfAction(file, controller::message)
                    }
                    TextButton(onClick = onExport, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Export again") }
                } else {
                    Button(enabled = idle, onClick = onExport, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Export now") }
                }
            }
        }
    }
    if (state.phase == ExportPhase.REVIEW) {
        AlertDialog(
            onDismissRequest = { controller.resolveMissing(false) },
            title = { Text("Export with unmatched references?") },
            text = { Text("Could not match " + documentCount(state.omitted, "reference") +
                " to a unique source. The bibliography may be incomplete or out of date. Cancel to check your library or reopen the original session.") },
            confirmButton = { TextButton(onClick = { controller.resolveMissing(true) }) { Text("Export anyway") } },
            dismissButton = { TextButton(onClick = { controller.resolveMissing(false) }) { Text("Cancel") } },
        )
    }
    PlatformExportHook.Fallback(state, controller::fallbackToApa, controller::cancelFallback)
}

@Composable
private fun ExportNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
