package org.blaykie.nativeapp.document

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.blaykie.nativeapp.*
import org.blaykie.nativeapp.R
import org.blaykie.nativeapp.update.UpdatePresentation
import org.blaykie.nativeapp.update.UpdateNotice
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Compare calendar dates, not elapsed 24-hour periods (including across DST).
internal fun editedDateLabel(timestamp: Long, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault(),
                             locale: Locale = Locale.getDefault(), is24Hour: Boolean): String {
    fun day(millis: Long): Long {
        val local = Calendar.getInstance(zone).apply { timeInMillis = millis }
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
        }
        return utc.timeInMillis / 86_400_000L
    }
    val days = day(now) - day(timestamp)
    val date = Date(timestamp)
    fun format(pattern: String) = SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(date)
    val label = when (days) {
        0L -> "today"
        1L -> "yesterday"
        in 2L..6L -> format("EEE")
        else -> format("d MMM yyyy")
    }
    val time = format(if (is24Hour) "HH:mm" else "h:mm a").lowercase(locale)
    return "Edited $label, $time"
}
internal data class RecentBoundaries(val today: Long, val yesterday: Long) {
    fun group(time: Long) = when {
        time >= today -> "Today"
        time >= yesterday -> "Yesterday"
        else -> "Earlier"
    }
}

internal fun recentBoundaries(now: Long, zone: TimeZone): RecentBoundaries {
    val day = Calendar.getInstance(zone).apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val today = day.timeInMillis
    day.add(Calendar.DAY_OF_MONTH, -1)
    return RecentBoundaries(today, day.timeInMillis)
}

internal fun matchesDocument(name: String, query: String) = name.contains(query.trim(), ignoreCase = true)

@Composable
private fun StartDocumentRow(icon: Int, label: String, detail: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = action).heightIn(min = 72.dp)
        .padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(Modifier.padding(start = 60.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
}

@Composable
internal fun DocumentsScreen(documents: List<StoredDocument>, message: String, onAdd: () -> Unit,
                             onOpen: (String) -> Unit, onRename: (String, String) -> Unit, onDelete: (String) -> Unit,
                             textSize: TextSize, extraStep: HomeExtraStep? = null, update: UpdatePresentation, onCreate: (String) -> Unit) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    if (creating) {
        val trimmed = title.trim()
        val base = if (trimmed.endsWith(".docx", ignoreCase = true)) trimmed.dropLast(5).trim() else trimmed
        val valid = base.isNotBlank() && base !in setOf(".", "..") && base.none { it == '/' || it == '\\' || it.isISOControl() }
        AlertDialog(onDismissRequest = { creating = false }, title = { Text("New document") },
            text = { OutlinedTextField(title, { title = it.take(100) }, label = { Text("Document name") },
                singleLine = true, suffix = { Text(".docx") }) },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    creating = false
                    onCreate("$base.docx")
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel") } })
    }
    var menu by remember { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val is24Hour = android.text.format.DateFormat.is24HourFormat(context)
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var guide by rememberSaveable { mutableStateOf(false) }
    fun stopSearch() { searching = false; query = "" }
    fun create() { title = ""; creating = true }
    BackHandler(enabled = searching, onBack = ::stopSearch)
    val visible = remember(documents, query) {
        if (query.isBlank()) documents else documents.filter { matchesDocument(it.state.displayName, query) }
    }
    val groups = remember(visible, locale) {
        val boundaries = recentBoundaries(System.currentTimeMillis(), TimeZone.getDefault())
        visible.groupBy { boundaries.group(it.state.lastEditedAtMillis) }
    }
    val colors = MaterialTheme.colorScheme
    val entrances = rememberListEntrances()
    val animateItems = LocalAnimationsEnabled.current
    if (guide) {
        AlertDialog(onDismissRequest = { guide = false },
            title = { Text("Citing with Blaykie") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                VerticalSteps(homeSteps(extraStep, includePreview = extraStep == null))
            } },
            confirmButton = { TextButton(onClick = { guide = false }) { Text("Close") } })
    }
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (searching) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(focus) { focus.requestFocus() }
                IconButton(onClick = ::stopSearch) { Icon(painterResource(R.drawable.ic_arrow_back), "Close search") }
                TextField(query, { query = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                    placeholder = { Text("Search documents", maxLines = 1) },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    colors = TextFieldDefaults.colors(focusedContainerColor = colors.surface, unfocusedContainerColor = colors.surface,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(painterResource(R.drawable.ic_close), "Clear search")
                }
            } else {
                BrandLogo(30)
                Spacer(Modifier.width(12.dp))
                Text("Recent", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { searching = true }) { Icon(painterResource(R.drawable.ic_search), "Search documents") }
                IconButton(onClick = onAdd) { Icon(painterResource(R.drawable.ic_open_folder), "Open Word document") }
                IconButton(onClick = ::create) { Icon(painterResource(R.drawable.ic_new_file), "New document", tint = colors.primary) }
            }
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
        val list = rememberLazyListState()
        LaunchedEffect(query) { if (searching && list.firstVisibleItemIndex > 0) list.scrollToItem(0) }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
            if (message.isNotEmpty()) item {
                AppErrorState(message, Modifier.padding(16.dp).appearMotion())
            }
            if (!searching && update.showCard && update.release != null) item {
                Box(Modifier.padding(16.dp)) {
                    UpdateNotice(update.release.version, update.release.url,
                        onLater = { update.controller.later(update.debug) },
                        onSkip = { update.controller.skip(update.release.version, update.debug) })
                }
            }
            if (visible.isEmpty()) item {
                if (searching) {
                    Text(if (query.isBlank()) "No recent documents" else "No matching documents",
                        Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                } else {
                    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                        StartDocumentRow(R.drawable.ic_document_plus, "Blank document", "Start with an empty page", ::create)
                        StartDocumentRow(R.drawable.ic_open_folder, "Open a Word document", "Choose a .docx file", onAdd)
                        TextButton(onClick = { guide = true }, modifier = Modifier.padding(start = 12.dp, top = 8.dp)) {
                            Text("How to add citations")
                        }
                    }
                }
            }
            groups.forEach { (group, entries) ->
                item(key = "group-$group") {
                    Text(group, Modifier.padding(start = 18.dp, top = 20.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
                }
                items(entries, key = { it.id }) { document ->
                    val state = document.state
                    val date = remember(state.lastEditedAtMillis, locale, is24Hour, group) {
                        editedDateLabel(state.lastEditedAtMillis, locale = locale, is24Hour = is24Hour)
                    }
                    val count = state.citations.size
                    val subtitle = if (group == "Earlier") date else date.substringAfterLast(", ")
                    val placement = if (animateItems) Modifier.animateItem() else Modifier
                    Row(placement.listEntrance(entrances, document.id).fillMaxWidth().padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable { onOpen(document.id) }
                            .heightIn(min = 68.dp).padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_document_outline), null, Modifier.size(26.dp), tint = colors.primary)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(documentTitle(state.displayName), style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(if (count == 0) subtitle else subtitle + "  ·  " + documentCount(count, "citation"),
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                        Box {
                            IconButton(onClick = { menu = document.id }) {
                                Icon(painterResource(R.drawable.ic_more), "Options for " + state.displayName,
                                    tint = colors.onSurfaceVariant)
                            }
                            DropdownMenu(expanded = menu == document.id, onDismissRequest = { menu = null }) {
                                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = null; name = state.displayName; renaming = document.id })
                                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = null; deleting = document.id })
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(start = 60.dp), color = colors.outlineVariant.copy(alpha = .45f))
                }
            }
        }
    }
    documents.firstOrNull { it.id == deleting }?.let { document ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${document.state.displayName}?") },
            text = { Text("This removes Blaykie's working copy and saved citations. Your original file is not touched.") },
            confirmButton = { TextButton(onClick = { deleting = null; onDelete(document.id) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    renaming?.let { id ->
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename document") }, text = {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
        }, confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { renaming = null; onRename(id, name.trim()) }) { Text("Rename") }
        }, dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } })
    }
}
