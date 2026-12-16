package com.sayonara.app.platform

import java.awt.GraphicsEnvironment
import java.awt.Taskbar
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared state between `DesktopBackgroundJobPlatform` and Compose Desktop's `Main.kt`
 * (window title, tray tooltip, and hide-to-tray behavior while jobs are active).
 */
object DesktopBackgroundJobHost {
    private val _progress = MutableStateFlow<BackgroundJobProgress?>(null)
    val progress: StateFlow<BackgroundJobProgress?> = _progress.asStateFlow()

    @Volatile
    var trayNotificationHandler: ((BackgroundJobAlert) -> Boolean)? = null

    internal fun publishProgress(progress: BackgroundJobProgress?) {
        _progress.value = progress
    }
}

actual fun createBackgroundJobPlatform(): BackgroundJobPlatform = DesktopBackgroundJobPlatform()

private class DesktopBackgroundJobPlatform : BackgroundJobPlatform {
    private val osName: String = System.getProperty("os.name").orEmpty().lowercase(Locale.US)

    override fun updateProgress(progress: BackgroundJobProgress?) {
        DesktopBackgroundJobHost.publishProgress(progress)
        updateTaskbar(progress)
    }

    override fun postAlert(alert: BackgroundJobAlert) {
        val handledByTray = runCatching {
            DesktopBackgroundJobHost.trayNotificationHandler?.invoke(alert) == true
        }.getOrDefault(false)

        if (!handledByTray) {
            sendOsNotification(alert.title, alert.body)
        }
        if (alert.kind == BackgroundJobAlertKind.NeedsReview || alert.kind == BackgroundJobAlertKind.Failed) {
            requestUserAttention()
        }
    }

    private fun updateTaskbar(progress: BackgroundJobProgress?) {
        if (GraphicsEnvironment.isHeadless()) return
        runCatching {
            if (!Taskbar.isTaskbarSupported()) return
            val taskbar = Taskbar.getTaskbar()
            if (taskbar.isSupported(Taskbar.Feature.PROGRESS_VALUE)) {
                val value = if (progress != null && !progress.indeterminate && progress.total > 0) {
                    ((progress.completed * 100) / progress.total).coerceIn(0, 100)
                } else {
                    -1
                }
                taskbar.setProgressValue(value)
            }
            if (taskbar.isSupported(Taskbar.Feature.ICON_BADGE_TEXT)) {
                val badge = when {
                    progress == null -> null
                    progress.total > 0 -> {
                        val remaining = (progress.total - progress.completed).coerceAtLeast(1)
                        remaining.toString()
                    }
                    else -> progress.activeJobCount.coerceAtLeast(1).toString()
                }
                taskbar.setIconBadge(badge)
            }
        }
    }

    private fun requestUserAttention() {
        if (GraphicsEnvironment.isHeadless()) return
        runCatching {
            if (!Taskbar.isTaskbarSupported()) return
            val taskbar = Taskbar.getTaskbar()
            if (taskbar.isSupported(Taskbar.Feature.USER_ATTENTION)) {
                taskbar.requestUserAttention(true, false)
            }
        }
    }

    private fun sendOsNotification(title: String, body: String) {
        if (GraphicsEnvironment.isHeadless()) return
        runCatching {
            when {
                "mac" in osName && File("/usr/bin/osascript").canExecute() -> {
                    ProcessBuilder(
                        "/usr/bin/osascript",
                        "-e", "on run argv",
                        "-e", "display notification (item 2 of argv) with title (item 1 of argv)",
                        "-e", "end run",
                        "--",
                        title,
                        body,
                    ).start()
                }
                commandExists("notify-send") -> {
                    ProcessBuilder("notify-send", "--app-name=Sayonara", title, body).start()
                }
            }
        }
    }

    private fun commandExists(command: String): Boolean =
        System.getenv("PATH").orEmpty()
            .split(File.pathSeparator)
            .any { dir -> File(dir, command).canExecute() }
}
