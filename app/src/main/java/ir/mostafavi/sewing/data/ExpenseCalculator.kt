package ir.mostafavi.sewing.data

/** Pure summaries for recorded workshop expenses and dated cash movements. */
object ExpenseCalculator {
    const val FIXED = "ثابت"
    const val VARIABLE = "متغیر"

    data class MonthlyCashSummary(
        val month: String,
        val received: Long,
        val fixedExpenses: Long,
        val variableExpenses: Long,
        val repairReceived: Long = 0L,
        val repairExpenses: Long = 0L,
        val payrollExpenses: Long = 0L
    ) {
        val totalExpenses: Long get() = fixedExpenses + variableExpenses + repairExpenses + payrollExpenses
        val totalReceived: Long get() = received + repairReceived
        val netCash: Long get() = totalReceived - totalExpenses
    }

    fun total(expenses: List<Expense>): Long = expenses.sumOf { it.amountToman }

    fun totalByType(expenses: List<Expense>, type: String): Long =
        expenses.filter { normalizeType(it.expenseType) == type }.sumOf { it.amountToman }

    fun normalizeType(type: String): String = if (type == FIXED) FIXED else VARIABLE

    fun byMonth(expenses: List<Expense>): Map<String, Long> = expenses
        .mapNotNull { expense -> JalaliDate.normalize(expense.expenseDateJalali)?.let { it.substring(0, 7) to expense.amountToman } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, amounts) -> amounts.sum() }

    fun byCategory(expenses: List<Expense>): Map<String, Long> = expenses
        .groupBy { it.category.ifBlank { "سایر" } }
        .mapValues { (_, rows) -> rows.sumOf { it.amountToman } }

    fun monthlyCashSummary(
        payments: List<Payment>,
        expenses: List<Expense>,
        repairPayments: List<RepairPayment> = emptyList(),
        repairExpenses: List<RepairExpense> = emptyList(),
        staffPayments: List<StaffPayment> = emptyList()
    ): List<MonthlyCashSummary> {
        fun aggregate(rows: List<Pair<String, Long>>): Map<String, Long> =
            rows.groupBy({ it.first }, { it.second }).mapValues { (_, amounts) -> amounts.sum() }
        fun monthAmount(date: String, amount: Long): Pair<String, Long>? =
            JalaliDate.normalize(date)?.let { it.substring(0, 7) to amount }

        val receivedByMonth = aggregate(payments.mapNotNull { monthAmount(it.paymentDateJalali, it.amountToman) })
        val repairReceivedByMonth = aggregate(repairPayments.mapNotNull { monthAmount(it.paymentDateJalali, it.amountToman) })
        val fixedByMonth = aggregate(expenses.filter { normalizeType(it.expenseType) == FIXED }
            .mapNotNull { monthAmount(it.expenseDateJalali, it.amountToman) })
        val variableByMonth = aggregate(expenses.filter { normalizeType(it.expenseType) == VARIABLE }
            .mapNotNull { monthAmount(it.expenseDateJalali, it.amountToman) })
        val repairExpensesByMonth = aggregate(repairExpenses.mapNotNull { monthAmount(it.expenseDateJalali, it.amountToman) })
        val payrollByMonth = aggregate(staffPayments.mapNotNull { monthAmount(it.paymentDateJalali, it.amountToman) })

        val months = receivedByMonth.keys + repairReceivedByMonth.keys + fixedByMonth.keys +
            variableByMonth.keys + repairExpensesByMonth.keys + payrollByMonth.keys
        return months.sortedDescending().map { month ->
            MonthlyCashSummary(
                month = month,
                received = receivedByMonth[month] ?: 0L,
                fixedExpenses = fixedByMonth[month] ?: 0L,
                variableExpenses = variableByMonth[month] ?: 0L,
                repairReceived = repairReceivedByMonth[month] ?: 0L,
                repairExpenses = repairExpensesByMonth[month] ?: 0L,
                payrollExpenses = payrollByMonth[month] ?: 0L
            )
        }
    }

    fun netCashAfterExpenses(payments: List<Payment>, expenses: List<Expense>): Long =
        payments.sumOf { it.amountToman } - total(expenses)
}
