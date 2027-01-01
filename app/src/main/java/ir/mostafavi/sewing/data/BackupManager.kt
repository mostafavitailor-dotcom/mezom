package ir.mostafavi.sewing.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Backup and restore helpers with validation and rollback protection. */
object BackupManager {
    private const val DATABASE_NAME = "mostafavi_sewing.db"
    private const val MIN_SUPPORTED_SCHEMA_VERSION = 2
    private const val CURRENT_SCHEMA_VERSION = 43 // Keep aligned with AppDatabase @Database version
    private const val MAX_BACKUP_BYTES = 250L * 1024L * 1024L
    private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private val requiredColumns = mapOf(
        "customers" to setOf("id", "fullName", "phone", "notes", "createdAt"),
        "orders" to setOf("id", "customerId", "title", "description", "dueDateJalali", "wageToman", "createdAt"),
        "garments" to setOf("id", "orderId", "garmentName", "fabric", "details", "stage"),
        "payments" to setOf("id", "orderId", "amountToman", "paymentDateJalali", "note", "createdAt")
    )
    private val expenseColumns = setOf("id", "title", "category", "amountToman", "expenseDateJalali", "note", "createdAt")
    private val expenseTypeColumn = "expenseType"
    private val deliveredAtColumn = "deliveredAtMillis"

    private const val AUTO_BACKUP_PREFS = "automatic_backup_settings"
    private const val AUTO_BACKUP_FOLDER_KEY = "folder_uri"

    fun getAutoBackupFolder(context: Context): Uri? {
        val value = context.getSharedPreferences(AUTO_BACKUP_PREFS, Context.MODE_PRIVATE)
            .getString(AUTO_BACKUP_FOLDER_KEY, null)
        return value?.let(Uri::parse)
    }

    fun setAutoBackupFolder(context: Context, folder: Uri) {
        context.getSharedPreferences(AUTO_BACKUP_PREFS, Context.MODE_PRIVATE)
            .edit().putString(AUTO_BACKUP_FOLDER_KEY, folder.toString()).apply()
    }

    suspend fun exportAutomatic(context: Context, db: AppDatabase): String? =
        withContext(Dispatchers.IO) {
            val treeUri = getAutoBackupFolder(context) ?: return@withContext null
            val treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocumentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocumentId)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "MostafaviSewing_AutoBackup_$stamp.zip"
            val destination = DocumentsContract.createDocument(
                context.contentResolver, rootDocumentUri, "application/zip", fileName
            ) ?: throw IllegalStateException("ساخت فایل در پوشه پشتیبان ممکن نشد؛ دسترسی پوشه را دوباره انتخاب کن.")
            try {
                export(context, db, destination)
                fileName
            } catch (failure: Exception) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, destination) }
                throw failure
            }
        }
    suspend fun export(context: Context, db: AppDatabase, destination: Uri) =
        withContext(Dispatchers.IO) {
            val checkpoint = db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)")
            val checkpointComplete = checkpoint.use { cursor ->
                require(cursor.moveToFirst()) { "پشتیبان‌گیری پایگاه داده انجام نشد." }
                cursor.getInt(0) == 0 && cursor.getInt(1) == cursor.getInt(2)
            }
            require(checkpointComplete) { "پایگاه داده در حال استفاده است؛ چند لحظه بعد دوباره پشتیبان بگیر." }

            val source = context.getDatabasePath(DATABASE_NAME)
            require(source.exists() && source.length() > SQLITE_HEADER.size) {
                "فایل پایگاه داده پیدا نشد یا خالی است."
            }
            require(source.length() <= MAX_BACKUP_BYTES) {
                "حجم پایگاه داده از حد مجاز نسخه پشتیبان بیشتر است."
            }
            context.contentResolver.openOutputStream(destination, "w").use { raw ->
                requireNotNull(raw) { "امکان نوشتن فایل پشتیبان وجود ندارد." }
                ZipOutputStream(raw).use { zip ->
                    var totalBackupBytes = 0L
                    zip.putNextEntry(ZipEntry("database/main.db"))
                    totalBackupBytes += FileInputStream(source).use { it.copyTo(zip) }
                    require(totalBackupBytes <= MAX_BACKUP_BYTES) {
                        "حجم اطلاعات پایگاه داده از حد مجاز نسخه پشتیبان بیشتر است."
                    }
                    zip.closeEntry()

                    val photos = mutableListOf<Pair<String, String>>()
                    db.openHelper.readableDatabase.query(
                        "SELECT id, beforePhotoUri, afterPhotoUri FROM garment_corrections ORDER BY id"
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(0)
                            if (!cursor.isNull(1)) photos += "${id}_before" to cursor.getString(1)
                            if (!cursor.isNull(2)) photos += "${id}_after" to cursor.getString(2)
                        }
                    }
                    db.openHelper.readableDatabase.query(
                        "SELECT id, measurementNotebookPhotoUri FROM orders WHERE measurementNotebookPhotoUri IS NOT NULL AND TRIM(measurementNotebookPhotoUri) != '' ORDER BY id"
                    ).use { cursor ->
                        while (cursor.moveToNext()) photos += "old_order_${cursor.getLong(0)}" to cursor.getString(1)
                    }
                    db.openHelper.readableDatabase.query(
                        "SELECT id, photoUri FROM garments WHERE photoUri IS NOT NULL AND TRIM(photoUri) != '' ORDER BY id"
                    ).use { cursor ->
                        while (cursor.moveToNext()) photos += "garment_${cursor.getLong(0)}" to cursor.getString(1)
                    }
                    db.openHelper.readableDatabase.query(
                        "SELECT id, photoUri FROM sewing_patterns WHERE photoUri IS NOT NULL AND TRIM(photoUri) != '' ORDER BY id"
                    ).use { cursor ->
                        while (cursor.moveToNext()) photos += "pattern_${cursor.getLong(0)}" to cursor.getString(1)
                    }
                    db.openHelper.readableDatabase.query(
                        "SELECT id, photoUri FROM sewing_estimates WHERE photoUri IS NOT NULL AND TRIM(photoUri) != '' ORDER BY id"
                    ).use { cursor ->
                        while (cursor.moveToNext()) photos += "estimate_${cursor.getLong(0)}" to cursor.getString(1)
                    }
                    db.openHelper.readableDatabase.query(
                        "SELECT id, fittingPhotoUris FROM pattern_uses WHERE fittingPhotoUris != '' ORDER BY id"
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            cursor.getString(1).split('\n').filter { it.isNotBlank() }.forEachIndexed { index, uri ->
                                photos += "pattern_use_${cursor.getLong(0)}_${index}" to uri
                            }
                        }
                    }
                    photos.forEach { (entryName, uriText) ->
                        val photoUri = Uri.parse(uriText)
                        val input = context.contentResolver.openInputStream(photoUri)
                            ?: throw IllegalStateException("یکی از عکس‌های لباس یا اصلاحات قابل خواندن نیست؛ عکس را دوباره انتخاب کن و پشتیبان بگیر.")
                        zip.putNextEntry(ZipEntry("photos/$entryName.img"))
                        val copiedBytes = input.use { it.copyTo(zip) }
                        totalBackupBytes += copiedBytes
                        require(totalBackupBytes <= MAX_BACKUP_BYTES) {
                            "حجم اطلاعات و عکس‌های نسخه پشتیبان از حد مجاز بیشتر است."
                        }
                        require(copiedBytes > 0L) {
                            "یکی از عکس‌های لباس یا اصلاحات خالی است؛ پشتیبان‌گیری متوقف شد."
                        }
                        zip.closeEntry()
                    }
                    zip.finish()
                }
            }
        }

    suspend fun restore(context: Context, db: AppDatabase, sourceUri: Uri): AppDatabase =
        withContext(Dispatchers.IO) {
            val incoming = File(context.cacheDir, "restore_incoming.db")
            val staged = File(context.getDatabasePath(DATABASE_NAME).parentFile, "$DATABASE_NAME.restore_new")
            val target = context.getDatabasePath(DATABASE_NAME)
            val rollback = File(target.parentFile, "$DATABASE_NAME.restore_previous")
            val restoredPhotos = mutableListOf<Pair<String, File>>()
            val photoFolder = File(context.filesDir, "restored_garment_photos_${System.currentTimeMillis()}")
            var wasZipBackup = false
            var restoreCompleted = false
            try {
                context.contentResolver.openInputStream(sourceUri).use { input ->
                    requireNotNull(input) { "فایل انتخاب‌شده قابل خواندن نیست." }
                    val buffered = java.io.BufferedInputStream(input)
                    buffered.mark(SQLITE_HEADER.size)
                    val header = ByteArray(SQLITE_HEADER.size)
                    val read = buffered.read(header)
                    buffered.reset()
                    if (read == SQLITE_HEADER.size && header.contentEquals(SQLITE_HEADER)) {
                        FileOutputStream(incoming).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            var total = 0L
                            while (true) {
                                val count = buffered.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total + SQLITE_HEADER.size <= MAX_BACKUP_BYTES) {
                                    "حجم فایل پایگاه داده پشتیبان بیش از حد مجاز است."
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                    } else {
                        wasZipBackup = true
                        ZipInputStream(buffered).use { zip ->
                            var total = 0L
                            var foundDatabase = false
                            while (true) {
                                val entry = zip.nextEntry ?: break
                                require(!entry.isDirectory && !entry.name.startsWith("/") && !entry.name.contains("..")) {
                                    "ساختار فایل پشتیبان نامعتبر است."
                                }
                                when {
                                    entry.name == "database/main.db" -> {
                                        require(!foundDatabase) { "فایل پایگاه داده در بسته پشتیبان تکراری است." }
                                        FileOutputStream(incoming).use { out ->
                                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                            while (true) {
                                                val n = zip.read(buffer); if (n < 0) break
                                                total += n; require(total <= MAX_BACKUP_BYTES) { "حجم فایل پشتیبان بیش از حد مجاز است." }
                                                out.write(buffer, 0, n)
                                            }
                                        }
                                        foundDatabase = true
                                    }
                                    entry.name.startsWith("photos/") && entry.name.endsWith(".img") -> {
                                        val key = entry.name.removePrefix("photos/").removeSuffix(".img")
                                        require(key.matches(Regex("(?:[0-9]+_(?:before|after)|old_order_[0-9]+|garment_[0-9]+|pattern_[0-9]+|estimate_[0-9]+|pattern_use_[0-9]+_[0-9]+)"))) { "نام یکی از عکس‌های پشتیبان نامعتبر است." }
                                        photoFolder.mkdirs()
                                        val photoFile = File(photoFolder, "$key.img")
                                        var photoBytes = 0L
                                        FileOutputStream(photoFile).use { out ->
                                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                            while (true) {
                                                val n = zip.read(buffer); if (n < 0) break
                                                total += n
                                                photoBytes += n
                                                require(total <= MAX_BACKUP_BYTES) { "حجم فایل پشتیبان بیش از حد مجاز است." }
                                                out.write(buffer, 0, n)
                                            }
                                        }
                                        require(photoBytes > 0L) { "یکی از عکس‌های فایل پشتیبان خالی یا خراب است." }
                                        require(restoredPhotos.none { it.first == key }) { "یک عکس در فایل پشتیبان تکراری است." }
                                        restoredPhotos.add(key to photoFile)
                                    }
                                    else -> throw IllegalArgumentException("فایل پشتیبان شامل ورودی ناشناخته یا پشتیبانی‌نشده است.")
                                }
                                zip.closeEntry()
                            }
                            require(foundDatabase) { "فایل پایگاه داده در بسته پشتیبان پیدا نشد." }
                        }
                    }
                }
                validateBackup(incoming)
                if (wasZipBackup) validateArchivedPhotos(incoming, restoredPhotos)
                staged.parentFile?.mkdirs()
                incoming.copyTo(staged, overwrite = true)
                AppDatabase.closeAndReset()
                rollback.delete()
                if (target.exists()) {
                    require(target.renameTo(rollback)) { "تهیه نسخه احتیاطی از پایگاه داده فعلی ناموفق بود؛ بازیابی متوقف شد." }
                }
                try {
                    require(staged.renameTo(target)) { "جایگزینی پایگاه داده انجام نشد." }
                    // Repoint archived photo evidence to app-private files so it remains available offline.
                    if (restoredPhotos.isNotEmpty()) {
                        val rawDb = SQLiteDatabase.openDatabase(target.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
                        try {
                            restoredPhotos.forEach { (key, photo) ->
                                if (key.startsWith("old_order_")) {
                                    val orderId = key.removePrefix("old_order_").toLong()
                                    rawDb.execSQL("UPDATE orders SET measurementNotebookPhotoUri = ? WHERE id = ?", arrayOf(Uri.fromFile(photo).toString(), orderId))
                                } else if (key.startsWith("garment_")) {
                                    val garmentId = key.removePrefix("garment_").toLong()
                                    rawDb.execSQL("UPDATE garments SET photoUri = ? WHERE id = ?", arrayOf(Uri.fromFile(photo).toString(), garmentId))
                                } else if (key.startsWith("estimate_")) {
                                    val estimateId = key.removePrefix("estimate_").toLong()
                                    rawDb.execSQL("UPDATE sewing_estimates SET photoUri = ? WHERE id = ?", arrayOf(Uri.fromFile(photo).toString(), estimateId))
                                } else if (key.startsWith("pattern_use_")) {
                                    val parts = key.removePrefix("pattern_use_").split('_')
                                    val useId = parts[0].toLong()
                                    val index = parts[1].toInt()
                                    rawDb.rawQuery("SELECT fittingPhotoUris FROM pattern_uses WHERE id = ?", arrayOf(useId.toString())).use { cursor ->
                                        if (cursor.moveToFirst()) {
                                            val uris = cursor.getString(0).split('\n').toMutableList()
                                            while (uris.size <= index) uris.add("")
                                            uris[index] = Uri.fromFile(photo).toString()
                                            rawDb.execSQL("UPDATE pattern_uses SET fittingPhotoUris = ? WHERE id = ?", arrayOf(uris.joinToString("\n"), useId))
                                        }
                                    }
                                } else if (key.startsWith("pattern_")) {
                                    val patternId = key.removePrefix("pattern_").toLong()
                                    rawDb.execSQL("UPDATE sewing_patterns SET photoUri = ? WHERE id = ?", arrayOf(Uri.fromFile(photo).toString(), patternId))
                                } else {
                                    val parts = key.split('_')
                                    val column = if (parts[1] == "before") "beforePhotoUri" else "afterPhotoUri"
                                    rawDb.execSQL("UPDATE garment_corrections SET $column = ? WHERE id = ?", arrayOf(Uri.fromFile(photo).toString(), parts[0].toLong()))
                                }
                            }
                        } finally { rawDb.close() }
                    }
                    val restored = AppDatabase.get(context)
                    restored.openHelper.writableDatabase
                    rollback.delete()
                    restoreCompleted = true
                    restored
                } catch (failure: Exception) {
                    AppDatabase.closeAndReset()
                    target.delete()
                    if (rollback.exists()) rollback.renameTo(target)
                    runCatching { AppDatabase.get(context).also { it.openHelper.writableDatabase } }
                    throw IllegalStateException(
                        "بازیابی انجام نشد؛ پایگاه داده قبلی بازگردانده شد. علت: ${failure.localizedMessage ?: "خطای نامشخص"}",
                        failure
                    )
                }
            } finally {
                incoming.delete()
                staged.delete()
                if (!restoreCompleted) photoFolder.deleteRecursively()
            }
        }

    /**
     * A ZIP backup must contain every photo referenced by its database.
     * Without this check a restore could appear successful while showing broken photo links.
     */
    private fun validateArchivedPhotos(databaseFile: File, photos: List<Pair<String, File>>) {
        val expected = mutableSetOf<String>()
        val checkDb = SQLiteDatabase.openDatabase(databaseFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            fun columns(table: String): Set<String> {
                val result = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`$table`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) result += cursor.getString(nameIndex)
                }
                return result
            }
            val orderColumns = columns("orders")
            if ("measurementNotebookPhotoUri" in orderColumns) {
                checkDb.rawQuery("SELECT id FROM orders WHERE measurementNotebookPhotoUri IS NOT NULL AND TRIM(measurementNotebookPhotoUri) != ''", null).use { cursor ->
                    while (cursor.moveToNext()) expected += "old_order_${cursor.getLong(0)}"
                }
            }
            val garmentColumns = columns("garments")
            if ("photoUri" in garmentColumns) {
                checkDb.rawQuery("SELECT id FROM garments WHERE photoUri IS NOT NULL AND TRIM(photoUri) != ''", null).use { cursor ->
                    while (cursor.moveToNext()) expected += "garment_${cursor.getLong(0)}"
                }
            }
            if ("photoUri" in columns("sewing_patterns")) {
                checkDb.rawQuery("SELECT id FROM sewing_patterns WHERE photoUri IS NOT NULL AND TRIM(photoUri) != ''", null).use { cursor ->
                    while (cursor.moveToNext()) expected += "pattern_${cursor.getLong(0)}"
                }
            }
            if ("photoUri" in columns("sewing_estimates")) {
                checkDb.rawQuery("SELECT id FROM sewing_estimates WHERE photoUri IS NOT NULL AND TRIM(photoUri) != ''", null).use { cursor ->
                    while (cursor.moveToNext()) expected += "estimate_${cursor.getLong(0)}"
                }
            }
            if ("fittingPhotoUris" in columns("pattern_uses")) {
                checkDb.rawQuery("SELECT id, fittingPhotoUris FROM pattern_uses WHERE fittingPhotoUris != ''", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        cursor.getString(1).split('\n').forEachIndexed { index, uri ->
                            if (uri.isNotBlank()) expected += "pattern_use_${cursor.getLong(0)}_${index}"
                        }
                    }
                }
            }
            val correctionColumns = columns("garment_corrections")
            if ("beforePhotoUri" in correctionColumns || "afterPhotoUri" in correctionColumns) {
                val beforeExpr = if ("beforePhotoUri" in correctionColumns) "beforePhotoUri" else "NULL"
                val afterExpr = if ("afterPhotoUri" in correctionColumns) "afterPhotoUri" else "NULL"
                checkDb.rawQuery(
                    "SELECT id, $beforeExpr, $afterExpr FROM garment_corrections ORDER BY id", null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        if (!cursor.isNull(1) && cursor.getString(1).isNotBlank()) expected += "${id}_before"
                        if (!cursor.isNull(2) && cursor.getString(2).isNotBlank()) expected += "${id}_after"
                    }
                }
            }
        } finally {
            checkDb.close()
        }
        val actual = photos.map { it.first }.toSet()
        val missing = expected - actual
        require(missing.isEmpty()) {
            "پشتیبان ناقص است؛ ${missing.size} عکس ثبت‌شده در فایل وجود ندارد. از نسخه اصلی دوباره پشتیبان بگیرید."
        }
        require(photos.all { it.second.isFile && it.second.length() > 0L }) {
            "یکی از عکس‌های پشتیبان قابل بازیابی نیست."
        }
    }

    private fun validateBackup(file: File) {
        require(file.exists() && file.length() > SQLITE_HEADER.size) { "فایل پشتیبان خالی یا ناقص است." }
        require(file.length() <= MAX_BACKUP_BYTES) { "حجم فایل پایگاه داده پشتیبان بیش از حد مجاز است." }
        FileInputStream(file).use { input ->
            val header = ByteArray(SQLITE_HEADER.size)
            require(input.read(header) == header.size && header.contentEquals(SQLITE_HEADER)) {
                "این فایل، نسخه پشتیبان معتبر SQLite نیست."
            }
        }
        val checkDb = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            checkDb.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                require(cursor.moveToFirst() && cursor.getString(0) == "ok") {
                    "ساختار فایل پشتیبان سالم نیست."
                }
            }
            require(checkDb.version in MIN_SUPPORTED_SCHEMA_VERSION..CURRENT_SCHEMA_VERSION) {
                "نسخه ساختار این پشتیبان با برنامه سازگار نیست (نسخه فایل: ${checkDb.version})."
            }
            requiredColumns.forEach { (table, expected) ->
                val actual = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`$table`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) actual += cursor.getString(nameIndex)
                }
                require(actual.containsAll(expected)) {
                    "ساختار جدول $table در فایل پشتیبان کامل نیست."
                }
            }
            if (checkDb.version >= 8) {
                val paymentHistoryColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`payment_history`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) paymentHistoryColumns += cursor.getString(nameIndex)
                }
                require(paymentHistoryColumns.containsAll(setOf("id", "paymentId", "orderId", "action", "oldAmountToman", "newAmountToman", "oldPaymentDateJalali", "newPaymentDateJalali", "oldNote", "newNote", "changedAtMillis"))) {
                    "ساختار تاریخچه مالی پرداخت‌ها در فایل پشتیبان کامل نیست."
                }
                val repairColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`repair_orders`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) repairColumns += cursor.getString(nameIndex)
                }
                require(repairColumns.containsAll(setOf("id", "customerId", "garmentName", "repairDescription", "dueDateJalali", "priceToman", "status", "createdAt"))) {
                    "ساختار سفارش‌های تعمیرات در فایل پشتیبان کامل نیست."
                }
            }
            if (checkDb.version >= 9) {
                val repairPaymentColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`repair_payments`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) repairPaymentColumns += cursor.getString(nameIndex)
                }
                require(repairPaymentColumns.containsAll(setOf("id", "repairOrderId", "amountToman", "paymentDateJalali", "note", "createdAt"))) {
                    "ساختار پرداخت‌های تعمیرات در فایل پشتیبان کامل نیست."
                }
                val repairHistoryColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`repair_payment_history`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) repairHistoryColumns += cursor.getString(nameIndex)
                }
                require(repairHistoryColumns.containsAll(setOf("id", "repairPaymentId", "repairOrderId", "action", "oldAmountToman", "newAmountToman", "oldPaymentDateJalali", "newPaymentDateJalali", "oldNote", "newNote", "changedAtMillis"))) {
                    "ساختار تاریخچه پرداخت تعمیرات در فایل پشتیبان کامل نیست."
                }
            }
            if (checkDb.version >= 10) {
                val repairExpenseColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`repair_expenses`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) repairExpenseColumns += cursor.getString(nameIndex)
                }
                require(repairExpenseColumns.containsAll(setOf("id", "repairOrderId", "title", "amountToman", "expenseDateJalali", "note", "createdAt"))) {
                    "ساختار هزینه‌های تعمیرات در فایل پشتیبان کامل نیست."
                }
            }
            if (checkDb.version >= 7) {
                val orderHistoryColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`order_change_history`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) orderHistoryColumns += cursor.getString(nameIndex)
                }
                require(orderHistoryColumns.containsAll(setOf("id", "orderId", "oldTitle", "newTitle", "oldDescription", "newDescription", "oldDueDateJalali", "newDueDateJalali", "oldWageToman", "newWageToman", "changedAtMillis"))) {
                    "ساختار تاریخچه تغییرات سفارش در فایل پشتیبان کامل نیست."
                }
            }
            if (checkDb.version >= 6) {
                val historyColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`garment_stage_history`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) historyColumns += cursor.getString(nameIndex)
                }
                require(historyColumns.containsAll(setOf("id", "garmentId", "fromStage", "toStage", "changedAtMillis"))) {
                    "ساختار تاریخچه مراحل دوخت در فایل پشتیبان کامل نیست."
                }
            }
            if (checkDb.version >= 41) {
                val garmentColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`garments`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) garmentColumns += cursor.getString(nameIndex)
                }
                require("cuttingDateJalali" in garmentColumns) {
                    "ستون تاریخ برش لباس در فایل پشتیبان پیدا نشد."
                }
            }
            if (checkDb.version >= 43) {
                val garmentColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`garments`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) garmentColumns += cursor.getString(nameIndex)
                }
                require("sewingAssignmentsJson" in garmentColumns) {
                    "ستون مسئولیت چندمرحله‌ای خیاطان در فایل پشتیبان پیدا نشد."
                }
            }
            if (checkDb.version >= 42) {
                val garmentColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`garments`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) garmentColumns += cursor.getString(nameIndex)
                }
                require("dueDateJalali" in garmentColumns) {
                    "ستون موعد تحویل مستقل لباس در فایل پشتیبان پیدا نشد."
                }
            }
            if (checkDb.version >= 37) {
                val estimateColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`sewing_estimates`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) estimateColumns += cursor.getString(nameIndex)
                }
                require(estimateColumns.containsAll(setOf("urgentPercent", "urgentExtraToman"))) {
                    "ستون‌های اضافه‌اجرت سفارش فوری در فایل پشتیبان پیدا نشد."
                }
            }
            if (checkDb.version >= 36) {
                val staffPaymentColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`staff_payments`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) staffPaymentColumns += cursor.getString(nameIndex)
                }
                require("garmentId" in staffPaymentColumns) {
                    "ستون ارتباط پرداخت چرخکار با لباس در فایل پشتیبان پیدا نشد."
                }
            }
            if (checkDb.version >= 20) {
                val checkColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`garment_stage_checks`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) checkColumns += cursor.getString(nameIndex)
                }
                require(checkColumns.containsAll(setOf("id", "garmentId", "stage", "isCompleted", "completedAtMillis"))) {
                    "ساختار وضعیت مستقل مراحل لباس در فایل پشتیبان کامل نیست."
                }
            }
            if (checkDb.version >= 19) {
                val garmentColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`garments`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) garmentColumns += cursor.getString(nameIndex)
                }
                require("thirdFittingDateJalali" in garmentColumns) {
                    "ستون تاریخ پرو سوم در فایل پشتیبان پیدا نشد."
                }
            }
            if (checkDb.version >= 5) {
                val garmentColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`garments`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) garmentColumns += cursor.getString(nameIndex)
                }
                require(deliveredAtColumn in garmentColumns) { "ستون تاریخ تحویل لباس در فایل پشتیبان پیدا نشد." }
                if (checkDb.version >= 11) {
                    require("wageToman" in garmentColumns) { "ستون اجرت مستقل لباس در فایل پشتیبان پیدا نشد." }
                }
            }
            if (checkDb.version >= 11) {
                val measurementColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`customer_measurements`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) measurementColumns += cursor.getString(nameIndex)
                }
                require(measurementColumns.containsAll(setOf("id", "customerId", "garmentType", "measurementName", "measurementValue", "unit", "note", "createdAt"))) {
                    "ساختار اندازه‌گیری‌های اختصاصی مشتری در فایل پشتیبان کامل نیست."
                }
            }
            if (checkDb.version >= 12) {
                val snapshotColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`order_measurement_snapshots`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) snapshotColumns += cursor.getString(nameIndex)
                }
                val requiredSnapshotColumns = setOf("id", "orderId", "sourceMeasurementId", "garmentType", "measurementName", "measurementValue", "unit", "note", "capturedAt")
                require(snapshotColumns.containsAll(requiredSnapshotColumns)) {
                    "ساختار اندازه‌های ثبت‌شده در سفارش در فایل پشتیبان کامل نیست."
                }
                if (checkDb.version >= 13) require("garmentId" in snapshotColumns) {
                    "ستون ارتباط اندازه با لباس در فایل پشتیبان پیدا نشد."
                }
            }
            if (checkDb.version >= 14) {
                val correctionColumns = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`garment_corrections`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) correctionColumns += cursor.getString(nameIndex)
                }
                require(correctionColumns.containsAll(setOf("id", "garmentId", "fittingStage", "title", "description", "correctionDateJalali", "createdAtMillis", "beforePhotoUri", "afterPhotoUri"))) {
                    "ساختار توضیحات و اصلاحات لباس در فایل پشتیبان کامل نیست."
                }
            }
            if (checkDb.version >= 3) {
                val actual = mutableSetOf<String>()
                checkDb.rawQuery("PRAGMA table_info(`expenses`)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) actual += cursor.getString(nameIndex)
                }
                require(actual.containsAll(expenseColumns)) { "ساختار جدول هزینه‌ها در فایل پشتیبان کامل نیست." }
                if (checkDb.version >= 4) {
                    require(expenseTypeColumn in actual) { "ستون نوع هزینه در فایل پشتیبان پیدا نشد." }
                }
            }
        } finally {
            checkDb.close()
        }
    }
}
