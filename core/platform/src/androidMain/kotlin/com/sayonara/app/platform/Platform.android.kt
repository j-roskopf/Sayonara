package com.sayonara.app.platform

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.net.toUri
import io.ktor.client.engine.HttpClientEngine
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AndroidContextHolder {
    lateinit var application: Application
        private set

    val applicationOrNull: Application?
        get() = if (::application.isInitialized) application else null

    fun install(application: Application) {
        this.application = application
    }
}

/** Set by the Compose activity so the shared file picker can launch a document picker. */
object AndroidFilePickerHolder {
    var pick: (suspend () -> PickedFile?)? = null
}

actual fun platformHttpClientEngine(): HttpClientEngine =
    io.ktor.client.engine.okhttp.OkHttp.create {
        config {
            dispatcher(
                okhttp3.Dispatcher().apply {
                    maxRequests = 64
                    maxRequestsPerHost = 16
                },
            )
        }
    }

actual fun isWebPlatform(): Boolean = false

actual fun pageOrigin(): String = ""

actual fun currentTimeMs(): Long = System.currentTimeMillis()

actual class PlatformStorage actual constructor() {
    private val prefs = AndroidContextHolder.application
        .getSharedPreferences("sayonara-prefs", Context.MODE_PRIVATE)

    actual suspend fun readText(name: String): String? = prefs.getString(name, null)

    actual suspend fun writeText(name: String, value: String) {
        prefs.edit().putString(name, value).apply()
    }

    actual suspend fun delete(name: String) {
        prefs.edit().remove(name).apply()
    }

    actual fun appDataDirectory(): String? = AndroidContextHolder.application.filesDir.absolutePath
}

actual suspend fun readClipboardText(): String? {
    val manager = AndroidContextHolder.application
        .getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return null
    val clip = manager.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(AndroidContextHolder.application)
        ?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}

actual suspend fun pickFile(): PickedFile? =
    AndroidFilePickerHolder.pick?.invoke()

actual fun createSecureCredentialStore(): SecureCredentialStore = AndroidSecureCredentialStore()

private class AndroidSecureCredentialStore : SecureCredentialStore {
    override suspend fun readToken(): String? = withContext(Dispatchers.IO) {
        val file = credentialFile()
        val encoded = file.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
            ?: return@withContext null
        runCatching {
            val blob = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP)
            val ivSize = blob.firstOrNull()?.toInt()?.and(0xff) ?: return@runCatching null
            if (ivSize <= 0 || blob.size <= 1 + ivSize) return@runCatching null
            val iv = blob.copyOfRange(1, 1 + ivSize)
            val ciphertext = blob.copyOfRange(1 + ivSize, blob.size)
            val cipher = Cipher.getInstance(Transformation)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            cipher.doFinal(ciphertext).decodeToString()
        }.getOrElse {
            file.delete()
            null
        }
    }

    override suspend fun writeToken(token: String) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ciphertext = cipher.doFinal(token.encodeToByteArray())
        val iv = cipher.iv
        val blob = byteArrayOf(iv.size.toByte()) + iv + ciphertext
        credentialFile().apply {
            parentFile?.mkdirs()
            writeText(android.util.Base64.encodeToString(blob, android.util.Base64.NO_WRAP))
        }
        Unit
    }

    override suspend fun clearToken() = withContext(Dispatchers.IO) {
        credentialFile().delete()
        Unit
    }

    private fun credentialFile(): File =
        AndroidContextHolder.application.filesDir.resolve("credentials/api-token.bin")

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(KeyAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KeyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KeyAlias = "sayonara-api-token"
        const val Transformation = "AES/GCM/NoPadding"
    }
}

actual fun initialRoutePath(): String? = null

actual fun updateRoutePath(path: String) = Unit

// Reading the clipboard unprompted shows Android's clipboard preview on every launch,
// so Android only reads it when the user taps the paste action.
actual fun readsClipboardAutomatically(): Boolean = false

actual fun openExternalUrl(url: String) {
    val context = AndroidContextHolder.applicationOrNull ?: return
    val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

actual fun isDebugBuild(): Boolean =
    AndroidContextHolder.applicationOrNull?.applicationInfo?.flags
        ?.let { flags -> flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 }
        ?: false
