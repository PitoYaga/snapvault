package com.ironcoreapps.snapvault.core

/**
 * Minimal JSON writer/parser in plain Kotlin.
 *
 * Why not `org.json`: the Android stub of `org.json` is not usable in JVM unit tests, and no
 * extra test dependency is allowed. Maps keep insertion order, so output is deterministic —
 * a retried upload produces a byte-identical `capture.json`.
 *
 * Values: `null`, `String`, `Boolean`, `Int`/`Long`/`Double`, `Map<String, *>`, `Iterable<*>`.
 * The parser returns `Map<String, Any?>`, `List<Any?>`, `String`, `Long`, `Double`, `Boolean`, `null`.
 */
object Json {

    /** Serializes [value]; [indent] > 0 pretty-prints with that many spaces per level. */
    fun stringify(value: Any?, indent: Int = 0): String =
        StringBuilder().also { write(it, value, indent, 0) }.toString()

    /** JSON string literal, including the surrounding quotes. */
    fun quote(text: String): String = StringBuilder().also { quote(it, text) }.toString()

    fun parse(text: String): Any? {
        val parser = Parser(text)
        parser.skipSpace()
        val value = parser.value()
        parser.skipSpace()
        require(parser.atEnd()) { "trailing data at ${parser.position}" }
        return value
    }

    private fun write(sb: StringBuilder, value: Any?, indent: Int, depth: Int) {
        when (value) {
            null -> sb.append("null")
            is String -> quote(sb, value)
            is Boolean, is Int, is Long -> sb.append(value.toString())
            is Double -> sb.append(value.toString())
            is Map<*, *> -> container(sb, '{', '}', value.entries.toList(), indent, depth) { entry ->
                quote(sb, entry.key as String)
                sb.append(if (indent > 0) ": " else ":")
                write(sb, entry.value, indent, depth + 1)
            }
            is Iterable<*> -> container(sb, '[', ']', value.toList(), indent, depth) { item ->
                write(sb, item, indent, depth + 1)
            }
            else -> throw IllegalArgumentException("unsupported JSON value: ${value.javaClass.name}")
        }
    }

    private fun <T> container(
        sb: StringBuilder,
        open: Char,
        close: Char,
        items: List<T>,
        indent: Int,
        depth: Int,
        item: (T) -> Unit,
    ) {
        sb.append(open)
        if (items.isEmpty()) {
            sb.append(close)
            return
        }
        items.forEachIndexed { i, element ->
            if (i > 0) sb.append(',')
            newline(sb, indent, depth + 1)
            item(element)
        }
        newline(sb, indent, depth)
        sb.append(close)
    }

    private fun newline(sb: StringBuilder, indent: Int, depth: Int) {
        if (indent <= 0) return
        sb.append('\n')
        repeat(indent * depth) { sb.append(' ') }
    }

    private fun quote(sb: StringBuilder, text: String) {
        sb.append('"')
        for (c in text) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c == '\b' -> sb.append("\\b")
                c == '\u000c' -> sb.append("\\f")
                c < ' ' -> sb.append(String.format("\\u%04x", c.code))
                else -> sb.append(c)
            }
        }
        sb.append('"')
    }

    private class Parser(private val s: String) {
        var position = 0
            private set

        fun atEnd() = position >= s.length

        fun skipSpace() {
            while (position < s.length && s[position] in " \t\r\n") position++
        }

        fun value(): Any? {
            require(!atEnd()) { "unexpected end" }
            return when (val c = s[position]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c in '0'..'9') number() else fail("unexpected '$c'")
            }
        }

        private fun fail(message: String): Nothing = throw IllegalArgumentException("$message at $position")

        private fun literal(word: String, result: Any?): Any? {
            if (!s.startsWith(word, position)) fail("bad literal")
            position += word.length
            return result
        }

        private fun obj(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            position++ // {
            skipSpace()
            if (peek() == '}') { position++; return map }
            while (true) {
                skipSpace()
                if (peek() != '"') fail("expected key")
                val key = string()
                skipSpace()
                if (peek() != ':') fail("expected ':'")
                position++
                skipSpace()
                map[key] = value()
                skipSpace()
                when (peek()) {
                    ',' -> position++
                    '}' -> { position++; return map }
                    else -> fail("expected ',' or '}'")
                }
            }
        }

        private fun array(): List<Any?> {
            val list = ArrayList<Any?>()
            position++ // [
            skipSpace()
            if (peek() == ']') { position++; return list }
            while (true) {
                skipSpace()
                list += value()
                skipSpace()
                when (peek()) {
                    ',' -> position++
                    ']' -> { position++; return list }
                    else -> fail("expected ',' or ']'")
                }
            }
        }

        private fun peek(): Char = if (atEnd()) fail("unexpected end") else s[position]

        private fun string(): String {
            val sb = StringBuilder()
            position++ // opening quote
            while (true) {
                if (atEnd()) fail("unterminated string")
                val c = s[position++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (atEnd()) fail("bad escape")
                        when (val e = s[position++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000c')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (position + 4 > s.length) fail("bad unicode escape")
                                sb.append(s.substring(position, position + 4).toInt(16).toChar())
                                position += 4
                            }
                            else -> fail("bad escape '$e'")
                        }
                    }
                    c < ' ' -> fail("control character in string")
                    else -> sb.append(c)
                }
            }
        }

        private fun number(): Any {
            val start = position
            if (s[position] == '-') position++
            while (position < s.length && s[position] in '0'..'9') position++
            var integral = true
            if (position < s.length && s[position] == '.') {
                integral = false
                position++
                while (position < s.length && s[position] in '0'..'9') position++
            }
            if (position < s.length && s[position] in "eE") {
                integral = false
                position++
                if (position < s.length && s[position] in "+-") position++
                while (position < s.length && s[position] in '0'..'9') position++
            }
            val token = s.substring(start, position)
            return if (integral) token.toLong() else token.toDouble()
        }
    }
}
