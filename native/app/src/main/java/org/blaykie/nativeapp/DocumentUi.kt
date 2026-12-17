package org.blaykie.nativeapp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.blaykie.nativeapp.document.DocumentView
import org.blaykie.nativeapp.session.EditOperation

internal fun documentTitle(name: String): String =
    if (name.length > 5 && name.endsWith(".docx", ignoreCase = true)) name.dropLast(5) else name

internal data class DocumentMarker(val edited: Boolean = false, val citations: Int = 0)
internal fun documentMarkers(edits: List<EditOperation>): Map<Int, DocumentMarker> =
    edits.groupBy { it.block }.mapValues { (_, operations) ->
        DocumentMarker(operations.any { it.type == "edit" }, operations.count { it.type == "citation" })
    }
internal fun documentCount(count: Int, singular: String): String = "$count ${if (count == 1) singular else singular + "s"}"
internal fun documentSummary(citations: Int, edits: Int): String? = when {
    citations > 0 && edits > 0 -> "${documentCount(citations, "citation")} · ${documentCount(edits, "edit")}"
    citations > 0 -> documentCount(citations, "citation")
    edits > 0 -> documentCount(edits, "edit")
    else -> null
}

// Older documents can contain marked citations even when the current session has none.
internal fun showInlineBibliography(enabled: Boolean, citations: Int, legacyCitations: Int) =
    enabled && (citations > 0 || legacyCitations > 0)

internal fun nextDocumentView(view: DocumentView) = when (view) {
    DocumentView.Mobile -> DocumentView.Print
    DocumentView.Print -> DocumentView.Mobile
}

internal fun showLegacyBanner(count: Int, dismissed: Boolean) = count > 0 && !dismissed
internal fun legacyBannerText(count: Int): String =
    if (count == 1) "1 citation in this file was added by an older version of Blaykie. Its data may be incomplete."
    else "$count citations in this file were added by an older version of Blaykie. Their data may be incomplete."

@Composable
internal fun DocumentTopBar(filename: String, citations: Int, edits: Int, onClose: () -> Unit,
                            onUndo: () -> Unit, onExport: () -> Unit, editing: Boolean,
                            onDone: () -> Unit, onEdit: () -> Unit, onFind: () -> Unit, view: DocumentView,
                            onSwitchView: (DocumentView) -> Unit, canRedo: Boolean, onRedo: () -> Unit,
                            menu: @Composable () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = if (editing) onDone else onClose) {
                if (editing) Icon(Icons.Filled.Check, "Done editing", tint = colors.primary)
                else Icon(painterResource(R.drawable.ic_arrow_back), "Close document")
            }
            if (editing) {
                Spacer(Modifier.weight(1f))
                // Find remains available from Home on narrow screens.
                if (!canRedo || LocalConfiguration.current.screenWidthDp >= 352) {
                    IconButton(onClick = onFind) { Icon(painterResource(R.drawable.ic_search), "Find and replace") }
                }
            } else {
                Column(Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 4.dp)) {
                    Text(documentTitle(filename), style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    documentSummary(citations, edits)?.let { summary ->
                        Text(summary, style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (!editing) IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, "Edit document", tint = colors.primary)
            }
            val target = nextDocumentView(view)
            IconButton(onClick = { onSwitchView(target) }) {
                if (target == DocumentView.Print) {
                    Icon(painterResource(R.drawable.ic_document_outline), "Switch to print view")
                } else {
                    Icon(painterResource(R.drawable.ic_mobile_view), "Switch to mobile view")
                }
            }
            IconButton(onClick = onUndo, enabled = editing || edits > 0) {
                Icon(painterResource(R.drawable.ic_undo), "Undo")
            }
            if (canRedo) IconButton(onClick = onRedo) {
                Icon(painterResource(R.drawable.ic_undo), "Redo", Modifier.graphicsLayer { scaleX = -1f })
            }
            IconButton(onClick = onExport) {
                Icon(painterResource(R.drawable.ic_export_arrow), "Export a copy", tint = colors.primary)
            }
            menu()
        }
    }
    HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
}

// Identity matters when two identical actions happen within the timeout.
internal class CitationNotice(val text: String)

@Composable
internal fun rememberCitationNotice(documentId: String?, error: String): MutableState<CitationNotice?> {
    val notice = remember(documentId) { mutableStateOf<CitationNotice?>(null) }
    val accessibility = LocalAccessibilityManager.current
    val current = notice.value
    LaunchedEffect(current, error) {
        if (current == null) return@LaunchedEffect
        if (error.isEmpty()) {
            delay(accessibility?.calculateRecommendedTimeoutMillis(3_000L, containsText = true) ?: 3_000L)
        }
        if (notice.value === current) notice.value = null
    }
    return notice
}

@Composable
internal fun DocumentSuccessBanner(message: String) {
    DocumentTonalBanner {
        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(message, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun LegacyCitationsBanner(count: Int, onDismiss: () -> Unit) {
    DocumentTonalBanner {
        Text(legacyBannerText(count), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dismiss") }
    }
}

@Composable
internal fun DocumentTonalBanner(content: @Composable RowScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = AppShapes.small, color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
private fun DocumentChip(label: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun DocumentBlock(kind: String, text: String, marker: DocumentMarker?, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val heading = kind.startsWith("heading")
    val dimmed = kind == "table" || kind == "other"
    val border = BorderStroke(if (focused) 2.dp else 1.dp,
        if (focused) MaterialTheme.colorScheme.primary else if (heading) Color.Transparent else MaterialTheme.colorScheme.outline)
    val color = if (heading) Color.Transparent else if (dimmed) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
    val contentColor = if (dimmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    val headingStyle = when (kind.removePrefix("heading").toIntOrNull()) {
        1 -> MaterialTheme.typography.headlineSmall
        2 -> MaterialTheme.typography.titleLarge
        else -> MaterialTheme.typography.titleMedium
    }.copy(fontWeight = FontWeight.Bold)
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = AppShapes.medium, border = border, color = color, contentColor = contentColor,
        interactionSource = interaction) {
        Column(Modifier.padding(if (heading) PaddingValues(horizontal = 4.dp, vertical = 12.dp) else PaddingValues(16.dp))) {
            if (kind == "table") Text("Table", style = MaterialTheme.typography.labelSmall)
            Text(text, style = if (heading) headingStyle else MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 26.sp))
            if (marker?.edited == true || (marker?.citations ?: 0) > 0) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (marker?.edited == true) DocumentChip("Edited")
                    val count = marker?.citations ?: 0
                    if (count > 0) DocumentChip(documentCount(count, "citation"))
                }
            }
        }
    }
}
