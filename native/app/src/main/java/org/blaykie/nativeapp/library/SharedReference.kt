package org.blaykie.nativeapp.library

import android.content.Intent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.blaykie.nativeapp.account.AccountSummary
import org.blaykie.nativeapp.crossref.ItemDraft

internal class SharedReference(val source: String, val title: String, val identifier: Boolean) {
    fun draft() = ItemDraft("webpage", linkedMapOf("title" to title, "url" to source), mutableListOf())
}

internal fun sharedReference(text: String, subject: String?): SharedReference? {
    if (text.length !in 1..8192) return null
    val value = text.trim()
    val link = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE).find(value)
    val candidate = link?.value ?: value
    val url = if (link != null) candidate.toHttpUrlOrNull() ?: return null else null
    if (url != null && (url.username.isNotEmpty() || url.password.isNotEmpty())) return null
    if (identify(candidate) != null) return SharedReference(candidate, "Look up identifier", true)
    if (url == null || candidate.length > 2048) return null
    val title = subject?.trim()?.takeIf { it.isNotBlank() && !it.startsWith("http") }
        ?: value.substringBefore(candidate).trim().ifBlank { url.host }
    return SharedReference(url.toString(), title.take(512), false)
}

internal class ShareInbox : ViewModel() {
    var pending by mutableStateOf<SharedReference?>(null)
        private set
    var invalid by mutableStateOf(false)
        private set
    fun accept(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain" ||
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        pending = runCatching {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: return@runCatching null
            if (text.length > 8192) return@runCatching null
            sharedReference(text.toString(), intent.getStringExtra(Intent.EXTRA_SUBJECT))
        }.getOrNull()
        invalid = pending == null
    }
    fun dismiss() { invalid = false; pending = null }
}

@Composable
internal fun ShareReview(inbox: ShareInbox, account: AccountSummary?, controller: LibraryController,
                         allowEditing: () -> Unit, useKey: () -> Unit, openLibrary: () -> Unit) {
    val shared = inbox.pending
    if (shared == null && !inbox.invalid) return
    val canWrite = account?.permissions?.personalWrite == true
    val needsKey = account?.username.isNullOrBlank() || org.blaykie.nativeapp.BuildConfig.ZOTERO_OAUTH_CLIENT_KEY.isBlank() ||
        org.blaykie.nativeapp.BuildConfig.ZOTERO_OAUTH_CLIENT_SECRET.isBlank()
    val permission = if (needsKey) "Use a write-enabled key" else "Allow editing"
    AlertDialog(onDismissRequest = inbox::dismiss,
        title = { Text(if (shared == null) "Unsupported share" else "Add to My Library?") },
        text = {
            Text(if (shared == null) "Share a web link, DOI, ISBN, PMID or arXiv ID."
                else shared.source + "\n\n" + if (canWrite) "Review the link and remove private parameters before saving."
                else "Write access is required. You can review the reference before saving.",
                modifier = Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = { TextButton(onClick = {
            when {
                shared == null -> inbox.dismiss()
                !canWrite -> if (needsKey) useKey() else allowEditing()
                else -> {
                    inbox.dismiss()
                    openLibrary()
                    controller.openSharedReference(shared)
                }
            }
        }) { Text(if (shared == null) "OK" else if (canWrite) "Review" else permission) } },
        dismissButton = { if (shared != null) TextButton(onClick = inbox::dismiss) { Text("Cancel") } })
}
