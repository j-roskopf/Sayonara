package com.sayonara.app.platform

/**
 * Process-wide Android bridge installed by `SayonaraApplication` / `MainActivity` so
 * `:core:platform` does not depend on `:composeApp` (where `MainActivity`, resources,
 * and `SayonaraJobService` live).
 */
object AndroidBackgroundJobHost {
    @Volatile
    var delegate: BackgroundJobPlatform? = null

    @Volatile
    var requestNotificationPermission: (() -> Unit)? = null
}

actual fun createBackgroundJobPlatform(): BackgroundJobPlatform = AndroidDelegatingBackgroundJobPlatform

private object AndroidDelegatingBackgroundJobPlatform : BackgroundJobPlatform {
    override fun prepareForBackgroundWork() {
        AndroidBackgroundJobHost.requestNotificationPermission?.invoke()
        AndroidBackgroundJobHost.delegate?.prepareForBackgroundWork()
    }

    override fun updateProgress(progress: BackgroundJobProgress?) {
        AndroidBackgroundJobHost.delegate?.updateProgress(progress)
    }

    override fun postAlert(alert: BackgroundJobAlert) {
        AndroidBackgroundJobHost.delegate?.postAlert(alert)
    }

    override fun beginShortBackgroundWork(name: String): () -> Unit =
        AndroidBackgroundJobHost.delegate?.beginShortBackgroundWork(name) ?: {}
}
