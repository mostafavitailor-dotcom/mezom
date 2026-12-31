package ir.mostafavi.sewing.data

/** Monthly delivery facts. Wages are counted once per fully delivered order. */
data class MonthlyDeliverySummary(
    val month: String,
    val deliveredGarmentCount: Int,
    val completedOrderCount: Int,
    val completedOrderWageToman: Long
)

object DeliveryReportCalculator {
    private fun safeAdd(left: Long, right: Long): Long = when {
        right > 0L && left > Long.MAX_VALUE - right -> Long.MAX_VALUE
        right < 0L && left < Long.MIN_VALUE - right -> Long.MIN_VALUE
        else -> left + right
    }

    /**
     * Uses only actual delivery timestamps. Legacy garments (timestamp == null) are intentionally
     * excluded from dated reporting because their historical delivery month cannot be inferred.
     * An order's wage is counted once, in the month its final garment was delivered, and only if
     * every currently recorded garment is delivered with a known timestamp.
     */
    fun build(
        orders: List<SewingOrder>,
        garments: List<Garment>,
        monthOf: (Long) -> String
    ): List<MonthlyDeliverySummary> {
        data class MutableMonth(
            var garments: Int = 0,
            var completedOrders: Int = 0,
            var wage: Long = 0
        )
        val totals = linkedMapOf<String, MutableMonth>()

        garments.asSequence()
            .filter { GarmentWorkflowStages.isDelivered(it.stage) && it.deliveredAtMillis != null }
            .forEach { garment ->
                val month = monthOf(requireNotNull(garment.deliveredAtMillis))
                totals.getOrPut(month) { MutableMonth() }.garments++
            }

        orders.forEach { order ->
            val orderGarments = garments.filter { it.orderId == order.id }
            if (orderGarments.isEmpty()) return@forEach
            if (orderGarments.any { !GarmentWorkflowStages.isDelivered(it.stage) || it.deliveredAtMillis == null }) return@forEach
            val finalDelivery = orderGarments.maxOf { requireNotNull(it.deliveredAtMillis) }
            val month = monthOf(finalDelivery)
            totals.getOrPut(month) { MutableMonth() }.apply {
                completedOrders++
                wage = safeAdd(wage, order.wageToman)
            }
        }

        return totals.map { (month, value) ->
            MonthlyDeliverySummary(month, value.garments, value.completedOrders, value.wage)
        }.sortedByDescending { it.month }
    }
}
