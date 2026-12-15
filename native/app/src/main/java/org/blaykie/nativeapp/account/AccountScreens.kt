package org.blaykie.nativeapp.account

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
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
            BackHandler(enabled = state.checking) { }
            KeyScreen(state, firstRun = true, onOpenBrowser = openBrowser, onSave = { controller.verify(it) },
                onCancel = { controller.cancelKey() }, onSkip = { controller.skip() },
                onUseAnyway = { controller.useAnyway() },
                onSignIn = if (controller.oauthAvailable) ({ controller.startOAuth() }) else null)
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
private fun WelcomeHeader() {
    Spacer(Modifier.height(Space.extraLarge))
    BlaykieLogo(72.dp)
    Text("Welcome!", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Text("Login for an amazing experience", style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Spacer(Modifier.height(Space.small))
}

@Composable
private fun ZoteroSignIn(enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f))
        Text("Or", modifier = Modifier.padding(horizontal = Space.medium),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.weight(1f))
    }
    OutlinedButton(onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = Space.medium, vertical = 10.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
        Image(painterResource(R.drawable.ic_zotero), contentDescription = null, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Text("Continue with Zotero", textAlign = TextAlign.Center)
    }
}

internal fun showKeySubmit(firstRun: Boolean, hasOAuth: Boolean, key: String): Boolean =
    !firstRun || !hasOAuth || key.isNotBlank()

@Composable
private fun KeyScreen(state: AccountState, firstRun: Boolean, onOpenBrowser: () -> Unit,
                      onSave: (String) -> Unit, onCancel: () -> Unit, onSkip: () -> Unit,
                      onUseAnyway: () -> Unit, onSignIn: (() -> Unit)? = null) {
    // Deliberately not saveable: the field is never placed in saved instance state.
    var key by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { key = "" } }
    val focus = LocalFocusManager.current
    val idle = !state.checking && !state.warning
    val canSave = canConnectKey(key, state.checking, state.warning)
    val submit: () -> Unit = {
        if (canSave) {
            focus.clearFocus()
            visible = false
            onSave(key)
        }
    }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
        .padding(horizontal = Space.large, vertical = Space.large).padding(bottom = if (firstRun) 0.dp else 92.dp),
        horizontalAlignment = if (firstRun) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        if (firstRun) {
            WelcomeHeader()
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { key = ""; onCancel() }, enabled = !state.checking, modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                }
                Spacer(Modifier.width(Space.small))
                Text("Blaykie", style = MaterialTheme.typography.headlineSmall)
            }
            Spacer(Modifier.height(Space.medium))
            Text(if (state.account == null) "Use a Zotero API key" else "Change your key",
                style = MaterialTheme.typography.headlineMedium)
        }
        OutlinedTextField(value = key, onValueChange = { key = it; if (it.isEmpty()) visible = false },
            label = { Text(if (firstRun) "Paste your Zotero API key" else "Zotero API key") },
            enabled = idle, singleLine = true, shape = RoundedCornerShape(if (firstRun) 12.dp else 16.dp),
            colors = if (firstRun) OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) else OutlinedTextFieldDefaults.colors(),
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            trailingIcon = {
                if (!firstRun || key.isNotEmpty()) {
                    TextButton(onClick = { visible = nextKeyVisibility(visible) }, enabled = idle,
                        modifier = Modifier.semantics { contentDescription = if (visible) "Hide Zotero API key" else "Show Zotero API key" }) {
                        Text(if (visible) "Hide" else "Show")
                    }
                }
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp))
        if (showKeySubmit(firstRun, onSignIn != null, key)) {
            Button(onClick = submit, enabled = canSave,
                modifier = Modifier.fillMaxWidth().pressFeedback().heightIn(min = 48.dp),
                shape = if (firstRun) RoundedCornerShape(12.dp) else CircleShape) {
                Text("Connect")
            }
        }
        if (firstRun && onSignIn != null) {
            ZoteroSignIn(enabled = idle) {
                focus.clearFocus()
                key = ""
                visible = false
                onSignIn()
            }
        }
        if (state.checking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(if (onSignIn == null) "Your key is encrypted on this device."
            else "Zotero sign-in is read-only. Your key is encrypted on this device.",
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (state.message.isNotEmpty()) AppErrorState(state.message, Modifier.appearMotion())
        SignInDetails(state.details)
        TextButton(onClick = onOpenBrowser, enabled = idle,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Get a key on zotero.org") }
        if (firstRun) {
            TextButton(onClick = { key = ""; onSkip() }, enabled = idle,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Skip for now") }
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
