package com.sayonara.app.layout

import platform.Foundation.NSString
import platform.Foundation.precomposedStringWithCanonicalMapping

actual fun normalizeNfc(value: String): String =
    (value as NSString).precomposedStringWithCanonicalMapping
