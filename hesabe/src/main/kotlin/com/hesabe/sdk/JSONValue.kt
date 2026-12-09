package com.hesabe.sdk

/**
 * Any JSON value. A transaction keeps Hesabe's whole record in this form, so it can be
 * shown and stored exactly as Hesabe sent it, including fields the SDK has no name for.
 *
 * The SDK reads JSON itself. Android's `org.json` is not there in a unit test and writes
 * `/` as `\/`, and a JSON library would be the SDK's only dependency of its kind.
 */
internal sealed interface JSONValue {
    data object Null : JSONValue

    data class Bool(val value: Boolean) : JSONValue

    /** A number as Hesabe wrote it, digit for digit: `1`, `0.25`, `100001`. */
    data class Number(val text: String) : JSONValue

    data class Text(val value: String) : JSONValue

    data class Array(val items: List<JSONValue>) : JSONValue

    /** The fields in the order Hesabe sent them. */
    data class Object(val fields: Map<String, JSONValue>) : JSONValue {
        operator fun get(key: String): JSONValue? = fields[key]
    }

    // MARK: - Reading a value

    /**
     * The text of a string, or a number as Hesabe wrote it. Hesabe sends ids as strings in
     * some answers and as numbers in others, and an amount sent as a number keeps its
     * decimals: `0.000` stays `0.000`.
     */
    val textOrNull: String?
        get() = when (this) {
            is Text -> value
            is Number -> text
            else -> null
        }

    /** A whole number, written as a number or as a string of digits. */
    val intOrNull: Int? get() = textOrNull?.trim()?.toIntOrNull()

    val boolOrNull: Boolean? get() = (this as? Bool)?.value

    val objectOrNull: Object? get() = this as? Object

    val arrayOrNull: List<JSONValue>? get() = (this as? Array)?.items

    // MARK: - Writing

    /** The value as indented JSON with its keys sorted, for a developer to read. */
    val prettyPrinted: String get() = buildString { write(this@JSONValue, indent = 0, pretty = true) }

    /** The value as JSON on one line, in the order Hesabe sent it. */
    val compact: String get() = buildString { write(this@JSONValue, indent = 0, pretty = false) }

    companion object {
        /**
         * Reads one JSON document.
         *
         * @throws IllegalArgumentException when [text] is not JSON.
         */
        fun parse(text: String): JSONValue = Parser(text).document()

        /** Reads one JSON document, or `null` when [text] is not JSON. */
        fun parseOrNull(text: String): JSONValue? =
            try {
                parse(text)
            } catch (_: IllegalArgumentException) {
                null
            }

        private fun StringBuilder.write(value: JSONValue, indent: Int, pretty: Boolean) {
            when (value) {
                Null -> append("null")
                is Bool -> append(value.value)
                is Number -> append(value.text)
                is Text -> quote(value.value)
                is Array -> {
                    if (value.items.isEmpty()) {
                        append("[]")
                        return
                    }
                    append('[')
                    value.items.forEachIndexed { index, item ->
                        if (index > 0) append(',')
                        if (pretty) newLine(indent + 1)
                        write(item, indent + 1, pretty)
                    }
                    if (pretty) newLine(indent)
                    append(']')
                }
                is Object -> {
                    if (value.fields.isEmpty()) {
                        append("{}")
                        return
                    }
                    val keys = if (pretty) value.fields.keys.sorted() else value.fields.keys
                    append('{')
                    keys.forEachIndexed { index, key ->
                        if (index > 0) append(',')
                        if (pretty) newLine(indent + 1)
                        quote(key)
                        append(if (pretty) ": " else ":")
                        write(value.fields.getValue(key), indent + 1, pretty)
                    }
                    if (pretty) newLine(indent)
                    append('}')
                }
            }
        }

        private fun StringBuilder.newLine(indent: Int) {
            append('\n')
            repeat(indent) { append("  ") }
        }

        /** A JSON string. A `/` is written as it is, so a URL stays readable. */
        private fun StringBuilder.quote(text: String) {
            append('"')
            for (character in text) {
                when (character) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    else ->
                        if (character < ' ') {
                            append("\\u").append(character.code.toString(16).padStart(4, '0'))
                        } else {
                            append(character)
                        }
                }
            }
            append('"')
        }
    }

    /** A recursive-descent reader for the JSON grammar of RFC 8259. */
    private class Parser(private val text: String) {
        private var position = 0

        fun document(): JSONValue {
            val value = value(depth = 0)
            skipWhitespace()
            if (position != text.length) fail("unexpected text after the value")
            return value
        }

        private fun value(depth: Int): JSONValue {
            // Hesabe's answers nest four levels deep. The limit keeps a hostile answer
            // from exhausting the stack.
            if (depth > MAX_DEPTH) fail("nested too deeply")
            skipWhitespace()
            if (position >= text.length) fail("unexpected end")
            return when (val character = text[position]) {
                '{' -> objectValue(depth)
                '[' -> arrayValue(depth)
                '"' -> Text(string())
                't' -> literal("true", Bool(true))
                'f' -> literal("false", Bool(false))
                'n' -> literal("null", Null)
                else -> if (character == '-' || character in '0'..'9') number() else fail("unexpected '$character'")
            }
        }

        private fun objectValue(depth: Int): JSONValue {
            position++
            val fields = LinkedHashMap<String, JSONValue>()
            skipWhitespace()
            if (peek() == '}') {
                position++
                return Object(fields)
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') fail("expected a key")
                val key = string()
                skipWhitespace()
                if (peek() != ':') fail("expected ':'")
                position++
                fields[key] = value(depth + 1)
                skipWhitespace()
                when (peek()) {
                    ',' -> position++
                    '}' -> {
                        position++
                        return Object(fields)
                    }
                    else -> fail("expected ',' or '}'")
                }
            }
        }

        private fun arrayValue(depth: Int): JSONValue {
            position++
            val items = ArrayList<JSONValue>()
            skipWhitespace()
            if (peek() == ']') {
                position++
                return Array(items)
            }
            while (true) {
                items += value(depth + 1)
                skipWhitespace()
                when (peek()) {
                    ',' -> position++
                    ']' -> {
                        position++
                        return Array(items)
                    }
                    else -> fail("expected ',' or ']'")
                }
            }
        }

        private fun string(): String {
            position++
            val result = StringBuilder()
            while (true) {
                if (position >= text.length) fail("unterminated string")
                when (val character = text[position++]) {
                    '"' -> return result.toString()
                    '\\' -> result.append(escape())
                    else -> {
                        if (character < ' ') fail("control character in a string")
                        result.append(character)
                    }
                }
            }
        }

        private fun escape(): Char {
            if (position >= text.length) fail("unterminated escape")
            return when (val character = text[position++]) {
                '"', '\\', '/' -> character
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> {
                    if (position + 4 > text.length) fail("unterminated escape")
                    // Exactly four hex digits. `toInt(16)` by itself would take a sign.
                    val digits = text.substring(position, position + 4)
                    if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) fail("bad escape")
                    position += 4
                    digits.toInt(16).toChar()
                }
                else -> fail("bad escape")
            }
        }

        private fun number(): JSONValue {
            val start = position
            if (peek() == '-') position++
            if (peek() == '0') {
                position++
            } else {
                digits()
            }
            if (peek() == '.') {
                position++
                digits()
            }
            if (peek() == 'e' || peek() == 'E') {
                position++
                if (peek() == '+' || peek() == '-') position++
                digits()
            }
            return Number(text.substring(start, position))
        }

        private fun digits() {
            val start = position
            while (peek() in '0'..'9') position++
            if (position == start) fail("expected a digit")
        }

        private fun literal(word: String, value: JSONValue): JSONValue {
            if (!text.startsWith(word, position)) fail("unexpected text")
            position += word.length
            return value
        }

        private fun skipWhitespace() {
            while (position < text.length && text[position] in " \t\n\r") position++
        }

        private fun peek(): Char? = text.getOrNull(position)

        private fun fail(reason: String): Nothing =
            throw IllegalArgumentException("not JSON at character $position: $reason")

        private companion object {
            const val MAX_DEPTH = 64
        }
    }
}
