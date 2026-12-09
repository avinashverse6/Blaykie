package org.blaykie.nativeapp.citation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.blaykie.nativeapp.docx.LocatorLabel

internal val citationLocatorLabels = listOf(LocatorLabel.Page, LocatorLabel.Chapter, LocatorLabel.Paragraph, LocatorLabel.Section)

@Composable
internal fun CitationOptionFields(state: SearchState, controller: CitationSearchController, cslSelected: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.surfaceVariant, unfocusedContainerColor = colors.surfaceVariant,
        focusedBorderColor = colors.primary, unfocusedBorderColor = colors.outline, focusedLabelColor = colors.primary)
    val fieldShape = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (cslSelected) Text("Chapter, section, paragraph, suffix and omit author are available only with APA 7.",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            citationLocatorLabels.forEach { label ->
                FilterChip(selected = state.options.label == label, onClick = { controller.label(label) }, enabled = !cslSelected || label == LocatorLabel.Page,
                    label = { Text(label.title) }, modifier = Modifier.heightIn(min = 48.dp), border = if (state.options.label == label) BorderStroke(1.dp, colors.primary) else null,
                    colors = FilterChipDefaults.filterChipColors(containerColor = colors.surfaceVariant,
                        selectedContainerColor = colors.primaryContainer, selectedLabelColor = colors.onPrimaryContainer))
            }
        }
        OutlinedTextField(value = state.page, onValueChange = controller::page,
            label = { Text("Locator") }, singleLine = true, shape = fieldShape, colors = fieldColors,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = state.prefix, onValueChange = controller::prefix,
                label = { Text("Prefix") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
            OutlinedTextField(value = state.options.suffix, onValueChange = { value ->
                if (!cslSelected || (state.options.suffix.isNotEmpty() && value.length < state.options.suffix.length)) controller.suffix(value)
            }, enabled = !cslSelected || state.options.suffix.isNotEmpty(),
                label = { Text("Suffix") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
        }
        // Narrative citations never use omit-author; preserve the existing rule.
        if (state.style == "parenthetical") Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(value = state.options.omitAuthor, enabled = !cslSelected || state.options.omitAuthor, role = Role.Switch, onValueChange = controller::omitAuthor),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Omit author", Modifier.weight(1f))
                Switch(checked = state.options.omitAuthor, enabled = !cslSelected || state.options.omitAuthor, onCheckedChange = null)
            }
            Text("Use this when your sentence already names the author. It shows only the year, like (2020).",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}
