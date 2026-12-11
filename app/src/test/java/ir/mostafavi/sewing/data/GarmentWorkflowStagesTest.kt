package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GarmentWorkflowStagesTest {
    @Test fun exposesTheFourAtelierMilestonesInOrder() {
        assertEquals(
            listOf("اندازه‌گیری و تحویل پارچه", "پرو اول", "پرو دوم", "تحویل لباس"),
            GarmentWorkflowStages.ordered
        )
    }

    @Test fun finalStageRecognizesNewAndLegacyLabels() {
        assertTrue(GarmentWorkflowStages.isDelivered(GarmentWorkflowStages.DELIVERED))
        assertTrue(GarmentWorkflowStages.isDelivered("تحویل‌شده"))
    }
}
