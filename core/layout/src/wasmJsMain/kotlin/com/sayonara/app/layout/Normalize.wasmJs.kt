@file:OptIn(ExperimentalWasmJsInterop::class)

package com.sayonara.app.layout

@JsFun("(value) => value.normalize('NFC')")
private external fun jsNormalizeNfc(value: String): String

actual fun normalizeNfc(value: String): String = jsNormalizeNfc(value)
