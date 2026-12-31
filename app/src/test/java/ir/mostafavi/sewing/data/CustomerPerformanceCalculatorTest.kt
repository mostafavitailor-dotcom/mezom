package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CustomerPerformanceCalculatorTest {
    @Test fun aggregatesOrdersGarmentsAndPaymentsPerCustomer() {
        val customers = listOf(
            Customer(id = 1, fullName = "مریم", phone = "0912"),
            Customer(id = 2, fullName = "سارا", phone = "0935")
        )
        val orders = listOf(
            SewingOrder(id = 10, customerId = 1, title = "مانتو", wageToman = 5_000_000),
            SewingOrder(id = 11, customerId = 1, title = "شلوار", wageToman = 2_000_000),
            SewingOrder(id = 12, customerId = 2, title = "کت", wageToman = 3_000_000)
        )
        val garments = listOf(
            Garment(id = 20, orderId = 10, garmentName = "مانتو", stage = "تحویل‌شده"),
            Garment(id = 21, orderId = 10, garmentName = "شلوار", stage = "آماده تحویل"),
            Garment(id = 22, orderId = 12, garmentName = "کت", stage = "در حال دوخت")
        )
        val payments = listOf(
            Payment(id = 30, orderId = 10, amountToman = 2_000_000, paymentDateJalali = "1405/01/01"),
            Payment(id = 31, orderId = 11, amountToman = 1_000_000, paymentDateJalali = "1405/01/02"),
            Payment(id = 32, orderId = 12, amountToman = 3_500_000, paymentDateJalali = "1405/01/03")
        )

        val result = CustomerPerformanceCalculator.build(customers, orders, garments, payments).associateBy { it.customerId }
        val maryam = result.getValue(1)
        assertEquals(2, maryam.orderCount)
        assertEquals(2, maryam.garmentCount)
        assertEquals(1, maryam.deliveredGarmentCount)
        assertEquals(1, maryam.readyGarmentCount)
        assertEquals(7_000_000L, maryam.totalWageToman)
        assertEquals(3_000_000L, maryam.totalPaidToman)
        assertEquals(4_000_000L, maryam.balanceToman)

        val sara = result.getValue(2)
        assertEquals(1, sara.orderCount)
        assertEquals(3_000_000L, sara.totalWageToman)
        assertEquals(3_500_000L, sara.totalPaidToman)
        assertEquals(-500_000L, sara.balanceToman)
    }

    @Test fun customerFinancialTotalsDoNotWrapOnOverflow() {
        val customer = Customer(id = 9, fullName = "مشتری")
        val orders = listOf(
            SewingOrder(id = 90, customerId = 9, title = "اول", wageToman = Long.MAX_VALUE),
            SewingOrder(id = 91, customerId = 9, title = "دوم", wageToman = 1L)
        )
        val payments = listOf(
            Payment(id = 90, orderId = 90, amountToman = Long.MAX_VALUE, paymentDateJalali = "1405/01/01"),
            Payment(id = 91, orderId = 90, amountToman = 1L, paymentDateJalali = "1405/01/02")
        )

        val summary = CustomerPerformanceCalculator.build(listOf(customer), orders, emptyList(), payments).single()

        assertEquals(Long.MAX_VALUE, summary.totalWageToman)
        assertEquals(Long.MAX_VALUE, summary.totalPaidToman)
        assertEquals(0L, summary.balanceToman)
    }

    @Test fun includesCustomersWithoutOrdersWithZeroTotals() {
        val customer = Customer(id = 7, fullName = "مشتری جدید")
        val summary = CustomerPerformanceCalculator.build(listOf(customer), emptyList(), emptyList(), emptyList()).single()
        assertEquals(0, summary.orderCount)
        assertEquals(0, summary.garmentCount)
        assertEquals(0L, summary.totalWageToman)
        assertEquals(0L, summary.totalPaidToman)
        assertEquals(0L, summary.balanceToman)
    }
}
