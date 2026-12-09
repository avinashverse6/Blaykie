package org.blaykie.nativeapp.citation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.blaykie.nativeapp.LineTextField
import org.blaykie.nativeapp.docx.LocatorLabel

internal val citationLocatorLabels = listOf(LocatorLabel.Page, LocatorLabel.Chapter, LocatorLabel.Paragraph, LocatorLabel.Section)

@Composable
internal fun CitationOptionFields(state: SearchState, controller: CitationSearchController, cslSelected: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (cslSelected) Text("Chapter, section, paragraph, suffix and omit author are available only with APA 7.",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            citationLocatorLabels.forEach { label ->
                FilterChip(selected = state.options.label == label, onClick = { controller.label(label) }, enabled = !cslSelected || label == LocatorLabel.Page,
                    label = { Text(label.title) }, modifier = Modifier.minimumInteractiveComponentSize().height(36.dp), border = if (state.options.label == label) BorderStroke(1.dp, colors.primary) else null,
                    colors = FilterChipDefaults.filterChipColors(containerColor = colors.surfaceVariant,
                        selectedContainerColor = colors.primaryContainer, selectedLabelColor = colors.onPrimaryContainer))
            }
        }
        LineTextField(value = state.page, onValueChange = controller::page,
            label = "Locator", singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LineTextField(value = state.prefix, onValueChange = controller::prefix,
                label = "Prefix", singleLine = true, modifier = Modifier.weight(1f))
            LineTextField(value = state.options.suffix, onValueChange = { value ->
                if (!cslSelected || (state.options.suffix.isNotEmpty() && value.length < state.options.suffix.length)) controller.suffix(value)
            }, enabled = !cslSelected || state.options.suffix.isNotEmpty(),
                label = "Suffix", singleLine = true, modifier = Modifier.weight(1f))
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
