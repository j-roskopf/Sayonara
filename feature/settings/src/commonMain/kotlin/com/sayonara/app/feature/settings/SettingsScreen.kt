package com.sayonara.app.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.X
import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.CheckReport
import com.sayonara.app.api.SecretKeys
import com.sayonara.app.api.SecretSource
import com.sayonara.app.domain.SettingsCategory
import com.sayonara.app.domain.ThemePreference
import com.sayonara.app.platform.SayonaraBuildInfo
import com.sayonara.app.platform.openExternalUrl
import com.sayonara.app.ui.ErrorBanner
import com.sayonara.app.ui.PageHeader
import com.sayonara.app.ui.SayonaraAppIcon
import com.sayonara.app.ui.StateChip
import com.sayonara.app.ui.SurfaceCard
import com.sayonara.app.ui.UpdateProgressRing
import com.sayonara.app.updates.AppUpdateState

data class SettingsActions(
    val onSelectCategory: (SettingsCategory) -> Unit,
    val onSave: () -> Unit,
    val onDefaultTemplate: (String) -> Unit,
    val onQuality: (AudioQuality) -> Unit,
    val onConcurrency: (Int) -> Unit,
    val onPoliteMode: (Boolean) -> Unit,
    val onSearchResults: (Int) -> Unit,
    val onMinScore: (Int) -> Unit,
    val onPlexEnabled: (Boolean) -> Unit,
    val onPlexSection: (String) -> Unit,
    val onPlexPathMaps: (String) -> Unit,
    val onPlexLockTitles: (Boolean) -> Unit,
    val onPlexCreatePlaylists: (Boolean) -> Unit,
    val onPlexReplacePlaylists: (Boolean) -> Unit,
    val onPlexScanWait: (Int) -> Unit,
    val onPlexMatchWait: (Int) -> Unit,
    val onPlexMatchTimeout: (Int) -> Unit,
    val onSetSecret: (String, String) -> Unit,
    val onClearSecret: (String) -> Unit,
    val onUploadCookies: (String) -> Unit,
    val onTestSpotify: () -> Unit,
    val onTestPlex: () -> Unit,
    val onUpdateYtDlp: () -> Unit,
    val onAutoUpdate: (Boolean) -> Unit,
    val onTheme: (ThemePreference) -> Unit,
    val onReplaceToken: (String) -> Unit,
    val onDisconnect: () -> Unit,
    val onCheckForUpdates: () -> Unit = {},
    val onInstallUpdate: () -> Unit = {},
)

@Composable
fun SettingsRoute(viewModel: SettingsViewModel, onDisconnected: () -> Unit) {
    val state by viewModel.state.collectAsState()
    val actions = remember(viewModel) {
        SettingsActions(
            onSelectCategory = viewModel::selectCategory,
            onSave = { viewModel.save() },
            onDefaultTemplate = viewModel::setDefaultTemplate,
            onQuality = viewModel::setQuality,
            onConcurrency = viewModel::setConcurrency,
            onPoliteMode = viewModel::setPoliteMode,
            onSearchResults = viewModel::setSearchResults,
            onMinScore = viewModel::setMinScore,
            onPlexEnabled = { value -> viewModel.updatePlex { it.copy(enabled = value) } },
            onPlexSection = { value -> viewModel.updatePlex { it.copy(sectionId = value.ifBlank { null }) } },
            onPlexPathMaps = { value ->
                viewModel.updatePlex {
                    it.copy(pathMaps = value.split(',').map(String::trim).filter(String::isNotEmpty))
                }
            },
            onPlexLockTitles = { value -> viewModel.updatePlex { it.copy(lockTitles = value) } },
            onPlexCreatePlaylists = { value -> viewModel.updatePlex { it.copy(createPlaylists = value) } },
            onPlexReplacePlaylists = { value -> viewModel.updatePlex { it.copy(replacePlaylists = value) } },
            onPlexScanWait = { value -> viewModel.updatePlex { it.copy(scanWaitSeconds = value) } },
            onPlexMatchWait = { value -> viewModel.updatePlex { it.copy(matchWaitSeconds = value) } },
            onPlexMatchTimeout = { value -> viewModel.updatePlex { it.copy(matchTimeoutSeconds = value) } },
            onSetSecret = viewModel::setSecret,
            onClearSecret = viewModel::clearSecret,
            onUploadCookies = viewModel::uploadCookies,
            onTestSpotify = viewModel::testSpotify,
            onTestPlex = viewModel::testPlex,
            onUpdateYtDlp = viewModel::updateYtDlp,
            onAutoUpdate = viewModel::setAutoUpdate,
            onTheme = viewModel::setTheme,
            onReplaceToken = viewModel::replaceToken,
            onDisconnect = { viewModel.disconnect(onDisconnected) },
            onCheckForUpdates = viewModel::checkForUpdates,
            onInstallUpdate = viewModel::installAvailableUpdate,
        )
    }
    SettingsScreen(state, actions)
}

@Composable
fun SettingsScreen(state: SettingsUiState, actions: SettingsActions) {
    Column(Modifier.fillMaxSize()) {
        PageHeader("Settings", "Server behaviour, layout and credentials.")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsCategory.entries.forEach { category ->
                val selected = category == state.category
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.clickable { actions.onSelectCategory(category) }
                        .semantics { contentDescription = "Settings ${category.title}" },
                ) {
                    Text(
                        category.title,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val error = state.error
            if (error != null) ErrorBanner(error.text, error.hint)
            state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            when (state.category) {
                SettingsCategory.Server -> ServerSettings(state, actions)
                SettingsCategory.Layout -> LayoutSettings(state, actions)
                SettingsCategory.Downloads -> DownloadSettings(state, actions)
                SettingsCategory.Matching -> MatchingSettings(state, actions)
                SettingsCategory.Credentials -> CredentialsSettings(state, actions)
                SettingsCategory.Plex -> PlexSettingsScreen(state, actions)
                SettingsCategory.YtDlp -> YtDlpSettings(state, actions)
                SettingsCategory.Appearance -> AppearanceSettings(state, actions)
                SettingsCategory.About -> AboutSettings(state, actions)
            }
        }
    }
}

@Composable
private fun SaveRow(onSave: () -> Unit, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Button(onClick = onSave, enabled = enabled) { Text("Save") }
    }
}

@Composable
private fun ServerSettings(state: SettingsUiState, actions: SettingsActions) {
    var token by remember { mutableStateOf("") }
    SurfaceCard {
        Text("Connection", style = MaterialTheme.typography.titleMedium)
        Text(state.serverUrl, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("Replace API token") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { actions.onReplaceToken(token); token = "" }) { Text("Replace token") }
            OutlinedButton(onClick = actions.onDisconnect) { Text("Disconnect") }
        }
    }
    SurfaceCard {
        Text("Server info", style = MaterialTheme.typography.titleMedium)
        val info = state.serverInfo
        if (info == null) {
            Text("Not loaded.", style = MaterialTheme.typography.bodySmall)
        } else {
            InfoRow("Version", info.version)
            InfoRow("yt-dlp", info.ytDlp.version ?: "unknown")
            InfoRow("Library", info.libraryDir)
            InfoRow("Staging", info.stagingDir)
            InfoRow("Same filesystem", if (info.sameFilesystem) "yes" else "no (copy fallback)")
            InfoRow("Effective uid / gid", "${info.uid ?: "?"} / ${info.gid ?: "?"}")
            InfoRow("umask", info.umask)
            Text(
                "Ownership comes from PUID / PGID / UMASK in docker-compose and is read-only here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            info.warnings.forEach { warning ->
                Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun LayoutSettings(state: SettingsUiState, actions: SettingsActions) {
    val draft = state.draft ?: return
    var menu by remember { mutableStateOf(false) }
    SurfaceCard {
        Text("Default layout", style = MaterialTheme.typography.titleMedium)
        Text(
            "Tokens: {artist} {artists} {albumArtist} {album} {title} {track:02} {disc} {year} {playlist}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = draft.layout.defaultTemplate,
            onValueChange = actions.onDefaultTemplate,
            label = { Text("Template") },
            singleLine = true,
            isError = state.templateErrors.isNotEmpty(),
            supportingText = {
                if (state.templateErrors.isNotEmpty()) {
                    Text(state.templateErrors.first().message, color = MaterialTheme.colorScheme.error)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                OutlinedButton(onClick = { menu = true }) { Text("Presets") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    state.presets.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.name) },
                            onClick = {
                                actions.onDefaultTemplate(preset.template)
                                menu = false
                            },
                        )
                    }
                }
            }
            Button(onClick = actions.onSave, enabled = state.templateErrors.isEmpty()) { Text("Save layout") }
        }
        Spacer(Modifier.height(12.dp))
        Text("Preview", style = MaterialTheme.typography.titleSmall)
        state.previewRows.forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(row.relativePath, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}

@Composable
private fun DownloadSettings(state: SettingsUiState, actions: SettingsActions) {
    val draft = state.draft ?: return
    var qualityMenu by remember { mutableStateOf(false) }
    SurfaceCard {
        Text("Downloads", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Default quality", modifier = Modifier.weight(1f))
            Box {
                OutlinedButton(onClick = { qualityMenu = true }) { Text(draft.downloads.defaultQuality.label) }
                DropdownMenu(expanded = qualityMenu, onDismissRequest = { qualityMenu = false }) {
                    AudioQuality.entries.forEach { quality ->
                        DropdownMenuItem(
                            text = { Text(quality.label) },
                            onClick = { actions.onQuality(quality); qualityMenu = false },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Concurrent tracks", modifier = Modifier.weight(1f))
            Stepper(draft.downloads.concurrency, 1, 4, actions.onConcurrency)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Polite mode")
                Text(
                    "Slow the request rate to YouTube (MDL's sleep flags).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = draft.downloads.politeMode,
                onCheckedChange = actions.onPoliteMode,
                modifier = Modifier.semantics { contentDescription = "Polite mode" },
            )
        }
        SaveRow(actions.onSave)
    }
}

@Composable
private fun MatchingSettings(state: SettingsUiState, actions: SettingsActions) {
    val draft = state.draft ?: return
    SurfaceCard {
        Text("Matching", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Search results")
                Text("How many YouTube candidates to score (1–25).", style = MaterialTheme.typography.bodySmall)
            }
            Stepper(draft.matching.searchResults, 1, 25, actions.onSearchResults)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Minimum score")
                Text(
                    "At or above this score the track downloads automatically; below it goes to review.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Stepper(draft.matching.minScore, 0, 200, actions.onMinScore, step = 5)
        }
        SaveRow(actions.onSave)
    }
}

@Composable
private fun SecretVisibilityToggle(revealed: Boolean, key: String, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            imageVector = if (revealed) Lucide.EyeOff else Lucide.Eye,
            contentDescription = if (revealed) "Hide $key" else "Show $key",
        )
    }
}

@Composable
private fun CredentialsSettings(state: SettingsUiState, actions: SettingsActions) {
    CredentialKeys.forEach { key ->
        var value by remember(key) { mutableStateOf("") }
        var revealed by remember(key) { mutableStateOf(false) }
        val transformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation()
        val status = state.secrets.firstOrNull { it.key == key }
        SurfaceCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(key, style = MaterialTheme.typography.titleSmall)
                    Text(status?.description ?: "Not set", style = MaterialTheme.typography.bodySmall)
                }
                StateChip(
                    when (status?.source) {
                        SecretSource.Env -> "Env"
                        SecretSource.App -> "Set"
                        else -> "Missing"
                    },
                    when (status?.source) {
                        SecretSource.Env -> com.sayonara.app.ui.ChipTone.Accent
                        SecretSource.App -> com.sayonara.app.ui.ChipTone.Success
                        else -> com.sayonara.app.ui.ChipTone.Warning
                    },
                )
            }
            val locked = status?.source == SecretSource.Env
            if (key == SecretKeys.YoutubeCookies) {
                Text(
                    "Paste a Netscape cookies.txt export. " + if (locked) "Locked by SAYONARA_COOKIES_FILE." else "",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("cookies.txt contents") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    enabled = !locked,
                    visualTransformation = transformation,
                    trailingIcon = {
                        SecretVisibilityToggle(revealed, key) { revealed = !revealed }
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { actions.onUploadCookies(value); value = "" }, enabled = !locked) {
                        Text("Upload cookies")
                    }
                    OutlinedButton(onClick = { actions.onClearSecret(key) }, enabled = !locked) { Text("Clear") }
                }
            } else {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("New value") },
                    singleLine = true,
                    visualTransformation = transformation,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !locked,
                    trailingIcon = {
                        SecretVisibilityToggle(revealed, key) { revealed = !revealed }
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { actions.onSetSecret(key, value); value = "" }, enabled = !locked) { Text("Save") }
                    OutlinedButton(onClick = { actions.onClearSecret(key) }, enabled = !locked) { Text("Clear") }
                }
            }
            if (locked) {
                Text(
                    "This credential is controlled by an environment variable and cannot be changed here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    SurfaceCard {
        Text("Spotify test", style = MaterialTheme.typography.titleMedium)
        Button(onClick = actions.onTestSpotify, enabled = !state.spotifyTesting) {
            if (state.spotifyTesting) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (state.spotifyTesting) "Testing Spotify credentials" else "Test Spotify credentials")
        }
        state.spotifyReport?.let { ReportView(it) }
    }
}

@Composable
private fun PlexSettingsScreen(state: SettingsUiState, actions: SettingsActions) {
    val draft = state.draft ?: return
    var pathMaps by remember(draft.plex.pathMaps) { mutableStateOf(draft.plex.pathMaps.joinToString(",")) }
    SurfaceCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Plex sync")
                Text("Refresh touched albums, lock titles and create playlists.", style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = draft.plex.enabled,
                onCheckedChange = actions.onPlexEnabled,
                modifier = Modifier.semantics { contentDescription = "Plex enabled" },
            )
        }
        OutlinedTextField(
            value = draft.plex.sectionId.orEmpty(),
            onValueChange = actions.onPlexSection,
            label = { Text("Music section ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = pathMaps,
            onValueChange = { pathMaps = it; actions.onPlexPathMaps(it) },
            label = { Text("Path maps (LOCAL=PLEX, comma separated)") },
            singleLine = true,
            supportingText = { Text("Example: /music=/data/Music") },
            modifier = Modifier.fillMaxWidth(),
        )
        ToggleRow("Lock titles", draft.plex.lockTitles, actions.onPlexLockTitles)
        ToggleRow("Create playlists", draft.plex.createPlaylists, actions.onPlexCreatePlaylists)
        ToggleRow("Replace existing playlists", draft.plex.replacePlaylists, actions.onPlexReplacePlaylists)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Scan wait (s)", modifier = Modifier.weight(1f))
            Stepper(draft.plex.scanWaitSeconds, 0, 600, actions.onPlexScanWait, step = 10)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Match wait (s)", modifier = Modifier.weight(1f))
            Stepper(draft.plex.matchWaitSeconds, 0, 600, actions.onPlexMatchWait, step = 10)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Match timeout (s)", modifier = Modifier.weight(1f))
            Stepper(draft.plex.matchTimeoutSeconds, 0, 3600, actions.onPlexMatchTimeout, step = 30)
        }
        SaveRow(actions.onSave)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = actions.onTestPlex, enabled = !state.plexTesting) {
            if (state.plexTesting) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (state.plexTesting) "Testing Plex connection" else "Test Plex connection")
        }
        state.plexReport?.let { ReportView(it) }
    }
}

@Composable
private fun YtDlpSettings(state: SettingsUiState, actions: SettingsActions) {
    val draft = state.draft ?: return
    SurfaceCard {
        Text("yt-dlp", style = MaterialTheme.typography.titleMedium)
        InfoRow("Version", state.ytDlp?.version ?: "unknown")
        InfoRow("Last check", state.ytDlp?.lastCheckAt ?: "never")
        InfoRow(
            "Last result",
            when (val result = state.ytDlp?.lastResult) {
                is com.sayonara.app.api.YtDlpUpdateResult.Updated -> "Updated ${result.from ?: "?"} → ${result.to}"
                com.sayonara.app.api.YtDlpUpdateResult.UpToDate -> "Up to date"
                is com.sayonara.app.api.YtDlpUpdateResult.Failed -> "Failed: ${result.message}"
                null -> "—"
            },
        )
        state.serverInfo?.warnings?.forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        ToggleRow("Daily auto-update", draft.ytDlp.autoUpdate, actions.onAutoUpdate)
        val updating = state.ytDlpUpdating || state.ytDlp?.updating == true
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = actions.onUpdateYtDlp, enabled = !updating) {
                if (updating) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (updating) "Updating yt-dlp…" else "Update now")
            }
            OutlinedButton(onClick = actions.onSave) { Text("Save") }
        }
    }
}

@Composable
private fun AppearanceSettings(state: SettingsUiState, actions: SettingsActions) {
    SurfaceCard {
        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemePreference.entries.forEach { theme ->
                val selected = state.theme == theme
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.clickable { actions.onTheme(theme) }
                        .semantics { contentDescription = "Theme ${theme.name}" },
                ) {
                    Text(
                        theme.name,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutSettings(state: SettingsUiState, actions: SettingsActions) {
    SurfaceCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(bottom = 6.dp),
        ) {
            SayonaraAppIcon(size = 28.dp)
            Text("About", style = MaterialTheme.typography.titleMedium)
        }
        InfoRow("Client", SayonaraBuildInfo.versionName)
        InfoRow("Server", state.serverInfo?.version ?: "not connected")
        InfoRow("Repository", "${SayonaraBuildInfo.githubOwner}/${SayonaraBuildInfo.githubRepo}")
        Spacer(Modifier.height(6.dp))
        Text(
            "Sayonara turns Spotify, YouTube Music and ListenBrainz sources into a tagged MP3 library on your NAS.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    AboutUpdateCard(
        updateState = state.appUpdateState,
        onCheckForUpdates = actions.onCheckForUpdates,
        onInstallUpdate = actions.onInstallUpdate,
    )
    SurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Project on GitHub", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Source code, releases, and issues",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = { openExternalUrl(ProjectGitHubUrl) },
            ) {
                Text("GitHub")
            }
        }
    }
}

@Composable
private fun AboutUpdateCard(
    updateState: AppUpdateState,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
) {
    val checking = updateState == AppUpdateState.Checking
    val installing = updateState as? AppUpdateState.Installing
    val failed = updateState as? AppUpdateState.Failed
    val subtitle = when (updateState) {
        AppUpdateState.Idle -> "Check GitHub releases for a newer build"
        AppUpdateState.Checking -> "Checking GitHub releases..."
        AppUpdateState.Current -> "Sayonara is up to date"
        is AppUpdateState.Available -> "Version ${updateState.update.versionName} is available"
        is AppUpdateState.Installing -> updateState.message
        is AppUpdateState.Failed -> updateState.message
    }
    SurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Updates", style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when {
                installing != null -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UpdateProgressRing(
                            progress = installing.progress,
                            modifier = Modifier.size(18.dp),
                        )
                        OutlinedButton(onClick = {}, enabled = false) {
                            Text("Updating")
                        }
                    }
                }
                updateState is AppUpdateState.Available -> {
                    Button(onClick = onInstallUpdate) {
                        Text("Update")
                    }
                }
                failed?.lastKnownUpdate != null -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onCheckForUpdates) {
                            Text("Check")
                        }
                        Button(onClick = onInstallUpdate) {
                            Text("Retry")
                        }
                    }
                }
                else -> {
                    OutlinedButton(
                        onClick = onCheckForUpdates,
                        enabled = !checking,
                    ) {
                        Text(if (checking) "Checking" else "Check")
                    }
                }
            }
        }
    }
}

private const val ProjectGitHubUrl =
    "https://github.com/${SayonaraBuildInfo.githubOwner}/${SayonaraBuildInfo.githubRepo}"

@Composable
private fun ReportView(report: CheckReport) {
    Column(Modifier.padding(top = 8.dp)) {
        StateChip(if (report.passed) "All checks passed" else "Some checks failed",
            if (report.passed) com.sayonara.app.ui.ChipTone.Success else com.sayonara.app.ui.ChipTone.Error)
        report.checks.forEach { check ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (check.passed) Lucide.Check else Lucide.X,
                    contentDescription = null,
                    tint = if (check.passed) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    check.name + (check.detail?.let { " — $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun Stepper(value: Int, min: Int, max: Int, onChange: (Int) -> Unit, step: Int = 1) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange((value - step).coerceAtLeast(min)) }) {
            Icon(
                imageVector = Lucide.Minus,
                contentDescription = "Decrease",
                modifier = Modifier.size(18.dp),
            )
        }
        Text(value.toString(), style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = { onChange((value + step).coerceAtMost(max)) }) {
            Icon(
                imageVector = Lucide.Plus,
                contentDescription = "Increase",
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
