package com.sayonara.app.platform

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual fun platformHttpClientEngine(): HttpClientEngine = CIO.create()

actual fun isWebPlatform(): Boolean = false

actual fun pageOrigin(): String = ""

actual fun currentTimeMs(): Long = System.currentTimeMillis()

actual class PlatformStorage actual constructor() {
    private val root: File = platformRoot()

    actual suspend fun readText(name: String): String? = withContext(Dispatchers.IO) {
        file(name).takeIf { it.isFile }?.readText()
    }

    actual suspend fun writeText(name: String, value: String) = withContext(Dispatchers.IO) {
        file(name).apply { parentFile?.mkdirs() }.writeText(value)
    }

    actual suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        file(name).delete()
        Unit
    }

    actual fun appDataDirectory(): String? = root.absolutePath

    private fun file(name: String): File = File(root, name)

    private fun platformRoot(): File {
        val os = System.getProperty("os.name").lowercase(Locale.US)
        val override = System.getProperty("sayonara.storage.root")
        if (!override.isNullOrBlank()) return File(override)
        return when {
            "mac" in os -> File(System.getProperty("user.home"), "Library/Application Support/Sayonara")
            "win" in os -> File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "Sayonara")
            else -> File(System.getenv("XDG_CONFIG_HOME") ?: File(System.getProperty("user.home"), ".config").path, "sayonara")
        }
    }
}

actual suspend fun readClipboardText(): String? = withContext(Dispatchers.IO) {
    runCatching {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        clipboard.getData(DataFlavor.stringFlavor) as? String
    }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}

actual suspend fun pickFile(): PickedFile? = withContext(Dispatchers.IO) {
    runCatching {
        val dialog = FileDialog(null as Frame?, "Choose a CSV", FileDialog.LOAD).apply {
            setFilenameFilter { _, name -> name.endsWith(".csv", ignoreCase = true) }
            isVisible = true
        }
        val file = dialog.files?.firstOrNull() ?: return@runCatching null
        PickedFile(file.name, file.readBytes())
    }.getOrNull()
}

actual fun createSecureCredentialStore(): SecureCredentialStore = DesktopSecureCredentialStore()

private class DesktopSecureCredentialStore : SecureCredentialStore {
    private val os = System.getProperty("os.name").lowercase(Locale.US)

    override suspend fun readToken(): String? = when {
        "mac" in os && File("/usr/bin/security").canExecute() -> readMac()
        commandExists("secret-tool") -> readSecretTool()
        else -> error("No OS keychain was found. Install libsecret's secret-tool.")
    }

    override suspend fun writeToken(token: String) {
        when {
            "mac" in os && File("/usr/bin/security").canExecute() -> writeMac(token)
            commandExists("secret-tool") -> writeSecretTool(token)
            else -> error("No OS keychain was found. Install libsecret's secret-tool.")
        }
    }

    override suspend fun clearToken() {
        when {
            "mac" in os && File("/usr/bin/security").canExecute() -> runProcess(
                "/usr/bin/security", "delete-generic-password", "-s", Service, "-a", Account,
            )
            commandExists("secret-tool") -> runProcess("secret-tool", "clear", "application", "Sayonara", "account", Account)
            else -> Unit
        }
        Unit
    }

    private suspend fun readMac(): String? = withContext(Dispatchers.IO) {
        val result = runProcess("/usr/bin/security", "find-generic-password", "-s", Service, "-a", Account, "-w")
        result.takeIf { it.exitCode == 0 }?.stdout?.trim()?.takeIf { it.isNotEmpty() }
    }

    private suspend fun writeMac(token: String) = withContext(Dispatchers.IO) {
        val result = runProcess(
            "/usr/bin/security", "add-generic-password", "-U", "-s", Service, "-a", Account, "-w", token,
        )
        if (result.exitCode != 0) error(result.stderr.ifBlank { "Could not store the token in Keychain." })
    }

    private suspend fun readSecretTool(): String? = withContext(Dispatchers.IO) {
        val result = runProcess("secret-tool", "lookup", "application", "Sayonara", "account", Account)
        result.takeIf { it.exitCode == 0 }?.stdout?.trim()?.takeIf { it.isNotEmpty() }
    }

    private suspend fun writeSecretTool(token: String) = withContext(Dispatchers.IO) {
        val result = runProcessWithInput(token, "secret-tool", "store", "--label", "Sayonara API token", "application", "Sayonara", "account", Account)
        if (result.exitCode != 0) error(result.stderr.ifBlank { "Could not store the token in the secret service." })
    }

    private data class ProcessResult(val exitCode: Int, val stdout: String, val stderr: String)

    private fun runProcess(vararg command: String): ProcessResult {
        val process = ProcessBuilder(*command).redirectErrorStream(false).start()
        val stdout = process.inputStream.bufferedReader().readText()
        val stderr = process.errorStream.bufferedReader().readText()
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return ProcessResult(-1, stdout, "Timed out")
        }
        return ProcessResult(process.exitValue(), stdout, stderr)
    }

    private fun runProcessWithInput(input: String, vararg command: String): ProcessResult {
        val process = ProcessBuilder(*command).redirectErrorStream(false).start()
        process.outputStream.use { it.write(input.toByteArray()) }
        val stdout = process.inputStream.bufferedReader().readText()
        val stderr = process.errorStream.bufferedReader().readText()
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return ProcessResult(-1, stdout, "Timed out")
        }
        return ProcessResult(process.exitValue(), stdout, stderr)
    }

    private fun commandExists(command: String): Boolean =
        System.getenv("PATH").orEmpty().split(File.pathSeparator)
            .any { File(it, command).canExecute() }

    private companion object {
        const val Service = "com.sayonara.app"
        const val Account = "api-token"
    }
}

actual fun initialRoutePath(): String? = null

actual fun updateRoutePath(path: String) = Unit

actual fun readsClipboardAutomatically(): Boolean = true

actual fun openExternalUrl(url: String) {
    val desktop = runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null }.getOrNull()
    if (desktop != null && desktop.isSupported(Desktop.Action.BROWSE)) {
        val opened = runCatching { desktop.browse(URI(url)) }.isSuccess
        if (opened) return
    }
    val os = System.getProperty("os.name").orEmpty().lowercase(Locale.US)
    val command = when {
        "mac" in os -> arrayOf("open", url)
        "win" in os -> arrayOf("rundll32", "url.dll,FileProtocolHandler", url)
        else -> arrayOf("xdg-open", url)
    }
    runCatching { ProcessBuilder(*command).start() }
}

actual fun isDebugBuild(): Boolean =
    System.getProperty("sayonara.debug")?.toBooleanStrictOrNull() ?: false
