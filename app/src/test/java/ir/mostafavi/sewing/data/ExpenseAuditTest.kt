package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseAuditTest {
    @Test fun flagsInvalidExpenseAmountAndDateWithoutChangingRecords() {
        val expense = Expense(id = 9, title = "هزینه نامعتبر", amountToman = 0, expenseDateJalali = "1405/13/01")
        val issues = DataIntegrityAudit.inspect(emptyList(), emptyList(), emptyList(), emptyList(), listOf(expense))
        assertEquals(2, issues.size)
        assertTrue(issues.any { it.code == "invalid_expense_amount" })
        assertTrue(issues.any { it.code == "invalid_expense_date" })
    }
}
