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
