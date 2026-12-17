package com.sayonara.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.api.YtDlpStatus
import com.sayonara.app.domain.SettingsCategory
import com.sayonara.app.domain.ThemePreference
import com.sayonara.app.feature.settings.SettingsActions
import com.sayonara.app.feature.settings.SettingsScreen
import com.sayonara.app.feature.settings.SettingsUiState
import com.sayonara.app.ui.SayonaraTheme
import com.sayonara.app.ui.UpdateInstallConfirmationDialog
import com.sayonara.app.updates.AppUpdateState
import com.sayonara.app.updates.AvailableUpdate
import kotlin.test.Test
import kotlin.test.assertTrue

class SettingsUpdateInteractionTest {
    private fun actions(
        onCheckForUpdates: () -> Unit = {},
        onInstallUpdate: () -> Unit = {},
        onUpdateYtDlp: () -> Unit = {},
    ) = SettingsActions(
        onSelectCategory = {},
        onSave = {},
        onDefaultTemplate = {},
        onQuality = {},
        onConcurrency = {},
        onPoliteMode = {},
        onSearchResults = {},
        onMinScore = {},
        onPlexEnabled = {},
        onPlexSection = {},
        onPlexPathMaps = {},
        onPlexLockTitles = {},
        onPlexCreatePlaylists = {},
        onPlexReplacePlaylists = {},
        onPlexScanWait = {},
        onPlexMatchWait = {},
        onPlexMatchTimeout = {},
        onSetSecret = { _, _ -> },
        onClearSecret = {},
        onUploadCookies = {},
        onTestSpotify = {},
        onTestPlex = {},
        onUpdateYtDlp = onUpdateYtDlp,
        onAutoUpdate = {},
        onTheme = {},
        onReplaceToken = {},
        onDisconnect = {},
        onCheckForUpdates = onCheckForUpdates,
        onInstallUpdate = onInstallUpdate,
    )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aboutUpdatesRowTriggersCheckAndInstallActions() = runDesktopComposeUiTest(width = 1200, height = 900) {
        var checked = false
        setContent {
            SayonaraTheme(ThemePreference.Light) {
                SettingsScreen(
                    state = SettingsUiState(
                        category = SettingsCategory.About,
                        appUpdateState = AppUpdateState.Idle,
                    ),
                    actions = actions(onCheckForUpdates = { checked = true }),
                )
            }
        }
        onNodeWithText("Updates").assertExists()
        onNodeWithText("Check").performClick()
        assertTrue(checked)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aboutUpdatesRowShowsUpdateButtonWhenAvailable() = runDesktopComposeUiTest(width = 1200, height = 900) {
        var installed = false
        val available = AvailableUpdate(
            versionName = "2026.12.14.1200",
            releaseName = "Sayonara 2026.12.14.1200",
            releaseNotes = null,
            releasePageUrl = "https://github.com/j-roskopf/Sayonara/releases/tag/2026.12.14.1200",
            asset = null,
        )
        setContent {
            SayonaraTheme(ThemePreference.Light) {
                SettingsScreen(
                    state = SettingsUiState(
                        category = SettingsCategory.About,
                        appUpdateState = AppUpdateState.Available(available),
                    ),
                    actions = actions(onInstallUpdate = { installed = true }),
                )
            }
        }
        onNodeWithText("Version 2026.12.14.1200 is available").assertExists()
        onNodeWithText("Update").performClick()
        assertTrue(installed)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun installConfirmationDialogInvokesConfirmAndDismiss() = runDesktopComposeUiTest(width = 1200, height = 900) {
        var confirmed = false
        setContent {
            SayonaraTheme(ThemePreference.Dark) {
                UpdateInstallConfirmationDialog(
                    versionName = "2026.12.14.1200",
                    onDismiss = {},
                    onConfirm = { confirmed = true },
                )
            }
        }
        onNodeWithText("Install Sayonara 2026.12.14.1200?").assertExists()
        onNodeWithText("Install now").performClick()
        assertTrue(confirmed)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ytDlpSettingsTriggersUpdateAndShowsUpdatingState() = runDesktopComposeUiTest(width = 1200, height = 900) {
        var triggered = false
        setContent {
            SayonaraTheme(ThemePreference.Light) {
                SettingsScreen(
                    state = SettingsUiState(
                        category = SettingsCategory.YtDlp,
                        draft = ServerSettingsDto(),
                        ytDlp = YtDlpStatus(version = "2026.12.01", updating = false),
                        ytDlpUpdating = false,
                    ),
                    actions = actions(onUpdateYtDlp = { triggered = true }),
                )
            }
        }
        onNodeWithText("Update now").assertIsEnabled().performClick()
        assertTrue(triggered)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ytDlpSettingsDisablesButtonWhileUpdating() = runDesktopComposeUiTest(width = 1200, height = 900) {
        setContent {
            SayonaraTheme(ThemePreference.Light) {
                SettingsScreen(
                    state = SettingsUiState(
                        category = SettingsCategory.YtDlp,
                        draft = ServerSettingsDto(),
                        ytDlp = YtDlpStatus(version = "2026.12.01", updating = false),
                        ytDlpUpdating = true,
                    ),
                    actions = actions(),
                )
            }
        }
        onNodeWithText("Updating yt-dlp…").assertIsNotEnabled()
    }
}
