package org.blaykie.nativeapp.library

import org.blaykie.nativeapp.cardBorder
import org.blaykie.nativeapp.LocalAnimationsEnabled
import org.blaykie.nativeapp.pressFeedback
import org.blaykie.nativeapp.rememberListEntrances
import org.blaykie.nativeapp.listEntrance
import org.blaykie.nativeapp.expandMotion
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.blaykie.nativeapp.AppPrimaryButton
import org.blaykie.nativeapp.BottomSheetShape
import org.blaykie.nativeapp.R
import org.blaykie.nativeapp.Space
import org.blaykie.nativeapp.LineTextField
import org.blaykie.nativeapp.SearchPillField
import org.blaykie.nativeapp.crossref.ItemDraft
import org.blaykie.nativeapp.zotero.ItemTypeInfo
import org.blaykie.nativeapp.zotero.SchemaField
import org.blaykie.nativeapp.zotero.TypeSchema
import org.blaykie.nativeapp.zotero.humaniseSchemaName
import org.blaykie.nativeapp.zotero.knownBaseFields

/**
 * The Add manually form state. It lives in saved instance state only (never on
 * disk), so a half-filled form survives rotation and process death; the draft
 * itself is sent only when the user taps Save.
 */
internal class ManualFormState {
    var itemType: String? by mutableStateOf(null)
    var typeLabel: String by mutableStateOf("")
    var typeQuery: String by mutableStateOf("")
    val fields = mutableStateMapOf<String, String>()
    val creators = mutableStateListOf<ManualCreatorRow>()
    var formInitialised: Boolean by mutableStateOf(false)
    var moreOpen: Boolean by mutableStateOf(false)
    var optionalOpen: Boolean by mutableStateOf(false)
    var showAllCreators: Boolean by mutableStateOf(false)
    var inCollection: Boolean by mutableStateOf(true)
    var pasteOpen: Boolean by mutableStateOf(false)
    var pasteText: String by mutableStateOf("")
    val pasteRows = mutableStateListOf<ManualCreatorRow>()

    fun startType(info: ItemTypeInfo) {
        itemType = info.type
        typeLabel = info.label
        fields.clear(); creators.clear(); pasteRows.clear()
        pasteText = ""; pasteOpen = false
        moreOpen = false; optionalOpen = false; showAllCreators = false; formInitialised = false
    }

    fun backToChooser() {
        itemType = null
        fields.clear(); creators.clear(); pasteRows.clear()
        pasteText = ""; pasteOpen = false; optionalOpen = false; formInitialised = false
    }

    fun ensureInitialised(schema: TypeSchema) {
        if (formInitialised) return
        defaultFieldValues(schema).forEach { (name, value) ->
            if (fields[name].isNullOrBlank()) fields[name] = value
        }
        if (creators.isEmpty()) creators += ManualCreatorRow(role = schema.primaryCreatorType())
        formInitialised = true
    }

    fun isDirty(schema: TypeSchema?): Boolean = manualFormDirty(schema, fields, creators)

    fun editedDraft(schema: TypeSchema): ItemDraft = buildManualDraft(schema, fields, creators)

    fun reset() {
        itemType = null; typeLabel = ""; typeQuery = ""
        fields.clear(); creators.clear(); pasteRows.clear()
        pasteText = ""; pasteOpen = false
        moreOpen = false; optionalOpen = false; showAllCreators = false; formInitialised = false
        inCollection = true
    }
}

internal val manualFormSaver: Saver<ManualFormState, ArrayList<String>> = Saver(
    save = { form ->
        arrayListOf<String>().apply {
            add(form.itemType ?: ""); add(form.typeLabel); add(form.typeQuery)
            add(if (form.moreOpen) "1" else "0"); add(if (form.showAllCreators) "1" else "0")
            add(if (form.inCollection) "1" else "0"); add(if (form.formInitialised) "1" else "0")
            add(form.pasteText)
            add(form.fields.size.toString())
            form.fields.forEach { (name, value) -> add(name); add(value) }
            add(form.creators.size.toString())
            form.creators.forEach { row ->
                add(row.role); add(if (row.singleField) "1" else "0")
                add(row.firstName); add(row.lastName); add(row.name)
            }
            add(if (form.optionalOpen) "1" else "0")
        }
    },
    restore = { saved ->
        val form = ManualFormState()
        runCatching {
            var index = 0
            fun next(): String = saved[index++]
            form.itemType = next().ifEmpty { null }
            form.typeLabel = next(); form.typeQuery = next()
            form.moreOpen = next() == "1"; form.showAllCreators = next() == "1"
            form.inCollection = next() == "1"; form.formInitialised = next() == "1"
            form.pasteText = next()
            repeat(next().toInt()) { form.fields[next()] = next() }
            repeat(next().toInt()) {
                val role = next(); val single = next() == "1"
                val first = next(); val last = next(); val name = next()
                form.creators += ManualCreatorRow(role, single, first, last, name)
            }
            if (index < saved.size) form.optionalOpen = next() == "1"
        }
        form
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddManuallySheet(state: LibraryState, controller: LibraryController) {
    val manual = state.manual
    val form = rememberSaveable(saver = manualFormSaver) { ManualFormState() }
    var showDiscard by rememberSaveable { mutableStateOf(false) }
    var discardForChangeType by rememberSaveable { mutableStateOf(false) }
    val schema = form.itemType?.let { manual.schemas[it] }

    LaunchedEffect(manual.open) { if (manual.open) controller.loadManualTypes() }
    LaunchedEffect(form.itemType) { form.itemType?.let { controller.loadManualSchema(it) } }
    LaunchedEffect(schema) { if (schema != null) form.ensureInitialised(schema) }

    val sheetFocusManager = LocalFocusManager.current
    val sheetKeyboard = LocalSoftwareKeyboardController.current
    fun closeClean() {
        form.reset()
        controller.closeManual()
    }
    fun requestClose() {
        // The discard dialog (and the chooser behind it) opens with no field focused and
        // no keyboard up; tapping a field afterwards focuses it again.
        sheetFocusManager.clearFocus(); sheetKeyboard?.hide()
        when {
            manual.savedKey != null -> closeClean()
            manual.saving -> Unit
            form.isDirty(schema) -> { discardForChangeType = false; showDiscard = true }
            else -> closeClean()
        }
    }
    fun requestChangeType() {
        sheetFocusManager.clearFocus(); sheetKeyboard?.hide()
        if (manual.saving) return
        if (form.isDirty(schema)) { discardForChangeType = true; showDiscard = true }
        else form.backToChooser()
    }

    ModalBottomSheet(onDismissRequest = { requestClose() }, shape = BottomSheetShape,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).imePadding()) {
            val heading = if (manual.savedKey != null) "Added to My Library" else if (form.itemType == null) "Add manually"
                else "New ${schema?.label ?: form.typeLabel.ifBlank { humaniseSchemaName(form.itemType.orEmpty()) }}"
            AddItemHeader(heading, onClose = { requestClose() },
                onChangeType = if (manual.savedKey == null && form.itemType != null) ({ requestChangeType() }) else null)
            when {
                manual.savedKey != null -> AddItemSuccess(manual.savedKey, manual.savedItem,
                    onView = { form.reset(); controller.viewManualSavedItem() },
                    onAnother = { form.reset(); controller.addAnotherManual() }, onDone = { closeClean() })
                form.itemType == null -> {
                    TypeChooserContent(state, form, onPick = { info -> form.startType(info) }, modifier = Modifier.weight(1f))
                    HorizontalDivider(color = cardBorder())
                    TextButton(onClick = { requestClose() }, modifier = Modifier.padding(horizontal = 16.dp).heightIn(min = 48.dp)) { Text("Cancel") }
                }
                else -> ManualFormContent(state, controller, form, schema, onCancel = { requestClose() },
                    onChangeType = { requestChangeType() })
            }
        }
    }
    if (showDiscard) {
        AlertDialog(
            shape = RoundedCornerShape(28.dp), onDismissRequest = { showDiscard = false },
            title = { Text("Discard this item?") },
            text = { Text("The details you entered will be lost.") },
            confirmButton = {
                TextButton(onClick = {
                    showDiscard = false
                    if (discardForChangeType) form.backToChooser() else closeClean()
                }) { Text("Discard") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showDiscard = false }, shape = CircleShape, modifier = Modifier.pressFeedback().heightIn(min = 48.dp)) { Text("Keep editing") }
            })
    }
}

@Composable
private fun TypeChooserContent(state: LibraryState, form: ManualFormState, onPick: (ItemTypeInfo) -> Unit, modifier: Modifier = Modifier) {
    val manual = state.manual
    val (common, more) = remember(manual.types) { groupedTypes(manual.types) }
    val query = form.typeQuery.trim().lowercase()
    fun matches(info: ItemTypeInfo): Boolean = query.isEmpty() || info.label.lowercase().contains(query)
    val commonShown = common.filter { matches(it) }
    val moreShown = more.filter { matches(it) }
    val animateItems = LocalAnimationsEnabled.current
    val entrances = rememberListEntrances()
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (manual.usingBasicTypes) item { Text("Showing basic types", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item {
            SearchPillField(value = form.typeQuery, onValueChange = { form.typeQuery = it },
                placeholder = "Search types", modifier = Modifier.fillMaxWidth())
        }
        if (manual.typesLoading && manual.types.isEmpty()) item {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        if (commonShown.isNotEmpty()) {
            item { Text("Common", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
            items(commonShown, key = { it.type }) { info -> TypeRow(info, commonTypeHints[info.type], onPick, (if (animateItems) Modifier.animateItem(fadeInSpec = null, placementSpec = androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing), fadeOutSpec = androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing)) else Modifier).listEntrance(entrances, info.type)) }
        }
        if (moreShown.isNotEmpty()) {
            item { Text("More types", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
            items(moreShown, key = { it.type }) { info -> TypeRow(info, null, onPick, (if (animateItems) Modifier.animateItem(fadeInSpec = null, placementSpec = androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing), fadeOutSpec = androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing)) else Modifier).listEntrance(entrances, info.type)) }
        }
        if (commonShown.isEmpty() && moreShown.isEmpty() && manual.types.isNotEmpty()) item {
            Text("No types match.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TypeRow(info: ItemTypeInfo, hint: String?, onPick: (ItemTypeInfo) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    OutlinedCard(onClick = { onPick(info) }, modifier = modifier.fillMaxWidth().pressFeedback().heightIn(min = 48.dp),
        shape = RoundedCornerShape(20.dp), colors = CardDefaults.outlinedCardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, cardBorder())) {
        Row(Modifier.padding(if (hint != null) 14.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (hint != null) {
                TypeIconTile(info.type)
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(info.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), null, tint = colors.onSurfaceVariant)
        }
    }
}

private fun isDateLike(field: SchemaField): Boolean =
    field.name == "date" || field.baseField == "date" || knownBaseFields[field.name] == "date"

@Composable
private fun ManualFormContent(state: LibraryState, controller: LibraryController, form: ManualFormState,
                              schema: TypeSchema?, onCancel: () -> Unit, onChangeType: () -> Unit) {
    val manual = state.manual
    val type = form.itemType ?: return
    val label = schema?.label ?: form.typeLabel.ifBlank { humaniseSchemaName(type) }
    when {
        schema != null -> ManualFieldsForm(state, controller, form, schema, onCancel, onChangeType)
        manual.schemaLoadingType == type -> Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            AddItemFooter("Cancel", onCancel, "Save to Zotero", {}, false)
        }
        else -> Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) { SchemaLoadFailed(controller, manual, type, label) }
            AddItemFooter("Cancel", onCancel, "Save to Zotero", {}, false)
        }
    }
}

/**
 * The recoverable failure state of a schema load: the stage and HTTP status, a Retry that
 * starts a fresh load, and "Use basic form" so the user can always continue offline.
 * "Copy details" copies only the stage, HTTP status and exception class name — never a key
 * or any item contents.
 */
@Composable
private fun SchemaLoadFailed(controller: LibraryController, manual: ManualState, type: String, label: String) {
    val message = manual.schemaError?.takeIf { manual.schemaErrorType == type }
        ?: "Could not load fields for $label: step schema. Check your connection and try again."
    val clipboard = LocalClipboardManager.current
    val details = controller.manualSchemaCopyDetails() ?: "stage=unknown; httpStatus=none; exception=none"
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        AddItemError(message) { controller.loadManualSchema(type) }
        TextButton(onClick = { controller.useBasicManualForm(type) },
            modifier = Modifier.fillMaxWidth()) { Text("Use basic form") }
        TextButton(onClick = { clipboard.setText(AnnotatedString(details)) },
            modifier = Modifier.fillMaxWidth()) { Text("Copy details") }
    }
}

@Composable
private fun ManualFieldEditor(field: SchemaField, form: ManualFormState, imeAction: ImeAction = ImeAction.Next) {
    val isAbstract = field.name == "abstractNote"
    // Long fields keep the label above the value; everything else is a label-left row.
    val longField = field.name == "title" || isAbstract || field.name == "extra"
    AddFormField(value = form.fields[field.name] ?: "", onChange = { form.fields[field.name] = it }, label = field.label,
        supportingText = if (isDateLike(field)) "Formats: 2021, 2021-05, 2021-05-14, May 2021, n.d." else null,
        singleLine = !isAbstract, minLines = if (isAbstract) 3 else 1, labelAbove = longField, imeAction = imeAction)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualFieldsForm(state: LibraryState, controller: LibraryController,
                             form: ManualFormState, schema: TypeSchema, onCancel: () -> Unit,
                             onChangeType: () -> Unit) {
    val manual = state.manual
    val colors = MaterialTheme.colorScheme
    val ordered = remember(schema) { orderedFormFields(schema) }
    val titleField = remember(schema) { titleFieldOf(schema) }
    val restFields = remember(ordered, titleField) { ordered.main.filter { titleField == null || it.name != titleField.name } }
    val collectionAvailable = manual.collectionKey != null
    val primaryRole = schema.primaryCreatorType()
    val titleBlank = !titleSatisfied(schema, form.fields)
    val dateBlank = schema.fields.any { isDateLike(it) && form.fields[it.name].isNullOrBlank() } && schema.fields.any { isDateLike(it) }
    val noCreators = form.creators.all { it.isBlank() }
    val optionalValues = ordered.optional.map { form.fields[it.name].orEmpty() }
    // Gboard shows Next between the sequential rows and Done on the last visible field.
    val optionalFollow = form.optionalOpen && ordered.optional.isNotEmpty()
    val moreFollow = form.moreOpen && ordered.more.isNotEmpty()
    val fieldsAfterCreators = restFields.isNotEmpty() || optionalFollow || moreFollow
    LaunchedEffect(schema.type, optionalValues) { if (optionalValues.any { it.isNotEmpty() }) form.optionalOpen = true }
    LaunchedEffect(form.pasteText) {
        val parsed = parsePastedCreators(form.pasteText)
        form.pasteRows.clear(); form.pasteRows.addAll(parsed)
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "basics") {
                AddItemSection("Basics") {
                    FormRow("Item Type", schema.label, onClick = onChangeType)
                    if (titleField != null) ManualFieldEditor(titleField, form,
                        imeAction = if (form.creators.isNotEmpty() || form.pasteOpen || fieldsAfterCreators) ImeAction.Next else ImeAction.Done)
                }
            }
            item(key = "creators") {
                AddItemSection("Creators") {
                    TextButton(onClick = { form.pasteOpen = !form.pasteOpen }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Paste several authors") }
                    if (form.pasteOpen) PasteSection(form, primaryRole)
                    val visibleCount = if (form.showAllCreators) form.creators.size else minOf(5, form.creators.size)
                    repeat(visibleCount) { index ->
                        if (index > 0) HorizontalDivider(color = colors.outline.copy(alpha = 0.35f))
                        CreatorRowEditor(index, form.creators[index], schema,
                            canMoveUp = index > 0, canMoveDown = index < form.creators.lastIndex,
                            reorderable = form.creators.size > 1,
                            lastFieldAction = if (index == visibleCount - 1 && !fieldsAfterCreators) ImeAction.Done else ImeAction.Next,
                            onChange = { updated -> form.creators[index] = updated },
                            onRemove = { form.creators.removeAt(index) },
                            onMove = { delta ->
                                val target = index + delta
                                if (target in form.creators.indices) {
                                    val moved = form.creators.removeAt(index); form.creators.add(target, moved)
                                }
                            })
                    }
                    if (form.creators.size > 5 && !form.showAllCreators) TextButton(onClick = { form.showAllCreators = true }) { Text("Show all ${form.creators.size}") }
                    TextButton(onClick = { form.creators += ManualCreatorRow(role = primaryRole) },
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("+", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.width(8.dp))
                        Text("Add creator")
                    }
                    if (noCreators) Text("The built-in citation style uses the title in place of an author; you can add an author later in Zotero.",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (restFields.isNotEmpty()) item(key = "details") {
                AddItemSection("Details") {
                    restFields.forEachIndexed { i, field ->
                        ManualFieldEditor(field, form,
                            imeAction = if (i == restFields.lastIndex && !optionalFollow && !moreFollow) ImeAction.Done else ImeAction.Next)
                    }
                }
            }
            if (ordered.optional.isNotEmpty()) item(key = "optional") {
                CollapsibleItemSection("Optional details", ordered.optional.size, form.optionalOpen, { form.optionalOpen = !form.optionalOpen }) {
                    if (form.optionalOpen) ordered.optional.forEachIndexed { i, field ->
                        ManualFieldEditor(field, form,
                            imeAction = if (i == ordered.optional.lastIndex && !moreFollow) ImeAction.Done else ImeAction.Next)
                    }
                }
            }
            if (ordered.more.isNotEmpty()) item(key = "more") {
                CollapsibleItemSection("More fields", ordered.more.size, form.moreOpen, { form.moreOpen = !form.moreOpen }) {
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Text("These fields need a recent Zotero; items using them may not show in older Zotero versions or mobile apps.",
                            Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (form.moreOpen) ordered.more.forEachIndexed { i, field ->
                        ManualFieldEditor(field, form,
                            imeAction = if (i == ordered.more.lastIndex) ImeAction.Done else ImeAction.Next)
                    }
                }
            }
            item(key = "hints") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (titleField != null && titleBlank) Text("${titleField.label} is needed to save.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (dateBlank) Text("No date yet — you can add one later in Zotero.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (collectionAvailable && form.inCollection) "Will be saved to My Library, in collection ${manual.collectionName}"
                        else "Will be saved to My Library", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (collectionAvailable) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(value = form.inCollection, role = Role.Switch, onValueChange = { form.inCollection = it }),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Add to this collection", Modifier.weight(1f)); Switch(checked = form.inCollection, onCheckedChange = null)
                    }
                }
            }
            if (manual.error != null) item(key = "error") {
                AddItemError(manual.error) { controller.saveManualDraft(form.editedDraft(schema), form.inCollection && collectionAvailable) }
            }
        }
        AddItemFooter("Cancel", onCancel, "Save to Zotero",
            { controller.saveManualDraft(form.editedDraft(schema), form.inCollection && collectionAvailable) },
            addFormSaveEnabled(!titleBlank, manual.saving), manual.saving)
    }
    if (manual.duplicateTitle != null) AddDuplicateDialog(manual.duplicateTitle, manual.duplicateViaIsbn,
        onConfirm = { controller.confirmManualAddAnyway(form.editedDraft(schema), form.inCollection && collectionAvailable) },
        onCancel = controller::cancelManualDuplicate)
}

@Composable
private fun PasteSection(form: ManualFormState, primaryRole: String) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LineTextField(value = form.pasteText, onValueChange = { form.pasteText = it },
            label = "One author per line, or separated by semicolons",
            modifier = Modifier.fillMaxWidth(), singleLine = false, minLines = 3, labelAbove = true)
        val count = if (showAll) form.pasteRows.size else minOf(5, form.pasteRows.size)
        repeat(count) { index ->
            val row = form.pasteRows[index]
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (row.singleField) row.name else listOf(row.lastName, row.firstName).filter { it.isNotBlank() }.joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    form.pasteRows[index] = if (row.singleField) {
                        val split = splitLastFirst(row.name)
                        if (split != null) row.copy(singleField = false, lastName = split.first, firstName = split.second, name = "")
                        else row.copy(singleField = false, lastName = row.name, name = "")
                    } else row.copy(singleField = true, name = listOf(row.lastName, row.firstName).filter { it.isNotBlank() }
                        .joinToString(", "), firstName = "", lastName = "")
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (row.singleField) "Single name" else "Person") }
                IconButton(onClick = { form.pasteRows.removeAt(index) }) { Icon(painterResource(R.drawable.ic_close), "Remove") }
            }
        }
        if (form.pasteRows.size > 5 && !showAll) TextButton(onClick = { showAll = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Show all ${form.pasteRows.size}") }
        if (form.pasteRows.isNotEmpty()) AppPrimaryButton(onClick = {
            form.pasteRows.filter { !it.isBlank() }.forEach { form.creators += it.copy(role = primaryRole) }
            form.pasteOpen = false; form.pasteText = ""
        }, modifier = Modifier.fillMaxWidth()) { Text("Add ${form.pasteRows.size} creators") }
    }
}

/** Radio-list dialog of the creator roles (type to label) valid for this item type. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreatorRoleDialog(current: String, roles: List<Pair<String, String>>,
                               onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest = onDismiss, shape = RoundedCornerShape(28.dp),
        title = { Text("Creator type", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                roles.forEach { (type, label) ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(type) }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = current == type, onClick = { onPick(type) })
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") } })
}

/**
 * One creator is one Zotero-style row: the role label on the left opens a radio list of the
 * roles valid for this item type, the name fields sit to the right (stacking below 360dp),
 * a blue link under the row switches between single-field and two-field names, and the move
 * controls appear only while there is more than one creator. No fixed heights.
 */
@Composable
private fun CreatorRowEditor(index: Int, row: ManualCreatorRow, schema: TypeSchema,
                             canMoveUp: Boolean, canMoveDown: Boolean, reorderable: Boolean,
                             lastFieldAction: ImeAction = ImeAction.Next,
                             onChange: (ManualCreatorRow) -> Unit, onRemove: () -> Unit,
                             onMove: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var rolePicker by rememberSaveable { mutableStateOf(false) }
    val roleLabel = schema.creatorTypes.firstOrNull { it.type == row.role }?.label ?: row.role
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val fieldActions = KeyboardActions(
        onNext = { focusManager.moveFocus(FocusDirection.Next) },
        onDone = { keyboard?.hide() })
    Column(Modifier.fillMaxWidth().expandMotion()) {
        Box(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable { focusManager.clearFocus(); keyboard?.hide(); rolePicker = true }.padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(roleLabel, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(painterResource(R.drawable.ic_chevron_right), "Change creator type",
                        Modifier.size(18.dp).rotate(90f), tint = colors.onSurfaceVariant)
                }
                if (reorderable) {
                    IconButton(onClick = { onMove(-1) }, enabled = canMoveUp) {
                        Icon(painterResource(R.drawable.ic_chevron_right), "Move up", Modifier.rotate(-90f))
                    }
                    IconButton(onClick = { onMove(1) }, enabled = canMoveDown) {
                        Icon(painterResource(R.drawable.ic_chevron_right), "Move down", Modifier.rotate(90f))
                    }
                }
                IconButton(onClick = onRemove) { Icon(painterResource(R.drawable.ic_close), "Remove creator") }
            }
            if (rolePicker) CreatorRoleDialog(row.role, schema.creatorTypes.map { it.type to it.label },
                onPick = { role -> onChange(creatorRoleSelected(row, role)); rolePicker = false },
                onDismiss = { rolePicker = false })
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val inline = maxWidth >= 360.dp
            val lastField: @Composable (Modifier) -> Unit = { fieldModifier ->
                LineTextField(value = row.lastName, onValueChange = { onChange(row.copy(lastName = it)) },
                    label = "Last name", modifier = fieldModifier, singleLine = true, labelAbove = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), keyboardActions = fieldActions)
            }
            val firstField: @Composable (Modifier) -> Unit = { fieldModifier ->
                LineTextField(value = row.firstName, onValueChange = { onChange(row.copy(firstName = it)) },
                    label = "First name or initials", modifier = fieldModifier, singleLine = true, labelAbove = true,
                    keyboardOptions = KeyboardOptions(imeAction = lastFieldAction), keyboardActions = fieldActions)
            }
            if (inline) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                lastField(Modifier.weight(1f)); firstField(Modifier.weight(1f))
            } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lastField(Modifier.fillMaxWidth()); firstField(Modifier.fillMaxWidth())
            }
        }
        if (row.singleField) {
            Text("Use this for an organisation such as Ministry of Rural Development, or for a person who has only one name.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            LineTextField(value = row.name, onValueChange = { onChange(row.copy(name = it)) }, label = "Name",
                modifier = Modifier.fillMaxWidth(), singleLine = true, labelAbove = true,
                keyboardOptions = KeyboardOptions(imeAction = lastFieldAction), keyboardActions = fieldActions)
        } else {
            val split = splitLastFirst(row.lastName)
            if (split != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Split into last name and first name?", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { onChange(row.copy(lastName = split.first,
                    firstName = listOf(split.second, row.firstName).filter { it.isNotBlank() }.joinToString(" "))) }) { Text("Split") }
            }
        }
        TextButton(onClick = { onChange(creatorNameModeSelected(row, !row.singleField)) },
            contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (row.singleField) "Switch to two fields" else "Switch to single field")
        }
    }
}
