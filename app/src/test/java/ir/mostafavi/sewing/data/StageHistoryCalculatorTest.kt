package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Test

class StageHistoryCalculatorTest {
    @Test fun countsRecordedTransitionsByPeriodAndDoesNotInferMissingHistory() {
        val events = listOf(
            GarmentStageHistory(1, 10, "ثبت‌شده", "برش‌خورده", 100),
            GarmentStageHistory(2, 10, "برش‌خورده", "در حال دوخت", 200),
            GarmentStageHistory(3, 11, "آماده اتو", "تحویل‌شده", 300),
            GarmentStageHistory(4, 12, "ثبت‌شده", "آماده پرو", 1_100)
        )
        val result = StageHistoryCalculator.byPeriod(events) { if (it < 1_000) "1405/09" else "1405/10" }
        assertEquals(2, result.size)
        assertEquals("1405/10", result[0].period)
        assertEquals(1, result[0].fittingReadyCount)
        assertEquals(1, result[0].totalEvents)
        assertEquals("1405/09", result[1].period)
        assertEquals(1, result[1].cutCount)
        assertEquals(1, result[1].sewingCount)
        assertEquals(1, result[1].deliveredCount)
        assertEquals(3, result[1].totalEvents)
    }
    @Test fun countsTheFourAtelierMilestonesAndRecognizesLegacyDelivery() {
        val events = listOf(
            GarmentStageHistory(1, 1, "—", GarmentWorkflowStages.MEASUREMENT_AND_FABRIC, 100),
            GarmentStageHistory(2, 1, GarmentWorkflowStages.MEASUREMENT_AND_FABRIC, GarmentWorkflowStages.FIRST_FITTING, 200),
            GarmentStageHistory(3, 1, GarmentWorkflowStages.FIRST_FITTING, GarmentWorkflowStages.SECOND_FITTING, 300),
            GarmentStageHistory(4, 1, GarmentWorkflowStages.SECOND_FITTING, GarmentWorkflowStages.DELIVERED, 400),
            GarmentStageHistory(5, 2, "آماده تحویل", "تحویل‌شده", 500)
        )
        val summary = StageHistoryCalculator.byPeriod(events) { "1405/09" }.single()
        assertEquals(1, summary.measurementAndFabricCount)
        assertEquals(1, summary.firstFittingCount)
        assertEquals(1, summary.deliveryReadyCount)
        assertEquals(2, summary.deliveredCount)
    }

}
