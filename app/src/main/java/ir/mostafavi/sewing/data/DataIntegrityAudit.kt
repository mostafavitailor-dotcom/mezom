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
        expenses: List<Expense> = emptyList(),
        repairs: List<RepairOrder> = emptyList(),
        repairPayments: List<RepairPayment> = emptyList(),
        repairExpenses: List<RepairExpense> = emptyList(),
        stageHistory: List<GarmentStageHistory> = emptyList(),
        orderSnapshots: List<OrderMeasurementSnapshot> = emptyList(),
        corrections: List<GarmentCorrection> = emptyList(),
        paymentHistory: List<PaymentHistory> = emptyList(),
        repairPaymentHistory: List<RepairPaymentHistory> = emptyList(),
        stageChecks: List<GarmentStageCheck> = emptyList()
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

        val garmentIds = garments.mapTo(mutableSetOf()) { it.id }
        repairs.forEach { repair ->
            if (repair.customerId !in customerIds) issues += issue(
                "repair_customer_missing", AuditSeverity.ERROR, "مشتری مرتبط با تعمیر پیدا نشد.", "تعمیر", repair.id
            )
            if (repair.priceToman < 0) issues += issue(
                "negative_repair_price", AuditSeverity.ERROR, "اجرت تعمیر منفی ثبت شده است.", "تعمیر", repair.id
            )
            if (repair.dueDateJalali.isNotBlank() && JalaliDate.normalize(repair.dueDateJalali) == null) issues += issue(
                "invalid_repair_due_date", AuditSeverity.WARNING, "موعد تعمیر، تاریخ شمسی معتبر نیست.", "تعمیر", repair.id
            )
        }
        val repairIds = repairs.mapTo(mutableSetOf()) { it.id }
        repairPayments.forEach { payment ->
            if (payment.repairOrderId !in repairIds) issues += issue(
                "repair_payment_missing_order", AuditSeverity.ERROR, "تعمیر مرتبط با این پرداخت پیدا نشد.", "پرداخت تعمیر", payment.id
            )
            if (payment.amountToman <= 0) issues += issue(
                "invalid_repair_payment_amount", AuditSeverity.ERROR, "مبلغ پرداخت تعمیر باید بیشتر از صفر باشد.", "پرداخت تعمیر", payment.id
            )
        }
        repairExpenses.forEach { expense ->
            if (expense.repairOrderId !in repairIds) issues += issue(
                "repair_expense_missing_order", AuditSeverity.ERROR, "تعمیر مرتبط با این هزینه پیدا نشد.", "هزینه تعمیر", expense.id
            )
            if (expense.amountToman <= 0) issues += issue(
                "invalid_repair_expense_amount", AuditSeverity.ERROR, "مبلغ هزینه تعمیر باید بیشتر از صفر باشد.", "هزینه تعمیر", expense.id
            )
        }
        stageHistory.filter { it.garmentId !in garmentIds }.forEach {
            issues += issue("stage_history_garment_missing", AuditSeverity.ERROR, "لباس مرتبط با تاریخچه مرحله پیدا نشد.", "تاریخچه مرحله", it.id)
        }
        orderSnapshots.forEach { snapshot ->
            if (snapshot.orderId !in orderById) issues += issue(
                "measurement_snapshot_order_missing", AuditSeverity.ERROR, "سفارش مرتبط با نسخه اندازه‌گیری پیدا نشد.", "نسخه اندازه‌گیری", snapshot.id
            )
            if (snapshot.garmentId != null && snapshot.garmentId !in garmentIds) issues += issue(
                "measurement_snapshot_garment_missing", AuditSeverity.WARNING, "لباس مرتبط با نسخه اندازه‌گیری پیدا نشد.", "نسخه اندازه‌گیری", snapshot.id
            )
        }
        corrections.filter { it.garmentId !in garmentIds }.forEach {
            issues += issue("correction_garment_missing", AuditSeverity.ERROR, "لباس مرتبط با اصلاح پیدا نشد.", "اصلاح لباس", it.id)
        }
        stageChecks.filter { it.garmentId !in garmentIds }.forEach {
            issues += issue("stage_check_garment_missing", AuditSeverity.ERROR, "لباس مرتبط با وضعیت مرحله پیدا نشد.", "وضعیت مرحله", it.id)
        }
        // Payment histories intentionally may reference deleted payments: they are audit records.
        paymentHistory.filter { it.orderId !in orderById }.forEach {
            issues += issue("payment_history_order_missing", AuditSeverity.WARNING, "سفارش مرتبط با تاریخچه پرداخت پیدا نشد.", "تاریخچه پرداخت", it.id)
        }
        repairPaymentHistory.filter { it.repairOrderId !in repairIds }.forEach {
            issues += issue("repair_payment_history_order_missing", AuditSeverity.WARNING, "تعمیر مرتبط با تاریخچه پرداخت پیدا نشد.", "تاریخچه پرداخت تعمیر", it.id)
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
