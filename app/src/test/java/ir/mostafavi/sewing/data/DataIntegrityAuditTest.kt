package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DataIntegrityAuditTest {
    @Test fun cleanRecordsProduceNoFindings() {
        val customers = listOf(Customer(id = 1, fullName = "مشتری", phone = "09120000000"))
        val orders = listOf(SewingOrder(id = 2, customerId = 1, title = "مانتو", dueDateJalali = "1405/01/15", wageToman = 2_000_000))
        val garments = listOf(Garment(id = 3, orderId = 2, garmentName = "مانتو"))
        val payments = listOf(Payment(id = 4, orderId = 2, amountToman = 500_000, paymentDateJalali = "1405/01/10"))

        assertTrue(DataIntegrityAudit.inspect(customers, orders, garments, payments).isEmpty())
    }

    @Test fun detectsOrphanRecordsAndInvalidValuesWithoutChangingInput() {
        val customers = listOf(Customer(id = 1, fullName = "مشتری", phone = "09120000000"))
        val orders = listOf(SewingOrder(id = 2, customerId = 99, title = "", dueDateJalali = "1404/12/30", wageToman = -1))
        val garments = listOf(Garment(id = 3, orderId = 99, garmentName = ""))
        val payments = listOf(Payment(id = 4, orderId = 99, amountToman = 0, paymentDateJalali = "تاریخ نامعتبر"))

        val issues = DataIntegrityAudit.inspect(customers, orders, garments, payments)

        assertEquals(9, issues.size)
        assertTrue(issues.any { it.code == "order_customer_missing" })
        assertTrue(issues.any { it.code == "invalid_order_due_date" })
        assertTrue(issues.any { it.code == "garment_order_missing" })
        assertTrue(issues.any { it.code == "payment_order_missing" })
        assertTrue(issues.any { it.code == "invalid_payment_amount" })
        assertTrue(issues.any { it.code == "invalid_payment_date" })
        assertEquals(-1L, orders.single().wageToman)
    }

    @Test fun detectsDuplicatePhoneAcrossPersianAndLatinDigits() {
        val customers = listOf(
            Customer(id = 1, fullName = "اول", phone = "۰۹۱۲-۰۰۰-۰۰۰۰"),
            Customer(id = 2, fullName = "دوم", phone = "0912-000-0000")
        )
        val issues = DataIntegrityAudit.inspect(customers, emptyList(), emptyList(), emptyList())
        assertEquals(2, issues.count { it.code == "duplicate_customer_phone" })
        assertTrue(issues.all { it.severity == AuditSeverity.WARNING })
    }
}
