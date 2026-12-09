package org.blaykie.nativeapp.account

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import org.blaykie.nativeapp.AppErrorState
import org.blaykie.nativeapp.pressFeedback
import org.blaykie.nativeapp.appearMotion
import org.blaykie.nativeapp.BlaykieLogo
import org.blaykie.nativeapp.R
import org.blaykie.nativeapp.Space
import org.blaykie.nativeapp.SettingsListRow
import org.blaykie.nativeapp.SettingsInfoRow
import org.blaykie.nativeapp.SettingsDivider
import org.blaykie.nativeapp.SettingsCard
import org.blaykie.nativeapp.SettingsTopBar

internal fun canConnectKey(key: String, checking: Boolean, warning: Boolean): Boolean =
    key.isNotBlank() && !checking && !warning

internal fun nextKeyVisibility(visible: Boolean): Boolean = !visible

@Composable
internal fun AccountGate(activity: Activity, controller: AccountController, content: @Composable () -> Unit) {
    val state by controller.state.collectAsState()
    val holder = rememberSaveableStateHolder()
    val openBrowser = {
        try { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.zotero.org/settings/keys/new"))) } catch (_: Exception) { }
    }
    LaunchedEffect(state.authorizeUrl) {
        val url = state.authorizeUrl ?: return@LaunchedEffect
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            controller.oauthBrowserOpened()
        } catch (_: Exception) {
            controller.oauthBrowserFailed()
        }
    }
    when (state.route) {
        AccountRoute.LOADING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        AccountRoute.APP -> holder.SaveableStateProvider("application") { content() }
        AccountRoute.FIRST_RUN -> {
            BackHandler { }
            if (controller.oauthAvailable) {
                SignInScreen(state, onSignIn = { controller.startOAuth() },
                    onAdvanced = { controller.openKey(true) }, onSkip = { controller.skip() })
            } else {
                KeyScreen(state, firstRun = true, onOpenBrowser = openBrowser, onSave = { controller.verify(it) },
                    onCancel = { controller.openKey(true); controller.cancelKey() },
                    onSkip = { controller.skip() }, onUseAnyway = { controller.useAnyway() })
            }
        }
        AccountRoute.KEY -> {
            BackHandler { controller.cancelKey() }
            KeyScreen(state, firstRun = false, onOpenBrowser = openBrowser, onSave = { controller.verify(it) },
                onCancel = { controller.cancelKey() }, onSkip = {}, onUseAnyway = { controller.useAnyway() })
        }
    }
}

/** Secret-free diagnostics with an exact copy action, so a failure can be pasted into a bug report. */
@Composable
internal fun SignInDetails(details: String) {
    if (details.isEmpty()) return
    val context = LocalContext.current
    Column {
        Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = {
            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Blaykie sign-in details", details))
        }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Copy details") }
    }
}

@Composable
private fun SignInScreen(state: AccountState, onSignIn: () -> Unit, onAdvanced: () -> Unit, onSkip: () -> Unit) {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
        .padding(horizontal = Space.large, vertical = Space.large), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BlaykieLogo(64.dp)
            Spacer(Modifier.width(Space.medium))
            Text("Blaykie", style = MaterialTheme.typography.headlineSmall)
        }
        Spacer(Modifier.height(Space.medium))
        Text("Connect your Zotero library", style = MaterialTheme.typography.headlineMedium)
        Text("Sign in with Zotero to insert citations from your library.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(Space.small))
        Button(onClick = onSignIn, enabled = !state.checking,
            modifier = Modifier.fillMaxWidth().pressFeedback().heightIn(min = 48.dp), shape = CircleShape) {
            if (state.checking) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(Space.small))
            }
            Text("Sign in with Zotero")
        }
        Text("Blaykie asks for read-only access to your library and your groups.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Stored encrypted on this phone", modifier = Modifier.align(Alignment.CenterHorizontally),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.message.isNotEmpty()) AppErrorState(state.message, Modifier.appearMotion())
        SignInDetails(state.details)
        TextButton(onClick = onAdvanced, enabled = !state.checking,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Use an API key instead (Advanced)") }
        TextButton(onClick = onSkip, enabled = !state.checking,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Skip for now") }
        Text("You can add a key later in Settings → Account.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun KeyScreen(state: AccountState, firstRun: Boolean, onOpenBrowser: () -> Unit,
                      onSave: (String) -> Unit, onCancel: () -> Unit, onSkip: () -> Unit, onUseAnyway: () -> Unit) {
    // Deliberately not saveable: the field is never placed in saved instance state.
    var key by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { key = "" } }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
        .padding(horizontal = Space.large, vertical = Space.large).padding(bottom = if (firstRun) 0.dp else 92.dp), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!firstRun) {
                IconButton(onClick = { key = ""; onCancel() }, enabled = !state.checking, modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                }
                Spacer(Modifier.width(Space.small))
            }
            if (firstRun) {
                BlaykieLogo(96.dp)
                Spacer(Modifier.width(Space.medium))
            }
            Text("Blaykie", style = MaterialTheme.typography.headlineSmall)
        }
        Spacer(Modifier.height(Space.medium))
        Text(if (firstRun) "Connect your Zotero library" else "Change your key", style = MaterialTheme.typography.headlineMedium)
        Text("Paste your Zotero API key to insert citations.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(Space.small))
        OutlinedTextField(value = key, onValueChange = { key = it }, label = { Text("Zotero API key") },
            enabled = !state.checking && !state.warning, singleLine = true, shape = RoundedCornerShape(16.dp),
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                TextButton(onClick = { visible = nextKeyVisibility(visible) }, enabled = !state.checking && !state.warning,
                    modifier = Modifier.semantics { contentDescription = if (visible) "Hide Zotero API key" else "Show Zotero API key" }) {
                    Text(if (visible) "Hide" else "Show")
                }
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp))
        Button(onClick = { onSave(key) }, enabled = canConnectKey(key, state.checking, state.warning),
            modifier = Modifier.fillMaxWidth().pressFeedback().heightIn(min = 48.dp), shape = CircleShape) {
            if (state.checking) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(Space.small))
            }
            Text("Connect")
        }
        Text("Stored encrypted on this phone", modifier = Modifier.align(Alignment.CenterHorizontally),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.message.isNotEmpty()) AppErrorState(state.message, Modifier.appearMotion())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HorizontalDivider(Modifier.weight(1f))
            Text("or", Modifier.padding(horizontal = Space.medium), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.weight(1f))
        }
        OutlinedButton(onClick = onOpenBrowser, enabled = !state.checking && !state.warning,
            modifier = Modifier.fillMaxWidth().pressFeedback().heightIn(min = 48.dp), shape = CircleShape) { Text("Get a key on zotero.org") }
        if (firstRun) {
            TextButton(onClick = { key = ""; onSkip() }, enabled = !state.checking && !state.warning,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Skip for now") }
            Text("You can add a key later in Settings → Account.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (state.warning) AlertDialog(
        shape = RoundedCornerShape(28.dp),
        onDismissRequest = { key = ""; onCancel() },
        title = { Text("This key has broader access") },
        text = { Text("This key can write to a library or access groups. For a read-only key, create a new key on zotero.org with access only to your personal library and no write access.") },
        confirmButton = { TextButton(onClick = { key = ""; onUseAnyway() }) { Text("Use anyway") } },
        dismissButton = { TextButton(onClick = { key = ""; onCancel() }) { Text("Cancel") } },
    )
}

internal fun accountSupportingLine(account: AccountSummary?): String = when {
    account == null -> "Not signed in"
    account.username.isNullOrBlank() -> "Using an API key"
    else -> "Signed in as ${account.username}"
}

internal fun accountSignInEntries(account: AccountSummary?, oauthAvailable: Boolean): List<String> = when {
    account != null -> emptyList()
    oauthAvailable -> listOf("Sign in with Zotero", "Use an API key instead (Advanced)", "Add key")
    else -> listOf("Add key")
}

@Composable
internal fun AccountScreen(state: AccountState, oauthAvailable: Boolean, onBack: () -> Unit,
                           onSignIn: () -> Unit, onChange: () -> Unit, onRemove: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SettingsTopBar("Account", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 92.dp)) {
            AccountSection(state, oauthAvailable, onSignIn, onChange, onRemove)
            if (state.account == null) Text("To revoke the key itself, use zotero.org.",
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun AccountSection(state: AccountState, oauthAvailable: Boolean, onSignIn: () -> Unit,
                            onChange: () -> Unit, onRemove: () -> Unit) {
    val account = state.account
    if (account == null) {
        SettingsCard {
            Column {
                SettingsInfoRow("No key saved")
                accountSignInEntries(account, oauthAvailable).forEach { entry ->
                    SettingsDivider()
                    SettingsListRow(entry, enabled = !state.checking, onClick = if (entry == "Sign in with Zotero") onSignIn else onChange)
                }
                AccountSectionFeedback(state)
            }
        }
    } else {
        val p = account.permissions
        val level = if (p.personalWrite) "Library read and write" else "Read only"
        // Info rows live in their own card and start at the plain left padding (no tile gap).
        SettingsCard {
            Column {
                SettingsInfoRow(accountSupportingLine(account), tile = false)
                SettingsDivider(start = 12.dp); SettingsInfoRow("User ID: ${account.userId}", tile = false)
                SettingsDivider(start = 12.dp); SettingsInfoRow("Permissions: $level", tile = false)
                state.groupsCount?.let { count ->
                    SettingsDivider(start = 12.dp)
                    SettingsInfoRow(if (count > 0) "Groups available: $count" else "Groups available: None",
                        if (count == 0) "Groups need read access on your Zotero key." else "", tile = false)
                }
                SettingsDivider(start = 12.dp); SettingsInfoRow(if (account.lastFour.isEmpty()) "Key: ••••" else "Key: ••••${account.lastFour}", tile = false)
            }
        }
        Spacer(Modifier.height(8.dp))
        // Key actions keep their Edit/Delete tiles in a second card below.
        SettingsCard {
            Column {
                SettingsListRow("Change key", enabled = !state.checking, icon = Icons.Filled.Edit, onClick = onChange)
                SettingsDivider()
                SettingsListRow("Remove key from this phone", enabled = !state.checking, destructive = true,
                    icon = Icons.Filled.Delete,
                    supporting = { Text("To revoke the key itself, use zotero.org.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = onRemove)
                AccountSectionFeedback(state)
            }
        }
    }
}

@Composable
private fun AccountSectionFeedback(state: AccountState) {
    if (state.checking) CircularProgressIndicator(Modifier.padding(12.dp))
    if (state.message.isNotEmpty()) Text(state.message, Modifier.padding(start = 64.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), color = MaterialTheme.colorScheme.onSurface)
    Box(Modifier.padding(start = 64.dp, end = 12.dp)) { SignInDetails(state.details) }
}
