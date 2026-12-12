package ir.mostafavi.sewing.data

/** Daily/monthly workshop activity calculated only from recorded stage-change events. */
data class StageActivitySummary(
    val period: String,
    val measurementAndFabricCount: Int,
    val firstFittingCount: Int,
    val cutCount: Int,
    val sewingCount: Int,
    val fittingReadyCount: Int,
    val ironingReadyCount: Int,
    val deliveryReadyCount: Int,
    val deliveredCount: Int,
    val totalEvents: Int
)

object StageHistoryCalculator {
    fun byPeriod(
        events: List<GarmentStageHistory>,
        periodOf: (Long) -> String
    ): List<StageActivitySummary> {
        return events.groupBy { periodOf(it.changedAtMillis) }
            .map { (period, rows) ->
                StageActivitySummary(
                    period = period,
                    measurementAndFabricCount = rows.count { it.toStage == GarmentWorkflowStages.MEASUREMENT_AND_FABRIC },
                    firstFittingCount = rows.count { it.toStage == GarmentWorkflowStages.FIRST_FITTING },
                    cutCount = rows.count { it.toStage == GarmentWorkflowStages.FABRIC_CUTTING || it.toStage == "برش‌خورده" },
                    sewingCount = rows.count { it.toStage == GarmentWorkflowStages.PATTERN_MAKING || it.toStage == "در حال دوخت" },
                    fittingReadyCount = rows.count { it.toStage == GarmentWorkflowStages.SECOND_FITTING || it.toStage == "آماده پرو" },
                    ironingReadyCount = rows.count { it.toStage == GarmentWorkflowStages.THIRD_FITTING || it.toStage == "آماده اتو" },
                    deliveryReadyCount = rows.count { it.toStage == GarmentWorkflowStages.READY_FOR_DELIVERY || it.toStage == "آماده تحویل" },
                    deliveredCount = rows.count { GarmentWorkflowStages.isDelivered(it.toStage) },
                    totalEvents = rows.size
                )
            }
            .sortedByDescending { it.period }
    }
}
