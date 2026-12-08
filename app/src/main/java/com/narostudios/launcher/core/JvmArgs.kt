package com.narostudios.launcher.core

/**
 * Split JVM/game argument strings with support for double- and single-quoted segments
 * and backslash escapes inside quotes.
 */
object JvmArgs {
    data class ParseResult(val args: List<String>, val error: String? = null)

    fun parse(input: String): List<String> = parseDetailed(input).let {
        if (it.error != null) emptyList() else it.args
    }

    fun parseDetailed(input: String): ParseResult {
        if (input.isBlank()) return ParseResult(emptyList())
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        var quote: Char? = null
        while (i < input.length) {
            val c = input[i]
            when {
                quote != null -> {
                    when {
                        c == '\\' && i + 1 < input.length -> {
                            cur.append(input[i + 1]); i++
                        }
                        c == quote -> quote = null
                        else -> cur.append(c)
                    }
                }
                c == '"' || c == '\'' -> quote = c
                c.isWhitespace() -> {
                    if (cur.isNotEmpty()) {
                        out += cur.toString(); cur.clear()
                    }
                }
                else -> cur.append(c)
            }
            i++
        }
        if (quote != null) {
            return ParseResult(emptyList(), "Unclosed quote in JVM arguments")
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return ParseResult(out.filter { it.isNotEmpty() })
    }

    fun validate(args: List<String>): String? {
        for (a in args) {
            if (a.length > 512) return "Argument too long (max 512 chars)"
            if ('\u0000' in a) return "Null byte in argument"
        }
        if (args.size > 64) return "Too many arguments (max 64)"
        return null
    }
}
