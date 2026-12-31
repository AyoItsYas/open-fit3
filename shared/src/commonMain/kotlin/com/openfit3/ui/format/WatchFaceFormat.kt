package com.openfit3.ui.format

/** Formats catalogue/store watch-face names as title case, preserving readable word breaks. */
fun formatWatchFaceTitle(raw: String?): String? {
    val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return cleaned
        .replace(Regex("[\\s_-]+"), " ")
        .trim()
        .split(' ')
        .filter { it.isNotEmpty() }
        .joinToString(" ") { word ->
            word.lowercase().replaceFirstChar { it.titlecase() }
        }
        .takeIf { it.isNotEmpty() }
}
