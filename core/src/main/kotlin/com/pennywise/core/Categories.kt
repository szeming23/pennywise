package com.pennywise.core

object Categories {
    const val OTHER = "Other"
    const val INCOME = "Income"
    const val TRANSFER = "Transfer"
    val all = listOf(
        "Food & drink", "Groceries", "Transport", "Shopping", "Bills", "Health",
        "Entertainment", "Travel", INCOME, TRANSFER, OTHER,
    )

    // First match wins, so more specific groups come first ("grabfood" before "grab").
    private val keywords = listOf(
        "Food & drink" to "grabfood foodpanda deliveroo mcdonald kfc starbucks toast kopitiam koufu restaurant cafe coffee bakery hawker burger pizza sushi subway kopi",
        "Groceries" to "fairprice ntuc giant|hypermarket sheng|siong cold|storage redmart donki 7-eleven cheers",
        "Transport" to "bus/mrt simplygo ez-link transitlink grab gojek tada comfort cdg zig parking shell esso caltex sinopec",
        "Bills" to "singtel starhub m1 simba circles.life sp|services|group sp|digital insurance prudential aia great|eastern town|council iras utilities",
        "Health" to "guardian watsons clinic pharmacy hospital dental polyclinic medical",
        "Entertainment" to "netflix spotify disney youtube steam cinema golden|village cathay|cineplexes shaw|theatres nintendo playstation",
        "Travel" to "airlines singaporeair scoot airasia agoda booking.com airbnb hotel klook expedia",
        "Shopping" to "shopee lazada amazon uniqlo ikea courts challenger taobao shein decathlon daiso zara popular",
    ).map { (category, words) ->
        category to words.split(' ').map { word ->
            Regex("(?<![a-z0-9])" + Regex.escape(word.replace('|', ' ')), RegexOption.IGNORE_CASE)
        }
    }

    /** [learned] maps a [key] to the category the user last chose for that name. */
    fun suggest(counterparty: String?, direction: Direction, learned: Map<String, String> = emptyMap()): String {
        if (direction == Direction.TRANSFER) return TRANSFER
        counterparty?.let { learned[key(it, direction)] }?.let { return it }
        if (direction == Direction.IN) return INCOME
        if (counterparty == null) return OTHER
        return keywords.firstOrNull { (_, words) -> words.any { it.containsMatchIn(counterparty) } }?.first ?: OTHER
    }

    /** Money in and money out are learned separately: a friend's PayNow isn't always the same thing. */
    fun key(counterparty: String, direction: Direction) =
        direction.name + ":" + counterparty.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
}
