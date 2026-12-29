package com.pennywise.core

import kotlin.math.abs

/** What duplicate detection needs to know about one captured alert. */
data class Seen(
    val source: String,
    val rawText: String,
    val postedAt: Long,
    val money: Money,
    val direction: Direction,
    val counterparty: String?,
)

object Duplicates {
    private const val REPOST_WINDOW = 60_000L
    private const val CROSS_SOURCE_WINDOW = 10 * 60_000L

    /**
     * True if [a] and [b] describe the same payment: either one app re-posting its own
     * notification, or two apps (say the bank and its email) reporting one payment.
     * Two alerts from one app with different text are always two payments.
     */
    fun same(a: Seen, b: Seen): Boolean {
        val gap = abs(a.postedAt - b.postedAt)
        if (a.source == b.source) return a.rawText == b.rawText && gap <= REPOST_WINDOW
        return a.money == b.money && a.direction == b.direction && gap <= CROSS_SOURCE_WINDOW &&
            namesCompatible(a.counterparty, b.counterparty)
    }

    private fun namesCompatible(a: String?, b: String?): Boolean {
        if (a == null || b == null) return true
        val x = words(a)
        val y = words(b)
        return x.isEmpty() || y.isEmpty() || x.any { it in y }
    }

    private fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.toSet() - NOISE

    private val NOISE = setOf("pte", "ltd", "the", "singapore", "sgp", "com", "www")
}
