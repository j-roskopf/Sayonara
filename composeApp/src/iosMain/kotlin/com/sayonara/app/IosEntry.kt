package com.sayonara.app

import androidx.compose.ui.window.ComposeUIViewController
import com.sayonara.app.platform.SharedLinkInbox
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController = ComposeUIViewController { SayonaraApp() }

/** Called by the iOS app when it consumes an App Group pending share. */
fun publishSharedLink(text: String) {
    SharedLinkInbox.publish(text)
}
