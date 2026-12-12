package ir.mostafavi.sewing.data

import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseCsvTest {
    @Test fun csvIncludesExpenseAsItsOwnRecordType() {
        val expense = Expense(id = 4, title = "خرید نخ", category = "لوازم خیاطی", amountToman = 250_000, expenseDateJalali = "1405/02/03", note = "نخ مشکی", expenseType = ExpenseCalculator.VARIABLE)
        val csv = CsvReport.build(emptyList(), emptyList(), emptyList(), emptyList(), listOf(expense))
        assertTrue(csv.contains("هزینه"))
        assertTrue(csv.contains("خرید نخ"))
        assertTrue(csv.contains("250000"))
        assertTrue(csv.contains("متغیر"))
    }
}
