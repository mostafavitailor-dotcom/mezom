package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Test

class StageHistoryCalculatorTest {
    @Test fun countsCurrentMilestonesByPeriod() {
        val events = listOf(
            GarmentStageHistory(1, 10, "—", GarmentWorkflowStages.MEASUREMENT, 100),
            GarmentStageHistory(2, 10, GarmentWorkflowStages.MEASUREMENT, GarmentWorkflowStages.PATTERN_MAKING, 200),
            GarmentStageHistory(3, 10, GarmentWorkflowStages.PATTERN_MAKING, GarmentWorkflowStages.FABRIC_CUTTING, 300),
            GarmentStageHistory(4, 10, GarmentWorkflowStages.FABRIC_CUTTING, GarmentWorkflowStages.FIRST_FITTING, 400),
            GarmentStageHistory(5, 11, GarmentWorkflowStages.FIRST_FITTING, GarmentWorkflowStages.SECOND_FITTING, 1_100),
            GarmentStageHistory(6, 11, GarmentWorkflowStages.SECOND_FITTING, GarmentWorkflowStages.THIRD_FITTING, 1_200),
            GarmentStageHistory(7, 11, GarmentWorkflowStages.THIRD_FITTING, GarmentWorkflowStages.READY_FOR_DELIVERY, 1_300),
            GarmentStageHistory(8, 11, GarmentWorkflowStages.READY_FOR_DELIVERY, GarmentWorkflowStages.DELIVERED, 1_400)
        )
        val result = StageHistoryCalculator.byPeriod(events) { if (it < 1_000) "1405/09" else "1405/10" }
        val first = result.first { it.period == "1405/09" }
        assertEquals(1, first.measurementAndFabricCount)
        assertEquals(1, first.sewingCount)
        assertEquals(1, first.cutCount)
        assertEquals(1, first.firstFittingCount)
        val second = result.first { it.period == "1405/10" }
        assertEquals(1, second.fittingReadyCount)
        assertEquals(1, second.ironingReadyCount)
        assertEquals(1, second.deliveryReadyCount)
        assertEquals(1, second.deliveredCount)
        assertEquals(4, second.totalEvents)
    }

    @Test fun recognizesLegacyDeliveryLabels() {
        val events = listOf(
            GarmentStageHistory(1, 1, "ثبت", "برش‌خورده", 100),
            GarmentStageHistory(2, 1, "برش‌خورده", "در حال دوخت", 200),
            GarmentStageHistory(3, 1, "در حال دوخت", "آماده پرو", 300),
            GarmentStageHistory(4, 1, "آماده پرو", "آماده اتو", 400),
            GarmentStageHistory(5, 1, "آماده اتو", "آماده تحویل", 500),
            GarmentStageHistory(6, 1, "آماده تحویل", "تحویل‌شده", 600)
        )
        val summary = StageHistoryCalculator.byPeriod(events) { "1405/09" }.single()
        assertEquals(1, summary.cutCount)
        assertEquals(1, summary.sewingCount)
        assertEquals(1, summary.fittingReadyCount)
        assertEquals(1, summary.ironingReadyCount)
        assertEquals(1, summary.deliveryReadyCount)
        assertEquals(1, summary.deliveredCount)
    }
}
