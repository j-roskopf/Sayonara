package com.sayonara.app

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension
import java.awt.Taskbar
import java.awt.image.BufferedImage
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
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Sayonara",
            icon = appIconPainter,
            state = rememberWindowState(width = 1180.dp, height = 820.dp),
        ) {
            window.minimumSize = Dimension(900, 600)
            SayonaraApp()
        }
    }
}
