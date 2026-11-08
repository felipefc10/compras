package pt.felipe.compras.logic

/** One purchase in Cartão Continente "Movimentos". [date] = yyyy-mm-dd, [value] = before card discounts. */
data class Movement(val index: Int, val brand: String, val date: String, val value: Double, val hasInvoice: Boolean)

/**
 * The purchase whose receipt to import: with a receipt, on [date] if possible, closest to [amount]
 * (the cart total) when known; otherwise the newest. Null when no purchase has a receipt.
 */
fun pickMovement(all: List<Movement>, date: String?, amount: Double?): Movement? {
    val withInvoice = all.filter { it.hasInvoice }
    if (withInvoice.isEmpty()) return null
    val sameDay = date?.let { d -> withInvoice.filter { it.date == d } }.orEmpty()
    val pool = sameDay.ifEmpty { if (date != null && amount != null) withInvoice else withInvoice }
    return if (amount != null) pool.minByOrNull { kotlin.math.abs(it.value - amount) + if (it.date == date) 0.0 else 1000.0 }
    else pool.maxByOrNull { it.date }
}

/** True when the pick is clear enough to import without asking: same day, and the amount (if known) within 15%. */
fun confidentPick(m: Movement, date: String, amount: Double?): Boolean =
    m.date == date && (amount == null || kotlin.math.abs(m.value - amount) <= maxOf(1.0, amount * 0.15))
