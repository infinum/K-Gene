package com.infinum.kgene.sample.invoice

import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class InvoiceTest {
    private val usd = Currency.USD

    private fun usd(amount: String) = Money(BigDecimal(amount), usd)

    private fun invoice(taxPercent: String = "10") = Invoice(usd, TaxRate(BigDecimal(taxPercent)))

    @Test
    fun `an empty invoice totals zero`() {
        val totals = invoice().totals()

        assertEquals(usd("0.00"), totals.total)
        assertEquals(usd("0.00"), totals.tax)
    }

    @Test
    fun `line totals multiply the unit price by the quantity`() {
        assertEquals(usd("30.00"), LineItem("Widget", usd("10.00"), 3).total)
    }

    @Test
    fun `subtotal adds every line`() {
        val totals = invoice()
            .add(LineItem("Widget", usd("10.00"), 2))
            .add(LineItem("Gadget", usd("5.00"), 1))
            .totals()

        assertEquals(usd("25.00"), totals.subtotal)
    }

    @Test
    fun `tax is charged on the subtotal`() {
        val totals = invoice("20").add(LineItem("Widget", usd("50.00"), 1)).totals()

        assertEquals(usd("10.00"), totals.tax)
        assertEquals(usd("60.00"), totals.total)
    }

    @Test
    fun `percentage discount reduces the taxable amount`() {
        val totals = invoice()
            .add(LineItem("Widget", usd("100.00"), 1))
            .discountWith(Discount.Percentage(BigDecimal("20")))
            .totals()

        assertEquals(usd("20.00"), totals.discount)
        assertEquals(usd("8.00"), totals.tax)
        assertEquals(usd("88.00"), totals.total)
    }

    @Test
    fun `fixed discount reduces the taxable amount`() {
        val totals = invoice()
            .add(LineItem("Widget", usd("100.00"), 1))
            .discountWith(Discount.Fixed(usd("30.00")))
            .totals()

        assertEquals(usd("30.00"), totals.discount)
        assertEquals(usd("77.00"), totals.total)
    }

    @Test
    fun `a fixed discount larger than the subtotal is capped at the subtotal`() {
        val totals = invoice()
            .add(LineItem("Widget", usd("10.00"), 1))
            .discountWith(Discount.Fixed(usd("25.00")))
            .totals()

        assertEquals(usd("10.00"), totals.discount)
        assertEquals(usd("0.00"), totals.total)
    }

    @Test
    fun `tax rounds fractions of a cent down`() {
        val totals = invoice("4").add(LineItem("Widget", usd("1.10"), 1)).totals()

        assertEquals(usd("0.04"), totals.tax)
    }

    @Test
    fun `tax rounds a remainder above half a cent up`() {
        val totals = invoice("5.5").add(LineItem("Widget", usd("1.00"), 1)).totals()

        assertEquals(usd("0.06"), totals.tax)
    }

    @Test
    fun `whole units currency keeps no decimals`() {
        val yen = Currency.JPY
        val totals = Invoice(yen, TaxRate(BigDecimal("8")))
            .add(LineItem("Pen", Money(BigDecimal("150"), yen), 1))
            .totals()

        assertEquals(Money(BigDecimal("12"), yen), totals.tax)
    }

    @Test
    fun `money in another currency is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            invoice().add(LineItem("Widget", Money(BigDecimal("10"), Currency.JPY), 1))
        }
    }

    @Test
    fun `quantity must be positive`() {
        assertFailsWith<IllegalArgumentException> { LineItem("Widget", usd("1.00"), 0) }
    }

    @Test
    fun `a negative tax rate is rejected`() {
        assertFailsWith<IllegalArgumentException> { TaxRate(BigDecimal("-1")) }
    }

    @Test
    fun `money knows when it is negative`() {
        assertTrue((usd("1.00") - usd("2.00")).isNegative())
    }
}
