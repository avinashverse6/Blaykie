package org.blaykie.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ParagraphEditorTopBar(block: Int?, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Paragraph ${block ?: ""}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text("Done") }
    }
}

@Composable
internal fun ParagraphEditorActions(onFormat: () -> Unit, onInsert: () -> Unit, onUndo: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = onInsert, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            shape = CircleShape, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(painterResource(R.drawable.ic_insert_citation), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Cite", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onFormat, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Format") }
        TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) { Text("Undo") }
    }
}

/** Compact bar for in-place paragraph editing. Cite opens the sheet at the cursor, Undo
 * reverts the last applied edit exactly like the editor's Undo, and the check finishes
 * through the same operation as the editor's Done. */
@Composable
internal fun ParagraphEditBar(onFormat: () -> Unit, onCite: () -> Unit, onUndo: () -> Unit, onDone: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = onCite, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = CircleShape, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(painterResource(R.drawable.ic_insert_citation), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Cite", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onFormat, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Format") }
            TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) { Text("Undo") }
            TextButton(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)) {
                Icon(Icons.Filled.Check, contentDescription = "Done editing", modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Compact bar for a tapped Print paragraph: Cite opens the sheet at the paragraph's end,
 * and editing switches to the Mobile view already in edit mode. */
@Composable
internal fun PrintParagraphBar(onCite: () -> Unit, onEditInMobile: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = onCite, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = CircleShape, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(painterResource(R.drawable.ic_insert_citation), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Cite", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onEditInMobile, modifier = Modifier.heightIn(min = 48.dp)) { Text("Edit in Mobile view") }
        }
    }
}
