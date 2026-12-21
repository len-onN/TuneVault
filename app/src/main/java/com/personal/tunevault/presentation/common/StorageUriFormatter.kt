package com.personal.tunevault.presentation.common

/**
 * Pure Kotlin helper formatting Android SAF `content://` tree URIs into human-readable paths.
 * Avoids `android.net.Uri` so presentation formatting stays testable on the JVM.
 */
object StorageUriFormatter {

    fun formatReadablePath(treeUri: String?): String {
        if (treeUri.isNullOrBlank()) return "Nenhuma pasta selecionada"

        val decoded = decodePercentEncoding(treeUri)
        val treeMarker = "/tree/"
        val docId = decoded.substringAfter(treeMarker, missingDelimiterValue = decoded)
            .substringBefore("/document/")

        return when {
            docId.startsWith("primary:", ignoreCase = true) -> {
                val relative = docId.substringAfter(":").trim('/')
                if (relative.isEmpty()) "Armazenamento interno" else "Armazenamento interno/$relative"
            }
            docId.contains(':') -> {
                val volume = docId.substringBefore(':').trim()
                val relative = docId.substringAfter(':').trim('/')
                val label = when {
                    volume.equals("home", ignoreCase = true) -> "Documentos"
                    volume.equals("downloads", ignoreCase = true) -> "Downloads"
                    else -> "Volume $volume"
                }
                if (relative.isEmpty()) label else "$label/$relative"
            }
            else -> docId.ifBlank { treeUri }
        }
    }

    private fun decodePercentEncoding(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%' && i + 2 < input.length) {
                val hex = input.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    val bytes = mutableListOf(hex.toByte())
                    var j = i + 3
                    while (j + 2 < input.length && input[j] == '%') {
                        val nextHex = input.substring(j + 1, j + 3).toIntOrNull(16) ?: break
                        bytes.add(nextHex.toByte())
                        j += 3
                    }
                    out.append(String(bytes.toByteArray(), Charsets.UTF_8))
                    i = j
                    continue
                }
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }
}
