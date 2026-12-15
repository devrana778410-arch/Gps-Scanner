package com.devrana.gpsscanner.data

import java.io.EOFException
import java.io.Reader

/**
 * Lightweight, allocation-conscious RFC 8259 streaming JSON reader in pure Kotlin.
 * Runs identically on Android ART and JVM unit tests with zero Android framework stubs.
 */
class StreamingJsonReader(private val reader: Reader) {
    private var pushedChar: Int = -2 // -2 means empty

    enum class Token {
        BEGIN_OBJECT, END_OBJECT,
        BEGIN_ARRAY, END_ARRAY,
        STRING, NUMBER, BOOLEAN, NULL, EOF
    }

    private fun readChar(): Int {
        if (pushedChar != -2) {
            val c = pushedChar
            pushedChar = -2
            return c
        }
        return reader.read()
    }

    private fun unreadChar(c: Int) {
        pushedChar = c
    }

    private fun nextNonWhitespace(): Int {
        while (true) {
            val c = readChar()
            if (c == -1) return -1
            if (c != ' '.code && c != '\n'.code && c != '\r'.code && c != '\t'.code) {
                return c
            }
        }
    }

    private fun expectChar(expected: Char) {
        val c = nextNonWhitespace()
        if (c != expected.code) {
            throw IllegalStateException("Expected '$expected' but found '${if (c == -1) "EOF" else c.toChar()}'")
        }
    }

    fun peek(): Token {
        var c = nextNonWhitespace()
        if (c == ','.code || c == ':'.code) {
            // Consumers advance separators explicitly before reading next value; peek skips optional comma
            if (c == ','.code) {
                c = nextNonWhitespace()
            }
        }
        if (c == -1) return Token.EOF
        unreadChar(c)
        return when (c.toChar()) {
            '{' -> Token.BEGIN_OBJECT
            '}' -> Token.END_OBJECT
            '[' -> Token.BEGIN_ARRAY
            ']' -> Token.END_ARRAY
            '"' -> Token.STRING
            't', 'f' -> Token.BOOLEAN
            'n' -> Token.NULL
            else -> Token.NUMBER
        }
    }

    fun beginObject() = expectChar('{')

    fun endObject() {
        var c = nextNonWhitespace()
        if (c == ','.code) c = nextNonWhitespace()
        if (c != '}'.code) {
            throw IllegalStateException("Expected '}' but found '${if (c == -1) "EOF" else c.toChar()}'")
        }
    }

    fun beginArray() = expectChar('[')

    fun endArray() {
        var c = nextNonWhitespace()
        if (c == ','.code) c = nextNonWhitespace()
        if (c != ']'.code) {
            throw IllegalStateException("Expected ']' but found '${if (c == -1) "EOF" else c.toChar()}'")
        }
    }

    fun hasNext(): Boolean {
        var c = nextNonWhitespace()
        if (c == ','.code) {
            c = nextNonWhitespace()
        }
        if (c == -1) return false
        unreadChar(c)
        return c != '}'.code && c != ']'.code
    }

    fun nextName(): String {
        val name = readQuotedString()
        expectChar(':')
        return name
    }

    fun nextScalarAsString(): String? {
        val tok = peek()
        return when (tok) {
            Token.STRING -> readQuotedString()
            Token.NUMBER -> readBareToken()
            Token.BOOLEAN -> readBareToken()
            Token.NULL -> {
                readBareToken()
                null
            }
            Token.BEGIN_OBJECT, Token.BEGIN_ARRAY -> {
                skipValue()
                null
            }
            else -> throw IllegalStateException("Unexpected token $tok while reading scalar")
        }
    }

    fun skipValue() {
        when (peek()) {
            Token.BEGIN_OBJECT -> {
                beginObject()
                while (hasNext()) {
                    nextName()
                    skipValue()
                }
                endObject()
            }
            Token.BEGIN_ARRAY -> {
                beginArray()
                while (hasNext()) {
                    skipValue()
                }
                endArray()
            }
            Token.STRING -> readQuotedString()
            Token.NUMBER, Token.BOOLEAN, Token.NULL -> readBareToken()
            Token.END_OBJECT, Token.END_ARRAY, Token.EOF -> Unit
        }
    }

    private fun readQuotedString(): String {
        expectChar('"')
        val sb = StringBuilder()
        while (true) {
            val c = readChar()
            if (c == -1) throw EOFException("Unterminated JSON string")
            if (c == '"'.code) return sb.toString()
            if (c == '\\'.code) {
                val esc = readChar()
                if (esc == -1) throw EOFException("Unterminated escape sequence")
                when (esc.toChar()) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        val hex = CharArray(4)
                        for (i in 0 until 4) {
                            val hc = readChar()
                            if (hc == -1) throw EOFException("Unterminated unicode escape")
                            hex[i] = hc.toChar()
                        }
                        sb.append(String(hex).toInt(16).toChar())
                    }
                    else -> sb.append(esc.toChar())
                }
            } else {
                sb.append(c.toChar())
            }
        }
    }

    private fun readBareToken(): String {
        val sb = StringBuilder()
        while (true) {
            val c = readChar()
            if (c == -1) break
            val ch = c.toChar()
            if (ch == ',' || ch == '}' || ch == ']' || ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t') {
                unreadChar(c)
                break
            }
            sb.append(ch)
        }
        return sb.toString()
    }
}

internal fun jsonEscape(value: String): String {
    val sb = StringBuilder(value.length + 16)
    sb.append('"')
    for (ch in value) {
        when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> {
                if (ch.code < 0x20) {
                    sb.append(String.format("\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
    }
    sb.append('"')
    return sb.toString()
}
