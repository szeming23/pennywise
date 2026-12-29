package com.pennywise.core

import kotlin.test.*

class RulesTest {
    private val base = Seen("bank", "paid 5 to Koufu", 1_000_000, Money(500, "SGD"), Direction.OUT, "KOUFU PTE LTD")

    @Test fun repostIsDuplicate() = assertTrue(Duplicates.same(base, base.copy(postedAt = base.postedAt + 5_000)))

    @Test fun secondIdenticalCoffeeLaterIsNot() =
        assertFalse(Duplicates.same(base, base.copy(postedAt = base.postedAt + 120_000)))

    @Test fun sameAppDifferentTextIsNot() = assertFalse(Duplicates.same(base, base.copy(rawText = "other")))

    @Test fun bankAndEmailForOnePayment() {
        val email = base.copy(source = "mail", rawText = "x", postedAt = base.postedAt + 200_000)
        assertTrue(Duplicates.same(base, email.copy(counterparty = "Koufu")))
        assertTrue(Duplicates.same(base, email.copy(counterparty = null)))
        assertFalse(Duplicates.same(base, email.copy(counterparty = "ACME PTE LTD")))
        assertFalse(Duplicates.same(base, email.copy(money = Money(501, "SGD"))))
        assertFalse(Duplicates.same(base, email.copy(direction = Direction.IN)))
    }

    @Test fun categories() {
        fun out(name: String?) = Categories.suggest(name, Direction.OUT)
        assertEquals("Food & drink", out("GrabFood"))
        assertEquals("Transport", out("GRAB*RIDE"))
        assertEquals("Groceries", out("DON DON DONKI"))
        assertEquals("Groceries", out("Cold Storage"))
        assertEquals("Other", out("Vashawna Tan"))
        assertEquals("Other", out(null))
        assertEquals("Income", Categories.suggest("Grab", Direction.IN))
        val learned = mapOf(Categories.key("Kopi  Uncle", Direction.OUT) to "Bills")
        assertEquals("Bills", Categories.suggest("KOPI UNCLE", Direction.OUT, learned))
        assertEquals("Income", Categories.suggest("KOPI UNCLE", Direction.IN, learned))
    }

    @Test fun money() {
        assertEquals("S$1,234.05", Money(123405, "SGD").display())
        assertEquals("-S$0.05", Money(-5, "SGD").display())
        assertEquals("JPY 1,500", Money(1500, "JPY").display())
        assertEquals(1250, Money.parse("12.5", "SGD")?.minor)
        assertNull(Money.parse("0", "SGD"))
        assertNull(Money.parse("abc", "SGD"))
    }

    @Test fun csv() {
        assertEquals("a,\"b,\"\"c\"\"\",-5.00,'=1+1\r\n", Csv.row("a", "b,\"c\"", "-5.00", "=1+1"))
        assertEquals("SGD 00.00", Redactor.maskDigits("SGD 12.34"))
    }
}
