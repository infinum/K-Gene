package com.infinum.kgene.sample.invoice.kgene

import com.infinum.kgene.sample.invoice.Discount
import com.infinum.kgene.sample.invoice.InvoiceTotals
import com.infinum.kgene.sample.invoice.Money
import java.math.BigDecimal

internal fun noDiscount(discount: Discount, subtotal: Money): Money = Money.zero(subtotal.currency)

internal fun onePointMore(percent: BigDecimal): BigDecimal = percent + BigDecimal.ONE

internal fun withPhantomSubtotal(totals: InvoiceTotals): InvoiceTotals =
    totals.copy(subtotal = totals.subtotal + Money(BigDecimal("0.01"), totals.subtotal.currency))
