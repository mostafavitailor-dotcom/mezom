package ir.mostafavi.sewing.data

/** Financial summary for a repair; received cash is distinct from agreed price. */
object RepairProfitCalculator {
    data class Summary(val agreedPrice: Long, val received: Long, val directCosts: Long) {
        val balanceDue: Long get() = (agreedPrice - received).coerceAtLeast(0L)
        val overpaid: Long get() = (received - agreedPrice).coerceAtLeast(0L)
        val estimatedProfit: Long get() = agreedPrice - directCosts
        val cashAfterDirectCosts: Long get() = received - directCosts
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
