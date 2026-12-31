package ir.mostafavi.sewing.data

/** Read-only lifetime work and account summary for each customer. */
data class CustomerPerformanceSummary(
    val customerId: Long,
    val customerName: String,
    val phone: String,
    val orderCount: Int,
    val garmentCount: Int,
    val deliveredGarmentCount: Int,
    val readyGarmentCount: Int,
    val totalWageToman: Long,
    val totalPaidToman: Long
) {
    val balanceToman: Long get() = CustomerPerformanceCalculator.safeSubtract(totalWageToman, totalPaidToman)
}

object CustomerPerformanceCalculator {
    private fun safeAdd(left: Long, right: Long): Long = when {
        right > 0L && left > Long.MAX_VALUE - right -> Long.MAX_VALUE
        right < 0L && left < Long.MIN_VALUE - right -> Long.MIN_VALUE
        else -> left + right
    }

    internal fun safeSubtract(left: Long, right: Long): Long = when {
        right < 0L && left > Long.MAX_VALUE + right -> Long.MAX_VALUE
        right > 0L && left < Long.MIN_VALUE + right -> Long.MIN_VALUE
        else -> left - right
    }

    private fun safeSum(values: Iterable<Long>): Long = values.fold(0L, ::safeAdd)

    fun build(
        customers: List<Customer>,
        orders: List<SewingOrder>,
        garments: List<Garment>,
        payments: List<Payment>
    ): List<CustomerPerformanceSummary> {
        return customers.map { customer ->
            val customerOrders = orders.filter { it.customerId == customer.id }
            val orderIds = customerOrders.mapTo(mutableSetOf()) { it.id }
            val customerGarments = garments.filter { it.orderId in orderIds }
            val customerPayments = payments.filter { it.orderId in orderIds }
            CustomerPerformanceSummary(
                customerId = customer.id,
                customerName = customer.fullName,
                phone = customer.phone,
                orderCount = customerOrders.size,
                garmentCount = customerGarments.size,
                deliveredGarmentCount = customerGarments.count { GarmentWorkflowStages.isDelivered(it.stage) },
                readyGarmentCount = customerGarments.count { it.stage == GarmentWorkflowStages.READY_FOR_DELIVERY },
                totalWageToman = safeSum(customerOrders.map { it.wageToman }),
                totalPaidToman = safeSum(customerPayments.map { it.amountToman })
            )
        }
    }
}
