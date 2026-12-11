package ir.mostafavi.sewing.data

/** Read-only audit of cross-record consistency and common data-entry mistakes. */
enum class AuditSeverity { ERROR, WARNING }

data class DataIntegrityIssue(
    val code: String,
    val severity: AuditSeverity,
    val message: String,
    val recordType: String,
    val recordId: Long
)

object DataIntegrityAudit {
    fun inspect(
        customers: List<Customer>,
        orders: List<SewingOrder>,
        garments: List<Garment>,
        payments: List<Payment>,
        expenses: List<Expense> = emptyList()
    ): List<DataIntegrityIssue> {
        val issues = mutableListOf<DataIntegrityIssue>()
        val customerIds = customers.mapTo(mutableSetOf()) { it.id }
        val orderById = orders.associateBy { it.id }

        customers.filter { it.fullName.isBlank() }.forEach {
            issues += issue("customer_name_blank", AuditSeverity.ERROR, "نام مشتری خالی است.", "مشتری", it.id)
        }
        customers.filter { it.phone.isNotBlank() }
            .groupBy { normalizePhone(it.phone) }
            .filterKeys { it.isNotBlank() }
            .filterValues { it.size > 1 }
            .values.flatten().forEach {
                issues += issue("duplicate_customer_phone", AuditSeverity.WARNING, "شماره تماس این مشتری برای بیش از یک پرونده ثبت شده است؛ تطبیق دستی لازم است.", "مشتری", it.id)
            }

        orders.forEach { order ->
            if (order.customerId !in customerIds) {
                issues += issue("order_customer_missing", AuditSeverity.ERROR, "مشتری مرتبط با این سفارش پیدا نشد.", "سفارش", order.id)
            }
            if (order.title.isBlank()) {
                issues += issue("order_title_blank", AuditSeverity.ERROR, "عنوان سفارش خالی است.", "سفارش", order.id)
            }
            if (order.wageToman < 0) {
                issues += issue("negative_order_wage", AuditSeverity.ERROR, "اجرت سفارش منفی ثبت شده است.", "سفارش", order.id)
            }
            if (order.dueDateJalali.isNotBlank() && JalaliDate.normalize(order.dueDateJalali) == null) {
                issues += issue("invalid_order_due_date", AuditSeverity.WARNING, "موعد تحویل، تاریخ شمسی معتبر نیست.", "سفارش", order.id)
            }
        }

        garments.forEach { garment ->
            if (garment.orderId !in orderById) {
                issues += issue("garment_order_missing", AuditSeverity.ERROR, "سفارش مرتبط با این لباس پیدا نشد.", "لباس", garment.id)
            }
            if (garment.garmentName.isBlank()) {
                issues += issue("garment_name_blank", AuditSeverity.ERROR, "نام لباس خالی است.", "لباس", garment.id)
            }
        }

        expenses.forEach { expense ->
            if (expense.title.isBlank()) {
                issues += issue("expense_title_blank", AuditSeverity.ERROR, "عنوان هزینه خالی است.", "هزینه", expense.id)
            }
            if (expense.amountToman <= 0) {
                issues += issue("invalid_expense_amount", AuditSeverity.ERROR, "مبلغ هزینه باید بیشتر از صفر باشد.", "هزینه", expense.id)
            }
            if (expense.expenseType !in setOf(ExpenseCalculator.FIXED, ExpenseCalculator.VARIABLE)) {
                issues += issue("invalid_expense_type", AuditSeverity.WARNING, "نوع هزینه نامعتبر است؛ در گزارش به‌عنوان متغیر محاسبه می‌شود.", "هزینه", expense.id)
            }
            if (JalaliDate.normalize(expense.expenseDateJalali) == null) {
                issues += issue("invalid_expense_date", AuditSeverity.WARNING, "تاریخ هزینه، تاریخ شمسی معتبر نیست.", "هزینه", expense.id)
            }
        }

        payments.forEach { payment ->
            if (payment.orderId !in orderById) {
                issues += issue("payment_order_missing", AuditSeverity.ERROR, "سفارش مرتبط با این پرداخت پیدا نشد.", "پرداخت", payment.id)
            }
            if (payment.amountToman <= 0) {
                issues += issue("invalid_payment_amount", AuditSeverity.ERROR, "مبلغ پرداخت باید بیشتر از صفر باشد.", "پرداخت", payment.id)
            }
            if (JalaliDate.normalize(payment.paymentDateJalali) == null) {
                issues += issue("invalid_payment_date", AuditSeverity.WARNING, "تاریخ پرداخت، تاریخ شمسی معتبر نیست.", "پرداخت", payment.id)
            }
        }
        return issues.sortedWith(compareBy<DataIntegrityIssue> { it.severity.ordinal }.thenBy { it.recordType }.thenBy { it.recordId })
    }

    private fun normalizePhone(value: String): String = value
        .map { ch ->
            when (ch) {
                in '۰'..'۹' -> ('0'.code + ch.code - '۰'.code).toChar()
                in '٠'..'٩' -> ('0'.code + ch.code - '٠'.code).toChar()
                else -> ch
            }
        }.joinToString("").filter { it.isDigit() }

    private fun issue(code: String, severity: AuditSeverity, message: String, type: String, id: Long) =
        DataIntegrityIssue(code, severity, message, type, id)
}
