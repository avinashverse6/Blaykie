package org.blaykie.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.blaykie.nativeapp.docx.PageText
import org.blaykie.nativeapp.docx.WordTool
import org.blaykie.nativeapp.render.PageSetup

@Composable
internal fun LayoutPanel(page: PageSetup?, text: PageText, set: (WordTool, String) -> Unit) {
    var edit by rememberSaveable { mutableStateOf<WordTool?>(null) }
    fun layout(value: String) = set(WordTool.Layout, value)
    Row(Modifier.fillMaxWidth()) {
        RibbonRow("Portrait", { layout("portrait") }, Modifier.weight(1f), checked = page?.landscape == false, drill = false)
        RibbonRow("Landscape", { layout("landscape") }, Modifier.weight(1f), checked = page?.landscape == true, drill = false)
    }
    HorizontalDivider()
    val short = page?.let { minOf(it.widthTwips, it.heightTwips) }
    val long = page?.let { maxOf(it.widthTwips, it.heightTwips) }
    Row(Modifier.fillMaxWidth()) {
        RibbonRow("A4", { layout("a4") }, Modifier.weight(1f), checked = short == 11906 && long == 16838, drill = false)
        RibbonRow("Letter", { layout("letter") }, Modifier.weight(1f), checked = short == 12240 && long == 15840, drill = false)
    }
    HorizontalDivider()
    Text("Margins", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
    fun matches(side: Int, edge: Int) = page != null && page.leftTwips == side && page.rightTwips == side &&
        page.topTwips == edge && page.bottomTwips == edge
    RibbonRow("Normal", { layout("normal") }, value = "1 in", checked = matches(1440, 1440), drill = false)
    RibbonRow("Narrow", { layout("narrow") }, value = "0.5 in", checked = matches(720, 720), drill = false)
    RibbonRow("Wide", { layout("wide") }, value = "2 in sides", checked = matches(2880, 1440), drill = false)
    HorizontalDivider()
    RibbonRow("Header", { edit = WordTool.Header })
    RibbonRow("Footer", { edit = WordTool.Footer })
    RibbonRow("Page numbers", { set(WordTool.PageNumber, (!text.numbers).toString()) },
        checked = text.numbers, value = if (text.numbers) "On" else "Off", drill = false)
    Text("Switch to Print view to check the layout.", Modifier.padding(14.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    edit?.let { tool ->
        var value by rememberSaveable(tool) {
            mutableStateOf(if (tool == WordTool.Header) text.header else text.footer)
        }
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(tool.name) },
            text = {
                OutlinedTextField(value, { value = it.take(200) }, singleLine = true,
                    label = { Text("Text on each page") })
            },
            confirmButton = { TextButton(onClick = { edit = null; set(tool, value) }) { Text("Apply") } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("Cancel") } })
    }
}
