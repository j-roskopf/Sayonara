package com.sayonara.app.layout

import java.text.Normalizer

actual fun normalizeNfc(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFC)
