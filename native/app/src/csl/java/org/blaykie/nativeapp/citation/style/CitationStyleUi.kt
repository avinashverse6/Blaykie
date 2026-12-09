package org.blaykie.nativeapp.citation.style

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import org.blaykie.nativeapp.OptionalSettingsBindings
import org.blaykie.nativeapp.DocumentTonalBanner
import org.blaykie.nativeapp.SettingsListRow
import org.blaykie.nativeapp.SettingsDivider
import org.blaykie.nativeapp.SettingsPickerSheet
import org.blaykie.nativeapp.SettingsChoiceRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import org.blaykie.nativeapp.Settings
import org.blaykie.nativeapp.SettingsStore
import org.blaykie.nativeapp.citationStylesAvailable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.blaykie.nativeapp.csl.CslWebViewHost
import org.blaykie.nativeapp.csl.CslHostState
import org.blaykie.nativeapp.csl.CitationItemToCsl
import org.blaykie.nativeapp.csl.narrativeAuthor
import org.blaykie.nativeapp.csl.citationRestriction
import org.blaykie.nativeapp.docx.CitationItem
import org.blaykie.nativeapp.citation.SearchState
import org.blaykie.nativeapp.csl.StyleChoice
import org.blaykie.nativeapp.csl.StyleRegistry
import org.blaykie.nativeapp.csl.StyleImportStore
import org.blaykie.nativeapp.csl.StyleImportFailure
import org.blaykie.nativeapp.csl.LocaleImportFailure
import org.blaykie.nativeapp.csl.LocaleImportStore
import org.blaykie.nativeapp.csl.LocaleMetadata
import org.blaykie.nativeapp.csl.StyleSource
import org.blaykie.nativeapp.csl.styleSelectionId
import org.blaykie.nativeapp.csl.StylePreview
import org.blaykie.nativeapp.csl.StylePreviewData
import org.blaykie.nativeapp.csl.DEPENDENT_STYLE_NOTE
import org.blaykie.nativeapp.csl.PreviewHost
import org.blaykie.nativeapp.csl.PreviewOutcome
import org.blaykie.nativeapp.csl.PreviewFeedback
import org.blaykie.nativeapp.csl.RealPreviewClock
import org.blaykie.nativeapp.csl.runStylePreview
import org.blaykie.nativeapp.csl.previewFeedback
import org.blaykie.nativeapp.csl.styleChoices
import org.blaykie.nativeapp.csl.resolveStyleLanguage
import org.blaykie.nativeapp.csl.styleLanguageSummary
import org.blaykie.nativeapp.session.Session
import org.blaykie.nativeapp.citation.processor.CitationProcessor
import org.blaykie.nativeapp.citation.processor.CitationCluster
import org.blaykie.nativeapp.citation.processor.BibliographyResult
import org.blaykie.nativeapp.export.ExportCslStyle
import java.io.File

private data class UiState(val choices: List<StyleChoice> = styleChoices(emptyList()), val preparing: Boolean = false,
    val ready: Boolean = false, val message: String = "", val failedStyle: String? = null,
    val failedIds: Set<String> = emptySet(), val importing: Boolean = false, val failedWarmup: String? = null,
    val preview: StylePreview? = null, val previewing: Boolean = false,
    val locales: List<LocaleMetadata> = emptyList(), val failedLanguage: String? = null, val requestedLanguage: String? = null)

/** Retained by the activity's ViewModelStore, but holds only application context. */
private class StyleController(context: Context) : ViewModel() {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val state = MutableStateFlow(UiState())
    private var key: String? = null
    private var selected: String? = null
    private var selectedLanguage: String = "en-US"
    private var selectedExplicit = false
    private val blockedLanguages = mutableSetOf<String>()
    private val gate = CustomStylesGate<CslWebViewHost> { it.destroy() }
    private var host: CslWebViewHost? = null
    private var job: Job? = null
    private var previewJob: Job? = null
    private var operationJob: Job? = null
    private var generation = 0
    private var importsEnabled = false

    fun setEnabled(enabled: Boolean, imports: Boolean = enabled) {
        if (gate.enabled == enabled && importsEnabled == imports) return
        val selectedChoice = state.value.choices.singleOrNull { it.id == selected }
        val keepBundledHost = enabled && importsEnabled && !imports && state.value.ready &&
            selectedChoice?.source == StyleSource.BUNDLED && !selectedChoice.dependent &&
            selectedLanguage.equals("en-US", true)
        if (keepBundledHost) {
            previewJob?.cancel(); previewJob = null
            operationJob?.cancel(); operationJob = null
            state.value = state.value.copy(choices = state.value.choices.filter { it.source != StyleSource.PRIVATE },
                locales = emptyList(), importing = false, previewing = false, preview = null)
        } else if (!enabled || importsEnabled != imports) leave()
        importsEnabled = imports
        gate.setEnabled(enabled)
    }

    fun activate(sessionKey: String, styleId: String?, language: String = "en-US", explicit: Boolean = false, force: Boolean = false) {
        if (!gate.enabled) return
        if (!force && key == sessionKey && selected == styleId && selectedLanguage == language && selectedExplicit == explicit) return
        val fallbackMessage = if (language.equals("en-US", true) && state.value.failedLanguage != null) state.value.message else ""
        val changedSession = key != sessionKey
        if (changedSession || selected != styleId || selectedExplicit != explicit) blockedLanguages.clear()
        if (changedSession) { leave(); key = sessionKey }
        else { generation++; host?.cancel(); job?.cancel() }
        host = gate.retainForStyle(host, selected, styleId)
        selected = styleId
        selectedLanguage = language
        selectedExplicit = explicit
        val token = ++generation
        if (styleId == null && !changedSession && state.value.failedStyle != null) {
            state.value = state.value.copy(preparing = false, ready = false)
            return
        }
        state.value = state.value.copy(preparing = styleId != null, ready = false, message = fallbackMessage, failedStyle = null, failedWarmup = null, failedLanguage = null, requestedLanguage = null)
        job = scope.launch {
            try {
                val choices = withContext(Dispatchers.IO) {
                    styleChoices(StyleRegistry.load({ app.assets.open(it) }, if (importsEnabled) File(app.filesDir, "styles") else null))
                }
                if (token != generation) return@launch
                val locales = withContext(Dispatchers.IO) { if (importsEnabled) LocaleImportStore(File(app.filesDir, "locales")).list() else emptyList() }
                if (token != generation) return@launch
                state.value = state.value.copy(choices = choices, locales = locales)
                val option = choices.singleOrNull { it.id == styleId && it.disabledReason == null }
                val resolved = resolveStyleLanguage(option, language, explicit, locales, blockedLanguages)
                if (!explicit && resolved.tag != language) {
                    state.value = state.value.copy(preparing = styleId != null, requestedLanguage = resolved.tag)
                    return@launch
                }
                if (!language.equals("en-US", true) && locales.none { it.tag.equals(language, true) }) {
                    state.value = state.value.copy(preparing = false, failedLanguage = language, message = "Language file unavailable; using English (US).")
                    return@launch
                }
                if (styleId == null) return@launch
                if (option == null) throw IllegalArgumentException("This citation style is unavailable or unsupported.")
                val activeHost = host ?: gate.openForStyle(styleId) { CslWebViewHost(app) }?.also { host = it }
                var result = requireNotNull(activeHost).warmUp(requireNotNull(option.id), language, importsEnabled)
                if (token != generation) return@launch
                if (result.isFailure && !language.equals("en-US", true)) {
                    result = requireNotNull(host).warmUp(requireNotNull(option.id), "en-US", importsEnabled)
                    if (token != generation) return@launch
                    if (result.isSuccess) {
                        if (!explicit) blockedLanguages.add(language.lowercase())
                        state.value = state.value.copy(preparing = false, ready = false, failedLanguage = language,
                            message = "Language could not be loaded; using English (US).")
                        return@launch
                    }
                }
                if (token != generation) return@launch
                if (result.isSuccess) state.value = state.value.copy(preparing = false, ready = true, message = fallbackMessage.ifEmpty { "Style ready" })
                else state.value = state.value.copy(preparing = false, ready = false, failedStyle = styleId, failedWarmup = styleId,
                    failedIds = state.value.failedIds + styleId,
                    message = "Style could not be loaded. Using the built-in citation style.")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (token == generation) state.value = state.value.copy(preparing = false, ready = false, failedStyle = styleId, failedWarmup = styleId,
                    failedIds = if (styleId == null) state.value.failedIds else state.value.failedIds + styleId,
                    message = "Style could not be loaded. Using the built-in citation style.")
            }
        }
    }
    suspend fun render(sessionKey: String, styleId: String, language: String, items: List<CitationItem>, mode: String, page: String, prefix: String, context: List<CitationItem>): String? {
        if (!gate.enabled) return null
        val web = host ?: return null
        val actual = web.state as? CslHostState.Ready ?: return null
        if (key != sessionKey || selected != styleId || selectedLanguage != language || actual.styleId != styleId || !state.value.ready) return null
        if (state.value.choices.none { it.id == styleId && it.disabledReason == null }) return null
        val response = try { web.render(CitationItemToCsl.request(items, context).copy(page = page, prefix = prefix)).getOrThrow() }
        catch (_: Exception) {
            state.value = state.value.copy(ready = false, preparing = false, failedStyle = styleId, message = "Citation style failed.")
            return null
        }
        return if (mode == "narrative") {
            val authors = items.single().authors
            "${narrativeAuthor(response.author, response.andTerm, authors.size, authors.filter { it.group }.map { it.last })} ${response.suppress}"
        } else response.cluster
    }
    fun closePreview() { state.value = state.value.copy(preview = null) }
    fun cancelPreview() { if (state.value.previewing) previewJob?.cancel() }
    fun pickerError() { state.value = state.value.copy(message = "Could not open the file picker.") }
    fun refreshInventory() {
        if (!gate.enabled || state.value.importing) return
        operationJob?.cancel()
        operationJob = scope.launch {
            try {
                val (choices, locales) = withContext(Dispatchers.IO) {
                    styleChoices(StyleRegistry.load({ app.assets.open(it) }, if (importsEnabled) File(app.filesDir, "styles") else null)) to
                        if (importsEnabled) LocaleImportStore(File(app.filesDir, "locales")).list() else emptyList()
                }
                if (gate.enabled) state.value = state.value.copy(choices = choices, locales = locales)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (gate.enabled) state.value = state.value.copy(message = "Could not load styles or languages.") }
        }
    }
    fun importStyle(uri: Uri) {
        if (!gate.enabled || !importsEnabled || state.value.importing) return
        state.value = state.value.copy(importing = true, message = "Importing style…")
        previewJob = scope.launch {
            try {
                val imported = withContext(Dispatchers.IO) {
                    (app.contentResolver.openInputStream(uri) ?: error("File could not be opened.")).use { StyleImportStore(File(app.filesDir, "styles"), available = { StyleRegistry.load({ app.assets.open(it) }, File(app.filesDir, "styles")) }).import(it) }
                }
                val id = styleSelectionId(imported)
                val choices = withContext(Dispatchers.IO) { styleChoices(StyleRegistry.load({ app.assets.open(it) }, File(app.filesDir, "styles"))) }
                state.value = state.value.copy(choices = choices, previewing = true, message = "Preparing style preview…")
                val previewWeb = gate.open { CslWebViewHost(app) } ?: return@launch
                val previewHost = object : PreviewHost {
                    override suspend fun render(styleId: String, title: String): StylePreview {
                        val ready = previewWeb.warmUp(styleId)
                        currentCoroutineContext().ensureActive()
                        ready.getOrThrow()
                        val result = previewWeb.bibliography(StylePreviewData.items, StylePreviewData.clusters)
                        currentCoroutineContext().ensureActive()
                        return StylePreviewData.build(title, result.getOrThrow())
                    }
                    override fun close() = gate.close(previewWeb)
                }
                val outcome = runStylePreview(previewHost, RealPreviewClock, id, imported.title)
                currentCoroutineContext().ensureActive()
                if (!gate.enabled) return@launch
                val feedback = previewFeedback(PreviewFeedback(selected, state.value.failedIds, state.value.message), id, outcome)
                state.value = state.value.copy(importing = false, previewing = false, failedIds = feedback.failed, message = feedback.message,
                    preview = (outcome as? PreviewOutcome.Success)?.preview)
                if (outcome is PreviewOutcome.Success && selected == id) key?.let { activate(it, id, selectedLanguage, selectedExplicit, force = true) }

            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val message = if (e is StyleImportFailure) e.message.orEmpty() else "Could not import the style file."
                state.value = state.value.copy(importing = false, message = message)
            }
        }
    }
    fun importLocale(uri: Uri) {
        if (!gate.enabled || !importsEnabled || state.value.importing) return
        state.value = state.value.copy(importing = true, message = "Importing language…")
        operationJob = scope.launch {
            try {
                val (imported, locales) = withContext(Dispatchers.IO) {
                    val store = LocaleImportStore(File(app.filesDir, "locales"))
                    val imported = (app.contentResolver.openInputStream(uri) ?: error("Cannot open file")).use { store.import(it) }
                    imported to store.list()
                }
                state.value = state.value.copy(importing = false, locales = locales, message = "Imported language ${imported.tag}.")
                blockedLanguages.remove(imported.tag.lowercase())
                key?.let { activate(it, selected, selectedLanguage, selectedExplicit, force = true) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                state.value = state.value.copy(importing = false, message = if (e is LocaleImportFailure) e.message.orEmpty() else "Could not import the language file.")
            }
        }
    }
    fun removeLocale(locale: LocaleMetadata) {
        if (!gate.enabled || !importsEnabled || state.value.importing) return
        state.value = state.value.copy(importing = true)
        operationJob = scope.launch {
            try {
                val locales = withContext(NonCancellable) {
                    val (before, after) = withContext(Dispatchers.IO) {
                        val before = loadSelectionInventory(app)
                        val store = LocaleImportStore(File(app.filesDir, "locales"))
                        check(store.remove(locale.asset))
                        before to loadSelectionInventory(app)
                    }
                    reconcileInventoryRemoval(app, before, after) {
                        if (selectedLanguage.equals(locale.tag, true)) {
                            host?.cancel()
                            state.value = state.value.copy(ready = false)
                        }
                    }
                    after.locales
                }
                state.value = state.value.copy(importing = false, locales = locales, message = "Imported language removed.")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { state.value = state.value.copy(importing = false, message = "Could not remove the imported language.") }
        }
    }
    fun removeStyle(choice: StyleChoice) {
        val asset = choice.asset ?: return
        if (!gate.enabled || !importsEnabled || choice.source != StyleSource.PRIVATE || state.value.importing) return
        state.value = state.value.copy(importing = true)
        operationJob = scope.launch {
            try {
                val choices = withContext(NonCancellable) {
                    val (before, after) = withContext(Dispatchers.IO) {
                        val before = loadSelectionInventory(app)
                        check(StyleImportStore(File(app.filesDir, "styles")).remove(asset)) { "Could not remove style." }
                        before to loadSelectionInventory(app)
                    }
                    reconcileInventoryRemoval(app, before, after) {
                        if (selected != null && after.choices.none { it.id == selected && it.disabledReason == null }) {
                            host?.cancel()
                            state.value = state.value.copy(ready = false)
                        }
                    }
                    after.choices
                }
                val selectedChoice = choices.firstOrNull { it.id == selected }
                val unavailable = selected != null && (selectedChoice == null || selectedChoice.disabledReason != null)
                state.value = state.value.copy(choices = choices, importing = false, failedIds = state.value.failedIds - requireNotNull(choice.id),
                    ready = if (unavailable) false else state.value.ready, failedWarmup = if (unavailable) selected else null,
                    message = if (unavailable) selectedChoice?.disabledReason ?: "Style could not be loaded." else "Imported style removed.")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { state.value = state.value.copy(importing = false, message = "Could not remove the imported style.") }
        }
    }
    fun exportStyle(session: Session): ExportCslStyle? {
        if (!gate.enabled) return null
        val id = session.debugCitationStyleId ?: return null
        val choice = state.value.choices.singleOrNull { it.id == id && it.disabledReason == null } ?: return null
        val web = host ?: return null
        if (key != session.sourceName || selected != id || selectedLanguage != session.debugCitationLanguage || !state.value.ready || (web.state as? CslHostState.Ready)?.styleId != id) return null
        val processor = object : CitationProcessor {
            override suspend fun citation(items: List<CitationItem>, mode: String, page: String, prefix: String, context: List<CitationItem>): String =
                render(session.sourceName, id, session.debugCitationLanguage, items, mode, page, prefix, context) ?: error("Citation style not ready")
            override suspend fun bibliography(items: List<CitationItem>, clusters: List<CitationCluster>): BibliographyResult {
                check(gate.enabled && key == session.sourceName && selected == id && selectedLanguage == session.debugCitationLanguage && state.value.ready && (web.state as? CslHostState.Ready)?.styleId == id) { "Citation style not ready" }
                return web.bibliography(items, clusters).getOrThrow()
            }
        }
        return ExportCslStyle(choice.title, processor, selectedLanguage)
    }
    fun cancel() {
        generation++; host?.cancel(); job?.cancel(); host?.let(gate::close); host = null; selected = null
        state.value = state.value.copy(preparing = false, ready = false, message = "", failedStyle = null)
    }
    fun leave() {
        generation++; job?.cancel(); job = null; previewJob?.cancel(); previewJob = null
        operationJob?.cancel(); operationJob = null; gate.closeAll(); host = null
        key = null; selected = null; selectedLanguage = "en-US"; selectedExplicit = false; blockedLanguages.clear(); state.value = UiState()
    }
    override fun onCleared() { leave(); scope.cancel() }
    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = StyleController(context.applicationContext) as T
    }
}

private fun controllerFor(context: Context): StyleController {
    val activity = context as ComponentActivity
    return ViewModelProvider(activity, StyleController.Factory(activity.applicationContext))[StyleController::class.java]
}

internal fun exportCslStyle(context: Context, session: Session): ExportCslStyle? = controllerFor(context).exportStyle(session)

internal fun citationUsesCsl(session: Session?, enabled: Boolean = true): Boolean = enabled && session?.debugCitationStyleId != null
internal fun citationOptionRestriction(context: Context, session: Session?, search: SearchState, enabled: Boolean = true): String? {
    if (!enabled) return null
    val styleId = session?.debugCitationStyleId ?: return null
    val choice = controllerFor(context).state.value.choices.firstOrNull { it.id == styleId }
    if (choice?.disabledReason != null) return choice.disabledReason
    if (search.savedOptions().needsApa) return "Remove APA-only options before using this citation style."
    return citationRestriction(choice?.originalId ?: styleId, search.style, search.selectedItems().size, search.page, search.prefix)
}
internal suspend fun renderCitationPreview(context: Context, session: Session, search: SearchState, citationContext: List<CitationItem>, enabled: Boolean = true): String? {
    if (!enabled) return null
    val id = session.debugCitationStyleId ?: return null
    return controllerFor(context).render(session.sourceName, id, session.debugCitationLanguage, search.selectedItems(), search.style, search.page.trim(), search.prefix.trim(), citationContext)
}

@Composable private fun controller(context: Context): StyleController {
    val activity = context as ComponentActivity
    return remember(activity) { ViewModelProvider(activity, StyleController.Factory(activity.applicationContext))[StyleController::class.java] }
}

@Composable
internal fun CitationStyleSession(context: Context, session: Session?, enabled: Boolean, importsEnabled: Boolean, active: Boolean, loaded: Boolean, onStyleChange: (String?) -> Boolean, onAutoLanguageChange: (String) -> Boolean) {
    val vm = controller(context)
    val state by vm.state.collectAsState()
    SideEffect { vm.setEnabled(enabled && active, importsEnabled) }
    DisposableEffect(vm) { onDispose { vm.setEnabled(false) } }
    LaunchedEffect(loaded, enabled, importsEnabled, active, session?.sourceName, session?.debugCitationStyleId, session?.debugCitationLanguage, session?.debugCitationLanguageExplicit) {
        vm.setEnabled(enabled && active, importsEnabled)
        if (loaded) {
            if (enabled && active && session != null) vm.activate(session.sourceName, session.debugCitationStyleId, session.debugCitationLanguage, session.debugCitationLanguageExplicit)
            else vm.leave()
        }
    }
    LaunchedEffect(state.requestedLanguage, session?.debugCitationLanguage, active) {
        if (enabled && active && state.requestedLanguage != null && state.requestedLanguage != session?.debugCitationLanguage) onAutoLanguageChange(state.requestedLanguage!!)
    }
    LaunchedEffect(state.failedLanguage, session?.debugCitationLanguage, active) {
        if (enabled && active && state.failedLanguage != null && state.failedLanguage == session?.debugCitationLanguage) onAutoLanguageChange("en-US")
    }
    LaunchedEffect(state.failedWarmup, session?.debugCitationStyleId, active) {
        if (enabled && active && state.failedWarmup != null && state.failedWarmup == session?.debugCitationStyleId) onStyleChange(null)
    }
}

@Composable
internal fun CitationStyleSubtitle(context: Context, session: Session?, enabled: Boolean) {
    val state by controller(context).state.collectAsState()
    val text = citationSubtitle(enabled, session?.debugCitationStyleId, state.ready,
        session?.debugCitationLanguage ?: "en-US", state.choices)
    if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun CitationStyleBanner(context: Context, session: Session?, enabled: Boolean, configuredStyle: String?, onFallback: () -> Boolean) {
    val vm = controller(context)
    val state by vm.state.collectAsState()
    when (citationBanner(enabled, configuredStyle, session?.debugCitationStyleId, state.preparing, state.failedStyle)) {
        CitationBanner.None -> Unit
        CitationBanner.Preparing -> DocumentTonalBanner {
            Text("Preparing citation style", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { if (onFallback()) vm.cancel() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel", maxLines = 1) }
        }
        CitationBanner.Failed -> DocumentTonalBanner {
            Text("Citation style could not be prepared.", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { if (onFallback()) vm.cancel() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Use built-in style", maxLines = 1) }
        }
    }
}

@Composable
private fun SettingsFallbackMessage(message: String?, dismiss: () -> Unit) {
    if (message == null) return
    Column(Modifier.fillMaxWidth()) {
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = dismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dismiss") }
    }
}

internal fun settingsSectionVisible(enabled: Boolean, bundled: Boolean = false): Boolean = citationStylesAvailable(enabled, bundled)

@Composable
internal fun SettingsExtraSection(settings: Settings, store: SettingsStore, onStatusChange: (String) -> Unit) {
    if (!settingsSectionVisible(settings.customCitationStyles, StyleRegistry.hasBundledStyles)) return
    val activity = LocalContext.current as ComponentActivity
    val vm = remember(activity) {
        ViewModelProvider(activity, StyleController.Factory(activity.applicationContext))
            .get("settings-style-picker", StyleController::class.java)
    }
    val scope = rememberCoroutineScope()
    val bindings = OptionalSettingsBindings(settings.styleId, settings.languageTag,
        { value -> scope.launch { store.setStyleId(value) } },
        { value -> scope.launch { store.setLanguageTag(value) } })
    DisposableEffect(vm, settings.customCitationStyles) {
        vm.setEnabled(true, settings.customCitationStyles)
        onDispose { vm.setEnabled(false) }
    }
    LaunchedEffect(vm, settings.customCitationStyles) { vm.refreshInventory() }
    SettingsDivider()
    CitationStylePicker(vm, bindings.styleId, bindings.languageTag ?: "en-US", bindings.languageTag != null, true,
        { value -> bindings.chooseStyle(value); true },
        { value -> bindings.chooseLanguage(value); true },
        { bindings.chooseLanguage(null); true }, settings.styleMessage, settings.languageMessage,
        { scope.launch { store.updateOptionalSelection(::dismissStyleMessage) } },
        { scope.launch { store.updateOptionalSelection(::dismissLanguageMessage) } }, onStatusChange, settings.customCitationStyles)
}

@Composable
private fun CitationStylePicker(vm: StyleController, styleId: String?, language: String, explicit: Boolean, settingsMode: Boolean,
                                onStyleChange: (String?) -> Boolean, onLanguageChange: (String) -> Boolean, onUseStyleLanguage: () -> Boolean,
                                styleMessage: String?, languageMessage: String?, dismissStyle: () -> Unit, dismissLanguage: () -> Unit,
                                onStatusChange: (String) -> Unit, importsEnabled: Boolean) {
    val state by vm.state.collectAsState()
    LaunchedEffect(state.message) { onStatusChange(state.message) }
    var expanded by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<StyleChoice?>(null) }
    var languageExpanded by remember { mutableStateOf(false) }
    var removingLocale by remember { mutableStateOf<LocaleMetadata?>(null) }
    val localePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importLocale) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importStyle) }
    val visibleChoices = state.choices.filter { importsEnabled || it.source != StyleSource.PRIVATE }
    val visibleLocales = if (importsEnabled) state.locales else emptyList()
    val visibleExplicit = explicit && (importsEnabled || language.equals("en-US", true))
    val visibleLanguage = if (visibleExplicit || importsEnabled) language else "en-US"
    val selected = visibleChoices.firstOrNull { it.id == styleId }?.title
        ?: if (settingsMode && styleId != null) "Unavailable style" else "APA 7 (built-in)"
    Column(Modifier.fillMaxWidth()) {
        val currentChoice = visibleChoices.firstOrNull { it.id == styleId }
        SettingsListRow("Citation style", if (settingsMode) selected else "$selected · ${styleLanguageSummary(styleId, language)}", supporting = {
            SettingsFallbackMessage(styleMessage, dismissStyle)
            if (settingsMode) Text("Applies to citations you insert from now on and to export. Earlier citations in a session are re-rendered at export; citations from older files stay as they are.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            resolveStyleLanguage(currentChoice, visibleLanguage, visibleExplicit, visibleLocales).note?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.previewing) {
                Text("Preparing style preview", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = vm::cancelPreview, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel preview") }
            }
            if (state.preparing) {
                Text("Preparing citation style", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { if (onStyleChange(null)) vm.cancel() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            }
        }) { expanded = true }
        if (expanded) SettingsPickerSheet("Citation style", { expanded = false }) {
            visibleChoices.forEach { choice ->
                val resolution = resolveStyleLanguage(choice, visibleLanguage, visibleExplicit, visibleLocales)
                val shownLanguage = if (choice.id == styleId) visibleLanguage else resolution.tag
                SettingsChoiceRow(choice.title + if (choice.source == StyleSource.PRIVATE) " · Imported" else "",
                    selected = choice.id == styleId,
                    enabled = choice.disabledReason == null && choice.id !in state.failedIds && !state.importing,
                    onClick = { expanded = false; onStyleChange(choice.id) },
                    supporting = {
                        if (choice.dependent) Text(DEPENDENT_STYLE_NOTE, style = MaterialTheme.typography.bodySmall)
                        Text(styleLanguageSummary(choice.id, shownLanguage), style = MaterialTheme.typography.bodySmall)
                        resolution.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        (if (choice.id in state.failedIds) "Failed to load." else choice.disabledReason)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }, trailing = if (choice.source == StyleSource.PRIVATE) ({
                        TextButton(enabled = !state.importing, onClick = { expanded = false; removing = choice }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove") }
                    }) else null)
            }
            if (importsEnabled) SettingsListRow("Import style (.csl)", enabled = !state.importing) {
                expanded = false
                try { picker.launch(arrayOf("*/*")) } catch (_: Exception) { vm.pickerError() }
            }
        }
        SettingsDivider()
        SettingsListRow("Citation language", if (settingsMode && !visibleExplicit) "Automatic" else if (visibleLanguage.equals("en-US", true)) "English (US), bundled" else visibleLanguage, supporting = {
            SettingsFallbackMessage(languageMessage, dismissLanguage)
            if (styleId == null) Text("Language applies to CSL styles; the built-in citation style uses English.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }) { languageExpanded = true }
        if (languageExpanded) SettingsPickerSheet("Citation language", { languageExpanded = false }) {
            SettingsChoiceRow("Use style language (automatic)", !visibleExplicit, enabled = !state.importing, onClick = { languageExpanded = false; onUseStyleLanguage() })
            SettingsChoiceRow("English (US), bundled", visibleExplicit && visibleLanguage.equals("en-US", true), enabled = !state.importing, onClick = { languageExpanded = false; onLanguageChange("en-US") })
            visibleLocales.forEach { locale ->
                SettingsChoiceRow(locale.tag, explicit && language.equals(locale.tag, true), enabled = !state.importing,
                    onClick = { languageExpanded = false; onLanguageChange(locale.tag) },
                    trailing = { TextButton(enabled = !state.importing, onClick = { languageExpanded = false; removingLocale = locale }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove") } })
            }
            if (importsEnabled) SettingsListRow("Import language (locale .xml)", enabled = !state.importing) {
                languageExpanded = false
                try { localePicker.launch(arrayOf("*/*")) } catch (_: Exception) { vm.pickerError() }
            }
        }
    }
    state.preview?.let { preview ->
        AlertDialog(onDismissRequest = vm::closePreview, title = { Text("Preview: ${preview.title}") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                preview.rows.forEach { row ->
                    Text(row.label, style = MaterialTheme.typography.titleSmall)
                    Text("Parenthetical: ${row.parenthetical}")
                    Text("Narrative: ${row.narrative}")
                    Text("Reference: ${row.bibliography}")
                    Spacer(Modifier.height(8.dp))
                }
            } }, confirmButton = { TextButton(onClick = vm::closePreview) { Text("Done") } })
    }
    if (importsEnabled) removingLocale?.let { locale ->
        AlertDialog(shape = RoundedCornerShape(28.dp), onDismissRequest = { removingLocale = null }, title = { Text("Remove imported language?") },
            text = { Text("Remove ${locale.tag} from this device?") },
            confirmButton = { TextButton(onClick = {
                removingLocale = null
                vm.removeLocale(locale)
            }) { Text("Remove") } }, dismissButton = { TextButton(onClick = { removingLocale = null }) { Text("Cancel") } })
    }
    if (importsEnabled) removing?.let { choice ->
        AlertDialog(shape = RoundedCornerShape(28.dp), onDismissRequest = { removing = null }, title = { Text("Remove imported style?") },
            text = { Text("Remove ${choice.title} from this device?") },
            confirmButton = { TextButton(onClick = {
                removing = null
                vm.removeStyle(choice)
            }) { Text("Remove") } }, dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } })
    }
}

internal fun citationInsertionNote(fallback: Boolean, rendered: Boolean): String = when {
    fallback -> " — CSL unavailable; used the built-in citation style."
    rendered -> " — CSL citation."
    else -> ""
}
internal fun citationPreviewNote(): String = "CSL citation is generated on insertion."
