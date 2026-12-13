package com.sayonara.app

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Sayonara",
        state = rememberWindowState(width = 1180.dp, height = 820.dp),
    ) {
        window.minimumSize = Dimension(900, 600)
        SayonaraApp()
    }
}
