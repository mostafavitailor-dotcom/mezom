package ir.mostafavi.sewing.data

/** Financial summary for a repair; received cash is distinct from agreed price. */
object RepairProfitCalculator {
    private fun safeSubtract(left: Long, right: Long): Long = when {
        right < 0L && left > Long.MAX_VALUE + right -> Long.MAX_VALUE
        right > 0L && left < Long.MIN_VALUE + right -> Long.MIN_VALUE
        else -> left - right
    }

    private fun positiveMagnitude(value: Long): Long =
        if (value == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(value)

    data class Summary(val agreedPrice: Long, val received: Long, val directCosts: Long) {
        val balanceDue: Long get() = safeSubtract(agreedPrice, received).coerceAtLeast(0L)
        val overpaid: Long get() = positiveMagnitude(safeSubtract(received, agreedPrice)).takeIf { received > agreedPrice } ?: 0L
        val estimatedProfit: Long get() = safeSubtract(agreedPrice, directCosts)
        val cashAfterDirectCosts: Long get() = safeSubtract(received, directCosts)
    }

    private fun safeTotal(values: Iterable<Long>): Long = values.fold(0L) { total, value ->
        val v = value.coerceAtLeast(0L)
        if (Long.MAX_VALUE - total < v) Long.MAX_VALUE else total + v
    }

    fun summarize(repair: RepairOrder, payments: List<RepairPayment>, expenses: List<RepairExpense>): Summary =
        Summary(
            agreedPrice = repair.priceToman.coerceAtLeast(0L),
            received = safeTotal(payments.asSequence().filter { it.repairOrderId == repair.id }.map { it.amountToman }.asIterable()),
            directCosts = safeTotal(expenses.asSequence().filter { it.repairOrderId == repair.id }.map { it.amountToman }.asIterable())
        )
}
