package org.blaykie.nativeapp.session

import java.io.File
import java.util.UUID
import kotlinx.serialization.Serializable
import org.blaykie.nativeapp.docx.BibliographyOptions
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.blaykie.nativeapp.docx.DocxProject
import org.blaykie.nativeapp.docx.TextPatch
import org.blaykie.nativeapp.docx.CitationItem
import org.blaykie.nativeapp.docx.CitationOptions

@Serializable data class EditOperation(
    val block: Int, val text: String = "", val type: String = "edit", val position: Int = 0,
    val items: List<CitationItem> = emptyList(), val style: String = "parenthetical",
    val page: String = "", val prefix: String = "", val previewText: String? = null,
    val citationOptions: CitationOptions = CitationOptions(),
    /** Per-item library ("user" or "group:<id>"), aligned with items; empty in old journals. */
    val itemLibraries: List<String> = emptyList(),
    val word: org.blaykie.nativeapp.docx.WordEdit? = null,
    val patches: List<TextPatch> = emptyList(),
    // Old operations recorded offsets before whole-document APA disambiguation.
    val documentApa: Boolean = false,
)
@Serializable data class Draft(val block: Int, val text: String, val patches: List<TextPatch> = emptyList())
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable data class Session(val uri: String, val fileName: String, val sourceName: String, val edits: List<EditOperation> = emptyList(), val draft: Draft? = null, val version: Int = 1, val debugCitationStyleId: String? = null, val debugCitationLanguage: String = "en-US", val debugCitationLanguageExplicit: Boolean = !debugCitationLanguage.equals("en-US", ignoreCase = true),
    // Distinguish an explicit reset from an old journal that only had index settings.
    @kotlinx.serialization.EncodeDefault val bibliography: BibliographyOptions = BibliographyOptions())
sealed class SessionRead {
    data class Ready(val session: Session, val project: DocxProject) : SessionRead()
    object Missing : SessionRead()
    object Invalid : SessionRead()
}

internal fun replayEdit(project: DocxProject, session: Session, edit: EditOperation,
                        identities: CitationIdentities = session.citationIdentities()) {
    when (edit.type) {
        "word" -> require(project.applyWordEdit(edit.block, requireNotNull(edit.word)))
        "edit" -> require(project.applyTextEdit(edit.block, edit.text, edit.patches, edit.documentApa))
        "citation" -> {
            require(session.version >= 2)
            project.insertCitation(edit.block, edit.position, edit.position,
                identities.resolve(edit.items, edit.itemLibraries), edit.style, edit.page, edit.prefix, edit.previewText, edit.citationOptions, documentApa = edit.documentApa)
        }
        "editCitation" -> project.editCitation(edit.block, edit.position, edit.style, edit.page, edit.prefix, edit.citationOptions, edit.previewText, documentApa = edit.documentApa)
        "removeCitation" -> project.removeCitation(edit.block, edit.position, edit.documentApa)
        else -> error("Unknown operation")
    }
}

internal sealed class UndoResult {
    data class Success(val session: Session, val project: DocxProject) : UndoResult()
    object Empty : UndoResult()
    object Failed : UndoResult()
}

/** Undo a freshly replayed copy; publish it only after its new session is saved. */
internal fun undoTransaction(session: Session, draftBlock: Int?, load: () -> SessionRead, save: (Session) -> Unit): UndoResult {
    if (session.edits.isEmpty()) return UndoResult.Empty
    return try {
        val ready = load() as? SessionRead.Ready ?: return UndoResult.Failed
        if (ready.session.sourceName != session.sourceName || ready.session.edits != session.edits || ready.session.draft != session.draft) return UndoResult.Failed
        if (!ready.project.undo()) return UndoResult.Failed
        val draft = draftBlock?.let {
            val restored = session.edits.last().let { last ->
                if ((last.word?.span ?: 0) > 0 ||
                    last.word?.tool == org.blaykie.nativeapp.docx.WordTool.Break ||
                    last.word?.tool == org.blaykie.nativeapp.docx.WordTool.Picture ||
                    last.word?.tool == org.blaykie.nativeapp.docx.WordTool.InsertTable ||
                    last.word?.tool == org.blaykie.nativeapp.docx.WordTool.Join) last.block else it
            }
            Draft(restored, ready.project.blockText(restored))
        }
        val updated = session.copy(edits = session.edits.dropLast(1), draft = draft)
        save(updated)
        UndoResult.Success(updated, ready.project)
    } catch (_: Exception) { UndoResult.Failed }
}

/** All paths and content are confined to the application's private files directory. */
class SessionStore(private val root: File, private val workingDocx: File? = null) {
    internal val usesPrivateCopy: Boolean get() = workingDocx != null
    private val sources = File(root, "session-sources")
    private val metadata = File(root, "session.json")
    private val exportRevision = File(root, "export-revision.json")
    private val json = Json { ignoreUnknownKeys = true }
    private fun source(name: String): File {
        if (workingDocx != null) {
            require(name == root.name + ".docx")
            return workingDocx
        }
        require(Regex("[a-f0-9-]+\\.docx").matches(name))
        return File(sources, name)
    }
    @Synchronized fun read(): SessionRead {
        if (!metadata.exists()) return SessionRead.Missing
        return try {
            val session = json.decodeFromString<Session>(metadata.readText(Charsets.UTF_8))
            require(session.version in 1..2)
            val file = source(session.sourceName)
            if (!file.isFile) return SessionRead.Invalid
            val project = DocxProject(file)
            val identities = CitationIdentities()
            for (edit in session.edits) replayEdit(project, session, edit, identities)
            if (session.draft != null) require(session.draft.block in 0 until project.blockCount)
            SessionRead.Ready(session, project)
        } catch (_: Exception) { SessionRead.Invalid }
    }
    // Called only on a conflict with an older non-default index.
    @Synchronized internal fun missingBibliographyField(): Boolean =
        "bibliography" !in (json.parseToJsonElement(metadata.readText()) as kotlinx.serialization.json.JsonObject)

    @Synchronized fun save(session: Session) {
        require(source(session.sourceName).isFile)
        root.mkdirs()
        val temp = File(root, "session.json.tmp")
        temp.outputStream().use { stream ->
            stream.write(json.encodeToString(session.copy(version = 2)).toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
        check(temp.renameTo(metadata)) { "Could not save session" }
    }
    @Synchronized internal fun undo(session: Session, draftBlock: Int? = null): UndoResult =
        undoTransaction(session, draftBlock, ::read, ::save)
    /** True only after the destination copy has completed successfully. */
    @Synchronized internal fun recordExport(session: Session): Boolean = try {
        // The export was already verified. Compare the journal without parsing
        // the archive and replaying the entire edit history a second time.
        val current = json.decodeFromString<Session>(metadata.readText(Charsets.UTF_8))
        if (current.version !in 1..2 || !current.matchesExport(session) || !source(current.sourceName).isFile) false
        else {
            val record = ExportRevision(session.sourceName, json.fingerprints(session))
            val temp = File(root, "export-revision.json.tmp")
            temp.outputStream().use { out -> out.write(json.encodeToString(record).toByteArray(Charsets.UTF_8)); out.fd.sync() }
            check(temp.renameTo(exportRevision))
            true
        }
    } catch (_: Exception) { false }
    @Synchronized internal fun unexportedEdits(session: Session, project: DocxProject): Int {
        val exported = try {
            if (!exportRevision.exists()) emptyList()
            else json.decodeFromString<ExportRevision>(exportRevision.readText()).let {
                if (it.sourceName == session.sourceName) it.operations else emptyList()
            }
        } catch (_: Exception) { return maxOf(1, session.edits.size) }
        val draftChanged = session.draft?.let { it.text != project.blockText(it.block) } == true
        return unexportedCount(json.fingerprints(session), exported) + if (draftChanged) 1 else 0
    }
    /** Attach the repository's already-copied source without copying it again. */
    @Synchronized internal fun attach(uri: String, name: String): SessionRead.Ready {
        val file = requireNotNull(workingDocx)
        check(!metadata.exists())
        val project = DocxProject(file)
        val session = Session(uri, name, root.name + ".docx", version = 2)
        save(session)
        return SessionRead.Ready(session, project)
    }
    /** Copies first and commits metadata only after the new document parses. */
    @Synchronized fun open(uri: String, name: String, copy: (File) -> Unit): SessionRead.Ready {
        sources.mkdirs()
        val newName = UUID.randomUUID().toString() + ".docx"
        val target = source(newName)
        try {
            copy(target)
            val project = DocxProject(target)
            val session = Session(uri, name, newName, version = 2)
            save(session)
            sources.listFiles()?.filter { it.name != newName }?.forEach { it.delete() }
            return SessionRead.Ready(session, project)
        } catch (error: Exception) { target.delete(); throw error }
    }
    @Synchronized fun end() {
        metadata.delete(); File(root, "session.json.tmp").delete()
        exportRevision.delete(); File(root, "export-revision.json.tmp").delete()
        sources.listFiles()?.forEach { it.delete() }
        sources.delete()
    }
}

enum class Screen { HOME, DOCUMENT, EDITOR, EXPORT, SETTINGS, ABOUT, LAST_CRASH, BIBLIOGRAPHY, MOBILE_VIEW }
fun backTarget(screen: Screen): Screen? = when (screen) {
    Screen.EDITOR, Screen.EXPORT, Screen.BIBLIOGRAPHY, Screen.MOBILE_VIEW -> Screen.DOCUMENT
    Screen.DOCUMENT, Screen.SETTINGS -> Screen.HOME
    Screen.ABOUT, Screen.LAST_CRASH -> Screen.SETTINGS
    Screen.HOME -> null
}
