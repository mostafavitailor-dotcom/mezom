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
        customerMeasurements: List<CustomerMeasurement> = emptyList(),
        orderSnapshots: List<OrderMeasurementSnapshot> = emptyList(),
        corrections: List<GarmentCorrection> = emptyList(),
        paymentHistory: List<PaymentHistory> = emptyList(),
        repairPaymentHistory: List<RepairPaymentHistory> = emptyList(),
        stageChecks: List<GarmentStageCheck> = emptyList(),
        staffMembers: List<StaffMember> = emptyList(),
        staffPayments: List<StaffPayment> = emptyList()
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
            appendLine(row("لباس", g.id, g.orderId, g.garmentName, g.dueDateJalali.ifBlank { orders.firstOrNull { it.id == g.orderId }?.dueDateJalali.orEmpty() }, g.wageToman, g.stage, listOf(
                g.fabric, g.details,
                g.firstFittingDateJalali.takeIf { it.isNotBlank() }?.let { "پرو اول: $it" },
                g.secondFittingDateJalali.takeIf { it.isNotBlank() }?.let { "پرو دوم: $it" },
                g.thirdFittingDateJalali.takeIf { it.isNotBlank() }?.let { "پرو سوم: $it" }
            ).filterNotNull().filter { it.isNotBlank() }.joinToString(" | ")))
        }
        customerMeasurements.forEach { m ->
            val customer = customers.firstOrNull { it.id == m.customerId }?.fullName.orEmpty()
            appendLine(row("اندازه اختصاصی مشتری", m.id, m.customerId, m.measurementName, "", m.measurementValue, m.garmentType, listOf(customer, m.unit, m.note).filter { it.isNotBlank() }.joinToString(" | ")))
        }
        orderSnapshots.forEach { snapshot ->
            appendLine(row("نسخه اندازه‌گیری سفارش", snapshot.id, snapshot.orderId, snapshot.measurementName,
                JalaliDate.dateOf(snapshot.capturedAt), snapshot.measurementValue, snapshot.garmentType,
                "لباس: ${snapshot.garmentId}; شناسه اندازه اصلی: ${snapshot.sourceMeasurementId}; واحد: ${snapshot.unit}; توضیح: ${snapshot.note}"))
        }
        corrections.forEach { correction ->
            appendLine(row("اصلاح لباس", correction.id, correction.garmentId, correction.title,
                correction.correctionDateJalali, "", correction.fittingStage,
                "${correction.description}; عکس قبل: ${correction.beforePhotoUri.orEmpty()}; عکس بعد: ${correction.afterPhotoUri.orEmpty()}"))
        }
        stageChecks.forEach { check ->
            appendLine(row("وضعیت مستقل مرحله", check.id, check.garmentId, check.stage, 
                check.completedAtMillis?.let { JalaliDate.dateOf(it) }.orEmpty(), "", if (check.isCompleted) "تکمیل‌شده" else "انجام‌نشده", ""))
        }
        payments.forEach { p ->
            appendLine(row("پرداخت", p.id, p.orderId, "پرداخت سفارش", p.paymentDateJalali, p.amountToman, "", p.note))
        }
        paymentHistory.forEach { h ->
            appendLine(row("تاریخچه پرداخت", h.id, h.orderId, h.action, JalaliDate.dateOf(h.changedAtMillis),
                h.newAmountToman ?: h.oldAmountToman ?: "", "", "شناسه پرداخت: ${h.paymentId}; مبلغ قبلی: ${h.oldAmountToman}; مبلغ جدید: ${h.newAmountToman}; تاریخ قبلی: ${h.oldPaymentDateJalali}; تاریخ جدید: ${h.newPaymentDateJalali}; توضیح: ${h.newNote ?: h.oldNote.orEmpty()}"))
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
        repairPaymentHistory.forEach { h ->
            appendLine(row("تاریخچه پرداخت تعمیر", h.id, h.repairOrderId, h.action, JalaliDate.dateOf(h.changedAtMillis),
                h.newAmountToman ?: h.oldAmountToman ?: "", "", "شناسه پرداخت: ${h.repairPaymentId}; مبلغ قبلی: ${h.oldAmountToman}; مبلغ جدید: ${h.newAmountToman}; توضیح: ${h.newNote ?: h.oldNote.orEmpty()}"))
        }
        repairExpenses.forEach { expense ->
            appendLine(row("هزینه تعمیر", expense.id, expense.repairOrderId, expense.title, expense.expenseDateJalali,
                expense.amountToman, "هزینه مستقیم", expense.note))
        }
        staffMembers.forEach { member ->
            appendLine(row("نیروی مزون", member.id, "", member.fullName, JalaliDate.dateOf(member.createdAt), "",
                if (member.isActive) "شاغل" else "غیرفعال", listOf(member.jobTitle, member.phone, member.note).filter { it.isNotBlank() }.joinToString(" | ")))
        }
        staffPayments.forEach { payment ->
            val memberName = staffMembers.firstOrNull { it.id == payment.staffId }?.fullName.orEmpty()
            appendLine(row("پرداخت حقوق", payment.id, payment.staffId, memberName, payment.paymentDateJalali,
                payment.amountToman, payment.periodMonth, payment.note))
        }
    }

    private fun row(vararg values: Any?): String = values.joinToString(",") { cell(it?.toString().orEmpty()) }

    private fun cell(raw: String): String {
        val first = raw.trimStart().firstOrNull()
        val safe = if (first != null && first in setOf('=', '+', '-', '@')) "'" + raw else raw
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
}
