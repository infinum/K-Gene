package com.infinum.kgene.sample.invoice

import java.math.BigDecimal

internal data class TaxRate(val percent: BigDecimal) {
    init {
        require(percent.signum() >= 0) { "Tax rate cannot be negative" }
    }
}

internal fun taxFor(taxable: Money, rate: TaxRate): Money =
    Money.rounded(taxable.amount * rate.percent / BigDecimal(100), taxable.currency)
