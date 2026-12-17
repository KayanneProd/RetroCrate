package com.kayanne.retrocrate.feature.settings

import com.kayanne.retrocrate.core.ui.scrollsToEndOnDown
import com.kayanne.retrocrate.core.ui.ScrollToTopWithTopBar
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.style
import com.kayanne.retrocrate.core.ui.CrateButton
import com.kayanne.retrocrate.core.ui.CrateIconButton
import com.kayanne.retrocrate.core.ui.crateFocus
import com.kayanne.retrocrate.core.ui.dpadLeavesTextField
import com.kayanne.retrocrate.data.persistence.ArchiveAccount
import com.kayanne.retrocrate.data.persistence.CatalogFilters
import com.kayanne.retrocrate.data.persistence.CrashLog
import com.kayanne.retrocrate.data.persistence.DebridProvider
import com.kayanne.retrocrate.data.persistence.DebridSettings
import com.kayanne.retrocrate.domain.model.Platform

enum class SettingsSection(val title: String, val icon: ImageVector) {
    FOLDERS("Download folders", Icons.Rounded.Folder),
    INTERFACE("Sound & feel", Icons.Rounded.VolumeUp),
    CATALOG("Catalog", Icons.Rounded.Tune),
    ARCHIVE("Internet Archive", Icons.Rounded.AccountCircle),
    DEBRID("Debrid", Icons.Rounded.Key),
    ABOUT("About", Icons.Rounded.Info),
}

internal data class SettingsValues(
    val folders: List<PlatformFolderRow> = emptyList(),
    val uiSounds: Boolean = true,
    val scrollHaptics: Boolean = false,
    val filters: CatalogFilters = CatalogFilters(),
    val debrid: DebridSettings = DebridSettings(),
    val archive: ArchiveAccount? = null,
    val archiveSignIn: ArchiveSignInState = ArchiveSignInState.Idle,
    val version: String = "",
)

internal data class SettingsActions(
    val onPickFolder: (Platform) -> Unit = {},
    val onClearFolder: (Platform) -> Unit = {},
    val onUiSounds: (Boolean) -> Unit = {},
    val onScrollHaptics: (Boolean) -> Unit = {},
    val onEnglishOnly: (Boolean) -> Unit = {},
    val onHideShovelware: (Boolean) -> Unit = {},
    val onSaveDebridKey: (DebridProvider, String) -> Unit = { _, _ -> },
    val onArchiveSignIn: (email: String, password: String) -> Unit = { _, _ -> },
    val onArchiveSignOut: () -> Unit = {},
)

@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    viewModel: SettingsViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val debrid by viewModel.debrid.collectAsStateWithLifecycle()
    val archive by viewModel.archive.collectAsStateWithLifecycle()
    val archiveSignIn by viewModel.archiveSignIn.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val uiSounds by viewModel.uiSounds.collectAsStateWithLifecycle()
    val scrollHaptics by viewModel.scrollHaptics.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }

    // Shared SAF launcher; tracks which platform we're picking for so the callback can route.
    var pickingFor by remember { mutableStateOf<Platform?>(null) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        val target = pickingFor
        pickingFor = null
        if (uri != null && target != null) viewModel.onFolderPicked(context, target, uri)
    }
    var section by rememberSaveable { mutableStateOf(SettingsSection.FOLDERS) }

    SettingsContent(
        section = section,
        onSection = { section = it },
        values = SettingsValues(uiState.rows, uiSounds, scrollHaptics, filters, debrid, archive, archiveSignIn, version),
        actions = SettingsActions(
            onPickFolder = { pickingFor = it; folderPicker.launch(null) },
            onClearFolder = viewModel::onClearPlatformFolder,
            onUiSounds = viewModel::onSetUiSounds,
            onScrollHaptics = viewModel::onSetScrollHaptics,
            onEnglishOnly = viewModel::onSetEnglishOnly,
            onHideShovelware = viewModel::onSetHideShovelware,
            onSaveDebridKey = viewModel::onSetDebridKey,
            onArchiveSignIn = viewModel::onArchiveSignIn,
            onArchiveSignOut = viewModel::onArchiveSignOut,
        ),
        contentPadding = contentPadding,
    )
}

/**
 * Big Picture-style: sections down the left, the chosen one on the right. Moving through the list
 * previews each section (no extra press); right steps into it. Stateless for the render test.
 */
@Composable
internal fun SettingsContent(
    section: SettingsSection,
    onSection: (SettingsSection) -> Unit,
    values: SettingsValues,
    actions: SettingsActions,
    contentPadding: PaddingValues,
) {
    Row(
        Modifier
            .fillMaxSize()
            .background(CrateColors.Bg)
            .padding(top = contentPadding.calculateTopPadding() + 16.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
    ) {
        // The section list scrolls when the screen is too short for it, so the last one is never
        // cut off; both sides go back to their tops when Up reaches the tabs.
        val sectionScroll = rememberScrollState()
        val pageScroll = rememberScrollState()
        ScrollToTopWithTopBar(sectionScroll)
        ScrollToTopWithTopBar(pageScroll)
        Column(
            Modifier
                .width(272.dp)
                .fillMaxHeight()
                .scrollsToEndOnDown(sectionScroll)
                .verticalScroll(sectionScroll)
                .padding(start = 32.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SettingsSection.entries.forEach { s ->
                SectionItem(s, status = statusFor(s, values), selected = s == section, onSelect = { onSection(s) })
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(CrateColors.Outline))
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .scrollsToEndOnDown(pageScroll)
                .verticalScroll(pageScroll)
                .padding(start = 40.dp, end = 40.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (section) {
                SettingsSection.FOLDERS -> Folders(values.folders, actions)
                SettingsSection.INTERFACE -> {
                    Header("Sound & feel", "How RetroCrate responds to your controller.")
                    Card {
                        ToggleRow("Navigation sounds", "Soft clicks when you move, select and go back with the controller. Touch stays silent.", values.uiSounds, actions.onUiSounds)
                        ToggleRow("Scroll vibration", "A light tick in your hands each time you move with the D-pad or stick.", values.scrollHaptics, actions.onScrollHaptics)
                    }
                }
                SettingsSection.CATALOG -> {
                    Header("Catalog", "Trim what shows up on Home, in Search and when browsing. Changes apply right away.")
                    Card {
                        ToggleRow("English / USA only", "Hide Japanese, European-language and other regional duplicates.", values.filters.englishOnly, actions.onEnglishOnly)
                        ToggleRow("Hide shovelware", "Hide filler from Switch publishers that put out hundreds of games nobody writes about.", values.filters.hideShovelware, actions.onHideShovelware)
                    }
                }
                SettingsSection.ARCHIVE -> {
                    Header(
                        "Internet Archive",
                        "Optional. Some copies on archive.org download only for signed-in members. Sign in with a free " +
                            "archive.org account and RetroCrate can use those too. Your password goes only to archive.org " +
                            "and isn't kept on this device.",
                    )
                    ArchiveAccountCard(values.archive, values.archiveSignIn, actions.onArchiveSignIn, actions.onArchiveSignOut)
                }
                SettingsSection.DEBRID -> {
                    Header(
                        "Debrid",
                        "Optional. Add a Premiumize or Real-Debrid key to get Switch and other hard-to-find games. " +
                            "RetroCrate finds torrents for a game and unlocks the best cached one for you.",
                    )
                    DebridKey("Premiumize", values.debrid.premiumizeApiKey) { actions.onSaveDebridKey(DebridProvider.PREMIUMIZE, it) }
                    DebridKey("Real-Debrid", values.debrid.realDebridApiKey) { actions.onSaveDebridKey(DebridProvider.REAL_DEBRID, it) }
                }
                SettingsSection.ABOUT -> About(values.version)
            }
        }
    }
}

private fun statusFor(s: SettingsSection, v: SettingsValues): String? = when (s) {
    SettingsSection.FOLDERS -> {
        val set = v.folders.count { it.uri != null }
        if (set == 0) "None chosen yet" else "$set of ${v.folders.size} systems"
    }
    SettingsSection.INTERFACE -> if (v.uiSounds) "Sounds on" else "Sounds off"
    SettingsSection.CATALOG -> null
    SettingsSection.ARCHIVE -> if (v.archive != null) "Signed in" else "Not signed in"
    SettingsSection.DEBRID -> if (v.debrid.anyConfigured) "Connected" else "Not set up"
    SettingsSection.ABOUT -> v.version.takeIf { it.isNotBlank() }?.let { "Version $it" }
}

@Composable
private fun SectionItem(section: SettingsSection, status: String?, selected: Boolean, onSelect: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // Focus previews the section, like Big Picture: no extra press to see what's inside.
            .onFocusChanged { if (it.isFocused && !selected) onSelect() }
            .crateFocus(shape = shape, interactionSource = interaction, scaleOnFocus = 1.02f)
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(if (selected) CrateColors.SurfaceRaised else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onSelect)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Selected = filled row + accent bar + bright text: not colour alone.
        Box(Modifier.width(3.dp).height(28.dp).clip(CircleShape).background(if (selected) CrateColors.Focus else androidx.compose.ui.graphics.Color.Transparent))
        Icon(section.icon, null, tint = if (selected) CrateColors.Text else CrateColors.TextSecondary, modifier = Modifier.size(22.dp))
        Column {
            Text(section.title, style = MaterialTheme.typography.titleSmall, color = if (selected) CrateColors.Text else CrateColors.TextSecondary)
            // Tertiary text never sits on a raised surface (DESIGN.md §2), so the selected row steps up.
            if (status != null) Text(status, style = MaterialTheme.typography.bodySmall, color = if (selected) CrateColors.TextSecondary else CrateColors.TextTertiary)
        }
    }
}

@Composable
private fun Header(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = CrateColors.Text, modifier = Modifier.semantics { heading() })
        Text(body, style = MaterialTheme.typography.bodyMedium, color = CrateColors.TextSecondary, modifier = Modifier.widthIn(max = 620.dp))
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CrateColors.Surface).padding(horizontal = 8.dp, vertical = 6.dp),
    ) { content() }
}

@Composable
private fun Folders(rows: List<PlatformFolderRow>, actions: SettingsActions) {
    Header(
        "Download folders",
        "Each system saves to its own folder, so your launcher finds games where it expects them. You'll also be asked the first time you install for a system.",
    )
    Card {
        rows.forEachIndexed { i, row ->
            if (i > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(CrateColors.Outline))
            FolderRow(row, onPick = { actions.onPickFolder(row.platform) }, onClear = { actions.onClearFolder(row.platform) })
        }
    }
}

@Composable
private fun FolderRow(row: PlatformFolderRow, onPick: () -> Unit, onClear: () -> Unit) {
    val folder = row.uri?.let { Uri.parse(it).lastPathSegment?.substringAfter(':')?.ifBlank { null } ?: "Chosen folder" }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(row.platform.style.accent))
        Column(Modifier.weight(1f)) {
            Text(row.platform.displayName, style = MaterialTheme.typography.titleSmall, color = CrateColors.Text)
            Text(
                folder ?: "Not chosen",
                style = MaterialTheme.typography.bodySmall,
                color = if (folder != null) CrateColors.TextSecondary else CrateColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (row.uri != null) {
            CrateIconButton(icon = Icons.Rounded.Close, label = "Forget the ${row.platform.displayName} folder", onClick = onClear)
        }
        CrateButton(text = if (row.uri == null) "Choose" else "Change", onClick = onPick)
    }
}

/** One focus stop per setting: the whole row toggles, the switch just shows the state. */
@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .crateFocus(shape = shape, interactionSource = interaction, scaleOnFocus = 1.01f)
            .heightIn(min = 72.dp)
            .clip(shape)
            .background(CrateColors.Surface) // opaque, so the focus glow stays outside the row
            .toggleable(value = checked, interactionSource = interaction, indication = null, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = CrateColors.Text)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CrateColors.TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            thumbContent = if (checked) {
                { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(14.dp), tint = CrateColors.Focus) }
            } else null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = CrateColors.Bg,
                checkedTrackColor = CrateColors.Focus,
                uncheckedThumbColor = CrateColors.TextSecondary,
                uncheckedTrackColor = CrateColors.SurfaceHigh,
                uncheckedBorderColor = CrateColors.Outline,
            ),
        )
    }
}

/**
 * A key, never shown back in full: connected keys read as "Connected · ending 4f2a". Paste a new
 * one to replace it; Remove clears it.
 */
@Composable
private fun DebridKey(provider: String, current: String?, onSave: (String) -> Unit) {
    var text by remember(current) { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val connected = !current.isNullOrBlank()
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(provider, style = MaterialTheme.typography.titleSmall, color = CrateColors.Text, modifier = Modifier.weight(1f))
                if (connected) {
                    Icon(Icons.Rounded.Check, null, tint = CrateColors.GoLight, modifier = Modifier.size(18.dp))
                    Text("Connected · ending ${current!!.takeLast(4)}", style = MaterialTheme.typography.labelMedium, color = CrateColors.GoLight)
                } else {
                    Text("Not set up", style = MaterialTheme.typography.labelMedium, color = CrateColors.TextTertiary)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val shape = RoundedCornerShape(10.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .crateFocus(shape = shape, scaleOnFocus = 1f)
                        .height(52.dp)
                        .clip(shape)
                        .background(if (focused) CrateColors.SurfaceHigh else CrateColors.SurfaceRaised)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it.trim() },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = CrateColors.Text),
                        cursorBrush = SolidColor(CrateColors.Focus),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused }
                            .dpadLeavesTextField(text = { text })
                            .semantics { contentDescription = "$provider API key" },
                        decorationBox = { inner ->
                            if (text.isEmpty()) {
                                Text(
                                    if (connected) "Paste a new key to replace it" else "Paste your API key",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CrateColors.TextSecondary,
                                )
                            }
                            inner()
                        },
                    )
                }
                CrateButton(text = "Save", onClick = { onSave(text); text = "" }, enabled = text.isNotBlank())
                if (connected) CrateButton(text = "Remove", onClick = { onSave("") })
            }
        }
    }
}

/**
 * Signed in: who, and Sign out. Signed out: email, password, Sign in, and archive.org's reason in
 * plain words when it says no. The fields are the same box as a debrid key's.
 */
@Composable
private fun ArchiveAccountCard(
    account: ArchiveAccount?,
    state: ArchiveSignInState,
    onSignIn: (String, String) -> Unit,
    onSignOut: () -> Unit,
) {
    var email by rememberSaveable(account) { mutableStateOf("") }
    // Not saveable: a password shouldn't outlive the screen.
    var password by remember(account) { mutableStateOf("") }
    val working = state == ArchiveSignInState.Working
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("archive.org account", style = MaterialTheme.typography.titleSmall, color = CrateColors.Text, modifier = Modifier.weight(1f))
                if (account != null) {
                    Icon(Icons.Rounded.Check, null, tint = CrateColors.GoLight, modifier = Modifier.size(18.dp))
                    Text(
                        "Signed in · ${account.email}",
                        style = MaterialTheme.typography.labelMedium,
                        color = CrateColors.GoLight,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text("Not signed in", style = MaterialTheme.typography.labelMedium, color = CrateColors.TextTertiary)
                }
            }
            if (account != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Sign-in-only copies on archive.org are available to you.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CrateColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    CrateButton(text = "Sign out", onClick = onSignOut)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextBox(email, { email = it.trim() }, "Email", KeyboardType.Email, secret = false, Modifier.weight(1f))
                    TextBox(password, { password = it }, "Password", KeyboardType.Password, secret = true, Modifier.weight(1f))
                    CrateButton(
                        text = if (working) "Signing in…" else "Sign in",
                        onClick = { onSignIn(email, password) },
                        enabled = !working && email.isNotBlank() && password.isNotEmpty(),
                    )
                }
                if (state is ArchiveSignInState.Failed) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Close, null, tint = CrateColors.Danger, modifier = Modifier.size(16.dp))
                        Text(state.message, style = MaterialTheme.typography.bodyMedium, color = CrateColors.Danger)
                    }
                }
            }
        }
    }
}

@Composable
private fun TextBox(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboard: KeyboardType,
    secret: Boolean,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .crateFocus(shape = shape, scaleOnFocus = 1f)
            .height(52.dp)
            .clip(shape)
            .background(if (focused) CrateColors.SurfaceHigh else CrateColors.SurfaceRaised)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = CrateColors.Text),
            cursorBrush = SolidColor(CrateColors.Focus),
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .dpadLeavesTextField(text = { value })
                .semantics { contentDescription = "archive.org $label" },
            decorationBox = { inner ->
                if (value.isEmpty()) Text(label, style = MaterialTheme.typography.bodyMedium, color = CrateColors.TextSecondary)
                inner()
            },
        )
    }
}

@Composable
private fun About(version: String) {
    Header("About", "RetroCrate finds and downloads games for the launcher you already use. It doesn't run games itself.")
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Fact("Version", version.ifBlank { "—" })
            Fact("Catalog", "OpenVGDB, plus the live Switch list from titledb")
            Fact("Downloads from", "Vimm's Lair, Internet Archive and your debrid service if set — whichever is fastest")
            Fact("Box art", "libretro-thumbnails")
            Fact("Type", "Barlow, under the SIL Open Font License")
        }
    }
    LastCrash()
    Spacer(Modifier.height(4.dp))
}

/** The last crash, if there was one: what went wrong, ready to share with whoever fixes it. */
@Composable
private fun LastCrash() {
    val context = LocalContext.current
    var report by remember { mutableStateOf(CrashLog.read(context)) }
    val text = report ?: return
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Last crash", style = MaterialTheme.typography.titleSmall, color = CrateColors.Text, modifier = Modifier.weight(1f))
                CrateButton(text = "Share", onClick = {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_SUBJECT, "RetroCrate crash")
                        .putExtra(android.content.Intent.EXTRA_TEXT, text)
                    runCatching { context.startActivity(android.content.Intent.createChooser(send, "Share crash report")) }
                })
                CrateButton(text = "Clear", onClick = { CrashLog.clear(context); report = null })
            }
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(
                    text.lines().take(14).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = CrateColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.bodySmall, color = CrateColors.TextTertiary, modifier = Modifier.width(140.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, color = CrateColors.Text)
    }
}
