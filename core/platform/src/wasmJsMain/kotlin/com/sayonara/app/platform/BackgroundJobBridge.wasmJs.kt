@file:OptIn(ExperimentalWasmJsInterop::class)

package com.sayonara.app.platform

import kotlin.js.ExperimentalWasmJsInterop

actual fun createBackgroundJobPlatform(): BackgroundJobPlatform = WebBackgroundJobPlatform()

private class WebBackgroundJobPlatform : BackgroundJobPlatform {
    private var requestedPermission = false

    override fun prepareForBackgroundWork() {
        if (requestedPermission) return
        requestedPermission = true
        jsRequestNotificationPermission()
    }

    override fun updateProgress(progress: BackgroundJobProgress?) {
        val title = if (progress == null) {
            "Sayonara"
        } else if (!progress.indeterminate && progress.total > 0) {
            "(${progress.completed}/${progress.total}) ${progress.title} — Sayonara"
        } else {
            "${progress.title} — Sayonara"
        }
        jsSetDocumentTitle(title)
    }

    override fun postAlert(alert: BackgroundJobAlert) {
        jsShowNotification(alert.title, alert.body, "sayonara-job-${alert.jobId}")
    }
}

@JsFun("(title) => { try { if (typeof document !== 'undefined') document.title = title; } catch (e) {} }")
private external fun jsSetDocumentTitle(title: String)

@JsFun(
    """
    () => {
      try {
        if (typeof globalThis.Notification !== 'undefined' && Notification.permission === 'default') {
          Notification.requestPermission().catch(() => {});
        }
      } catch (e) {}
    }
    """,
)
private external fun jsRequestNotificationPermission()

@JsFun(
    """
    (title, body, tag) => {
      try {
        if (typeof globalThis.Notification === 'undefined') return;
        if (Notification.permission !== 'granted') return;
        if (typeof document !== 'undefined' && !document.hidden) return;
        const n = new Notification(title, { body: body, tag: tag });
        n.onclick = () => { try { globalThis.focus(); } catch (e) {} };
      } catch (e) {}
    }
    """,
)
private external fun jsShowNotification(title: String, body: String, tag: String)
