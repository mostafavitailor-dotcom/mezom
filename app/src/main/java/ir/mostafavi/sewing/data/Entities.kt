package ir.mostafavi.sewing.data

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "customers")
data class Customer(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fullName: String,
    val phone: String = "",
    val notes: String = "",
    val notebookName: String = "",
    val notebookPage: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "orders")
data class SewingOrder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long,
    val title: String,
    val description: String = "",
    val dueDateJalali: String = "",
    val wageToman: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val measurementNotebookPhotoUri: String? = null
)

@Entity(tableName = "garments")
data class Garment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: Long,
    val garmentName: String,
    val fabric: String = "",
    val details: String = "",
    val stage: String = GarmentWorkflowStages.MEASUREMENT_AND_FABRIC,
    /** Epoch millis when this garment first entered the delivered stage; null for legacy/undelivered rows. */
    val deliveredAtMillis: Long? = null,
    /** Individual sewing wage for this garment; order wage is the sum of its garments. */
    @ColumnInfo(defaultValue = "0") val wageToman: Long = 0,
    @ColumnInfo(defaultValue = "''") val extraWageDescription: String = "",
    @ColumnInfo(defaultValue = "''") val firstFittingDateJalali: String = "",
    @ColumnInfo(defaultValue = "''") val secondFittingDateJalali: String = "",
    @ColumnInfo(defaultValue = "''") val thirdFittingDateJalali: String = "",
    @ColumnInfo(defaultValue = "''") val cuttingDateJalali: String = "",
    @ColumnInfo(defaultValue = "''") val dueDateJalali: String = "",
    @ColumnInfo(defaultValue = "0") val suppliesCostToman: Long = 0,
    @ColumnInfo(defaultValue = "''") val suppliesCostDescription: String = "",
    @ColumnInfo(defaultValue = "0") val laborCostToman: Long = 0,
    @ColumnInfo(defaultValue = "0") val otherCostToman: Long = 0,
    @ColumnInfo(defaultValue = "''") val otherCostDescription: String = "",
    @ColumnInfo(defaultValue = "0") val sewingAssignedToSelf: Boolean = false,
    val sewingAssignedStaffId: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val sewingWorkerPercent: Double? = null,
    @ColumnInfo(defaultValue = "''") val sewingAssignmentsJson: String = "",
    val photoUri: String? = null,
    val patternId: Long? = null
)

@Entity(tableName = "payments")
data class Payment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: Long,
    val amountToman: Long,
    val paymentDateJalali: String,
    val note: String = "",
    @ColumnInfo(defaultValue = "'نقدی'") val paymentMethod: String = "نقدی",
    val createdAt: Long = System.currentTimeMillis()
)


@Entity(tableName = "expenses")
data class Expense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val category: String = "سایر",
    @ColumnInfo(defaultValue = "'متغیر'") val expenseType: String = "متغیر",
    val amountToman: Long,
    val expenseDateJalali: String,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)


/** Immutable audit event for a garment workflow transition. */
@Entity(tableName = "garment_stage_history")
data class GarmentStageHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val garmentId: Long,
    val fromStage: String,
    val toStage: String,
    val changedAtMillis: Long = System.currentTimeMillis()
)


/** Immutable snapshot of meaningful order edits; values are kept as text/numbers, not inferred later. */
@Entity(tableName = "order_change_history")
data class OrderChangeHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: Long,
    val oldTitle: String,
    val newTitle: String,
    val oldDescription: String,
    val newDescription: String,
    val oldDueDateJalali: String,
    val newDueDateJalali: String,
    val oldWageToman: Long,
    val newWageToman: Long,
    val changedAtMillis: Long = System.currentTimeMillis()
)


/** Immutable audit record for payment creation, editing and deletion. */
@Entity(tableName = "payment_history")
data class PaymentHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val paymentId: Long,
    val orderId: Long,
    /** ثبت اولیه، ویرایش یا حذف */
    val action: String,
    val oldAmountToman: Long? = null,
    val newAmountToman: Long? = null,
    val oldPaymentDateJalali: String? = null,
    val newPaymentDateJalali: String? = null,
    val oldNote: String? = null,
    val newNote: String? = null,
    val changedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "repair_orders")
data class RepairOrder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long,
    val garmentName: String,
    val repairDescription: String = "",
    val dueDateJalali: String = "",
    val priceToman: Long = 0,
    val status: String = "ثبت‌شده",
    val createdAt: Long = System.currentTimeMillis(),
    val sewingStaffId: Long? = null,
    val repairWorkerPercent: Double? = null
)


/** Individual installment received for a repair order. */
@Entity(tableName = "repair_payments")
data class RepairPayment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val repairOrderId: Long,
    val amountToman: Long,
    val paymentDateJalali: String,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/** Immutable audit trail for repair-payment creation, edits and deletion. */
@Entity(tableName = "repair_payment_history")
data class RepairPaymentHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val repairPaymentId: Long,
    val repairOrderId: Long,
    val action: String,
    val oldAmountToman: Long? = null,
    val newAmountToman: Long? = null,
    val oldPaymentDateJalali: String? = null,
    val newPaymentDateJalali: String? = null,
    val oldNote: String? = null,
    val newNote: String? = null,
    val changedAtMillis: Long = System.currentTimeMillis()
)


/** Direct costs recorded against one repair order. */
@Entity(tableName = "repair_expenses")
data class RepairExpense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val repairOrderId: Long,
    val title: String,
    val amountToman: Long,
    val expenseDateJalali: String,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)


/** Draft garment entered together under one customer visit/order. */
data class GarmentDraft(
    val name: String = "",
    val dueDateJalali: String = "",
    val fabric: String = "",
    val details: String = "",
    val stage: String = GarmentWorkflowStages.MEASUREMENT_AND_FABRIC,
    val wageToman: String = "",
    val rateBaseWageToman: String = "",
    val extraWageToman: String = "",
    val extraWageDescription: String = "",
    val suppliesCostToman: String = "",
    val suppliesCostDescription: String = "",
    val laborCostToman: String = "",
    val otherCostToman: String = "",
    val otherCostDescription: String = "",
    val sewingAssignedStaffId: Long? = null,
    val sewingAssignedToSelf: Boolean = false,
    val sewingWorkerPercent: String = "",
    val sewingWorkerPaidToman: String = "",
    val photoUri: String? = null,
    val patternId: Long? = null,
    val garmentId: Long? = null,
    /** Per-worker stage assignments selected while registering or editing this garment. */
    val sewingAssignmentsJson: String = ""
)

/** Customer-specific, user-defined body measurement. */
@Entity(tableName = "customer_measurements")
data class CustomerMeasurement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long,
    val garmentType: String = "",
    val measurementName: String,
    val measurementValue: String,
    val unit: String = "سانتی‌متر",
    val note: String = "",
    val notebookName: String = "",
    val notebookPage: String = "",
    val createdAt: Long = System.currentTimeMillis()
)



/** Shared field definition for a garment type; values remain customer-specific. */
@Entity(
    tableName = "measurement_templates",
    indices = [Index(value = ["garmentType", "measurementName"], unique = true)]
)
data class MeasurementTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val garmentType: String,
    val measurementName: String,
    val unit: String = "سانتی‌متر",
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

/** Immutable copy of customer measurements captured when an order is created. */
@Entity(tableName = "order_measurement_snapshots")
data class OrderMeasurementSnapshot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: Long,
    /** Garment this immutable measurement belongs to; null is retained for legacy order-wide snapshots. */
    val garmentId: Long? = null,
    val sourceMeasurementId: Long? = null,
    val garmentType: String = "",
    val measurementName: String,
    val measurementValue: String,
    val unit: String = "سانتی‌متر",
    val note: String = "",
    val capturedAt: Long = System.currentTimeMillis()
)


/** Per-garment fitting note and alteration log. Each row is a separately dated correction entry. */
@Entity(tableName = "garment_corrections", indices = [Index(value = ["garmentId"])])
data class GarmentCorrection(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val garmentId: Long,
    /** Workflow point when the correction was identified, e.g. پرو اول or پرو دوم. */
    val fittingStage: String,
    val title: String,
    val description: String,
    val correctionDateJalali: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    /** Persisted Photo Picker URI for the garment before alteration. */
    val beforePhotoUri: String? = null,
    /** Persisted Photo Picker URI for the garment after alteration. */
    val afterPhotoUri: String? = null
)


/** Independent completion state for each of the nine workflow milestones on a garment. */
@Entity(
    tableName = "garment_stage_checks",
    indices = [Index(value = ["garmentId", "stage"], unique = true)]
)
data class GarmentStageCheck(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val garmentId: Long,
    val stage: String,
    @ColumnInfo(defaultValue = "0") val isCompleted: Boolean = false,
    val completedAtMillis: Long? = null
)


/** Pattern archive cover groups multiple sewing patterns. */
@Entity(tableName = "pattern_covers")
data class PatternCover(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val size: String = "",
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/** Individual sewing pattern stored inside a cover. */
@Entity(tableName = "sewing_patterns", indices = [Index(value = ["coverId"])])
data class SewingPattern(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val coverId: Long,
    val name: String,
    val category: String = "سایر",
    val method: String = "ثبت نشده",
    val description: String = "",
    val photoUri: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

/** Customer linked to a pattern use / fitting history entry. */
@Entity(tableName = "pattern_uses", indices = [Index(value = ["patternId"]), Index(value = ["customerId"])])
data class PatternUse(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val patternId: Long,
    val customerId: Long,
    val dateJalali: String = "",
    val note: String = "",
    val fittingPhotoUris: String = "",
    val createdAt: Long = System.currentTimeMillis()
)


@Entity(tableName = "staff_members")
data class StaffMember(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fullName: String,
    val jobTitle: String = "",
    val phone: String = "",
    val isActive: Boolean = true,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "staff_payments", indices = [Index(value = ["staffId"]), Index(value = ["paymentDateJalali"])])
data class StaffPayment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val staffId: Long,
    val amountToman: Long,
    val paymentDateJalali: String,
    val periodMonth: String = "",
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** Links a sewing-worker payout entered from an order to its garment. */
    val garmentId: Long? = null
)


@Entity(tableName = "commission_settings")
data class CommissionSettings(
    @PrimaryKey val id: Int = 1,
    val firstFittingPercent: Double = 0.0,
    val secondFittingPercent: Double = 0.0,
    val thirdFittingPercent: Double = 0.0,
    val completionPercent: Double = 0.0,
    val repairPercent: Double = 0.0
)

/** Snapshotted worker earning; eventKey prevents duplicate commission for one milestone. */
@Entity(tableName = "staff_commissions", indices = [Index(value = ["eventKey"], unique = true), Index(value = ["staffId"])])
data class StaffCommission(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val staffId: Long,
    val garmentId: Long? = null,
    val repairOrderId: Long? = null,
    val eventKey: String,
    val description: String,
    val baseAmountToman: Long,
    val percent: Double,
    val amountToman: Long,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "rate_sheets")
data class RateSheet(@PrimaryKey(autoGenerate = true) val id: Long = 0, val title: String, val effectiveFromJalali: String, val isActive: Boolean = false, val createdAt: Long = System.currentTimeMillis())

@Entity(tableName = "sewing_rates", indices = [Index(value = ["rateSheetId"])])
data class SewingRate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rateSheetId: Long,
    val category: String,
    val model: String,
    val basePriceToman: Long,
    val note: String = "",
    val collarExtraToman: Long = 0,
    val sleeveExtraToman: Long = 0,
    val liningExtraToman: Long = 0,
    val pocketExtraToman: Long = 0,
    val cuttingExtraToman: Long = 0,
    val decorationExtraToman: Long = 0,
    val otherExtraToman: Long = 0,
    val moderateDifficultyExtraToman: Long = 0,
    val hardDifficultyExtraToman: Long = 0
)


/** Saved, customer-linked sewing wage estimate. Amounts are snapshots of the rate sheet used. */
@Entity(tableName = "sewing_estimates", indices = [Index(value = ["customerId"])])
data class SewingEstimate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long? = null,
    val photoUri: String? = null,
    val category: String,
    val model: String,
    val fabric: String = "",
    val collarDetail: String = "",
    val sleeveDetail: String = "",
    val liningDetail: String = "",
    val pocketDetail: String = "",
    val cuttingDetail: String = "",
    val decorationDetail: String = "",
    val otherDetails: String = "",
    val difficultyLevel: String = "معمولی",
    val difficultyExtraToman: Long = 0,
    @ColumnInfo(defaultValue = "0") val urgentPercent: Int = 0,
    @ColumnInfo(defaultValue = "0") val urgentExtraToman: Long = 0,
    val basePriceToman: Long,
    val collarExtraToman: Long = 0,
    val sleeveExtraToman: Long = 0,
    val liningExtraToman: Long = 0,
    val pocketExtraToman: Long = 0,
    val cuttingExtraToman: Long = 0,
    val decorationExtraToman: Long = 0,
    val otherExtraToman: Long = 0,
    val totalToman: Long,
    val approvedPriceToman: Long? = null,
    val rateSheetId: Long? = null,
    val rateSheetTitle: String = "",
    val rateEffectiveFromJalali: String = "",
    val estimateDateJalali: String,
    val createdAt: Long = System.currentTimeMillis()
)
