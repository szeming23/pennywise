package com.pennywise.core

object Csv {
    fun row(vararg cells: String) = cells.joinToString(",", postfix = "\r\n") { cell(it) }

    /** Quotes a cell. Text a spreadsheet would run as a formula is defused, since alert text is untrusted. */
    private fun cell(value: String): String {
        val isNumber = Regex("""-?\d+(\.\d+)?""").matches(value)
        val safe = if (!isNumber && value.firstOrNull() in setOf('=', '+', '-', '@', '\t', '\r')) "'$value" else value
        return if (safe.any { it in ",\"\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}

object Redactor {
    /** Hides every digit, so an unrecognised alert can be shared to improve the parser. Names remain. */
    fun maskDigits(text: String) = text.replace(Regex("""\d"""), "0")
}
