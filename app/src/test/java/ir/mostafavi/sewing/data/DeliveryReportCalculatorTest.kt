package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DeliveryReportCalculatorTest {
    private val monthOf: (Long) -> String = { timestamp -> if (timestamp < 200L) "1405/01" else "1405/02" }

    @Test fun orderWageIsCountedOnceInMonthItsLastGarmentWasDelivered() {
        val orders = listOf(SewingOrder(id = 1, customerId = 1, title = "سفارش چندلباس", wageToman = 8_000_000))
        val garments = listOf(
            Garment(id = 1, orderId = 1, garmentName = "مانتو", stage = "تحویل‌شده", deliveredAtMillis = 100L),
            Garment(id = 2, orderId = 1, garmentName = "شلوار", stage = "تحویل‌شده", deliveredAtMillis = 250L)
        )
        val result = DeliveryReportCalculator.build(orders, garments, monthOf).associateBy { it.month }
        assertEquals(1, result.getValue("1405/01").deliveredGarmentCount)
        assertEquals(0, result.getValue("1405/01").completedOrderCount)
        assertEquals(1, result.getValue("1405/02").deliveredGarmentCount)
        assertEquals(1, result.getValue("1405/02").completedOrderCount)
        assertEquals(8_000_000L, result.getValue("1405/02").completedOrderWageToman)
    }

    @Test fun incompleteAndLegacyUndatedOrdersAreNotCountedAsCompleted() {
        val orders = listOf(
            SewingOrder(id = 1, customerId = 1, title = "ناتمام", wageToman = 4_000_000),
            SewingOrder(id = 2, customerId = 1, title = "قدیمی", wageToman = 5_000_000)
        )
        val garments = listOf(
            Garment(id = 1, orderId = 1, garmentName = "کت", stage = "آماده تحویل", deliveredAtMillis = null),
            Garment(id = 2, orderId = 2, garmentName = "مانتو", stage = "تحویل‌شده", deliveredAtMillis = null)
        )
        assertEquals(emptyList<MonthlyDeliverySummary>(), DeliveryReportCalculator.build(orders, garments, monthOf))
    }

    @Test fun monthlyDeliveredWagesSaturateInsteadOfOverflowing() {
        val orders = listOf(
            SewingOrder(id = 1, customerId = 1, title = "اول", wageToman = Long.MAX_VALUE),
            SewingOrder(id = 2, customerId = 1, title = "دوم", wageToman = 10L)
        )
        val garments = listOf(
            Garment(id = 1, orderId = 1, garmentName = "مانتو", stage = "تحویل‌شده", deliveredAtMillis = 100L),
            Garment(id = 2, orderId = 2, garmentName = "شلوار", stage = "تحویل‌شده", deliveredAtMillis = 150L)
        )

        val summary = DeliveryReportCalculator.build(orders, garments, monthOf).single()

        assertEquals(2, summary.completedOrderCount)
        assertEquals(Long.MAX_VALUE, summary.completedOrderWageToman)
    }

    @Test fun orderWithoutGarmentsDoesNotBecomeCompleted() {
        val order = SewingOrder(id = 9, customerId = 1, title = "بدون لباس", wageToman = 7_000_000)
        assertEquals(emptyList<MonthlyDeliverySummary>(), DeliveryReportCalculator.build(listOf(order), emptyList(), monthOf))
    }
}
