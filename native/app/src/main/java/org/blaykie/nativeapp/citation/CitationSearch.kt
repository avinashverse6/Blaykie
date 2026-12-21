package org.blaykie.nativeapp.citation

import org.blaykie.nativeapp.EvidenceHook
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.blaykie.nativeapp.account.AccountRead
import org.blaykie.nativeapp.account.AccountStore
import org.blaykie.nativeapp.library.LibraryTools
import org.blaykie.nativeapp.session.Session
import org.blaykie.nativeapp.session.citationIdentities
import kotlinx.coroutines.CancellationException
import org.blaykie.nativeapp.docx.Citation
import org.blaykie.nativeapp.docx.CitationOptions
import org.blaykie.nativeapp.docx.LocatorLabel
import org.blaykie.nativeapp.docx.citationField
import org.blaykie.nativeapp.docx.CitationFormatting
import org.blaykie.nativeapp.docx.CitationItem
import org.blaykie.nativeapp.zotero.ZoteroClient
import org.blaykie.nativeapp.zotero.ZoteroGroup
import org.blaykie.nativeapp.zotero.ZoteroGroupsCache
import org.blaykie.nativeapp.zotero.ZoteroItem
import org.blaykie.nativeapp.zotero.ZoteroLibrary
import org.blaykie.nativeapp.zotero.ZoteroResult

internal fun searchQueryForRequest(query: String): String = query.trim()
internal fun hasUsableKey(read: AccountRead): Boolean = read is AccountRead.Present
internal fun insertionPoint(start: Int, end: Int, length: Int): Int = maxOf(start, end).coerceIn(0, length)
internal fun chosenItems(results: List<ZoteroItem>, selected: Set<Int>): List<CitationItem> =
    selected.sorted().mapNotNull { results.getOrNull(it) }.distinctBy { it.key }.map { it.citationItem() }
/** The library hint: a load failure (with Retry) or, only after a successful load, the "no groups" note. */
internal fun groupsMessage(groupsLoaded: Boolean, groups: List<ZoteroGroup>, groupsError: String?): String? = when {
    groupsError != null -> groupsError
    groupsLoaded && groups.isEmpty() -> "No groups found. Groups need read access on your Zotero key."
    else -> null
}
internal fun searchMessage(result: ZoteroResult<*>): String = when (result) {
    is ZoteroResult.InvalidKey -> "Invalid key or no access to this library."
    is ZoteroResult.RateLimited -> "Zotero rate limit reached. Please try again later."
    is ZoteroResult.NetworkFailure -> "Network error. Check your internet connection."
    is ZoteroResult.MalformedJson -> "Zotero returned invalid data."
    is ZoteroResult.EmptyLibrary -> "No references found."
    is ZoteroResult.HttpError -> if (result.status == 401) "Zotero sign-in expired. Sign in again or check your API key."
        else "Zotero error: ${result.status}"
    is ZoteroResult.Cancelled -> ""
    is ZoteroResult.Success -> ""
}
internal data class SearchState(
    val open: Boolean = false, val block: Int = 0, val position: Int = 0,
    val query: String = "", val results: List<ZoteroItem> = emptyList(), val selectedReferences: List<ZoteroItem> = emptyList(),
    val style: String = "parenthetical", val page: String = "", val prefix: String = "",
    val options: CitationOptions = CitationOptions(), val editNumber: Int? = null,
    val existingItems: List<CitationItem> = emptyList(),
    val loading: Boolean = false, val hasKey: Boolean = true, val message: String = "", val shown: Int = 20,
    val library: ZoteroLibrary = ZoteroLibrary.Personal, val groups: List<ZoteroGroup> = emptyList(),
    val groupsLoaded: Boolean = false, val groupsError: String? = null, val exiting: Boolean = false,
    val hasDownload: Boolean = false,
) {
    override fun toString() = "SearchState(redacted)"
    fun selectedItems(): List<CitationItem> = if (editNumber != null) existingItems else selectedReferences.map { it.citationItem() }
    /** Journal encoding of each selected item's library, aligned with selectedItems(). */
    fun itemLibraries(): List<String> = if (editNumber != null) emptyList()
        else List(selectedReferences.size) { library.journalValue }
    fun documentItems(session: Session, items: List<CitationItem> = selectedItems()): List<CitationItem> =
        if (editNumber != null) items else session.citationIdentities().resolve(items, itemLibraries())
    fun savedOptions(): CitationOptions = options.normalized(style, page)
    fun preview(session: Session? = null, existing: List<CitationItem> = emptyList()): String {
        val chosen = if (session == null) selectedItems() else documentItems(session)
        val pool = (existing + chosen).associateBy { it.key }.toSortedMap().values.toList()
        return CitationFormatting.citationText(chosen, style, page.trim(), prefix.trim(), pool, savedOptions())
    }
}

internal fun SearchState.toggleReference(item: ZoteroItem): SearchState {
    val updated = if (selectedReferences.any { it.key == item.key }) selectedReferences.filterNot { it.key == item.key }
        else selectedReferences + item
    // Preserve the established result ordering for selections from one search.
    val positions = results.mapIndexed { index, value -> value.key to index }.toMap()
    return copy(selectedReferences = updated.sortedBy { positions[it.key] ?: -1 })
}
internal fun SearchState.startSearch(): SearchState = copy(loading = true, results = emptyList(), shown = 20, message = "Searching Zotero...")
internal fun SearchState.withLoadedGroups(available: List<ZoteroGroup>): SearchState {
    val loaded = copy(groups = available, groupsLoaded = true, groupsError = null)
    val chosen = library as? ZoteroLibrary.Group ?: return loaded
    val group = available.firstOrNull { it.id == chosen.group.id }
    if (group != null) return loaded.copy(library = ZoteroLibrary.Group(group))
    return loaded.withLibrary(ZoteroLibrary.Personal).copy(message =
        if (selectedReferences.isEmpty()) "That group is unavailable. Showing My Library."
        else "That group is unavailable. Selection cleared. Showing My Library.")
}

internal fun SearchState.withLibrary(value: ZoteroLibrary): SearchState {
    if (library == value) return this
    return copy(library = value, loading = false, results = emptyList(), selectedReferences = emptyList(), shown = 20,
        message = if (selectedReferences.isNotEmpty()) "Selection cleared. Items in one citation must come from one library." else "")
}

/** Retains only search data across rotation. Credentials are read for each request, never in state. */
internal class CitationSearchController(private val accounts: AccountStore) : ViewModel() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = mutable
    private var job: Job? = null
    private var client: ZoteroClient? = null
    private var generation = 0
    private var groupsGeneration = 0
    private var accountGeneration = 0
    private var exitAction: (() -> Unit)? = null
    fun requestExit(action: () -> Unit) {
        if (mutable.value.exiting) return
        exitAction = action
        mutable.value = mutable.value.copy(exiting = true)
    }
    fun finishExit() {
        val action = exitAction ?: return
        exitAction = null
        action()
    }
    // UI-only scroll position retained by this ViewModel across configuration changes.
    var sheetScrollIndex = 0
        private set
    var sheetScrollOffset = 0
        private set
    fun rememberSheetScroll(index: Int, offset: Int) { sheetScrollIndex = index; sheetScrollOffset = offset }
    /** Active document's library (group id, 0 = My Library); survives close(). */
    var lastLibraryGroupId: Long = 0
        private set
    fun restoreLibrary(savedGroupId: Long) {
        lastLibraryGroupId = savedGroupId
    }
    fun open(block: Int, position: Int, savedGroupId: Long = 0) {
        close()
        val library = if (savedGroupId > 0) ZoteroLibrary.Group(ZoteroGroup(savedGroupId, "")) else ZoteroLibrary.Personal
        mutable.value = SearchState(open = true, block = block, position = position, library = library)
        lastLibraryGroupId = savedGroupId
        refreshAccount()
        loadGroups()
    }
    private fun loadGroups(force: Boolean = false) {
        val current = ++groupsGeneration
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                when (val read = accounts.read()) {
                    is AccountRead.Present -> ZoteroGroupsCache.fetch(ZoteroClient(), read.account.verified.userId, read.account.key, force)
                    else -> org.blaykie.nativeapp.zotero.GroupsLoad.Loaded(emptyList())
                }
            }
            if (current != groupsGeneration || !mutable.value.open) return@launch
            val state = mutable.value
            when (result) {
                is org.blaykie.nativeapp.zotero.GroupsLoad.Loaded -> {
                    val resolved = state.withLoadedGroups(result.groups)
                    if (state.library is ZoteroLibrary.Group && resolved.library == ZoteroLibrary.Personal) {
                        // Retire any in-flight search belonging to the unavailable group.
                        selectLibrary(ZoteroLibrary.Personal)
                    }
                    mutable.value = resolved
                }
                is org.blaykie.nativeapp.zotero.GroupsLoad.Failed ->
                    mutable.value = state.copy(groupsLoaded = false, groupsError = result.message)
            }
        }
    }
    fun retryGroups() = loadGroups(force = true)
    fun selectLibrary(library: ZoteroLibrary) {
        val state = mutable.value
        if (state.library == library) return
        lastLibraryGroupId = (library as? ZoteroLibrary.Group)?.group?.id ?: 0
        client?.cancel()
        job?.cancel()
        generation++
        // One citation never mixes libraries: switching clears the current selection.
        mutable.value = state.withLibrary(library)
    }
    fun openEdit(block: Int, position: Int, citation: Citation) {
        close()
        mutable.value = SearchState(open = true, block = block, position = position, editNumber = citation.number,
            existingItems = citation.items, style = citation.style, page = citation.page, prefix = citation.prefix,
            options = citation.options)
    }
    fun refreshAccount() {
        if (!mutable.value.open || mutable.value.editNumber != null) return
        val current = ++accountGeneration
        scope.launch {
            val (present, downloaded) = withContext(Dispatchers.IO) {
                val account = accounts.read()
                hasUsableKey(account) to (account is AccountRead.Present &&
                    accounts.metadata.belongsTo(account.account.verified.userId))
            }
            if (current == accountGeneration && mutable.value.open)
                mutable.value = mutable.value.copy(hasKey = present, hasDownload = present && downloaded)
        }
    }
    fun close() {
        sheetScrollIndex = 0; sheetScrollOffset = 0
        exitAction = null
        generation++; accountGeneration++; groupsGeneration++
        client?.cancel(); client = null; job?.cancel(); job = null
        mutable.value = SearchState()
    }
    fun query(value: String) { mutable.value = mutable.value.copy(query = value) }
    fun style(value: String) { mutable.value = mutable.value.copy(style = value) }
    fun page(value: String) { mutable.value = mutable.value.copy(page = citationField(value, 64)) }
    fun prefix(value: String) { mutable.value = mutable.value.copy(prefix = citationField(value, 160)) }
    fun suffix(value: String) { mutable.value = mutable.value.copy(options = mutable.value.options.copy(suffix = citationField(value, 160))) }
    fun label(value: LocatorLabel) { mutable.value = mutable.value.copy(options = mutable.value.options.copy(label = value)) }
    fun omitAuthor(value: Boolean) { mutable.value = mutable.value.copy(options = mutable.value.options.copy(omitAuthor = value)) }
    fun toggle(index: Int) {
        val state = mutable.value
        val item = state.results.getOrNull(index) ?: return
        mutable.value = state.toggleReference(item)
    }
    fun removeReference(key: String) { mutable.value = mutable.value.copy(selectedReferences = mutable.value.selectedReferences.filterNot { it.key == key }) }
    fun message(value: String) { mutable.value = mutable.value.copy(message = value) }
    fun showMore() { mutable.value = mutable.value.copy(shown = (mutable.value.shown + 20).coerceAtMost(mutable.value.results.size)) }
    fun searchOffline() {
        val state = mutable.value
        if (!state.open || state.library != ZoteroLibrary.Personal || !state.hasDownload) return
        client?.cancel()
        job?.cancel()
        val current = ++generation
        mutable.value = state.startSearch().copy(message = "Searching downloaded references…")
        job = scope.launch {
            try {
                val user = withContext(Dispatchers.IO) { (accounts.read() as? AccountRead.Present)?.account?.verified?.userId }
                    ?: error("Account unavailable")
                val result = LibraryTools(accounts, ::ZoteroClient).offline(user, state.query, 201)
                if (current != generation || !mutable.value.open || mutable.value.library != state.library) return@launch
                val whenSaved = result.updated?.let { java.text.DateFormat.getDateInstance().format(java.util.Date(it)) }
                mutable.value = mutable.value.copy(loading = false, results = result.items.take(200),
                    message = if (whenSaved == null) "Download My Library first."
                    else if (result.items.size > 200) "First 200 offline matches · $whenSaved. Refine the search."
                    else "Offline · ${result.items.size} matches · $whenSaved")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (current == generation) mutable.value = mutable.value.copy(loading = false,
                    message = "Offline references unavailable. Refresh the download in My Library.")
            }
        }
    }

    fun search() {
        val query = searchQueryForRequest(mutable.value.query)
        if (query.isEmpty()) { message("Type something to search."); return }
        client?.cancel(); job?.cancel()
        val current = ++generation
        EvidenceHook.event("search started")
        val requestClient = ZoteroClient(); client = requestClient
        mutable.value = mutable.value.startSearch()
        job = scope.launch {
            val library = mutable.value.library
            val response = withContext(Dispatchers.IO) {
                when (val read = accounts.read()) {
                    is AccountRead.Present -> requestClient.search(library, read.account.verified.userId, read.account.key, query, 60)
                    else -> null
                }
            }
            if (current != generation || !mutable.value.open) return@launch
            EvidenceHook.event("search finished count=${(response as? ZoteroResult.Success)?.value?.size ?: 0}")
            when (response) {
                null -> mutable.value = mutable.value.copy(loading = false, hasKey = false, message = "Add a Zotero key first.")
                is ZoteroResult.Success -> mutable.value = mutable.value.copy(loading = false, hasKey = true, results = response.value, message = "${response.value.size} result(s)")
                is ZoteroResult.Cancelled -> mutable.value = mutable.value.copy(loading = false)
                else -> mutable.value = mutable.value.copy(loading = false, message = searchMessage(response))
            }
        }
    }
    override fun onCleared() { close(); scope.cancel() }
    class Factory(private val accounts: AccountStore) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = CitationSearchController(accounts) as T
    }
}
