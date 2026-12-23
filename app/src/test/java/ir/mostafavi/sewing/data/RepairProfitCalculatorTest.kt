package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RepairProfitCalculatorTest {
    @Test fun calculatesBalanceCostsAndProfit() {
        val repair = RepairOrder(id = 3, customerId = 1, garmentName = "شلوار", priceToman = 500_000)
        val payments = listOf(RepairPayment(repairOrderId = 3, amountToman = 200_000, paymentDateJalali = "1405/01/01"))
        val expenses = listOf(
            RepairExpense(repairOrderId = 3, title = "زیپ", amountToman = 50_000, expenseDateJalali = "1405/01/01"),
            RepairExpense(repairOrderId = 3, title = "نخ", amountToman = 20_000, expenseDateJalali = "1405/01/01")
        )
        val result = RepairProfitCalculator.summarize(repair, payments, expenses)
        assertEquals(300_000L, result.balanceDue)
        assertEquals(0L, result.overpaid)
        assertEquals(70_000L, result.directCosts)
        assertEquals(430_000L, result.estimatedProfit)
        assertEquals(130_000L, result.cashAfterDirectCosts)
    }

    @Test fun excludesPaymentsAndExpensesFromOtherRepairs() {
        val repair = RepairOrder(id = 10, customerId = 1, garmentName = "مانتو", priceToman = 1_000)
        val payments = listOf(
            RepairPayment(repairOrderId = 10, amountToman = 200, paymentDateJalali = "1405/01/01"),
            RepairPayment(repairOrderId = 11, amountToman = 900_000, paymentDateJalali = "1405/01/01")
        )
        val expenses = listOf(
            RepairExpense(repairOrderId = 10, title = "زیپ", amountToman = 100, expenseDateJalali = "1405/01/01"),
            RepairExpense(repairOrderId = 11, title = "پارچه", amountToman = 800_000, expenseDateJalali = "1405/01/01")
        )

        val result = RepairProfitCalculator.summarize(repair, payments, expenses)

        assertEquals(200L, result.received)
        assertEquals(100L, result.directCosts)
        assertEquals(800L, result.balanceDue)
        assertEquals(900L, result.estimatedProfit)
    }

    @Test fun handlesOverpaymentAndLargeExpenseTotalsSafely() {
        val repair = RepairOrder(id = 4, customerId = 1, garmentName = "مانتو", priceToman = 100)
        val payments = listOf(RepairPayment(repairOrderId = 4, amountToman = 150, paymentDateJalali = "1405/01/01"))
        val expenses = listOf(
            RepairExpense(repairOrderId = 4, title = "الف", amountToman = Long.MAX_VALUE, expenseDateJalali = "1405/01/01"),
            RepairExpense(repairOrderId = 4, title = "ب", amountToman = 20, expenseDateJalali = "1405/01/01")
        )
        val result = RepairProfitCalculator.summarize(repair, payments, expenses)
        assertEquals(0L, result.balanceDue)
        assertEquals(50L, result.overpaid)
        assertEquals(Long.MAX_VALUE, result.directCosts)
    }
}
