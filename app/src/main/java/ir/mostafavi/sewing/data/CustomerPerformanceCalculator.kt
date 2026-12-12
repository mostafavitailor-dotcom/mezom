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
    val balanceToman: Long get() = totalWageToman - totalPaidToman
}

object CustomerPerformanceCalculator {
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
                totalWageToman = customerOrders.sumOf { it.wageToman },
                totalPaidToman = customerPayments.sumOf { it.amountToman }
            )
        }
    }
}
