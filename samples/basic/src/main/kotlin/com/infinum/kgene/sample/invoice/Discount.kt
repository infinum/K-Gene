package com.infinum.kgene.sample.invoice

import java.math.BigDecimal

internal sealed interface Discount {
    data class Percentage(val percent: BigDecimal) : Discount

    data class Fixed(val amount: Money) : Discount
}

internal fun Discount.applyTo(subtotal: Money): Money {
    val reduction = when (this) {
        is Discount.Percentage -> Money.rounded(subtotal.amount * percent / BigDecimal(100), subtotal.currency)
        is Discount.Fixed -> amount
    }
    return reduction.coerceAtMost(subtotal)
}

private fun Money.coerceAtMost(limit: Money): Money = if (amount > limit.amount) limit else this
