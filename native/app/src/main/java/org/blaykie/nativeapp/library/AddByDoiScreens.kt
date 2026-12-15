package org.blaykie.nativeapp.library

import org.blaykie.nativeapp.cardBorder
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.blaykie.nativeapp.pressFeedback
import org.blaykie.nativeapp.expandMotion
import org.blaykie.nativeapp.animatedChevron
import androidx.compose.ui.draw.rotate
import org.blaykie.nativeapp.AppPrimaryButton
import org.blaykie.nativeapp.BottomSheetShape
import org.blaykie.nativeapp.R
import org.blaykie.nativeapp.Space
import org.blaykie.nativeapp.LineTextField
import org.blaykie.nativeapp.crossref.DraftCreator
import org.blaykie.nativeapp.crossref.ItemDraft
import org.blaykie.nativeapp.crossref.supportedItemTypes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PermissionSheet(state: LibraryState, onAllowEditing: () -> Unit, onAdvancedKey: () -> Unit,
                             onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, shape = BottomSheetShape,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.surface, tonalElevation = 0.dp) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).imePadding()) {
            AddItemHeader("Add items to Zotero", onDismiss)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Add items to Zotero", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                Text(if (state.permissionManualKey)
                    "Your key does not allow editing. Create a key with 'Allow write access' on zotero.org, or sign in with Zotero."
                    else "To add items, Blaykie needs permission to edit your Zotero library. You can change or revoke this any time on zotero.org.",
                    style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                Button(onClick = if (state.permissionManualKey) onAdvancedKey else onAllowEditing,
                    modifier = Modifier.fillMaxWidth().pressFeedback().heightIn(min = 54.dp), shape = CircleShape) {
                    Text(if (state.permissionManualKey) "Open the key screen" else "Allow editing")
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Not now") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddMenuSheet(controller: LibraryController, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, shape = BottomSheetShape, containerColor = colors.surface, tonalElevation = 0.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.large).padding(bottom = Space.large),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Add to My Library", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            AddMenuRow("Add by identifier", "DOI, ISBN, PMID, arXiv or book barcode", R.drawable.ic_search, controller::openAddByDoi)
            AddMenuRow("Add manually", "Enter the reference details yourself", R.drawable.ic_document_plus, controller::openAddManually)
        }
    }
}

@Composable
private fun AddMenuRow(title: String, hint: String, icon: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth().pressFeedback().heightIn(min = 48.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = colors.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, cardBorder())) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(Modifier.size(48.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                Box(contentAlignment = Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(24.dp)) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddByDoiSheet(state: LibraryState, controller: LibraryController, onDismiss: () -> Unit) {
    val add = state.add
    fun close() { if (!add.saving && !add.fetching) onDismiss() }
    ModalBottomSheet(onDismissRequest = { close() }, shape = BottomSheetShape,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).imePadding()) {
            AddItemHeader(when { add.savedKey != null -> "Added to My Library"; add.draft != null -> "Review and save"; else -> "Add by identifier" }, { close() })
            when {
                add.savedKey != null -> AddItemSuccess(add.savedKey, add.savedItem, controller::viewSavedItem, controller::addAnother, controller::closeAdd)
                add.draft != null -> ReviewContent(state, controller, onCancel = { close() })
                else -> EnterDoiContent(state, controller, onCancel = { close() })
            }
        }
    }
}

@Composable
private fun EnterDoiContent(state: LibraryState, controller: LibraryController, onCancel: () -> Unit) {
    val add = state.add
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            LineTextField(value = add.doi, onValueChange = controller::setDoi,
                label = "DOI, ISBN, PMID or arXiv ID", singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                trailingIcon = if (add.doi.isNotEmpty()) { { IconButton(onClick = { controller.setDoi("") }) {
                    Icon(painterResource(R.drawable.ic_close), "Clear identifier")
                } } } else null)
            if (!add.fetching) Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { clipboard.getText()?.text?.let(controller::setDoi) }) { Text("Paste") }
                BookBarcodeButton(controller::setDoi)
            }
            Surface(shape = RoundedCornerShape(16.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("ⓘ", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(12.dp))
                    val service = identify(add.doi)?.source?.service
                    Text(if (service == null) "DOI · Crossref   •   ISBN · Open Library   •   PMID · Europe PMC   •   arXiv ID · arXiv"
                        else "Fetch details sends this identifier to $service. Review the result before saving.",
                        style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer)
                }
            }
            if (add.error != null) AddItemError(add.error, controller::fetchDetails)
        }
        AddItemFooter("Cancel", onCancel, "Fetch details", controller::fetchDetails, add.doi.isNotBlank(), add.fetching)
    }
}

private val reviewCreatorsSaver = listSaver<List<DraftCreator>, String>(
    save = { rows -> rows.flatMap { listOf(it.firstName, it.lastName, it.name, it.role) } },
    restore = { values -> values.chunked(4).filter { it.size == 4 }.map { DraftCreator(it[0], it[1], it[2], it[3]) } },
)

@Composable
private fun ReviewField(value: String, label: String, minLines: Int = 1, imeAction: ImeAction = ImeAction.Next,
                        onChange: (String) -> Unit) {
    // Long fields keep the label above; the rest are label-left rows.
    val longField = label == "Title" || label == "Abstract"
    AddFormField(value, label, onChange, minLines = minLines, labelAbove = longField, imeAction = imeAction)
}

private fun draftRoleLabel(role: String): String =
    if (role.isBlank()) "Author" else role.replaceFirstChar { it.uppercaseChar() }

private val draftCreatorRoles = listOf("author" to "Author", "editor" to "Editor")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewContent(state: LibraryState, controller: LibraryController, onCancel: () -> Unit) {
    val add = state.add
    val base = add.draft ?: return
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val fieldActions = KeyboardActions(
        onNext = { focusManager.moveFocus(FocusDirection.Next) },
        onDone = { keyboard?.hide() })
    val f = base.fields
    var itemType by rememberSaveable(base) { mutableStateOf(base.itemType) }
    var title by rememberSaveable(base) { mutableStateOf(f["title"].orEmpty()) }
    var date by rememberSaveable(base) { mutableStateOf(f["date"].orEmpty()) }
    var publication by rememberSaveable(base) { mutableStateOf(f["publicationTitle"].orEmpty()) }
    var volume by rememberSaveable(base) { mutableStateOf(f["volume"].orEmpty()) }
    var issue by rememberSaveable(base) { mutableStateOf(f["issue"].orEmpty()) }
    var pages by rememberSaveable(base) { mutableStateOf(f["pages"].orEmpty()) }
    var doi by rememberSaveable(base) { mutableStateOf(f["DOI"].orEmpty()) }
    var isbn by rememberSaveable(base) { mutableStateOf(f["ISBN"].orEmpty()) }
    var url by rememberSaveable(base) { mutableStateOf(f["url"].orEmpty()) }
    var publisher by rememberSaveable(base) { mutableStateOf(f["publisher"].orEmpty()) }
    var abstract by rememberSaveable(base) { mutableStateOf(f["abstractNote"].orEmpty()) }
    var abstractOpen by rememberSaveable(base) { mutableStateOf(false) }
    var typeMenu by remember { mutableStateOf(false) }
    var rolePicker by rememberSaveable { mutableStateOf(-1) }
    var creators by rememberSaveable(base, stateSaver = reviewCreatorsSaver) { mutableStateOf(base.creators.toList()) }
    var inCollection by rememberSaveable(base) { mutableStateOf(true) }
    val collectionAvailable = add.collectionKey != null
    fun edited(): ItemDraft {
        val fields = LinkedHashMap(base.fields)
        fun set(name: String, value: String) { if (value.isBlank()) fields.remove(name) else fields[name] = value }
        if (itemType == "book") set("ISBN", isbn)
        set("title", title); set("date", date); set("publicationTitle", publication)
        set("volume", volume); set("issue", issue); set("pages", pages)
        set("DOI", doi); set("url", url); set("publisher", publisher); set("abstractNote", abstract)
        return ItemDraft(itemType, fields, creators.toMutableList(), typeGuessed = false)
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (base.typeGuessed) item { Text("Crossref did not give a known type, so this is treated as a journal article. You can change the type below.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item {
                AddItemSection("Basics") {
                    Box(Modifier.fillMaxWidth()) {
                        FormRow("Item Type", typeLabel(itemType), onClick = { typeMenu = true })
                        DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
                            supportedItemTypes.forEach { type -> DropdownMenuItem(text = { Text(typeLabel(type)) }, onClick = { itemType = type; typeMenu = false }) }
                        }
                    }
                    ReviewField(title, "Title") { title = it }
                }
            }
            item {
                AddItemSection("Creators") {
                    creators.forEachIndexed { index, creator ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        Box(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.weight(1f).clickable { focusManager.clearFocus(); keyboard?.hide(); rolePicker = index }.padding(end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(draftRoleLabel(creator.role), Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Icon(painterResource(R.drawable.ic_chevron_right), "Change creator type",
                                        Modifier.size(18.dp).rotate(90f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { creators = creators.toMutableList().apply { removeAt(index) } }) {
                                    Icon(painterResource(R.drawable.ic_close), "Remove creator")
                                }
                            }
                            if (rolePicker == index) CreatorRoleDialog(creator.role, draftCreatorRoles,
                                onPick = { role ->
                                    creators = creators.toMutableList().apply { this[index] = creator.copy(role = role) }
                                    rolePicker = -1
                                },
                                onDismiss = { rolePicker = -1 })
                        }
                        LineTextField(value = creator.displayName(), label = "Name",
                            onValueChange = { value ->
                                creators = creators.toMutableList().apply { this[index] = creator.copy(firstName = "", lastName = "", name = value) }
                            },
                            modifier = Modifier.fillMaxWidth(), singleLine = true, labelAbove = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), keyboardActions = fieldActions)
                    }
                    TextButton(onClick = { creators = creators + DraftCreator(role = "author") },
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("+", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.width(8.dp))
                        Text("Add creator")
                    }
                }
            }
            item {
                AddItemSection("Details") {
                    ReviewField(date, "Date") { date = it }
                    if (itemType == "book") ReviewField(isbn, "ISBN") { isbn = it }
                    ReviewField(volume, "Volume") { volume = it }
                    ReviewField(issue, "Issue") { issue = it }
                    ReviewField(publication, "Publication") { publication = it }
                    ReviewField(pages, "Pages") { pages = it }
                    ReviewField(doi, "DOI") { doi = it }
                    ReviewField(url, "URL") { url = it }
                    ReviewField(publisher, "Publisher", imeAction = if (abstractOpen) ImeAction.Next else ImeAction.Done) { publisher = it }
                    Column(Modifier.expandMotion()) {
                        TextButton(onClick = { abstractOpen = !abstractOpen }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (abstractOpen) "Hide abstract " else "Abstract ")
                            Text("▾", Modifier.rotate(animatedChevron(abstractOpen)))
                        }
                        if (abstractOpen) ReviewField(abstract, "Abstract", 3, imeAction = ImeAction.Done) { abstract = it }
                    }
                }
            }
            item {
                Column {
                    if (title.isBlank()) Text("Title is needed to save.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (collectionAvailable && inCollection) "Will be saved to My Library, in collection ${add.collectionName}"
                        else "Will be saved to My Library", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (collectionAvailable) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(value = inCollection, role = Role.Switch, onValueChange = { inCollection = it }), verticalAlignment = Alignment.CenterVertically) {
                        Text("Add to this collection", Modifier.weight(1f)); Switch(checked = inCollection, onCheckedChange = null)
                    }
                }
            }
            if (add.error != null) item { AddItemError(add.error) { controller.saveDraft(edited(), inCollection && collectionAvailable) } }
        }
        AddItemFooter("Cancel", onCancel, "Save to Zotero", { controller.saveDraft(edited(), inCollection && collectionAvailable) },
            addFormSaveEnabled(title.isNotBlank(), add.saving), add.saving)
    }
    if (add.duplicateTitle != null) AddDuplicateDialog(add.duplicateTitle, add.duplicateViaIsbn,
        onConfirm = { controller.confirmAddAnyway(edited(), inCollection && collectionAvailable) }, onCancel = controller::cancelDuplicate)
}
