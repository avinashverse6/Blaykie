package org.blaykie.nativeapp.export

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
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
import org.blaykie.nativeapp.citation.searchMessage
import org.blaykie.nativeapp.docx.DocxProject
import org.blaykie.nativeapp.session.Session
import org.blaykie.nativeapp.session.matchesExport
import org.blaykie.nativeapp.session.recoverableMissingKeys
import org.blaykie.nativeapp.session.SessionRead
import org.blaykie.nativeapp.session.SessionStore
import org.blaykie.nativeapp.zotero.ZoteroClient
import org.blaykie.nativeapp.zotero.ZoteroResult

internal enum class ExportPhase { IDLE, PREPARING, FALLBACK, REVIEW, CHOOSE, WAITING, WRITING, DONE }
internal data class ExportState(
    val phase: ExportPhase = ExportPhase.IDLE, val line: String = "match", val name: String = "",
    val message: String = "", val needsKey: Boolean = false, val omitted: Int = 0,
    val isError: Boolean = false,
    val shareFile: File? = null, val styleTitle: String = "", val legacyCount: Int = 0, val languageSummary: String = "",
) { override fun toString() = "ExportState(redacted)" }
private data class Prepared(val store: SessionStore, val project: DocxProject, val session: Session, val sourceUri: String, val file: File, val omitted: Int, val details: ExportDetails? = null)
internal class ExportController(private val context: Context, private val sessions: SessionStore, private val accounts: AccountStore) : ViewModel() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(ExportState())
    val state: StateFlow<ExportState> = mutable
    private var client: ZoteroClient? = null
    private var prepared: Prepared? = null
    private var preparationJob: Job? = null
    private var preparationGeneration = 0
    private var optionalSelection = false
    fun setLine(line: String) { if (mutable.value.phase in setOf(ExportPhase.IDLE, ExportPhase.DONE)) mutable.value = mutable.value.copy(line = line) }
    fun begin(session: Session, selection: ProcessorSelection? = null, showOptionalSummary: Boolean = true, store: SessionStore = sessions) {
        if (!mayStartExport(mutable.value.phase)) return
        prepared = null
        val token = ++preparationGeneration
        optionalSelection = selection != null
        val line = mutable.value.line
        mutable.value = ExportState(phase = ExportPhase.PREPARING, line = line, name = exportName(session.fileName), languageSummary = if (showOptionalSummary) PlatformExportHook.initialLanguageSummary(selection != null) else "", message = "Preparing export…")
        preparationJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                var stage = FailureStage.PRIVATE
                try {
                    cleanExportCache(context.cacheDir)
                    stage = FailureStage.SOURCE
                    if (!store.usesPrivateCopy) {
                        context.contentResolver.openInputStream(Uri.parse(session.uri))?.use { } ?: throw FileNotFoundException()
                    }
                    val read = store.read() as? SessionRead.Ready ?: throw FileNotFoundException()
                    if (!read.session.matchesExport(session)) {
                        return@withContext Pair(null, "Document changed. Return to the document and finish editing before exporting.")
                    }
                    val project = read.project
                    ensureActive()
                    var omitted = 0
                    val missing = if (read.session.bibliography.enabled) project.missingKeys() else emptySet()
                    if (missing.isNotEmpty() && project.recoverableMissingKeys().isEmpty()) {
                        omitted = missing.size
                    } else if (missing.isNotEmpty()) {
                        val account = accounts.read() as? AccountRead.Present
                            ?: return@withContext Pair(null, "Some earlier citations need their references. Add your Zotero details first.")
                        val lookup = ZoteroClient()
                        // Register on the same dispatcher as Cancel. A retired job cannot
                        // replace the client of a newer export.
                        withContext(Dispatchers.Main.immediate) { client = lookup }
                        when (val response = recoverReferencesWithGroups(project, lookup, account.account.verified.userId, account.account.key)) {
                            is ZoteroResult.Success -> omitted = response.value
                            is ZoteroResult.Cancelled -> return@withContext Pair(null, "Lookup cancelled.")
                            else -> return@withContext Pair(null, searchMessage(response))
                        }
                    }
                    ensureActive()
                    stage = FailureStage.PRIVATE
                    val file = newExportFile(context.cacheDir, exportName(session.fileName))
                    Pair(Prepared(store, project, read.session, session.uri, file, omitted), "")
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Pair(null, exportError(e, stage)) }
            }
            if (token != preparationGeneration) return@launch
            client = null
            val ready = result.first
            if (ready == null) mutable.value = mutable.value.copy(phase = ExportPhase.IDLE, message = result.second, isError = true, needsKey = result.second.startsWith("Some earlier citations"))
            else {
                prepared = ready
                if (selection == null) {
                    mutable.value = mutable.value.copy(phase = ExportPhase.CHOOSE, omitted = ready.omitted, message = "Choose where to save the document.").reviewMissing()
                } else {
                    try {
                        val file = ready.file
                        val details = requireNotNull(PlatformExportHook.prepare(ready.project, file, line, ready.omitted > 0 || !ready.session.bibliography.enabled, selection, ready.session.bibliography))
                        ensureActive()
                        prepared = ready.copy(details = details)
                        mutable.value = mutable.value.copy(phase = ExportPhase.CHOOSE, omitted = ready.omitted, styleTitle = details.title, languageSummary = details.languageSummary, legacyCount = details.legacyCount, message = "Choose where to save the document.").reviewMissing()
                    } catch (e: CancellationException) {
                        // A processor can cancel independently of the export job.
                        ensureActive()
                        if (token == preparationGeneration) stopPreparation()
                    } catch (e: Exception) {
                        if (token != preparationGeneration) return@launch
                        mutable.value = PlatformExportHook.preparationFailed(mutable.value)
                    }
                }
            }
        }
    }
    /** Drop an optional preparation or chooser if that feature is switched off. */
    fun disableOptionalExport() {
        if (!shouldCancelOptionalExport(optionalSelection, mutable.value.phase)) return
        stopPreparation()
    }
    private fun stopPreparation() {
        preparationGeneration++
        preparationJob?.cancel(); preparationJob = null
        client?.cancel(); client = null
        optionalSelection = false; prepared = null
        mutable.value = mutable.value.cancelledExport()
    }
    fun fallbackToApa() {
        if (mutable.value.phase != ExportPhase.FALLBACK || prepared == null) return
        mutable.value = PlatformExportHook.chooseBuiltIn(mutable.value, prepared!!.omitted).reviewMissing()
        optionalSelection = false
    }
    fun cancelFallback() {
        if (mutable.value.phase != ExportPhase.FALLBACK) return
        prepared = null
        mutable.value = PlatformExportHook.cancelPreparation(mutable.value)
    }
    fun cancelLookup() {
        if (mutable.value.phase == ExportPhase.PREPARING) stopPreparation()
    }
    fun resolveMissing(proceed: Boolean) {
        if (mutable.value.phase != ExportPhase.REVIEW || prepared == null) return
        if (proceed) mutable.value = mutable.value.copy(phase = ExportPhase.CHOOSE, message = "Choose where to save the document.")
        else {
            prepared = null
            mutable.value = ExportState(line = mutable.value.line, message = "Export cancelled.")
        }
    }
    fun chooserLaunched(): Boolean {
        if (mutable.value.phase != ExportPhase.CHOOSE) return false
        mutable.value = mutable.value.copy(phase = ExportPhase.WAITING)
        return true
    }
    fun destination(uri: Uri?) {
        if (mutable.value.phase != ExportPhase.WAITING) return
        val work = prepared
        if (uri == null || work == null) {
            prepared = null; mutable.value = mutable.value.copy(phase = ExportPhase.IDLE, message = "Save cancelled."); return
        }
        mutable.value = mutable.value.copy(phase = ExportPhase.WRITING, message = "Exporting…")
        val line = mutable.value.line
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                var stage = FailureStage.PRIVATE
                var outputOpened = false
                val savedName = try { context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: Exception) { null }
                val destinationName = savedName?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: work.file.name
                try {
                    val source = Uri.parse(work.sourceUri)
                    fun identity(value: Uri): Pair<String, String>? = try {
                        if (DocumentsContract.isDocumentUri(context, value)) value.authority?.let { it to DocumentsContract.getDocumentId(value) } else null
                    } catch (_: Exception) { null }
                    val sameSource = sameDocument(source.toString(), uri.toString(), identity(source), identity(uri))
                    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return@withContext Pair(null, "The destination is not writable.")
                    val file = work.file
                    val preparedFile = work.details?.file
                    if (preparedFile != null) {
                        if (sameSource) throw SourceDestinationConflict()
                        DocxProject(preparedFile)
                        stage = FailureStage.DESTINATION
                        (context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Destination unavailable")).also { outputOpened = true }.use { target ->
                            preparedFile.inputStream().use { it.copyTo(target) }; target.flush()
                        }
                    } else writeVerifiedExport(work.project, file, line, work.omitted > 0 || !work.session.bibliography.enabled, sameSource,
                        beforeCopy = { stage = FailureStage.DESTINATION }, destination = {
                            (context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Destination unavailable")).also { outputOpened = true }
                        }, options = work.session.bibliography)
                    val tracked = work.store.recordExport(work.session)
                    val saved = if (savedName.isNullOrBlank()) "Saved." else "Saved as $savedName."
                    val warning = if (tracked) "" else " Export tracking could not be saved; edits may still be treated as unexported."
                    val omissionNote = if (work.omitted == 0) "" else {
                        val retained = work.omitted == work.project.presentKeys().size && work.project.hasBlaykieBibliography()
                        " ${work.omitted} reference(s) not found." + if (retained) " The existing bibliography remains unchanged." else " They were omitted from the new list."
                    }
                    Pair(file, "Exported (${file.length() / 1024} KB). $saved" + PlatformExportHook.completionSuffix(work.details) + omissionNote + warning)
                } catch (_: SourceDestinationConflict) { Pair(null, "Choose a different file. The original is never changed.") }
                catch (e: Exception) {
                    val message = if (stage == FailureStage.DESTINATION && outputOpened) failedCopyMessage(e, destinationName) {
                        if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.deleteDocument(context.contentResolver, uri)
                        else context.contentResolver.delete(uri, null, null) > 0
                    } else exportError(e, stage)
                    Pair(null, message)
                }
            }
            prepared = null
            mutable.value = mutable.value.copy(phase = if (result.first == null) ExportPhase.IDLE else ExportPhase.DONE, message = result.second, isError = result.first == null, shareFile = result.first)
        }
    }
    fun message(value: String) { mutable.value = mutable.value.copy(message = value, isError = true) }
    fun reset() { if (mutable.value.phase in setOf(ExportPhase.IDLE, ExportPhase.DONE)) { prepared = null; mutable.value = ExportState() } }
    override fun onCleared() { scope.cancel(); client?.cancel() }
    class Factory(private val context: Context, private val sessions: SessionStore, private val accounts: AccountStore) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = ExportController(context.applicationContext, sessions, accounts) as T
    }
}
