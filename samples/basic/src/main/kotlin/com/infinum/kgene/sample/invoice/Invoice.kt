package com.infinum.kgene.sample.invoice

internal data class LineItem(val description: String, val unitPrice: Money, val quantity: Int) {
    init {
        require(quantity > 0) { "Quantity must be positive" }
    }

    val total: Money get() = unitPrice * quantity
}

internal data class InvoiceTotals(val subtotal: Money, val discount: Money, val tax: Money, val total: Money)

internal class Invoice(private val currency: Currency, private val taxRate: TaxRate) {
    private val items = mutableListOf<LineItem>()
    private var discount: Discount? = null

    fun add(item: LineItem): Invoice {
        require(item.unitPrice.currency == currency) { "Line item must be in ${currency.code}" }
        items += item
        return this
    }

    fun discountWith(discount: Discount): Invoice {
        this.discount = discount
        return this
    }

    fun totals(): InvoiceTotals {
        if (items.isEmpty()) return emptyTotals()
        val subtotal = items.fold(Money.zero(currency)) { sum, item -> sum + item.total }
        val reduction = discount?.applyTo(subtotal) ?: Money.zero(currency)
        val taxable = subtotal - reduction
        val tax = taxFor(taxable, taxRate)
        return InvoiceTotals(subtotal, reduction, tax, taxable + tax)
    }

    private fun emptyTotals(): InvoiceTotals {
        val zero = Money.zero(currency)
        return InvoiceTotals(zero, zero, zero, zero)
    }
}
