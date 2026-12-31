package com.openfit3.database.backup

/**
 * Tiny strict JSON reader/writer for backup files. Supports null, booleans, strings,
 * integral or floating point numbers, arrays, and objects without external dependencies.
 */
internal object JsonCodec {
    fun write(value: Any?): String {
        val out = StringBuilder()
        writeValue(out, value)
        return out.toString()
    }

    private fun writeValue(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is Boolean -> out.append(if (value) "true" else "false")
            is Int, is Long -> out.append(value.toString())
            is Double -> writeDouble(out, value)
            is Float -> writeDouble(out, value.toDouble())
            is String -> writeString(out, value)
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((key, item) in value) {
                    if (key !is String) throw IllegalArgumentException("JSON object keys must be strings")
                    if (!first) out.append(',')
                    first = false
                    writeString(out, key)
                    out.append(':')
                    writeValue(out, item)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                var first = true
                for (item in value) {
                    if (!first) out.append(',')
                    first = false
                    writeValue(out, item)
                }
                out.append(']')
            }
            else -> throw IllegalArgumentException("Unsupported JSON value: ${value::class}")
        }
    }

    private fun writeDouble(out: StringBuilder, value: Double) {
        if (!value.isFinite()) throw BackupFormatException("Non-finite number cannot be stored in a backup")
        val text = value.toString()
        out.append(text)
        if (!text.contains('.') && !text.contains('e') && !text.contains('E')) {
            out.append(".0")
        }
    }

    private fun writeString(out: StringBuilder, value: String) {
        out.append('"')
        for (c in value) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> {
                    if (c.code < 0x20) {
                        out.append("\\u")
                        out.append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        out.append(c)
                    }
                }
            }
        }
        out.append('"')
    }

    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) parser.fail("Unexpected trailing content")
        return value
    }

    private class Parser(private val text: String) {
        private var index = 0

        fun atEnd(): Boolean = index >= text.length

        fun fail(message: String): Nothing {
            throw BackupFormatException("Invalid JSON at offset $index: $message")
        }

        fun skipWhitespace() {
            while (index < text.length && text[index] in " \t\r\n") index++
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (index >= text.length) fail("Unexpected end of input")
            return when (val c = text[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> if (c == '-' || c in '0'..'9') parseNumber() else fail("Unexpected character '$c'")
            }
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            if (!text.startsWith(literal, index)) fail("Expected $literal")
            index += literal.length
            return value
        }

        private fun parseObject(): Map<String, Any?> {
            index++ // {
            val result = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (index < text.length && text[index] == '}') {
                index++
                return result
            }
            while (true) {
                skipWhitespace()
                if (index >= text.length || text[index] != '"') fail("Expected object key")
                val key = parseString()
                if (result.containsKey(key)) fail("Duplicate object key \"$key\"")
                skipWhitespace()
                if (index >= text.length || text[index] != ':') fail("Expected ':'")
                index++
                result[key] = parseValue()
                skipWhitespace()
                if (index >= text.length) fail("Unterminated object")
                when (text[index]) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return result
                    }
                    else -> fail("Expected ',' or '}'")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            index++ // [
            val result = ArrayList<Any?>()
            skipWhitespace()
            if (index < text.length && text[index] == ']') {
                index++
                return result
            }
            while (true) {
                result += parseValue()
                skipWhitespace()
                if (index >= text.length) fail("Unterminated array")
                when (text[index]) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return result
                    }
                    else -> fail("Expected ',' or ']'")
                }
            }
        }

        private fun parseString(): String {
            if (index >= text.length || text[index] != '"') fail("Expected string")
            index++
            val out = StringBuilder()
            while (index < text.length) {
                val c = text[index++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (index >= text.length) fail("Unterminated escape")
                        when (val escape = text[index++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) fail("Truncated unicode escape")
                                val hex = text.substring(index, index + 4)
                                val code = hex.toIntOrNull(16) ?: fail("Invalid unicode escape")
                                out.append(code.toChar())
                                index += 4
                            }
                            else -> fail("Unsupported escape \\$escape")
                        }
                    }
                    else -> {
                        if (c.code < 0x20) fail("Unescaped control character")
                        out.append(c)
                    }
                }
            }
            fail("Unterminated string")
        }

        private fun parseNumber(): Any {
            val start = index
            if (text[index] == '-') index++
            if (index >= text.length) fail("Invalid number")
            if (text[index] == '0') {
                index++
            } else if (text[index] in '1'..'9') {
                while (index < text.length && text[index] in '0'..'9') index++
            } else {
                fail("Invalid number")
            }
            var isReal = false
            if (index < text.length && text[index] == '.') {
                isReal = true
                index++
                if (index >= text.length || text[index] !in '0'..'9') fail("Invalid fractional number")
                while (index < text.length && text[index] in '0'..'9') index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                isReal = true
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                if (index >= text.length || text[index] !in '0'..'9') fail("Invalid exponent")
                while (index < text.length && text[index] in '0'..'9') index++
            }
            val token = text.substring(start, index)
            return if (isReal) {
                token.toDoubleOrNull()?.takeIf { it.isFinite() } ?: fail("Number out of range")
            } else {
                token.toLongOrNull() ?: fail("Integer out of range")
            }
        }
    }
}
