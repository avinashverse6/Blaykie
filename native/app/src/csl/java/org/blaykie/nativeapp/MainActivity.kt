package org.blaykie.nativeapp

import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import org.blaykie.nativeapp.library.ShareInbox
import org.blaykie.nativeapp.library.ShareReview
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.blaykie.nativeapp.account.AccountController
import org.blaykie.nativeapp.account.AccountGate
import org.blaykie.nativeapp.account.AccountScreen
import org.blaykie.nativeapp.account.accountSupportingLine
import org.blaykie.nativeapp.account.AccountState
import org.blaykie.nativeapp.account.AccountStore
import org.blaykie.nativeapp.account.AndroidKeyCipher
import org.blaykie.nativeapp.citation.style.SettingsExtraSection
import org.blaykie.nativeapp.citation.CitationSearchController
import org.blaykie.nativeapp.citation.style.builtInSession
import org.blaykie.nativeapp.citation.style.CitationStyleBanner
import org.blaykie.nativeapp.citation.style.reconcileAvailableSelections
import org.blaykie.nativeapp.citation.style.sessionStyle
import org.blaykie.nativeapp.citation.style.withSessionSelection
import org.blaykie.nativeapp.citation.style.inventoryRevision
import org.blaykie.nativeapp.csl.StyleRegistry
import org.blaykie.nativeapp.csl.LocaleImportStore
import org.blaykie.nativeapp.csl.styleChoices
import org.blaykie.nativeapp.citation.style.CitationStyleSession
import org.blaykie.nativeapp.citation.style.citationUsesCsl
import org.blaykie.nativeapp.citation.style.citationOptionRestriction
import org.blaykie.nativeapp.citation.style.renderCitationPreview
import org.blaykie.nativeapp.citation.citationStyleOptions
import org.blaykie.nativeapp.citation.style.citationInsertionNote
import org.blaykie.nativeapp.citation.style.acceptsCslPreview
import org.blaykie.nativeapp.citation.CitationSearchScreen
import org.blaykie.nativeapp.citation.insertionPoint
import org.blaykie.nativeapp.export.DOCX_MIME
import org.blaykie.nativeapp.render.BibliographyMenu
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import org.blaykie.nativeapp.render.MobileDocumentScreen
import org.blaykie.nativeapp.render.MobileDocumentState
import org.blaykie.nativeapp.render.SavedEditorSelection
import org.blaykie.nativeapp.export.preparePreviewReferences
import org.blaykie.nativeapp.export.ExportController
import org.blaykie.nativeapp.export.ExportPhase
import org.blaykie.nativeapp.export.beginExport
import org.blaykie.nativeapp.export.ExportScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.blaykie.nativeapp.update.UpdateController
import org.blaykie.nativeapp.update.UpdatePreferences
import org.blaykie.nativeapp.update.ReleaseInfo
import org.blaykie.nativeapp.update.UpdatePresentation
import org.blaykie.nativeapp.update.UpdatesGroup
import org.blaykie.nativeapp.update.shouldShowVersion
import kotlinx.coroutines.flow.MutableStateFlow
import org.blaykie.nativeapp.document.DocumentRepository
import org.blaykie.nativeapp.document.DocumentView
import org.blaykie.nativeapp.document.DocumentsScreen
import org.blaykie.nativeapp.document.OpenDocument
import org.blaykie.nativeapp.document.StoredDocument
import org.blaykie.nativeapp.document.importDocument
import org.blaykie.nativeapp.document.openDocument
import org.blaykie.nativeapp.document.newDocument
import org.blaykie.nativeapp.docx.WordEdit
import org.blaykie.nativeapp.docx.WordTool
import org.blaykie.nativeapp.docx.characterStyle
import org.blaykie.nativeapp.docx.inputPatch
import org.blaykie.nativeapp.docx.appendPatch
import org.blaykie.nativeapp.docx.correctedDraftPatches
import org.blaykie.nativeapp.docx.draftPatches
import org.blaykie.nativeapp.docx.DocxProject
import org.blaykie.nativeapp.docx.NotEditable
import org.blaykie.nativeapp.session.*
import java.io.File

private data class Loaded(val session: Session, val project: DocxProject)
private fun readName(context: Context, uri: Uri): String {
    return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: "Document.docx"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // DataStore is asynchronous. A small cached mode lets the initial window
        // match the last selected theme while the authoritative setting loads.
        val launchPreferences = getSharedPreferences("launch_theme", Context.MODE_PRIVATE)
        val launchTheme = ThemeMode.entries.firstOrNull { it.name == launchPreferences.getString("theme", null) } ?: ThemeMode.System
        setTheme(when (launchTheme) {
            ThemeMode.Light -> R.style.Theme_Blaykie_Light
            ThemeMode.Dark -> R.style.Theme_Blaykie_Dark
            ThemeMode.System -> R.style.Theme_Blaykie
        })
        super.onCreate(savedInstanceState)
        EvidenceHook.event("activity create saved=${savedInstanceState != null}")
        CrashLog.install(filesDir)
        val settingsStore = SettingsStore(applicationContext)
        val sessions = SessionStore(filesDir)
        val accountStore = AccountStore(filesDir, AndroidKeyCipher())
        val account = ViewModelProvider(this, AccountController.Factory(accountStore))[AccountController::class.java]
        accountController = account
        if (savedInstanceState == null) ViewModelProvider(this)[ShareInbox::class.java].accept(intent)
        if (intent.action != Intent.ACTION_SEND) account.handleOAuthCallback(intent.data)
        val citationSearch = ViewModelProvider(this, CitationSearchController.Factory(accountStore))[CitationSearchController::class.java]
        val exportController = ViewModelProvider(this, ExportController.Factory(applicationContext, sessions, accountStore))[ExportController::class.java]
        setContent {
            val settings by settingsStore.settings.collectAsState(initial = null)
            // Only changes to open/closed affect the host; search text never invalidates it.
            val citationOpen by remember(citationSearch) { citationSearch.state.map { it.open }.distinctUntilChanged() }.collectAsState(initial = false)
            val selectedTheme = settings?.theme ?: launchTheme
            val dark = when (selectedTheme) { ThemeMode.System -> isSystemInDarkTheme(); ThemeMode.Light -> false; ThemeMode.Dark -> true }
            LaunchedEffect(settings?.theme) {
                val mode = settings?.theme ?: return@LaunchedEffect
                if (launchPreferences.getString("theme", null) != mode.name) {
                    // The platform persists this app-local override for the Android 12+
                    // system splash; AUTO clears the override and follows the system.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val nightMode = when (mode) {
                            ThemeMode.System -> UiModeManager.MODE_NIGHT_AUTO
                            ThemeMode.Light -> UiModeManager.MODE_NIGHT_NO
                            ThemeMode.Dark -> UiModeManager.MODE_NIGHT_YES
                        }
                        getSystemService(UiModeManager::class.java).setApplicationNightMode(nightMode)
                    }
                    launchPreferences.edit().putString("theme", mode.name).commit()
                }
            }
            SideEffect {
                val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            val density = LocalDensity.current
            val textSize = settings?.textSize ?: TextSize.Normal
            val scaled = remember(density, textSize) { Density(density.density, density.fontScale * textSize.scale) }
            val systemAnimations = rememberSystemAnimationsEnabled()
            CompositionLocalProvider(LocalDensity provides scaled,
                LocalSystemAnimationsEnabled provides systemAnimations,
                LocalAnimationsEnabled provides animationsEnabled(settings?.animations ?: true, if (systemAnimations) 1f else 0f),
                LocalVibrationEnabled provides (settings?.vibration ?: false)) {
                MaterialTheme(colorScheme = visualColors(dark), typography = visualTypography, shapes = visualShapes) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        // The citation overlay handles its own IME inset. Everywhere else one
                        // inset takes the larger of system bars and keyboard so they never stack.
                        Box(if (citationOpen) Modifier.fillMaxSize().systemBarsPadding()
                            else Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime))) {
                            val loadedSettings = settings
                            if (loadedSettings != null) {
                                AccountGate(this@MainActivity, account) { AppScreens(this@MainActivity, settingsStore, loadedSettings, account, citationSearch, exportController, accountStore) }
                            }
                        }
                    }
                }
            }
        }
    }

    private var accountController: AccountController? = null

    override fun onStart() { super.onStart(); EvidenceHook.event("activity start") }
    override fun onResume() { super.onResume(); EvidenceHook.event("activity resume") }
    override fun onPause() { EvidenceHook.event("activity pause"); super.onPause() }
    override fun onStop() { EvidenceHook.event("activity stop"); super.onStop() }
    override fun onDestroy() { EvidenceHook.event("activity destroy changing=$isChangingConfigurations"); super.onDestroy() }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) { super.onConfigurationChanged(newConfig); EvidenceHook.event("activity configuration") }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); EvidenceHook.event("window focus=$hasFocus") }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); EvidenceHook.event("trim memory=$level") }
    override fun onLowMemory() { super.onLowMemory(); EvidenceHook.event("low memory") }

    override fun onNewIntent(intent: Intent) {
        EvidenceHook.event("activity new intent")
        super.onNewIntent(intent)
        setIntent(intent)
        ViewModelProvider(this)[ShareInbox::class.java].accept(intent)
        if (intent.action != Intent.ACTION_SEND) accountController?.handleOAuthCallback(intent.data)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AppScreens(context: Context, settingsStore: SettingsStore, settings: Settings, account: AccountController, citationSearch: CitationSearchController, exportController: ExportController, accountStore: AccountStore) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val vibrationEnabled = LocalVibrationEnabled.current
    val accountState by account.state.collectAsState()
    val searchState by citationSearch.state.collectAsState()
    val exportState by exportController.state.collectAsState()
    val scope = rememberCoroutineScope()
    var screenName by rememberSaveable { mutableStateOf(Screen.HOME.name) }
    var screen by remember { mutableStateOf(Screen.valueOf(screenName)) }
    var selectedTab by rememberSaveable(stateSaver = rootTabSaver) { mutableStateOf(RootTab.DOCUMENTS) }
    val rootHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val libraryModel = remember(context, accountStore) {
        ViewModelProvider(context as ComponentActivity, LibraryNavigationModel.Factory(accountStore))[LibraryNavigationModel::class.java]
    }
    libraryModel.accountChanged(accountState.account)
    val libraryController = libraryModel.controller
    val updateController = remember(context, settingsStore) {
        ViewModelProvider(context as ComponentActivity, UpdateController.Factory(settingsStore))[UpdateController::class.java]
    }
    val updatePreferences by settingsStore.updatePreferences.collectAsState(initial = UpdatePreferences())
    val updateStatus by updateController.status.collectAsState()
    val debugFlow = remember { UpdateDebugHook.extension?.overrideRelease ?: MutableStateFlow<ReleaseInfo?>(null) }
    val debugRelease by debugFlow.collectAsState()
    val debugSkipped by updateController.debugSkipped.collectAsState()
    val debugLater by updateController.debugLater.collectAsState()
    LaunchedEffect(debugRelease) { if (debugRelease == null) updateController.resetDebug() }
    val candidate = debugRelease ?: updatePreferences.version?.let { ReleaseInfo(it, updatePreferences.url.orEmpty(), "", "") }
    val available = candidate?.takeIf {
        shouldShowVersion(it.version, BuildConfig.VERSION_NAME, if (debugRelease != null) null else updatePreferences.skippedVersion) &&
            (debugRelease == null || !debugSkipped)
    }
    val update = UpdatePresentation(updatePreferences, updateController,
        if (debugRelease != null) "Update available: ${debugRelease!!.version}" else updateStatus,
        available, available != null && if (debugRelease != null) !debugLater else updatePreferences.laterAt == 0L,
        debugRelease != null, debugRelease)
    val updateLifecycle = (context as ComponentActivity).lifecycle
    var updateResumed by remember(updateLifecycle) { mutableStateOf(updateLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(updateLifecycle) {
        val observer = LifecycleEventObserver { _, _ -> updateResumed = updateLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        updateLifecycle.addObserver(observer)
        onDispose { updateLifecycle.removeObserver(observer) }
    }
    val documents = remember(context) { DocumentRepository(context) }
    var documentRows by remember { mutableStateOf<List<StoredDocument>>(emptyList()) }
    var activeId by rememberSaveable { mutableStateOf<String?>(null) }
    var activeStore by remember { mutableStateOf<SessionStore?>(null) }
    var session by remember { mutableStateOf<Session?>(null) }
    var project by remember { mutableStateOf<DocxProject?>(null) }
    val savedSelection = rememberSaveable(saver = SavedEditorSelection.saver) { SavedEditorSelection() }
    var mobile by remember { mutableStateOf(MobileDocumentState(selection = savedSelection)) }
    var selectedCitation by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var field by remember { mutableStateOf(TextFieldValue()) }
    // In-place paragraph editing: the tapped paragraph itself becomes the text field, so
    // the shared FocusRequester lives here and both entry paths feed `field`.
    val editorFocus = remember { FocusRequester() }
    var typing by rememberSaveable { mutableStateOf<Map<WordTool, String>>(emptyMap()) }
    var printBarBlock by remember { mutableStateOf<Int?>(null) }
    var sheetWasOpen by remember { mutableStateOf(false) }
    // The draft text is already persisted in the session; save only its selection in
    // instance state, avoiding a second copy of a potentially very long paragraph.
    var selectionBlock by rememberSaveable { mutableIntStateOf(-1) }
    var selectionStart by rememberSaveable { mutableIntStateOf(0) }
    var selectionEnd by rememberSaveable { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var selectionSync by remember { mutableStateOf(false) }
    val updateSafe = updateResumed && !loading && !selectionSync && screen == Screen.HOME && selectedTab != RootTab.LIBRARY
    DisposableEffect(updateSafe) { onDispose { if (updateSafe) updateController.cancelAll() } }
    LaunchedEffect(updateSafe, updatePreferences.automatic, debugRelease) {
        if (updateSafe && updatePreferences.automatic && debugRelease == null) updateController.checkAutomatic()
        else updateController.cancelAutomatic()
    }
    var documentStyle by remember { mutableStateOf<String?>(null) }
    var configuredStyle by remember { mutableStateOf<String?>(null) }
    var sessionSelection by remember { mutableStateOf<Session?>(null) }
    var documentLanguage by remember { mutableStateOf("en-US") }
    var documentLanguageExplicit by remember { mutableStateOf(false) }
    var observedSettingsSelection by remember { mutableStateOf(settings.styleId to settings.languageTag) }
    var message by remember { mutableStateOf("") }
    var citationNotice by rememberCitationNotice(activeId, message)
    var legacyDismissed by rememberSaveable(activeId) { mutableStateOf(false) }
    var crashText by remember { mutableStateOf("") }
    var inserting by remember { mutableStateOf(false) }
    val cslAvailable = citationStylesAvailable(settings.customCitationStyles, StyleRegistry.hasBundledStyles)
    val latestCustomStyles by rememberUpdatedState(cslAvailable)
    val latestImportsEnabled by rememberUpdatedState(settings.customCitationStyles)
    val latestSettings by rememberUpdatedState(settings)

    suspend fun resolveSelections(value: Session, style: String?, language: String, explicit: Boolean, importsEnabled: Boolean,
                                  settingsStyle: String? = style): Pair<String?, Session> {
        if (!citationStylesAvailable(importsEnabled, StyleRegistry.hasBundledStyles)) return style to builtInSession(value)
        val (choices, locales) = withContext(Dispatchers.IO) {
            val styles = runCatching { StyleRegistry.load({ context.assets.open(it) }, if (importsEnabled) java.io.File(context.filesDir, "styles") else null) }.getOrDefault(emptyList())
            val locales = if (importsEnabled) runCatching { LocaleImportStore(java.io.File(context.filesDir, "locales")).list() }.getOrDefault(emptyList()) else emptyList()
            styleChoices(styles) to locales
        }
        val selected = sessionStyle(settingsStyle, style, choices)
        val requested = OptionalSelectionState(selected, language.takeIf { explicit }, styleInitialized = true)
        return selected to reconcileAvailableSelections(requested, value, importsEnabled, StyleRegistry.hasBundledStyles, choices, locales)
    }
    suspend fun accept(loaded: Loaded, opened: OpenDocument) {
        val saved = opened.state
        val style = saved.citationStyle.takeUnless { it == "apa" }
        // Keep the journal's existing reconciliation and document choice unchanged.
        val (_, stored) = resolveSelections(loaded.session, style, saved.citationLanguage, saved.citationLanguageExplicit, latestImportsEnabled)
        if (stored != loaded.session) withContext(Dispatchers.IO) { opened.store.save(stored) }
        val (selected, effective) = resolveSelections(stored, style, saved.citationLanguage, saved.citationLanguageExplicit, latestImportsEnabled, latestSettings.styleId)
        activeStore = opened.store
        activeId = opened.id
        documentStyle = style
        documentLanguage = saved.citationLanguage
        documentLanguageExplicit = saved.citationLanguageExplicit
        configuredStyle = selected
        sessionSelection = effective
        session = stored; project = loaded.project
        val draft = stored.draft
        if (draft != null) {
            val restoreSelection = selectionBlock == draft.block
            val start = if (restoreSelection) selectionStart.coerceIn(0, draft.text.length) else 0
            val end = if (restoreSelection) selectionEnd.coerceIn(0, draft.text.length) else 0
            field = TextFieldValue(draft.text, selection = TextRange(start, end))
            selectionBlock = draft.block; selectionStart = start; selectionEnd = end
        }
    }
    val writer = remember(context) {
        ViewModelProvider(context as ComponentActivity)[SessionWriter::class.java]
    }
    fun recordDocumentState(value: Session) {
        val id = activeId ?: return
        writer.record(documents, id, value, documentStyle ?: "apa", documentLanguage, mobile.position(), documentLanguageExplicit, project?.citations(), view = mobile.view, lightPrintPage = mobile.lightPrintPage, citationLibraryGroupId = citationSearch.lastLibraryGroupId)
    }
    fun navigate(target: Screen) {
        if (target == Screen.HOME) citationNotice = null
        EvidenceHook.event("route ${target.name}")
        if (screen in setOf(Screen.DOCUMENT, Screen.MOBILE_VIEW) && target != screen && !loading) session?.let(::recordDocumentState)
        screen = target; screenName = target.name
    }
    val inbox = remember(context) { ViewModelProvider(context as ComponentActivity)[ShareInbox::class.java] }
    if (!loading && !accountState.checking && !searchState.open && (inbox.pending != null || inbox.invalid)) {
        val library by libraryController.state.collectAsState()
        if (!library.add.open && !library.manual.open && !library.showAddMenu && !library.showPermissionSheet) {
            ShareReview(inbox, accountState.account, libraryController,
                allowEditing = { account.startOAuth(writeAccess = true) }, useKey = { account.openKey(false) },
                openLibrary = { navigate(Screen.HOME); selectedTab = RootTab.LIBRARY })
        }
    }
    val draftSaver = writer.saver
    val saveFailed by writer.failed.collectAsState()
    if (saveFailed) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Changes not saved") },
            text = { Text("Your latest changes are still in memory. Check free storage and retry before leaving Blaykie.") },
            confirmButton = { TextButton(onClick = { writer.background() }) { Text("Retry save") } },
        )
    }
    val saveOnBackground by rememberUpdatedState({
        writer.background()
        if (!loading && screen != Screen.HOME) session?.let(::recordDocumentState)
        Unit
    })
    val lifecycle = (context as ComponentActivity).lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) saveOnBackground()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Accept a complete in-memory snapshot. Only flush() establishes durability.
    fun persist(value: Session): Boolean {
        val store = activeStore ?: return false
        if (session?.edits != value.edits) writer.redoHistory.clear()
        draftSaver.submit(store to value, immediate = true)
        session = value
        recordDocumentState(value)
        return true
    }
    fun syncEditor(keepDraft: Boolean): Boolean {
        val p = project ?: return false
        val s = session ?: return false
        val pending = s.draft ?: return true
        fun commitDraft(draft: Draft): Boolean {
            val previousCount = p.citationCount
            val changed = p.applyTextEdit(draft.block, field.text, draft.patches)
            val citationsChanged = previousCount != p.citationCount
            val committed = if (citationsChanged) p.blockText(draft.block) else field.text
            val updated = s.copy(edits = if (changed) s.edits + EditOperation(draft.block, field.text,
                patches = draft.patches, documentApa = citationsChanged) else s.edits,
                draft = if (keepDraft) Draft(draft.block, committed) else null)
            return if (!persist(updated)) { if (changed) p.undo(); false }
            else {
                if (changed) mobile.changed(if (citationsChanged) null else draft.block)
                if (keepDraft && committed != field.text) {
                    // The command was captured against the old labels. Never apply
                    // its stale offsets to a different word.
                    val at = inputPatch(field.text, committed).start
                    field = TextFieldValue(committed, TextRange(at))
                    selectionBlock = draft.block
                    selectionStart = at
                    selectionEnd = at
                    mobile.bodyRange = null
                    message = "Citation labels updated. Check your selection and try again."
                    return false
                }
                if (!keepDraft) {
                    // A focus-loss callback may collapse a multi-paragraph range into a
                    // different block. Do not let the retired field start another draft.
                    mobile.ribbonInput.detach()
                    typing = emptyMap()
                    mobile.bodyRange = null
                }
                message = ""
                true
            }
        }
        return try {
            try {
                commitDraft(pending)
            } catch (refusal: NotEditable) {
                val corrected = correctedDraftPatches(p.paragraphMarkup(pending.block), field.text, pending.patches)
                    ?: throw refusal
                commitDraft(pending.copy(patches = corrected))
            }
        } catch (error: NotEditable) {
            message = error.message?.take(100) ?: "That edit touches protected content."
            false
        }
    }
    var toolPage by rememberSaveable { mutableStateOf<RibbonPage?>(null) }
    val showTools = toolPage != null && session?.draft != null
    var toolStart by rememberSaveable { mutableIntStateOf(0) }
    var toolEnd by rememberSaveable { mutableIntStateOf(0) }
    fun closeTools() {
        if (toolPage == null) return
        field = field.copy(selection = TextRange(toolStart, toolEnd))
        toolPage = null
    }
    fun finishEditor(): Boolean {
        closeTools()
        return syncEditor(false)
    }
    fun openTools(page: RibbonPage = RibbonPage.Home) {
        if (loading || session?.draft == null) return
        if (toolPage != null) toolPage = page
        else if (syncEditor(true)) {
            // Keep the range stable when the keyboard gives way to the formatting controls.
            mobile.ribbonInput.detach()
            toolStart = field.selection.start
            toolEnd = field.selection.end
            toolPage = page
        }
    }
    fun wordAction(block: Int, command: WordEdit?, selection: TextRange) {
        val page = toolPage
        val draft = session?.draft ?: return
        val across = mobile.bodyRange?.takeIf { page != RibbonPage.Find && command?.span == 0 }
        if (loading || (page != RibbonPage.Find && draft.block != block && command?.span == 0)) return
        val change = when {
            command == null -> null
            across != null && (command.tool.characterStyle || command.tool == WordTool.Alignment ||
                command.tool == WordTool.Spacing || command.tool == WordTool.Heading || command.tool == WordTool.ListStyle) ->
                across.target(command)
            across != null -> { message = "Place the cursor in one paragraph for this action."; return }
            command.tool == WordTool.Break -> command.copy(typing = typing)
            else -> command
        }
        if (change != null && change.span == 0 && change.tool.characterStyle && selection.collapsed) {
            typing = typing + (change.tool to change.value)
            toolPage = page?.parent ?: page
            return
        }
        if (page == null && !syncEditor(true)) return
        val p = project ?: return
        val current = session ?: return
        try {
            val local = if (across == null) selection else TextRange(across.range.min)
            val result = changeWordDocument(p, current, across?.first ?: block, change, local, ::persist)
            if (across == null || change?.tool?.characterStyle != true) mobile.bodyRange = null
            if (!keepTypingStyle(change?.tool)) typing = emptyMap()
            field = TextFieldValue(p.blockText(result.block), result.range)
            selectionBlock = result.block
            selectionStart = result.range.start
            selectionEnd = result.range.end
            toolStart = result.range.start
            toolEnd = result.range.end
            if (keepRibbonOpen(change?.tool)) {
                toolPage = page?.parent ?: page
            } else {
                toolPage = null
                mobile.focusParagraph(result.block)
            }
            if (change != null) mobile.changed(if (result.reload) null else result.block)
            message = ""
        } catch (e: NotEditable) {
            message = e.message ?: "This selection cannot be changed."
        } catch (_: IllegalArgumentException) {
            message = "That change cannot be applied safely."
        }
    }
    fun leaveDocument(target: Screen) {
        if (loading || !finishEditor()) return
        session?.let(::recordDocumentState)
        loading = true
        scope.launch {
            try {
                if (writer.flush()) {
                    if (target == Screen.EXPORT) exportController.reset()
                    navigate(target)
                }
            } finally { loading = false }
        }
    }
    /** One shared editor buffer: the full-screen editor and the in-place paragraph field
     *  feed the same normalization, selection bookkeeping and draft persistence. */
    fun applyEditorValue(next: TextFieldValue) {
        if (loading) return
        // Normalize only newly inserted line breaks and tabs, not existing document content.
        val old = field.text; val fresh = next.text
        val fieldBefore = field.selection
        if (fresh == old) {
            if (next.selection != field.selection) typing = emptyMap()
            field = next
            selectionBlock = session?.draft?.block ?: -1
            selectionStart = next.selection.start; selectionEnd = next.selection.end
            return
        }
        var prefix = 0
        while (prefix < old.length && prefix < fresh.length && old[prefix] == fresh[prefix]) prefix++
        var suffix = 0
        while (suffix < old.length - prefix && suffix < fresh.length - prefix && old[old.lastIndex - suffix] == fresh[fresh.lastIndex - suffix]) suffix++
        if (fresh.indexOfAny(charArrayOf('\n', '\r'), prefix) in prefix until fresh.length - suffix) {
            val change = paragraphBreak(old, field.selection, fresh)
            if (change != null) {
                val block = session?.draft?.block ?: return
                wordAction(block, change, field.selection)
                return
            }
        }
        val inserted = fresh.substring(prefix, fresh.length - suffix).replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')
        val text = fresh.substring(0, prefix) + inserted + fresh.substring(fresh.length - suffix)
        field = if (fresh == text) next else next.copy(text = text, selection = TextRange(next.selection.start.coerceAtMost(text.length), next.selection.end.coerceAtMost(text.length)), composition = null)
        selectionBlock = session?.draft?.block ?: -1
        selectionStart = field.selection.start; selectionEnd = field.selection.end
        if (text != old) session?.draft?.let { draft -> session?.let { current ->
            val patch = inputPatch(old, text, fieldBefore.min, fieldBefore.max, field.selection.end).copy(style = typing)
            val previous = draft.patches.ifEmpty { draftPatches(project?.blockText(draft.block) ?: old, old) }
            val patches = previous.appendPatch(patch)
            val updated = current.copy(draft = draft.copy(text = text, patches = patches))
            writer.redoHistory.clear()
            session = updated
            activeStore?.let { store -> draftSaver.submit(store to updated) }
        } }
    }
    fun undoSession(draftBlock: Int? = null, redo: Boolean = false) {
        val current = session ?: return
        val store = activeStore ?: return
        if (loading) return
        loading = true
        scope.launch {
            try {
                val result = if (redo) writer.redo(store, current, draftBlock)
                    else writer.undo(store, current, draftBlock)
                when (result) {
                    is UndoResult.Success -> {
                        citationNotice = null
                        project = result.project; session = result.session
                        mobile.changed()
                        recordDocumentState(result.session)
                        if (draftBlock != null) {
                            val restored = checkNotNull(result.session.draft)
                            val caret = restoredCaret(current, result.session, restored, redo, field.selection.end)
                            field = TextFieldValue(restored.text, TextRange(caret))
                            typing = emptyMap()
                            selectionBlock = restored.block; selectionStart = caret; selectionEnd = caret
                            mobile.focusParagraph(selectionBlock)
                        }
                        message = ""
                    }
                    UndoResult.Empty -> message = if (redo) "Nothing to redo." else "Nothing to undo."
                    UndoResult.Failed -> message = if (redo) "Could not redo this change. Your document is unchanged."
                        else "Could not save the session. Undo was not applied."
                }
            } finally { loading = false }
        }
    }
    fun editParagraph(block: Int) {
        val p = project ?: return
        val current = session ?: return
        if (block !in 0 until p.blockCount || p.blockKind(block) in setOf("table", "other")) return
        val draft = current.draft?.takeIf { it.block == block } ?: Draft(block, p.blockText(block))
        if (persist(current.copy(draft = draft))) {
            field = TextFieldValue(draft.text)
            selectionBlock = block; selectionStart = 0; selectionEnd = 0
            EvidenceHook.event("scroll paragraph=$block caller=editParagraph")
            mobile.focusParagraph(block)
            message = ""
            navigate(Screen.EDITOR)
        }
    }
    /** In-place editing entry: the same protections, draft and message handling as the
     *  old editor's entry, but the paragraph itself becomes the field at [position]. */
    fun startInPlaceEdit(block: Int, position: Int) {
        val p = project ?: return
        val current = session ?: return
        if (block !in 0 until p.blockCount || p.blockKind(block) in setOf("table", "other")) return
        // Tapping another paragraph finishes the current one exactly like Done; a refused
        // (protected) edit keeps editing where the user already was.
        val pending = current.draft
        if (pending != null && pending.block != block && !finishEditor()) return
        val active = session ?: return
        val draft = active.draft?.takeIf { it.block == block } ?: Draft(block, p.blockText(block))
        if (persist(active.copy(draft = draft))) {
            typing = emptyMap()
            val caret = position.coerceIn(0, draft.text.length)
            field = TextFieldValue(draft.text, selection = TextRange(caret, caret))
            selectionBlock = block; selectionStart = caret; selectionEnd = caret
            EvidenceHook.event("scroll paragraph=$block caller=startInPlaceEdit")
            mobile.focusParagraph(block)
            message = ""
        }
    }
    /** Print bar action: switch to the Mobile view and start editing at the paragraph's end. */
    fun editInMobileView(block: Int) {
        printBarBlock = null
        if (mobile.view != DocumentView.Mobile) mobile.switchView(DocumentView.Mobile)
        startInPlaceEdit(block, project?.blockText(block)?.length ?: 0)
    }
    fun openCitationEditor(block: Int, number: Int) {
        val p = project ?: return
        val citation = p.citations().firstOrNull { it.block == block && it.number == number } ?: return
        val at = p.citationPosition(block, number) ?: return
        startInPlaceEdit(block, at)
        if (session?.draft?.block == block) citationSearch.openEdit(block, at, citation)
    }
    fun removeCitation(block: Int, number: Int) {
        val p = project ?: return
        val current = session ?: return
        try {
            p.removeCitation(block, number)
            val updated = current.copy(edits = current.edits + EditOperation(block, type = "removeCitation", position = number, documentApa = true),
                draft = current.draft?.takeUnless { it.block == block })
            if (!persist(updated)) p.undo()
            else {
                mobile.changed()
                message = ""
                citationNotice = CitationNotice("Citation removed.")
            }
        } catch (_: NotEditable) { message = "This citation cannot be removed safely." }
    }
    fun back() {
        when (screen) {
            Screen.EDITOR -> if (finishEditor()) navigate(Screen.DOCUMENT)
            Screen.BIBLIOGRAPHY -> navigate(Screen.DOCUMENT)
            Screen.DOCUMENT, Screen.MOBILE_VIEW -> leaveDocument(Screen.HOME)
            Screen.EXPORT -> if (exportState.phase in setOf(ExportPhase.IDLE, ExportPhase.DONE)) { exportController.reset(); navigate(Screen.DOCUMENT) } else if (exportState.phase == ExportPhase.PREPARING) exportController.cancelLookup()
            Screen.SETTINGS -> navigate(Screen.HOME)
            Screen.ABOUT, Screen.LAST_CRASH -> navigate(Screen.HOME)
            Screen.HOME -> Unit
        }
    }
    BackHandler(enabled = screen != Screen.HOME || selectedTab != RootTab.DOCUMENTS) {
        if (loading) return@BackHandler
        if (searchState.open) { EvidenceHook.event("overlay dismiss=back"); citationSearch.close() }
        else if (toolPage != null) closeTools()
        // With the keyboard open the IME consumes Back first; this finishes in-place
        // editing through the same operation as the editor's Done.
        else if (session?.draft != null) { EvidenceHook.event("edit finish=back"); finishEditor() }
        else if (screen != Screen.HOME) back()
        else selectedTab = RootTab.DOCUMENTS
    }
    LaunchedEffect(accountState.account, searchState.open) {
        if (searchState.open) citationSearch.refreshAccount()
    }
    // Part F: the focused paragraph editor's cursor handle floats over the citation sheet;
    // drop focus and hide the keyboard the moment the sheet opens, and restore the
    // in-place cursor when the sheet closes again.
    val sheetFocusManager = LocalFocusManager.current
    val sheetKeyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(searchState.open, showTools) {
        if (searchState.open || showTools) {
            sheetWasOpen = true
            sheetFocusManager.clearFocus()
            sheetKeyboard?.hide()
        } else if (sheetWasOpen) {
            sheetWasOpen = false
            if (session?.draft != null) runCatching { editorFocus.requestFocus() }
        }
    }
    suspend fun activate(opened: OpenDocument, restoring: Boolean) {
        if (!restoring) {
            writer.redoHistory.clear()
            typing = emptyMap()
            selectionBlock = -1
        }
        val loaded = Loaded(opened.ready.session, opened.ready.project)
        accept(loaded, opened)
        citationSearch.restoreLibrary(opened.state.citationLibraryGroupId)
        if (!restoring || session?.draft == null) savedSelection.range = null
        mobile = MobileDocumentState(opened.state.position, opened.state.view, opened.state.lightPrintPage, savedSelection)
        selectedCitation = null
        session?.let(::recordDocumentState)
        if (!restoring) navigate(Screen.DOCUMENT)
        else if (screen == Screen.EDITOR && session?.draft == null) navigate(Screen.DOCUMENT)
    }
    LaunchedEffect(Unit) {
        try {
            // A retained writer may still own the final keystroke from before rotation.
            while (!writer.flush()) writer.failed.first { !it }
            val id = activeId
            if (screen in setOf(Screen.DOCUMENT, Screen.EDITOR, Screen.EXPORT, Screen.BIBLIOGRAPHY, Screen.MOBILE_VIEW)) {
                val opened = withContext(Dispatchers.IO) { id?.let(documents::openDocument) }
                if (opened == null) navigate(Screen.HOME) else activate(opened, restoring = true)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { navigate(Screen.HOME); message = "Could not restore the document." }
        finally { loading = false }
    }
    LaunchedEffect(screen) {
        if (screen == Screen.HOME) documentRows = withContext(Dispatchers.IO) { documents.list() }
    }
    fun createBlank(name: String) {
        if (loading) return
        loading = true
        message = ""
        scope.launch {
            try {
                val opened = withContext(Dispatchers.IO) { documents.newDocument(name) }
                activate(opened, restoring = false)
                startInPlaceEdit(0, 0)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message = "Could not create the document. Check free storage." }
            finally { loading = false }
        }
    }
    fun openDocument(id: String) {
        if (loading) return
        loading = true; message = ""
        scope.launch {
            try {
                val opened = withContext(Dispatchers.IO) { documents.openDocument(id) }
                if (opened != null) activate(opened, restoring = false) else message = "Could not open this document."
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message = "Could not open this document." }
            finally { loading = false }
        }
    }
    fun renameDocument(id: String, name: String) {
        scope.launch {
            try {
                documentRows = withContext(Dispatchers.IO) {
                    val current = checkNotNull(documents.load(id))
                    checkNotNull(documents.saveState(id, current.state.copy(displayName = name)))
                    documents.list()
                }
                message = ""
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message = "Could not rename this document." }
        }
    }
    fun deleteDocument(id: String) {
        if (loading) return
        loading = true
        scope.launch {
            try {
                val refreshed = withContext(Dispatchers.IO) {
                    if (documents.delete(id)) documents.list() else null
                }
                if (refreshed == null) {
                    message = "Could not delete this document."
                } else {
                    if (activeId == id) {
                        activeId = null; activeStore = null; session = null; project = null
                        mobile = MobileDocumentState(); selectedCitation = null
                        navigate(Screen.HOME)
                    }
                    documentRows = refreshed
                    message = ""
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message = "Could not delete this document." }
            finally { loading = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            loading = true; message = ""
            try {
                val opened = withContext(Dispatchers.IO) {
                    val name = readName(context, uri)
                    require(name.endsWith(".docx", ignoreCase = true))
                    val input = context.contentResolver.openInputStream(uri) ?: error("Unable to open source")
                    input.use { documents.importDocument(uri.toString(), name, it) }
                }
                activate(opened, restoring = false)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                message = if (e is org.blaykie.nativeapp.docx.UnsafeDocxException) e.message.orEmpty() else "This file could not be opened as a Word document."
                documentRows = withContext(Dispatchers.IO) { documents.list() }
            } finally { loading = false }
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DOCX_MIME)) { uri -> exportController.destination(uri) }
    LaunchedEffect(exportState.phase) {
        if (exportState.phase == ExportPhase.CHOOSE && exportController.chooserLaunched()) {
            try { exportPicker.launch(exportState.name) } catch (_: Exception) { exportController.destination(null); exportController.message("Could not open the save dialog.") }
        }
    }
    fun sendExport(open: Boolean) {
        val file = exportState.shareFile ?: return
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
            val intent = if (open) Intent(Intent.ACTION_VIEW).setDataAndType(uri, DOCX_MIME) else Intent(Intent.ACTION_SEND).setType(DOCX_MIME).putExtra(Intent.EXTRA_STREAM, uri)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData = ClipData.newUri(context.contentResolver, "Exported document", uri)
            context.startActivity(if (open) intent else Intent.createChooser(intent, "Share document"))
        } catch (_: ActivityNotFoundException) { exportController.message(if (open) "No app is available to open a .docx." else "Could not open the share sheet.") }
        catch (_: Exception) { exportController.message(if (open) "Could not open the document." else "Could not open the share sheet.") }
    }
    val useBuiltInForCurrentSession: () -> Boolean = {
        val selection = sessionSelection
        if (selection == null) false else {
            sessionSelection = selection.copy(debugCitationStyleId = null)
            configuredStyle = null
            true
        }
    }
    val removalRevision by inventoryRevision.collectAsState()
    LaunchedEffect(settings.styleId, settings.languageTag, settings.customCitationStyles, removalRevision, activeId) {
        val selection = settings.styleId to settings.languageTag
        val previous = observedSettingsSelection
        observedSettingsSelection = selection
        if (!settings.customCitationStyles) exportController.disableOptionalExport()
        val current = session ?: return@LaunchedEffect
        val languageChanged = selection.second != previous.second
        val language = if (languageChanged) selection.second ?: "en-US" else documentLanguage
        val explicit = if (languageChanged) selection.second != null else documentLanguageExplicit
        selectionSync = true
        try {
            val (selected, resolved) = resolveSelections(current, documentStyle, language, explicit, settings.customCitationStyles, selection.first)
            val latest = session
            if (latest != null && latest.sourceName == current.sourceName) {
                // Language settings retain their existing per-document behavior; style is transient.
                if (languageChanged) {
                    val (_, stored) = resolveSelections(latest, documentStyle, language, explicit, settings.customCitationStyles)
                    val previousLanguage = documentLanguage to documentLanguageExplicit
                    documentLanguage = language; documentLanguageExplicit = explicit
                    if (!persist(stored)) {
                        documentLanguage = previousLanguage.first; documentLanguageExplicit = previousLanguage.second
                        return@LaunchedEffect
                    }
                }
                configuredStyle = selected
                sessionSelection = resolved
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { message = "Could not load the session settings." }
        finally { selectionSync = false }
    }
    val effectiveSession = session?.let { current -> sessionSelection?.let { withSessionSelection(current, it) } ?: current }
    val saveAutomaticCitationLanguage: (String) -> Boolean = { tag ->
        val selection = sessionSelection
        if (selection == null) false else { sessionSelection = selection.copy(debugCitationLanguage = tag); true }
    }
    CitationStyleSession(context, effectiveSession, cslAvailable, settings.customCitationStyles, screen in setOf(Screen.DOCUMENT, Screen.MOBILE_VIEW, Screen.EDITOR, Screen.EXPORT, Screen.BIBLIOGRAPHY), !loading && !selectionSync, saveAutomaticCitationLanguage)
    if (loading || selectionSync) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    /** Part D: a tap on a paragraph opens the citation sheet directly, at the tapped position. */
    fun citationAtParagraph(block: Int, position: Int) {
        val p = project ?: return
        if (block !in 0 until p.blockCount || p.blockKind(block) in setOf("table", "other")) return
        citationSearch.open(block, position, citationSearch.lastLibraryGroupId)
    }
    /** Shared by the editor-entry and document-entry sheets; insertion itself is unchanged. */
    fun insertCitationAction() {
        val p = project; val s = effectiveSession; val snapshot = searchState; val items = snapshot.selectedItems()
        if (items.isEmpty()) citationSearch.message("Select a reference first.")
        else if (p != null && s != null) {
            val chosen = snapshot.documentItems(s, items)
            fun insert(preview: String?) {
                val current = session
                if (current == null || current.sourceName != s.sourceName || project !== p || citationSearch.state.value != snapshot) {
                    if (citationSearch.state.value.open) citationSearch.message("Selection changed. Please try again.")
                    return
                }
                try {
                    val edit = snapshot.editNumber
                    val page = snapshot.page.trim(); val prefix = snapshot.prefix.trim()
                    val options = snapshot.savedOptions()
                    val citation = if (edit != null) p.editCitation(snapshot.block, edit, snapshot.style, page, prefix, options, preview)
                        else {
                            p.insertCitation(snapshot.block, snapshot.position, snapshot.position, chosen, snapshot.style, page, prefix, preview, options)
                            p.citations().last().text
                        }
                    val operation = EditOperation(block = snapshot.block, type = if (edit == null) "citation" else "editCitation",
                        position = edit ?: snapshot.position, items = if (edit == null) items else emptyList(), itemLibraries = if (edit == null) snapshot.itemLibraries() else emptyList(),
                        style = snapshot.style, page = page, prefix = prefix, previewText = preview, citationOptions = options, documentApa = true)
                    // In-place editing keeps its draft so the cursor can land right after
                    // the new citation; without editing the draft stays cleared as before.
                    val pendingDraft = current.draft
                    val continuing = pendingDraft != null && pendingDraft.block == snapshot.block
                    val nextDraft = if (continuing) Draft(snapshot.block, p.blockText(snapshot.block)) else null
                    if (!persist(current.copy(edits = current.edits + operation, draft = nextDraft))) p.undo()
                    else {
                        successHaptic(haptic, vibrationEnabled, HapticEvent.CITATION_SAVED)
                        EvidenceHook.event("overlay dismiss=save"); citationSearch.requestExit {
                            citationSearch.close(); mobile.changed(); EvidenceHook.event("scroll paragraph=${snapshot.block} caller=saveCitation"); mobile.focusParagraph(snapshot.block); navigate(Screen.DOCUMENT)
                            if (continuing) {
                                val text = p.blockText(snapshot.block)
                                val number = edit ?: p.citations().last().number
                                val found = p.citationPosition(snapshot.block, number) ?: -1
                                val cursor = (if (found >= 0) found + citation.length else snapshot.position)
                                    .coerceIn(0, text.length)
                                field = TextFieldValue(text, TextRange(cursor, cursor))
                                selectionBlock = snapshot.block; selectionStart = cursor; selectionEnd = cursor
                            }
                        }
                        message = ""
                        val action = if (edit == null) "Citation added" else "Citation updated"
                        citationNotice = CitationNotice(action + citationInsertionNote(preview != null))
                    }
                } catch (error: NotEditable) { citationSearch.message(error.message?.take(100) ?: "This spot is protected.") }
                catch (_: IllegalArgumentException) { citationSearch.message("Citation could not be inserted.") }
            }
            if (!citationUsesCsl(s, cslAvailable)) insert(null)
            else if (!inserting && citationOptionRestriction(context, s, snapshot, cslAvailable) == null) {
                inserting = true
                scope.launch {
                    try {
                        val existing = p.citations().flatMap { it.items }
                        val importsAtStart = latestImportsEnabled
                        val preview = renderCitationPreview(context, s, snapshot, existing + chosen, latestCustomStyles, chosen)
                        if (latestCustomStyles && (latestImportsEnabled || !importsAtStart) &&
                            acceptsCslPreview(s, sessionSelection, preview)) {
                            insert(preview)
                        } else if (citationSearch.state.value == snapshot) {
                            citationSearch.message("No citation inserted. Retry when the style is ready or choose another style.")
                        }
                    } finally { inserting = false }
                }
            }
        }
    }
    val editControls: @Composable () -> Unit = {
        val active = project
        val block = session?.draft?.block
        if (active != null && block != null) {
            ParagraphEditBar(active, mobile, block, patches = session?.draft?.patches.orEmpty(),
                selection = if (showTools) TextRange(toolStart, toolEnd) else field.selection,
                length = field.text.length, typing = typing, page = toolPage, onPage = ::openTools, onClose = ::closeTools,
                onCite = {
                    val selected = mobile.bodyRange
                    closeTools()
                    val draft = session?.draft
                    val position = insertionPoint(field.selection.start, field.selection.end, field.text.length)
                    if (draft != null && syncEditor(true)) {
                        if (selected == null) citationAtParagraph(draft.block, position)
                        else {
                            val end = selected.endOffset { active.blockText(it).length }
                            startInPlaceEdit(selected.last, end)
                            if (session?.draft?.block == selected.last) citationAtParagraph(selected.last, end)
                        }
                    }
                },
                onUndo = {
                    closeTools()
                    val currentBlock = session?.draft?.block
                    if (currentBlock != null && syncEditor(true)) undoSession(currentBlock)
                },
                apply = ::wordAction,
            )
        }
    }
    when (screen) {
        Screen.HOME -> rootHolder.SaveableStateProvider("home") { HomeScreen(documentRows, message,
            onAdd = {
                try { picker.launch(arrayOf(DOCX_MIME)) }
                catch (_: Exception) { message = "Could not open the file picker." }
            },
            onCreate = ::createBlank, onOpen = ::openDocument, onRename = ::renameDocument, onDelete = ::deleteDocument,
            textSize = settings.textSize,
            extraStep = if (cslAvailable) HomeExtraStep("Choose your citation style", R.drawable.ic_style_format) else null,
            libraryController = libraryController, libraryGroupId = settings.libraryGroupId,
            onLibraryChoice = { id -> scope.launch { settingsStore.setLibraryGroupId(id) } },
            onSignIn = { account.openKey(false) }, onAllowEditing = { account.startOAuth(writeAccess = true) },
            onAllowNotes = { account.startOAuth(writeAccess = true, notesAccess = true) },
            selectedTab = selectedTab, screenName = screen.name, update = update,
            onSelectTab = { tab ->
                val (next, reselected) = rootTabSelection(selectedTab, tab)
                if (reselected && tab == RootTab.LIBRARY) libraryController.resetToLibraries()
                selectedTab = next
            },
            settingsContent = {
                SettingsScreen(settings, settingsStore, accountState, update = update, oauthAvailable = account.oauthAvailable, onSignIn = { account.startOAuth() }, onBack = { selectedTab = RootTab.DOCUMENTS }, onChangeKey = { account.openKey(false) }, onRemoveKey = { account.remove() }, onAbout = { navigate(Screen.ABOUT) }, onCrash = {
                    crashText = try { File(context.filesDir, "crash.log").readText() } catch (_: Exception) { "No crash recorded." }
                    navigate(Screen.LAST_CRASH)
                }, root = true)
            },
        ) }
        Screen.DOCUMENT, Screen.MOBILE_VIEW -> Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
            val p = project
            val current = session
            val store = activeStore
            val citationCount = remember(p, mobile.revision) { p?.citations()?.size ?: 0 }
            DocumentTopBar(current?.fileName.orEmpty(), citationCount, current?.edits?.size ?: 0,
                onClose = { leaveDocument(Screen.HOME) },
                editing = current?.draft != null && mobile.view == DocumentView.Mobile,
                onDone = { finishEditor() },
                onEdit = {
                    if (!loading) {
                        val anchor = mobile.position().paragraphIndex
                        val block = mobile.editableNear(anchor)
                        if (block != null) editInMobileView(block)
                        else message = "No editable paragraph is available here."
                    }
                },
                onFind = { openTools(RibbonPage.Find) },
                canRedo = writer.redoHistory.next(current) != null,
                onRedo = {
                    closeTools()
                    undoSession(session?.draft?.block, redo = true)
                },
                view = mobile.view,
                onSwitchView = { target ->
                    if (!loading && finishEditor()) {
                        printBarBlock = null
                        mobile.switchView(target)
                        session?.let(::recordDocumentState)
                    }
                },
                onUndo = {
                    closeTools()
                    val block = session?.draft?.block
                    if (block == null || syncEditor(true)) undoSession(block)
                },
                onExport = { leaveDocument(Screen.EXPORT) },
                menu = {
                    if (current != null) BibliographyMenu(current.bibliography,
                        onChange = { persist(current.copy(bibliography = it)) }, onPreview = { leaveDocument(Screen.BIBLIOGRAPHY) })
                },
            )
            CitationStyleBanner(context, effectiveSession, cslAvailable, configuredStyle, useBuiltInForCurrentSession)
            val legacyCount = remember(p, mobile.revision) { p?.legacyCitationCount() ?: 0 }
            if (showLegacyBanner(legacyCount, legacyDismissed)) {
                LegacyCitationsBanner(legacyCount) { legacyDismissed = true }
            }
            if (message.isNotEmpty()) DocumentTonalBanner { AppErrorState(message) }
            else citationNotice?.let { DocumentSuccessBanner(it.text) }
            if (p != null && current != null && store != null) {
                val inlineReferences = showInlineBibliography(current.bibliography.enabled, citationCount, legacyCount)
                val bibliography = if (!inlineReferences) null else rememberBibliographyView(
                    p, Triple(effectiveSession?.debugCitationStyleId, effectiveSession?.debugCitationLanguage, cslAvailable), current.bibliography, revision = mobile.revision, bibliographyOnly = true,
                    prepare = { progress ->
                        preparePreviewReferences(p.copyForBibliographyPreview(), true, accountStore::read, progress)
                    },
                ) { copy, allowMissing -> org.blaykie.nativeapp.export.previewBibliographyXml(context, copy, effectiveSession ?: current, cslAvailable, allowMissing) }
                DisposableEffect(p) { EvidenceHook.event("document composed"); onDispose { EvidenceHook.event("document disposed") } }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    DocumentPresentationTheme {
                        MobileDocumentScreen(p, mobile, bibliography,
                            onLightPageChanged = { session?.let(::recordDocumentState) },
                            onParagraph = { block, position ->
                                closeTools()
                                if (mobile.view == DocumentView.Print) printBarBlock = block
                                else startInPlaceEdit(block, position)
                            },
                            onCitation = { block, number ->
                                closeTools()
                                if (syncEditor(true)) selectedCitation = block to number
                            },
                            editingBlock = session?.draft?.block,
                            editorText = if (showTools) field.copy(selection = TextRange(toolStart, toolEnd)) else field,
                            onEditorChange = { applyEditorValue(it) }, editorFocus = editorFocus,
                            patches = session?.draft?.patches.orEmpty(), previewSelection = showTools,
                            updateBlock = { index, value ->
                                if (session?.draft?.block == index) applyEditorValue(value)
                            },
                            replaceRange = { index, command -> wordAction(index, command, TextRange(command.start)) })
                    }
                }
                selectedCitation?.let { (block, number) ->
                    val editable = p.citations().any { it.block == block && it.number == number }
                    AlertDialog(onDismissRequest = { selectedCitation = null }, title = { Text("Citation") },
                        confirmButton = {
                            if (editable) TextButton(onClick = { selectedCitation = null; openCitationEditor(block, number) }) { Text("Edit") }
                            else TextButton(onClick = { selectedCitation = null; removeCitation(block, number) }) { Text("Remove") }
                        },
                        dismissButton = {
                            if (editable) TextButton(onClick = { selectedCitation = null; removeCitation(block, number) }) { Text("Remove") }
                            if (current.edits.isNotEmpty()) TextButton(onClick = { selectedCitation = null; undoSession(session?.draft?.block) }) { Text("Undo") }
                            TextButton(onClick = { selectedCitation = null }) { Text("Cancel") }
                        },
                    )
                }
            }
            if (mobile.view == DocumentView.Mobile) editControls()
            }
            if (printBarBlock != null && mobile.view == DocumentView.Print) {
                Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
                    PrintParagraphBar(
                        onCite = { printBarBlock?.let { block ->
                            citationAtParagraph(block, project?.blockText(block)?.length ?: 0)
                        } },
                        onEditInMobile = { printBarBlock?.let { block -> editInMobileView(block) } },
                    )
                }
            }
            // Part D: a paragraph tap opens the citation sheet directly over the document.
            if (searchState.open) {
                val sheetBlock = searchState.block
                CitationSearchScreen(searchState, citationSearch,
                    paragraph = project?.let { pr -> sheetBlock.takeIf { it in 0 until pr.blockCount }?.let(pr::blockText) } ?: field.text,
                    onCancel = { citationSearch.close() }, onAddKey = { account.openKey(false) },
                    cslSelected = citationUsesCsl(effectiveSession, cslAvailable), restriction = citationOptionRestriction(context, effectiveSession, searchState, cslAvailable), inserting = inserting,
                    session = effectiveSession, existingCitations = project?.citations()?.flatMap { it.items }.orEmpty(),
                    onInsert = { insertCitationAction() },
                    styleOptions = citationStyleOptions, currentStyleId = settings.styleId,
                    onStyleChange = { id -> scope.launch { settingsStore.setStyleId(id) } })
            }
        }
        Screen.EDITOR -> Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                ParagraphEditorTopBar(session?.draft?.block) { if (finishEditor()) navigate(Screen.DOCUMENT) }
                if (message.isNotEmpty()) DocumentTonalBanner { AppErrorState(message) }
                ParagraphTextField(value = field, onValueChange = { applyEditorValue(it) },
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp))
                if (showTools) editControls() else ParagraphEditorActions(onFormat = { openTools() }, onInsert = {
                    val draft = session?.draft
                    val position = insertionPoint(field.selection.start, field.selection.end, field.text.length)
                    if (draft != null && syncEditor(true)) citationSearch.open(draft.block, position, citationSearch.lastLibraryGroupId)
                }, onUndo = {
                    val currentBlock = session?.draft?.block
                    if (currentBlock != null && syncEditor(true)) undoSession(currentBlock)
                })
            }
            if (searchState.open) {
                CitationSearchScreen(searchState, citationSearch, paragraph = field.text, onCancel = { citationSearch.close() }, onAddKey = { account.openKey(false) },
                    cslSelected = citationUsesCsl(effectiveSession, cslAvailable), restriction = citationOptionRestriction(context, effectiveSession, searchState, cslAvailable), inserting = inserting,
                    session = effectiveSession, existingCitations = project?.citations()?.flatMap { it.items }.orEmpty(),
                    onInsert = { insertCitationAction() },
                    styleOptions = citationStyleOptions, currentStyleId = settings.styleId,
                    onStyleChange = { id -> scope.launch { settingsStore.setStyleId(id) } })
            }
        }
        Screen.BIBLIOGRAPHY -> {
            val p = project
            val current = session
            val store = activeStore
            if (p != null && current != null && store != null) BibliographyPreviewScreen(
                p, Triple(effectiveSession?.debugCitationStyleId, effectiveSession?.debugCitationLanguage, cslAvailable), current.bibliography,
                onClose = { back() },
                prepare = { progress ->
                    preparePreviewReferences(store, current.sourceName, current.bibliography.enabled, accountStore::read, progress)
                },
            ) { copy, allowMissing ->
                org.blaykie.nativeapp.export.previewBibliographyXml(context, copy, effectiveSession ?: current, cslAvailable, allowMissing)
            }
        }
        Screen.EXPORT -> project?.let { p ->
            ExportScreen(p, exportState, exportController, onExport = { effectiveSession?.let { beginExport(context, exportController, it, cslAvailable, checkNotNull(activeStore)) } }, onClose = { back() }, onAddKey = { account.openKey(false) }, onShare = { sendExport(false) }, onOpen = { sendExport(true) })
        }
        Screen.SETTINGS -> SettingsScreen(settings, settingsStore, accountState, update = update, oauthAvailable = account.oauthAvailable, onSignIn = { account.startOAuth() }, onBack = { navigate(Screen.HOME) }, onChangeKey = { account.openKey(false) }, onRemoveKey = { account.remove() }, onAbout = { navigate(Screen.ABOUT) }, onCrash = {
            crashText = try { File(context.filesDir, "crash.log").readText() } catch (_: Exception) { "No crash recorded." }
            navigate(Screen.LAST_CRASH)
        })
        Screen.ABOUT -> Box(Modifier.fillMaxSize().navigationEntrance()) { AboutScreen(onBack = { navigate(Screen.HOME) }, update = update) }
        Screen.LAST_CRASH -> Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("Last crash", style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = { navigate(Screen.HOME) }) { Text("Back") }
            TextButton(onClick = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Last crash", crashText)) }) { Text("Copy") }
            Text(crashText, modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = 92.dp))
        }
    }
}

/** A bounded viewport around an intrinsically tall text field. Keeping the scroll
 * outside the field lets us reveal the cursor again when only the IME size changes. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ParagraphTextField(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val requester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val density = LocalDensity.current
    val outline = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    BoxWithConstraints(modifier.background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
        .border(if (focused) 2.dp else 1.dp, outline, RoundedCornerShape(16.dp))) {
        val viewportHeight = constraints.maxHeight
        val minTextHeight = (maxHeight - 32.dp).coerceAtLeast(0.dp)
        LaunchedEffect(value.selection, layout, viewportHeight, focused) {
            val result = layout
            if (focused && result != null && result.layoutInput.text.text == value.text) {
                val caret = result.getCursorRect(value.selection.end.coerceIn(0, value.text.length))
                val margin = with(density) { 12.dp.toPx() }
                requester.bringIntoView(caret.copy(top = caret.top - margin, bottom = caret.bottom + margin))
            }
        }
        Box(Modifier.fillMaxSize().imeNestedScroll().verticalScroll(scroll).padding(16.dp)) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth().heightIn(min = minTextHeight)
                    .bringIntoViewRequester(requester).onFocusChanged { focused = it.isFocused },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                onTextLayout = { layout = it },
            )
        }
    }
}

@Composable
private fun SettingsScreen(settings: Settings, store: SettingsStore, account: AccountState, update: UpdatePresentation, oauthAvailable: Boolean, onSignIn: () -> Unit, onBack: () -> Unit, onChangeKey: () -> Unit, onRemoveKey: () -> Unit, onAbout: () -> Unit, onCrash: () -> Unit, root: Boolean = false) {
    val scope = rememberCoroutineScope()
    var dialog by rememberSaveable { mutableStateOf("") }
    var accountOpen by rememberSaveable { mutableStateOf(false) }
    var citationMessage by remember { mutableStateOf("") }
    BackHandler(enabled = accountOpen) { accountOpen = false }
    if (accountOpen) {
        Box(Modifier.fillMaxSize().navigationEntrance()) {
            AccountScreen(account, oauthAvailable, onBack = { accountOpen = false }, onSignIn = onSignIn, onChange = onChangeKey, onRemove = onRemoveKey)
        }
        return
    }
    Column(Modifier.fillMaxSize().navigationEntrance()) {
        if (root) Text("Settings", Modifier.padding(horizontal = 20.dp, vertical = 16.dp), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
        else SettingsTopBar("Settings", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 92.dp)) {
            SettingsSectionTitle("Account")
            SettingsCard { SettingsListRow("Account", accountSupportingLine(account.account)) { accountOpen = true } }
            SettingsSectionTitle("Appearance")
            SettingsCard {
                SettingsListRow("Theme", settings.theme.name) { dialog = "theme" }
                SettingsDivider()
                SettingsListRow("Text size", settings.textSize.name) { dialog = "size" }
                SettingsDivider()
                val systemAnimations = LocalSystemAnimationsEnabled.current
                SettingsSwitchRow("Animations", if (systemAnimations) "Small movements when screens and lists change. Sheets follow your phone's animation setting." else "Off because animations are turned off on your phone",
                    checked = settings.animations && systemAnimations, enabled = systemAnimations) { enabled -> scope.launch { store.setAnimations(enabled) } }
                SettingsDivider()
                SettingsSwitchRow("Vibration", "A soft tap when a citation is inserted or an item is saved", settings.vibration) { enabled -> scope.launch { store.setVibration(enabled) } }
            }
            SettingsSectionTitle("Citations")
            SettingsCard {
                SettingsExtraSection(settings, store) { citationMessage = it }
            }
            if (settings.customCitationStyles && citationMessage.isNotEmpty()) Text(citationMessage,
                Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            UpdatesGroup(update.preferences, update.controller, update.status, update.release, update.debugOverride)
            SettingsSectionTitle("About")
            SettingsCard {
                SettingsListRow("About Blaykie") { onAbout() }
                SettingsDivider()
                SettingsListRow("Last crash") { onCrash() }
                SettingsDivider()
                val context = androidx.compose.ui.platform.LocalContext.current
                val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
                SettingsInfoRow("App version", version)
            }
        }
    }
    if (dialog.isNotEmpty()) SettingsAppearancePicker(dialog, settings, store) { dialog = "" }
}
