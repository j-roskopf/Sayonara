@file:OptIn(kotlinx.cinterop.BetaInteropApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package com.sayonara.app.platform

import io.ktor.client.engine.HttpClientEngine
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSDictionary
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.create
import platform.UIKit.UIApplication
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.UIKit.UIPasteboard
import platform.posix.time

actual fun platformHttpClientEngine(): HttpClientEngine =
    io.ktor.client.engine.darwin.Darwin.create()

actual fun isWebPlatform(): Boolean = false

actual fun pageOrigin(): String = ""

actual fun currentTimeMs(): Long = (platform.posix.time(null) * 1000L)

actual class PlatformStorage actual constructor() {
    private val defaults = NSUserDefaults.standardUserDefaults

    actual suspend fun readText(name: String): String? = defaults.stringForKey(name)

    actual suspend fun writeText(name: String, value: String) {
        defaults.setObject(value, forKey = name)
    }

    actual suspend fun delete(name: String) {
        defaults.removeObjectForKey(name)
    }

    actual fun appDataDirectory(): String? = null
}

actual suspend fun readClipboardText(): String? =
    UIPasteboard.generalPasteboard.string?.trim()?.takeIf { it.isNotEmpty() }

actual suspend fun pickFile(): PickedFile? = null

actual fun createSecureCredentialStore(): SecureCredentialStore = IosSecureCredentialStore()

private class IosSecureCredentialStore : SecureCredentialStore {
    override suspend fun readToken(): String? = memScoped {
        val query = query() + mapOf(
            kSecReturnData to kCFBooleanTrue,
            kSecMatchLimit to kSecMatchLimitOne,
        )
        val result = alloc<CFTypeRefVar>()
        val status = query.withCfDictionary { SecItemCopyMatching(it, result.ptr) }
        if (status == errSecItemNotFound || status != errSecSuccess) return@memScoped null
        val dataRef = result.value ?: return@memScoped null
        val value = (dataRef as CFDataRef).toByteArray().decodeToString()
        CFRelease(dataRef)
        value
    }

    override suspend fun writeToken(token: String) {
        clearToken()
        val attributes = query() + mapOf(
            kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            kSecValueData to token.encodeToByteArray().toNSData(),
        )
        val status = attributes.withCfDictionary { SecItemAdd(it, null) }
        if (status != errSecSuccess) error("Unable to store the API token in Keychain.")
    }

    override suspend fun clearToken() {
        query().withCfDictionary { SecItemDelete(it) }
    }

    private fun query(): Map<Any?, Any?> = mapOf(
        kSecClass to kSecClassGenericPassword,
        kSecAttrService to "com.sayonara.app",
        kSecAttrAccount to "api-token",
    )
}

@Suppress("UNCHECKED_CAST")
private inline fun <T> Map<Any?, Any?>.withCfDictionary(block: (CFDictionaryRef) -> T): T {
    val dictionary = NSDictionary.create(dictionary = this)
    val retained = CFBridgingRetain(dictionary) as CFDictionaryRef
    return try {
        block(retained)
    } finally {
        CFRelease(retained)
    }
}

private fun ByteArray.toNSData(): NSData {
    if (isEmpty()) return NSData.create(bytes = null, length = 0u)
    return usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
    }
}

private fun CFDataRef.toByteArray(): ByteArray {
    val length = CFDataGetLength(this).toInt()
    if (length <= 0) return ByteArray(0)
    val bytes = CFDataGetBytePtr(this) ?: return ByteArray(0)
    return ByteArray(length) { index -> bytes[index].toByte() }
}

actual fun initialRoutePath(): String? = null

actual fun updateRoutePath(path: String) = Unit

actual fun readsClipboardAutomatically(): Boolean = false

actual fun openExternalUrl(url: String) {
    val nsUrl = NSURL.URLWithString(url) ?: return
    UIApplication.sharedApplication.openURL(
        url = nsUrl,
        options = emptyMap<Any?, Any>(),
        completionHandler = null,
    )
}

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
actual fun isDebugBuild(): Boolean = kotlin.native.Platform.isDebugBinary
