package com.sayonara.app

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import com.sayonara.app.platform.BackgroundJobAlertKind
import com.sayonara.app.platform.DesktopBackgroundJobHost
import java.awt.Dimension
import java.awt.SystemTray
import java.awt.Taskbar
import java.awt.image.BufferedImage
import java.util.Locale
import javax.imageio.ImageIO

private fun loadAppIconImage(): BufferedImage? =
    Thread.currentThread().contextClassLoader
        ?.getResourceAsStream("icons/sayonara.png")
        ?.use(ImageIO::read)

private fun BufferedImage.toPainter(): Painter = BitmapPainter(toComposeImageBitmap())

fun main() {
    val appIconImage = loadAppIconImage()
    if (appIconImage != null && Taskbar.isTaskbarSupported()) {
        runCatching {
            val taskbar = Taskbar.getTaskbar()
            if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) {
                taskbar.iconImage = appIconImage
            }
        }
    }
    val appIconPainter = appIconImage?.toPainter()
    val traySupported = runCatching { SystemTray.isSupported() }.getOrDefault(false)
    val isMacOs = System.getProperty("os.name").orEmpty().lowercase(Locale.US).contains("mac")

    application {
        val progress by DesktopBackgroundJobHost.progress.collectAsState()
        var windowVisible by remember { mutableStateOf(true) }
        val windowState = rememberWindowState(width = 1180.dp, height = 820.dp)
        val showTray = traySupported && appIconPainter != null && (!windowVisible || progress != null)

        val windowTitle = remember(progress) {
            val active = progress
            when {
                active == null -> "Sayonara"
                !active.indeterminate && active.total > 0 ->
                    "Sayonara — ${active.completed}/${active.total} · ${active.title}"
                else -> "Sayonara — ${active.title}"
            }
        }

        if (showTray) {
            val trayState = rememberTrayState()
            DisposableEffect(trayState, isMacOs) {
                if (!isMacOs) {
                    DesktopBackgroundJobHost.trayNotificationHandler = { alert ->
                        val type = when (alert.kind) {
                            BackgroundJobAlertKind.Completed -> Notification.Type.Info
                            BackgroundJobAlertKind.CompletedWithIssues,
                            BackgroundJobAlertKind.NeedsReview,
                            -> Notification.Type.Warning
                            BackgroundJobAlertKind.Failed -> Notification.Type.Error
                        }
                        trayState.sendNotification(Notification(alert.title, alert.body, type))
                        true
                    }
                }
                onDispose {
                    DesktopBackgroundJobHost.trayNotificationHandler = null
                }
            }
            val tooltip = progress?.let { "${it.title}: ${it.detail}" } ?: "Sayonara"
            Tray(
                icon = appIconPainter,
                state = trayState,
                tooltip = tooltip,
                onAction = { windowVisible = true },
            ) {
                Item(
                    text = if (windowVisible) "Bring Sayonara to front" else "Open Sayonara",
                    onClick = { windowVisible = true },
                )
                progress?.let { active ->
                    Item(
                        text = "${active.title} — ${active.detail}",
                        enabled = false,
                        onClick = {},
                    )
                }
                Separator()
                Item(
                    text = "Quit Sayonara",
                    onClick = ::exitApplication,
                )
            }
        }

        Window(
            onCloseRequest = {
                if (progress != null && traySupported && appIconPainter != null) {
                    windowVisible = false
                } else {
                    exitApplication()
                }
            },
            visible = windowVisible,
            title = windowTitle,
            icon = appIconPainter,
            state = windowState,
        ) {
            window.minimumSize = Dimension(900, 600)
            SayonaraApp()
        }
    }
}
