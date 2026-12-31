package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ExpenseCalculatorTest {
    @Test fun groupsOnlyValidJalaliExpenseDatesByMonth() {
        val rows = listOf(
            Expense(id = 1, title = "اجاره", amountToman = 4_000, expenseDateJalali = "1405/01/02", category = "اجاره"),
            Expense(id = 2, title = "برق", amountToman = 1_000, expenseDateJalali = "۱۴۰۵/۰۱/۲۰", category = "قبوض"),
            Expense(id = 3, title = "نامعتبر", amountToman = 9_000, expenseDateJalali = "1405/13/01")
        )
        assertEquals(mapOf("1405/01" to 5_000L), ExpenseCalculator.byMonth(rows))
    }

    @Test fun netCashSubtractsExpensesFromRecordedPayments() {
        val payments = listOf(Payment(id = 1, orderId = 1, amountToman = 15_000, paymentDateJalali = "1405/01/01"))
        val expenses = listOf(Expense(id = 1, title = "اجاره", amountToman = 4_000, expenseDateJalali = "1405/01/02"))
        assertEquals(11_000L, ExpenseCalculator.netCashAfterExpenses(payments, expenses))
    }

    @Test fun categorySummaryKeepsCategoriesSeparate() {
        val rows = listOf(
            Expense(id = 1, title = "اجاره", amountToman = 10, expenseDateJalali = "1405/01/01", category = "اجاره"),
            Expense(id = 2, title = "اجاره", amountToman = 20, expenseDateJalali = "1405/01/02", category = "اجاره"),
            Expense(id = 3, title = "نخ", amountToman = 5, expenseDateJalali = "1405/01/03", category = "لوازم")
        )
        assertEquals(mapOf("اجاره" to 30L, "لوازم" to 5L), ExpenseCalculator.byCategory(rows))
    }
    @Test fun fixedAndVariableExpensesAreSeparated() {
        val rows = listOf(
            Expense(id = 1, title = "اجاره", amountToman = 8_000, expenseDateJalali = "1405/01/01", expenseType = ExpenseCalculator.FIXED),
            Expense(id = 2, title = "نخ", amountToman = 2_000, expenseDateJalali = "1405/01/02", expenseType = ExpenseCalculator.VARIABLE)
        )
        assertEquals(8_000L, ExpenseCalculator.totalByType(rows, ExpenseCalculator.FIXED))
        assertEquals(2_000L, ExpenseCalculator.totalByType(rows, ExpenseCalculator.VARIABLE))
    }

    @Test fun financialTotalsSaturateInsteadOfWrappingOnOverflow() {
        val expenses = listOf(
            Expense(id = 1, title = "اول", amountToman = Long.MAX_VALUE, expenseDateJalali = "1405/01/01", category = "سایر", expenseType = ExpenseCalculator.FIXED),
            Expense(id = 2, title = "دوم", amountToman = 1L, expenseDateJalali = "1405/01/02", category = "سایر", expenseType = ExpenseCalculator.FIXED)
        )
        val payments = listOf(
            Payment(id = 1, orderId = 1, amountToman = Long.MAX_VALUE, paymentDateJalali = "1405/01/01"),
            Payment(id = 2, orderId = 1, amountToman = 1L, paymentDateJalali = "1405/01/02")
        )

        assertEquals(Long.MAX_VALUE, ExpenseCalculator.total(expenses))
        assertEquals(Long.MAX_VALUE, ExpenseCalculator.totalByType(expenses, ExpenseCalculator.FIXED))
        assertEquals(Long.MAX_VALUE, ExpenseCalculator.byMonth(expenses).getValue("1405/01"))
        assertEquals(Long.MAX_VALUE, ExpenseCalculator.byCategory(expenses).getValue("سایر"))

        val monthly = ExpenseCalculator.monthlyCashSummary(payments, expenses).single()
        assertEquals(Long.MAX_VALUE, monthly.received)
        assertEquals(Long.MAX_VALUE, monthly.fixedExpenses)
        assertEquals(0L, monthly.netCash)
    }

    @Test fun monthlyCashSummaryIncludesRepairReceiptsExpensesAndPayroll() {
        val rows = ExpenseCalculator.monthlyCashSummary(
            payments = listOf(Payment(orderId = 1, amountToman = 1_000, paymentDateJalali = "1405/01/03")),
            expenses = listOf(
                Expense(title = "اجاره", expenseType = ExpenseCalculator.FIXED, amountToman = 100, expenseDateJalali = "1405/01/04"),
                Expense(title = "لوازم", expenseType = ExpenseCalculator.VARIABLE, amountToman = 200, expenseDateJalali = "1405/01/04")
            ),
            repairPayments = listOf(RepairPayment(repairOrderId = 2, amountToman = 300, paymentDateJalali = "1405/01/05")),
            repairExpenses = listOf(RepairExpense(repairOrderId = 2, title = "زیپ", amountToman = 50, expenseDateJalali = "1405/01/06")),
            staffPayments = listOf(StaffPayment(staffId = 3, amountToman = 75, paymentDateJalali = "1405/01/07"))
        ).single()

        assertEquals(1_000L, rows.received)
        assertEquals(300L, rows.repairReceived)
        assertEquals(100L, rows.fixedExpenses)
        assertEquals(200L, rows.variableExpenses)
        assertEquals(50L, rows.repairExpenses)
        assertEquals(75L, rows.payrollExpenses)
        assertEquals(425L, rows.totalExpenses)
        assertEquals(1_300L, rows.totalReceived)
        assertEquals(875L, rows.netCash)
    }

    @Test fun monthlyCashSummaryIncludesMonthsWithOnlyRepairOrPayrollActivity() {
        val rows = ExpenseCalculator.monthlyCashSummary(
            payments = emptyList(),
            expenses = emptyList(),
            repairPayments = listOf(RepairPayment(repairOrderId = 2, amountToman = 400, paymentDateJalali = "1405/02/01")),
            staffPayments = listOf(StaffPayment(staffId = 3, amountToman = 100, paymentDateJalali = "1405/03/01"))
        )
        assertEquals(listOf("1405/03", "1405/02"), rows.map { it.month })
        assertEquals(-100L, rows[0].netCash)
        assertEquals(400L, rows[1].netCash)
    }

    @Test fun monthlyCashSummaryCombinesReceiptsAndBothExpenseTypesByJalaliMonth() {
        val payments = listOf(
            Payment(id = 1, orderId = 1, amountToman = 20_000, paymentDateJalali = "1405/01/04"),
            Payment(id = 2, orderId = 1, amountToman = 5_000, paymentDateJalali = "1405/02/04")
        )
        val expenses = listOf(
            Expense(id = 1, title = "اجاره", amountToman = 7_000, expenseDateJalali = "1405/01/01", expenseType = ExpenseCalculator.FIXED),
            Expense(id = 2, title = "نخ", amountToman = 3_000, expenseDateJalali = "1405/01/02", expenseType = ExpenseCalculator.VARIABLE)
        )
        val rows = ExpenseCalculator.monthlyCashSummary(payments, expenses).associateBy { it.month }
        assertEquals(10_000L, rows.getValue("1405/01").totalExpenses)
        assertEquals(10_000L, rows.getValue("1405/01").netCash)
        assertEquals(5_000L, rows.getValue("1405/02").netCash)
    }

}
