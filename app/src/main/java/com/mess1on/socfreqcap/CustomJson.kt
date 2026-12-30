// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Minimal strict JSON tree used only by the user-supplied provider path.
 *
 * It is deliberately independent of org.json so that the complete request/response
 * validation pipeline can be exercised by plain JVM unit tests, and so that a hostile
 * or broken provider reply is parsed with our own limits: bounded size, bounded depth,
 * no duplicate keys, no non-finite numbers and no trailing garbage.
 */
internal sealed class J {
    object Null : J()
    data class Bool(val value: Boolean) : J()
    data class Str(val value: String) : J()

    class Num(val integral: Long?, val real: Double) : J() {
        /** Only a true integer is accepted; 500.0 is never coerced to 500. */
        fun intValue(): Int? {
            val n = integral ?: return null
            return if (n in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) n.toInt() else null
        }
        fun longValue(): Long? = integral
        fun doubleValue(): Double = if (integral != null) integral.toDouble() else real
    }

    class Arr(val items: List<J>) : J()
    class Obj(val fields: LinkedHashMap<String, J>) : J() {
        operator fun get(key: String): J? = fields[key]
        fun has(key: String): Boolean = fields.containsKey(key)
    }
}

internal fun jstr(value: String): J = J.Str(value)
internal fun jint(value: Int): J = J.Num(value.toLong(), value.toDouble())
internal fun jlong(value: Long): J = J.Num(value, value.toDouble())
internal fun jreal(value: Double): J = J.Num(null, value)
internal fun jbool(value: Boolean): J = J.Bool(value)
internal fun jobj(vararg fields: Pair<String, J>): J.Obj = J.Obj(linkedMapOf(*fields))
internal fun jarr(items: List<J>): J = J.Arr(items)

/** Thrown for any malformed document. Carries no payload so it can never leak input. */
internal class JsonFailure : Exception()

/** Highest accepted nesting of a provider reply or of a request we build. */
internal const val JSON_DEPTH = 24

internal fun parseJ(text: String, limit: Int = 65536, depth: Int = JSON_DEPTH): J {
    if (text.length > limit) throw JsonFailure()
    val reader = JsonReader(text, depth)
    reader.space()
    val value = reader.value()
    reader.space()
    if (reader.pos != text.length) throw JsonFailure()
    return value
}

private class JsonReader(private val text: String, private val depth: Int) {
    var pos = 0
    private var level = 0

    fun space() {
        while (pos < text.length && (text[pos] == ' ' || text[pos] == '\t' || text[pos] == '\n' || text[pos] == '\r')) pos++
    }

    private fun peek(): Char = if (pos < text.length) text[pos] else throw JsonFailure()

    private fun expect(c: Char) {
        if (peek() != c) throw JsonFailure()
        pos++
    }

    fun value(): J {
        space()
        return when (peek()) {
            '{' -> objectValue()
            '[' -> arrayValue()
            '"' -> J.Str(stringValue())
            't' -> literal("true", J.Bool(true))
            'f' -> literal("false", J.Bool(false))
            'n' -> literal("null", J.Null)
            else -> numberValue()
        }
    }

    private fun literal(word: String, value: J): J {
        if (!text.startsWith(word, pos)) throw JsonFailure()
        pos += word.length
        return value
    }

    private fun objectValue(): J.Obj {
        if (++level > depth) throw JsonFailure()
        expect('{')
        val map = LinkedHashMap<String, J>()
        space()
        if (peek() == '}') {
            pos++
            level--
            return J.Obj(map)
        }
        while (true) {
            space()
            if (peek() != '"') throw JsonFailure()
            val key = stringValue()
            if (map.containsKey(key)) throw JsonFailure()
            space()
            expect(':')
            map[key] = value()
            space()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    level--
                    return J.Obj(map)
                }
                else -> throw JsonFailure()
            }
        }
    }

    private fun arrayValue(): J.Arr {
        if (++level > depth) throw JsonFailure()
        expect('[')
        val items = ArrayList<J>()
        space()
        if (peek() == ']') {
            pos++
            level--
            return J.Arr(items)
        }
        while (true) {
            items.add(value())
            space()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    level--
                    return J.Arr(items)
                }
                else -> throw JsonFailure()
            }
        }
    }

    private fun stringValue(): String {
        expect('"')
        val out = StringBuilder()
        while (true) {
            val c = peek()
            pos++
            when {
                c == '"' -> return out.toString()
                c == '\\' -> {
                    val escape = peek()
                    pos++
                    when (escape) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (pos + 4 > text.length) throw JsonFailure()
                            var code = 0
                            for (i in 0 until 4) {
                                val h = text[pos + i]
                                val d = when (h) {
                                    in '0'..'9' -> h - '0'
                                    in 'a'..'f' -> h - 'a' + 10
                                    in 'A'..'F' -> h - 'A' + 10
                                    else -> throw JsonFailure()
                                }
                                code = code * 16 + d
                            }
                            pos += 4
                            out.append(code.toChar())
                        }
                        else -> throw JsonFailure()
                    }
                }
                c.code < 0x20 -> throw JsonFailure()
                else -> out.append(c)
            }
        }
    }

    private fun numberValue(): J.Num {
        val start = pos
        if (pos < text.length && text[pos] == '-') pos++
        if (pos >= text.length) throw JsonFailure()
        val first = text[pos]
        if (first == '0') pos++
        else if (first in '1'..'9') while (pos < text.length && text[pos] in '0'..'9') pos++
        else throw JsonFailure()
        var real = false
        if (pos < text.length && text[pos] == '.') {
            real = true
            pos++
            if (pos >= text.length || text[pos] !in '0'..'9') throw JsonFailure()
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }
        if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
            real = true
            pos++
            if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
            if (pos >= text.length || text[pos] !in '0'..'9') throw JsonFailure()
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }
        val literal = text.substring(start, pos)
        if (literal.isEmpty() || literal.length > 64) throw JsonFailure()
        if (real) {
            val d = literal.toDoubleOrNull() ?: throw JsonFailure()
            if (!d.isFinite()) throw JsonFailure()
            return J.Num(null, d)
        }
        val n = literal.toLongOrNull() ?: throw JsonFailure()
        return J.Num(n, n.toDouble())
    }
}

internal fun J.compact(): String = StringBuilder().also { writeTo(it) }.toString()

private fun J.writeTo(out: StringBuilder) {
    when (this) {
        is J.Null -> out.append("null")
        is J.Bool -> out.append(if (value) "true" else "false")
        is J.Str -> quote(out, value)
        is J.Num -> if (integral != null) out.append(integral.toString()) else out.append(realText(real))
        is J.Arr -> {
            out.append('[')
            items.forEachIndexed { index, item ->
                if (index > 0) out.append(',')
                item.writeTo(out)
            }
            out.append(']')
        }
        is J.Obj -> {
            out.append('{')
            var first = true
            for ((key, value) in fields) {
                if (!first) out.append(',')
                first = false
                quote(out, key)
                out.append(':')
                value.writeTo(out)
            }
            out.append('}')
        }
    }
}

private fun realText(value: Double): String {
    if (!value.isFinite()) throw JsonFailure()
    val text = value.toString()
    // Only the small ranges of this app's numbers appear here; avoid exponent surprises.
    return if (text.indexOf('E') < 0) text else java.math.BigDecimal(value).toPlainString()
}

private fun quote(out: StringBuilder, text: String) {
    out.append('"')
    for (c in text) {
        when {
            c == '"' -> out.append("\\\"")
            c == '\\' -> out.append("\\\\")
            c == '\n' -> out.append("\\n")
            c == '\r' -> out.append("\\r")
            c == '\t' -> out.append("\\t")
            c.code < 0x20 || c.code == 0x7F -> {
                out.append("\\u")
                out.append(c.code.toString(16).padStart(4, '0'))
            }
            else -> out.append(c)
        }
    }
    out.append('"')
}

/** Strict UTF-8 decoding: invalid byte sequences are rejected instead of replaced. */
internal fun strictUtf8(bytes: ByteArray): String? = try {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
} catch (_: CharacterCodingException) {
    null
}
