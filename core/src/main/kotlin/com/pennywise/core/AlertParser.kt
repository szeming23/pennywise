package com.pennywise.core

enum class SourceKind { BANK_OR_WALLET, EMAIL }

/** TRANSFER is money moved between your own accounts; it never counts as spending or income. */
enum class Direction { OUT, IN, TRANSFER }

data class Alert(val kind: SourceKind, val title: String, val text: String)

sealed interface ParseResult {
    data class Transaction(
        val money: Money,
        val direction: Direction,
        val counterparty: String?,
    ) : ParseResult

    /** Mentions money but we aren't sure what happened. The user decides; we never guess. */
    data object NeedsReview : ParseResult

    /** Not a transaction. Callers must not store or log the text: it may hold a one-time password. */
    data object Ignored : ParseResult
}

/** Turns the text of a bank, wallet or email alert into a transaction. */
object AlertParser {
    private const val HOME_CURRENCY = "SGD"

    private fun rx(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    private val OTP_WORDS =
        rx("""\b(otp|one[- ]time (password|passcode|pin|code)|verification code|security code|passcode|authenti?cation code)\b""")
    private val SIX_DIGIT_CODE = Regex("""(?<![\d.,*-])\d{3}[ -]?\d{3,5}(?![\d,]|\.\d)""")

    /** Attempted, pending or informational: no money has moved. */
    private val NOT_COMPLETED = rx(
        """\b(declined|unsuccessful|failed|rejected|not (been )?(successful|processed|completed)|""" +
            """(tap|click|log ?in|login) to (approve|authori[sz]e)|approve (this|the|your)|authori[sz]e (this|the|your)|""" +
            """requested|requests|is requesting|payment (is )?due|amount due|minimum (payment|amount)|due (on|by)|""" +
            """e?-?statement|scheduled for|reminder)\b""",
    )
    private val PROMOTION = rx(
        """(\b(up to|as low as|promo(tion)?|promo code|voucher|enjoy|win|stand a chance|earn|save|apply now|limited time|t&cs?|spend (a )?min)\b|\d\s?% (off|cashback|p\.a))""",
    )

    private const val CODES = "SGD|USD|MYR|EUR|GBP|JPY|AUD|NZD|HKD|CNY|THB|IDR|KRW|TWD|VND|PHP|INR|CAD|CHF"
    private const val NUMBER = """\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?"""
    private val AMOUNT = rx(
        """(?<![A-Z])($CODES|S\$|US\$|A\$|HK\$|NT\$|RM|\$|€|£|¥)\s?($NUMBER)(?![\d%])|(?<![\d.,])($NUMBER)\s?($CODES)\b""",
    )
    private val SYMBOLS = mapOf(
        "S$" to "SGD", "$" to HOME_CURRENCY, "US$" to "USD", "A$" to "AUD", "HK$" to "HKD",
        "NT$" to "TWD", "RM" to "MYR", "€" to "EUR", "£" to "GBP", "¥" to "JPY",
    )

    /** Text just before an amount that shows it is a balance, limit or fee rather than the payment. */
    private val NOT_THE_PAYMENT = rx(
        """\b(balance|bal|limit|above|more than|exceeds?|exceeding|threshold|at least|fees?)\b[^.;]{0,20}$""",
    )

    private val TRANSFER = rx(
        """\b(top[- ]?up|topped up|(credit )?card (bill )?payment|payment (to|towards|for) your [^.]{0,30}card|between your (own )?accounts)\b""",
    )
    private val INCOMING = rx(
        """\b(refund(ed)?|reversal|reversed|you('ve| have)?( just)? received|received (a )?(paynow|payment|transfer|fund)|""" +
            """(paid|sent|transferred to) you|credited (to|into) your|(has|have) been credited|deposited|salary|""" +
            """to your [^.]{0,40}(account|a/c|wallet)|incoming)\b""",
    )
    private val OUTGOING = rx(
        """\b(paid|spent|transaction|charged?|purchase|debited|deducted|transfer(red)?|sent|withdraw(n|al)|payment|giro|used (at|for))\b""",
    )

    /** Digital wallet tap: title is the shop, text is "$4.50 with Visa •••• 1234". */
    private val WALLET_TAP = rx("""^\s*(?:$CODES|S\$|US\$|\$)\s?(?:$NUMBER) (?:with|using|on) .{2,40}$""")

    private const val NAME_END =
        """(?=\s+(?:on|via|using|with|from|to|at|dated|ref|reference|by|has|have|was|is|for|if)\b|\s*[,;(\n]|\.\s|\.$|\s+-\s|$)"""
    private val PAYEE = rx("""(?:\b(?:at|to)|@)\s+(\S.{0,59}?)$NAME_END""")
    private val PAYER = rx("""\bfrom\s+(\S.{0,59}?)$NAME_END""")
    private val SENDER_FIRST = rx("""^(\S.{0,59}?) (?:has )?(?:just )?(?:paid|sent) you\b""")
    private val NOT_A_NAME = rx(
        """^(you|your|my|our|this|the bank|a/c|acc(oun)?t|card|an? |view|check|report|approve|\d{1,2}[:.]\d{2}|\d{1,2} ?(am|pm)|($CODES|S?\$)\s?\d|\d+$).*""",
    )

    /** Emails are only read when they look like they come from one of these. */
    private val FINANCIAL_SENDER = rx(
        """\b(dbs|posb|paylah!?|ocbc|uob|citi(bank)?|hsbc|maybank|standard chartered|stanchart|cimb|trust bank|gxs|maribank|""" +
            """american express|amex|grab(pay)?|paypal|wise|revolut|youtrip|shopeepay|singtel dash)\b""",
    )

    fun parse(alert: Alert): ParseResult {
        if (alert.kind == SourceKind.EMAIL && !FINANCIAL_SENDER.containsMatchIn(alert.title)) return ParseResult.Ignored

        val title = tidy(alert.title)
        val text = tidy(alert.text)
        val all = "$title\n$text"

        if (OTP_WORDS.containsMatchIn(all) && SIX_DIGIT_CODE.containsMatchIn(all)) return ParseResult.Ignored
        if (NOT_COMPLETED.containsMatchIn(all)) return ParseResult.Ignored
        val money = findMoney(text) ?: findMoney(title) ?: return ParseResult.Ignored

        if (WALLET_TAP.matches(text) && title.isNotBlank()) {
            return ParseResult.Transaction(money, Direction.OUT, title)
        }

        val direction = when {
            TRANSFER.containsMatchIn(all) -> Direction.TRANSFER
            INCOMING.containsMatchIn(all) -> Direction.IN
            OUTGOING.containsMatchIn(all) -> Direction.OUT
            else -> null
        }
        // Adverts talk about paying and spending too, so any hint of one goes to the user.
        if (PROMOTION.containsMatchIn(all)) {
            return if (direction == null) ParseResult.Ignored else ParseResult.NeedsReview
        }
        if (direction == null) return ParseResult.NeedsReview
        return ParseResult.Transaction(money, direction, findCounterparty(text, direction))
    }

    private fun findMoney(text: String): Money? {
        val found = AMOUNT.findAll(text)
            .filterNot { NOT_THE_PAYMENT.containsMatchIn(text.substring(0, it.range.first)) }
            .mapNotNull { m ->
                val (prefix, afterPrefix, beforeSuffix, suffix) = m.destructured
                val unit = prefix.ifEmpty { suffix }.uppercase()
                Money.parse(afterPrefix.ifEmpty { beforeSuffix }, SYMBOLS[unit] ?: unit)
            }
            .toList()
        // "USD 20.00 (SGD 27.10)": prefer what actually left the account.
        return found.firstOrNull { it.currency == HOME_CURRENCY } ?: found.firstOrNull()
    }

    private fun findCounterparty(text: String, direction: Direction): String? {
        val patterns = when (direction) {
            Direction.IN -> listOf(SENDER_FIRST, PAYER)
            Direction.OUT -> listOf(PAYEE)
            Direction.TRANSFER -> return null
        }
        return patterns.asSequence()
            .flatMap { it.findAll(text) }
            .map { it.groupValues[1].trim(' ', '.', ',', ':', '"', '\'') }
            .firstOrNull { it.length >= 2 && !NOT_A_NAME.matches(it) }
    }

    private fun tidy(s: String) = s
        .replace(Regex("[\\u200B-\\u200F\\u2060\\uFEFF]"), "")
        .replace(Regex("[ \\t\\u00A0\\u202F]+"), " ")
        .replace('’', '\'')
        .trim()
}
