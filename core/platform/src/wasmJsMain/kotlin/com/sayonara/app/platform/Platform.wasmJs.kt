@file:OptIn(ExperimentalWasmJsInterop::class)

package com.sayonara.app.platform

import io.ktor.client.engine.HttpClientEngine
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.coroutines.suspendCoroutine

actual fun platformHttpClientEngine(): HttpClientEngine =
    io.ktor.client.engine.js.Js.create()

actual fun isWebPlatform(): Boolean = true

actual fun currentTimeMs(): Long = jsNowMillis()

actual class PlatformStorage actual constructor() {
    actual suspend fun readText(name: String): String? =
        localStorageGet("sayonara.$name").takeIf { it.isNotEmpty() }

    actual suspend fun writeText(name: String, value: String) {
        localStorageSet("sayonara.$name", value)
    }

    actual suspend fun delete(name: String) {
        localStorageRemove("sayonara.$name")
    }

    actual fun appDataDirectory(): String? = null
}

actual suspend fun readClipboardText(): String? = suspendCoroutine { continuation ->
    readClipboardJs { value -> continuation.resume(value.trim().takeIf { it.isNotEmpty() }) }
}

actual suspend fun pickFile(): PickedFile? = suspendCoroutine { continuation ->
    pickFileJs { name, text ->
        continuation.resume(
            if (name.isEmpty()) null else PickedFile(name, text.encodeToByteArray()),
        )
    }
}

actual fun createSecureCredentialStore(): SecureCredentialStore = WebSecureCredentialStore()

private class WebSecureCredentialStore : SecureCredentialStore {
    override suspend fun readToken(): String? =
        localStorageGet("sayonara.api-token").takeIf { it.isNotEmpty() }

    override suspend fun writeToken(token: String) {
        localStorageSet("sayonara.api-token", token)
    }

    override suspend fun clearToken() {
        localStorageRemove("sayonara.api-token")
    }
}

@JsFun("(key) => { try { return globalThis.localStorage.getItem(key) || ''; } catch (e) { return ''; } }")
private external fun localStorageGet(key: String): String

@JsFun("(key, value) => { try { globalThis.localStorage.setItem(key, value); } catch (e) {} }")
private external fun localStorageSet(key: String, value: String)

@JsFun("(key) => { try { globalThis.localStorage.removeItem(key); } catch (e) {} }")
private external fun localStorageRemove(key: String)

@JsFun("""(callback) => {
  if (!globalThis.navigator || !navigator.clipboard || !navigator.clipboard.readText) { callback(''); return; }
  navigator.clipboard.readText().then((text) => callback(text || '')).catch(() => callback(''));
}""")
private external fun readClipboardJs(callback: (String) -> Unit)

@JsFun("""(callback) => {
  const input = document.createElement('input');
  input.type = 'file';
  input.accept = '.csv,text/csv';
  input.onchange = () => {
    const file = input.files && input.files[0];
    if (!file) { callback('', ''); return; }
    const reader = new FileReader();
    reader.onload = () => callback(file.name, String(reader.result || ''));
    reader.onerror = () => callback('', '');
    reader.readAsText(file);
  };
  input.click();
}""")
private external fun pickFileJs(callback: (String, String) -> Unit)

actual fun pageOrigin(): String = jsPageOrigin()

actual fun initialRoutePath(): String? = jsInitialPath().takeIf { it.isNotBlank() }

actual fun updateRoutePath(path: String) {
    jsReplacePath(path)
}

@JsFun("() => globalThis.location.origin")
private external fun jsPageOrigin(): String

@JsFun("() => Date.now()")
private external fun jsNowMillis(): Long

@JsFun("() => globalThis.location.pathname + globalThis.location.search")
private external fun jsInitialPath(): String

@JsFun("(path) => { try { globalThis.history.replaceState(null, '', path); } catch (e) {} }")
private external fun jsReplacePath(path: String)

actual fun readsClipboardAutomatically(): Boolean = true

actual fun openExternalUrl(url: String) {
    jsOpenExternalUrl(url)
}

actual fun isDebugBuild(): Boolean = jsIsDebugBuild()

@JsFun("(url) => { try { globalThis.open(url, '_blank', 'noopener,noreferrer'); } catch (e) {} }")
private external fun jsOpenExternalUrl(url: String)

@JsFun(
    """
    () => {
      if (typeof globalThis.SAYONARA_DEBUG === 'boolean') return globalThis.SAYONARA_DEBUG;
      if (typeof location !== 'undefined') {
        const host = location.hostname;
        if (host === 'localhost' || host === '127.0.0.1') return true;
      }
      return false;
    }
    """,
)
private external fun jsIsDebugBuild(): Boolean
