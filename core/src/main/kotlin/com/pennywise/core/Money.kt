package com.pennywise.core

/** An amount in the currency's smallest unit (cents), so sums are always exact. */
data class Money(val minor: Long, val currency: String) {
    /** "12.50", with no currency or grouping. Also the format used in CSV exports. */
    fun plain(): String {
        val digits = decimals(currency)
        if (digits == 0) return minor.toString()
        val sign = if (minor < 0) "-" else ""
        val abs = kotlin.math.abs(minor).toString().padStart(digits + 1, '0')
        return sign + abs.dropLast(digits) + "." + abs.takeLast(digits)
    }

    fun display(): String {
        val plain = plain()
        val whole = plain.substringBefore('.').removePrefix("-")
        val grouped = whole.reversed().chunked(3).joinToString(",").reversed()
        val fraction = if ('.' in plain) "." + plain.substringAfter('.') else ""
        val symbol = if (currency == "SGD") "S$" else "$currency "
        return (if (minor < 0) "-" else "") + symbol + grouped + fraction
    }

    companion object {
        private val NO_DECIMALS = setOf("JPY", "KRW", "VND", "IDR")

        fun decimals(currency: String) = if (currency in NO_DECIMALS) 0 else 2

        /** Parses "1,234.5". Returns null if it isn't a sensible positive amount. */
        fun parse(number: String, currency: String): Money? {
            val clean = number.replace(",", "").trim()
            if (!Regex("""\d{1,12}(\.\d{1,2})?""").matches(clean)) return null
            val whole = clean.substringBefore('.').toLong()
            val cents = clean.substringAfter('.', "").padEnd(2, '0').toLong()
            val minor = if (decimals(currency) == 0) whole else whole * 100 + cents
            return if (minor > 0) Money(minor, currency) else null
        }
    }
}
