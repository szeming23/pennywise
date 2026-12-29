package com.pennywise.core

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The wording below is made up to resemble Singapore alerts; it was not copied from real ones.
 * When a real alert is misread, add it here (with digits and names changed) and then fix the parser.
 */
class AlertParserTest {
    private fun parse(text: String, title: String = "", kind: SourceKind = SourceKind.BANK_OR_WALLET) =
        AlertParser.parse(Alert(kind, title, text))

    private fun assertTx(text: String, minor: Long, dir: Direction, who: String?, title: String = "", currency: String = "SGD") =
        assertEquals(ParseResult.Transaction(Money(minor, currency), dir, who), parse(text, title), text)

    private fun assertIgnored(text: String) = assertEquals(ParseResult.Ignored, parse(text), text)
    private fun assertReview(text: String) = assertEquals(ParseResult.NeedsReview, parse(text), text)

    @Test fun cardPayments() {
        assertTx("A transaction of SGD 12.50 was made with your UOB Card ending 1234 on 28/12/26 at FAIRPRICE FINEST. If unauthorised, call us.", 1250, Direction.OUT, "FAIRPRICE FINEST")
        assertTx("SGD 1,234.50 was charged to your card ending 1234 at AMAZON.COM on 28 Dec at 14:30.", 123450, Direction.OUT, "AMAZON.COM")
        assertTx("You've spent S\$8 at 7-ELEVEN using your card.", 800, Direction.OUT, "7-ELEVEN")
        assertTx("Card transaction of USD 20.00 (SGD 27.10) at NETFLIX.COM", 2710, Direction.OUT, "NETFLIX.COM")
        assertTx("Card transaction of JPY 1,500 at LAWSON TOKYO", 1500, Direction.OUT, "LAWSON TOKYO", currency = "JPY")
        assertTx("Payment of 15.90 SGD to GRAB", 1590, Direction.OUT, "GRAB")
    }

    @Test fun payNow() {
        assertTx("You have transferred SGD 25.00 to TAN AH KOW via PayNow on 28 Dec 14:05.", 2500, Direction.OUT, "TAN AH KOW")
        assertTx("SGD 25.00 was sent from your account ending 1234 to MARY LIM on 28 Dec.", 2500, Direction.OUT, "MARY LIM")
        assertTx("You have received SGD 40.00 from JOHN TAN via PayNow.", 4000, Direction.IN, "JOHN TAN")
        assertTx("John Tan paid you S\$5.50", 550, Direction.IN, "John Tan")
        assertTx("SGD 3,000.00 has been credited to your account ending 1234 from ACME PTE LTD.", 300000, Direction.IN, "ACME PTE LTD")
    }

    @Test fun refundIsIncomingEvenThoughItMentionsAPurchase() =
        assertTx("Your purchase of S\$30.00 has been refunded.", 3000, Direction.IN, null)

    @Test fun walletTapUsesTitleAsShop() =
        assertTx("\$4.50 with Visa •••• 1234", 450, Direction.OUT, "Ya Kun Kaya Toast", title = "Ya Kun Kaya Toast")

    @Test fun balanceIsNotMistakenForThePayment() {
        assertTx("Available balance: SGD 900.00. You paid SGD 5.00 to KOUFU.", 500, Direction.OUT, "KOUFU")
        assertIgnored("Your available balance is SGD 900.00")
    }

    @Test fun ownTransfersAreNotSpending() {
        assertTx("You have topped up S\$50.00 to your GrabPay Wallet", 5000, Direction.TRANSFER, null)
        assertTx("Credit card payment of SGD 800.00 received. Thank you.", 80000, Direction.TRANSFER, null)
    }

    @Test fun oneTimePasswordsAreNeverKept() {
        assertIgnored("Your OTP is 123456 for a transaction of SGD 50.00 at SHOPEE")
        assertIgnored("123 456 is your verification code for payment of S\$20.00")
        assertIgnored("Use 654321 as your One-Time Password to pay SGD 9.90. Do not share it.")
    }

    @Test fun otpWarningInARealAlertDoesNotHideIt() =
        assertTx("You paid SGD 9.90 to KOUFU. Never share your OTP with anyone.", 990, Direction.OUT, "KOUFU")

    @Test fun nothingWasPaid() {
        assertIgnored("Your transaction of SGD 50.00 at SHOPEE was declined.")
        assertIgnored("Tap to approve payment of SGD 50.00 to SHOPEE")
        assertIgnored("Mary requested S\$12.00 from you")
        assertIgnored("Your statement is ready. SGD 512.00 payment due on 5 Jan.")
        assertIgnored("New login to your account")
    }

    @Test fun promotions() {
        assertIgnored("Enjoy \$10 off your next ride!")
        assertReview("Get S\$20 cashback when you make a payment! Limited time only.")
    }

    @Test fun unclearMoneyAlertsAskTheUser() = assertReview("PayNow SGD 12.00 KOPI UNCLE")

    @Test fun emailsAreOnlyReadFromFinancialSenders() {
        val text = "You paid SGD 5.00 to KOUFU."
        assertEquals(ParseResult.Ignored, parse(text, "Mum", SourceKind.EMAIL))
        assertEquals(
            ParseResult.Transaction(Money(500, "SGD"), Direction.OUT, "KOUFU"),
            parse(text, "DBS Bank", SourceKind.EMAIL),
        )
    }
}
