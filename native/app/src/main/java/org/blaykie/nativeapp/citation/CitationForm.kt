package org.blaykie.nativeapp.citation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.flow.first
import org.blaykie.nativeapp.EvidenceHook
import org.blaykie.nativeapp.cardBorder
import org.blaykie.nativeapp.LocalAnimationsEnabled
import org.blaykie.nativeapp.pressFeedback
import org.blaykie.nativeapp.expandMotion
import org.blaykie.nativeapp.rememberListEntrances
import org.blaykie.nativeapp.listEntrance
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import org.blaykie.nativeapp.AppPrimaryButton
import org.blaykie.nativeapp.AppTextButton
import org.blaykie.nativeapp.R
import org.blaykie.nativeapp.SearchPillField
import org.blaykie.nativeapp.docx.CitationFormatting
import org.blaykie.nativeapp.docx.CitationItem
import org.blaykie.nativeapp.zotero.ZoteroLibrary

internal fun citationSubmitLabel(editing: Boolean) = if (editing) "Save" else "Insert citation"
internal fun citationSubmitEnabled(selectedCount: Int, loading: Boolean, inserting: Boolean, restricted: Boolean): Boolean =
    selectedCount > 0 && !loading && !inserting && !restricted
internal enum class CitationOverlayAction { CANCEL, CLOSE, BACK, SCRIM, DRAG, SAVE, SEARCH, TYPE, FOCUS }
internal fun citationActionDismisses(action: CitationOverlayAction): Boolean = when (action) {
    CitationOverlayAction.CANCEL, CitationOverlayAction.CLOSE, CitationOverlayAction.BACK,
    CitationOverlayAction.SCRIM, CitationOverlayAction.DRAG, CitationOverlayAction.SAVE -> true
    CitationOverlayAction.SEARCH, CitationOverlayAction.TYPE, CitationOverlayAction.FOCUS -> false
}

internal fun showSelectedReferences(count: Int): Boolean = count >= 2
internal fun showSelectedReferenceChips(count: Int): Boolean = count == 1 || showSelectedReferences(count)
// Do not truncate shaped Hindi or Gujarati words or their combining marks.
internal fun citationTitleMaxLines(title: String): Int =
    if (title.any { it in '\u0900'..'\u097F' || it in '\u0A80'..'\u0AFF' }) Int.MAX_VALUE else 3

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CitationForm(state: SearchState, controller: CitationSearchController, paragraph: String,
                          onCancel: () -> Unit, onSubmit: () -> Unit, onAddKey: () -> Unit,
                          cslNote: String? = null, cslPreview: String? = null, restriction: String? = null, inserting: Boolean = false,
                          onEditText: (() -> Unit)? = null,
                          styleOptions: List<Pair<String?, String>>? = null, currentStyleId: String? = null,
                          onStyleChange: ((String?) -> Unit)? = null) {
    val editing = state.editNumber != null
    val canSelect = state.hasKey || editing
    val selected = remember(state.selectedReferences, state.existingItems, editing) { state.selectedItems() }
    var details by rememberSaveable(state.editNumber) {
        mutableStateOf(editing && (state.page.isNotBlank() || state.prefix.isNotBlank() || state.options.needsApa))
    }
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val animateItems = LocalAnimationsEnabled.current
    val entrances = rememberListEntrances()
    val keyboard = LocalSoftwareKeyboardController.current
    fun dismiss(action: CitationOverlayAction) {
        if (citationActionDismisses(action)) {
            if (!state.exiting) EvidenceHook.event("overlay dismiss=${action.name.lowercase()}")
            controller.requestExit(onCancel)
        }
    }
    DisposableEffect(controller) {
        EvidenceHook.event("overlay shown")
        onDispose {
            EvidenceHook.event("overlay disposed")
            // A configuration change can remove this composition mid-exit.
            if (controller.state.value.exiting) controller.finishExit()
        }
    }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(imeVisible) { EvidenceHook.event("ime visible=$imeVisible") }
    BackHandler { dismiss(CitationOverlayAction.BACK) }
    val scrimVisibility = remember { MutableTransitionState(!animateItems) }
    val sheetVisibility = remember { MutableTransitionState(!animateItems) }
    LaunchedEffect(Unit) { scrimVisibility.targetState = true; sheetVisibility.targetState = true }
    LaunchedEffect(state.exiting) {
        if (state.exiting) {
            scrimVisibility.targetState = false; sheetVisibility.targetState = false
            if (animateItems) snapshotFlow {
                scrimVisibility.isIdle && !scrimVisibility.currentState && sheetVisibility.isIdle && !sheetVisibility.currentState
            }.first { it }
            controller.finishExit()
        }
    }
    val listState = rememberLazyListState(controller.sheetScrollIndex, controller.sheetScrollOffset)
    LaunchedEffect(listState, controller) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> controller.rememberSheetScroll(index, offset) }
    }
    val density = LocalDensity.current
    val distanceThreshold = with(density) { 80.dp.toPx() }
    val velocityThreshold = with(density) { 800.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visibleState = scrimVisibility, enter = fadeIn(tween(if (animateItems) 250 else 0)),
            exit = fadeOut(tween(if (animateItems) 200 else 0))) {
            Box(Modifier.fillMaxSize().background(colors.scrim.copy(alpha = .4f))
                .clickable { dismiss(CitationOverlayAction.SCRIM) }.semantics { contentDescription = "Dismiss citation" })
        }
        AnimatedVisibility(visibleState = sheetVisibility, modifier = Modifier.align(Alignment.BottomCenter).imePadding(),
            enter = slideInVertically(tween(if (animateItems) 250 else 0, easing = FastOutSlowInEasing)) { it } +
                fadeIn(tween(if (animateItems) 250 else 0, easing = FastOutSlowInEasing)),
            exit = slideOutVertically(tween(if (animateItems) 200 else 0, easing = FastOutSlowInEasing)) { it } +
                fadeOut(tween(if (animateItems) 200 else 0, easing = FastOutSlowInEasing))) {
          Surface(Modifier.fillMaxWidth().fillMaxHeight(.94f), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
              color = colors.surface, tonalElevation = 0.dp) {
           Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(32.dp).pointerInput(onCancel, distanceThreshold, velocityThreshold) {
                var drag = 0f
                val velocity = VelocityTracker()
                detectVerticalDragGestures(onDragStart = { drag = 0f; velocity.resetTracking() },
                    onVerticalDrag = { change, amount -> drag += amount; velocity.addPosition(change.uptimeMillis, change.position); change.consume() },
                    onDragEnd = { if (drag > distanceThreshold || (drag > 0 && velocity.calculateVelocity().y > velocityThreshold)) { dismiss(CitationOverlayAction.DRAG) } })
            }, contentAlignment = Alignment.Center) { BottomSheetDefaults.DragHandle() }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
          Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth().imeNestedScroll(), state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (editing) "Edit citation" else "Add citation", Modifier.weight(1f),
                            style = typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                        // Secondary entry: open the paragraph editor for precise cursor placement.
                        if (onEditText != null) TextButton(onClick = onEditText, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Edit text")
                        }
                        IconButton(onClick = { dismiss(CitationOverlayAction.CLOSE) }, modifier = Modifier.size(48.dp)) {
                            Surface(Modifier.size(40.dp), shape = CircleShape, color = colors.surfaceVariant) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(painterResource(R.drawable.ic_close), "Close citation form", Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
                item { CitationContext(paragraph, state.position) }
                if (!canSelect) {
                    item { Text("Add a Zotero key before searching.") }
                    item { AppPrimaryButton(onClick = onAddKey) { Text("Add key") } }
                } else {
                    if (!editing) item { LibrarySelector(state, controller) }
                    if (!editing) item {
                        SearchPillField(value = state.query, onValueChange = controller::query,
                            placeholder = "Search your Zotero library",
                            modifier = Modifier.fillMaxWidth(),
                            onSearch = { controller.search() },
                            onClear = { controller.query("") },
                            onFocusChanged = { focused -> EvidenceHook.event("search focus=$focused") },
                            searchLabel = "Search Zotero",
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { EvidenceHook.event("keyboard search"); keyboard?.hide(); controller.search() }))
                    }
                    if (state.loading) item { CircularProgressIndicator() }
                    if (state.message.isNotEmpty()) item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (state.message == "Zotero error: 404") "User ID not found. Check your Zotero User ID." else state.message,
                                Modifier.weight(1f), style = typography.bodyMedium)
                            if (!editing && state.message.startsWith("Network error")) TextButton(onClick = controller::search) { Text("Retry") }
                        }
                    }
                    if (editing) {
                        itemsIndexed(selected) { _, item -> ReferenceCard(item, true, onClick = null) }
                    } else {
                        itemsIndexed(state.results.take(state.shown), key = { _, result -> result.key }) { index, result ->
                            ReferenceCard(result.citationItem(), state.selectedReferences.any { it.key == result.key }, onClick = { controller.toggle(index) },
                                modifier = (if (animateItems) Modifier.animateItem(fadeInSpec = null, placementSpec = androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing), fadeOutSpec = androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing)) else Modifier).listEntrance(entrances, result.key),
                                groupName = (state.library as? ZoteroLibrary.Group)?.group?.name)
                        }
                        if (state.shown < state.results.size) item {
                            AppTextButton(onClick = controller::showMore) { Text("Show more (${state.results.size - state.shown})") }
                        }
                    }
                    if (!editing && showSelectedReferenceChips(selected.size)) item {
                        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.selectedReferences, key = { it.key }) { result ->
                                result.citationItem().let { item ->
                                    val name = item.authors.take(2).joinToString(" & ") { it.last }.ifBlank { item.title.ifBlank { "Untitled reference" } }
                                    InputChip(selected = true, onClick = { controller.removeReference(result.key) },
                                        modifier = (if (animateItems) Modifier.animateItem(fadeInSpec = tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing), placementSpec = tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing), fadeOutSpec = tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing)) else Modifier).minimumInteractiveComponentSize().height(36.dp),
                                        label = { Text("$name ${CitationFormatting.displayYear(item)}") },
                                        trailingIcon = { Icon(painterResource(R.drawable.ic_close), "Remove $name", Modifier.size(16.dp)) },
                                        shape = CircleShape, colors = InputChipDefaults.inputChipColors(selectedContainerColor = colors.primaryContainer,
                                            selectedLabelColor = colors.onPrimaryContainer, selectedTrailingIconColor = colors.onPrimaryContainer))
                                }
                            }
                        }
                    }
                    item { CitationStyleControl(state, controller) }
                    if (styleOptions != null && onStyleChange != null) {
                        item { CitationStyleRow(styleOptions, currentStyleId, onStyleChange) }
                    }
                    item {
                        Column(Modifier.expandMotion(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            CitationOptionsToggle(state, details) { details = !details }
                            if (details) CitationOptionFields(state, controller, cslSelected = cslNote != null)
                        }
                    }
                    if (selected.isEmpty() && restriction != null) item { Text(restriction, style = typography.bodySmall) }
                    if (selected.isNotEmpty()) item { CitationPreview(state, cslNote, cslPreview, restriction) }
                }
            }
            CitationActions(editing, !state.exiting && citationSubmitEnabled(selected.size, state.loading, inserting, restriction != null), { dismiss(CitationOverlayAction.CANCEL) }, onSubmit)
          }
        }
           }
          }
        }
    }
}

@Composable
private fun CitationContext(paragraph: String, cursor: Int) {
    val position = cursor.coerceIn(0, paragraph.length)
    val start = (position - 60).coerceAtLeast(0)
    val end = (position + 60).coerceAtMost(paragraph.length)
    val colors = MaterialTheme.colorScheme
    val excerpt = buildAnnotatedString {
        if (start > 0) append("…")
        append(paragraph.substring(start, position))
        appendInlineContent("position", "Insertion point")
        append(paragraph.substring(position, end))
        if (end < paragraph.length) append("…")
    }
    val marker = InlineTextContent(Placeholder(.29f.em, .92f.em, PlaceholderVerticalAlign.TextCenter)) {
        Box(Modifier.fillMaxSize().padding(horizontal = 1.dp).background(colors.primary, CircleShape))
    }
    Surface(shape = RoundedCornerShape(16.dp), color = colors.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Goes here", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = colors.onPrimaryContainer)
            Text(excerpt, inlineContent = mapOf("position" to marker), style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer)
        }
    }
}

@Composable
private fun CitationPreview(state: SearchState, cslNote: String?, cslPreview: String?, restriction: String?) {
    val colors = MaterialTheme.colorScheme
    val fallback = cslNote != null && state.savedOptions().needsApa
    Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Preview", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            val preview = state.preview()
            if (preview.isNotEmpty()) Text(if (cslNote != null && !fallback) cslPreview ?: cslNote else preview,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (fallback) Text("Remove APA-only options before using this citation style.", style = MaterialTheme.typography.bodySmall)
            if (restriction != null) Text(restriction, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LibrarySelector(state: SearchState, controller: CitationSearchController) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (state.groups.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.library is ZoteroLibrary.Personal,
                onClick = { controller.selectLibrary(ZoteroLibrary.Personal) }, label = { Text("My Library") },
                modifier = Modifier.minimumInteractiveComponentSize().height(36.dp), shape = CircleShape, border = if (state.library is ZoteroLibrary.Personal) BorderStroke(1.dp, colors.primary) else null,
                colors = FilterChipDefaults.filterChipColors(containerColor = colors.surfaceVariant, selectedContainerColor = colors.primaryContainer, selectedLabelColor = colors.onPrimaryContainer))
            state.groups.forEach { group ->
                FilterChip(selected = (state.library as? ZoteroLibrary.Group)?.group?.id == group.id,
                    onClick = { controller.selectLibrary(ZoteroLibrary.Group(group)) }, label = { Text(group.name) },
                    modifier = Modifier.minimumInteractiveComponentSize().height(36.dp), shape = CircleShape, border = if ((state.library as? ZoteroLibrary.Group)?.group?.id == group.id) BorderStroke(1.dp, colors.primary) else null,
                    colors = FilterChipDefaults.filterChipColors(containerColor = colors.surfaceVariant, selectedContainerColor = colors.primaryContainer, selectedLabelColor = colors.onPrimaryContainer))
            }
        }
        if (state.groupsError != null) groupsMessage(state.groupsLoaded, state.groups, state.groupsError)?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                TextButton(onClick = controller::retryGroups) { Text("Retry") }
            }
        }
    }
}

private val citationSlidersIcon = ImageVector.Builder("Citation options", 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
        moveTo(3f, 7f); lineTo(14f, 7f); moveTo(18f, 7f); lineTo(21f, 7f)
        moveTo(14f, 7f); curveTo(14f, 4.3f, 18f, 4.3f, 18f, 7f); curveTo(18f, 9.7f, 14f, 9.7f, 14f, 7f)
        moveTo(3f, 17f); lineTo(6f, 17f); moveTo(10f, 17f); lineTo(21f, 17f)
        moveTo(6f, 17f); curveTo(6f, 14.3f, 10f, 14.3f, 10f, 17f); curveTo(10f, 19.7f, 6f, 19.7f, 6f, 17f)
    }
}.build()

@Composable
private fun CitationOptionsToggle(state: SearchState, expanded: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val angle by androidx.compose.animation.core.animateFloatAsState(if (expanded) -90f else 90f,
        animationSpec = tween(if (LocalAnimationsEnabled.current) 150 else 0, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "Options")
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).pressFeedback().heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(citationSlidersIcon, null, Modifier.size(22.dp), tint = colors.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Page, prefix, suffix", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(citationOptionsSummary(state), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(20.dp).rotate(angle), tint = colors.onSurfaceVariant)
        }
        HorizontalDivider(color = cardBorder(), thickness = 1.dp)
    }
}

internal val citationStyleSegments = listOf("parenthetical" to "In brackets", "narrative" to "In your sentence")

/**
 * The four bundled citation styles, identical to the ids and display names Settings uses
 * (null is the default APA 7). The sheet's Style row writes the same stored Settings choice.
 */
internal val citationStyleOptions = listOf<Pair<String?, String>>(
    null to "APA 7",
    "http://www.zotero.org/styles/american-sociological-association" to "ASA",
    "http://www.zotero.org/styles/chicago-author-date" to "Chicago (author-date)",
    "http://www.zotero.org/styles/harvard-cite-them-right" to "Harvard (Cite Them Right)",
)

/** Collapsed Part A-style row: Style on the left, the current style and a chevron on the right. */
@Composable
private fun CitationStyleRow(options: List<Pair<String?, String>>, currentId: String?, onPick: (String?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var open by rememberSaveable { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == currentId }?.second ?: "Custom style"
    Row(Modifier.fillMaxWidth().clickable { open = true }.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("Style", Modifier.fillMaxWidth(0.35f).padding(end = 8.dp),
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(current, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp).rotate(90f),
            tint = colors.onSurfaceVariant)
    }
    HorizontalDivider(color = colors.outline.copy(alpha = 0.35f), thickness = 1.dp)
    if (open) AlertDialog(onDismissRequest = { open = false }, shape = RoundedCornerShape(28.dp),
        title = { Text("Citation style", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                options.forEach { (id, title) ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(id); open = false }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = id == currentId, onClick = { onPick(id); open = false })
                        Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") } })
}

@Composable
private fun CitationStyleControl(state: SearchState, controller: CitationSearchController) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = colors.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            citationStyleSegments.forEach { (mode, label) ->
                val selected = state.style == mode
                Box(Modifier.weight(1f).height(48.dp)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { controller.style(mode) })
                    .padding(horizontal = 3.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Crossfade(targetState = selected, modifier = Modifier.fillMaxSize(), animationSpec = tween(if (LocalAnimationsEnabled.current) 150 else 0), label = "Citation style") { active ->
                        Surface(shape = CircleShape, color = if (active) colors.primaryContainer else Color.Transparent,
                            shadowElevation = if (active) 2.dp else 0.dp) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                    color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReferenceCard(item: CitationItem, checked: Boolean, onClick: (() -> Unit)?, groupName: String? = null, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Crossfade(targetState = checked, modifier = modifier.fillMaxWidth(), animationSpec = tween(if (LocalAnimationsEnabled.current) 150 else 0, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "Reference selection") { selected ->
        // Plain result row: no card border and no grey fill — a leading check and a light
        // primary tint mark the selection, a hairline divides the rows.
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth()
                .background(if (selected) colors.primary.copy(alpha = 0.08f) else Color.Transparent)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick).pressFeedback() else Modifier)
                .semantics { this.selected = checked }
                .heightIn(min = 48.dp)
                .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    if (selected) Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = colors.primary)
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    ReferenceText(item)
                    if (!groupName.isNullOrBlank()) Text(groupName, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
            HorizontalDivider(color = colors.outline.copy(alpha = 0.35f), thickness = 1.dp)
        }
    }
}

@Composable
private fun ReferenceText(item: CitationItem) {
    val authors = item.authors.joinToString(", ") { it.last }.ifBlank { "Unknown author" }
    val venue = item.publicationTitle.ifBlank { item.publisher.ifBlank { item.bookTitle } }
    Text(item.title.ifBlank { "[No title]" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
        maxLines = citationTitleMaxLines(item.title), overflow = TextOverflow.Ellipsis)
    Text("$authors · ${CitationFormatting.displayYear(item)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (venue.isNotBlank()) Text(venue, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun CitationActions(editing: Boolean, enabled: Boolean, onCancel: () -> Unit, onSubmit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface, tonalElevation = 0.dp, shadowElevation = 0.dp) {
        Column {
            HorizontalDivider(color = cardBorder(), thickness = 1.dp)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
                Button(onClick = onSubmit, enabled = enabled, shape = CircleShape, modifier = Modifier.weight(1f).pressFeedback().heightIn(min = 54.dp),
                    colors = ButtonDefaults.buttonColors(disabledContainerColor = colors.onSurface.copy(alpha = 0.12f)),
                    elevation = null) {
                    Text(citationSubmitLabel(editing), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
