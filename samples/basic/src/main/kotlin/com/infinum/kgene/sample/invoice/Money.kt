package com.infinum.kgene.sample.invoice

import java.math.BigDecimal
import java.math.RoundingMode

internal data class Currency(val code: String, val minorUnits: Int) {
    companion object {
        val USD = Currency("USD", 2)
        val JPY = Currency("JPY", 0)
        val KWD = Currency("KWD", 3)
    }
}

internal data class Money(val amount: BigDecimal, val currency: Currency) {
    init {
        require(amount.scale() <= currency.minorUnits) { "Amount ${amount.toPlainString()} has more decimals than ${currency.code} allows" }
    }

    operator fun plus(other: Money): Money = Money(amount + other.amount, sameCurrency(other))

    operator fun minus(other: Money): Money = Money(amount - other.amount, sameCurrency(other))

    operator fun times(quantity: Int): Money = Money(amount * BigDecimal(quantity), currency)

    fun isNegative(): Boolean = amount.signum() < 0

    private fun sameCurrency(other: Money): Currency {
        require(currency == other.currency) { "Cannot combine ${currency.code} with ${other.currency.code}" }
        return currency
    }

    companion object {
        fun zero(currency: Currency): Money = Money(BigDecimal.ZERO.setScale(currency.minorUnits), currency)

        fun rounded(amount: BigDecimal, currency: Currency): Money =
            Money(amount.setScale(currency.minorUnits, RoundingMode.HALF_EVEN), currency)
    }
}
