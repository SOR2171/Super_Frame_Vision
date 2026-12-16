package io.github.sor2171.superframevision

import io.github.sor2171.superframevision.core.entity.Models
import io.github.sor2171.superframevision.core.entity.VideoFormat

/**
 * Resolves test parameters from JVM system properties (`-Dsfv.*` / Gradle `-Psfv.*`)
 * or environment variables (`SFV_*`), falling back to built-in defaults.
 */
internal object TestParams {

    fun stringOrNull(propKey: String, envKey: String): String? {
        val prop = System.getProperty(propKey)?.trim()
        if (!prop.isNullOrEmpty()) return prop
        val env = System.getenv(envKey)?.trim()
        if (!env.isNullOrEmpty()) return env
        return null
    }

    fun string(propKey: String, envKey: String, default: String): String {
        return stringOrNull(propKey, envKey) ?: default
    }

    fun int(propKey: String, envKey: String, default: Int): Int {
        val raw = stringOrNull(propKey, envKey) ?: return default
        return raw.toIntOrNull()
            ?: throw IllegalArgumentException("Invalid integer for $propKey / $envKey: '$raw'")
    }

    fun float(propKey: String, envKey: String, default: Float): Float {
        val raw = stringOrNull(propKey, envKey) ?: return default
        return raw.toFloatOrNull()
            ?: throw IllegalArgumentException("Invalid float for $propKey / $envKey: '$raw'")
    }

    fun double(propKey: String, envKey: String, default: Double): Double {
        val raw = stringOrNull(propKey, envKey) ?: return default
        return raw.toDoubleOrNull()
            ?: throw IllegalArgumentException("Invalid double for $propKey / $envKey: '$raw'")
    }

    fun model(propKey: String, envKey: String, default: Models): Models {
        val raw = stringOrNull(propKey, envKey) ?: return default
        return Models.entries.firstOrNull {
            it.name.equals(raw, ignoreCase = true) || it.label.equals(raw, ignoreCase = true)
        } ?: throw IllegalArgumentException(
            "Unknown model '$raw' for $propKey / $envKey. Available: ${
                Models.entries.joinToString { "${it.name}(${it.label})" }
            }"
        )
    }

    fun videoFormat(propKey: String, envKey: String, default: VideoFormat): VideoFormat {
        val raw = stringOrNull(propKey, envKey) ?: return default
        return VideoFormat.entries.firstOrNull {
            it.name.equals(raw, ignoreCase = true) || it.extension.equals(raw, ignoreCase = true)
        } ?: throw IllegalArgumentException(
            "Unknown video format '$raw' for $propKey / $envKey. Available: ${
                VideoFormat.entries.joinToString { "${it.name}(${it.extension})" }
            }"
        )
    }

    fun splitArgs(raw: String): Array<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var hasToken = false

        for (ch in raw) {
            when {
                quote != null -> {
                    if (ch == quote) {
                        quote = null
                    } else {
                        current.append(ch)
                    }
                }
                ch == '"' || ch == '\'' -> {
                    quote = ch
                    hasToken = true
                }
                ch.isWhitespace() -> {
                    if (hasToken || current.isNotEmpty()) {
                        result.add(current.toString())
                        current.clear()
                        hasToken = false
                    }
                }
                else -> {
                    current.append(ch)
                    hasToken = true
                }
            }
        }
        if (hasToken || current.isNotEmpty()) {
            result.add(current.toString())
        }
        return result.toTypedArray()
    }
}
