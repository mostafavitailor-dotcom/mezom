package ir.mostafavi.sewing.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Customer::class, SewingOrder::class, Garment::class, Payment::class, Expense::class, GarmentStageHistory::class, OrderChangeHistory::class, PaymentHistory::class, RepairOrder::class, RepairPayment::class, RepairPaymentHistory::class, RepairExpense::class, CustomerMeasurement::class, OrderMeasurementSnapshot::class, GarmentCorrection::class, MeasurementTemplate::class, GarmentStageCheck::class, PatternCover::class, SewingPattern::class, PatternUse::class, StaffMember::class, StaffPayment::class, RateSheet::class, SewingRate::class, CommissionSettings::class, StaffCommission::class, SewingEstimate::class],
    version = 43,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun customerDao(): CustomerDao
    abstract fun orderDao(): OrderDao
    abstract fun garmentDao(): GarmentDao
    abstract fun paymentDao(): PaymentDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun garmentStageHistoryDao(): GarmentStageHistoryDao
    abstract fun orderChangeHistoryDao(): OrderChangeHistoryDao
    abstract fun paymentHistoryDao(): PaymentHistoryDao
    abstract fun repairOrderDao(): RepairOrderDao
    abstract fun repairPaymentDao(): RepairPaymentDao
    abstract fun repairPaymentHistoryDao(): RepairPaymentHistoryDao
    abstract fun repairExpenseDao(): RepairExpenseDao
    abstract fun customerMeasurementDao(): CustomerMeasurementDao
    abstract fun measurementTemplateDao(): MeasurementTemplateDao
    abstract fun orderMeasurementSnapshotDao(): OrderMeasurementSnapshotDao
    abstract fun garmentCorrectionDao(): GarmentCorrectionDao
    abstract fun garmentStageCheckDao(): GarmentStageCheckDao
    abstract fun patternCoverDao(): PatternCoverDao
    abstract fun sewingPatternDao(): SewingPatternDao
    abstract fun patternUseDao(): PatternUseDao
    abstract fun staffMemberDao(): StaffMemberDao
    abstract fun staffPaymentDao(): StaffPaymentDao
    abstract fun rateSheetDao(): RateSheetDao
    abstract fun sewingRateDao(): SewingRateDao
    abstract fun commissionSettingsDao(): CommissionSettingsDao
    abstract fun staffCommissionDao(): StaffCommissionDao
    abstract fun sewingEstimateDao(): SewingEstimateDao


    companion object {
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS expenses (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        category TEXT NOT NULL,
                        amountToman INTEGER NOT NULL,
                        expenseDateJalali TEXT NOT NULL,
                        note TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE expenses ADD COLUMN expenseType TEXT NOT NULL DEFAULT 'متغیر'")
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Old delivered garments have no reliable delivery timestamp; keep it NULL.
                database.execSQL("ALTER TABLE garments ADD COLUMN deliveredAtMillis INTEGER")
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS garment_stage_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        garmentId INTEGER NOT NULL,
                        fromStage TEXT NOT NULL,
                        toStage TEXT NOT NULL,
                        changedAtMillis INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS order_change_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        orderId INTEGER NOT NULL,
                        oldTitle TEXT NOT NULL,
                        newTitle TEXT NOT NULL,
                        oldDescription TEXT NOT NULL,
                        newDescription TEXT NOT NULL,
                        oldDueDateJalali TEXT NOT NULL,
                        newDueDateJalali TEXT NOT NULL,
                        oldWageToman INTEGER NOT NULL,
                        newWageToman INTEGER NOT NULL,
                        changedAtMillis INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS payment_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        paymentId INTEGER NOT NULL,
                        orderId INTEGER NOT NULL,
                        action TEXT NOT NULL,
                        oldAmountToman INTEGER,
                        newAmountToman INTEGER,
                        oldPaymentDateJalali TEXT,
                        newPaymentDateJalali TEXT,
                        oldNote TEXT,
                        newNote TEXT,
                        changedAtMillis INTEGER NOT NULL
                    )
                """.trimIndent())
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS repair_orders (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        customerId INTEGER NOT NULL,
                        garmentName TEXT NOT NULL,
                        repairDescription TEXT NOT NULL,
                        dueDateJalali TEXT NOT NULL,
                        priceToman INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS repair_payments (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        repairOrderId INTEGER NOT NULL,
                        amountToman INTEGER NOT NULL,
                        paymentDateJalali TEXT NOT NULL,
                        note TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS repair_payment_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        repairPaymentId INTEGER NOT NULL,
                        repairOrderId INTEGER NOT NULL,
                        action TEXT NOT NULL,
                        oldAmountToman INTEGER,
                        newAmountToman INTEGER,
                        oldPaymentDateJalali TEXT,
                        newPaymentDateJalali TEXT,
                        oldNote TEXT,
                        newNote TEXT,
                        changedAtMillis INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS repair_expenses (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        repairOrderId INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        amountToman INTEGER NOT NULL,
                        expenseDateJalali TEXT NOT NULL,
                        note TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN wageToman INTEGER NOT NULL DEFAULT 0")
                // Preserve historical order totals by assigning the old shared wage to one garment.
                database.execSQL("UPDATE garments SET wageToman = COALESCE((SELECT wageToman FROM orders WHERE orders.id = garments.orderId), 0) WHERE id = (SELECT MIN(g2.id) FROM garments g2 WHERE g2.orderId = garments.orderId)")
                // Older orders without a garment get a placeholder so their historical wage remains itemized.
                database.execSQL("INSERT INTO garments (orderId, garmentName, fabric, details, stage, deliveredAtMillis, wageToman) SELECT o.id, o.title, '', 'لباس خودکارِ تبدیل‌شده از سفارش قدیمی نسخه ۴۰', 'اندازه‌گیری و تحویل پارچه', NULL, o.wageToman FROM orders o WHERE NOT EXISTS (SELECT 1 FROM garments g WHERE g.orderId = o.id)")
                database.execSQL("INSERT INTO garment_stage_history (garmentId, fromStage, toStage, changedAtMillis) SELECT g.id, '—', g.stage, CAST(strftime('%s','now') AS INTEGER) * 1000 FROM garments g WHERE g.details = 'لباس خودکارِ تبدیل‌شده از سفارش قدیمی نسخه ۴۰'")
                database.execSQL("CREATE TABLE IF NOT EXISTS customer_measurements (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerId INTEGER NOT NULL, garmentType TEXT NOT NULL, measurementName TEXT NOT NULL, measurementValue TEXT NOT NULL, unit TEXT NOT NULL, note TEXT NOT NULL, createdAt INTEGER NOT NULL)")
            }
        }
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS order_measurement_snapshots (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, orderId INTEGER NOT NULL, sourceMeasurementId INTEGER, garmentType TEXT NOT NULL, measurementName TEXT NOT NULL, measurementValue TEXT NOT NULL, unit TEXT NOT NULL, note TEXT NOT NULL, capturedAt INTEGER NOT NULL)")
            }
        }
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Nullable for backward compatibility: existing snapshots remain order-wide.
                database.execSQL("ALTER TABLE order_measurement_snapshots ADD COLUMN garmentId INTEGER")
            }
        }
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS garment_corrections (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, garmentId INTEGER NOT NULL, fittingStage TEXT NOT NULL, title TEXT NOT NULL, description TEXT NOT NULL, correctionDateJalali TEXT NOT NULL, createdAtMillis INTEGER NOT NULL)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_garment_corrections_garmentId ON garment_corrections(garmentId)")
            }
        }
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garment_corrections ADD COLUMN beforePhotoUri TEXT")
                database.execSQL("ALTER TABLE garment_corrections ADD COLUMN afterPhotoUri TEXT")
            }
        }
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN firstFittingDateJalali TEXT NOT NULL DEFAULT ''")
                database.execSQL("ALTER TABLE garments ADD COLUMN secondFittingDateJalali TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS measurement_templates (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, garmentType TEXT NOT NULL, measurementName TEXT NOT NULL, unit TEXT NOT NULL, sortOrder INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_measurement_templates_garmentType_measurementName ON measurement_templates(garmentType, measurementName)")
                // Seed shared templates from existing customer measurements without changing their values.
                database.execSQL("INSERT OR IGNORE INTO measurement_templates (garmentType, measurementName, unit, sortOrder, createdAt) SELECT garmentType, measurementName, unit, MIN(id), MIN(createdAt) FROM customer_measurements WHERE TRIM(measurementName) != '' GROUP BY garmentType, measurementName ORDER BY MIN(id)")
                // Normalize old combined milestones while preserving each garment's current progress.
                database.execSQL("UPDATE garments SET stage = 'اندازه گیری' WHERE stage IN ('اندازه‌گیری و تحویل پارچه', 'اندازه گیری و تحویل پارچه')")
                database.execSQL("UPDATE garments SET stage = 'تحویل شد' WHERE stage IN ('تحویل لباس', 'تحویل‌شده')")
            }
        }
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN photoUri TEXT")
            }
        }
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN thirdFittingDateJalali TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS garment_stage_checks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        garmentId INTEGER NOT NULL,
                        stage TEXT NOT NULL,
                        isCompleted INTEGER NOT NULL DEFAULT 0,
                        completedAtMillis INTEGER
                    )
                """.trimIndent())
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_garment_stage_checks_garmentId_stage ON garment_stage_checks(garmentId, stage)")
            }
        }
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS pattern_covers (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, size TEXT NOT NULL, note TEXT NOT NULL, createdAt INTEGER NOT NULL)")
                database.execSQL("CREATE TABLE IF NOT EXISTS sewing_patterns (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, coverId INTEGER NOT NULL, name TEXT NOT NULL, category TEXT NOT NULL, method TEXT NOT NULL, description TEXT NOT NULL, photoUri TEXT, createdAt INTEGER NOT NULL)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_sewing_patterns_coverId ON sewing_patterns(coverId)")
                database.execSQL("CREATE TABLE IF NOT EXISTS pattern_uses (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, patternId INTEGER NOT NULL, customerId INTEGER NOT NULL, dateJalali TEXT NOT NULL, note TEXT NOT NULL, fittingPhotoUris TEXT NOT NULL, createdAt INTEGER NOT NULL)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_pattern_uses_patternId ON pattern_uses(patternId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_pattern_uses_customerId ON pattern_uses(customerId)")
            }
        }
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN patternId INTEGER")
            }
        }
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE customers ADD COLUMN notebookName TEXT NOT NULL DEFAULT ''")
                database.execSQL("ALTER TABLE customers ADD COLUMN notebookPage TEXT NOT NULL DEFAULT ''")
                database.execSQL("ALTER TABLE customer_measurements ADD COLUMN notebookName TEXT NOT NULL DEFAULT ''")
                database.execSQL("ALTER TABLE customer_measurements ADD COLUMN notebookPage TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS staff_members (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        fullName TEXT NOT NULL,
                        jobTitle TEXT NOT NULL,
                        phone TEXT NOT NULL,
                        isActive INTEGER NOT NULL,
                        note TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS staff_payments (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        staffId INTEGER NOT NULL,
                        amountToman INTEGER NOT NULL,
                        paymentDateJalali TEXT NOT NULL,
                        periodMonth TEXT NOT NULL,
                        note TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS index_staff_payments_staffId ON staff_payments(staffId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_staff_payments_paymentDateJalali ON staff_payments(paymentDateJalali)")
            }
        }

        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS rate_sheets (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, effectiveFromJalali TEXT NOT NULL, isActive INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
                database.execSQL("CREATE TABLE IF NOT EXISTS sewing_rates (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, rateSheetId INTEGER NOT NULL, category TEXT NOT NULL, model TEXT NOT NULL, basePriceToman INTEGER NOT NULL, note TEXT NOT NULL)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_sewing_rates_rateSheetId ON sewing_rates(rateSheetId)")
                database.execSQL("INSERT INTO rate_sheets (id, title, effectiveFromJalali, isActive, createdAt) VALUES (1, 'نرخ‌نامه اول', '1405/09/01', 1, CAST(strftime('%s','now') AS INTEGER) * 1000)")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'کت و کت‌وشلوار', 'کت ساده بدون آستر', 2500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'کت و کت‌وشلوار', 'کت با آستر جلو', 3000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'کت و کت‌وشلوار', 'کت با آستر کامل', 4500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'کت و کت‌وشلوار', 'کت‌وشلوار ساده بدون آستر', 3500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'کت و کت‌وشلوار', 'کت‌وشلوار با آستر جلو', 4000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'کت و کت‌وشلوار', 'کت‌وشلوار با آستر کامل', 5500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'شلوار زنانه', 'شلوار کمرکش ساده', 700000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'شلوار زنانه', 'شلوار کمردار ساده', 1000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'شلوار زنانه', 'شلوار پیله‌دار', 1200000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'شلوار زنانه', 'شلوار با جیب جلو', 1300000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'شلوار زنانه', 'شلوار پیله‌دار با جیب جلو', 1500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'شلوار زنانه', 'شلوار با جیب جلو و پشت', 1500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'پیراهن مجلسی', 'پارچه ساده، بدون آستر', 4000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'پیراهن مجلسی', 'پارچه ساده، با آستر', 5000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'پیراهن مجلسی', 'پارچه کارشده، بدون آستر', 7000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'پیراهن مجلسی', 'پارچه کارشده، با آستر', 10000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'پیراهن مجلسی', 'پارچه ساده، با زیرسارافن', 10000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'پیراهن مجلسی', 'پارچه کارشده، با زیرسارافن', 15000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس روزمره', 'مانتو', 1500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس روزمره', 'شومیز', 1000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس روزمره', 'سارافن', 1000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس روزمره', 'تاپ', 700000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس روزمره', 'جلیقه', 1000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس روزمره', 'دامن کم‌چین', 700000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس روزمره', 'دامن کمردار', 1000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس روزمره', 'اورال یا سرهمی', 2500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'پالتو، بارانی و ترنچ ساده بدون آستر', 3000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'پالتو، بارانی و ترنچ با آستر کامل', 5000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'پافر', 3500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'کاپشن', 3500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'هودی', 1500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'سویشرت', 1500000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'شنل', 2000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'پانچو', 2000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'جلیقه پشمی', 1000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'جلیقه پفی', 2000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'مانتوی زمستانی با پارچه ضخیم', 2000000, '')")
                database.execSQL("INSERT INTO sewing_rates (rateSheetId, category, model, basePriceToman, note) VALUES (1, 'لباس زمستانی', 'شلوار ضخیم', 1500000, '')")
            }
        }
        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN suppliesCostToman INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE garments ADD COLUMN laborCostToman INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE garments ADD COLUMN otherCostToman INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN sewingAssignedToSelf INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE garments ADD COLUMN sewingAssignedStaffId INTEGER")
            }
        }

        val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE repair_orders ADD COLUMN sewingStaffId INTEGER")
            }
        }

        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS commission_settings (id INTEGER NOT NULL PRIMARY KEY, firstFittingPercent REAL NOT NULL DEFAULT 0, secondFittingPercent REAL NOT NULL DEFAULT 0, thirdFittingPercent REAL NOT NULL DEFAULT 0, completionPercent REAL NOT NULL DEFAULT 0, repairPercent REAL NOT NULL DEFAULT 0)")
                database.execSQL("INSERT OR IGNORE INTO commission_settings (id, firstFittingPercent, secondFittingPercent, thirdFittingPercent, completionPercent, repairPercent) VALUES (1, 0, 0, 0, 0, 0)")
                database.execSQL("CREATE TABLE IF NOT EXISTS staff_commissions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, staffId INTEGER NOT NULL, garmentId INTEGER, repairOrderId INTEGER, eventKey TEXT NOT NULL, description TEXT NOT NULL, baseAmountToman INTEGER NOT NULL, percent REAL NOT NULL, amountToman INTEGER NOT NULL, createdAtMillis INTEGER NOT NULL)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_staff_commissions_eventKey ON staff_commissions(eventKey)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_staff_commissions_staffId ON staff_commissions(staffId)")
            }
        }

        val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN sewingWorkerPercent REAL")
            }
        }

        val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE payments ADD COLUMN paymentMethod TEXT NOT NULL DEFAULT 'نقدی'")
            }
        }

        val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE repair_orders ADD COLUMN repairWorkerPercent REAL")
            }
        }


        val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS sewing_estimates (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        customerId INTEGER,
                        photoUri TEXT,
                        category TEXT NOT NULL,
                        model TEXT NOT NULL,
                        fabric TEXT NOT NULL,
                        collarDetail TEXT NOT NULL,
                        sleeveDetail TEXT NOT NULL,
                        liningDetail TEXT NOT NULL,
                        pocketDetail TEXT NOT NULL,
                        cuttingDetail TEXT NOT NULL,
                        decorationDetail TEXT NOT NULL,
                        otherDetails TEXT NOT NULL,
                        basePriceToman INTEGER NOT NULL,
                        collarExtraToman INTEGER NOT NULL,
                        sleeveExtraToman INTEGER NOT NULL,
                        liningExtraToman INTEGER NOT NULL,
                        pocketExtraToman INTEGER NOT NULL,
                        cuttingExtraToman INTEGER NOT NULL,
                        decorationExtraToman INTEGER NOT NULL,
                        otherExtraToman INTEGER NOT NULL,
                        totalToman INTEGER NOT NULL,
                        approvedPriceToman INTEGER,
                        rateSheetId INTEGER,
                        rateSheetTitle TEXT NOT NULL,
                        rateEffectiveFromJalali TEXT NOT NULL,
                        estimateDateJalali TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS index_sewing_estimates_customerId ON sewing_estimates(customerId)")
            }
        }


        val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE sewing_rates ADD COLUMN collarExtraToman INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE sewing_rates ADD COLUMN sleeveExtraToman INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE sewing_rates ADD COLUMN liningExtraToman INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE sewing_rates ADD COLUMN pocketExtraToman INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE sewing_rates ADD COLUMN cuttingExtraToman INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE sewing_rates ADD COLUMN decorationExtraToman INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE sewing_rates ADD COLUMN otherExtraToman INTEGER NOT NULL DEFAULT 0")
            }
        }


        val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE sewing_rates ADD COLUMN moderateDifficultyExtraToman INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE sewing_rates ADD COLUMN hardDifficultyExtraToman INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE sewing_estimates ADD COLUMN difficultyLevel TEXT NOT NULL DEFAULT 'معمولی'")
                database.execSQL("ALTER TABLE sewing_estimates ADD COLUMN difficultyExtraToman INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE staff_payments ADD COLUMN garmentId INTEGER")
            }
        }

        val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE sewing_estimates ADD COLUMN urgentPercent INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE sewing_estimates ADD COLUMN urgentExtraToman INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_37_38 = object : Migration(37, 38) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE orders ADD COLUMN measurementNotebookPhotoUri TEXT")
            }
        }

        val MIGRATION_38_39 = object : Migration(38, 39) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN suppliesCostDescription TEXT NOT NULL DEFAULT ''")
                database.execSQL("ALTER TABLE garments ADD COLUMN otherCostDescription TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_39_40 = object : Migration(39, 40) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN extraWageDescription TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_40_41 = object : Migration(40, 41) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN cuttingDateJalali TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_41_42 = object : Migration(41, 42) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN dueDateJalali TEXT NOT NULL DEFAULT ''")
                database.execSQL("""
                    UPDATE garments
                    SET dueDateJalali = COALESCE(
                        (SELECT dueDateJalali FROM orders WHERE orders.id = garments.orderId),
                        ''
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_42_43 = object : Migration(42, 43) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE garments ADD COLUMN sewingAssignmentsJson TEXT NOT NULL DEFAULT ''")
            }
        }

        @Volatile private var INSTANCE: AppDatabase? = null
        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "mostafavi_sewing.db"
                )
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29, MIGRATION_29_30, MIGRATION_30_31, MIGRATION_31_32, MIGRATION_32_33, MIGRATION_33_34, MIGRATION_34_35, MIGRATION_35_36, MIGRATION_36_37, MIGRATION_37_38, MIGRATION_38_39, MIGRATION_39_40, MIGRATION_40_41, MIGRATION_41_42, MIGRATION_42_43)
                // No destructive fallback: if a future schema migration is missing,
                // fail visibly rather than silently deleting customer/order data.
                .build().also { INSTANCE = it }
            }

        fun closeAndReset() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }
    }
}
