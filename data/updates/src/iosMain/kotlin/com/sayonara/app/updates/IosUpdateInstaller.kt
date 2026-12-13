package com.sayonara.app.updates

import com.sayonara.app.platform.openExternalUrl

actual fun createPlatformUpdateInstaller(): PlatformUpdateInstaller = IosUpdateInstaller()

private class IosUpdateInstaller : PlatformUpdateInstaller {
    override val platform: UpdatePlatform = UpdatePlatform.Ios

    override suspend fun install(
        update: AvailableUpdate,
        onProgress: (UpdateInstallProgress) -> Unit,
        confirmInstall: suspend (AvailableUpdate) -> Boolean,
    ): UpdateInstallResult {
        openExternalUrl(update.releasePageUrl)
        return UpdateInstallResult.OpenedReleasePage(
            "Sayonara opened the latest release page. iOS needs a supported distribution channel to install updates.",
        )
    }
}
