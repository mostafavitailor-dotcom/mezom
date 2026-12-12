package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GarmentWorkflowStagesTest {
    @Test fun exposesNineMilestonesInOrder() {
        assertEquals(
            listOf(
                "اندازه گیری", "دریافت پارچه", "الگو سازی", "برش پارچه",
                "پرو اول", "پرو دوم", "پرو سوم", "آماده تحویل", "تحویل شد"
            ),
            GarmentWorkflowStages.ordered
        )
    }

    @Test fun finalStageRecognizesNewAndLegacyLabels() {
        assertTrue(GarmentWorkflowStages.isDelivered(GarmentWorkflowStages.DELIVERED))
        assertTrue(GarmentWorkflowStages.isDelivered("تحویل‌شده"))
    }

    @Test fun readyForDeliveryIsNotTheSecondFitting() {
        assertEquals("آماده تحویل", GarmentWorkflowStages.READY_FOR_DELIVERY)
        assertTrue(GarmentWorkflowStages.indexOf(GarmentWorkflowStages.READY_FOR_DELIVERY) == 7)
    }
}
