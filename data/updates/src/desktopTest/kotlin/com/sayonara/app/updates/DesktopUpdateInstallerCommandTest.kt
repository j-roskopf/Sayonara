package com.sayonara.app.updates

import kotlin.test.Test
import kotlin.test.assertTrue

class DesktopUpdateInstallerCommandTest {
    @Test
    fun windowsHelperRunsMsiAndRelaunchesWhenPossible() {
        val script = windowsInstallerHelperScript(
            msiPath = "C:\\Users\\Ada\\Downloads\\Sayonara-2026.12.13.1848-windows-x64.msi",
            relaunchCommand = "C:\\Program Files\\Sayonara\\Sayonara.exe",
        )

        assertTrue(script.contains("msiexec /i \"C:\\Users\\Ada\\Downloads\\Sayonara-2026.12.13.1848-windows-x64.msi\" /passive /norestart"))
        assertTrue(script.contains("start \"\" \"C:\\Program Files\\Sayonara\\Sayonara.exe\""))
    }

    @Test
    fun macHelperOpensPkgInstallerAndRelaunchesAfterItCloses() {
        val script = macPkgInstallerHelperScript("/Users/ada/Downloads/Sayonara-2026.12.13.1848.pkg")

        assertTrue(script.contains("open -W '/Users/ada/Downloads/Sayonara-2026.12.13.1848.pkg'"))
        assertTrue(script.contains("open -b com.sayonara.app || open -a Sayonara"))
    }

    @Test
    fun linuxFlatpakHelperEscapesToHostWhenRunningInsideFlatpak() {
        val script = linuxInstallerHelperScript(
            filePath = "/home/ada/Downloads/Sayonara-2026.12.13.1848.flatpak",
            flatpak = true,
            insideFlatpak = true,
            relaunchCommand = "flatpak run com.sayonara.app",
        )

        assertTrue(script.contains("flatpak-spawn --host sh -c"))
        assertTrue(script.contains("flatpak install --user -y"))
        assertTrue(script.contains("/home/ada/Downloads/Sayonara-2026.12.13.1848.flatpak"))
        assertTrue(script.contains("flatpak install -y"))
        assertTrue(script.contains("flatpak run com.sayonara.app"))
        assertTrue(script.contains(">/dev/null 2>&1 &"))
    }

    @Test
    fun linuxDebHelperUsesPkexecDpkgWithRepairFallback() {
        val script = linuxInstallerHelperScript(
            filePath = "/tmp/Sayonara-2026.12.13.1848-linux-amd64.deb",
            flatpak = false,
            insideFlatpak = false,
            relaunchCommand = null,
        )

        assertTrue(script.contains("pkexec sh -c"))
        assertTrue(script.contains("dpkg -i"))
        assertTrue(script.contains("apt-get install -f -y"))
        assertTrue(script.contains("sayonara"))
        assertTrue(script.contains(">/dev/null 2>&1 &"))
    }
}
