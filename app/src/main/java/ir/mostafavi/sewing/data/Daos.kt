package ir.mostafavi.sewing.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.OnConflictStrategy
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomerDao {
    @Insert suspend fun insert(customer: Customer): Long
    @Update suspend fun update(customer: Customer)
    @Query("SELECT * FROM customers ORDER BY fullName COLLATE NOCASE")
    fun observeAll(): Flow<List<Customer>>
    @Query("SELECT * FROM customers WHERE fullName LIKE '%' || :term || '%' OR phone LIKE '%' || :term || '%' ORDER BY fullName")
    fun search(term: String): Flow<List<Customer>>
    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun getById(id: Long): Customer?
    @Query("SELECT * FROM customers")
    suspend fun getAllOnce(): List<Customer>
    @Query("SELECT * FROM customers WHERE phone = :phone LIMIT 1")
    suspend fun getByPhone(phone: String): Customer?
}

@Dao
interface OrderDao {
    @Insert suspend fun insert(order: SewingOrder): Long
    @Update suspend fun update(order: SewingOrder)
    @Query("SELECT * FROM orders WHERE customerId = :customerId ORDER BY createdAt DESC")
    fun observeForCustomer(customerId: Long): Flow<List<SewingOrder>>
    @Query("SELECT * FROM orders ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SewingOrder>>
    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun getById(id: Long): SewingOrder?
    @Query("DELETE FROM orders WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface GarmentDao {
    @Insert suspend fun insert(garment: Garment): Long
    @Update suspend fun update(garment: Garment)
    @Query("SELECT * FROM garments WHERE orderId = :orderId ORDER BY id")
    fun observeForOrder(orderId: Long): Flow<List<Garment>>
    @Query("SELECT * FROM garments ORDER BY id DESC")
    fun observeAll(): Flow<List<Garment>>
    @Query("SELECT * FROM garments WHERE orderId = :orderId ORDER BY id")
    suspend fun getForOrderOnce(orderId: Long): List<Garment>
    @Query("DELETE FROM garments WHERE orderId = :orderId")
    suspend fun deleteForOrder(orderId: Long)
    @Query("DELETE FROM garments WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PaymentDao {
    @Insert suspend fun insert(payment: Payment): Long
    @Update suspend fun update(payment: Payment)
    @Query("SELECT * FROM payments WHERE id = :id")
    suspend fun getById(id: Long): Payment?
    @Query("DELETE FROM payments WHERE id = :id")
    suspend fun deleteById(id: Long)
    @Query("SELECT * FROM payments ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<Payment>>
    @Query("SELECT * FROM payments WHERE orderId = :orderId ORDER BY createdAt")
    fun observeForOrder(orderId: Long): Flow<List<Payment>>
    @Query("SELECT * FROM payments WHERE orderId = :orderId ORDER BY createdAt")
    fun totalPaid(orderId: Long): Flow<List<Payment>>
    @Query("DELETE FROM payments WHERE orderId = :orderId")
    suspend fun deleteForOrder(orderId: Long)
}


@Dao
interface ExpenseDao {
    @Insert suspend fun insert(expense: Expense): Long
    @Update suspend fun update(expense: Expense)
    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteById(id: Long)
    @Query("SELECT * FROM expenses ORDER BY expenseDateJalali DESC, id DESC")
    fun observeAll(): Flow<List<Expense>>
}


@Dao
interface GarmentStageHistoryDao {
    @Insert suspend fun insert(event: GarmentStageHistory): Long
    @Query("SELECT * FROM garment_stage_history ORDER BY changedAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<GarmentStageHistory>>
    @Query("DELETE FROM garment_stage_history WHERE garmentId IN (SELECT id FROM garments WHERE orderId = :orderId)")
    suspend fun deleteForOrder(orderId: Long)
    @Query("DELETE FROM garment_stage_history WHERE garmentId = :garmentId")
    suspend fun deleteForGarment(garmentId: Long)
}


@Dao
interface OrderChangeHistoryDao {
    @Insert suspend fun insert(event: OrderChangeHistory): Long
    @Query("SELECT * FROM order_change_history ORDER BY changedAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<OrderChangeHistory>>
    @Query("DELETE FROM order_change_history WHERE orderId = :orderId")
    suspend fun deleteForOrder(orderId: Long)
}


@Dao
interface PaymentHistoryDao {
    @Insert suspend fun insert(event: PaymentHistory): Long
    @Query("SELECT * FROM payment_history WHERE orderId = :orderId ORDER BY changedAtMillis DESC, id DESC")
    fun observeForOrder(orderId: Long): Flow<List<PaymentHistory>>
    @Query("SELECT * FROM payment_history ORDER BY changedAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<PaymentHistory>>
    @Query("DELETE FROM payment_history WHERE orderId = :orderId")
    suspend fun deleteForOrder(orderId: Long)
}

@Dao
interface RepairOrderDao {
    @Insert suspend fun insert(repair: RepairOrder): Long
    @Update suspend fun update(repair: RepairOrder)
    @Query("SELECT * FROM repair_orders ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<RepairOrder>>
    @Query("DELETE FROM repair_orders WHERE id = :id")
    suspend fun deleteById(id: Long)
}


@Dao
interface RepairPaymentDao {
    @Insert suspend fun insert(payment: RepairPayment): Long
    @Update suspend fun update(payment: RepairPayment)
    @Query("SELECT * FROM repair_payments WHERE id = :id")
    suspend fun getById(id: Long): RepairPayment?
    @Query("SELECT * FROM repair_payments WHERE repairOrderId = :repairOrderId ORDER BY createdAt DESC, id DESC")
    fun observeForRepair(repairOrderId: Long): Flow<List<RepairPayment>>
    @Query("SELECT * FROM repair_payments ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<RepairPayment>>
    @Query("DELETE FROM repair_payments WHERE id = :id")
    suspend fun deleteById(id: Long)
    @Query("DELETE FROM repair_payments WHERE repairOrderId = :repairOrderId")
    suspend fun deleteForRepair(repairOrderId: Long)
}

@Dao
interface RepairPaymentHistoryDao {
    @Insert suspend fun insert(event: RepairPaymentHistory): Long
    @Query("SELECT * FROM repair_payment_history WHERE repairOrderId = :repairOrderId ORDER BY changedAtMillis DESC, id DESC")
    fun observeForRepair(repairOrderId: Long): Flow<List<RepairPaymentHistory>>
    @Query("SELECT * FROM repair_payment_history ORDER BY changedAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<RepairPaymentHistory>>
    @Query("DELETE FROM repair_payment_history WHERE repairOrderId = :repairOrderId")
    suspend fun deleteForRepair(repairOrderId: Long)
}


@Dao
interface RepairExpenseDao {
    @Insert suspend fun insert(expense: RepairExpense): Long
    @Update suspend fun update(expense: RepairExpense)
    @Query("DELETE FROM repair_expenses WHERE id = :id")
    suspend fun deleteById(id: Long)
    @Query("SELECT * FROM repair_expenses WHERE repairOrderId = :repairOrderId ORDER BY expenseDateJalali DESC, id DESC")
    fun observeForRepair(repairOrderId: Long): Flow<List<RepairExpense>>
    @Query("SELECT * FROM repair_expenses ORDER BY expenseDateJalali DESC, id DESC")
    fun observeAll(): Flow<List<RepairExpense>>
    @Query("DELETE FROM repair_expenses WHERE repairOrderId = :repairOrderId")
    suspend fun deleteForRepair(repairOrderId: Long)
}


@Dao
interface CustomerMeasurementDao {
    @Insert suspend fun insert(measurement: CustomerMeasurement): Long
    @Update suspend fun update(measurement: CustomerMeasurement)
    @Query("SELECT * FROM customer_measurements ORDER BY customerId, garmentType, measurementName")
    fun observeAll(): Flow<List<CustomerMeasurement>>
    @Query("SELECT * FROM customer_measurements WHERE customerId = :customerId ORDER BY garmentType, measurementName")
    fun observeForCustomer(customerId: Long): Flow<List<CustomerMeasurement>>
    @Query("SELECT * FROM customer_measurements WHERE customerId = :customerId ORDER BY garmentType, measurementName")
    suspend fun getForCustomer(customerId: Long): List<CustomerMeasurement>
    @Query("DELETE FROM customer_measurements WHERE id = :id")
    suspend fun deleteById(id: Long)
    @Query("DELETE FROM customer_measurements WHERE customerId = :customerId")
    suspend fun deleteForCustomer(customerId: Long)
}


@Dao
interface MeasurementTemplateDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(template: MeasurementTemplate): Long

    @Query("SELECT * FROM measurement_templates ORDER BY garmentType, sortOrder, id")
    fun observeAll(): Flow<List<MeasurementTemplate>>

    @Query("SELECT * FROM measurement_templates WHERE garmentType = :garmentType ORDER BY sortOrder, id")
    suspend fun getForGarmentType(garmentType: String): List<MeasurementTemplate>

    @Update
    suspend fun updateAll(templates: List<MeasurementTemplate>)
}


@Dao
interface OrderMeasurementSnapshotDao {
    @Insert suspend fun insert(snapshot: OrderMeasurementSnapshot): Long
    @Insert suspend fun insertAll(snapshots: List<OrderMeasurementSnapshot>)
    @Query("SELECT * FROM order_measurement_snapshots WHERE orderId = :orderId ORDER BY garmentId, garmentType, measurementName")
    fun observeForOrder(orderId: Long): Flow<List<OrderMeasurementSnapshot>>
    @Query("SELECT * FROM order_measurement_snapshots ORDER BY orderId, garmentType, measurementName")
    fun observeAll(): Flow<List<OrderMeasurementSnapshot>>
    @Query("DELETE FROM order_measurement_snapshots WHERE orderId = :orderId")
    suspend fun deleteForOrder(orderId: Long)
    @Query("DELETE FROM order_measurement_snapshots WHERE garmentId = :garmentId")
    suspend fun deleteForGarment(garmentId: Long)
}


@Dao
interface GarmentCorrectionDao {
    @Insert suspend fun insert(correction: GarmentCorrection): Long
    @Update suspend fun update(correction: GarmentCorrection)
    @Query("SELECT * FROM garment_corrections ORDER BY correctionDateJalali DESC, id DESC")
    fun observeAll(): Flow<List<GarmentCorrection>>
    @Query("SELECT * FROM garment_corrections WHERE garmentId = :garmentId ORDER BY correctionDateJalali DESC, id DESC")
    fun observeForGarment(garmentId: Long): Flow<List<GarmentCorrection>>
    @Query("DELETE FROM garment_corrections WHERE id = :id")
    suspend fun deleteById(id: Long)
    @Query("DELETE FROM garment_corrections WHERE garmentId = :garmentId")
    suspend fun deleteForGarment(garmentId: Long)
    @Query("DELETE FROM garment_corrections WHERE garmentId IN (SELECT id FROM garments WHERE orderId = :orderId)")
    suspend fun deleteForOrder(orderId: Long)
}


@Dao
interface GarmentStageCheckDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(check: GarmentStageCheck)

    @Query("SELECT * FROM garment_stage_checks ORDER BY garmentId, id")
    fun observeAll(): Flow<List<GarmentStageCheck>>

    @Query("SELECT * FROM garment_stage_checks WHERE garmentId = :garmentId AND stage = :stage LIMIT 1")
    suspend fun get(garmentId: Long, stage: String): GarmentStageCheck?

    @Query("SELECT * FROM garment_stage_checks WHERE garmentId = :garmentId AND isCompleted = 1")
    suspend fun getCompletedForGarment(garmentId: Long): List<GarmentStageCheck>

    @Query("DELETE FROM garment_stage_checks WHERE garmentId = :garmentId")
    suspend fun deleteForGarment(garmentId: Long)

    @Query("DELETE FROM garment_stage_checks WHERE garmentId IN (SELECT id FROM garments WHERE orderId = :orderId)")
    suspend fun deleteForOrder(orderId: Long)
}


@Dao
interface PatternCoverDao {
    @Insert suspend fun insert(item: PatternCover): Long
    @Update suspend fun update(item: PatternCover)
    @Query("DELETE FROM pattern_covers WHERE id = :id") suspend fun deleteById(id: Long)
    @Query("SELECT * FROM pattern_covers ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PatternCover>>
}

@Dao
interface SewingPatternDao {
    @Insert suspend fun insert(item: SewingPattern): Long
    @Update suspend fun update(item: SewingPattern)
    @Query("DELETE FROM sewing_patterns WHERE id = :id") suspend fun deleteById(id: Long)
    @Query("DELETE FROM sewing_patterns WHERE coverId = :coverId") suspend fun deleteForCover(coverId: Long)
    @Query("SELECT COUNT(*) FROM garments WHERE patternId = :patternId") suspend fun countGarmentsUsingPattern(patternId: Long): Int
    @Query("SELECT * FROM sewing_patterns ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<SewingPattern>>
}

@Dao
interface PatternUseDao {
    @Insert suspend fun insert(item: PatternUse): Long
    @Update suspend fun update(item: PatternUse)
    @Query("DELETE FROM pattern_uses WHERE id = :id") suspend fun deleteById(id: Long)
    @Query("DELETE FROM pattern_uses WHERE patternId = :patternId") suspend fun deleteForPattern(patternId: Long)
    @Query("SELECT COUNT(*) FROM pattern_uses WHERE patternId = :patternId") suspend fun countForPattern(patternId: Long): Int
    @Query("SELECT * FROM pattern_uses WHERE note = :orderNote ORDER BY createdAt ASC, id ASC") suspend fun getAutoUsesForOrder(orderNote: String): List<PatternUse>
    @Query("DELETE FROM pattern_uses WHERE note = :orderNote") suspend fun deleteAutoUsesForOrder(orderNote: String)
    @Query("DELETE FROM pattern_uses WHERE customerId = :customerId") suspend fun deleteForCustomer(customerId: Long)
    @Query("SELECT * FROM pattern_uses ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PatternUse>>
}


@Dao
interface StaffMemberDao {
    @Insert suspend fun insert(member: StaffMember): Long
    @Update suspend fun update(member: StaffMember)
    @Query("DELETE FROM staff_members WHERE id = :id")
    suspend fun deleteById(id: Long)
    @Query("SELECT * FROM staff_members ORDER BY isActive DESC, fullName COLLATE NOCASE")
    fun observeAll(): Flow<List<StaffMember>>
}

@Dao
interface StaffPaymentDao {
    @Insert suspend fun insert(payment: StaffPayment): Long
    @Update suspend fun update(payment: StaffPayment)
    @Query("DELETE FROM staff_payments WHERE id = :id")
    suspend fun deleteById(id: Long)
    @Query("SELECT * FROM staff_payments ORDER BY paymentDateJalali DESC, id DESC")
    fun observeAll(): Flow<List<StaffPayment>>
    @Query("SELECT * FROM staff_payments WHERE staffId = :staffId ORDER BY paymentDateJalali DESC, id DESC")
    fun observeForStaff(staffId: Long): Flow<List<StaffPayment>>
    @Query("DELETE FROM staff_payments WHERE garmentId = :garmentId")
    suspend fun deleteForGarment(garmentId: Long)
    @Query("DELETE FROM staff_payments WHERE garmentId IN (SELECT id FROM garments WHERE orderId = :orderId)")
    suspend fun deleteForOrder(orderId: Long)
}


@Dao
interface CommissionSettingsDao {
    @Query("SELECT * FROM commission_settings WHERE id = 1 LIMIT 1")
    fun observe(): Flow<CommissionSettings?>
    @Query("SELECT * FROM commission_settings WHERE id = 1 LIMIT 1")
    suspend fun get(): CommissionSettings?
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(settings: CommissionSettings)
}

@Dao
interface StaffCommissionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(item: StaffCommission): Long
    @Query("SELECT * FROM staff_commissions WHERE eventKey = :eventKey LIMIT 1")
    suspend fun getByEventKey(eventKey: String): StaffCommission?
    @Query("DELETE FROM staff_commissions WHERE eventKey = :eventKey")
    suspend fun deleteByEventKey(eventKey: String)
    @Query("DELETE FROM staff_commissions WHERE staffId = :staffId")
    suspend fun deleteForStaff(staffId: Long)
    @Query("DELETE FROM staff_commissions WHERE garmentId = :garmentId")
    suspend fun deleteForGarment(garmentId: Long)
    @Query("DELETE FROM staff_commissions WHERE garmentId = :garmentId AND eventKey != :assignedEventKey")
    suspend fun deleteStageCommissionsForGarment(garmentId: Long, assignedEventKey: String)
    @Query("DELETE FROM staff_commissions WHERE garmentId IN (SELECT id FROM garments WHERE orderId = :orderId)")
    suspend fun deleteForOrder(orderId: Long)
    @Query("SELECT * FROM staff_commissions ORDER BY createdAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<StaffCommission>>
}

@Dao
interface RateSheetDao {
 @Insert suspend fun insert(sheet: RateSheet): Long
 @Update suspend fun update(sheet: RateSheet)
 @Query("SELECT * FROM rate_sheets ORDER BY effectiveFromJalali DESC, id DESC") fun observeAll(): Flow<List<RateSheet>>
 @Query("SELECT * FROM rate_sheets ORDER BY effectiveFromJalali DESC, id DESC") suspend fun getAll(): List<RateSheet>
 @Query("SELECT * FROM rate_sheets WHERE isActive = 1 ORDER BY id DESC LIMIT 1") fun observeActive(): Flow<RateSheet?>
 @Query("UPDATE rate_sheets SET isActive = 0") suspend fun deactivateAll()
}

@Dao
interface SewingRateDao {
 @Insert suspend fun insert(rate: SewingRate): Long
 @Insert suspend fun insertAll(rates: List<SewingRate>)
 @Update suspend fun update(rate: SewingRate)
 @Query("SELECT * FROM sewing_rates WHERE rateSheetId = :sheetId ORDER BY category, id") fun observeForSheet(sheetId: Long): Flow<List<SewingRate>>
 @Query("SELECT * FROM sewing_rates WHERE rateSheetId = :sheetId ORDER BY category, id") suspend fun getForSheet(sheetId: Long): List<SewingRate>
}


@Dao
interface SewingEstimateDao {
    @Insert suspend fun insert(item: SewingEstimate): Long
    @Update suspend fun update(item: SewingEstimate)
    @Query("SELECT * FROM sewing_estimates ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<SewingEstimate>>
    @Query("SELECT * FROM sewing_estimates WHERE customerId = :customerId ORDER BY createdAt DESC, id DESC")
    fun observeForCustomer(customerId: Long): Flow<List<SewingEstimate>>
    @Query("DELETE FROM sewing_estimates WHERE id = :id")
    suspend fun deleteById(id: Long)
}
