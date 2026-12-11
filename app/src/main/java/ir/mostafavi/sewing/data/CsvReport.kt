package ir.mostafavi.sewing.data

/** Creates a spreadsheet-friendly UTF-8 CSV without changing the database. */
object CsvReport {
    fun build(
        customers: List<Customer>,
        orders: List<SewingOrder>,
        garments: List<Garment>,
        payments: List<Payment>,
        expenses: List<Expense> = emptyList(),
        stageHistory: List<GarmentStageHistory> = emptyList(),
        repairs: List<RepairOrder> = emptyList(),
        repairPayments: List<RepairPayment> = emptyList(),
        repairExpenses: List<RepairExpense> = emptyList(),
        customerMeasurements: List<CustomerMeasurement> = emptyList()
    ): String = buildString {
        // UTF-8 BOM improves Persian text detection in desktop spreadsheet apps.
        append('\uFEFF')
        appendLine(listOf("نوع رکورد", "شناسه", "شناسه مرتبط", "نام/عنوان", "تاریخ", "مبلغ (تومان)", "وضعیت", "توضیحات").joinToString(",") { cell(it) })
        customers.forEach { c ->
            appendLine(row("مشتری", c.id, "", c.fullName, "", "", c.phone, c.notes))
        }
        orders.forEach { o ->
            appendLine(row("سفارش", o.id, o.customerId, o.title, o.dueDateJalali, o.wageToman, "", o.description))
        }
        garments.forEach { g ->
            appendLine(row("لباس", g.id, g.orderId, g.garmentName, "", g.wageToman, g.stage, listOf(g.fabric, g.details).filter { it.isNotBlank() }.joinToString(" | ")))
        }
        customerMeasurements.forEach { m ->
            val customer = customers.firstOrNull { it.id == m.customerId }?.fullName.orEmpty()
            appendLine(row("اندازه اختصاصی مشتری", m.id, m.customerId, m.measurementName, "", m.measurementValue, m.garmentType, listOf(customer, m.unit, m.note).filter { it.isNotBlank() }.joinToString(" | ")))
        }
        payments.forEach { p ->
            appendLine(row("پرداخت", p.id, p.orderId, "پرداخت سفارش", p.paymentDateJalali, p.amountToman, "", p.note))
        }
        expenses.forEach { e ->
            appendLine(row("هزینه", e.id, "", e.title, e.expenseDateJalali, e.amountToman, "${e.category} / ${ExpenseCalculator.normalizeType(e.expenseType)}", e.note))
        }
        stageHistory.forEach { event ->
            appendLine(row("تاریخچه مرحله لباس", event.id, event.garmentId, event.toStage,
                JalaliDate.dateOf(event.changedAtMillis), "", "${event.fromStage} ← ${event.toStage}", "زمان ثبت: ${event.changedAtMillis}"))
        }
        repairs.forEach { repair ->
            appendLine(row("تعمیر", repair.id, repair.customerId, repair.garmentName, repair.dueDateJalali,
                repair.priceToman, repair.status, repair.repairDescription))
        }
        repairPayments.forEach { payment ->
            appendLine(row("پرداخت تعمیر", payment.id, payment.repairOrderId, "پرداخت تعمیر", payment.paymentDateJalali,
                payment.amountToman, "", payment.note))
        }
        repairExpenses.forEach { expense ->
            appendLine(row("هزینه تعمیر", expense.id, expense.repairOrderId, expense.title, expense.expenseDateJalali,
                expense.amountToman, "هزینه مستقیم", expense.note))
        }
    }

    private fun row(vararg values: Any?): String = values.joinToString(",") { cell(it?.toString().orEmpty()) }

    private fun cell(raw: String): String {
        val first = raw.trimStart().firstOrNull()
        val safe = if (first != null && first in setOf('=', '+', '-', '@')) "'" + raw else raw
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
}
