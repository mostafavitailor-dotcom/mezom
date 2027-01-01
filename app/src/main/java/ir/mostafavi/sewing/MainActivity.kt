package ir.mostafavi.sewing

import android.os.Bundle
import android.net.Uri
import android.content.Intent
import android.speech.RecognizerIntent
import android.provider.ContactsContract
import android.widget.ImageView
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.FileOutputStream
import android.content.Context
import androidx.core.content.FileProvider
import java.io.File
import android.webkit.WebView
import android.webkit.WebViewClient
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.room.withTransaction
import ir.mostafavi.sewing.data.*
import kotlinx.coroutines.launch
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit


private data class GarmentWorkerAssignment(
    val staffId: Long,
    val stages: List<String>,
    val percent: String = "",
    val amountToman: String = "",
    val stageStatuses: Map<String, String> = emptyMap()
)

private val garmentWorkerStageStatuses = listOf(
    "واگذار شده به نیرو",
    "در حال انجام",
    "انجام‌شده و تحویل‌گرفته‌شده"
)

private val garmentWorkerStages = listOf(
    "لایه‌کوبی",
    "پرو اول",
    "پرو دوم",
    "تکمیل لباس بدون پرو",
    "تکمیل لباس با پرو",
    "سایر موارد"
)

private fun readGarmentWorkerAssignments(raw: String): List<GarmentWorkerAssignment> = runCatching {
    val array = org.json.JSONArray(raw)
    (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        val stagesArray = item.optJSONArray("stages") ?: org.json.JSONArray()
        val stages = (0 until stagesArray.length()).map { stagesArray.optString(it) }.filter { it in garmentWorkerStages }
        val staffId = item.optLong("staffId", -1L)
        val statusObject = item.optJSONObject("stageStatuses") ?: org.json.JSONObject()
        val statuses = stages.mapNotNull { stage ->
            statusObject.optString(stage).takeIf { it in garmentWorkerStageStatuses }?.let { stage to it }
        }.toMap()
        if (staffId <= 0L || stages.isEmpty()) null else GarmentWorkerAssignment(
            staffId, stages, item.optString("percent"), item.optString("amountToman"), statuses
        )
    }
}.getOrDefault(emptyList())

private fun writeGarmentWorkerAssignments(assignments: List<GarmentWorkerAssignment>): String {
    val array = org.json.JSONArray()
    assignments.forEach { assignment ->
        if (assignment.staffId > 0L && assignment.stages.isNotEmpty()) {
            val item = org.json.JSONObject()
            item.put("staffId", assignment.staffId)
            item.put("stages", org.json.JSONArray(assignment.stages))
            item.put("percent", assignment.percent)
            item.put("amountToman", assignment.amountToman)
            val statusObject = org.json.JSONObject()
            assignment.stageStatuses.forEach { (stage, status) ->
                if (stage in assignment.stages && status in garmentWorkerStageStatuses) statusObject.put(stage, status)
            }
            item.put("stageStatuses", statusObject)
            array.put(item)
        }
    }
    return array.toString()
}


private suspend fun syncGarmentAssignmentCommissions(
    dao: StaffCommissionDao,
    garmentId: Long,
    garmentName: String,
    wageToman: Long,
    oldAssignmentsJson: String,
    newAssignmentsJson: String,
    createdAtMillis: Long
) {
    val oldAssignments = readGarmentWorkerAssignments(oldAssignmentsJson)
    val newAssignments = readGarmentWorkerAssignments(newAssignmentsJson)
    (oldAssignments.map { it.staffId } + newAssignments.map { it.staffId }).distinct().forEach { staffId ->
        dao.deleteByEventKey("garment:$garmentId:assignment:$staffId")
    }
    newAssignments.forEach { assignment ->
        val enteredAmount = MoneyInput.parseNonNegative(assignment.amountToman)
        val enteredPercent = assignment.percent.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
        val amount = when {
            assignment.amountToman.isNotBlank() -> enteredAmount ?: 0L
            enteredPercent != null -> kotlin.math.round(wageToman.coerceAtLeast(0L) * enteredPercent / 100.0).toLong()
            else -> 0L
        }
        if (amount > 0L) {
            val percent = if (wageToman > 0L) amount.toDouble() * 100.0 / wageToman.toDouble() else (enteredPercent ?: 0.0)
            dao.insertIfAbsent(StaffCommission(
                staffId = assignment.staffId,
                garmentId = garmentId,
                eventKey = "garment:$garmentId:assignment:${assignment.staffId}",
                description = "${garmentName} • سهم خیاط بابت ${assignment.stages.joinToString("، ")}",
                baseAmountToman = wageToman.coerceAtLeast(0L),
                percent = percent,
                amountToman = amount,
                createdAtMillis = createdAtMillis
            ))
        }
    }
}

private fun safeTomanTotal(values: Iterable<Long>): Long = values.fold(0L) { total, value ->
    when {
        value > 0L && total > Long.MAX_VALUE - value -> Long.MAX_VALUE
        value < 0L && total < Long.MIN_VALUE - value -> Long.MIN_VALUE
        else -> total + value
    }
}

private fun safeTomanSubtract(left: Long, right: Long): Long = when {
    right < 0L && left > Long.MAX_VALUE + right -> Long.MAX_VALUE
    right > 0L && left < Long.MIN_VALUE + right -> Long.MIN_VALUE
    else -> left - right
}

private fun safeTomanMagnitude(value: Long): Long =
    if (value == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(value)

private fun createRateCategoryImage(context: Context, category: String, lines: List<String>, validity: String): Uri {
    val body = buildString {
        append("مزون مصطفوی\n")
        append("نرخ اجرت دوخت • $category\n")
        append("اعتبار از $validity\n\n")
        lines.forEach { append(it).append("\n") }
        append("\nقیمت‌ها اجرت شروع دوخت هستند. پارچه توسط مشتری تهیه می‌شود.\n")
        append("قیمت نهایی با توجه به مدل و جزئیات دوخت تعیین می‌شود.")
    }
    val width = 960
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(45, 35, 50)
        textSize = 39f
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    val layout = StaticLayout.Builder.obtain(body, 0, body.length, textPaint, width - 100)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setTextDirection(android.text.TextDirectionHeuristics.RTL)
        .setIncludePad(true)
        .setLineSpacing(12f, 1.15f)
        .build()
    val height = layout.height + 160
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.rgb(255, 250, 253))
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(105, 75, 160)
        style = Paint.Style.STROKE
        strokeWidth = 8f
    }
    canvas.drawRoundRect(22f, 22f, width - 22f, height - 22f, 34f, 34f, border)
    canvas.save()
    canvas.translate(50f, 70f)
    layout.draw(canvas)
    canvas.restore()
    val directory = File(context.cacheDir, "shared_receipts").apply { mkdirs() }
    val file = File(directory, "rate_" + System.currentTimeMillis() + ".png")
    FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
    return FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
}

fun createPhotoCaptureUri(context: Context, prefix: String): Uri {
    val directory = File(context.filesDir, "captured_images").apply { mkdirs() }
    val imageFile = File.createTempFile(prefix, ".jpg", directory)
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        imageFile
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
class MainActivity : ComponentActivity() {
    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        val request = OneTimeWorkRequestBuilder<AutoBackupWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            "mostafavi_automatic_backup",
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 5201)
        }
        setContent {
            var db by remember { mutableStateOf(AppDatabase.get(this@MainActivity)) }
            MaterialTheme {
                var tab by remember { mutableStateOf(11) }
                var lastBackPressedAt by remember { mutableLongStateOf(0L) }
                BackHandler {
                    if (tab != 11) {
                        tab = 11
                    } else {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastBackPressedAt <= 2000L) {
                            finish()
                        } else {
                            lastBackPressedAt = now
                            android.widget.Toast.makeText(this@MainActivity, "برای خروج، یک‌بار دیگر دکمه برگشت را بزنید", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                var customers by remember { mutableStateOf(emptyList<Customer>()) }
                var orders by remember { mutableStateOf(emptyList<SewingOrder>()) }
                var garments by remember { mutableStateOf(emptyList<Garment>()) }
                var payments by remember { mutableStateOf(emptyList<Payment>()) }
                var expenses by remember { mutableStateOf(emptyList<Expense>()) }
                var stageHistory by remember { mutableStateOf(emptyList<GarmentStageHistory>()) }
                var orderChangeHistory by remember { mutableStateOf(emptyList<OrderChangeHistory>()) }
                var paymentHistory by remember { mutableStateOf(emptyList<PaymentHistory>()) }
                var repairs by remember { mutableStateOf(emptyList<RepairOrder>()) }
                var repairPayments by remember { mutableStateOf(emptyList<RepairPayment>()) }
                var repairPaymentHistory by remember { mutableStateOf(emptyList<RepairPaymentHistory>()) }
                var repairExpenses by remember { mutableStateOf(emptyList<RepairExpense>()) }
                var customerMeasurements by remember { mutableStateOf(emptyList<CustomerMeasurement>()) }
                var measurementTemplates by remember { mutableStateOf(emptyList<MeasurementTemplate>()) }
                var orderMeasurementSnapshots by remember { mutableStateOf(emptyList<OrderMeasurementSnapshot>()) }
                var garmentCorrections by remember { mutableStateOf(emptyList<GarmentCorrection>()) }
                var garmentStageChecks by remember { mutableStateOf(emptyList<GarmentStageCheck>()) }
                var patternCovers by remember { mutableStateOf(emptyList<PatternCover>()) }
                var sewingPatterns by remember { mutableStateOf(emptyList<SewingPattern>()) }
                var staffMembers by remember { mutableStateOf(emptyList<StaffMember>()) }
                var staffPayments by remember { mutableStateOf(emptyList<StaffPayment>()) }
                var staffCommissions by remember { mutableStateOf(emptyList<StaffCommission>()) }
                var commissionSettings by remember { mutableStateOf(CommissionSettings()) }
                var rateSheets by remember { mutableStateOf(emptyList<RateSheet>()) }
                var sewingEstimates by remember { mutableStateOf(emptyList<SewingEstimate>()) }
                var activeRates by remember { mutableStateOf(emptyList<SewingRate>()) }
                val activeRateSheet = rateSheets.firstOrNull { it.isActive }
                LaunchedEffect(db) { db.customerDao().observeAll().collect { customers = it } }
                LaunchedEffect(db) { db.orderDao().observeAll().collect { orders = it } }
                LaunchedEffect(db) { db.garmentDao().observeAll().collect { garments = it } }
                LaunchedEffect(db) { db.paymentDao().observeAll().collect { payments = it } }
                LaunchedEffect(db) { db.expenseDao().observeAll().collect { expenses = it } }
                LaunchedEffect(db) { db.garmentStageHistoryDao().observeAll().collect { stageHistory = it } }
                LaunchedEffect(db) { db.orderChangeHistoryDao().observeAll().collect { orderChangeHistory = it } }
                LaunchedEffect(db) { db.paymentHistoryDao().observeAll().collect { paymentHistory = it } }
                LaunchedEffect(db) { db.repairOrderDao().observeAll().collect { repairs = it } }
                LaunchedEffect(db) { db.repairPaymentDao().observeAll().collect { repairPayments = it } }
                LaunchedEffect(db) { db.repairPaymentHistoryDao().observeAll().collect { repairPaymentHistory = it } }
                LaunchedEffect(db) { db.repairExpenseDao().observeAll().collect { repairExpenses = it } }
                LaunchedEffect(db) { db.customerMeasurementDao().observeAll().collect { customerMeasurements = it } }
                LaunchedEffect(db) { db.measurementTemplateDao().observeAll().collect { measurementTemplates = it } }
                LaunchedEffect(db) { db.orderMeasurementSnapshotDao().observeAll().collect { orderMeasurementSnapshots = it } }
                LaunchedEffect(db) { db.garmentCorrectionDao().observeAll().collect { garmentCorrections = it } }
                LaunchedEffect(db) { db.garmentStageCheckDao().observeAll().collect { garmentStageChecks = it } }
                LaunchedEffect(db) { db.patternCoverDao().observeAll().collect { patternCovers = it } }
                LaunchedEffect(db) { db.sewingPatternDao().observeAll().collect { sewingPatterns = it } }
                LaunchedEffect(db) { db.sewingEstimateDao().observeAll().collect { sewingEstimates = it } }
                LaunchedEffect(db) { db.staffMemberDao().observeAll().collect { staffMembers = it } }
                LaunchedEffect(db) { db.staffPaymentDao().observeAll().collect { staffPayments = it } }
                LaunchedEffect(db) { db.staffCommissionDao().observeAll().collect { staffCommissions = it } }
                LaunchedEffect(db) { db.commissionSettingsDao().observe().collect { commissionSettings = it ?: CommissionSettings() } }
                LaunchedEffect(db) { if (db.commissionSettingsDao().get() == null) db.commissionSettingsDao().save(CommissionSettings()) }
                LaunchedEffect(db) {
                    db.withTransaction {
                        var sheets = db.rateSheetDao().getAll()
                        if (sheets.isEmpty()) {
                            val id = db.rateSheetDao().insert(RateSheet(title = "نرخ‌نامه اول", effectiveFromJalali = "1405/09/01", isActive = true))
                            val initial = listOf(
                                Triple("کت و کت‌وشلوار", "کت ساده بدون آستر", 2500000L),
                                Triple("کت و کت‌وشلوار", "کت با آستر جلو", 3000000L),
                                Triple("کت و کت‌وشلوار", "کت با آستر کامل", 4500000L),
                                Triple("کت و کت‌وشلوار", "کت‌وشلوار ساده بدون آستر", 3500000L),
                                Triple("کت و کت‌وشلوار", "کت‌وشلوار با آستر جلو", 4000000L),
                                Triple("کت و کت‌وشلوار", "کت‌وشلوار با آستر کامل", 5500000L),
                                Triple("شلوار زنانه", "شلوار کمرکش ساده", 700000L),
                                Triple("شلوار زنانه", "شلوار کمردار ساده", 1000000L),
                                Triple("شلوار زنانه", "شلوار پیله‌دار", 1200000L),
                                Triple("شلوار زنانه", "شلوار با جیب جلو", 1300000L),
                                Triple("شلوار زنانه", "شلوار پیله‌دار با جیب جلو", 1500000L),
                                Triple("شلوار زنانه", "شلوار با جیب جلو و پشت", 1500000L),
                                Triple("پیراهن مجلسی", "پارچه ساده، بدون آستر", 4000000L),
                                Triple("پیراهن مجلسی", "پارچه ساده، با آستر", 5000000L),
                                Triple("پیراهن مجلسی", "پارچه کارشده، بدون آستر", 7000000L),
                                Triple("پیراهن مجلسی", "پارچه کارشده، با آستر", 10000000L),
                                Triple("پیراهن مجلسی", "پارچه ساده، با زیرسارافن", 10000000L),
                                Triple("پیراهن مجلسی", "پارچه کارشده، با زیرسارافن", 15000000L),
                                Triple("لباس روزمره", "مانتو", 1500000L),
                                Triple("لباس روزمره", "شومیز", 1000000L),
                                Triple("لباس روزمره", "سارافن", 1000000L),
                                Triple("لباس روزمره", "تاپ", 700000L),
                                Triple("لباس روزمره", "جلیقه", 1000000L),
                                Triple("لباس روزمره", "دامن کم‌چین", 700000L),
                                Triple("لباس روزمره", "دامن کمردار", 1000000L),
                                Triple("لباس روزمره", "اورال یا سرهمی", 2500000L),
                                Triple("لباس زمستانی", "پالتو، بارانی و ترنچ ساده بدون آستر", 3000000L),
                                Triple("لباس زمستانی", "پالتو، بارانی و ترنچ با آستر کامل", 5000000L),
                                Triple("لباس زمستانی", "پافر", 3500000L),
                                Triple("لباس زمستانی", "کاپشن", 3500000L),
                                Triple("لباس زمستانی", "هودی", 1500000L),
                                Triple("لباس زمستانی", "سویشرت", 1500000L),
                                Triple("لباس زمستانی", "شنل", 2000000L),
                                Triple("لباس زمستانی", "پانچو", 2000000L),
                                Triple("لباس زمستانی", "جلیقه پشمی", 1000000L),
                                Triple("لباس زمستانی", "جلیقه پفی", 2000000L),
                                Triple("لباس زمستانی", "مانتوی زمستانی با پارچه ضخیم", 2000000L),
                                Triple("لباس زمستانی", "شلوار ضخیم", 1500000L)
                            )
                            db.sewingRateDao().insertAll(initial.map { (category, model, price) -> SewingRate(rateSheetId = id, category = category, model = model, basePriceToman = price) })
                        } else {
                            val active = sheets.firstOrNull { it.isActive } ?: sheets.maxBy { it.id }
                            if (db.sewingRateDao().getForSheet(active.id).isEmpty()) {
                                val initial = listOf(
                                    Triple("کت و کت‌وشلوار", "کت ساده بدون آستر", 2500000L), Triple("کت و کت‌وشلوار", "کت با آستر جلو", 3000000L), Triple("کت و کت‌وشلوار", "کت با آستر کامل", 4500000L),
                                    Triple("کت و کت‌وشلوار", "کت‌وشلوار ساده بدون آستر", 3500000L), Triple("کت و کت‌وشلوار", "کت‌وشلوار با آستر جلو", 4000000L), Triple("کت و کت‌وشلوار", "کت‌وشلوار با آستر کامل", 5500000L),
                                    Triple("شلوار زنانه", "شلوار کمرکش ساده", 700000L), Triple("شلوار زنانه", "شلوار کمردار ساده", 1000000L), Triple("شلوار زنانه", "شلوار پیله‌دار", 1200000L), Triple("شلوار زنانه", "شلوار با جیب جلو", 1300000L), Triple("شلوار زنانه", "شلوار پیله‌دار با جیب جلو", 1500000L), Triple("شلوار زنانه", "شلوار با جیب جلو و پشت", 1500000L),
                                    Triple("پیراهن مجلسی", "پارچه ساده، بدون آستر", 4000000L), Triple("پیراهن مجلسی", "پارچه ساده، با آستر", 5000000L), Triple("پیراهن مجلسی", "پارچه کارشده، بدون آستر", 7000000L), Triple("پیراهن مجلسی", "پارچه کارشده، با آستر", 10000000L), Triple("پیراهن مجلسی", "پارچه ساده، با زیرسارافن", 10000000L), Triple("پیراهن مجلسی", "پارچه کارشده، با زیرسارافن", 15000000L),
                                    Triple("لباس روزمره", "مانتو", 1500000L), Triple("لباس روزمره", "شومیز", 1000000L), Triple("لباس روزمره", "سارافن", 1000000L), Triple("لباس روزمره", "تاپ", 700000L), Triple("لباس روزمره", "جلیقه", 1000000L), Triple("لباس روزمره", "دامن کم‌چین", 700000L), Triple("لباس روزمره", "دامن کمردار", 1000000L), Triple("لباس روزمره", "اورال یا سرهمی", 2500000L),
                                    Triple("لباس زمستانی", "پالتو، بارانی و ترنچ ساده بدون آستر", 3000000L), Triple("لباس زمستانی", "پالتو، بارانی و ترنچ با آستر کامل", 5000000L), Triple("لباس زمستانی", "پافر", 3500000L), Triple("لباس زمستانی", "کاپشن", 3500000L), Triple("لباس زمستانی", "هودی", 1500000L), Triple("لباس زمستانی", "سویشرت", 1500000L), Triple("لباس زمستانی", "شنل", 2000000L), Triple("لباس زمستانی", "پانچو", 2000000L), Triple("لباس زمستانی", "جلیقه پشمی", 1000000L), Triple("لباس زمستانی", "جلیقه پفی", 2000000L), Triple("لباس زمستانی", "مانتوی زمستانی با پارچه ضخیم", 2000000L), Triple("لباس زمستانی", "شلوار ضخیم", 1500000L)
                                )
                                db.sewingRateDao().insertAll(initial.map { (category, model, price) -> SewingRate(rateSheetId = active.id, category = category, model = model, basePriceToman = price) })
                            }
                        }
                    }
                }
                LaunchedEffect(db) { db.rateSheetDao().observeAll().collect { rateSheets = it } }
                LaunchedEffect(db, activeRateSheet?.id) { val id = activeRateSheet?.id; if (id != null) db.sewingRateDao().observeForSheet(id).collect { activeRates = it } else activeRates = emptyList() }
                LaunchedEffect(orders, garments) {
                    DeliveryReminderScheduler.scheduleAll(this@MainActivity, orders, garments)
                }
                Scaffold(
                    topBar = { TopAppBar(
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Image(painter = painterResource(id = R.drawable.mezon_logo), contentDescription = "لوگوی مزون مصطفوی", modifier = Modifier.size(40.dp), contentScale = ContentScale.Fit)
                                Text("مزون مصطفوی")
                            }
                        },
                        actions = {
                            if (tab != 11) {
                                TextButton(onClick = { tab = 11 }) { Text("خانه", style = MaterialTheme.typography.titleMedium) }
                            }
                        }
                    ) },
                ) { padding ->
                    when (tab) {
                        11 -> MainMenuDashboard(
                            orders = orders, garments = garments, payments = payments,
                            repairPayments = repairPayments, expenses = expenses, staffPayments = staffPayments,
                            staffCommissions = staffCommissions,
                            onSelect = { tab = it }
                        )
                        0 -> CustomerScreen(customers, orders, customerMeasurements, measurementTemplates, garments, garmentCorrections, orderMeasurementSnapshots, repairs, payments, repairPayments, sewingEstimates, Modifier.padding(padding),
                            onSave = { n, p, book, page -> lifecycleScope.launch { db.customerDao().insert(Customer(fullName = n, phone = p, notebookName = book, notebookPage = page)) } },
                            onUpdate = { customer -> lifecycleScope.launch { db.customerDao().update(customer) } },
                            onAddMeasurement = { measurement -> lifecycleScope.launch {
                                if (measurement.garmentType.isNotBlank() && measurement.measurementName.isNotBlank()) {
                                    db.measurementTemplateDao().insert(MeasurementTemplate(garmentType = measurement.garmentType.trim(), measurementName = measurement.measurementName.trim(), unit = measurement.unit.ifBlank { "سانتی‌متر" }))
                                }
                                db.customerMeasurementDao().insert(measurement)
                            } },
                            onUpdateMeasurement = { measurement -> lifecycleScope.launch { db.customerMeasurementDao().update(measurement) } },
                            onDeleteMeasurement = { measurement -> lifecycleScope.launch { db.customerMeasurementDao().deleteById(measurement.id) } },
                            onOpenMeasurements = { tab = 10 }
                        )
                        1 -> OrderScreen(
                            customers, orders, garments, payments, orderChangeHistory, paymentHistory, orderMeasurementSnapshots, customerMeasurements, patternCovers, sewingPatterns, staffPayments, staffCommissions, staffMembers, activeRates, activeRateSheet, Modifier.padding(padding),
                            onSave = { customerId, garmentDrafts, description, due, advance, advanceMethod, initialStage, orderDate, advanceDate, deliveredDate, copySavedMeasurements ->
                                lifecycleScope.launch {
                                    db.withTransaction {
                                        val cleanDrafts = garmentDrafts.filter { it.name.isNotBlank() }
                                        val orderTitle = cleanDrafts.joinToString("، ") { it.name.trim() }
                                        val totalWage = safeTomanTotal(cleanDrafts.map { MoneyInput.parseNonNegative(it.wageToman) ?: 0L })
                                        val historicalOrderMillis = JalaliDate.toEpochMillis(orderDate) ?: System.currentTimeMillis()
                                        val historicalDeliveryMillis = JalaliDate.toEpochMillis(deliveredDate) ?: historicalOrderMillis
                                        val orderId = db.orderDao().insert(SewingOrder(
                                            customerId = customerId, title = orderTitle,
                                            description = description, dueDateJalali = due, wageToman = totalWage,
                                            createdAt = historicalOrderMillis
                                        ))
                                        if (copySavedMeasurements) {
                                            val sourceMeasurements = db.customerMeasurementDao().getForCustomer(customerId)
                                                .filter { it.measurementValue.isNotBlank() }
                                            if (sourceMeasurements.isNotEmpty()) {
                                                db.orderMeasurementSnapshotDao().insertAll(sourceMeasurements.map { measurement ->
                                                    OrderMeasurementSnapshot(
                                                        orderId = orderId,
                                                        sourceMeasurementId = measurement.id,
                                                        garmentType = measurement.garmentType,
                                                        measurementName = measurement.measurementName,
                                                        measurementValue = measurement.measurementValue,
                                                        unit = measurement.unit,
                                                        note = measurement.note,
                                                        capturedAt = historicalOrderMillis
                                                    )
                                                })
                                            }
                                        }
                                        if (advance > 0L) {
                                            val today = JalaliDate.today()
                                            val paymentId = db.paymentDao().insert(Payment(
                                                orderId = orderId, amountToman = advance,
                                                paymentDateJalali = advanceDate, note = "بیعانه هنگام ثبت سفارش", paymentMethod = advanceMethod
                                            ))
                                            db.paymentHistoryDao().insert(PaymentHistory(
                                                paymentId = paymentId, orderId = orderId, action = "ثبت اولیه",
                                                newAmountToman = advance, newPaymentDateJalali = advanceDate,
                                                newNote = "بیعانه هنگام ثبت سفارش",
                                                changedAtMillis = JalaliDate.toEpochMillis(advanceDate) ?: historicalOrderMillis
                                            ))
                                        }
                                        cleanDrafts.forEach { draft ->
                                            val garmentId = db.garmentDao().insert(Garment(
                                                orderId = orderId, garmentName = draft.name.trim(),
                                                fabric = draft.fabric.trim(), details = draft.details.trim(),
                                                dueDateJalali = JalaliDate.normalize(draft.dueDateJalali).orEmpty().ifBlank { JalaliDate.normalize(due).orEmpty() },
                                                stage = draft.stage,
                                                deliveredAtMillis = if (GarmentWorkflowStages.isDelivered(draft.stage)) historicalDeliveryMillis else null,
                                                wageToman = MoneyInput.parseNonNegative(draft.wageToman) ?: 0L,
                                                sewingAssignedStaffId = draft.sewingAssignedStaffId,
                                                sewingAssignmentsJson = draft.sewingAssignmentsJson,
                                                sewingAssignedToSelf = draft.sewingAssignedToSelf,
                                                sewingWorkerPercent = if (draft.sewingAssignedStaffId != null) ((MoneyInput.parseNonNegative(draft.sewingWorkerPercent) ?: 0L).toDouble().coerceIn(0.0, 100.0)) else null,
                                                suppliesCostToman = MoneyInput.parseNonNegative(draft.suppliesCostToman) ?: 0L,
                                                laborCostToman = MoneyInput.parseNonNegative(draft.laborCostToman) ?: 0L,
                                                otherCostToman = MoneyInput.parseNonNegative(draft.otherCostToman) ?: 0L,
                                                suppliesCostDescription = draft.suppliesCostDescription.trim(),
                                                extraWageDescription = draft.extraWageDescription.trim(),
                                                otherCostDescription = draft.otherCostDescription.trim(),
                                                photoUri = draft.photoUri, patternId = draft.patternId
                                            ))
                                            syncGarmentAssignmentCommissions(
                                                db.staffCommissionDao(), garmentId, draft.name.trim(),
                                                MoneyInput.parseNonNegative(draft.wageToman) ?: 0L,
                                                "", draft.sewingAssignmentsJson, historicalOrderMillis
                                            )
                                            val workerPaid = MoneyInput.parseNonNegative(draft.sewingWorkerPaidToman) ?: 0L
                                            if (workerPaid > 0L && draft.sewingAssignedStaffId != null) {
                                                db.staffPaymentDao().insert(StaffPayment(
                                                    staffId = draft.sewingAssignedStaffId,
                                                    amountToman = workerPaid,
                                                    paymentDateJalali = orderDate,
                                                    note = "پرداخت چرخکاری: " + draft.name.trim() + " • سفارش #" + orderId,
                                                    garmentId = garmentId
                                                ))
                                            }
                                            val workerPercent = if (draft.sewingAssignedStaffId != null) (MoneyInput.parseNonNegative(draft.sewingWorkerPercent)?.toDouble()?.coerceIn(0.0, 100.0) ?: 0.0) else null
                                            if (draft.sewingAssignmentsJson.isBlank() && draft.sewingAssignedStaffId != null && workerPercent != null) {
                                                val base = MoneyInput.parseNonNegative(draft.wageToman) ?: 0L
                                                db.staffCommissionDao().insertIfAbsent(StaffCommission(
                                                    staffId = draft.sewingAssignedStaffId, garmentId = garmentId,
                                                    eventKey = "garment:$garmentId:assigned",
                                                    description = "${draft.name.trim()} • سهم خیاط در ثبت سفارش",
                                                    baseAmountToman = base, percent = workerPercent,
                                                    amountToman = kotlin.math.round(base * workerPercent / 100.0).toLong(),
                                                    createdAtMillis = historicalOrderMillis
                                                ))
                                            }
                                            db.garmentStageHistoryDao().insert(GarmentStageHistory(
                                                garmentId = garmentId, fromStage = "—",
                                                toStage = draft.stage,
                                                changedAtMillis = historicalOrderMillis
                                            ))
                                            val initialStageIndex = GarmentWorkflowStages.indexOf(draft.stage)
                                            GarmentWorkflowStages.ordered.take(initialStageIndex + 1).forEach { completedStage ->
                                                db.garmentStageCheckDao().upsert(GarmentStageCheck(
                                                    garmentId = garmentId,
                                                    stage = completedStage,
                                                    isCompleted = true,
                                                    completedAtMillis = historicalOrderMillis
                                                ))
                                            }
                                            draft.patternId?.let { patternId ->
                                                db.patternUseDao().insert(PatternUse(
                                                    patternId = patternId, customerId = customerId,
                                                    dateJalali = orderDate,
                                                    note = "انتخاب‌شده هنگام ثبت سفارش #$orderId",
                                                    createdAt = historicalOrderMillis
                                                ))
                                            }
                                        }
                                        val capturedMeasurements = db.customerMeasurementDao().getForCustomer(customerId)
                                        val createdGarments = db.garmentDao().getForOrderOnce(orderId)
                                        val garmentMeasurements = mutableListOf<OrderMeasurementSnapshot>()
                                        cleanDrafts.forEachIndexed { index, draft ->
                                            val garment = createdGarments.getOrNull(index) ?: return@forEachIndexed
                                            capturedMeasurements.filter { m ->
                                                m.garmentType.isBlank() || m.garmentType.trim().equals(draft.name.trim(), ignoreCase = true)
                                            }.forEach { m -> garmentMeasurements += OrderMeasurementSnapshot(orderId = orderId,
                                                garmentId = garment.id, sourceMeasurementId = m.id,
                                                garmentType = draft.name.trim(), measurementName = m.measurementName,
                                                measurementValue = m.measurementValue, unit = m.unit, note = m.note)
                                            }
                                        }
                                        db.orderMeasurementSnapshotDao().insertAll(garmentMeasurements)
                                    }
                                }
                            },
                            onSaveOld = { customerId, model, fabric, receivedWage, measurementPhotoUri, selectedLegacyDate -> lifecycleScope.launch {
                                db.withTransaction {
                                    val legacyJalaliDate = JalaliDate.dateOf(selectedLegacyDate)
                                    val orderId = db.orderDao().insert(SewingOrder(customerId = customerId, title = model, wageToman = receivedWage, createdAt = selectedLegacyDate, measurementNotebookPhotoUri = measurementPhotoUri))
                                    val garmentId = db.garmentDao().insert(Garment(orderId = orderId, garmentName = model, fabric = fabric, stage = GarmentWorkflowStages.DELIVERED, deliveredAtMillis = selectedLegacyDate, wageToman = receivedWage))
                                    val paymentId = db.paymentDao().insert(Payment(orderId = orderId, amountToman = receivedWage, paymentDateJalali = legacyJalaliDate, note = "اجرت دریافتی هنگام ثبت سفارش قدیمی", paymentMethod = "نقدی", createdAt = selectedLegacyDate))
                                    db.paymentHistoryDao().insert(PaymentHistory(paymentId = paymentId, orderId = orderId, action = "ثبت اولیه", newAmountToman = receivedWage, newPaymentDateJalali = legacyJalaliDate, newNote = "اجرت دریافتی هنگام ثبت سفارش قدیمی", changedAtMillis = selectedLegacyDate))
                                    db.garmentStageHistoryDao().insert(GarmentStageHistory(garmentId = garmentId, fromStage = "—", toStage = GarmentWorkflowStages.DELIVERED, changedAtMillis = selectedLegacyDate))
                                    GarmentWorkflowStages.ordered.forEach { stage -> db.garmentStageCheckDao().upsert(GarmentStageCheck(garmentId = garmentId, stage = stage, isCompleted = true, completedAtMillis = selectedLegacyDate)) }
                                }
                            } },
                            onUpdate = { order, drafts, advance, advanceDate, advanceMethod -> lifecycleScope.launch {
                                db.withTransaction {
                                    val previous = db.orderDao().getById(order.id)
                                    val cleanDrafts = drafts.filter { it.name.isNotBlank() }
                                    val totalWage = safeTomanTotal(cleanDrafts.map { MoneyInput.parseNonNegative(it.wageToman) ?: 0L })
                                    val updatedOrder = order.copy(wageToman = totalWage)
                                    if (previous != null && (previous.title != updatedOrder.title || previous.description != updatedOrder.description || previous.dueDateJalali != updatedOrder.dueDateJalali || previous.wageToman != updatedOrder.wageToman)) {
                                        db.orderChangeHistoryDao().insert(OrderChangeHistory(orderId = order.id, oldTitle = previous.title, newTitle = updatedOrder.title, oldDescription = previous.description, newDescription = updatedOrder.description, oldDueDateJalali = previous.dueDateJalali, newDueDateJalali = updatedOrder.dueDateJalali, oldWageToman = previous.wageToman, newWageToman = updatedOrder.wageToman))
                                    }
                                    db.orderDao().update(updatedOrder)
                                    val existingGarments = db.garmentDao().getForOrderOnce(order.id)
                                    val retainedGarmentIds = cleanDrafts.mapNotNull { it.garmentId }.toSet()
                                    existingGarments.filter { it.id !in retainedGarmentIds }.forEach { removed ->
                                        db.garmentCorrectionDao().deleteForGarment(removed.id)
                                        db.garmentStageCheckDao().deleteForGarment(removed.id)
                                        db.garmentStageHistoryDao().deleteForGarment(removed.id)
                                        db.staffCommissionDao().deleteForGarment(removed.id)
                                        db.staffPaymentDao().deleteForGarment(removed.id)
                                        db.orderMeasurementSnapshotDao().deleteForGarment(removed.id)
                                        db.garmentDao().deleteById(removed.id)
                                    }
                                    val orderPatternUseNote = "انتخاب‌شده هنگام ثبت سفارش #${order.id}"
                                    val previousAutoPatternUses = db.patternUseDao().getAutoUsesForOrder(orderPatternUseNote)
                                    val previousPatternUseDates = previousAutoPatternUses.groupBy { it.patternId }
                                        .mapValues { (_, uses) -> uses.toMutableList() }
                                    val updatedGarments = mutableListOf<Pair<Long, GarmentDraft>>()
                                    cleanDrafts.forEach { draft ->
                                        val wage = MoneyInput.parseNonNegative(draft.wageToman) ?: 0L
                                        if (draft.garmentId != null) {
                                            val oldGarment = existingGarments.firstOrNull { it.id == draft.garmentId }
                                            if (oldGarment != null) {
                                                db.garmentDao().update(oldGarment.copy(garmentName = draft.name.trim(), fabric = draft.fabric.trim(), details = draft.details.trim(), stage = draft.stage, dueDateJalali = JalaliDate.normalize(draft.dueDateJalali).orEmpty().ifBlank { JalaliDate.normalize(order.dueDateJalali).orEmpty() }, deliveredAtMillis = if (GarmentWorkflowStages.isDelivered(draft.stage)) (oldGarment.deliveredAtMillis ?: System.currentTimeMillis()) else null, wageToman = wage, sewingAssignmentsJson = draft.sewingAssignmentsJson, sewingAssignedStaffId = draft.sewingAssignedStaffId, sewingAssignedToSelf = draft.sewingAssignedToSelf, sewingWorkerPercent = if (draft.sewingAssignedStaffId != null) (MoneyInput.parseNonNegative(draft.sewingWorkerPercent)?.toDouble()?.coerceIn(0.0,100.0)) else null, suppliesCostToman = MoneyInput.parseNonNegative(draft.suppliesCostToman) ?: 0L, laborCostToman = MoneyInput.parseNonNegative(draft.laborCostToman) ?: 0L, otherCostToman = MoneyInput.parseNonNegative(draft.otherCostToman) ?: 0L, suppliesCostDescription = draft.suppliesCostDescription.trim(), extraWageDescription = draft.extraWageDescription.trim(), otherCostDescription = draft.otherCostDescription.trim(), photoUri = draft.photoUri, patternId = draft.patternId))
                                                if (oldGarment.stage != draft.stage) {
                                                    db.garmentStageHistoryDao().insert(GarmentStageHistory(garmentId = oldGarment.id, fromStage = oldGarment.stage, toStage = draft.stage))
                                                    val stageIndex = GarmentWorkflowStages.indexOf(draft.stage)
                                                    GarmentWorkflowStages.ordered.forEachIndexed { stageIndexItem, stageItem ->
                                                        db.garmentStageCheckDao().upsert(GarmentStageCheck(garmentId = oldGarment.id, stage = stageItem, isCompleted = stageIndexItem <= stageIndex, completedAtMillis = if (stageIndexItem <= stageIndex) System.currentTimeMillis() else null))
                                                    }
                                                }
                                                updatedGarments += oldGarment.id to draft
                                            }
                                        } else {
                                            val id = db.garmentDao().insert(Garment(orderId = order.id, garmentName = draft.name.trim(), fabric = draft.fabric.trim(), details = draft.details.trim(), dueDateJalali = JalaliDate.normalize(draft.dueDateJalali).orEmpty().ifBlank { JalaliDate.normalize(order.dueDateJalali).orEmpty() }, stage = draft.stage, deliveredAtMillis = if (GarmentWorkflowStages.isDelivered(draft.stage)) System.currentTimeMillis() else null, wageToman = wage, extraWageDescription = draft.extraWageDescription.trim(), sewingAssignmentsJson = draft.sewingAssignmentsJson, sewingAssignedStaffId = draft.sewingAssignedStaffId, sewingAssignedToSelf = draft.sewingAssignedToSelf, sewingWorkerPercent = if (draft.sewingAssignedStaffId != null) (MoneyInput.parseNonNegative(draft.sewingWorkerPercent)?.toDouble()?.coerceIn(0.0,100.0)) else null, photoUri = draft.photoUri, suppliesCostToman = MoneyInput.parseNonNegative(draft.suppliesCostToman) ?: 0L, laborCostToman = MoneyInput.parseNonNegative(draft.laborCostToman) ?: 0L, otherCostToman = MoneyInput.parseNonNegative(draft.otherCostToman) ?: 0L, suppliesCostDescription = draft.suppliesCostDescription.trim(), otherCostDescription = draft.otherCostDescription.trim(), patternId = draft.patternId))
                                            updatedGarments += id to draft
                                            db.garmentStageHistoryDao().insert(GarmentStageHistory(garmentId = id, fromStage = "—", toStage = draft.stage))
                                            val stageIndex = GarmentWorkflowStages.indexOf(draft.stage)
                                            GarmentWorkflowStages.ordered.take(stageIndex + 1).forEach { completedStage ->
                                                db.garmentStageCheckDao().upsert(GarmentStageCheck(garmentId = id, stage = completedStage, isCompleted = true, completedAtMillis = System.currentTimeMillis()))
                                            }
                                        }
                                    }
                                    db.patternUseDao().deleteAutoUsesForOrder(orderPatternUseNote)
                                    updatedGarments.forEach { (garmentId, draft) ->
                                        val oldAssignmentJson = existingGarments.firstOrNull { it.id == garmentId }?.sewingAssignmentsJson.orEmpty()
                                        syncGarmentAssignmentCommissions(
                                            db.staffCommissionDao(), garmentId, draft.name.trim(),
                                            MoneyInput.parseNonNegative(draft.wageToman) ?: 0L,
                                            oldAssignmentJson, draft.sewingAssignmentsJson,
                                            db.orderDao().getById(order.id)?.createdAt ?: System.currentTimeMillis()
                                        )
                                        val assignedEventKey = "garment:$garmentId:assigned"
                                        val priorAssignedCommission = db.staffCommissionDao().getByEventKey(assignedEventKey)
                                        db.staffCommissionDao().deleteByEventKey(assignedEventKey)
                                        db.staffCommissionDao().deleteStageCommissionsForGarment(garmentId, assignedEventKey)
                                        val workerId = draft.sewingAssignedStaffId.takeIf { !draft.sewingAssignedToSelf }
                                        val workerPercent = MoneyInput.parseNonNegative(draft.sewingWorkerPercent)?.toDouble()?.coerceIn(0.0, 100.0)
                                        if (draft.sewingAssignmentsJson.isBlank() && workerId != null && workerPercent != null) db.staffCommissionDao().insertIfAbsent(StaffCommission(staffId = workerId, garmentId = garmentId, eventKey = assignedEventKey, description = "${draft.name.trim()} • سهم خیاط", baseAmountToman = MoneyInput.parseNonNegative(draft.wageToman) ?: 0L, percent = workerPercent, amountToman = kotlin.math.round((MoneyInput.parseNonNegative(draft.wageToman) ?: 0L) * workerPercent / 100.0).toLong(), createdAtMillis = priorAssignedCommission?.createdAtMillis ?: order.createdAt))
                                        else if (workerId != null) {
                                            val policy = db.commissionSettingsDao().get() ?: CommissionSettings()
                                            db.garmentStageCheckDao().getCompletedForGarment(garmentId).forEach { check ->
                                                val percent = when (check.stage) {
                                                    GarmentWorkflowStages.FIRST_FITTING -> policy.firstFittingPercent
                                                    GarmentWorkflowStages.SECOND_FITTING -> policy.secondFittingPercent
                                                    GarmentWorkflowStages.THIRD_FITTING -> policy.thirdFittingPercent
                                                    GarmentWorkflowStages.READY_FOR_DELIVERY -> policy.completionPercent
                                                    else -> 0.0
                                                }.coerceIn(0.0, 100.0)
                                                if (percent > 0.0) db.staffCommissionDao().insertIfAbsent(StaffCommission(staffId = workerId, garmentId = garmentId, eventKey = "garment:$garmentId:${check.stage}", description = "${draft.name.trim()} • ${check.stage}", baseAmountToman = MoneyInput.parseNonNegative(draft.wageToman) ?: 0L, percent = percent, amountToman = kotlin.math.round((MoneyInput.parseNonNegative(draft.wageToman) ?: 0L) * percent / 100.0).toLong(), createdAtMillis = check.completedAtMillis ?: order.createdAt))
                                            }
                                        }
                                        if (draft.sewingAssignedStaffId != null && (MoneyInput.parseNonNegative(draft.sewingWorkerPaidToman) ?: 0L) > 0L) {
                                            val paidAmount = MoneyInput.parseNonNegative(draft.sewingWorkerPaidToman) ?: 0L
                                            val existingWorkerPayment = staffPayments.firstOrNull { it.garmentId == garmentId }
                                            if (existingWorkerPayment == null) db.staffPaymentDao().insert(StaffPayment(staffId = draft.sewingAssignedStaffId, amountToman = paidAmount, paymentDateJalali = JalaliDate.dateOf(order.createdAt), note = "پرداخت چرخکاری: ${draft.name.trim()} • سفارش #${order.id}", garmentId = garmentId))
                                            else if (existingWorkerPayment.staffId != draft.sewingAssignedStaffId || existingWorkerPayment.amountToman != paidAmount) db.staffPaymentDao().update(existingWorkerPayment.copy(staffId = draft.sewingAssignedStaffId, amountToman = paidAmount, paymentDateJalali = JalaliDate.dateOf(order.createdAt), note = "پرداخت چرخکاری: ${draft.name.trim()} • سفارش #${order.id}"))
                                        } else {
                                            staffPayments.filter { it.garmentId == garmentId }.forEach { db.staffPaymentDao().deleteById(it.id) }
                                        }
                                        draft.patternId?.let { patternId ->
                                            val remainingUses = previousPatternUseDates[patternId]
                                            val previousUse = if (remainingUses.isNullOrEmpty()) null else remainingUses.removeAt(0)
                                            db.patternUseDao().insert(PatternUse(
                                                patternId = patternId,
                                                customerId = order.customerId,
                                                dateJalali = previousUse?.dateJalali ?: JalaliDate.dateOf(order.createdAt),
                                                note = orderPatternUseNote,
                                                fittingPhotoUris = previousUse?.fittingPhotoUris ?: "",
                                                createdAt = previousUse?.createdAt ?: order.createdAt
                                            ))
                                        }
                                    }
                                    val initial = payments.firstOrNull { it.orderId == order.id && it.note.contains("بیعانه هنگام ثبت سفارش") }
                                    if (initial == null && advance > 0L) {
                                        val id = db.paymentDao().insert(Payment(orderId = order.id, amountToman = advance, paymentDateJalali = advanceDate, note = "بیعانه هنگام ثبت سفارش", paymentMethod = advanceMethod))
                                        db.paymentHistoryDao().insert(PaymentHistory(paymentId = id, orderId = order.id, action = "ثبت بیعانه از ویرایش سفارش", newAmountToman = advance, newPaymentDateJalali = advanceDate, newNote = "بیعانه هنگام ثبت سفارش"))
                                    } else if (initial != null && (initial.amountToman != advance || initial.paymentDateJalali != advanceDate || initial.paymentMethod != advanceMethod)) {
                                        db.paymentHistoryDao().insert(PaymentHistory(paymentId = initial.id, orderId = order.id, action = "ویرایش بیعانه از ویرایش سفارش", oldAmountToman = initial.amountToman, newAmountToman = advance, oldPaymentDateJalali = initial.paymentDateJalali, newPaymentDateJalali = advanceDate, oldNote = initial.note, newNote = initial.note))
                                        if (advance > 0L) db.paymentDao().update(initial.copy(amountToman = advance, paymentDateJalali = advanceDate, paymentMethod = advanceMethod)) else db.paymentDao().deleteById(initial.id)
                                    }
                                }
                            } },
                            onAddCustomerPayment = { orderId, amount, date, note, method ->
                                lifecycleScope.launch {
                                    db.withTransaction {
                                        val paymentId = db.paymentDao().insert(Payment(orderId = orderId, amountToman = amount, paymentDateJalali = date, note = note, paymentMethod = method))
                                        db.paymentHistoryDao().insert(PaymentHistory(paymentId = paymentId, orderId = orderId, action = "ثبت دریافت وجه از کارت سفارش", newAmountToman = amount, newPaymentDateJalali = date, newNote = note))
                                    }
                                }
                            },
                            onDelete = { orderId ->
                                lifecycleScope.launch {
                                    db.withTransaction {
                                        db.orderChangeHistoryDao().deleteForOrder(orderId)
                                        db.patternUseDao().deleteAutoUsesForOrder("انتخاب‌شده هنگام ثبت سفارش #$orderId")
                                        db.garmentCorrectionDao().deleteForOrder(orderId)
                                        db.garmentStageCheckDao().deleteForOrder(orderId)
                                        db.staffCommissionDao().deleteForOrder(orderId)
                                        db.staffPaymentDao().deleteForOrder(orderId)
                                        db.orderMeasurementSnapshotDao().deleteForOrder(orderId)
                                        db.paymentHistoryDao().deleteForOrder(orderId)
                                        db.paymentDao().deleteForOrder(orderId)
                                        db.garmentStageHistoryDao().deleteForOrder(orderId)
                                        db.garmentDao().deleteForOrder(orderId)
                                        db.orderDao().deleteById(orderId)
                                    }
                                }
                            }
                        )
                        2 -> PaymentScreen(
                            customers = customers,
                            orders = orders,
                            paymentDao = db.paymentDao(),
                            paymentHistory = paymentHistory,
                            modifier = Modifier.padding(padding),
                            onAddPayment = { orderId, amount, date, note, method ->
                                lifecycleScope.launch {
                                    db.withTransaction {
                                        val newId = db.paymentDao().insert(Payment(
                                            orderId = orderId, amountToman = amount,
                                            paymentDateJalali = date, note = note, paymentMethod = method
                                        ))
                                        db.paymentHistoryDao().insert(PaymentHistory(
                                            paymentId = newId, orderId = orderId, action = "ثبت اولیه",
                                            newAmountToman = amount, newPaymentDateJalali = date, newNote = note
                                        ))
                                    }
                                }
                            },
                            payments = payments,
                             garments = garments,
                            repairPayments = repairPayments,
                            repairs = repairs,
                            expenses = expenses,
                            repairExpenses = repairExpenses,
                            staffMembers = staffMembers,
                            staffPayments = staffPayments,
                            onUpdatePayment = { payment -> lifecycleScope.launch {
                                db.withTransaction {
                                    val old = db.paymentDao().getById(payment.id)
                                    if (old != null && old != payment) db.paymentHistoryDao().insert(PaymentHistory(
                                        paymentId = old.id, orderId = old.orderId, action = "ویرایش",
                                        oldAmountToman = old.amountToman, newAmountToman = payment.amountToman,
                                        oldPaymentDateJalali = old.paymentDateJalali, newPaymentDateJalali = payment.paymentDateJalali,
                                        oldNote = old.note, newNote = payment.note
                                    ))
                                    db.paymentDao().update(payment)
                                }
                            } },
                            onDeletePayment = { payment -> lifecycleScope.launch {
                                db.withTransaction {
                                    val old = db.paymentDao().getById(payment.id)
                                    if (old != null) db.paymentHistoryDao().insert(PaymentHistory(
                                        paymentId = old.id, orderId = old.orderId, action = "حذف",
                                        oldAmountToman = old.amountToman, oldPaymentDateJalali = old.paymentDateJalali, oldNote = old.note
                                    ))
                                    db.paymentDao().deleteById(payment.id)
                                }
                            } }
                        )
                        3 -> GarmentWorkflowScreen(
                            orders = orders,
                            customers = customers,
                            garments = garments,
                            corrections = garmentCorrections,
                            stageChecks = garmentStageChecks,
                            staffMembers = staffMembers,
                            modifier = Modifier.padding(padding),
                            onAdd = { orderId, name, fabric, details, wage ->
                                lifecycleScope.launch {
                                    db.withTransaction {
                                        val newId = db.garmentDao().insert(Garment(
                                            orderId = orderId, garmentName = name,
                                            fabric = fabric, details = details, wageToman = wage
                                        ))
                                        db.garmentStageHistoryDao().insert(GarmentStageHistory(
                                            garmentId = newId, fromStage = "—", toStage = GarmentWorkflowStages.MEASUREMENT_AND_FABRIC
                                        ))
                                        val total = safeTomanTotal(db.garmentDao().getForOrderOnce(orderId).map { it.wageToman })
                                        db.orderDao().getById(orderId)?.let { order ->
                                            if (order.wageToman != total) {
                                                db.orderChangeHistoryDao().insert(OrderChangeHistory(
                                                    orderId = order.id, oldTitle = order.title, newTitle = order.title,
                                                    oldDescription = order.description, newDescription = order.description,
                                                    oldDueDateJalali = order.dueDateJalali, newDueDateJalali = order.dueDateJalali,
                                                    oldWageToman = order.wageToman, newWageToman = total
                                                ))
                                                db.orderDao().update(order.copy(wageToman = total))
                                            }
                                        }
                                    }
                                }
                            },
                            onStageCheck = { garment, stage, completed ->
                                lifecycleScope.launch {
                                    val existing = db.garmentStageCheckDao().get(garment.id, stage)
                                    val changedAt = System.currentTimeMillis()
                                    db.withTransaction {
                                        val workerId = garment.sewingAssignedStaffId.takeIf { !garment.sewingAssignedToSelf }
                                        val policy = db.commissionSettingsDao().get() ?: CommissionSettings()
                                        val percent = when {
                                            stage == GarmentWorkflowStages.FIRST_FITTING -> policy.firstFittingPercent
                                            stage == GarmentWorkflowStages.SECOND_FITTING -> policy.secondFittingPercent
                                            stage == GarmentWorkflowStages.THIRD_FITTING -> policy.thirdFittingPercent
                                            stage == GarmentWorkflowStages.READY_FOR_DELIVERY -> policy.completionPercent
                                            else -> 0.0
                                        }.coerceIn(0.0, 100.0)
                                        val eventKey = "garment:${garment.id}:$stage"
                                        if (garment.sewingWorkerPercent == null) {
                                            if (completed && workerId != null) {
                                                db.staffCommissionDao().insertIfAbsent(StaffCommission(
                                                    staffId = workerId, garmentId = garment.id, eventKey = eventKey,
                                                    description = "${garment.garmentName} • $stage",
                                                    baseAmountToman = garment.wageToman, percent = percent,
                                                    amountToman = kotlin.math.round(garment.wageToman * percent / 100.0).toLong(),
                                                    createdAtMillis = changedAt
                                                ))
                                            } else if (!completed) {
                                                db.staffCommissionDao().deleteByEventKey(eventKey)
                                            }
                                        }
                                        db.garmentStageCheckDao().upsert(
                                            GarmentStageCheck(
                                                id = existing?.id ?: 0,
                                                garmentId = garment.id,
                                                stage = stage,
                                                isCompleted = completed,
                                                completedAtMillis = if (completed) changedAt else null
                                            )
                                        )
                                        val completedStages = garmentStageChecks
                                            .filter { it.garmentId == garment.id && it.isCompleted && it.stage != stage }
                                            .map { it.stage }
                                            .toMutableSet()
                                        if (completed) completedStages.add(stage)
                                        val nextStage = GarmentWorkflowStages.ordered
                                            .lastOrNull { it in completedStages }
                                            ?: GarmentWorkflowStages.MEASUREMENT_AND_FABRIC
                                        if (garment.stage != nextStage) {
                                            db.garmentDao().update(
                                                garment.copy(
                                                    stage = nextStage,
                                                    deliveredAtMillis = if (GarmentWorkflowStages.isDelivered(nextStage)) changedAt else null
                                                )
                                            )
                                            db.garmentStageHistoryDao().insert(GarmentStageHistory(
                                                garmentId = garment.id,
                                                fromStage = garment.stage,
                                                toStage = nextStage,
                                                changedAtMillis = changedAt
                                            ))
                                        }
                                    }
                                }
                            },
                            onStageChange = { garment, stage ->
                                lifecycleScope.launch {
                                    if (stage != garment.stage) {
                                        val changedAt = System.currentTimeMillis()
                                        db.withTransaction {
                                            db.garmentDao().update(
                                                garment.copy(
                                                    stage = stage,
                                                    deliveredAtMillis = when {
                                                        GarmentWorkflowStages.isDelivered(stage) -> changedAt
                                                        else -> null
                                                    }
                                                )
                                            )
                                            db.garmentStageHistoryDao().insert(GarmentStageHistory(
                                                garmentId = garment.id,
                                                fromStage = garment.stage,
                                                toStage = stage,
                                                changedAtMillis = changedAt
                                            ))
                                        }
                                    }
                                }
                            },
                            onUpdateGarment = { garment -> lifecycleScope.launch {
                                db.withTransaction {
                                    val previous = db.garmentDao().getForOrderOnce(garment.orderId).firstOrNull { it.id == garment.id }
                                    if (previous != null) {
                                        syncGarmentAssignmentCommissions(
                                            db.staffCommissionDao(), garment.id, garment.garmentName, garment.wageToman,
                                            previous.sewingAssignmentsJson, garment.sewingAssignmentsJson,
                                            db.orderDao().getById(garment.orderId)?.createdAt ?: System.currentTimeMillis()
                                        )
                                    }
                                    db.garmentDao().update(garment)
                                    if (previous != null && (
                                        previous.sewingAssignmentsJson != garment.sewingAssignmentsJson ||
                                        previous.sewingAssignedStaffId != garment.sewingAssignedStaffId ||
                                        previous.sewingAssignedToSelf != garment.sewingAssignedToSelf ||
                                        previous.sewingWorkerPercent != garment.sewingWorkerPercent ||
                                        previous.wageToman != garment.wageToman
                                    )) {
                                        val eventKey = "garment:${garment.id}:assigned"
                                        val previousAssignedCommission = db.staffCommissionDao().getByEventKey(eventKey)
                                        val commissionDate = previousAssignedCommission?.createdAtMillis
                                            ?: db.orderDao().getById(garment.orderId)?.createdAt
                                            ?: System.currentTimeMillis()
                                        db.staffCommissionDao().deleteByEventKey(eventKey)
                                        db.staffCommissionDao().deleteStageCommissionsForGarment(garment.id, eventKey)
                                        val workerId = garment.sewingAssignedStaffId.takeIf { !garment.sewingAssignedToSelf }
                                        if (garment.sewingAssignmentsJson.isBlank() && workerId != null && garment.sewingWorkerPercent != null) {
                                            val percent = garment.sewingWorkerPercent.coerceIn(0.0, 100.0)
                                            db.staffCommissionDao().insertIfAbsent(StaffCommission(
                                                staffId = workerId,
                                                garmentId = garment.id,
                                                eventKey = eventKey,
                                                description = "${garment.garmentName} • سهم خیاط",
                                                baseAmountToman = garment.wageToman,
                                                percent = percent,
                                                amountToman = kotlin.math.round(garment.wageToman * percent / 100.0).toLong(),
                                                createdAtMillis = commissionDate
                                            ))
                                        } else if (garment.sewingAssignmentsJson.isBlank() && workerId != null) {
                                            val policy = db.commissionSettingsDao().get() ?: CommissionSettings()
                                            db.garmentStageCheckDao().getCompletedForGarment(garment.id).forEach { check ->
                                                val percent = when (check.stage) {
                                                    GarmentWorkflowStages.FIRST_FITTING -> policy.firstFittingPercent
                                                    GarmentWorkflowStages.SECOND_FITTING -> policy.secondFittingPercent
                                                    GarmentWorkflowStages.THIRD_FITTING -> policy.thirdFittingPercent
                                                    GarmentWorkflowStages.READY_FOR_DELIVERY -> policy.completionPercent
                                                    else -> 0.0
                                                }.coerceIn(0.0, 100.0)
                                                if (percent > 0.0) db.staffCommissionDao().insertIfAbsent(StaffCommission(
                                                    staffId = workerId,
                                                    garmentId = garment.id,
                                                    eventKey = "garment:${garment.id}:${check.stage}",
                                                    description = "${garment.garmentName} • ${check.stage}",
                                                    baseAmountToman = garment.wageToman,
                                                    percent = percent,
                                                    amountToman = kotlin.math.round(garment.wageToman * percent / 100.0).toLong(),
                                                    createdAtMillis = check.completedAtMillis ?: System.currentTimeMillis()
                                                ))
                                            }
                                        }
                                    }
                                    val total = safeTomanTotal(db.garmentDao().getForOrderOnce(garment.orderId).map { it.wageToman })
                                    db.orderDao().getById(garment.orderId)?.let { order ->
                                        if (order.wageToman != total) {
                                            db.orderChangeHistoryDao().insert(OrderChangeHistory(
                                                orderId = order.id, oldTitle = order.title, newTitle = order.title,
                                                oldDescription = order.description, newDescription = order.description,
                                                oldDueDateJalali = order.dueDateJalali, newDueDateJalali = order.dueDateJalali,
                                                oldWageToman = order.wageToman, newWageToman = total
                                            ))
                                            db.orderDao().update(order.copy(wageToman = total))
                                        }
                                    }
                                }
                            } },
                            onDeleteGarment = { garment -> lifecycleScope.launch {
                                db.withTransaction {
                                    db.garmentCorrectionDao().deleteForGarment(garment.id)
                                    db.garmentStageHistoryDao().deleteForGarment(garment.id)
                                    db.garmentStageCheckDao().deleteForGarment(garment.id)
                                    db.staffCommissionDao().deleteForGarment(garment.id)
                                    db.staffPaymentDao().deleteForGarment(garment.id)
                                    db.orderMeasurementSnapshotDao().deleteForGarment(garment.id)
                                    db.garmentDao().deleteById(garment.id)
                                    val orderPatternUseNote = "انتخاب‌شده هنگام ثبت سفارش #${garment.orderId}"
                                    val previousAutoUses = db.patternUseDao().getAutoUsesForOrder(orderPatternUseNote)
                                    val previousUseDates = previousAutoUses.groupBy { it.patternId }
                                        .mapValues { (_, uses) -> uses.toMutableList() }
                                    db.patternUseDao().deleteAutoUsesForOrder(orderPatternUseNote)
                                    val remainingGarments = db.garmentDao().getForOrderOnce(garment.orderId)
                                    val order = db.orderDao().getById(garment.orderId)
                                    remainingGarments.forEach { remainingGarment ->
                                        remainingGarment.patternId?.let { patternId ->
                                            val previousUses = previousUseDates[patternId]
                                            val previousUse = if (previousUses.isNullOrEmpty()) null else previousUses.removeAt(0)
                                            db.patternUseDao().insert(PatternUse(
                                                patternId = patternId,
                                                customerId = order?.customerId ?: 0L,
                                                dateJalali = previousUse?.dateJalali ?: JalaliDate.dateOf(order?.createdAt ?: System.currentTimeMillis()),
                                                note = orderPatternUseNote,
                                                fittingPhotoUris = previousUse?.fittingPhotoUris ?: "",
                                                createdAt = previousUse?.createdAt ?: (order?.createdAt ?: System.currentTimeMillis())
                                            ))
                                        }
                                    }
                                    val total = safeTomanTotal(db.garmentDao().getForOrderOnce(garment.orderId).map { it.wageToman })
                                    db.orderDao().getById(garment.orderId)?.let { order ->
                                        if (order.wageToman != total) {
                                            db.orderChangeHistoryDao().insert(OrderChangeHistory(
                                                orderId = order.id, oldTitle = order.title, newTitle = order.title,
                                                oldDescription = order.description, newDescription = order.description,
                                                oldDueDateJalali = order.dueDateJalali, newDueDateJalali = order.dueDateJalali,
                                                oldWageToman = order.wageToman, newWageToman = total
                                            ))
                                            db.orderDao().update(order.copy(wageToman = total))
                                        }
                                    }
                                }
                            } },
                            onAddCorrection = { correction -> lifecycleScope.launch { db.garmentCorrectionDao().insert(correction) } },
                            onUpdateCorrection = { correction -> lifecycleScope.launch { db.garmentCorrectionDao().update(correction) } },
                            onDeleteCorrection = { correction -> lifecycleScope.launch { db.garmentCorrectionDao().deleteById(correction.id) } }
                        )
                        4 -> ReportsScreen(
                            customers = customers,
                            orders = orders,
                            garments = garments,
                            sewingPatterns = sewingPatterns,
                            payments = payments,
                            expenses = expenses,
                            stageHistory = stageHistory,
                            repairs = repairs,
                            repairPayments = repairPayments,
                            repairExpenses = repairExpenses,
                            customerMeasurements = customerMeasurements,
                            orderSnapshots = orderMeasurementSnapshots,
                            corrections = garmentCorrections,
                            paymentHistory = paymentHistory,
                            repairPaymentHistory = repairPaymentHistory,
                            stageChecks = garmentStageChecks,
                            staffMembers = staffMembers,
                            staffPayments = staffPayments,
                            modifier = Modifier.padding(padding)
                        )
                        5 -> FittingDeliveryReminderScreen(
                            orders = orders, garments = garments, customers = customers,
                            modifier = Modifier.padding(padding)
                        )
                        9 -> WorkCalendarScreen(orders, garments, customers, Modifier.padding(padding))
                        10 -> MeasurementScreen(
                            customers, customerMeasurements, measurementTemplates, Modifier.padding(padding),
                            onBack = { tab = 0 },
                            onAddMeasurement = { measurement -> lifecycleScope.launch {
                                if (measurement.garmentType.isNotBlank() && measurement.measurementName.isNotBlank()) {
                                    db.measurementTemplateDao().insert(MeasurementTemplate(
                                        garmentType = measurement.garmentType.trim(),
                                        measurementName = measurement.measurementName.trim(),
                                        unit = measurement.unit.ifBlank { "سانتی‌متر" }
                                    ))
                                }
                                db.customerMeasurementDao().insert(measurement)
                            } },
                            onUpdateMeasurement = { measurement -> lifecycleScope.launch { db.customerMeasurementDao().update(measurement) } },
                            onReorderTemplates = { reordered -> lifecycleScope.launch {
                                db.measurementTemplateDao().updateAll(reordered.mapIndexed { index, item -> item.copy(sortOrder = index) })
                            } },
                            onDeleteMeasurement = { measurementId -> lifecycleScope.launch { db.customerMeasurementDao().deleteById(measurementId) } }
                        )
                        8 -> RepairScreen(
                            customers = customers,
                            repairs = repairs,
                            staffMembers = staffMembers,
                            staffCommissions = staffCommissions,
                            repairPayments = repairPayments,
                            repairPaymentHistory = repairPaymentHistory,
                            repairExpenses = repairExpenses,
                            modifier = Modifier.padding(padding),
                            onAdd = { customerId, garmentName, description, due, price, staffId, percent -> lifecycleScope.launch {
                                db.withTransaction {
                                    val repairId = db.repairOrderDao().insert(RepairOrder(customerId = customerId, garmentName = garmentName,
                                        repairDescription = description, dueDateJalali = due, priceToman = price, sewingStaffId = staffId, repairWorkerPercent = percent))
                                    if (staffId != null && percent != null) {
                                        db.staffCommissionDao().insertIfAbsent(StaffCommission(
                                            staffId = staffId, repairOrderId = repairId, eventKey = "repair:$repairId:assigned",
                                            description = "سهم تعمیر $garmentName",
                                            baseAmountToman = price, percent = percent,
                                            amountToman = kotlin.math.round(price * percent / 100.0).toLong()
                                        ))
                                    }
                                }
                            } },
                            onStatus = { repair, status -> lifecycleScope.launch {
                                db.withTransaction {
                                    val eventKey = "repair:${repair.id}:completed"
                                    if (status == "تکمیل‌شده" && repair.sewingStaffId != null && repair.repairWorkerPercent == null) {
                                        val policy = db.commissionSettingsDao().get() ?: CommissionSettings()
                                        val percent = policy.repairPercent.coerceIn(0.0, 100.0)
                                        db.staffCommissionDao().insertIfAbsent(StaffCommission(
                                            staffId = repair.sewingStaffId, repairOrderId = repair.id, eventKey = eventKey,
                                            description = "تعمیر ${repair.garmentName} • تکمیل",
                                            baseAmountToman = repair.priceToman, percent = percent,
                                            amountToman = kotlin.math.round(repair.priceToman * percent / 100.0).toLong(),
                                            createdAtMillis = System.currentTimeMillis()
                                        ))
                                    } else if (status != "تکمیل‌شده") {
                                        db.staffCommissionDao().deleteByEventKey(eventKey)
                                    }
                                    db.repairOrderDao().update(repair.copy(status = status))
                                }
                            } },
                            onUpdate = { repair -> lifecycleScope.launch {
                                db.withTransaction {
                                    val assignedKey = "repair:${repair.id}:assigned"
                                    val completedKey = "repair:${repair.id}:completed"
                                    val previousAssignedCommission = db.staffCommissionDao().getByEventKey(assignedKey)
                                    val previousCompletedCommission = db.staffCommissionDao().getByEventKey(completedKey)
                                    db.staffCommissionDao().deleteByEventKey(assignedKey)
                                    db.staffCommissionDao().deleteByEventKey(completedKey)
                                    if (repair.sewingStaffId != null && repair.repairWorkerPercent != null) {
                                        val percent = repair.repairWorkerPercent.coerceIn(0.0, 100.0)
                                        db.staffCommissionDao().insertIfAbsent(StaffCommission(
                                            staffId = repair.sewingStaffId, repairOrderId = repair.id,
                                            eventKey = assignedKey,
                                            description = "سهم تعمیر ${repair.garmentName}",
                                            baseAmountToman = repair.priceToman, percent = percent,
                                            amountToman = kotlin.math.round(repair.priceToman * percent / 100.0).toLong(),
                                            createdAtMillis = previousAssignedCommission?.createdAtMillis ?: repair.createdAt
                                        ))
                                    } else if (repair.status == "تکمیل‌شده" && repair.sewingStaffId != null) {
                                        val policy = db.commissionSettingsDao().get() ?: CommissionSettings()
                                        val percent = policy.repairPercent.coerceIn(0.0, 100.0)
                                        db.staffCommissionDao().insertIfAbsent(StaffCommission(
                                            staffId = repair.sewingStaffId, repairOrderId = repair.id,
                                            eventKey = completedKey,
                                            description = "تعمیر ${repair.garmentName} • تکمیل",
                                            baseAmountToman = repair.priceToman, percent = percent,
                                            amountToman = kotlin.math.round(repair.priceToman * percent / 100.0).toLong(),
                                            createdAtMillis = previousCompletedCommission?.createdAtMillis ?: System.currentTimeMillis()
                                        ))
                                    }
                                    db.repairOrderDao().update(repair)
                                }
                            } },
                            onDelete = { repair -> lifecycleScope.launch {
                                db.withTransaction {
                                    db.repairPaymentHistoryDao().deleteForRepair(repair.id)
                                    db.repairPaymentDao().deleteForRepair(repair.id)
                                    db.repairExpenseDao().deleteForRepair(repair.id)
                                    db.staffCommissionDao().deleteByEventKey("repair:${repair.id}:completed")
                                    db.staffCommissionDao().deleteByEventKey("repair:${repair.id}:assigned")
                                    db.repairOrderDao().deleteById(repair.id)
                                }
                            } },
                            onAddRepairPayment = { repairId, amount, date, note -> lifecycleScope.launch {
                                db.withTransaction {
                                    val paymentId = db.repairPaymentDao().insert(RepairPayment(repairOrderId = repairId, amountToman = amount, paymentDateJalali = date, note = note))
                                    db.repairPaymentHistoryDao().insert(RepairPaymentHistory(repairPaymentId = paymentId, repairOrderId = repairId, action = "ثبت اولیه", newAmountToman = amount, newPaymentDateJalali = date, newNote = note))
                                }
                            } },
                            onUpdateRepairPayment = { payment -> lifecycleScope.launch {
                                db.withTransaction {
                                    val old = db.repairPaymentDao().getById(payment.id)
                                    if (old != null && old != payment) db.repairPaymentHistoryDao().insert(RepairPaymentHistory(
                                        repairPaymentId = old.id, repairOrderId = old.repairOrderId, action = "ویرایش",
                                        oldAmountToman = old.amountToman, newAmountToman = payment.amountToman,
                                        oldPaymentDateJalali = old.paymentDateJalali, newPaymentDateJalali = payment.paymentDateJalali,
                                        oldNote = old.note, newNote = payment.note
                                    ))
                                    db.repairPaymentDao().update(payment)
                                }
                            } },
                            onDeleteRepairPayment = { payment -> lifecycleScope.launch {
                                db.withTransaction {
                                    val old = db.repairPaymentDao().getById(payment.id)
                                    if (old != null) db.repairPaymentHistoryDao().insert(RepairPaymentHistory(
                                        repairPaymentId = old.id, repairOrderId = old.repairOrderId, action = "حذف",
                                        oldAmountToman = old.amountToman, oldPaymentDateJalali = old.paymentDateJalali, oldNote = old.note
                                    ))
                                    db.repairPaymentDao().deleteById(payment.id)
                                }
                            } },
                            onAddRepairExpense = { repairId, title, amount, date, note -> lifecycleScope.launch {
                                db.repairExpenseDao().insert(RepairExpense(repairOrderId = repairId, title = title, amountToman = amount, expenseDateJalali = date, note = note))
                            } },
                            onDeleteRepairExpense = { expense -> lifecycleScope.launch { db.repairExpenseDao().deleteById(expense.id) } }
                        )
                        7 -> ExpenseScreen(
                            expenses = expenses,
                            modifier = Modifier.padding(padding),
                            onAdd = { title, category, expenseType, amount, date, note -> lifecycleScope.launch {
                                db.expenseDao().insert(Expense(title = title, category = category, expenseType = expenseType, amountToman = amount, expenseDateJalali = date, note = note))
                            } },
                            onUpdate = { expense -> lifecycleScope.launch { db.expenseDao().update(expense) } },
                            onDelete = { expense -> lifecycleScope.launch { db.expenseDao().deleteById(expense.id) } }
                        )
                        12 -> PatternArchiveScreen(db = db, modifier = Modifier.padding(padding))
                        14 -> RateManagementScreen(
                            sheets = rateSheets, activeSheet = activeRateSheet, rates = activeRates, modifier = Modifier.padding(padding),
                            onUpdateRate = { rate -> lifecycleScope.launch { db.sewingRateDao().update(rate) } },
                            onCreateVersion = { date -> lifecycleScope.launch { db.withTransaction {
                                val current = activeRateSheet ?: return@withTransaction
                                val copied = db.sewingRateDao().getForSheet(current.id)
                                db.rateSheetDao().deactivateAll()
                                val newId = db.rateSheetDao().insert(RateSheet(title = "نرخ‌نامه ${rateSheets.size + 1}", effectiveFromJalali = date, isActive = true))
                                db.sewingRateDao().insertAll(copied.map { it.copy(id = 0, rateSheetId = newId) })
                            } } },
                            onActivate = { sheet -> lifecycleScope.launch { db.withTransaction { db.rateSheetDao().deactivateAll(); db.rateSheetDao().update(sheet.copy(isActive = true)) } } }
                        )
                        13 -> StaffScreen(
                            staffMembers = staffMembers,
                            staffPayments = staffPayments,
                            commissionSettings = commissionSettings,
                            staffCommissions = staffCommissions,
                            modifier = Modifier.padding(padding),
                            onAddMember = { member -> lifecycleScope.launch { db.staffMemberDao().insert(member) } },
                            onUpdateMember = { member -> lifecycleScope.launch { db.staffMemberDao().update(member) } },
                            onDeleteMember = { member -> lifecycleScope.launch {
                                // Archive instead of deleting: keep payroll and earned-commission history intact.
                                db.staffMemberDao().update(member.copy(isActive = false))
                            } },
                            onAddPayment = { payment -> lifecycleScope.launch { db.staffPaymentDao().insert(payment) } },
                            onDeletePayment = { payment -> lifecycleScope.launch { db.staffPaymentDao().deleteById(payment.id) } },
                            onSaveCommissionSettings = { settings -> lifecycleScope.launch { db.commissionSettingsDao().save(settings) } }
                        )
                        15 -> SewingEstimateScreen(
                            customers = customers, rates = activeRates, activeSheet = activeRateSheet, estimates = sewingEstimates,
                            modifier = Modifier.padding(padding),
                            onSave = { item -> lifecycleScope.launch { db.sewingEstimateDao().insert(item) } },
                            onUpdate = { item -> lifecycleScope.launch { db.sewingEstimateDao().update(item) } },
                            onDelete = { item -> lifecycleScope.launch { db.sewingEstimateDao().deleteById(item.id) } }
                        )
                        16 -> WorkerTaskManagementScreen(
                            garments = garments, orders = orders, customers = customers, staffMembers = staffMembers,
                            modifier = Modifier.padding(padding),
                            onUpdateGarment = { updated -> lifecycleScope.launch {
                                db.withTransaction {
                                    val previous = db.garmentDao().getForOrderOnce(updated.orderId).firstOrNull { it.id == updated.id }
                                    if (previous != null) {
                                        syncGarmentAssignmentCommissions(
                                            db.staffCommissionDao(), updated.id, updated.garmentName, updated.wageToman,
                                            previous.sewingAssignmentsJson, updated.sewingAssignmentsJson,
                                            db.orderDao().getById(updated.orderId)?.createdAt ?: System.currentTimeMillis()
                                        )
                                    }
                                    db.garmentDao().update(updated)
                                }
                            } }
                        )
                        else -> BackupScreen(
                            db = db,
                            modifier = Modifier.padding(padding),
                            onRestored = { db = it }
                        )
                    }
                }
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
private data class WorkerTaskRow(
    val garment: Garment,
    val stage: String,
    val staffId: Long?
)

@Composable
private fun WorkerTaskManagementScreen(
    garments: List<Garment>,
    orders: List<SewingOrder>,
    customers: List<Customer>,
    staffMembers: List<StaffMember>,
    modifier: Modifier = Modifier,
    onUpdateGarment: (Garment) -> Unit
) {
    var searchText by remember { mutableStateOf("") }
    var selectedStaffId by remember { mutableStateOf<Long?>(null) }
    var selectedStage by remember { mutableStateOf("همه مراحل") }
    var staffMenuExpanded by remember { mutableStateOf(false) }
    var stageMenuExpanded by remember { mutableStateOf(false) }
    var statusMenuKey by remember { mutableStateOf("") }
    var assignmentMenuKey by remember { mutableStateOf("") }
    val staffName = staffMembers.firstOrNull { it.id == selectedStaffId }?.fullName ?: "همه خیاط‌ها"
    val query = searchText.trim().lowercase()
    val tasks = remember(garments, orders, customers, staffMembers, query, selectedStaffId, selectedStage) {
        buildList {
            garments.forEach garmentLoop@ { garment ->
                val order = orders.firstOrNull { it.id == garment.orderId } ?: return@garmentLoop
                val customer = customers.firstOrNull { it.id == order.customerId }
                val assignments = readGarmentWorkerAssignments(garment.sewingAssignmentsJson)
                garmentWorkerStages.forEach stageLoop@ { stage ->
                    if (selectedStage != "همه مراحل" && stage != selectedStage) return@stageLoop
                    val assigned = assignments.filter { stage in it.stages }
                    if (selectedStaffId != null) {
                        if (assigned.none { it.staffId == selectedStaffId }) return@stageLoop
                    } else if (assigned.isEmpty()) {
                        val searchable = listOf(customer?.fullName.orEmpty(), garment.garmentName, order.title, order.id.toString(), stage, "در انتظار واگذاری").joinToString(" ").lowercase()
                        if (query.isBlank() || searchable.contains(query)) add(WorkerTaskRow(garment, stage, null))
                    }
                    assigned.forEach assignmentLoop@ { assignment ->
                        val member = staffMembers.firstOrNull { it.id == assignment.staffId } ?: return@assignmentLoop
                        val searchable = listOf(customer?.fullName.orEmpty(), garment.garmentName, order.title, order.id.toString(), member.fullName, stage).joinToString(" ").lowercase()
                        if ((selectedStaffId == null || assignment.staffId == selectedStaffId) && (query.isBlank() || searchable.contains(query))) {
                            add(WorkerTaskRow(garment, stage, assignment.staffId))
                        }
                    }
                }
            }
        }
    }
    fun assignStage(garment: Garment, stage: String, newStaffId: Long) {
        val current = readGarmentWorkerAssignments(garment.sewingAssignmentsJson).toMutableList()
        val old = current.firstOrNull { stage in it.stages }
        val withoutStage = current.mapNotNull { assignment ->
            if (stage !in assignment.stages) assignment
            else {
                val remaining = assignment.stages - stage
                if (remaining.isEmpty()) null else assignment.copy(stages = remaining, stageStatuses = assignment.stageStatuses - stage)
            }
        }.toMutableList()
        val target = withoutStage.firstOrNull { it.staffId == newStaffId }
        if (target == null) {
            withoutStage.add(GarmentWorkerAssignment(
                staffId = newStaffId,
                stages = listOf(stage),
                percent = if (old?.staffId == newStaffId) old.percent else "",
                amountToman = if (old?.staffId == newStaffId) old.amountToman else "",
                stageStatuses = mapOf(stage to "واگذار شده به نیرو")
            ))
        } else {
            val updated = target.copy(
                stages = (target.stages + stage).distinct(),
                stageStatuses = target.stageStatuses + (stage to "واگذار شده به نیرو")
            )
            val index = withoutStage.indexOf(target)
            withoutStage[index] = updated
        }
        onUpdateGarment(garment.copy(sewingAssignmentsJson = writeGarmentWorkerAssignments(withoutStage)))
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("مدیریت کار نیروها", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("همه مراحل هر لباس، حتی مراحل واگذارنشده، نمایش داده می‌شوند. می‌توانید خیاط را تعیین یا تغییر دهید و وضعیت هر مرحله را جداگانه ویرایش کنید.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = searchText, onValueChange = { searchText = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("جست‌وجوی مشتری، لباس، شماره سفارش، خیاط یا مرحله") },
            singleLine = true
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { staffMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) { Text(staffName, maxLines = 1) }
                DropdownMenu(expanded = staffMenuExpanded, onDismissRequest = { staffMenuExpanded = false }) {
                    DropdownMenuItem(text = { Text("همه خیاط‌ها") }, onClick = { selectedStaffId = null; staffMenuExpanded = false })
                    staffMembers.forEach { member ->
                        DropdownMenuItem(text = { Text(member.fullName) }, onClick = { selectedStaffId = member.id; staffMenuExpanded = false })
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { stageMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) { Text(selectedStage, maxLines = 1) }
                DropdownMenu(expanded = stageMenuExpanded, onDismissRequest = { stageMenuExpanded = false }) {
                    DropdownMenuItem(text = { Text("همه مراحل") }, onClick = { selectedStage = "همه مراحل"; stageMenuExpanded = false })
                    garmentWorkerStages.forEach { stage ->
                        DropdownMenuItem(text = { Text(stage) }, onClick = { selectedStage = stage; stageMenuExpanded = false })
                    }
                }
            }
        }
        Text("تعداد موارد: ${tasks.size}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (tasks.isEmpty()) {
            Card(Modifier.fillMaxWidth()) { Text("موردی با این فیلترها پیدا نشد.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        tasks.forEach { task ->
            val garment = task.garment
            val stage = task.stage
            val order = orders.firstOrNull { it.id == garment.orderId }
            val customer = customers.firstOrNull { it.id == order?.customerId }
            val assignment = task.staffId?.let { id -> readGarmentWorkerAssignments(garment.sewingAssignmentsJson).firstOrNull { it.staffId == id && stage in it.stages } }
            val member = task.staffId?.let { id -> staffMembers.firstOrNull { it.id == id } }
            val status = if (assignment == null) "در انتظار واگذاری" else assignment.stageStatuses[stage] ?: "واگذار شده به نیرو"
            val key = "${garment.id}:${task.staffId ?: 0}:$stage"
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(garment.garmentName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("مشتری: ${customer?.fullName ?: "نامشخص"} • سفارش #${order?.id ?: garment.orderId}", style = MaterialTheme.typography.bodySmall)
                    Text("مرحله: $stage", fontWeight = FontWeight.SemiBold)
                    Text("خیاط: ${member?.fullName ?: "هنوز تعیین نشده"}")
                    Box {
                        OutlinedButton(onClick = { assignmentMenuKey = if (assignmentMenuKey == key) "" else key }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (assignment == null) "تعیین خیاط برای این مرحله" else "تغییر خیاط این مرحله")
                        }
                        DropdownMenu(expanded = assignmentMenuKey == key, onDismissRequest = { assignmentMenuKey = "" }) {
                            staffMembers.filter { it.isActive || it.id == task.staffId }.forEach { nextMember ->
                                DropdownMenuItem(text = { Text(nextMember.fullName) }, onClick = {
                                    assignStage(garment, stage, nextMember.id)
                                    assignmentMenuKey = ""
                                })
                            }
                        }
                    }
                    if (assignment != null) {
                        Box {
                            OutlinedButton(onClick = { statusMenuKey = if (statusMenuKey == key) "" else key }) { Text("وضعیت: $status") }
                            DropdownMenu(expanded = statusMenuKey == key, onDismissRequest = { statusMenuKey = "" }) {
                                garmentWorkerStageStatuses.forEach { nextStatus ->
                                    DropdownMenuItem(text = { Text(nextStatus) }, onClick = {
                                        val updatedAssignments = readGarmentWorkerAssignments(garment.sewingAssignmentsJson).map { current ->
                                            if (current.staffId == assignment.staffId) current.copy(stageStatuses = current.stageStatuses + (stage to nextStatus)) else current
                                        }
                                        onUpdateGarment(garment.copy(sewingAssignmentsJson = writeGarmentWorkerAssignments(updatedAssignments)))
                                        statusMenuKey = ""
                                    })
                                }
                            }
                        }
                    } else {
                        Text("وضعیت: در انتظار واگذاری", color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
        }
    }
}

@Composable
private fun GarmentWorkerAssignmentEditor(
    assignmentsJson: String,
    wageToman: String,
    staffMembers: List<StaffMember>,
    onAssignmentsChange: (String) -> Unit
) {
    val assignments = remember(assignmentsJson) { readGarmentWorkerAssignments(assignmentsJson) }
    val wage = MoneyInput.parseNonNegative(wageToman) ?: 0L
    fun update(staffId: Long, stages: List<String>? = null, percent: String? = null, amount: String? = null) {
        val old = assignments.firstOrNull { it.staffId == staffId }
        val nextStages = stages ?: old?.stages.orEmpty()
        val next = assignments.filterNot { it.staffId == staffId }.toMutableList()
        if (nextStages.isNotEmpty()) next.add(GarmentWorkerAssignment(
            staffId = staffId, stages = nextStages,
            percent = percent ?: old?.percent.orEmpty(),
            amountToman = amount ?: old?.amountToman.orEmpty(),
            stageStatuses = old?.stageStatuses.orEmpty().filterKeys { it in nextStages }
        ))
        onAssignmentsChange(writeGarmentWorkerAssignments(next))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("تخصیص خیاط‌ها برای این لباس", style = MaterialTheme.typography.titleSmall)
        Text("برای هر خیاط، مراحل مربوط به خودش را جداگانه انتخاب کن. برش پارچه توسط خودت انجام می‌شود و در این فهرست نیست.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        staffMembers.forEach { member ->
            val assignment = assignments.firstOrNull { it.staffId == member.id }
            var stagesExpanded by remember(member.id) { mutableStateOf(false) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(member.fullName + if (member.isActive) "" else " (غیرفعال)", fontWeight = FontWeight.SemiBold)
                    Box {
                        OutlinedButton(onClick = { stagesExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (assignment?.stages.isNullOrEmpty()) "انتخاب مراحل کاری" else assignment!!.stages.joinToString("، "))
                        }
                        DropdownMenu(expanded = stagesExpanded, onDismissRequest = { stagesExpanded = false }) {
                            garmentWorkerStages.forEach { stage ->
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = assignment?.stages?.contains(stage) == true, onCheckedChange = null)
                                            Text(stage)
                                        }
                                    },
                                    onClick = {
                                        val selected = assignment?.stages.orEmpty().toMutableList()
                                        if (stage in selected) selected.remove(stage) else selected.add(stage)
                                        update(member.id, stages = selected)
                                    }
                                )
                            }
                        }
                    }
                    if (assignment != null) {
                        OutlinedTextField(
                            value = assignment.percent,
                            onValueChange = { raw ->
                                val value = raw.filter { it.isDigit() || it == '.' || it == ',' }
                                val pct = value.replace(',', '.').toDoubleOrNull()
                                val amount = if (value.isBlank()) "" else if (pct != null && pct in 0.0..100.0 && wage > 0L)
                                    kotlin.math.round(wage * pct / 100.0).toLong().toString() else assignment.amountToman
                                update(member.id, percent = value, amount = amount)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("درصد سهم \${member.fullName} (۰ تا ۱۰۰)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        OutlinedTextField(
                            value = assignment.amountToman,
                            onValueChange = { raw ->
                                val value = raw.filter { it.isDigit() || it == ',' || it == '٬' }
                                val amount = MoneyInput.parseNonNegative(value)
                                val pct = if (value.isBlank()) "" else if (amount != null && wage > 0L)
                                    String.format(java.util.Locale.US, "%.2f", amount.toDouble() * 100.0 / wage.toDouble())
                                    else assignment.percent
                                update(member.id, amount = value, percent = pct)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("مبلغ سهم \${member.fullName} (تومان)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        if (assignment.amountToman.isNotBlank() && MoneyInput.parseNonNegative(assignment.amountToman) == null) Text("مبلغ واردشده معتبر نیست.", color = MaterialTheme.colorScheme.error)
                    } else {
                        Text("هنوز مرحله‌ای برای این خیاط انتخاب نشده است.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (staffMembers.isEmpty()) Text("ابتدا خیاط‌ها را در بخش نیروی انسانی ثبت کن.")
    }
}

@Composable
private fun MainMenuDashboard(
    orders: List<SewingOrder>,
    payments: List<Payment>,
     garments: List<Garment>,
    repairPayments: List<RepairPayment>,
    expenses: List<Expense>,
    staffPayments: List<StaffPayment>,
    staffCommissions: List<StaffCommission>,
    onSelect: (Int) -> Unit
) {
    val today = JalaliDate.today()
    val deliveredCount = garments.count { GarmentWorkflowStages.isDelivered(it.stage) }
    val activeCount = garments.size - deliveredCount
    val overdueCount = orders.sumOf { order ->
        val related = garments.filter { it.orderId == order.id }
        val orderDue = JalaliDate.normalize(order.dueDateJalali)
        if (related.isEmpty()) {
            if (orderDue != null && orderDue < today) 1 else 0
        } else {
            related.count { garment ->
                !GarmentWorkflowStages.isDelivered(garment.stage) &&
                    (JalaliDate.normalize(garment.dueDateJalali) ?: orderDue)?.let { it < today } == true
            }
        }
    }
    val received = safeTomanTotal(listOf(safeTomanTotal(payments.map { it.amountToman }), safeTomanTotal(repairPayments.map { it.amountToman })))
    val paidOut = safeTomanTotal(listOf(safeTomanTotal(expenses.map { it.amountToman }), safeTomanTotal(staffPayments.map { it.amountToman })))
    val garmentWages = safeTomanTotal(garments.map { it.wageToman })
    val directGarmentCosts = safeTomanTotal(garments.map { garment -> safeTomanTotal(listOf(garment.suppliesCostToman, garment.laborCostToman, garment.otherCostToman)) })
    val garmentWorkerCommissions = safeTomanTotal(staffCommissions.filter { it.garmentId != null }.map { it.amountToman })
    val estimatedDirectProfit = garmentWages - directGarmentCosts - garmentWorkerCommissions
    val moneyFormat = remember { java.text.NumberFormat.getNumberInstance(java.util.Locale("fa", "IR")) }

    val baseItems = listOf(
        Triple("مشتریان", "👥", 0),
        Triple("سفارش‌ها", "✂️", 1),
        Triple("برآورد اجرت دوخت", "🧮", 15),
        Triple("پرداخت‌ها", "💰", 2),
        Triple("مراحل دوخت", "🧵", 3),
        Triple("گزارش", "📊", 4),
        Triple("یادآوری پرو و تحویل", "⏰", 5),
        Triple("پشتیبان‌گیری", "💾", 6),
        Triple("هزینه‌ها", "🧾", 7),
        Triple("تعمیرات", "🪡", 8),
        Triple("تقویم", "🗓️", 9),
        Triple("اندازه‌گیری مشتری", "📏", 10),
        Triple("آرشیو الگوها", "📐", 12),
        Triple("کارکنان و حقوق", "👩‍💼", 13),
        Triple("نرخ‌نامه و اجرت", "💵", 14),
        Triple("مدیریت کار نیروها", "🧵", 16),
    )
    val context = LocalContext.current
    val menuPrefs = remember { context.getSharedPreferences("main_menu_layout", android.content.Context.MODE_PRIVATE) }
    var customizeMenu by remember { mutableStateOf(false) }
    var savedOrder by remember {
        val raw = menuPrefs.getString("destination_order", "").orEmpty()
        val parsed = raw.split(",").mapNotNull { it.toIntOrNull() }
        val valid = (parsed.filter { id -> baseItems.any { it.third == id } } + baseItems.map { it.third }).distinct()
        mutableStateOf(valid)
    }
    val items = savedOrder.mapNotNull { id -> baseItems.firstOrNull { it.third == id } }
    fun moveMenuItem(destination: Int, delta: Int) {
        val index = savedOrder.indexOf(destination)
        val target = index + delta
        if (index >= 0 && target in savedOrder.indices) {
            val changed = savedOrder.toMutableList()
            val value = changed.removeAt(index)
            changed.add(target, value)
            savedOrder = changed
            menuPrefs.edit().putString("destination_order", changed.joinToString(",")).apply()
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("داشبورد مدیریتی مزون", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("خلاصه وضعیت امروز • $today", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetric("کل سفارش‌ها", orders.size.toString(), Modifier.weight(1f))
            ReportMetric("در حال انجام", activeCount.toString(), Modifier.weight(1f))
            ReportMetric("تحویل‌شده", deliveredCount.toString(), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetric("تحویل عقب‌افتاده", overdueCount.toString(), Modifier.weight(1f))
            ReportMetric("مشتریان", orders.map { it.customerId }.distinct().size.toString(), Modifier.weight(1f))
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("خلاصه مالی ثبت‌شده", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("دریافتی دوخت و تعمیرات: ${moneyFormat.format(received)} تومان")
                Text("هزینه‌ها و حقوق پرداختی: ${moneyFormat.format(paidOut)} تومان")
                Text("مانده نقدی ثبت‌شده: ${moneyFormat.format(received - paidOut)} تومان",
                    color = if (received - paidOut >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold)
                Divider()
                Text("سود تقریبی سفارش‌ها بر اساس هزینه مستقیم ثبت‌شده: ${moneyFormat.format(estimatedDirectProfit)} تومان", fontWeight = FontWeight.Bold, color = if (estimatedDirectProfit >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Text("اجرت ثبت‌شده: ${moneyFormat.format(garmentWages)} تومان • هزینه‌های مستقیم: ${moneyFormat.format(directGarmentCosts)} تومان • درصد چرخکار: ${moneyFormat.format(garmentWorkerCommissions)} تومان")
                Text("پارچه‌ای که مشتری تهیه می‌کند از هزینه مزون کم نمی‌شود. اجاره، آب‌وبرق و سایر هزینه‌های عمومی در این سود لحاظ نشده‌اند.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("این ارقام بر اساس پرداخت‌ها و هزینه‌های ثبت‌شده‌اند؛ معادل سود حسابداری قطعی نیستند.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("منوی اصلی", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { customizeMenu = !customizeMenu }) {
                Text(if (customizeMenu) "پایان جابجایی" else "جابجایی گزینه‌ها")
            }
        }
        Text(
            if (customizeMenu) "با فلش‌های بالا و پایین، ترتیب گزینه‌ها را به سلیقه خودت تغییر بده. ترتیب جدید ذخیره می‌شود."
            else "برای ورود به هر بخش، مربع مربوط به آن را انتخاب کنید.",
            style = MaterialTheme.typography.bodyMedium
        )
        items.chunked(2).forEachIndexed { pairIndex, pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEachIndexed { itemIndex, (label, icon, destination) ->
                    val absoluteIndex = pairIndex * 2 + itemIndex
                    Card(
                        modifier = Modifier.weight(1f).heightIn(min = if (customizeMenu) 142.dp else 116.dp)
                            .clickable(enabled = !customizeMenu) { onSelect(destination) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(icon, style = MaterialTheme.typography.headlineLarge)
                            Spacer(Modifier.height(6.dp))
                            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (customizeMenu) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { moveMenuItem(destination, -1) }, enabled = absoluteIndex > 0) { Text("↑ بالا") }
                                    TextButton(onClick = { moveMenuItem(destination, 1) }, enabled = absoluteIndex < items.lastIndex) { Text("↓ پایین") }
                                }
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun newPersianCalendar(
    timeZone: android.icu.util.TimeZone = android.icu.util.TimeZone.getDefault()
): android.icu.util.Calendar {
    return android.icu.util.Calendar.getInstance(
        timeZone,
        android.icu.util.ULocale("fa_IR@calendar=persian")
    )
}

@Composable
private fun WorkCalendarScreen(
    orders: List<SewingOrder>,
    garments: List<Garment>,
    customers: List<Customer>,
    modifier: Modifier = Modifier
) {
    var monthOffset by remember { mutableIntStateOf(0) }
    var selectedDate by remember { mutableStateOf(JalaliDate.today()) }
    val context = LocalContext.current
    val capacityPrefs = remember { context.getSharedPreferences("work_capacity", android.content.Context.MODE_PRIVATE) }
    var dailyCapacityText by remember { mutableStateOf(capacityPrefs.getInt("daily_limit", 4).toString()) }
    val dailyCapacity = dailyCapacityText.toIntOrNull()?.coerceIn(1, 50) ?: 4
    val monthCalendar = remember(monthOffset) {
        newPersianCalendar().apply {
            set(android.icu.util.Calendar.DAY_OF_MONTH, 1)
            add(android.icu.util.Calendar.MONTH, monthOffset)
        }
    }
    val year = monthCalendar.get(android.icu.util.Calendar.YEAR)
    val month = monthCalendar.get(android.icu.util.Calendar.MONTH) + 1
    val monthKey = String.format(java.util.Locale.ROOT, "%04d/%02d", year, month)
    LaunchedEffect(monthKey) { selectedDate = "$monthKey/01" }
    val daysInMonth = monthCalendar.getActualMaximum(android.icu.util.Calendar.DAY_OF_MONTH)
    val firstDayOffset = monthCalendar.get(android.icu.util.Calendar.DAY_OF_WEEK) % 7 // Saturday-first
    val events = remember(orders, garments) {
        buildList {
            orders.forEach { order ->
                val related = garments.filter { it.orderId == order.id }
                val orderDue = JalaliDate.normalize(order.dueDateJalali)
                if (related.isEmpty()) {
                    orderDue?.let { date -> add(Triple(date, "تحویل", "${order.title} • سفارش #${order.id}")) }
                } else {
                    related.filterNot { GarmentWorkflowStages.isDelivered(it.stage) }.forEach { garment ->
                        val date = JalaliDate.normalize(garment.dueDateJalali) ?: orderDue
                        date?.let { add(Triple(it, "تحویل", "${garment.garmentName} • ${order.title}")) }
                    }
                }
            }
            garments.forEach { garment ->
                val order = orders.firstOrNull { it.id == garment.orderId } ?: return@forEach
                val stageIndex = GarmentWorkflowStages.indexOf(garment.stage)
                if (stageIndex <= 4) JalaliDate.normalize(garment.firstFittingDateJalali)?.let { date ->
                    add(Triple(date, "پرو اول", "${garment.garmentName} • ${order.title}"))
                }
                if (stageIndex <= 5) JalaliDate.normalize(garment.secondFittingDateJalali)?.let { date ->
                    add(Triple(date, "پرو دوم", "${garment.garmentName} • ${order.title}"))
                }
                if (stageIndex <= 6) JalaliDate.normalize(garment.thirdFittingDateJalali)?.let { date ->
                    add(Triple(date, "پرو سوم", "${garment.garmentName} • ${order.title}"))
                }
            }
        }.sortedBy { it.first }
    }
    val dayEvents = events.filter { it.first == selectedDate }
    val overloadedDates = events.groupingBy { it.first }.eachCount().filterValues { it > dailyCapacity }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("تقویم کاری مزون", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("ظرفیت روزانه مزون", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), 
            value = dailyCapacityText,
            onValueChange = { raw ->
                val normalized = raw.map { ch -> when (ch) { in '۰'..'۹' -> ('0'.code + ch.code - '۰'.code).toChar(); in '٠'..'٩' -> ('0'.code + ch.code - '٠'.code).toChar(); else -> ch } }.filter { it.isDigit() }.take(2).joinToString("")
                dailyCapacityText = normalized
                normalized.toIntOrNull()?.takeIf { it in 1..50 }?.let { capacityPrefs.edit().putInt("daily_limit", it).apply() }
            },
            label = { Text("حداکثر تعداد پرو و تحویل در روز") },
            supportingText = { Text("عدد بین ۱ تا ۵۰؛ مقدار انتخابی روی گوشی ذخیره می‌شود.") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("روزهای دارای تداخل در این ماه: ${overloadedDates.keys.count { it.startsWith(monthKey) }}", color = if (overloadedDates.keys.any { it.startsWith(monthKey) }) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            Text("ظرفیت: $dailyCapacity کار", style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { monthOffset-- }) { Text("ماه قبل") }
            Text("$year/${month.toString().padStart(2, '0')}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            TextButton(onClick = { monthOffset++ }) { Text("ماه بعد") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("ش", "ی", "د", "س", "چ", "پ", "ج").forEach { Text(it, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold) }
        }
        val cells = (0 until firstDayOffset).map { "" } + (1..daysInMonth).map { it.toString() }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { day ->
                    val date = if (day.isBlank()) "" else "$monthKey/${day.padStart(2, '0')}"
                    val count = events.count { it.first == date }
                    val chosen = date.isNotBlank() && selectedDate == date
                    Box(Modifier.weight(1f).height(54.dp).then(if (chosen) Modifier.background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.medium) else Modifier).clickable(enabled = date.isNotBlank()) { selectedDate = date }.padding(3.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Text(day, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal)
                            if (count > 0) Text("•".repeat(count.coerceAtMost(3)), color = if (count > dailyCapacity) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            if (count > dailyCapacity) Text("!", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        HorizontalDivider()
        Text("برنامه روز $selectedDate", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("کارهای برنامه‌ریزی‌شده: ${dayEvents.size} از $dailyCapacity")
            Text("ظرفیت باقی‌مانده: ${(dailyCapacity - dayEvents.size).coerceAtLeast(0)}")
        }
        if (dayEvents.size > dailyCapacity) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                Text("تداخل کاری: ${dayEvents.size - dailyCapacity} مورد بیشتر از ظرفیت روزانه ثبت شده است. تاریخ پرو یا تحویل را جابه‌جا کنید.", modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        if (dayEvents.isEmpty()) Text("برای این روز کاری ثبت نشده است.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        dayEvents.forEach { event ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(event.second, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text(event.third)
                }
            }
        }
        val overdue = events.filter { it.first < JalaliDate.today() }
        if (overdue.isNotEmpty()) {
            HorizontalDivider()
            Text("موعدهای گذشته", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            overdue.take(30).forEach { event ->
                ListItem(headlineContent = { Text(event.third) }, supportingContent = { Text("${event.second} • ${event.first}") })
            }
        }
    }
}

@Composable
private fun CustomerScreen(
    customers: List<Customer>,
    orders: List<SewingOrder>,
    measurements: List<CustomerMeasurement>,
    measurementTemplates: List<MeasurementTemplate>,
    garments: List<Garment>,
    corrections: List<GarmentCorrection>,
    orderMeasurementSnapshots: List<OrderMeasurementSnapshot>,
    repairs: List<RepairOrder>,
    payments: List<Payment>,
    repairPayments: List<RepairPayment>,
    sewingEstimates: List<SewingEstimate>,
    modifier: Modifier = Modifier,
    onSave: (String, String, String, String) -> Unit,
    onUpdate: (Customer) -> Unit,
    onAddMeasurement: (CustomerMeasurement) -> Unit,
    onUpdateMeasurement: (CustomerMeasurement) -> Unit,
    onDeleteMeasurement: (CustomerMeasurement) -> Unit,
    onOpenMeasurements: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var notebookName by remember { mutableStateOf("") }
    var notebookPage by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Customer?>(null) }
    var editName by remember { mutableStateOf("") }
    var editPhone by remember { mutableStateOf("") }
    var editNotebookName by remember { mutableStateOf("") }
    var editNotebookPage by remember { mutableStateOf("") }
    var expandedCustomer by remember { mutableStateOf<Long?>(null) }
    var fullScreenCustomer by remember { mutableStateOf<Customer?>(null) }
    var fullScreenName by remember { mutableStateOf("") }
    var fullScreenPhone by remember { mutableStateOf("") }
    var fullScreenNotes by remember { mutableStateOf("") }
    var fullScreenNotebookName by remember { mutableStateOf("") }
    var fullScreenNotebookPage by remember { mutableStateOf("") }
    var contactMessage by remember { mutableStateOf("") }
    var measurementType by remember { mutableStateOf("") }
    var measurementName by remember { mutableStateOf("") }
    var measurementValue by remember { mutableStateOf("") }
    var measurementUnit by remember { mutableStateOf("سانتی‌متر") }
    var measurementNote by remember { mutableStateOf("") }
    var measurementNotebookName by remember { mutableStateOf("") }
    var measurementNotebookPage by remember { mutableStateOf("") }
    var editingMeasurement by remember { mutableStateOf<CustomerMeasurement?>(null) }
    var editMeasurementName by remember { mutableStateOf("") }
    var editMeasurementValue by remember { mutableStateOf("") }
    var editMeasurementType by remember { mutableStateOf("") }
    var editMeasurementUnit by remember { mutableStateOf("") }
    var editMeasurementNote by remember { mutableStateOf("") }
    var editMeasurementNotebookName by remember { mutableStateOf("") }
    var editMeasurementNotebookPage by remember { mutableStateOf("") }
    val context = LocalContext.current
    val contactPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val selectedUri = result.data?.data
            if (selectedUri == null) {
                contactMessage = "مخاطبی انتخاب نشد."
            } else {
                try {
                    var pickedName = ""
                    var contactId = ""
                    context.contentResolver.query(
                        selectedUri,
                        arrayOf(
                            ContactsContract.Contacts._ID,
                            ContactsContract.Contacts.DISPLAY_NAME
                        ),
                        null, null, null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            contactId = cursor.getString(
                                cursor.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
                            ).orEmpty()
                            pickedName = cursor.getString(
                                cursor.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME)
                            ).orEmpty().trim()
                        }
                    }

                    // Pick one contact (not one row per phone number), then use its
                    // primary phone number; fall back to its first available number.
                    var pickedPhone = ""
                    if (contactId.isNotBlank()) {
                        context.contentResolver.query(
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            arrayOf(
                                ContactsContract.CommonDataKinds.Phone.NUMBER,
                                ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
                                ContactsContract.CommonDataKinds.Phone.IS_PRIMARY
                            ),
                            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                            arrayOf(contactId),
                            "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC, ${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC, ${ContactsContract.CommonDataKinds.Phone._ID} ASC"
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                pickedPhone = cursor.getString(
                                    cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                                ).orEmpty().trim()
                            }
                        }
                    }

                    if (pickedName.isBlank() && pickedPhone.isBlank()) {
                        contactMessage = "اطلاعات مخاطب از گوشی خوانده نشد؛ دوباره انتخاب کنید."
                    } else if (pickedPhone.isBlank()) {
                        contactMessage = "این مخاطب شماره تلفن قابل خواندن ندارد."
                    } else {
                        val normalized = pickedPhone.filter(Char::isDigit).takeLast(10)
                        val duplicate = customers.firstOrNull {
                            normalized.isNotBlank() && it.phone.filter(Char::isDigit).takeLast(10) == normalized
                        }
                        if (duplicate != null) {
                            editing = duplicate
                            editName = pickedName.ifBlank { duplicate.fullName }
                            editPhone = pickedPhone
                            contactMessage = "این شماره قبلاً ثبت شده است؛ فرم ویرایش مشتری باز شد."
                        } else {
                            name = pickedName
                            phone = pickedPhone
                            contactMessage = "مخاطب انتخاب شد. برای ثبت، دکمه ذخیره مشتری را بزنید."
                        }
                    }
                } catch (error: Exception) {
                    contactMessage = "خواندن مخاطب ناموفق بود. دوباره تلاش کنید."
                }
            }
        }
    }
    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            contactMessage = "دسترسی مخاطبین تأیید شد."
            contactPicker.launch(Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI))
        } else {
            contactMessage = "برای انتخاب نام و شماره مخاطب، اجازه دسترسی به مخاطبین را فعال کنید."
        }
    }
    fun dialCustomer(number: String) {
        if (number.isBlank()) return
        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))) }
    }
    fun messageCustomer(number: String) {
        if (number.isBlank()) return
        runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))) }
    }
    fun saveToPhoneContacts(customer: Customer) {
        val intent = Intent(Intent.ACTION_INSERT).apply {
            type = ContactsContract.Contacts.CONTENT_TYPE
            putExtra(ContactsContract.Intents.Insert.NAME, customer.fullName)
            putExtra(ContactsContract.Intents.Insert.PHONE, customer.phone)
            putExtra(ContactsContract.Intents.Insert.PHONE_TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
        }
        runCatching { context.startActivity(intent) }.onFailure { contactMessage = "برنامه مخاطبین برای ذخیره در دسترس نیست." }
    }
    // Before a search, show only the customer whose measurement was most recently recorded.
    // Once the user starts searching, search across all customers as usual.
    val shown = if (search.isBlank()) {
        val latestMeasuredCustomerId = measurements.maxByOrNull { it.createdAt }?.customerId
        customers.filter { it.id == latestMeasuredCustomerId }
    } else {
        customers.filter {
            it.fullName.contains(search.trim(), ignoreCase = true) ||
                it.phone.contains(search.trim())
        }
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("ثبت مشتری", style = MaterialTheme.typography.titleLarge)
        OutlinedButton(onClick = onOpenMeasurements, modifier = Modifier.fillMaxWidth()) {
            Text("ورود به صفحه مستقل اندازه‌گیری مشتری")
        }
        OutlinedTextField(name, { name = it }, label = { Text("نام و نام خانوادگی") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(phone, { phone = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), label = { Text("شماره تماس") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(notebookName, { notebookName = it }, label = { Text("نام دفتر اندازه‌گیری") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(notebookPage, { notebookPage = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("شماره صفحه دفتر") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedButton(
            onClick = {
                if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    contactPicker.launch(Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI))
                } else {
                    contactsPermissionLauncher.launch(android.Manifest.permission.READ_CONTACTS)
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("انتخاب / همگام‌سازی از مخاطبین گوشی") }
        if (contactMessage.isNotBlank()) Text(contactMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        Button(onClick = {
            if (name.isNotBlank()) { onSave(name.trim(), phone.trim(), notebookName.trim(), notebookPage.trim()); name = ""; phone = ""; notebookName = ""; notebookPage = "" }
        }, modifier = Modifier.fillMaxWidth()) { Text("ذخیره مشتری") }
        OutlinedTextField(search, { search = it }, label = { Text("جست‌وجوی نام یا شماره") }, modifier = Modifier.fillMaxWidth())
        Text("تعداد مشتریان: ${customers.size}")
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEach { c ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        TextButton(
                            onClick = {
                                fullScreenCustomer = c
                                fullScreenName = c.fullName
                                fullScreenPhone = c.phone
                                fullScreenNotes = c.notes
                                fullScreenNotebookName = c.notebookName
                                fullScreenNotebookPage = c.notebookPage
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(c.fullName, style = MaterialTheme.typography.titleMedium)
                        }
                        if (c.phone.isNotBlank()) Text(c.phone)
                        if (c.notebookName.isNotBlank() || c.notebookPage.isNotBlank()) Text("دفتر اندازه‌گیری: ${c.notebookName.ifBlank { "ثبت نشده" }} | صفحه: ${c.notebookPage.ifBlank { "ثبت نشده" }}", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { dialCustomer(c.phone) }, enabled = c.phone.isNotBlank()) { Text("تماس") }
                            TextButton(onClick = { messageCustomer(c.phone) }, enabled = c.phone.isNotBlank()) { Text("پیامک") }
                            TextButton(onClick = { saveToPhoneContacts(c) }, enabled = c.phone.isNotBlank()) { Text("ذخیره در مخاطبین") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { expandedCustomer = if (expandedCustomer == c.id) null else c.id }) {
                                Text(if (expandedCustomer == c.id) "بستن سوابق" else "مشاهده پرونده و سوابق")
                            }
                            TextButton(onClick = { editing = c; editName = c.fullName; editPhone = c.phone; editNotebookName = c.notebookName; editNotebookPage = c.notebookPage }) { Text("ویرایش") }
                        }
                        if (expandedCustomer == c.id) {
                            HorizontalDivider()
                            OutlinedButton(onClick = {
                                val customerOrders = orders.filter { it.customerId == c.id }.sortedByDescending { it.createdAt }
                                val customerOrderIds = customerOrders.map { it.id }.toSet()
                                val customerGarments = garments.filter { it.orderId in customerOrderIds }
                                val customerGarmentIds = customerGarments.map { it.id }.toSet()
                                val customerCorrections = corrections.filter { it.garmentId in customerGarmentIds }
                                val currentMeasurements = measurements.filter { it.customerId == c.id }
                                val html = buildCustomerReportHtml(context, c, currentMeasurements, customerOrders, customerGarments, customerCorrections, orderMeasurementSnapshots)
                                val webView = WebView(context)
                                webView.settings.defaultTextEncodingName = "UTF-8"
                                webView.webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView, url: String?) {
                                        val printManager = context.getSystemService(android.content.Context.PRINT_SERVICE) as PrintManager
                                        val adapter = view.createPrintDocumentAdapter("Parvande-${c.id}")
                                        printManager.print("پرونده ${c.fullName}", adapter, PrintAttributes.Builder().build())
                                    }
                                }
                                webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                            }, modifier = Modifier.fillMaxWidth()) { Text("تهیه PDF پرونده مشتری") }
                            Text("اندازه‌های اختصاصی این مشتری", style = MaterialTheme.typography.titleSmall)
                            Text("هر عنوان اندازه‌ای که لازم داری اضافه کن؛ می‌توانی آن را به نوع لباس هم مرتبط کنی.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedTextField(measurementType, { measurementType = it }, label = { Text("نوع لباس (مثلاً شلوار، مانتو، شومیز)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            val matchingTemplates = measurementTemplates.filter { it.garmentType.equals(measurementType.trim(), ignoreCase = true) }
                            var templateValues by remember(c.id, measurementType) { mutableStateOf(emptyMap<Long, String>()) }
                            if (matchingTemplates.isNotEmpty()) {
                                Text("اندازه‌های آماده ${measurementType.trim()} برای این مشتری:", style = MaterialTheme.typography.titleSmall)
                                matchingTemplates.forEach { template ->
                                    val previous = measurements.firstOrNull {
                                        it.customerId == c.id && it.garmentType.equals(template.garmentType, ignoreCase = true) && it.measurementName.equals(template.measurementName, ignoreCase = true)
                                    }
                                    val templateValue = templateValues[template.id] ?: previous?.measurementValue.orEmpty()
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = templateValue,
                                            onValueChange = { templateValues = templateValues + (template.id to it) },
                                            label = { Text(template.measurementName) },
                                            suffix = { Text(template.unit) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                        )
                                    }
                                }
                            }
                            OutlinedTextField(measurementName, { measurementName = it }, label = { Text("عنوان اندازه جدید؛ مثلاً دور مچ") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(measurementValue, { measurementValue = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("مقدار") }, modifier = Modifier.weight(1f), singleLine = true)
                                OutlinedTextField(measurementUnit, { measurementUnit = it }, label = { Text("واحد") }, modifier = Modifier.weight(1f), singleLine = true)
                            }
                            OutlinedTextField(measurementNote, { measurementNote = it }, label = { Text("توضیح (اختیاری)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedTextField(measurementNotebookName, { measurementNotebookName = it }, label = { Text("دفتر اندازه‌گیری") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedTextField(measurementNotebookPage, { measurementNotebookPage = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("شماره صفحه") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Button(onClick = {
                                matchingTemplates.forEach { template ->
                                    val previous = measurements.firstOrNull {
                                        it.customerId == c.id && it.garmentType.equals(template.garmentType, ignoreCase = true) && it.measurementName.equals(template.measurementName, ignoreCase = true)
                                    }
                                    val value = templateValues[template.id] ?: previous?.measurementValue.orEmpty()
                                    if (previous != null || value.isNotBlank()) {
                                        val updated = CustomerMeasurement(id = previous?.id ?: 0, customerId = c.id, garmentType = template.garmentType, measurementName = template.measurementName, measurementValue = value.trim(), unit = template.unit, note = previous?.note.orEmpty(), notebookName = previous?.notebookName ?: measurementNotebookName.trim(), notebookPage = previous?.notebookPage ?: measurementNotebookPage.trim(), createdAt = previous?.createdAt ?: System.currentTimeMillis())
                                        if (previous == null) onAddMeasurement(updated) else onUpdateMeasurement(updated)
                                    }
                                }
                                if (measurementName.isNotBlank()) onAddMeasurement(CustomerMeasurement(customerId = c.id, garmentType = measurementType.trim(), measurementName = measurementName.trim(), measurementValue = measurementValue.trim(), unit = measurementUnit.trim(), note = measurementNote.trim(), notebookName = measurementNotebookName.trim(), notebookPage = measurementNotebookPage.trim()))
                                measurementType = ""; measurementName = ""; measurementValue = ""; measurementUnit = "سانتی‌متر"; measurementNote = ""; measurementNotebookName = ""; measurementNotebookPage = ""; templateValues = emptyMap()
                            }, enabled = matchingTemplates.isNotEmpty() || measurementName.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("ذخیره همه اندازه‌ها و تغییرات") }
                            val customerMeasurements = measurements.filter { it.customerId == c.id }
                            if (customerMeasurements.isEmpty()) Text("هنوز اندازه اختصاصی ثبت نشده است.", style = MaterialTheme.typography.bodySmall)
                            customerMeasurements.forEach { m ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${m.measurementName}: ${m.measurementValue} ${m.unit}")
                                        if (m.notebookName.isNotBlank() || m.notebookPage.isNotBlank()) Text("محل ثبت: دفتر ${m.notebookName.ifBlank { "—" }}، صفحه ${m.notebookPage.ifBlank { "—" }}", style = MaterialTheme.typography.bodySmall)
                                        if (m.garmentType.isNotBlank()) Text("نوع لباس: ${m.garmentType}", style = MaterialTheme.typography.bodySmall)
                                        if (m.note.isNotBlank()) Text(m.note, style = MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(onClick = { editingMeasurement = m; editMeasurementName = m.measurementName; editMeasurementValue = m.measurementValue; editMeasurementType = m.garmentType; editMeasurementUnit = m.unit; editMeasurementNote = m.note; editMeasurementNotebookName = m.notebookName; editMeasurementNotebookPage = m.notebookPage }) { Text("ویرایش") }
                                    TextButton(onClick = { onDeleteMeasurement(m) }) { Text("حذف") }
                                }
                                HorizontalDivider()
                            }
                            HorizontalDivider()
                            val history = orders.filter { it.customerId == c.id }
                            val customerOrderIds = history.map { it.id }.toSet()
                            val customerRepairs = repairs.filter { it.customerId == c.id }
                            val customerRepairIds = customerRepairs.map { it.id }.toSet()
                            val customerReceived = safeTomanTotal(listOf(
                                safeTomanTotal(payments.filter { it.orderId in customerOrderIds }.map { it.amountToman }),
                                safeTomanTotal(repairPayments.filter { it.repairOrderId in customerRepairIds }.map { it.amountToman })
                            ))
                            val customerGarments = garments.filter { it.orderId in customerOrderIds }
                            val totalOrderWage = safeTomanTotal(listOf(safeTomanTotal(history.map { it.wageToman }), safeTomanTotal(customerRepairs.map { it.priceToman })))
                            val remainingCustomerBalance = safeTomanSubtract(totalOrderWage, customerReceived).coerceAtLeast(0L)
                            val moneyFmt = remember { java.text.NumberFormat.getNumberInstance(java.util.Locale("fa", "IR")) }
                            Text("خلاصه مالی مشتری", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("مجموع اجرت سفارش‌ها و تعمیرات: ${moneyFmt.format(totalOrderWage)} تومان")
                                    Text("مجموع دریافتی ثبت‌شده: ${moneyFmt.format(customerReceived)} تومان")
                                    Text("مانده تقریبی: ${moneyFmt.format(remainingCustomerBalance)} تومان",
                                        color = if (remainingCustomerBalance > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold)
                                    Text("مانده بر اساس اجرت کل سفارش و پرداخت‌های ثبت‌شده محاسبه شده؛ تخفیف یا هزینه‌های خارج از ثبت ممکن است در آن لحاظ نشده باشد.",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text("سفارش‌های تعمیرات: ${customerRepairs.size}", style = MaterialTheme.typography.bodyMedium)
                            customerRepairs.forEach { repair ->
                                val paid = safeTomanTotal(repairPayments.filter { it.repairOrderId == repair.id }.map { it.amountToman })
                                Text("• ${repair.garmentName} | مبلغ: ${moneyFmt.format(repair.priceToman)} | دریافتی: ${moneyFmt.format(paid)} تومان")
                            }
                            val garmentById = customerGarments.associateBy { it.id }
                            val customerCorrections = corrections.filter { it.garmentId in garmentById.keys }
                            val galleryPhotos = buildList {
                                customerGarments.forEach { garment ->
                                    val order = history.firstOrNull { it.id == garment.orderId }
                                    garment.photoUri?.takeIf { it.isNotBlank() }?.let {
                                        add(Triple(it, "عکس مدل لباس", "${order?.title.orEmpty()} • ${garment.garmentName}"))
                                    }
                                }
                                customerCorrections.forEach { correction ->
                                    val garment = garmentById[correction.garmentId]
                                    val order = history.firstOrNull { it.id == garment?.orderId }
                                    correction.beforePhotoUri?.takeIf { it.isNotBlank() }?.let {
                                        add(Triple(it, "قبل از اصلاح", "${order?.title.orEmpty()} • ${garment?.garmentName.orEmpty()} • ${correction.title}"))
                                    }
                                    correction.afterPhotoUri?.takeIf { it.isNotBlank() }?.let {
                                        add(Triple(it, "بعد از اصلاح", "${order?.title.orEmpty()} • ${garment?.garmentName.orEmpty()} • ${correction.title}"))
                                    }
                                }
                            }
                            Text("گالری تصاویر مشتری", style = MaterialTheme.typography.titleSmall)
                            if (galleryPhotos.isEmpty()) Text("هنوز عکسی برای لباس‌ها یا اصلاحات این مشتری ثبت نشده است.", style = MaterialTheme.typography.bodySmall)
                            else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                galleryPhotos.forEach { (photoUri, photoKind, photoDescription) ->
                                    Column(Modifier.width(150.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        PhotoEvidence(photoUri, photoKind, width = 150.dp, height = 130.dp)
                                        Text(photoDescription, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                                    }
                                }
                            }
                            HorizontalDivider()
                            Text("تعداد سفارش‌ها: ${history.size}", style = MaterialTheme.typography.titleSmall)
                            if (history.isEmpty()) Text("هنوز سفارشی برای این مشتری ثبت نشده است.")
                            history.forEach { order ->
                                Text("• ${order.title} | موعد: ${order.dueDateJalali.ifBlank { "ثبت نشده" }} | اجرت: ${"%,d".format(order.wageToman)} تومان")
                            }
                        }
                    }
                }
            }
        }
    }
    fullScreenCustomer?.let { customer ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { fullScreenCustomer = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("پرونده کامل مشتری", style = MaterialTheme.typography.headlineSmall)
                        TextButton(onClick = { fullScreenCustomer = null }) { Text("بازگشت") }
                    }
                    Text("مشخصات مشتری", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = fullScreenName,
                        onValueChange = { fullScreenName = it },
                        label = { Text("نام و نام خانوادگی") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), 
                        value = fullScreenPhone,
                        onValueChange = { fullScreenPhone = it },
                        label = { Text("شماره تماس") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(value = fullScreenNotebookName, onValueChange = { fullScreenNotebookName = it }, label = { Text("دفتر اندازه‌گیری") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = fullScreenNotebookPage, onValueChange = { fullScreenNotebookPage = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("شماره صفحه دفتر") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(
                        value = fullScreenNotes,
                        onValueChange = { fullScreenNotes = it },
                        label = { Text("توضیحات و یادداشت مشتری") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    Button(
                        onClick = {
                            if (fullScreenName.isNotBlank()) {
                                onUpdate(customer.copy(
                                    fullName = fullScreenName.trim(),
                                    phone = fullScreenPhone.trim(),
                                    notes = fullScreenNotes.trim(),
                                    notebookName = fullScreenNotebookName.trim(),
                                    notebookPage = fullScreenNotebookPage.trim()
                                ))
                                fullScreenCustomer = customer.copy(
                                    fullName = fullScreenName.trim(),
                                    phone = fullScreenPhone.trim(),
                                    notes = fullScreenNotes.trim(),
                                    notebookName = fullScreenNotebookName.trim(),
                                    notebookPage = fullScreenNotebookPage.trim()
                                )
                            }
                        },
                        enabled = fullScreenName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("ذخیره تغییرات مشتری") }

                    HorizontalDivider()
                    val fullCustomerOrders = orders.filter { it.customerId == customer.id }.sortedByDescending { it.createdAt }
                    val fullOrderIds = fullCustomerOrders.map { it.id }.toSet()
                    val fullCustomerRepairs = repairs.filter { it.customerId == customer.id }
                    val fullRepairIds = fullCustomerRepairs.map { it.id }.toSet()
                    val fullReceived = safeTomanTotal(listOf(
                        safeTomanTotal(payments.filter { it.orderId in fullOrderIds }.map { it.amountToman }),
                        safeTomanTotal(repairPayments.filter { it.repairOrderId in fullRepairIds }.map { it.amountToman })
                    ))
                    val fullTotal = safeTomanTotal(listOf(safeTomanTotal(fullCustomerOrders.map { it.wageToman }), safeTomanTotal(fullCustomerRepairs.map { it.priceToman })))
                    val fullMoneyFmt = remember { java.text.NumberFormat.getNumberInstance(java.util.Locale("fa", "IR")) }
                    val customerEstimates = sewingEstimates.filter { it.customerId == customer.id }.sortedByDescending { it.createdAt }
                    Text("برآوردهای اجرت این مشتری", style = MaterialTheme.typography.titleLarge)
                    if (customerEstimates.isEmpty()) {
                        Text("هنوز برآورد اجرتی برای این مشتری ذخیره نشده است.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        customerEstimates.forEach { estimate ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("${estimate.model} • ${estimate.estimateDateJalali}", fontWeight = FontWeight.SemiBold)
                                    Text("اجرت پیشنهادی: ${fullMoneyFmt.format(estimate.totalToman)} تومان")
                                    estimate.approvedPriceToman?.let { Text("مبلغ تأییدشده: ${fullMoneyFmt.format(it)} تومان") }
                                    if (estimate.fabric.isNotBlank()) Text("پارچه: ${estimate.fabric}")
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Text("خلاصه مالی و سفارش‌ها", style = MaterialTheme.typography.titleLarge)
                    Text("تعداد سفارش دوخت: ${fullCustomerOrders.size} | تعمیرات: ${fullCustomerRepairs.size}")
                    Text("مجموع اجرت: ${fullMoneyFmt.format(fullTotal)} تومان")
                    Text("مجموع دریافتی: ${fullMoneyFmt.format(fullReceived)} تومان")
                    Text("مانده تقریبی: ${fullMoneyFmt.format((fullTotal - fullReceived).coerceAtLeast(0L))} تومان",
                        color = if (fullTotal > fullReceived) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    Text("اندازه‌های ثبت‌شده", style = MaterialTheme.typography.titleLarge)
                    val customerMeasurementsFull = measurements.filter { it.customerId == customer.id }
                    if (customerMeasurementsFull.isEmpty()) {
                        Text("هنوز اندازه‌ای برای این مشتری ثبت نشده است.")
                    } else {
                        customerMeasurementsFull.sortedBy { it.garmentType + it.measurementName }.forEach { measurement ->
                            Card(Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(measurement.measurementName, style = MaterialTheme.typography.titleMedium)
                                        Text("${measurement.measurementValue} ${measurement.unit}")
                                        if (measurement.garmentType.isNotBlank()) {
                                            Text("نوع لباس: ${measurement.garmentType}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (measurement.notebookName.isNotBlank() || measurement.notebookPage.isNotBlank()) Text("محل ثبت: دفتر ${measurement.notebookName.ifBlank { "—" }}، صفحه ${measurement.notebookPage.ifBlank { "—" }}", style = MaterialTheme.typography.bodySmall)
                                        if (measurement.note.isNotBlank()) {
                                            Text(measurement.note, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    TextButton(onClick = {
                                        editingMeasurement = measurement
                                        editMeasurementName = measurement.measurementName
                                        editMeasurementValue = measurement.measurementValue
                                        editMeasurementType = measurement.garmentType
                                        editMeasurementUnit = measurement.unit
                                        editMeasurementNote = measurement.note
                                        editMeasurementNotebookName = measurement.notebookName
                                        editMeasurementNotebookPage = measurement.notebookPage
                                        fullScreenCustomer = null
                                    }) { Text("ویرایش") }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Text("سفارش‌های مشتری", style = MaterialTheme.typography.titleLarge)
                    
                    if (fullCustomerOrders.isEmpty()) Text("هنوز سفارشی برای این مشتری ثبت نشده است.")
                    else fullCustomerOrders.forEach { order ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(order.title, style = MaterialTheme.typography.titleMedium)
                                Text("موعد تحویل: ${order.dueDateJalali.ifBlank { "ثبت نشده" }}")
                                Text("اجرت: ${"%,d".format(order.wageToman)} تومان")
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { customer ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("ویرایش اطلاعات مشتری") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(editName, { editName = it }, label = { Text("نام و نام خانوادگی") })
                    OutlinedTextField(editPhone, { editPhone = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), label = { Text("شماره تماس") })
                    OutlinedTextField(editNotebookName, { editNotebookName = it }, label = { Text("دفتر اندازه‌گیری") })
                    OutlinedTextField(editNotebookPage, { editNotebookPage = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("شماره صفحه") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (editName.isNotBlank()) onUpdate(customer.copy(fullName = editName.trim(), phone = editPhone.trim(), notebookName = editNotebookName.trim(), notebookPage = editNotebookPage.trim()))
                    editing = null
                }) { Text("ذخیره تغییرات") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("انصراف") } }
        )
    }
    editingMeasurement?.let { target ->
        AlertDialog(
            onDismissRequest = { editingMeasurement = null },
            title = { Text("ویرایش اندازه اختصاصی") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(editMeasurementType, { editMeasurementType = it }, label = { Text("نوع لباس") })
                    OutlinedTextField(editMeasurementName, { editMeasurementName = it }, label = { Text("عنوان اندازه") })
                    OutlinedTextField(editMeasurementValue, { editMeasurementValue = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("مقدار") })
                    OutlinedTextField(editMeasurementUnit, { editMeasurementUnit = it }, label = { Text("واحد") })
                    OutlinedTextField(editMeasurementNote, { editMeasurementNote = it }, label = { Text("توضیح") })
                    OutlinedTextField(editMeasurementNotebookName, { editMeasurementNotebookName = it }, label = { Text("دفتر اندازه‌گیری") })
                    OutlinedTextField(editMeasurementNotebookPage, { editMeasurementNotebookPage = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("شماره صفحه") })
                }
            },
            confirmButton = { TextButton(enabled = editMeasurementName.isNotBlank() && editMeasurementValue.isNotBlank(), onClick = {
                onUpdateMeasurement(target.copy(garmentType = editMeasurementType.trim(), measurementName = editMeasurementName.trim(), measurementValue = editMeasurementValue.trim(), unit = editMeasurementUnit.trim(), note = editMeasurementNote.trim(), notebookName = editMeasurementNotebookName.trim(), notebookPage = editMeasurementNotebookPage.trim()))
                editingMeasurement = null
            }) { Text("ذخیره") } },
            dismissButton = { TextButton(onClick = { editingMeasurement = null }) { Text("انصراف") } }
        )
    }
}

private fun htmlEscape(value: String): String = value
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&#39;")

private fun buildCustomerReportHtml(
    context: android.content.Context,
    customer: Customer,
    measurements: List<CustomerMeasurement>,
    orders: List<SewingOrder>,
    garments: List<Garment>,
    corrections: List<GarmentCorrection>,
    snapshots: List<OrderMeasurementSnapshot>
): String {
    val body = StringBuilder()
    body.append("<h1>پرونده مشتری</h1><h2>${htmlEscape(customer.fullName)}</h2>")
    body.append("<p>شماره تماس: ${htmlEscape(customer.phone.ifBlank { "ثبت نشده" })}</p>")
    body.append("<p>دفتر اندازه‌گیری: ${htmlEscape(customer.notebookName.ifBlank { "ثبت نشده" })} | صفحه: ${htmlEscape(customer.notebookPage.ifBlank { "ثبت نشده" })}</p>")
    body.append("<h2>اندازه‌های فعلی مشتری</h2>")
    if (measurements.isEmpty()) body.append("<p>اندازه‌ای ثبت نشده است.</p>")
    measurements.forEach { m -> body.append("<p>• ${htmlEscape(m.garmentType)} — ${htmlEscape(m.measurementName)}: ${htmlEscape(m.measurementValue)} ${htmlEscape(m.unit)} | دفتر: ${htmlEscape(m.notebookName)} | صفحه: ${htmlEscape(m.notebookPage)} ${htmlEscape(m.note)}</p>") }
    body.append("<h2>سوابق سفارش‌ها</h2>")
    if (orders.isEmpty()) body.append("<p>سفارشی ثبت نشده است.</p>")
    orders.forEach { order ->
        body.append("<section><h3>سفارش: ${htmlEscape(order.title)}</h3><p>تاریخ ثبت: ${java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale("fa")).format(java.util.Date(order.createdAt))} | موعد: ${htmlEscape(order.dueDateJalali.ifBlank { "ثبت نشده" })}</p>")
        body.append("<p>توضیحات: ${htmlEscape(order.description)} | اجرت کل: ${"%,d".format(order.wageToman)} تومان</p>")
        garments.filter { it.orderId == order.id }.forEach { g ->
            body.append("<h4>لباس: ${htmlEscape(g.garmentName)}</h4><p>پارچه: ${htmlEscape(g.fabric)} | مرحله: ${htmlEscape(g.stage)} | اجرت: ${"%,d".format(g.wageToman)} تومان</p><p>${htmlEscape(g.details)}</p>")
            val garmentSnapshots = snapshots.filter { it.orderId == order.id && (it.garmentId == g.id || it.garmentId == null) }
            if (garmentSnapshots.isNotEmpty()) {
                body.append("<p><b>اندازه‌های ثبت‌شده هنگام سفارش:</b></p>")
                garmentSnapshots.forEach { m -> body.append("<p>• ${htmlEscape(m.measurementName)}: ${htmlEscape(m.measurementValue)} ${htmlEscape(m.unit)} ${htmlEscape(m.note)}</p>") }
            }
            val garmentCorrections = corrections.filter { it.garmentId == g.id }
            if (garmentCorrections.isNotEmpty()) {
                body.append("<p><b>اصلاحات و پروها:</b></p>")
                garmentCorrections.forEach { fix ->
                    body.append("<p>• ${htmlEscape(fix.correctionDateJalali)} | ${htmlEscape(fix.fittingStage)} | ${htmlEscape(fix.title)}: ${htmlEscape(fix.description)}</p>")
                    fun imageTag(raw: String?, label: String): String {
                        if (raw.isNullOrBlank()) return ""
                        return runCatching {
                            val uri = Uri.parse(raw)
                            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching ""
                            if (bytes.size > 5 * 1024 * 1024) return@runCatching ""
                            val mime = context.contentResolver.getType(uri)?.takeIf { it.startsWith("image/") } ?: "image/jpeg"
                            val encoded = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                            "<div class='photo'><b>${htmlEscape(label)}</b><br><img src='data:$mime;base64,$encoded'></div>"
                        }.getOrDefault("")
                    }
                    body.append(imageTag(fix.beforePhotoUri, "عکس قبل از اصلاح"))
                    body.append(imageTag(fix.afterPhotoUri, "عکس بعد از اصلاح"))
                }
            }
        }
        body.append("</section>")
    }
    return """<!doctype html><html lang="fa" dir="rtl"><head><meta charset="utf-8"><style>
        body{font-family:sans-serif;direction:rtl;text-align:right;font-size:12pt;line-height:1.8;color:#222;margin:24px}
        h1{text-align:center;border-bottom:2px solid #444;padding-bottom:12px}h2{background:#eee;padding:7px}h3{border-bottom:1px solid #aaa;padding-bottom:5px}h4{margin-bottom:0}section{margin-bottom:18px}p{margin:4px 0}.photo{display:inline-block;width:46%;vertical-align:top;margin:8px 1%;page-break-inside:avoid}.photo img{width:100%;max-height:360px;object-fit:contain;border:1px solid #bbb}
        </style></head><body>$body</body></html>"""
}

private fun parsePersianSpokenNumber(raw: String): String? {
    val normalized = raw.trim()
        .replace('۰', '0').replace('۱', '1').replace('۲', '2').replace('۳', '3').replace('۴', '4')
        .replace('۵', '5').replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9')
        .replace('٠', '0').replace('١', '1').replace('٢', '2').replace('٣', '3').replace('٤', '4')
        .replace('٥', '5').replace('٦', '6').replace('٧', '7').replace('٨', '8').replace('٩', '9')
        .replace("نیم", "نیم").replace("و", " و ")
        .replace(Regex("\\s+"), " ").trim()
    normalized.toDoubleOrNull()?.let { return normalized.replace('/', '.') }
    val words = normalized.split(" ").filter { it.isNotBlank() && it != "و" }
    if (words.isEmpty()) return null
    val units = mapOf("صفر" to 0, "یک" to 1, "يک" to 1, "یه" to 1, "دو" to 2, "سه" to 3, "چهار" to 4, "پنج" to 5, "شش" to 6, "شیش" to 6, "هفت" to 7, "هشت" to 8, "نه" to 9)
    val teens = mapOf("ده" to 10, "یازده" to 11, "دوازده" to 12, "سیزده" to 13, "چهارده" to 14, "پانزده" to 15, "شانزده" to 16, "هفده" to 17, "هجده" to 18, "هیجده" to 18, "نوزده" to 19)
    val tens = mapOf("بیست" to 20, "سی" to 30, "چهل" to 40, "پنجاه" to 50, "شصت" to 60, "هفتاد" to 70, "هشتاد" to 80, "نود" to 90)
    val hundreds = mapOf("صد" to 100, "یکصد" to 100, "يکصد" to 100, "دویست" to 200, "سیصد" to 300, "چهارصد" to 400, "پانصد" to 500, "ششصد" to 600, "هفتصد" to 700, "هشتصد" to 800, "نهصد" to 900)
    var total = 0
    for (word in words) {
        val value = units[word] ?: teens[word] ?: tens[word] ?: hundreds[word] ?: return null
        total += value
    }
    return total.takeIf { it in 0..999 }?.toString()
}

private fun normalizeMeasurementSpeechDigits(raw: String): String = raw
    .replace('۰', '0').replace('۱', '1').replace('۲', '2').replace('۳', '3').replace('۴', '4')
    .replace('۵', '5').replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9')
    .replace('٠', '0').replace('١', '1').replace('٢', '2').replace('٣', '3').replace('٤', '4')
    .replace('٥', '5').replace('٦', '6').replace('٧', '7').replace('٨', '8').replace('٩', '9')

@Composable
private fun MeasurementScreen(
    customers: List<Customer>,
    measurements: List<CustomerMeasurement>,
    templates: List<MeasurementTemplate>,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onAddMeasurement: (CustomerMeasurement) -> Unit,
    onUpdateMeasurement: (CustomerMeasurement) -> Unit,
    onReorderTemplates: (List<MeasurementTemplate>) -> Unit,
    onDeleteMeasurement: (Long) -> Unit
) {
    var editingMeasurement by remember { mutableStateOf<CustomerMeasurement?>(null) }
    var editGarmentType by remember { mutableStateOf("") }
    var editMeasurementName by remember { mutableStateOf("") }
    var editMeasurementValue by remember { mutableStateOf("") }
    var editMeasurementUnit by remember { mutableStateOf("سانتی‌متر") }
    var editMeasurementNote by remember { mutableStateOf("") }
    var deleteMeasurementTarget by remember { mutableStateOf<CustomerMeasurement?>(null) }
    var selectedCustomerId by remember(measurements, customers) { mutableStateOf(measurements.maxByOrNull { it.createdAt }?.customerId?.takeIf { id -> customers.any { it.id == id } }) }
    var bodyDescription by remember(selectedCustomerId, measurements) {
        mutableStateOf(measurements.firstOrNull {
            it.customerId == selectedCustomerId && it.garmentType == "توضیحات" && it.measurementName == "توضیحات"
        }?.measurementValue.orEmpty())
    }
    var customerSearchText by remember { mutableStateOf("") }
    val context = LocalContext.current
    val garmentTypePreferences = remember(context) {
        context.getSharedPreferences("measurement_screen_preferences", Context.MODE_PRIVATE)
    }
    var savedGarmentTypes by remember {
        mutableStateOf(garmentTypePreferences.getStringSet("saved_garment_types", emptySet()).orEmpty().toList().sorted())
    }
    LaunchedEffect(measurements) {
        val existingTypes = measurements.map { it.garmentType.trim() }
            .filter { it.isNotBlank() && it != "توضیحات" && it != "آنالیز اندام" }
        val mergedTypes = (savedGarmentTypes + existingTypes).distinct().sorted()
        if (mergedTypes != savedGarmentTypes) {
            savedGarmentTypes = mergedTypes
            garmentTypePreferences.edit().putStringSet("saved_garment_types", mergedTypes.toSet()).apply()
        }
    }
    var garmentTypeMenuExpanded by remember { mutableStateOf(false) }
    var garmentType by remember { mutableStateOf("") }
    fun saveGarmentTypeOption(value: String) {
        val clean = value.trim()
        if (clean.isBlank()) return
        val updated = (savedGarmentTypes + clean).distinct().sorted()
        savedGarmentTypes = updated
        garmentTypePreferences.edit().putStringSet("saved_garment_types", updated.toSet()).apply()
    }
    var newName by remember { mutableStateOf("") }
    val newNameFocusRequester = remember { FocusRequester() }
    var newValue by remember { mutableStateOf("") }
    var newUnit by remember { mutableStateOf("سانتی‌متر") }
    var templateValues by remember(selectedCustomerId, garmentType) { mutableStateOf(emptyMap<Long, String>()) }
    val matchingTemplates = templates.filter { it.garmentType.equals(garmentType.trim(), ignoreCase = true) }
    var orderedTemplateIds by remember(matchingTemplates) {
        mutableStateOf(matchingTemplates.sortedWith(compareBy<MeasurementTemplate> { it.sortOrder }.thenBy { it.id }).map { it.id })
    }
    val orderedTemplates = orderedTemplateIds.mapNotNull { id -> matchingTemplates.firstOrNull { it.id == id } } +
        matchingTemplates.filter { template -> template.id !in orderedTemplateIds }
    var draggingTemplateId by remember { mutableStateOf<Long?>(null) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var voiceTranscript by remember { mutableStateOf("") }
    var voiceMessage by remember { mutableStateOf("") }
    var voiceTargetTemplateId by remember { mutableStateOf<Long?>(null) }
    var pendingMeasurementFocusId by remember { mutableStateOf<Long?>(null) }
    val measurementFocusRequesters = remember(matchingTemplates) {
        matchingTemplates.associate { it.id to FocusRequester() }
    }
    LaunchedEffect(pendingMeasurementFocusId, matchingTemplates) {
        val targetId = pendingMeasurementFocusId ?: return@LaunchedEffect
        measurementFocusRequesters[targetId]?.requestFocus()
        pendingMeasurementFocusId = null
    }
    val voiceInputLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (result.resultCode == android.app.Activity.RESULT_OK && spoken.isNotBlank()) {
            voiceTranscript = spoken
            val normalized = normalizeMeasurementSpeechDigits(spoken)
                .replace('،', ' ').replace(',', ' ').replace('؛', ' ')
            val targetId = voiceTargetTemplateId
            voiceTargetTemplateId = null
            if (targetId != null) {
                val value = parsePersianSpokenNumber(normalized.trim())
                    ?: Regex("[\\d]+(?:[./][\\d]+)?").find(normalized)?.value
                if (value != null) {
                    templateValues = templateValues + (targetId to value)
                    val currentIndex = matchingTemplates.indexOfFirst { it.id == targetId }
                    val nextTemplate = matchingTemplates.getOrNull(currentIndex + 1)
                    if (nextTemplate != null) pendingMeasurementFocusId = nextTemplate.id
                    voiceMessage = if (nextTemplate != null)
                        "مقدار ثبت شد؛ آماده ورود اندازه بعدی: ${nextTemplate.measurementName}"
                    else "مقدار ثبت شد؛ آخرین فیلد این گروه است."
                } else {
                    voiceMessage = "عدد تشخیص داده نشد؛ دوباره بگویید."
                    pendingMeasurementFocusId = targetId
                }
            } else {
                val parsed = mutableMapOf<Long, String>()
                matchingTemplates.forEach { template ->
                    val label = Regex.escape(template.measurementName.trim()).replace("\\ ", "\\s+")
                    val match = Regex("(?i)$label\\s*(?:به|:|=)?\\s*([\\p{L}\\d\\s]+?)(?=\\s+(?:دور|قد|عرض|طول|کارور|به)\\s+|$)").find(normalized)
                    val value = match?.groupValues?.get(1)?.trim()?.let { candidate -> parsePersianSpokenNumber(candidate) }
                    if (value != null) parsed[template.id] = value
                }
                if (parsed.isNotEmpty()) {
                    templateValues = templateValues + parsed
                    voiceMessage = "${parsed.size} اندازه شناسایی شد؛ قبل از ذخیره بررسی کنید."
                } else {
                    val match = Regex("^(.+?)\\s+([\\p{L}\\d]+(?:\\s+و\\s*[\\p{L}]+){0,4})$").find(normalized)
                    val value = match?.groupValues?.get(2)?.let { parsePersianSpokenNumber(it) }
                    if (match != null && value != null) {
                        newName = match.groupValues[1].trim()
                        newValue = value
                        voiceMessage = "یک اندازه شناسایی شد؛ عنوان و مقدار را بررسی کنید."
                    } else {
                        voiceMessage = "عدد و نام اندازه تشخیص داده نشد؛ دوباره واضح‌تر بگویید."
                    }
                }
            }
        } else {
            voiceTargetTemplateId = null
            voiceMessage = "ورود صوتی انجام نشد؛ می‌توانید اندازه‌ها را دستی وارد کنید."
        }
    }
    val launchMeasurementVoice: (Long?) -> Unit = { targetId ->
        voiceTargetTemplateId = targetId
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, if (targetId == null) "نام اندازه و عدد آن را بگویید؛ مثلاً دور کمر ۸۲" else "فقط عدد این اندازه را بگویید")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { voiceInputLauncher.launch(intent) }
            .onFailure {
                voiceTargetTemplateId = null
                voiceMessage = "سرویس تشخیص گفتار روی گوشی در دسترس نیست؛ ورود دستی را استفاده کنید."
            }
    }
    val selectedCustomer = customers.firstOrNull { it.id == selectedCustomerId }
    val customerMeasurements = measurements.filter { it.customerId == selectedCustomerId }
    val descriptionRecord = customerMeasurements.firstOrNull {
        it.garmentType == "توضیحات" && it.measurementName == "توضیحات"
    }
    val regularMeasurements = customerMeasurements.filter {
        it.garmentType != "آنالیز اندام" && it.garmentType != "توضیحات" && it.measurementValue.isNotBlank()
    }
    Column(modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState(), enabled = true), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("اندازه‌گیری مشتری", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onBack) { Text("بازگشت") }
        }
        if (customers.isEmpty()) {
            Text("ابتدا یک مشتری ثبت کن تا اندازه‌های او را وارد کنی.")
        } else {
            OutlinedTextField(
                value = customerSearchText,
                onValueChange = { customerSearchText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("جست‌وجوی مشتری با نام یا شماره تلفن") },
                placeholder = { Text(selectedCustomer?.let { "انتخاب‌شده: ${it.fullName}" } ?: "نام یا شماره مشتری را بنویسید") },
                singleLine = true,
                trailingIcon = {
                    if (customerSearchText.isNotBlank()) TextButton(onClick = { customerSearchText = "" }) { Text("پاک") }
                }
            )
            if (customerSearchText.isNotBlank()) {
                val query = customerSearchText.trim()
                val normalizedQuery = query.filter(Char::isDigit)
                val matchingCustomers = customers.filter { customer ->
                    customer.fullName.contains(query, ignoreCase = true) ||
                        (normalizedQuery.isNotBlank() && customer.phone.filter(Char::isDigit).contains(normalizedQuery))
                }.take(30)
                Card(Modifier.fillMaxWidth()) {
                    if (matchingCustomers.isEmpty()) {
                        Text("مشتری‌ای با این نام یا شماره پیدا نشد.", Modifier.padding(12.dp))
                    } else {
                        Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                            matchingCustomers.forEach { customer ->
                                TextButton(onClick = { selectedCustomerId = customer.id; customerSearchText = "" }, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(customer.fullName, style = MaterialTheme.typography.titleMedium)
                                        if (customer.phone.isNotBlank()) Text(customer.phone, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                if (customer != matchingCustomers.last()) HorizontalDivider()
                            }
                        }
                    }
                }
            }
            OutlinedTextField(
                value = bodyDescription,
                onValueChange = { bodyDescription = it },
                label = { Text("توضیحات") },
                placeholder = { Text("هر نکته‌ای درباره اندام یا فرم بدن مشتری را اینجا بنویسید") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                maxLines = 8
            )
            Box(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = garmentType,
                    onValueChange = { value -> garmentType = value },
                    label = { Text("نوع لباس؛ مثلاً شلوار، مانتو، شومیز") },
                    modifier = Modifier.fillMaxWidth().onFocusChanged { focus ->
                        if (!focus.isFocused) saveGarmentTypeOption(garmentType)
                    },
                    singleLine = true,
                    keyboardActions = KeyboardActions(onDone = { saveGarmentTypeOption(garmentType) }),
                    trailingIcon = {
                        TextButton(onClick = { garmentTypeMenuExpanded = true }) { Text("انتخاب") }
                    }
                )
                DropdownMenu(
                    expanded = garmentTypeMenuExpanded,
                    onDismissRequest = { garmentTypeMenuExpanded = false },
                    modifier = Modifier.heightIn(max = 320.dp)
                ) {
                    if (garmentType.isNotBlank() && savedGarmentTypes.none { it.equals(garmentType.trim(), ignoreCase = true) }) {
                        DropdownMenuItem(
                            text = { Text("ذخیره «${garmentType.trim()}»") },
                            onClick = {
                                saveGarmentTypeOption(garmentType)
                                garmentTypeMenuExpanded = false
                            }
                        )
                    }
                    if (savedGarmentTypes.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("هنوز نوع لباسی ذخیره نشده است") },
                            onClick = { garmentTypeMenuExpanded = false }
                        )
                    } else {
                        savedGarmentTypes.forEach { savedType ->
                            DropdownMenuItem(
                                text = { Text(savedType) },
                                onClick = {
                                    garmentType = savedType
                                    garmentTypeMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { launchMeasurementVoice(null) }, enabled = selectedCustomerId != null) {
                    Text("🎙 ورود صوتی اندازه‌ها")
                }
            }
            if (voiceTranscript.isNotBlank()) {
                Text("متن شنیده‌شده: $voiceTranscript", style = MaterialTheme.typography.bodySmall)
            }
            if (voiceMessage.isNotBlank()) {
                Text(voiceMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (matchingTemplates.isNotEmpty()) {
                Text("فیلدهای آماده این نوع لباس", style = MaterialTheme.typography.titleMedium)
                Text("برای تغییر ترتیب، هر فیلد را چند لحظه نگه دار و به بالا یا پایین بکش.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                orderedTemplates.forEach { template ->
                    val previous = customerMeasurements.firstOrNull {
                        it.garmentType.equals(template.garmentType, true) && it.measurementName.equals(template.measurementName, true)
                    }
                    val value = templateValues[template.id] ?: previous?.measurementValue.orEmpty()
                    Card(
                        Modifier.fillMaxWidth().pointerInput(template.id, orderedTemplateIds) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { draggingTemplateId = template.id; dragDistance = 0f },
                                onDragEnd = {
                                    draggingTemplateId = null
                                    val reordered = orderedTemplateIds.mapNotNull { id -> matchingTemplates.firstOrNull { it.id == id } }
                                    onReorderTemplates(reordered)
                                },
                                onDragCancel = { draggingTemplateId = null; dragDistance = 0f },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragDistance += dragAmount.y
                                    val threshold = 72.dp.toPx()
                                    while (kotlin.math.abs(dragDistance) >= threshold) {
                                        val from = orderedTemplateIds.indexOf(template.id)
                                        val to = (from + if (dragDistance > 0f) 1 else -1).coerceIn(0, orderedTemplateIds.lastIndex)
                                        if (from != to) {
                                            val moved = orderedTemplateIds.toMutableList()
                                            val id = moved.removeAt(from)
                                            moved.add(to, id)
                                            orderedTemplateIds = moved
                                        }
                                        dragDistance += if (dragDistance > 0f) -threshold else threshold
                                    }
                                }
                            )
                        }
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(if (draggingTemplateId == template.id) "در حال جابه‌جایی" else "جابجایی ترتیب فیلد", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        enabled = orderedTemplateIds.indexOf(template.id) > 0,
                                        onClick = {
                                            val from = orderedTemplateIds.indexOf(template.id)
                                            if (from > 0) {
                                                val moved = orderedTemplateIds.toMutableList()
                                                val id = moved.removeAt(from)
                                                moved.add(from - 1, id)
                                                orderedTemplateIds = moved
                                                onReorderTemplates(moved.mapNotNull { movedId -> matchingTemplates.firstOrNull { it.id == movedId } })
                                            }
                                        }
                                    ) { Text("↑", style = MaterialTheme.typography.titleMedium) }
                                    IconButton(
                                        enabled = orderedTemplateIds.indexOf(template.id) in 0 until (orderedTemplateIds.lastIndex),
                                        onClick = {
                                            val from = orderedTemplateIds.indexOf(template.id)
                                            if (from >= 0 && from < orderedTemplateIds.lastIndex) {
                                                val moved = orderedTemplateIds.toMutableList()
                                                val id = moved.removeAt(from)
                                                moved.add(from + 1, id)
                                                orderedTemplateIds = moved
                                                onReorderTemplates(moved.mapNotNull { movedId -> matchingTemplates.firstOrNull { it.id == movedId } })
                                            }
                                        }
                                    ) { Text("↓", style = MaterialTheme.typography.titleMedium) }
                                }
                            }
                            OutlinedTextField(
                                value = value,
                                onValueChange = { templateValues = templateValues + (template.id to it) },
                                label = { Text(template.measurementName) },
                                suffix = { Text(template.unit) },
                                trailingIcon = {
                                    IconButton(onClick = { launchMeasurementVoice(template.id) }, enabled = selectedCustomerId != null) {
                                        Text("🎙")
                                    }
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                modifier = Modifier.fillMaxWidth().focusRequester(measurementFocusRequesters.getValue(template.id)),
                                singleLine = true
                            )
                        }
                    }
                }
            }
            Text("افزودن فیلد اندازه جدید", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(newName, { newName = it }, label = { Text("نام اندازه؛ مثلاً دور مچ") }, modifier = Modifier.fillMaxWidth().focusRequester(newNameFocusRequester), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newValue, { newValue = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), label = { Text("مقدار") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(newUnit, { newUnit = it }, label = { Text("واحد") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            Button(onClick = {
                val customerId = selectedCustomerId ?: return@Button
                matchingTemplates.forEach { template ->
                    val previous = customerMeasurements.firstOrNull { it.garmentType.equals(template.garmentType, true) && it.measurementName.equals(template.measurementName, true) }
                    val value = templateValues[template.id] ?: previous?.measurementValue.orEmpty()
                    if (previous != null || value.isNotBlank()) {
                        val item = CustomerMeasurement(
                            id = previous?.id ?: 0, customerId = customerId, garmentType = template.garmentType,
                            measurementName = template.measurementName, measurementValue = value.trim(), unit = template.unit,
                            note = previous?.note.orEmpty(), notebookName = previous?.notebookName.orEmpty(),
                            notebookPage = previous?.notebookPage.orEmpty(), createdAt = previous?.createdAt ?: System.currentTimeMillis()
                        )
                        if (previous == null) onAddMeasurement(item) else onUpdateMeasurement(item)
                    }
                }
                if (newName.isNotBlank()) {
                    onAddMeasurement(CustomerMeasurement(
                        customerId = customerId, garmentType = garmentType.trim(), measurementName = newName.trim(),
                        measurementValue = newValue.trim(), unit = newUnit.ifBlank { "سانتی‌متر" }
                    ))
                }
                val savedDescription = descriptionRecord
                if (bodyDescription.isBlank()) {
                    if (savedDescription != null) onDeleteMeasurement(savedDescription.id)
                } else {
                    val description = CustomerMeasurement(
                        id = savedDescription?.id ?: 0,
                        customerId = customerId,
                        garmentType = "توضیحات",
                        measurementName = "توضیحات",
                        measurementValue = bodyDescription.trim(),
                        unit = "",
                        createdAt = savedDescription?.createdAt ?: System.currentTimeMillis()
                    )
                    if (savedDescription == null) onAddMeasurement(description) else onUpdateMeasurement(description)
                }
                templateValues = emptyMap(); newName = ""; newValue = ""; newNameFocusRequester.requestFocus()
            }, enabled = selectedCustomerId != null && (
                (garmentType.isNotBlank() && (matchingTemplates.isNotEmpty() || newName.isNotBlank())) ||
                    bodyDescription.isNotBlank() || descriptionRecord != null
                ), modifier = Modifier.fillMaxWidth()) {
                Text("ذخیره اندازه‌ها و توضیحات")
            }
            HorizontalDivider()
            Text("سوابق اندازه‌گیری ${selectedCustomer?.fullName ?: "مشتری"}", style = MaterialTheme.typography.titleMedium)
            if (regularMeasurements.isEmpty() && bodyDescription.isBlank()) Text("هنوز اندازه یا توضیحی برای این مشتری ثبت نشده است.")
            if (bodyDescription.isNotBlank()) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text("توضیحات ثبت‌شده", fontWeight = FontWeight.SemiBold)
                        Text(bodyDescription)
                    }
                }
            }
            regularMeasurements.sortedByDescending { it.createdAt }.forEach { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("${item.garmentType.ifBlank { "عمومی" }} — ${item.measurementName}: ${item.measurementValue} ${item.unit}")
                        if (item.note.isNotBlank()) Text("توضیحات: ${item.note}")
                        Text("تاریخ ثبت: ${JalaliDate.dateOf(item.createdAt)}", style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = {
                                editingMeasurement = item
                                editGarmentType = item.garmentType
                                editMeasurementName = item.measurementName
                                editMeasurementValue = item.measurementValue
                                editMeasurementUnit = item.unit
                                editMeasurementNote = item.note
                            }) { Text("ویرایش") }
                            TextButton(onClick = { deleteMeasurementTarget = item }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
            editingMeasurement?.let { target ->
                AlertDialog(
                    onDismissRequest = { editingMeasurement = null },
                    title = { Text("ویرایش اندازه‌گیری") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(editGarmentType, { editGarmentType = it }, label = { Text("نوع لباس") }, singleLine = true)
                            OutlinedTextField(editMeasurementName, { editMeasurementName = it }, label = { Text("عنوان اندازه") }, singleLine = true)
                            OutlinedTextField(editMeasurementValue, { editMeasurementValue = it }, label = { Text("مقدار") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true)
                            OutlinedTextField(editMeasurementUnit, { editMeasurementUnit = it }, label = { Text("واحد") }, singleLine = true)
                            OutlinedTextField(editMeasurementNote, { editMeasurementNote = it }, label = { Text("توضیحات") }, minLines = 2)
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = editMeasurementName.isNotBlank() && editMeasurementValue.isNotBlank(), onClick = {
                            onUpdateMeasurement(target.copy(
                                garmentType = editGarmentType.trim(),
                                measurementName = editMeasurementName.trim(),
                                measurementValue = editMeasurementValue.trim(),
                                unit = editMeasurementUnit.trim(),
                                note = editMeasurementNote.trim()
                            ))
                            editingMeasurement = null
                        }) { Text("ذخیره تغییرات") }
                    },
                    dismissButton = { TextButton(onClick = { editingMeasurement = null }) { Text("انصراف") } }
                )
            }
            deleteMeasurementTarget?.let { target ->
                AlertDialog(
                    onDismissRequest = { deleteMeasurementTarget = null },
                    title = { Text("حذف اندازه‌گیری") },
                    text = { Text("اندازه «${target.measurementName}» حذف شود؟") },
                    confirmButton = {
                        TextButton(onClick = { onDeleteMeasurement(target.id); deleteMeasurementTarget = null }) {
                            Text("حذف", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = { TextButton(onClick = { deleteMeasurementTarget = null }) { Text("انصراف") } }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun OrderScreen(
    customers: List<Customer>,
    orders: List<SewingOrder>,
    garments: List<Garment>,
    payments: List<Payment>,
    orderChangeHistory: List<OrderChangeHistory>,
    paymentHistory: List<PaymentHistory>,
    orderMeasurementSnapshots: List<OrderMeasurementSnapshot>,
    customerMeasurements: List<CustomerMeasurement>,
    patternCovers: List<PatternCover>,
    sewingPatterns: List<SewingPattern>,
    staffPayments: List<StaffPayment>,
    staffCommissions: List<StaffCommission>,
    staffMembers: List<StaffMember>,
    activeRates: List<SewingRate>,
    activeRateSheet: RateSheet?,
    modifier: Modifier = Modifier,
    onSave: (Long, List<GarmentDraft>, String, String, Long, String, String, String, String, String, Boolean) -> Unit,
    onSaveOld: (Long, String, String, Long, String, Long) -> Unit,
    onUpdate: (SewingOrder, List<GarmentDraft>, Long, String, String) -> Unit,
    onDelete: (Long) -> Unit,
    onAddCustomerPayment: (Long, Long, String, String, String) -> Unit
) {
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var copySavedMeasurements by remember { mutableStateOf(false) }
    var oldOrderMode by remember { mutableStateOf(false) }
    var oldOrderYear by remember { mutableStateOf(JalaliDate.today().substringBefore("/")) }
    var oldOrderMonth by remember { mutableIntStateOf(JalaliDate.today().split("/")[1].toInt()) }
    var oldOrderMonthExpanded by remember { mutableStateOf(false) }
    var oldModel by remember { mutableStateOf("") }
    var oldFabric by remember { mutableStateOf("") }
    var oldReceivedWage by remember { mutableStateOf("") }
    var oldMeasurementPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var pendingOldMeasurementPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var customerSearch by remember { mutableStateOf("") }
    var garmentDrafts by remember { mutableStateOf(listOf(GarmentDraft())) }
    var description by remember { mutableStateOf("") }
    var due by remember { mutableStateOf("") }
    var advanceAmount by remember { mutableStateOf("") }
    var advancePaymentMethod by remember { mutableStateOf("نقدی") }
    var advanceMethodExpanded by remember { mutableStateOf(false) }
    var initialStage by remember { mutableStateOf(GarmentWorkflowStages.MEASUREMENT_AND_FABRIC) }
    var orderDate by remember { mutableStateOf(JalaliDate.today()) }
    var advanceDate by remember { mutableStateOf(JalaliDate.today()) }
    var deliveredDate by remember { mutableStateOf(JalaliDate.today()) }
    var stageMenuExpanded by remember { mutableStateOf(false) }
    var garmentStageMenuIndex by remember { mutableIntStateOf(-1) }
    var workerMenuIndex by remember { mutableIntStateOf(-1) }
    var deleteTarget by remember { mutableStateOf<SewingOrder?>(null) }
    var editTarget by remember { mutableStateOf<SewingOrder?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editDescription by remember { mutableStateOf("") }
    var editDue by remember { mutableStateOf("") }
    var editGarmentDrafts by remember { mutableStateOf(emptyList<GarmentDraft>()) }
    var editAdvanceAmount by remember { mutableStateOf("") }
    var editCustomerId by remember { mutableStateOf<Long?>(null) }
    var editOrderDate by remember { mutableStateOf(JalaliDate.today()) }
    var editAdvanceDate by remember { mutableStateOf(JalaliDate.today()) }
    var editAdvanceMethod by remember { mutableStateOf("نقدی") }
    var editStageMenuIndex by remember { mutableIntStateOf(-1) }
    var editWorkerMenuIndex by remember { mutableIntStateOf(-1) }
    var patternPickerEditing by remember { mutableStateOf(false) }
    var historyTarget by remember { mutableStateOf<SewingOrder?>(null) }
    var receivePaymentTarget by remember { mutableStateOf<SewingOrder?>(null) }
    var receiveAmount by remember { mutableStateOf("") }
    var receiveDate by remember { mutableStateOf(JalaliDate.today()) }
    var receiveNote by remember { mutableStateOf("دریافت وجه / بیعانه") }
    var receiveMethod by remember { mutableStateOf("نقدی") }
    var receiveMethodExpanded by remember { mutableStateOf(false) }
    var orderHistorySearch by remember { mutableStateOf("") }
    var orderHistoryLastMonthOnly by remember { mutableStateOf(false) }
    var patternPickerIndex by remember { mutableIntStateOf(-1) }
    var patternPickerSearch by remember { mutableStateOf("") }
    var ratePickerIndex by remember { mutableIntStateOf(-1) }
    var ratePickerEditing by remember { mutableStateOf(false) }
    var ratePickerSearch by remember { mutableStateOf("") }
    val context = LocalContext.current
    var photoTargetIndex by remember { mutableIntStateOf(-1) }
    var editPhotoTargetIndex by remember { mutableIntStateOf(-1) }
    var pendingEditGarmentCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingGarmentCameraUri by remember { mutableStateOf<Uri?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val targetIndex = photoTargetIndex
            if (targetIndex in garmentDrafts.indices) garmentDrafts = garmentDrafts.toMutableList().also { it[targetIndex] = it[targetIndex].copy(photoUri = uri.toString()) }
        }
    }
    val garmentCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = pendingGarmentCameraUri
        if (saved && uri != null) {
            val targetIndex = photoTargetIndex
            if (targetIndex in garmentDrafts.indices) garmentDrafts = garmentDrafts.toMutableList().also { it[targetIndex] = it[targetIndex].copy(photoUri = uri.toString()) }
        }
    }
    val oldMeasurementPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            oldMeasurementPhotoUri = uri
        }
    }
    val oldMeasurementCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        if (saved) oldMeasurementPhotoUri = pendingOldMeasurementPhotoUri
    }
    val customerName = customers.firstOrNull { it.id == selectedId }?.fullName ?: "انتخاب مشتری"
    val editPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val index = editPhotoTargetIndex
            if (index in editGarmentDrafts.indices) editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(photoUri = uri.toString()) }
        }
    }
    val editGarmentCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = pendingEditGarmentCameraUri
        if (saved && uri != null) {
            val index = editPhotoTargetIndex
            if (index in editGarmentDrafts.indices) editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(photoUri = uri.toString()) }
        }
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("ثبت سفارش", style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { oldOrderMode = true }, modifier = Modifier.weight(1f), enabled = !oldOrderMode) { Text("ثبت سفارش قدیمی") }
            OutlinedButton(onClick = { oldOrderMode = false }, modifier = Modifier.weight(1f), enabled = oldOrderMode) { Text("ثبت سفارش جدید") }
        }
        if (oldOrderMode) {
            Text("ثبت سریع سفارش‌های قبلی دفتر", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(value = oldOrderYear, onValueChange = { oldOrderYear = it.filter(Char::isDigit).take(4) }, modifier = Modifier.fillMaxWidth(), label = { Text("سال ثبت سفارش (شمسی)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            val legacyMonthNames = listOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
            ExposedDropdownMenuBox(expanded = oldOrderMonthExpanded, onExpandedChange = { oldOrderMonthExpanded = it }) {
                OutlinedTextField(value = legacyMonthNames[oldOrderMonth - 1], onValueChange = {}, readOnly = true, modifier = Modifier.fillMaxWidth().menuAnchor(), label = { Text("ماه ثبت سفارش") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = oldOrderMonthExpanded) })
                ExposedDropdownMenu(expanded = oldOrderMonthExpanded, onDismissRequest = { oldOrderMonthExpanded = false }) {
                    legacyMonthNames.forEachIndexed { index, monthName -> DropdownMenuItem(text = { Text(monthName) }, onClick = { oldOrderMonth = index + 1; oldOrderMonthExpanded = false }) }
                }
            }
            OutlinedTextField(value = customerSearch, onValueChange = { customerSearch = it }, modifier = Modifier.fillMaxWidth(), label = { Text("جست‌وجوی مشتری با نام یا شماره تلفن") }, placeholder = { Text(if (selectedId != null) "مشتری انتخاب‌شده: $customerName" else "نام یا شماره مشتری را بنویسید") }, singleLine = true)
            if (customerSearch.isNotBlank()) {
                val query = customerSearch.trim()
                val digits = query.filter(Char::isDigit)
                val matches = customers.filter { it.fullName.contains(query, ignoreCase = true) || (digits.isNotBlank() && it.phone.filter(Char::isDigit).contains(digits)) }.take(30)
                Card(Modifier.fillMaxWidth()) {
                    if (matches.isEmpty()) Text("مشتری‌ای با این نام یا شماره پیدا نشد.", Modifier.padding(12.dp))
                    else Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        matches.forEach { customer -> TextButton(onClick = { selectedId = customer.id; copySavedMeasurements = false; customerSearch = "" }, modifier = Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth()) { Text(customer.fullName); if (customer.phone.isNotBlank()) Text(customer.phone, style = MaterialTheme.typography.bodySmall) } } }
                    }
                }
            }
            if (selectedId != null) Text("مشتری: $customerName", color = MaterialTheme.colorScheme.primary)
            OutlinedTextField(value = oldModel, onValueChange = { oldModel = it }, modifier = Modifier.fillMaxWidth(), label = { Text("مدل لباس؛ مثلاً مانتو، شلوار، کت") }, singleLine = true)
            OutlinedTextField(value = oldFabric, onValueChange = { oldFabric = it }, modifier = Modifier.fillMaxWidth(), label = { Text("جنس پارچه") }, singleLine = true)
            OutlinedTextField(value = oldReceivedWage, onValueChange = { oldReceivedWage = it }, modifier = Modifier.fillMaxWidth(), label = { Text("اجرت دریافتی از مشتری (تومان)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            Text("عکس صفحه اندازه‌گیری دفتر", style = MaterialTheme.typography.labelLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { oldMeasurementPhotoPicker.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) { Text("انتخاب از گالری") }
                OutlinedButton(onClick = { runCatching { createPhotoCaptureUri(context, "old_order_measure_") }.onSuccess { pendingOldMeasurementPhotoUri = it; oldMeasurementCamera.launch(it) } }, modifier = Modifier.weight(1f)) { Text("دوربین") }
            }
            oldMeasurementPhotoUri?.let { uri -> AndroidView(factory = { view -> ImageView(view).apply { setImageURI(uri); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER } }, modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp)); TextButton(onClick = { oldMeasurementPhotoUri = null }) { Text("حذف عکس") } } ?: Text("عکس صفحه اندازه‌گیری را انتخاب یا با دوربین ثبت کن.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                val wage = MoneyInput.parseNonNegative(oldReceivedWage) ?: 0L
                val selectedLegacyDate = JalaliDate.toEpochMillis("$oldOrderYear/${oldOrderMonth.toString().padStart(2, '0')}/01")
                val photo = oldMeasurementPhotoUri?.toString().orEmpty()
                if (selectedId != null && oldModel.isNotBlank() && oldFabric.isNotBlank() && wage > 0L && photo.isNotBlank() && selectedLegacyDate != null) {
                    onSaveOld(selectedId!!, oldModel.trim(), oldFabric.trim(), wage, photo, selectedLegacyDate)
                    selectedId = null; customerSearch = ""; oldModel = ""; oldFabric = ""; oldReceivedWage = ""; oldMeasurementPhotoUri = null
                }
            }, modifier = Modifier.fillMaxWidth(), enabled = selectedId != null && oldModel.isNotBlank() && oldFabric.isNotBlank() && oldOrderYear.length == 4 && JalaliDate.toEpochMillis("$oldOrderYear/${oldOrderMonth.toString().padStart(2, '0')}/01") != null && (MoneyInput.parseNonNegative(oldReceivedWage) ?: 0L) > 0L && oldMeasurementPhotoUri != null) { Text("ذخیره سفارش قدیمی") }
        } else {
        Text("ثبت سفارش جدید", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = customerSearch,
            onValueChange = { customerSearch = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("جست‌وجوی مشتری با نام یا شماره تلفن") },
            placeholder = { Text(if (selectedId != null) "مشتری انتخاب‌شده: $customerName" else "نام یا شماره مشتری را بنویسید") },
            singleLine = true,
            trailingIcon = {
                if (customerSearch.isNotBlank()) {
                    TextButton(onClick = { customerSearch = "" }) { Text("پاک") }
                }
            }
        )
        if (customerSearch.isNotBlank()) {
            val query = customerSearch.trim()
            val digits = query.filter(Char::isDigit)
            val matchingCustomers = customers.filter { customer ->
                customer.fullName.contains(query, ignoreCase = true) ||
                    (digits.isNotBlank() && customer.phone.filter(Char::isDigit).contains(digits))
            }.take(30)
            Card(Modifier.fillMaxWidth()) {
                if (matchingCustomers.isEmpty()) {
                    Text("مشتری‌ای با این نام یا شماره پیدا نشد.", Modifier.padding(12.dp))
                } else {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())
                    ) {
                        matchingCustomers.forEach { customer ->
                            TextButton(
                                onClick = {
                                    selectedId = customer.id
                                    copySavedMeasurements = false
                                    customerSearch = ""
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(customer.fullName, style = MaterialTheme.typography.titleMedium)
                                    if (customer.phone.isNotBlank()) {
                                        Text(customer.phone, style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (selectedId == customer.id) {
                                        Text("مشتری انتخاب‌شده", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                            if (customer != matchingCustomers.last()) HorizontalDivider()
                        }
                    }
                }
            }
        }
        if (selectedId != null) {
            Text("مشتری سفارش: $customerName", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            val savedMeasurements = customerMeasurements.filter { it.customerId == selectedId && it.measurementValue.isNotBlank() }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("پرونده اندازه‌های ذخیره‌شده مشتری", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (savedMeasurements.isEmpty()) {
                        Text("هنوز اندازه‌ای برای این مشتری ثبت نشده است. می‌توانی از صفحه «اندازه‌گیری مشتری» اندازه‌ها را یک‌بار ثبت کنی.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("تعداد اندازه‌های ثبت‌شده: ${savedMeasurements.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = copySavedMeasurements, onCheckedChange = { copySavedMeasurements = it })
                            Text("کپی اندازه‌های ذخیره‌شده در این سفارش")
                        }
                        savedMeasurements.groupBy { it.garmentType.ifBlank { "عمومی" } }.forEach { (type, entries) ->
                            Text(type, fontWeight = FontWeight.Medium)
                            Text(entries.joinToString("، ") { "${it.measurementName}: ${it.measurementValue} ${it.unit}" }, style = MaterialTheme.typography.bodySmall)
                        }
                        Text("این اندازه‌ها هنگام ذخیره سفارش، به‌صورت نسخه ثابت در پرونده همان سفارش ثبت می‌شوند؛ تغییر اندازه‌های مشتری در آینده، سفارش قبلی را تغییر نمی‌دهد.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        JalaliDatePickerField(value = orderDate, onValueChange = { orderDate = it }, label = "تاریخ واقعی ثبت سفارش")
        Text("برای سفارش‌های قدیمی، تاریخ نوشته‌شده در دفتر را وارد کن.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("وضعیت فعلی سفارش", style = MaterialTheme.typography.titleMedium)
        Box {
            OutlinedButton(onClick = { stageMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text("وضعیت: $initialStage")
            }
            DropdownMenu(expanded = stageMenuExpanded, onDismissRequest = { stageMenuExpanded = false }) {
                GarmentWorkflowStages.ordered.forEach { stage ->
                    DropdownMenuItem(text = { Text(stage) }, onClick = {
                        initialStage = stage
                        garmentDrafts = garmentDrafts.map { it.copy(stage = stage) }
                        stageMenuExpanded = false
                    })
                }
            }
        }
        Text("این گزینه برای ثبت سفارش‌های قدیمی هم کاربرد دارد؛ وضعیت فعلی هر لباس از همین‌جا تعیین می‌شود.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (garmentDrafts.any { it.name.isNotBlank() && it.stage == GarmentWorkflowStages.DELIVERED }) {
            JalaliDatePickerField(value = deliveredDate, onValueChange = { deliveredDate = it }, label = "تاریخ واقعی تحویل لباس‌های تحویل‌شده")
        }
        Text("لباس‌های این مراجعه", style = MaterialTheme.typography.titleMedium)
        Text("می‌توانی چند مدل لباس را زیر یک سفارش و یک مراجعه ثبت کنی. هر لباس مرحله دوخت مستقل دارد.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        garmentDrafts.forEachIndexed { index, draft ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("لباس ${index + 1}", style = MaterialTheme.typography.titleSmall)
                        if (garmentDrafts.size > 1) TextButton(onClick = {
                            garmentDrafts = garmentDrafts.filterIndexed { i, _ -> i != index }
                        }) { Text("حذف") }
                    }
                    OutlinedTextField(
                        value = draft.name,
                        onValueChange = { value -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(name = value) } },
                        label = { Text("نوع لباس؛ مثلاً مانتو، شلوار، شومیز") }, modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                    Box {
                        OutlinedButton(onClick = { garmentStageMenuIndex = index }, modifier = Modifier.fillMaxWidth()) {
                            Text("مرحله فعلی این لباس: ${draft.stage}")
                        }
                        DropdownMenu(
                            expanded = garmentStageMenuIndex == index,
                            onDismissRequest = { garmentStageMenuIndex = -1 }
                        ) {
                            GarmentWorkflowStages.ordered.forEach { stage ->
                                DropdownMenuItem(
                                    text = { Text(stage) },
                                    onClick = {
                                        garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(stage = stage) }
                                        garmentStageMenuIndex = -1
                                    }
                                )
                            }
                        }
                    }
                    OutlinedButton(onClick = { ratePickerEditing = false; ratePickerSearch = ""; ratePickerIndex = index }, modifier = Modifier.fillMaxWidth()) {
                        Text("برآورد اجرت از نرخ‌نامه فعال")
                    }
                    OutlinedTextField(
                        value = draft.rateBaseWageToman.toLongOrNull()?.let { "%,d".format(it) } ?: draft.rateBaseWageToman,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("قیمت پایه نرخنامه برای این مدل") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Text("نرخ‌نامه: ${activeRateSheet?.title ?: "ثبت نشده"} • اعتبار از ${activeRateSheet?.effectiveFromJalali ?: "—"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    val selectedPattern = sewingPatterns.firstOrNull { it.id == draft.patternId }
                    val selectedCover = patternCovers.firstOrNull { it.id == selectedPattern?.coverId }
                    OutlinedButton(onClick = { patternPickerEditing = false; patternPickerIndex = index }, modifier = Modifier.fillMaxWidth()) {
                        Text(selectedPattern?.let { "الگو: ${it.name}${selectedCover?.let { cover -> " • کاور ${cover.name}" } ?: ""}" } ?: "انتخاب الگو از آرشیو")
                    }
                    if (draft.patternId != null) TextButton(onClick = {
                        garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(patternId = null) }
                    }) { Text("حذف انتخاب الگو") }
                    OutlinedTextField(
                        value = draft.fabric,
                        onValueChange = { value -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(fabric = value) } },
                        label = { Text("نوع پارچه (اختیاری)") }, modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                    OutlinedTextField(
                        value = draft.details,
                        onValueChange = { value -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(details = value) } },
                        label = { Text("مدل و توضیحات این لباس (اختیاری)") }, modifier = Modifier.fillMaxWidth(), minLines = 1
                    )
                    JalaliDatePickerField(value = draft.dueDateJalali, onValueChange = { value -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(dueDateJalali = value) } }, label = "موعد تحویل همین لباس (اختیاری؛ در صورت خالی بودن از موعد کل سفارش استفاده می‌شود)")
                    OutlinedTextField(keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), 
                        value = draft.wageToman,
                        onValueChange = { value -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(wageToman = value) } },
                        label = { Text("اجرت نهایی همین لباس به تومان") }, modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                    OutlinedTextField(
                        value = draft.extraWageToman,
                        onValueChange = { value ->
                            val extra = MoneyInput.parseNonNegative(value) ?: 0L
                            val base = MoneyInput.parseNonNegative(draft.rateBaseWageToman) ?: 0L
                            val total = if (Long.MAX_VALUE - base < extra) Long.MAX_VALUE else base + extra
                            garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(extraWageToman = value, wageToman = if (draft.rateBaseWageToman.isBlank()) value else total.toString()) }
                        },
                        label = { Text("مبلغ اضافه بابت جزئیات دوخت (تومان)") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = draft.extraWageDescription,
                        onValueChange = { value -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(extraWageDescription = value) } },
                        label = { Text("توضیحات مبلغ اضافه؛ مثلاً بابت یقه خاص یا آستین چین‌دار") },
                        modifier = Modifier.fillMaxWidth(), minLines = 2
                    )
                    if (draft.rateBaseWageToman.isNotBlank()) Text("نرخ پایه: ${draft.rateBaseWageToman} تومان + مبلغ اضافه = اجرت نهایی", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = draft.suppliesCostToman, onValueChange = { value -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(suppliesCostToman = value) } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("هزینه خرج‌کار و لوازم این لباس (تومان)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = draft.suppliesCostDescription, onValueChange = { value -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(suppliesCostDescription = value) } }, label = { Text("توضیحات خرج‌کار؛ مثلاً ۵۰۰ هزار تومان بابت لایه پرشین") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    OutlinedTextField(value = safeTomanTotal(listOf(MoneyInput.parseNonNegative(draft.laborCostToman) ?: 0L, MoneyInput.parseNonNegative(draft.otherCostToman) ?: 0L)).takeIf { it > 0L }?.toString() ?: "", onValueChange = { value -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(laborCostToman = "", otherCostToman = value) } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("هزینه نیروی کمکی و سایر هزینه‌های این لباس (تومان)") }, supportingText = { Text("هزینه‌های داخلی این لباس؛ سهم چرخکار درصدی را اینجا وارد نکن.") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    GarmentWorkerAssignmentEditor(
                        assignmentsJson = draft.sewingAssignmentsJson,
                        wageToman = draft.wageToman,
                        staffMembers = staffMembers,
                        onAssignmentsChange = { json -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(sewingAssignmentsJson = json) } }
                    )
                    OutlinedTextField(value = draft.otherCostDescription, onValueChange = { value -> garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(otherCostDescription = value) } }, label = { Text("توضیحات هزینه‌های داخلی؛ بابت چه موردی؟") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { photoTargetIndex = index; photoPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f)) {
                            Text("انتخاب از گالری")
                        }
                        OutlinedButton(onClick = {
                            photoTargetIndex = index
                            runCatching { createPhotoCaptureUri(context, "garment_") }
                                .onSuccess { uri -> pendingGarmentCameraUri = uri; garmentCamera.launch(uri) }
                        }, modifier = Modifier.weight(1f)) {
                            Text("گرفتن عکس")
                        }
                    }
                    if (!draft.photoUri.isNullOrBlank()) Text("عکس لباس انتخاب شده است.", style = MaterialTheme.typography.bodySmall)
                    if (!draft.photoUri.isNullOrBlank()) {
                        AndroidView(factory = { view -> ImageView(view).apply { setImageURI(Uri.parse(draft.photoUri)); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER } }, modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp))
                    }
                    if (draft.wageToman.isNotBlank() && MoneyInput.parseNonNegative(draft.wageToman) == null) {
                        Text("مبلغ این لباس معتبر نیست.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        OutlinedButton(onClick = { garmentDrafts = garmentDrafts + GarmentDraft(stage = initialStage) }, modifier = Modifier.fillMaxWidth()) {
            Text("+ افزودن لباس دیگر")
        }
        OutlinedTextField(description, { description = it }, label = { Text("توضیحات مشترک کل سفارش (اختیاری)") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        JalaliDatePickerField(value = due, onValueChange = { due = it }, label = "موعد تحویل کل سفارش (اختیاری)")
        if (advanceAmount.isNotBlank()) JalaliDatePickerField(value = advanceDate, onValueChange = { advanceDate = it }, label = "تاریخ دریافت بیعانه")
        if (advanceAmount.isNotBlank()) {
            Text("روش دریافت بیعانه", style = MaterialTheme.typography.labelLarge)
            Box {
                OutlinedButton(onClick = { advanceMethodExpanded = true }, modifier = Modifier.fillMaxWidth()) { Text(advancePaymentMethod) }
                DropdownMenu(expanded = advanceMethodExpanded, onDismissRequest = { advanceMethodExpanded = false }) {
                    listOf("کارت‌خوان (پوز)", "نقدی", "حواله").forEach { method ->
                        DropdownMenuItem(text = { Text(method) }, onClick = { advancePaymentMethod = method; advanceMethodExpanded = false })
                    }
                }
            }
        }
        OutlinedTextField(advanceAmount, { advanceAmount = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text("دریافت بیعانه هنگام ثبت سفارش (تومان، اختیاری)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (advanceAmount.isNotBlank() && MoneyInput.parseNonNegative(advanceAmount) == null) Text("مبلغ بیعانه معتبر نیست.", color = MaterialTheme.colorScheme.error)
        if (due.isNotBlank() && JalaliDate.normalize(due) == null) Text("تاریخ را به شکل سال/ماه/روز و با ماه ۱ تا ۱۲ وارد کن.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        val totalDraftWage = safeTomanTotal(garmentDrafts.filter { it.name.isNotBlank() }.map { MoneyInput.parseNonNegative(it.wageToman) ?: 0L })
        Text("جمع اجرت لباس‌ها: ${"%,d".format(totalDraftWage)} تومان", style = MaterialTheme.typography.titleMedium)
        Button(onClick = {
            val id = selectedId
            if (id != null && garmentDrafts.any { it.name.isNotBlank() }) {
                val normalizedDue = if (due.isBlank()) "" else JalaliDate.normalize(due) ?: return@Button
                val validWages = garmentDrafts.filter { it.name.isNotBlank() }.all { MoneyInput.parseNonNegative(it.wageToman) != null }
                val validWorkerPayments = garmentDrafts.filter { it.name.isNotBlank() }.all {
                    (it.sewingWorkerPaidToman.isBlank() || MoneyInput.parseNonNegative(it.sewingWorkerPaidToman) != null) &&
                        ((MoneyInput.parseNonNegative(it.sewingWorkerPaidToman) ?: 0L) == 0L || it.sewingAssignedStaffId != null)
                }
                if (!validWages || !validWorkerPayments) return@Button
                val advance = MoneyInput.parseNonNegative(advanceAmount) ?: 0L
                val normalizedOrderDate = JalaliDate.normalize(orderDate) ?: return@Button
                val normalizedAdvanceDate = JalaliDate.normalize(advanceDate) ?: return@Button
                val normalizedDeliveredDate = if (garmentDrafts.any { it.name.isNotBlank() && it.stage == GarmentWorkflowStages.DELIVERED }) JalaliDate.normalize(deliveredDate) ?: return@Button else normalizedOrderDate
                onSave(id, garmentDrafts.filter { it.name.isNotBlank() }, description.trim(), normalizedDue, advance, advancePaymentMethod, initialStage, normalizedOrderDate, normalizedAdvanceDate, normalizedDeliveredDate, copySavedMeasurements)
                garmentDrafts = listOf(GarmentDraft()); description = ""; due = ""; advanceAmount = ""; advancePaymentMethod = "نقدی"; initialStage = GarmentWorkflowStages.MEASUREMENT_AND_FABRIC; orderDate = JalaliDate.today(); advanceDate = JalaliDate.today(); deliveredDate = JalaliDate.today(); copySavedMeasurements = false
            }
        }, enabled = selectedId != null && garmentDrafts.any { it.name.isNotBlank() } && garmentDrafts.filter { it.name.isNotBlank() }.all { MoneyInput.parseNonNegative(it.wageToman) != null && (it.dueDateJalali.isBlank() || JalaliDate.normalize(it.dueDateJalali) != null) && (it.sewingWorkerPaidToman.isBlank() || MoneyInput.parseNonNegative(it.sewingWorkerPaidToman) != null) && ((MoneyInput.parseNonNegative(it.sewingWorkerPaidToman) ?: 0L) == 0L || it.sewingAssignedStaffId != null) } && (due.isBlank() || JalaliDate.normalize(due) != null) && JalaliDate.normalize(orderDate) != null && (advanceAmount.isBlank() || (MoneyInput.parseNonNegative(advanceAmount) != null && JalaliDate.normalize(advanceDate) != null)) && (garmentDrafts.none { it.name.isNotBlank() && it.stage == GarmentWorkflowStages.DELIVERED } || JalaliDate.normalize(deliveredDate) != null), modifier = Modifier.fillMaxWidth()) {
            Text("ثبت یک سفارش با ${garmentDrafts.count { it.name.isNotBlank() }} لباس")
        }
        Divider()
        Text("جست‌وجو در سوابق سفارش و دوخت", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = orderHistorySearch,
            onValueChange = { orderHistorySearch = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("جست‌وجوی لباس، مدل، پارچه یا نام مشتری") },
            placeholder = { Text("مثلاً مانتو، یقه انگلیسی، ژاکارد، کرپ یا نام مشتری") },
            singleLine = true,
            trailingIcon = {
                if (orderHistorySearch.isNotBlank()) {
                    TextButton(onClick = { orderHistorySearch = "" }) { Text("پاک") }
                }
            }
        )


        val historyQuery = orderHistorySearch.trim()
        // The newest inserted order is determined by the auto-generated ID, not the user-entered order date.
        val latestOrderId = orders.maxByOrNull { it.id }?.id
        val matchingOrderGarments = orders.flatMap { order ->
            val customer = customers.firstOrNull { it.id == order.customerId }
            val customerNameForSearch = customer?.fullName.orEmpty()
            val customerPhoneForSearch = customer?.phone.orEmpty()
            garments
                .filter { it.orderId == order.id }
                .filter { garment ->
                    if (historyQuery.isBlank()) order.id == latestOrderId
                    else garment.garmentName.contains(historyQuery, ignoreCase = true) ||
                        garment.fabric.contains(historyQuery, ignoreCase = true) ||
                        garment.details.contains(historyQuery, ignoreCase = true) ||
                        customerNameForSearch.contains(historyQuery, ignoreCase = true) ||
                        customerPhoneForSearch.contains(historyQuery, ignoreCase = true) ||
                        order.title.contains(historyQuery, ignoreCase = true) ||
                        order.description.contains(historyQuery, ignoreCase = true)
                }
                .map { garment -> order to garment }
        }
        val matchingCustomerNames = matchingOrderGarments.mapNotNull { (order, _) ->
            customers.firstOrNull { it.id == order.customerId }?.fullName
        }.distinct()
        if (historyQuery.isBlank() && latestOrderId != null) {
            Text("آخرین سفارش ثبت‌شده", style = MaterialTheme.typography.titleMedium)
        }
        if (historyQuery.isNotBlank() || latestOrderId != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("تعداد لباس‌های پیدا‌شده: ${matchingOrderGarments.size}", style = MaterialTheme.typography.titleMedium)
                Text("تعداد مشتریان: ${matchingCustomerNames.size}")
                if (matchingCustomerNames.isNotEmpty()) {
                    Text("مشتریان: ${matchingCustomerNames.joinToString("، ")}", style = MaterialTheme.typography.bodySmall)
                }
                if (orderHistoryLastMonthOnly) {
                    Text("بازه: ماه تقویمی گذشته", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (matchingOrderGarments.isEmpty()) {
            Text("موردی با این مشخصات در سوابق پیدا نشد.")
        }
        val matchingOrderIds = matchingOrderGarments.map { it.first.id }.distinct()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            matchingOrderIds.forEach { orderId ->
                val order = orders.first { it.id == orderId }
                val customer = customers.firstOrNull { it.id == order.customerId }?.fullName ?: "مشتری"
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(order.title, style = MaterialTheme.typography.titleMedium)
                        Text("مشتری: $customer")
                        Text("تاریخ ثبت: ${java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale("fa")).format(java.util.Date(order.createdAt))}", style = MaterialTheme.typography.bodySmall)
                        val orderItems = matchingOrderGarments.filter { it.first.id == order.id }.map { it.second }
                        val allOrderGarments = garments.filter { it.orderId == order.id }
                        val orderWages = safeTomanTotal(allOrderGarments.map { it.wageToman })
                        val orderSupplies = safeTomanTotal(allOrderGarments.map { it.suppliesCostToman })
                        val customerChargeTotal = safeTomanTotal(listOf(orderWages, orderSupplies))
                        val orderDirectCosts = safeTomanTotal(allOrderGarments.map { garment -> safeTomanTotal(listOf(garment.suppliesCostToman, garment.laborCostToman, garment.otherCostToman)) })
                        val orderCommissions = safeTomanTotal(staffCommissions.filter { commission -> commission.garmentId != null && allOrderGarments.any { it.id == commission.garmentId } }.map { it.amountToman })
                        val orderProfit = customerChargeTotal - orderDirectCosts - orderCommissions
                        Text("اجرت کل سفارش: ${"%,d".format(orderWages)} تومان")
                        Text("هزینه‌های مستقیم: ${"%,d".format(orderDirectCosts)} تومان")
                        Text("اجرت خیاط (کسر از سود مزون): ${"%,d".format(orderCommissions)} تومان")
                        Text("سود تقریبی این سفارش: ${"%,d".format(orderProfit)} تومان", fontWeight = FontWeight.Bold, color = if (orderProfit >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        if (orderItems.isNotEmpty()) {
                            Text("تعداد لباس: ${orderItems.size}", style = MaterialTheme.typography.bodySmall)
                            orderItems.forEach { garment ->
                                Text("• ${garment.garmentName} — ${"%,d".format(garment.wageToman)} تومان", style = MaterialTheme.typography.bodyMedium)
                                if (garment.fabric.isNotBlank()) Text("پارچه: ${garment.fabric}", style = MaterialTheme.typography.bodySmall)
                                if (garment.details.isNotBlank()) Text("مدل/توضیحات: ${garment.details}", style = MaterialTheme.typography.bodySmall)
                                Text("موعد تحویل: ${garment.dueDateJalali.ifBlank { order.dueDateJalali.ifBlank { "ثبت نشده" } }}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text("مشتری: $customer")
                        if (orderItems.isEmpty() && order.dueDateJalali.isNotBlank()) Text("موعد تحویل سفارش: ${order.dueDateJalali}")
                        val savedMeasurements = orderMeasurementSnapshots.filter { it.orderId == order.id }
                        if (savedMeasurements.isNotEmpty()) {
                            Text("اندازه‌های ثبت‌شده هنگام سفارش:", style = MaterialTheme.typography.labelLarge)
                            orderItems.forEach { garment ->
                                val garmentMeasures = savedMeasurements.filter { it.garmentId == garment.id }
                                if (garmentMeasures.isNotEmpty()) {
                                    Text("${garment.garmentName}:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    garmentMeasures.forEach { m ->
                                        Text("• ${m.measurementName}: ${m.measurementValue} ${m.unit}${m.note.takeIf { it.isNotBlank() }?.let { " — $it" } ?: ""}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            val legacyMeasures = savedMeasurements.filter { it.garmentId == null }
                            if (legacyMeasures.isNotEmpty()) {
                                Text("اندازه‌های مشترک/قدیمی:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                legacyMeasures.forEach { m -> Text("• ${m.measurementName} (${m.garmentType}): ${m.measurementValue} ${m.unit}", style = MaterialTheme.typography.bodySmall) }
                            }
                        } else Text("برای این سفارش نسخه‌ای از اندازه‌ها ذخیره نشده است.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val orderPaidTotal = safeTomanTotal(payments.filter { it.orderId == order.id }.map { it.amountToman })
                        val orderRemainingTotal = safeTomanSubtract(customerChargeTotal, orderPaidTotal).coerceAtLeast(0L)
                        Text("اجرت دوخت: ${"%,d".format(orderWages)} تومان")
                        Text("خرج‌کار و لوازم قابل دریافت از مشتری: ${"%,d".format(orderSupplies)} تومان")
                        Text("جمع مبلغ قابل دریافت از مشتری (اجرت + خرج‌کار): ${"%,d".format(customerChargeTotal)} تومان", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("مبلغ پرداخت‌شده: ${"%,d".format(orderPaidTotal)} تومان")
                        Text("مانده قابل پرداخت: ${"%,d".format(orderRemainingTotal)} تومان", fontWeight = FontWeight.SemiBold)
                        OutlinedButton(onClick = { receivePaymentTarget = order; receiveAmount = ""; receiveDate = JalaliDate.today(); receiveNote = "دریافت وجه / بیعانه"; receiveMethod = "نقدی" }, modifier = Modifier.fillMaxWidth()) { Text("ثبت دریافت وجه / بیعانه") }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start,
                            verticalArrangement = Arrangement.Center
                        ) {
                            TextButton(onClick = {
                                val receiptHtml = buildString {
                                    append("<h1>رسید سفارش مزون مصطفوی</h1><h2>شماره سفارش: ${order.id}</h2>")
                                    append("<p>مشتری: ${htmlEscape(customer)}</p><p>تاریخ ثبت: ${java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale("fa")).format(java.util.Date(order.createdAt))}</p>")
                                    append("<p>موعد تحویل: ${htmlEscape(order.dueDateJalali.ifBlank { "تعیین نشده" })}</p><h3>لباس‌ها</h3>")
                                    orderItems.forEach { item -> append("<p>${htmlEscape(item.garmentName)} — ${"%,d".format(item.wageToman)} تومان | موعد: ${htmlEscape(item.dueDateJalali.ifBlank { order.dueDateJalali.ifBlank { "تعیین نشده" } })}</p><p>پارچه: ${htmlEscape(item.fabric)} | توضیحات: ${htmlEscape(item.details)}</p>") }
                                    append("<h2>جمع اجرت: ${"%,d".format(order.wageToman)} تومان</h2><p>توضیحات سفارش: ${htmlEscape(order.description)}</p><p>با سپاس از انتخاب شما — مزون مصطفوی</p>")
                                }
                                val web = WebView(context)
                                web.settings.defaultTextEncodingName = "UTF-8"
                                web.webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView, url: String?) {
                                        val pm = context.getSystemService(android.content.Context.PRINT_SERVICE) as PrintManager
                                        pm.print("رسید سفارش ${order.id}", view.createPrintDocumentAdapter("Receipt-${order.id}"), PrintAttributes.Builder().build())
                                    }
                                }
                                web.loadDataWithBaseURL(null, "<!doctype html><html lang='fa' dir='rtl'><meta charset='utf-8'><style>body{font-family:sans-serif;direction:rtl;text-align:right;line-height:1.9;margin:24px}h1{text-align:center}p{border-bottom:1px dotted #aaa;padding:4px}</style><body>$receiptHtml</body></html>", "text/html", "UTF-8", null)
                            }) { Text("چاپ رسید") }
                            TextButton(onClick = {
                                val paid = safeTomanTotal(payments.filter { it.orderId == order.id }.map { it.amountToman })
                                val balance = safeTomanSubtract(customerChargeTotal, paid).coerceAtLeast(0L)
                                val receiptText = buildString {
                                    appendLine("رسید سفارش — مزون مصطفوی")
                                    appendLine("شماره سفارش: ${order.id}")
                                    appendLine("مشتری: $customer")
                                    appendLine("عنوان سفارش: ${order.title}")
                                    appendLine("تاریخ صدور: ${JalaliDate.today()}")
                                    appendLine("موعد تحویل: ${order.dueDateJalali.ifBlank { "تعیین نشده" }}")
                                    appendLine("شرح لباس‌ها:")
                                    orderItems.forEach { item -> appendLine("• ${item.garmentName} — ${"%,d".format(item.wageToman)} تومان — موعد: ${item.dueDateJalali.ifBlank { order.dueDateJalali.ifBlank { "ثبت نشده" } }}") }
                                    appendLine("جمع اجرت دوخت: ${"%,d".format(order.wageToman)} تومان")
                                    appendLine("خرج‌کار و لوازم قابل دریافت از مشتری: ${"%,d".format(orderSupplies)} تومان")
                                    appendLine("جمع کل قابل دریافت از مشتری: ${"%,d".format(customerChargeTotal)} تومان")
                                    appendLine("پرداخت‌شده: ${"%,d".format(paid)} تومان")
                                    appendLine("مانده: ${"%,d".format(balance)} تومان")
                                    appendLine("پارچه توسط مشتری تهیه می‌شود.")
                                    appendLine("با سپاس — مزون مصطفوی")
                                }
                                shareReceiptPdf(context, "رسید سفارش ${order.id} - مزون مصطفوی", receiptText)
                            }) { Text("ارسال رسید") }
                            TextButton(onClick = {
                                val paid = safeTomanTotal(payments.filter { it.orderId == order.id }.map { it.amountToman })
                                val balance = safeTomanSubtract(customerChargeTotal, paid).coerceAtLeast(0L)
                                val phone = customers.firstOrNull { it.id == order.customerId }?.phone.orEmpty()
                                val smsBody = buildString {
                                    appendLine("رسید سفارش — مزون مصطفوی")
                                    appendLine("شماره سفارش: ${order.id}")
                                    appendLine("مشتری: $customer")
                                    orderItems.forEach { item -> appendLine("• ${item.garmentName} — ${"%,d".format(item.wageToman)} تومان — موعد: ${item.dueDateJalali.ifBlank { order.dueDateJalali.ifBlank { "ثبت نشده" } }}") }
                                    appendLine("اجرت کل: ${"%,d".format(order.wageToman)} تومان")
                                    appendLine("پرداخت‌شده: ${"%,d".format(paid)} تومان")
                                    appendLine("مانده: ${"%,d".format(balance)} تومان")
                                }
                                context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phone)}")).apply {
                                    putExtra("sms_body", smsBody)
                                })
                            }) { Text("پیامک رسید") }
                            TextButton(onClick = {
                                val paid = safeTomanTotal(payments.filter { it.orderId == order.id }.map { it.amountToman })
                                val balance = safeTomanSubtract(customerChargeTotal, paid).coerceAtLeast(0L)
                                val invoiceHtml = buildString {
                                    append("<h1>فاکتور خدمات و خرج‌کار</h1><h2>مزون مصطفوی</h2>")
                                    append("<p><b>شماره فاکتور:</b> ${order.id}</p>")
                                    append("<p><b>تاریخ:</b> ${htmlEscape(JalaliDate.today())}</p>")
                                    append("<p><b>مشتری:</b> ${htmlEscape(customer)}</p>")
                                    append("<h3>شرح خدمات</h3><table><tr><th>ردیف</th><th>شرح لباس</th><th>اجرت دوخت مشتری (تومان)</th><th>سهم خیاط از سود مزون (تومان)</th></tr>")
                                    orderItems.forEachIndexed { index, item -> val workerShare = safeTomanTotal(staffCommissions.filter { it.garmentId == item.id }.map { it.amountToman }); append("<tr><td>${index + 1}</td><td>${htmlEscape(item.garmentName)}</td><td>${item.wageToman}</td><td>${workerShare}</td></tr>") }
                                    append("</table><h3>خلاصه مالی</h3><p>جمع اجرت دوخت: ${order.wageToman} تومان</p><p>خرج‌کار و لوازم قابل دریافت از مشتری: ${orderSupplies} تومان</p><p>مجموع سهم خیاط‌ها (کسر از سود مزون): ${orderCommissions} تومان</p><h2>جمع کل قابل دریافت از مشتری: ${customerChargeTotal} تومان</h2>")
                                    append("<p>مبلغ پرداخت‌شده: $paid تومان</p><h2>مانده قابل پرداخت: $balance تومان</h2>")
                                    append("<p>این فاکتور شامل اجرت دوخت و خرج‌کار/لوازم مصرفی قابل دریافت از مشتری است؛ پارچه توسط مشتری تهیه شده است.</p><p>با سپاس — مزون مصطفوی</p>")
                                }
                                val web = WebView(context)
                                web.settings.defaultTextEncodingName = "UTF-8"
                                web.webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView, url: String?) {
                                        val pm = context.getSystemService(android.content.Context.PRINT_SERVICE) as PrintManager
                                        pm.print("فاکتور سفارش ${order.id}", view.createPrintDocumentAdapter("Invoice-${order.id}"), PrintAttributes.Builder().build())
                                    }
                                }
                                web.loadDataWithBaseURL(null, "<!doctype html><html lang='fa' dir='rtl'><meta charset='utf-8'><style>body{font-family:sans-serif;direction:rtl;text-align:right;line-height:1.9;margin:28px}h1,h2{text-align:center}table{width:100%;border-collapse:collapse}td,th{border:1px solid #777;padding:8px;text-align:right}</style><body>$invoiceHtml</body></html>", "text/html", "UTF-8", null)
                            }) { Text("صدور فاکتور") }
                            TextButton(onClick = {
                                val paid = safeTomanTotal(payments.filter { it.orderId == order.id }.map { it.amountToman })
                                val balance = safeTomanSubtract(customerChargeTotal, paid).coerceAtLeast(0L)
                                val invoiceText = buildString {
                                    appendLine("فاکتور خدمات و خرج‌کار — مزون مصطفوی")
                                    appendLine("شماره فاکتور: ${order.id}")
                                    appendLine("تاریخ: ${JalaliDate.today()}")
                                    appendLine("مشتری: $customer")
                                    appendLine("شرح خدمات:")
                                    orderItems.forEachIndexed { index, item ->
                                        appendLine("${index + 1}. ${item.garmentName} — ${"%,d".format(item.wageToman)} تومان")
                                    }
                                    appendLine("جمع اجرت دوخت: ${"%,d".format(order.wageToman)} تومان")
                                    appendLine("سهم خیاط‌ها به تفکیک لباس (از سود مزون، نه قابل دریافت از مشتری):")
                                    orderItems.forEach { item -> val workerShare = safeTomanTotal(staffCommissions.filter { it.garmentId == item.id }.map { it.amountToman }); appendLine("• ${item.garmentName}: ${"%,d".format(workerShare)} تومان") }
                                    appendLine("جمع سهم خیاط‌ها: ${"%,d".format(orderCommissions)} تومان")
                                    appendLine("خرج‌کار و لوازم قابل دریافت از مشتری: ${"%,d".format(orderSupplies)} تومان")
                                    appendLine("جمع کل قابل دریافت از مشتری: ${"%,d".format(customerChargeTotal)} تومان")
                                    appendLine("مبلغ پرداخت‌شده: ${"%,d".format(paid)} تومان")
                                    appendLine("مانده قابل پرداخت: ${"%,d".format(balance)} تومان")
                                    appendLine("این فاکتور بابت خدمات و اجرت دوخت است؛ پارچه توسط مشتری تهیه شده است.")
                                    appendLine("با سپاس — مزون مصطفوی")
                                }
                                shareReceiptPdf(context, "فاکتور سفارش ${order.id} - مزون مصطفوی", invoiceText)
                            }) { Text("ارسال فاکتور") }
                            TextButton(onClick = {
                                val phone = customers.firstOrNull { it.id == order.customerId }?.phone.orEmpty()
                                val paid = safeTomanTotal(payments.filter { it.orderId == order.id }.map { it.amountToman })
                                val balance = safeTomanSubtract(customerChargeTotal, paid).coerceAtLeast(0L)
                                val invoiceSmsText = buildString {
                                    appendLine("فاکتور خدمات و خرج‌کار — مزون مصطفوی")
                                    appendLine("شماره فاکتور: ${order.id}")
                                    appendLine("تاریخ: ${JalaliDate.today()}")
                                    appendLine("مشتری: $customer")
                                    appendLine("شرح خدمات:")
                                    orderItems.forEachIndexed { index, item ->
                                        appendLine("${index + 1}. ${item.garmentName} — ${"%,d".format(item.wageToman)} تومان")
                                    }
                                    appendLine("جمع اجرت دوخت: ${"%,d".format(order.wageToman)} تومان")
                                    appendLine("سهم خیاط‌ها به تفکیک لباس (از سود مزون، نه قابل دریافت از مشتری):")
                                    orderItems.forEach { item -> val workerShare = safeTomanTotal(staffCommissions.filter { it.garmentId == item.id }.map { it.amountToman }); appendLine("• ${item.garmentName}: ${"%,d".format(workerShare)} تومان") }
                                    appendLine("جمع سهم خیاط‌ها: ${"%,d".format(orderCommissions)} تومان")
                                    appendLine("خرج‌کار و لوازم قابل دریافت از مشتری: ${"%,d".format(orderSupplies)} تومان")
                                    appendLine("جمع کل قابل دریافت از مشتری: ${"%,d".format(customerChargeTotal)} تومان")
                                    appendLine("مبلغ پرداخت‌شده: ${"%,d".format(paid)} تومان")
                                    appendLine("مانده قابل پرداخت: ${"%,d".format(balance)} تومان")
                                    appendLine("این فاکتور بابت خدمات و اجرت دوخت است؛ پارچه توسط مشتری تهیه شده است.")
                                    appendLine("با سپاس — مزون مصطفوی")
                                }
                                context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phone)}")).apply {
                                    putExtra("sms_body", invoiceSmsText)
                                })
                            }) { Text("پیامک فاکتور") }
                            TextButton(onClick = {
                                editTarget = order; editTitle = order.title; editDescription = order.description
                                editDue = order.dueDateJalali
                                editCustomerId = order.customerId
                                editOrderDate = JalaliDate.dateOf(order.createdAt)
                                editAdvanceDate = payments.firstOrNull { it.orderId == order.id && it.note.contains("بیعانه هنگام ثبت سفارش") }?.paymentDateJalali ?: JalaliDate.dateOf(order.createdAt)
                                editAdvanceMethod = payments.firstOrNull { it.orderId == order.id && it.note.contains("بیعانه هنگام ثبت سفارش") }?.paymentMethod ?: "نقدی"
                                editGarmentDrafts = garments.filter { it.orderId == order.id }.map { item -> GarmentDraft(name = item.garmentName, fabric = item.fabric, details = item.details, stage = item.stage, wageToman = item.wageToman.toString(), rateBaseWageToman = item.wageToman.toString(), extraWageToman = "", suppliesCostToman = item.suppliesCostToman.toString(), suppliesCostDescription = item.suppliesCostDescription, extraWageDescription = item.extraWageDescription, laborCostToman = item.laborCostToman.toString(), otherCostToman = item.otherCostToman.toString(), otherCostDescription = item.otherCostDescription, photoUri = item.photoUri, patternId = item.patternId, dueDateJalali = item.dueDateJalali, garmentId = item.id, sewingAssignedStaffId = item.sewingAssignedStaffId, sewingAssignedToSelf = item.sewingAssignedToSelf, sewingWorkerPercent = item.sewingWorkerPercent?.toString().orEmpty(), sewingWorkerPaidToman = safeTomanTotal(staffPayments.filter { it.garmentId == item.id }.map { it.amountToman }).toString(), sewingAssignmentsJson = item.sewingAssignmentsJson) }
                                editAdvanceAmount = safeTomanTotal(payments.filter { it.orderId == order.id && it.note.contains("بیعانه هنگام ثبت سفارش") }.map { it.amountToman }).toString()
                            }) { Text("ویرایش") }
                            TextButton(onClick = { historyTarget = order }) { Text("تاریخچه تغییرات") }
                            TextButton(onClick = { deleteTarget = order }) { Text("حذف سفارش") }
                        }
                    }
                }
            }
        }
        }
    }
    receivePaymentTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { receivePaymentTarget = null },
            title = { Text("ثبت دریافت وجه / بیعانه — سفارش #${target.id}") },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(receiveAmount, { receiveAmount = it }, modifier = Modifier.fillMaxWidth(), label = { Text("مبلغ دریافتی (تومان)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    JalaliDatePickerField(value = receiveDate, onValueChange = { receiveDate = it }, label = "تاریخ دریافت")
                    Box {
                        OutlinedButton(onClick = { receiveMethodExpanded = true }, modifier = Modifier.fillMaxWidth()) { Text("روش دریافت: $receiveMethod") }
                        DropdownMenu(expanded = receiveMethodExpanded, onDismissRequest = { receiveMethodExpanded = false }) {
                            listOf("نقدی", "کارت‌خوان (پوز)", "حواله").forEach { method ->
                                DropdownMenuItem(text = { Text(method) }, onClick = { receiveMethod = method; receiveMethodExpanded = false })
                            }
                        }
                    }
                    OutlinedTextField(receiveNote, { receiveNote = it }, modifier = Modifier.fillMaxWidth(), label = { Text("توضیحات دریافت") }, minLines = 2)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val amount = MoneyInput.parseNonNegative(receiveAmount)
                    val normalizedDate = JalaliDate.normalize(receiveDate)
                    if (amount != null && amount > 0L && normalizedDate != null) {
                        onAddCustomerPayment(target.id, amount, normalizedDate, receiveNote.trim().ifBlank { "دریافت وجه از مشتری" }, receiveMethod)
                        receivePaymentTarget = null
                    }
                }, enabled = MoneyInput.parseNonNegative(receiveAmount)?.let { it > 0L } == true && JalaliDate.normalize(receiveDate) != null) { Text("ثبت دریافت") }
            },
            dismissButton = { TextButton(onClick = { receivePaymentTarget = null }) { Text("انصراف") } }
        )
    }
    historyTarget?.let { target ->
        val events = orderChangeHistory.filter { it.orderId == target.id }
        AlertDialog(
            onDismissRequest = { historyTarget = null },
            title = { Text("تاریخچه سفارش: ${target.title}") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (events.isEmpty()) Text("برای این سفارش هنوز تغییری ثبت نشده است. تاریخچه از این نسخه به بعد ذخیره می‌شود.")
                    events.forEach { event ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(java.text.SimpleDateFormat("yyyy/MM/dd  HH:mm", java.util.Locale.getDefault()).format(java.util.Date(event.changedAtMillis)), style = MaterialTheme.typography.labelMedium)
                            if (event.oldTitle != event.newTitle) Text("عنوان: ${event.oldTitle} ← ${event.newTitle}")
                            if (event.oldDescription != event.newDescription) Text("توضیحات: ${event.oldDescription.ifBlank { "ثبت‌نشده" }} ← ${event.newDescription.ifBlank { "ثبت‌نشده" }}")
                            if (event.oldDueDateJalali != event.newDueDateJalali) Text("موعد: ${event.oldDueDateJalali.ifBlank { "ثبت‌نشده" }} ← ${event.newDueDateJalali.ifBlank { "ثبت‌نشده" }}")
                            if (event.oldWageToman != event.newWageToman) Text("اجرت: ${"%,d".format(event.oldWageToman)} ← ${"%,d".format(event.newWageToman)} تومان")
                        }
                        HorizontalDivider()
                    }
                    val paymentEvents = paymentHistory.filter { it.orderId == target.id }
                    Text("تاریخچه مالی پرداخت‌ها", style = MaterialTheme.typography.titleSmall)
                    if (paymentEvents.isEmpty()) Text("تاریخچه پرداختی برای این سفارش ثبت نشده است.")
                    paymentEvents.forEach { event ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${event.action} • ${java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(event.changedAtMillis))}")
                            Text("مبلغ: ${event.oldAmountToman?.let { "%,d".format(it) } ?: "—"} ← ${event.newAmountToman?.let { "%,d".format(it) } ?: "—"} تومان")
                            Text("تاریخ: ${event.oldPaymentDateJalali ?: "—"} ← ${event.newPaymentDateJalali ?: "—"}")
                            Text("توضیحات: ${event.oldNote ?: "—"} ← ${event.newNote ?: "—"}")
                        }
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { historyTarget = null }) { Text("بستن") } }
        )
    }
    if (ratePickerIndex >= 0 && (if (ratePickerEditing) ratePickerIndex in editGarmentDrafts.indices else ratePickerIndex in garmentDrafts.indices)) {
        AlertDialog(
            onDismissRequest = { ratePickerIndex = -1; ratePickerSearch = "" },
            title = { Text("برآورد اجرت از نرخ‌نامه") },
            text = {
                fun normalizeRateSearch(value: String): String =
                    value.lowercase(java.util.Locale.ROOT)
                        .replace('ي', 'ی')
                        .replace('ك', 'ک')
                        .replace("\u200c", "")
                        .replace("\u200f", "")
                        .replace("\u200e", "")
                        .filterNot { it.isWhitespace() || it == 'ـ' }

                val rateQuery = normalizeRateSearch(ratePickerSearch)
                val filteredRates = activeRates.filter { rate ->
                    val searchableText = normalizeRateSearch(rate.model + rate.category)
                    val digitsQuery = ratePickerSearch.filter(Char::isDigit)
                    rateQuery.isBlank() ||
                        searchableText.contains(rateQuery) ||
                        (digitsQuery.isNotBlank() && rate.basePriceToman.toString().contains(digitsQuery))
                }
                Column(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("نسخه فعال: ${activeRateSheet?.title ?: "بدون نرخ‌نامه"} • اعتبار از ${activeRateSheet?.effectiveFromJalali ?: "—"}")
                    Text("نرخ‌های زیر مبلغ پایه هستند. پس از انتخاب، با توجه به جنس پارچه، یقه، آستر، جیب، برش و میزان کار، مبلغ نهایی را در فیلد اجرت اصلاح کن.")
                    OutlinedTextField(
                        value = ratePickerSearch,
                        onValueChange = { ratePickerSearch = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("جست‌وجوی مدل یا دسته لباس") },
                        placeholder = { Text("مثلاً پالتو، شلوار، پیله‌دار، کت...") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { defaultKeyboardAction(ImeAction.Done) }),
                        trailingIcon = {
                            if (ratePickerSearch.isNotBlank()) TextButton(onClick = { ratePickerSearch = "" }) { Text("پاک") }
                        }
                    )
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (activeRates.isEmpty()) Text("برای نرخ‌نامه فعال قیمتی ثبت نشده است.", color = MaterialTheme.colorScheme.error)
                    else if (filteredRates.isEmpty()) Text("موردی با این عبارت پیدا نشد.")
                    filteredRates.groupBy { it.category }.forEach { (category, entries) ->
                        Text(category, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        entries.forEach { rate ->
                            TextButton(onClick = {
                                if (ratePickerEditing) {
                                    editGarmentDrafts = editGarmentDrafts.toMutableList().also { list ->
                                        list[ratePickerIndex] = list[ratePickerIndex].copy(name = rate.model, wageToman = rate.basePriceToman.toString(), rateBaseWageToman = rate.basePriceToman.toString(), extraWageToman = "")
                                    }
                                } else {
                                    garmentDrafts = garmentDrafts.toMutableList().also { list ->
                                        list[ratePickerIndex] = list[ratePickerIndex].copy(name = rate.model, wageToman = rate.basePriceToman.toString(), rateBaseWageToman = rate.basePriceToman.toString(), extraWageToman = "")
                                    }
                                }
                                ratePickerIndex = -1
                            }, modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(rate.model, Modifier.weight(1f))
                                    Text("${java.text.NumberFormat.getNumberInstance(java.util.Locale("fa", "IR")).format(rate.basePriceToman)} تومان")
                                }
                            }
                        }
                    }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { ratePickerIndex = -1; ratePickerSearch = "" }) { Text("بستن") } }
        )
    }
    if (patternPickerIndex >= 0 && (if (patternPickerEditing) patternPickerIndex in editGarmentDrafts.indices else patternPickerIndex in garmentDrafts.indices)) {
        val patternQuery = patternPickerSearch.trim()
        val matchingPatterns = sewingPatterns.filter { pattern ->
            val cover = patternCovers.firstOrNull { it.id == pattern.coverId }
            patternQuery.isBlank() ||
                pattern.name.contains(patternQuery, ignoreCase = true) ||
                pattern.category.contains(patternQuery, ignoreCase = true) ||
                pattern.method.contains(patternQuery, ignoreCase = true) ||
                cover?.name?.contains(patternQuery, ignoreCase = true) == true ||
                cover?.size?.contains(patternQuery, ignoreCase = true) == true
        }.sortedBy { it.name }
        AlertDialog(
            onDismissRequest = { patternPickerIndex = -1; patternPickerSearch = "" },
            title = { Text("انتخاب الگو از آرشیو الگوها") },
            text = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = patternPickerSearch,
                        onValueChange = { patternPickerSearch = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("جست‌وجوی نام الگو، نوع لباس، متد یا کاور") },
                        trailingIcon = {
                            if (patternPickerSearch.isNotBlank()) {
                                TextButton(onClick = { patternPickerSearch = "" }) { Text("پاک") }
                            }
                        }
                    )
                    Text("الگوهای پیدا‌شده: ${matchingPatterns.size}", style = MaterialTheme.typography.bodySmall)
                    Column(Modifier.fillMaxWidth().heightIn(max = 330.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (sewingPatterns.isEmpty()) {
                            Text("هنوز الگویی در آرشیو ثبت نشده است. ابتدا از بخش آرشیو الگوها، کاور و الگو اضافه کنید.")
                        } else if (matchingPatterns.isEmpty()) {
                            Text("الگویی با این عبارت پیدا نشد.")
                        }
                        matchingPatterns.forEach { pattern ->
                            val cover = patternCovers.firstOrNull { it.id == pattern.coverId }
                            Card(Modifier.fillMaxWidth().clickable {
                                val index = patternPickerIndex
                                if (patternPickerEditing) {
                                    if (index in editGarmentDrafts.indices) editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(patternId = pattern.id) }
                                } else if (index in garmentDrafts.indices) garmentDrafts = garmentDrafts.toMutableList().also { it[index] = it[index].copy(patternId = pattern.id) }
                                patternPickerIndex = -1
                                patternPickerSearch = ""
                            }) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(pattern.name, style = MaterialTheme.typography.titleMedium)
                                    Text("کاور: ${cover?.name ?: "بدون کاور"} • ${pattern.category} • ${pattern.method}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { patternPickerIndex = -1; patternPickerSearch = "" }) { Text("بستن") } }
        )
    }
        }
    editTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("ویرایش سفارش") },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("مشتری سفارش", style = MaterialTheme.typography.labelLarge)
                    var editCustomerMenuExpanded by remember(editTarget?.id) { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { editCustomerMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) { Text(customers.firstOrNull { it.id == editCustomerId }?.let { "مشتری: ${it.fullName}" } ?: "انتخاب مشتری") }
                        DropdownMenu(expanded = editCustomerMenuExpanded, onDismissRequest = { editCustomerMenuExpanded = false }) {
                            customers.forEach { customer -> DropdownMenuItem(text = { Text("${customer.fullName} • ${customer.phone}") }, onClick = { editCustomerId = customer.id; editCustomerMenuExpanded = false }) }
                        }
                    }
                    JalaliDatePickerField(value = editOrderDate, onValueChange = { editOrderDate = it }, label = "تاریخ ثبت سفارش")
                    OutlinedTextField(editTitle, { editTitle = it }, modifier = Modifier.fillMaxWidth(), label = { Text("عنوان سفارش") })
                    JalaliDatePickerField(value = editDue, onValueChange = { editDue = it }, label = "موعد تحویل")
                    OutlinedTextField(editDescription, { editDescription = it }, modifier = Modifier.fillMaxWidth(), label = { Text("توضیحات سفارش") }, minLines = 2)
                    OutlinedTextField(editAdvanceAmount, { editAdvanceAmount = it }, modifier = Modifier.fillMaxWidth(), label = { Text("بیعانه (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    if (editAdvanceAmount.isNotBlank()) {
                        JalaliDatePickerField(value = editAdvanceDate, onValueChange = { editAdvanceDate = it }, label = "تاریخ دریافت بیعانه")
                        var editAdvanceMethodExpanded by remember(editTarget?.id) { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { editAdvanceMethodExpanded = true }, modifier = Modifier.fillMaxWidth()) { Text("روش دریافت: $editAdvanceMethod") }
                            DropdownMenu(expanded = editAdvanceMethodExpanded, onDismissRequest = { editAdvanceMethodExpanded = false }) {
                                listOf("کارت‌خوان (پوز)", "نقدی", "حواله").forEach { method -> DropdownMenuItem(text = { Text(method) }, onClick = { editAdvanceMethod = method; editAdvanceMethodExpanded = false }) }
                            }
                        }
                    }
                    Text("لباس‌ها و جزئیات سفارش", style = MaterialTheme.typography.titleMedium)
                    editGarmentDrafts.forEachIndexed { index, draft ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("لباس ${index + 1}", style = MaterialTheme.typography.titleSmall)
                                    TextButton(onClick = { editGarmentDrafts = editGarmentDrafts.filterIndexed { i, _ -> i != index } }) { Text("حذف لباس") }
                                }
                                Box {
                                    OutlinedButton(onClick = { editStageMenuIndex = index }, modifier = Modifier.fillMaxWidth()) { Text("مرحله فعلی: ${draft.stage}") }
                                    DropdownMenu(expanded = editStageMenuIndex == index, onDismissRequest = { editStageMenuIndex = -1 }) {
                                        GarmentWorkflowStages.ordered.forEach { stage -> DropdownMenuItem(text = { Text(stage) }, onClick = { editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(stage = stage) }; editStageMenuIndex = -1 }) }
                                    }
                                }
                                OutlinedTextField(draft.name, { value -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(name = value) } }, modifier = Modifier.fillMaxWidth(), label = { Text("نوع لباس") })
                                val selectedPattern = sewingPatterns.firstOrNull { it.id == draft.patternId }
                                OutlinedButton(onClick = { patternPickerEditing = true; patternPickerIndex = index }, modifier = Modifier.fillMaxWidth()) {
                                    Text(selectedPattern?.let { "الگو: ${it.name}" } ?: "انتخاب الگو از آرشیو")
                                }
                                OutlinedTextField(draft.fabric, { value -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(fabric = value) } }, modifier = Modifier.fillMaxWidth(), label = { Text("نوع پارچه") })
                                OutlinedTextField(draft.details, { value -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(details = value) } }, modifier = Modifier.fillMaxWidth(), label = { Text("مدل") }, minLines = 2)
                                JalaliDatePickerField(value = draft.dueDateJalali, onValueChange = { value -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(dueDateJalali = value) } }, label = "موعد تحویل همین لباس (اختیاری؛ خالی باشد از موعد کل سفارش استفاده می‌شود)")
                                OutlinedButton(onClick = { ratePickerEditing = true; ratePickerSearch = ""; ratePickerIndex = index }, modifier = Modifier.fillMaxWidth()) { Text("برآورد اجرت از نرخ‌نامه فعال") }
                                OutlinedTextField(
                                    value = draft.rateBaseWageToman.toLongOrNull()?.let { "%,d".format(it) } ?: draft.rateBaseWageToman,
                                    onValueChange = {},
                                    readOnly = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("قیمت پایه نرخنامه برای این مدل") },
                                    singleLine = true
                                )
                    Text("نرخ‌نامه: ${activeRateSheet?.title ?: "ثبت نشده"} • اعتبار از ${activeRateSheet?.effectiveFromJalali ?: "—"}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(draft.wageToman, { value -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(wageToman = value) } }, modifier = Modifier.fillMaxWidth(), label = { Text("اجرت نهایی دوخت (تومان)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
OutlinedTextField(
                                    draft.extraWageToman,
                                    { value ->
                                        val extra = MoneyInput.parseNonNegative(value) ?: 0L
                                        val base = MoneyInput.parseNonNegative(draft.rateBaseWageToman) ?: 0L
                                        val total = if (Long.MAX_VALUE - base < extra) Long.MAX_VALUE else base + extra
                                        editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(extraWageToman = value, wageToman = if (draft.rateBaseWageToman.isBlank()) value else total.toString()) }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("مبلغ اضافه بابت جزئیات دوخت (تومان)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                )
                                OutlinedTextField(
                                    draft.extraWageDescription,
                                    { value -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(extraWageDescription = value) } },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("توضیحات مبلغ اضافه؛ مثلاً بابت یقه خاص یا آستین چین‌دار") },
                                    minLines = 2
                                )
                                if (draft.rateBaseWageToman.isNotBlank()) Text("نرخ پایه: ${draft.rateBaseWageToman} تومان + مبلغ اضافه = اجرت نهایی", style = MaterialTheme.typography.bodySmall)

                                OutlinedTextField(draft.suppliesCostToman, { value -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(suppliesCostToman = value) } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(), label = { Text("هزینه خرج‌کار و لوازم (تومان)") })
                                OutlinedTextField(draft.suppliesCostDescription, { value -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(suppliesCostDescription = value) } }, modifier = Modifier.fillMaxWidth(), label = { Text("توضیحات خرج‌کار؛ مثلاً لایه پرشین") }, minLines = 2)
                                OutlinedTextField(safeTomanTotal(listOf(MoneyInput.parseNonNegative(draft.laborCostToman) ?: 0L, MoneyInput.parseNonNegative(draft.otherCostToman) ?: 0L)).takeIf { it > 0L }?.toString() ?: "", { value -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(laborCostToman = "", otherCostToman = value) } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(), label = { Text("هزینه نیروی کمکی و سایر هزینه‌های این لباس (تومان)") }, supportingText = { Text("هزینه‌های داخلی این لباس؛ سهم چرخکار درصدی را اینجا وارد نکن.") })
                                            GarmentWorkerAssignmentEditor(
                                    assignmentsJson = draft.sewingAssignmentsJson,
                                    wageToman = draft.wageToman,
                                    staffMembers = staffMembers,
                                    onAssignmentsChange = { json -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(sewingAssignmentsJson = json) } }
                                )
                                OutlinedTextField(draft.otherCostDescription, { value -> editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(otherCostDescription = value) } }, modifier = Modifier.fillMaxWidth(), label = { Text("توضیحات هزینه‌های داخلی؛ بابت چه موردی؟") }, minLines = 2)
                                 Text("عکس لباس", style = MaterialTheme.typography.labelLarge)
                                 Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                     OutlinedButton(onClick = { editPhotoTargetIndex = index; editPhotoPicker.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) { Text("انتخاب عکس") }
                                     OutlinedButton(onClick = {
                                         editPhotoTargetIndex = index
                                         runCatching { createPhotoCaptureUri(context, "edit_garment_") }.onSuccess { uri -> pendingEditGarmentCameraUri = uri; editGarmentCamera.launch(uri) }
                                     }, modifier = Modifier.weight(1f)) { Text("دوربین") }
                                 }
                                 if (!draft.photoUri.isNullOrBlank()) {
                                     AndroidView(factory = { view -> ImageView(view).apply { setImageURI(Uri.parse(draft.photoUri)); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER } }, modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp))
                                     TextButton(onClick = { editGarmentDrafts = editGarmentDrafts.toMutableList().also { it[index] = it[index].copy(photoUri = null) } }) { Text("حذف عکس فعلی") }
                                 } else Text("برای این لباس عکسی انتخاب نشده است.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    TextButton(onClick = { editGarmentDrafts = editGarmentDrafts + GarmentDraft() }) { Text("افزودن لباس به سفارش") }
                    if (editGarmentDrafts.any { it.wageToman.isNotBlank() && MoneyInput.parseNonNegative(it.wageToman) == null }) Text("مبلغ اجرت معتبر نیست.", color = MaterialTheme.colorScheme.error)
                    if (editAdvanceAmount.isNotBlank() && MoneyInput.parseNonNegative(editAdvanceAmount) == null) Text("مبلغ بیعانه معتبر نیست.", color = MaterialTheme.colorScheme.error)
                    if (editDue.isNotBlank() && JalaliDate.normalize(editDue) == null) Text("قالب تاریخ معتبر نیست.", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton(enabled = editTitle.isNotBlank() && editGarmentDrafts.isNotEmpty() && editCustomerId != null && JalaliDate.normalize(editOrderDate) != null && editGarmentDrafts.all { it.name.isNotBlank() && (it.wageToman.isBlank() || MoneyInput.parseNonNegative(it.wageToman) != null) && (it.sewingWorkerPaidToman.isBlank() || MoneyInput.parseNonNegative(it.sewingWorkerPaidToman) != null) && (it.sewingWorkerPercent.isBlank() || ((MoneyInput.parseNonNegative(it.sewingWorkerPercent)?.toDouble() ?: -1.0) in 0.0..100.0)) && (it.dueDateJalali.isBlank() || JalaliDate.normalize(it.dueDateJalali) != null) } && (editAdvanceAmount.isBlank() || (MoneyInput.parseNonNegative(editAdvanceAmount) != null && JalaliDate.normalize(editAdvanceDate) != null)) && (editDue.isBlank() || JalaliDate.normalize(editDue) != null), onClick = {
                onUpdate(target.copy(customerId = editCustomerId ?: target.customerId, title = editTitle.trim(), description = editDescription.trim(), dueDateJalali = if (editDue.isBlank()) "" else JalaliDate.normalize(editDue)!!, createdAt = JalaliDate.toEpochMillis(editOrderDate) ?: target.createdAt), editGarmentDrafts, MoneyInput.parseNonNegative(editAdvanceAmount) ?: 0L, JalaliDate.normalize(editAdvanceDate) ?: editAdvanceDate, editAdvanceMethod)
                editTarget = null
            }) { Text("ذخیره تغییرات") } },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("انصراف") } }
        )
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("حذف سفارش") },
            text = { Text("سفارش «${target.title}» و تمام لباس‌ها و پرداخت‌های وابسته به آن حذف می‌شوند. این کار قابل بازگشت نیست؛ قبل از ادامه از اطلاعات پشتیبان بگیر.") },
            confirmButton = { TextButton(onClick = { onDelete(target.id); deleteTarget = null }) { Text("حذف قطعی") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("انصراف") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JalaliDatePickerField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String
) {
    var showPicker by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        label = { Text(label) },
        placeholder = { Text("انتخاب تاریخ شمسی") },
        trailingIcon = {
            Row {
                if (value.isNotBlank()) {
                    TextButton(onClick = { onValueChange("") }) { Text("پاک‌کردن") }
                }
                TextButton(onClick = { showPicker = true }) { Text("تقویم") }
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
    if (showPicker) {
        val current = JalaliDate.normalize(value) ?: JalaliDate.today()
        val parts = current.split("/")
        var year by remember(showPicker) { mutableIntStateOf(parts[0].toInt()) }
        var month by remember(showPicker) { mutableIntStateOf(parts[1].toInt()) }
        var day by remember(showPicker) { mutableIntStateOf(parts[2].toInt()) }
        val monthNames = listOf(
            "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
            "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
        )
        val dayNames = listOf("ش", "ی", "د", "س", "چ", "پ", "ج")
        val maxDay = if (month <= 6) 31 else if (month <= 11) 30 else if (JalaliDate.isLeapYear(year)) 30 else 29
        val safeDay = day.coerceAtMost(maxDay)
        val firstWeekday = remember(year, month) {
            val cal = newPersianCalendar().apply {
                clear()
                set(android.icu.util.Calendar.YEAR, year)
                set(android.icu.util.Calendar.MONTH, month - 1)
                set(android.icu.util.Calendar.DAY_OF_MONTH, 1)
            }
            // Persian week layout starts on Saturday.
            cal.get(android.icu.util.Calendar.DAY_OF_WEEK) % 7
        }
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("انتخاب موعد تحویل") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { if (year > 1300) year-- }) { Text("سال قبل") }
                        Text("$year", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { if (year < 1500) year++ }) { Text("سال بعد") }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        TextButton(onClick = {
                            if (month == 1) { if (year > 1300) { year--; month = 12 } }
                            else month--
                        }) { Text("ماه قبل") }
                        Text(monthNames[month - 1], style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = {
                            if (month == 12) { if (year < 1500) { year++; month = 1 } }
                            else month++
                        }) { Text("ماه بعد") }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        dayNames.forEach { name ->
                            Text(name, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    val cells: List<Int?> = List(firstWeekday) { null } + (1..maxDay).map { it }
                    cells.chunked(7).forEach { week ->
                        Row(Modifier.fillMaxWidth()) {
                            week.forEach { date ->
                                Box(Modifier.weight(1f).padding(2.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                    if (date == null) {
                                        Spacer(Modifier.size(36.dp))
                                    } else {
                                        val selected = date == safeDay
                                        TextButton(
                                            onClick = { day = date },
                                            modifier = Modifier.size(36.dp),
                                            contentPadding = PaddingValues(0.dp),
                                            colors = ButtonDefaults.textButtonColors(
                                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                            )
                                        ) {
                                            if (selected) {
                                                Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primary) {
                                                    Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                                        Text(date.toString(), color = MaterialTheme.colorScheme.onPrimary)
                                                    }
                                                }
                                            } else Text(date.toString())
                                        }
                                    }
                                }
                            }
                            repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onValueChange("%04d/%02d/%02d".format(java.util.Locale.ROOT, year, month, safeDay))
                    showPicker = false
                }) { Text("انتخاب") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("انصراف") } }
        )
    }
}

@Composable
private fun PaymentScreen(
    customers: List<Customer>,
    orders: List<SewingOrder>,
    paymentDao: PaymentDao,
    paymentHistory: List<PaymentHistory>,
    modifier: Modifier = Modifier,
    onAddPayment: (Long, Long, String, String, String) -> Unit,
    payments: List<Payment>,
     garments: List<Garment>,
    repairPayments: List<RepairPayment>,
    repairs: List<RepairOrder>,
    expenses: List<Expense>,
    repairExpenses: List<RepairExpense>,
    staffMembers: List<StaffMember>,
    staffPayments: List<StaffPayment>,
    onUpdatePayment: (Payment) -> Unit,
    onDeletePayment: (Payment) -> Unit
) {
    var selectedOrderId by remember { mutableStateOf<Long?>(null) }
    var orderSearch by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var paymentMethod by remember { mutableStateOf("نقدی") }
    var paymentMethodExpanded by remember { mutableStateOf(false) }
    var paid by remember { mutableLongStateOf(0L) }
    var deletePaymentTarget by remember { mutableStateOf<Payment?>(null) }
    var editPaymentTarget by remember { mutableStateOf<Payment?>(null) }
    var editPaymentAmount by remember { mutableStateOf("") }
    var editPaymentDate by remember { mutableStateOf("") }
    var editPaymentNote by remember { mutableStateOf("") }
    var editPaymentMethod by remember { mutableStateOf("نقدی") }
    var editPaymentMethodExpanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val selectedOrder = orders.firstOrNull { it.id == selectedOrderId }
    val customerName = customers.firstOrNull { it.id == selectedOrder?.customerId }?.fullName ?: ""
    LaunchedEffect(selectedOrderId) {
        val id = selectedOrderId
        if (id != null) paymentDao.totalPaid(id).collect { rows -> paid = safeTomanTotal(rows.map { it.amountToman }) }
        else paid = 0L
    }
    Column(
        modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("ثبت و پیگیری پرداخت", style = MaterialTheme.typography.titleLarge)

        val today = JalaliDate.today()
        val dailySewingIncome = safeTomanTotal(payments.filter { JalaliDate.normalize(it.paymentDateJalali) == today }.map { it.amountToman })
        val dailyRepairIncome = safeTomanTotal(repairPayments.filter { JalaliDate.normalize(it.paymentDateJalali) == today }.map { it.amountToman })
        val dailyGeneralExpenses = safeTomanTotal(expenses.filter { JalaliDate.normalize(it.expenseDateJalali) == today }.map { it.amountToman })
        val dailyRepairExpenses = safeTomanTotal(repairExpenses.filter { JalaliDate.normalize(it.expenseDateJalali) == today }.map { it.amountToman })
        val dailyPayroll = safeTomanTotal(staffPayments.filter { JalaliDate.normalize(it.paymentDateJalali) == today }.map { it.amountToman })
        val dailyIncome = safeTomanTotal(listOf(dailySewingIncome, dailyRepairIncome))
        val dailyCosts = safeTomanTotal(listOf(dailyGeneralExpenses, dailyRepairExpenses, dailyPayroll))

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("خلاصه مالی امروز • $today", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("دریافت‌های امروز", style = MaterialTheme.typography.bodySmall)
                        Text("%,d تومان".format(dailyIncome), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("هزینه‌های امروز", style = MaterialTheme.typography.bodySmall)
                        Text("%,d تومان".format(dailyCosts), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                    }
                }
                HorizontalDivider()
                Text("دوخت: %,d تومان".format(dailySewingIncome))
                Text("تعمیرات: %,d تومان".format(dailyRepairIncome))
                Text("هزینه‌های مزون: %,d تومان".format(dailyGeneralExpenses))
                Text("هزینه تعمیرات: %,d تومان".format(dailyRepairExpenses))
                Text("حقوق پرداختی: %,d تومان".format(dailyPayroll))
                Text("خالص امروز: %,d تومان".format(safeTomanSubtract(dailyIncome, dailyCosts)), style = MaterialTheme.typography.titleSmall)
            }
        }

        val dailyPaymentRows = payments.filter { JalaliDate.normalize(it.paymentDateJalali) == today }
        val dailyRepairPaymentRows = repairPayments.filter { JalaliDate.normalize(it.paymentDateJalali) == today }
        val dailyExpenseRows = expenses.filter { JalaliDate.normalize(it.expenseDateJalali) == today }
        val dailyRepairExpenseRows = repairExpenses.filter { JalaliDate.normalize(it.expenseDateJalali) == today }
        val dailyPayrollRows = staffPayments.filter { JalaliDate.normalize(it.paymentDateJalali) == today }
        val dailyTransactionCount = dailyPaymentRows.size + dailyRepairPaymentRows.size +
            dailyExpenseRows.size + dailyRepairExpenseRows.size + dailyPayrollRows.size
        Text("تراکنش‌های ثبت‌شده امروز", style = MaterialTheme.typography.titleMedium)
        if (dailyTransactionCount == 0) {
            Text("امروز هنوز دریافت یا هزینه‌ای ثبت نشده است.", style = MaterialTheme.typography.bodySmall)
        } else {
            dailyPaymentRows.forEach { payment ->
                val order = orders.firstOrNull { it.id == payment.orderId }
                val customer = customers.firstOrNull { it.id == order?.customerId }
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("دریافت بابت دوخت • ${customer?.fullName ?: "مشتری"}")
                            Text("${order?.title.orEmpty()} • ${payment.paymentMethod} • ${payment.note}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("%,d تومان".format(payment.amountToman), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            dailyRepairPaymentRows.forEach { payment ->
                val repair = repairs.firstOrNull { it.id == payment.repairOrderId }
                val customer = customers.firstOrNull { it.id == repair?.customerId }
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("دریافت بابت تعمیرات • ${customer?.fullName ?: "مشتری"}")
                            Text("${repair?.garmentName.orEmpty()} • ${payment.note}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("%,d تومان".format(payment.amountToman), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            dailyExpenseRows.forEach { expense ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("هزینه • ${expense.title}")
                            Text("${expense.category} • ${expense.note}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("%,d تومان".format(expense.amountToman), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            dailyRepairExpenseRows.forEach { expense ->
                val repair = repairs.firstOrNull { it.id == expense.repairOrderId }
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("هزینه تعمیرات • ${expense.title}")
                            Text(repair?.garmentName.orEmpty(), style = MaterialTheme.typography.bodySmall)
                        }
                        Text("%,d تومان".format(expense.amountToman), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            dailyPayrollRows.forEach { payment ->
                val staffName = staffMembers.firstOrNull { it.id == payment.staffId }?.fullName ?: "کارمند"
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("حقوق پرداختی • $staffName")
                            Text("${payment.periodMonth} • ${payment.note}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("%,d تومان".format(payment.amountToman), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        var financialSearch by remember { mutableStateOf("") }
        var financialFilter by remember { mutableStateOf("همه") }
        OutlinedTextField(
            value = financialSearch,
            onValueChange = { financialSearch = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("جست‌وجوی دریافت‌ها و هزینه‌ها") },
            placeholder = { Text("نام مشتری، شماره، تاریخ، مبلغ، شرح یا دسته هزینه") },
            singleLine = true,
            trailingIcon = {
                if (financialSearch.isNotBlank()) TextButton(onClick = { financialSearch = "" }) { Text("پاک") }
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("همه", "دریافت", "هزینه").forEach { kind ->
                FilterChip(selected = financialFilter == kind, onClick = { financialFilter = kind }, label = { Text(kind) })
            }
        }
        if (financialSearch.isNotBlank()) {
            val query = financialSearch.trim()
            val digits = query.filter(Char::isDigit)
            val rows = buildList<Triple<String, String, Long>> {
                payments.forEach { payment ->
                    val order = orders.firstOrNull { it.id == payment.orderId }
                    val customer = customers.firstOrNull { it.id == order?.customerId }
                    val info = "دریافت دوخت • ${customer?.fullName.orEmpty()} • ${customer?.phone.orEmpty()} • ${order?.title.orEmpty()} • ${payment.paymentDateJalali} • ${payment.note}"
                    if (info.contains(query, true) || (digits.isNotBlank() && payment.amountToman.toString().contains(digits))) add(Triple("دریافت", info, payment.amountToman))
                }
                repairPayments.forEach { payment ->
                    val repair = repairs.firstOrNull { it.id == payment.repairOrderId }
                    val customer = customers.firstOrNull { it.id == repair?.customerId }
                    val info = "دریافت تعمیرات • ${customer?.fullName.orEmpty()} • ${customer?.phone.orEmpty()} • ${repair?.garmentName.orEmpty()} • ${payment.paymentDateJalali} • ${payment.note}"
                    if (info.contains(query, true) || (digits.isNotBlank() && payment.amountToman.toString().contains(digits))) add(Triple("دریافت", info, payment.amountToman))
                }
                expenses.forEach { expense ->
                    val info = "هزینه • ${expense.title} • ${expense.category} • ${expense.expenseDateJalali} • ${expense.note}"
                    if (info.contains(query, true) || (digits.isNotBlank() && expense.amountToman.toString().contains(digits))) add(Triple("هزینه", info, expense.amountToman))
                }
                repairExpenses.forEach { expense ->
                    val repair = repairs.firstOrNull { it.id == expense.repairOrderId }
                    val customer = customers.firstOrNull { it.id == repair?.customerId }
                    val info = "هزینه تعمیرات • ${expense.title} • ${customer?.fullName.orEmpty()} • ${repair?.garmentName.orEmpty()} • ${expense.expenseDateJalali} • ${expense.note}"
                    if (info.contains(query, true) || (digits.isNotBlank() && expense.amountToman.toString().contains(digits))) add(Triple("هزینه", info, expense.amountToman))
                }
                staffPayments.forEach { payment ->
                    val staffName = staffMembers.firstOrNull { it.id == payment.staffId }?.fullName.orEmpty()
                    val info = "حقوق • ${staffName} • ${payment.paymentDateJalali} • ${payment.periodMonth} • ${payment.note}"
                    if (info.contains(query, true) || (digits.isNotBlank() && payment.amountToman.toString().contains(digits))) add(Triple("هزینه", info, payment.amountToman))
                }
            }.filter { financialFilter == "همه" || it.first == financialFilter }.take(100)
            Text("نتایج جست‌وجو: ${rows.size}", style = MaterialTheme.typography.titleSmall)
            if (rows.isEmpty()) Text("موردی با این عبارت پیدا نشد.")
            rows.forEach { (kind, info, amountValue) ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(info, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text("%,d تومان".format(amountValue), color = if (kind == "دریافت") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        val outstandingOrders = orders.mapNotNull { order ->
            val customer = customers.firstOrNull { it.id == order.customerId }
            val orderSupplies = safeTomanTotal(garments.filter { it.orderId == order.id }.map { it.suppliesCostToman })
            val totalDue = safeTomanTotal(listOf(order.wageToman, orderSupplies))
            val totalPaid = safeTomanTotal(payments.filter { it.orderId == order.id }.map { it.amountToman })
            val balance = safeTomanSubtract(totalDue, totalPaid)
            if (balance > 0L) Triple(order, customer, balance) else null
        }.sortedByDescending { it.third }
        Text("پیگیری مانده حساب مشتریان", style = MaterialTheme.typography.titleMedium)
        Text("این بخش سفارش‌هایی را نشان می‌دهد که هنوز مبلغی از آن‌ها دریافت نشده است.", style = MaterialTheme.typography.bodySmall)
        if (outstandingOrders.isEmpty()) {
            Text("در حال حاضر سفارش دارای مانده حساب وجود ندارد.")
        } else {
            outstandingOrders.forEach { (order, customer, balance) ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(customer?.fullName ?: "مشتری نامشخص", fontWeight = FontWeight.SemiBold)
                            Text(order.title, style = MaterialTheme.typography.bodySmall)
                            Text("مانده: ${"%,d".format(balance)} تومان", color = MaterialTheme.colorScheme.error)
                        }
                        OutlinedButton(onClick = { selectedOrderId = order.id; orderSearch = "" }) { Text("ثبت پرداخت") }
                    }
                }
            }
        }
        OutlinedTextField(
            value = orderSearch,
            onValueChange = { orderSearch = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("جست‌وجوی مشتری یا سفارش") },
            placeholder = { Text("نام مشتری، شماره تماس یا عنوان سفارش") },
            singleLine = true,
            trailingIcon = {
                if (orderSearch.isNotBlank()) {
                    TextButton(onClick = { orderSearch = "" }) { Text("پاک") }
                }
            }
        )
        if (orderSearch.isNotBlank()) {
            val query = orderSearch.trim()
            val digits = query.filter(Char::isDigit)
            val matchingOrders = orders.filter { order ->
                val customer = customers.firstOrNull { it.id == order.customerId }
                customer?.fullName?.contains(query, ignoreCase = true) == true ||
                    (digits.isNotBlank() && customer?.phone.orEmpty().filter(Char::isDigit).contains(digits)) ||
                    order.title.contains(query, ignoreCase = true)
            }.take(40)
            Card(Modifier.fillMaxWidth()) {
                if (matchingOrders.isEmpty()) {
                    Text("سفارشی برای این مشتری یا عبارت پیدا نشد.", Modifier.padding(12.dp))
                } else {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())
                    ) {
                        matchingOrders.forEach { order ->
                            val name = customers.firstOrNull { it.id == order.customerId }?.fullName ?: "مشتری"
                            TextButton(
                                onClick = {
                                    selectedOrderId = order.id
                                    orderSearch = ""
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(name, style = MaterialTheme.typography.titleMedium)
                                    Text(order.title, style = MaterialTheme.typography.bodySmall)
                                    customers.firstOrNull { it.id == order.customerId }?.phone
                                        ?.takeIf { it.isNotBlank() }?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall)
                                        }
                                }
                            }
                            if (order != matchingOrders.last()) HorizontalDivider()
                        }
                    }
                }
            }
        }
        if (selectedOrder != null) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("سفارش انتخاب‌شده: $customerName — ${selectedOrder.title}", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { selectedOrderId = null }) { Text("تغییر") }
            }
        }
        if (selectedOrder != null) {
            // Keep negative balances visible: they represent an overpayment that needs reconciliation.
            val balance = safeTomanSubtract(selectedOrder.wageToman, paid)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("اجرت کل: ${"%,d".format(selectedOrder.wageToman)} تومان")
                    Text("مجموع پرداختی: ${"%,d".format(paid)} تومان")
                    Text("مانده حساب: ${"%,d".format(balance)} تومان", style = MaterialTheme.typography.titleMedium)
                }
            }
            OutlinedTextField(amount, { amount = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = { Text("مبلغ پرداختی به تومان") }, modifier = Modifier.fillMaxWidth())
            val parsedPayment = MoneyInput.parseNonNegative(amount)
            val preview = parsedPayment?.takeIf { it > 0L }?.let {
                AccountCalculator.previewPayment(selectedOrder.wageToman, paid, it)
            }
            preview?.let { result ->
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                    containerColor = if (result.overpaymentToman > 0L) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
                )) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("مانده پس از این پرداخت: ${"%,d".format(result.balanceAfterPayment)} تومان")
                        when {
                            result.overpaymentToman > 0L -> Text("هشدار: مبلغ پرداختی ${"%,d".format(result.overpaymentToman)} تومان بیشتر از اجرت سفارش می‌شود. در صورت درست بودن مبلغ، می‌توانی ثبت کنی.", color = MaterialTheme.colorScheme.onErrorContainer)
                            result.isSettled -> Text("با این پرداخت، حساب سفارش تسویه می‌شود.")
                            else -> Text("پس از این پرداخت هنوز مبلغی از سفارش باقی می‌ماند.")
                        }
                    }
                }
            }
            if (amount.isNotBlank() && parsedPayment == null) {
                Text("مبلغ معتبر نیست یا بیش از ظرفیت عددی است.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Text("روش دریافت وجه", style = MaterialTheme.typography.labelLarge)
            Box {
                OutlinedButton(onClick = { paymentMethodExpanded = true }, modifier = Modifier.fillMaxWidth()) { Text(paymentMethod) }
                DropdownMenu(expanded = paymentMethodExpanded, onDismissRequest = { paymentMethodExpanded = false }) {
                    listOf("کارت‌خوان (پوز)", "نقدی", "حواله").forEach { method ->
                        DropdownMenuItem(text = { Text(method) }, onClick = { paymentMethod = method; paymentMethodExpanded = false })
                    }
                }
            }
            JalaliDatePickerField(value = date, onValueChange = { date = it }, label = "تاریخ پرداخت")
            if (date.isNotBlank() && JalaliDate.normalize(date) == null) Text("قالب تاریخ معتبر نیست؛ نمونه: ۱۴۰۵/۰۹/۱۶", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(note, { note = it },
                label = { Text("توضیح؛ مثلاً بیعانه یا تسویه") }, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = {
                    val value = MoneyInput.parseNonNegative(amount)
                    if (value != null && value > 0 && date.isNotBlank()) {
                        onAddPayment(selectedOrder.id, value, JalaliDate.normalize(date) ?: return@Button, note.trim(), paymentMethod)
                        amount = ""; note = ""; paymentMethod = "نقدی"
                    }
                },
                enabled = MoneyInput.parseNonNegative(amount)?.let { it > 0 } == true && JalaliDate.normalize(date) != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text("ثبت پرداخت") }
            Text("سوابق پرداخت این سفارش", style = MaterialTheme.typography.titleMedium)
            payments.filter { it.orderId == selectedOrder.id }.forEach { payment ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("${"%,d".format(payment.amountToman)} تومان")
                            Text("${payment.paymentDateJalali} • ${payment.paymentMethod} • ${payment.note}", style = MaterialTheme.typography.bodySmall)
                        }
                        Row {
                            TextButton(onClick = {
                                val currentPaid = safeTomanTotal(payments.filter { it.orderId == selectedOrder.id }.map { it.amountToman })
                                val currentBalance = safeTomanSubtract(selectedOrder.wageToman, currentPaid)
                                val receiptHtml = buildString {
                                    append("<h1>رسید دریافت وجه</h1><h2>مزون مصطفوی</h2>")
                                    append("<p><b>شماره رسید:</b> ${payment.id}</p>")
                                    append("<p><b>شماره سفارش:</b> ${selectedOrder.id}</p>")
                                    append("<p><b>مشتری:</b> ${htmlEscape(customerName)}</p>")
                                    append("<p><b>عنوان سفارش:</b> ${htmlEscape(selectedOrder.title)}</p>")
                                    append("<p><b>تاریخ پرداخت:</b> ${htmlEscape(payment.paymentDateJalali)}</p>")
                                    append("<p><b>روش دریافت:</b> ${htmlEscape(payment.paymentMethod)}</p>")
                                    append("<h2>مبلغ دریافتی: ${"%,d".format(payment.amountToman)} تومان</h2>")
                                    append("<p><b>شرح پرداخت:</b> ${htmlEscape(payment.note.ifBlank { "—" })}</p>")
                                    append("<hr/><p>اجرت کل سفارش: ${"%,d".format(selectedOrder.wageToman)} تومان</p>")
                                    append("<p>مجموع پرداختی‌های ثبت‌شده: ${"%,d".format(currentPaid)} تومان</p>")
                                    append("<h3>مانده فعلی حساب: ${"%,d".format(currentBalance)} تومان</h3>")
                                    append("<p>این رسید بابت دریافت وجه صادر شده است. با سپاس — مزون مصطفوی</p>")
                                }
                                val web = WebView(context)
                                web.settings.defaultTextEncodingName = "UTF-8"
                                web.webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView, url: String?) {
                                        val pm = context.getSystemService(android.content.Context.PRINT_SERVICE) as PrintManager
                                        pm.print("رسید پرداخت ${payment.id}", view.createPrintDocumentAdapter("Payment-${payment.id}"), PrintAttributes.Builder().build())
                                    }
                                }
                                web.loadDataWithBaseURL(null, "<!doctype html><html lang='fa' dir='rtl'><meta charset='utf-8'><style>body{font-family:sans-serif;direction:rtl;text-align:right;line-height:2;margin:28px}h1,h2{text-align:center}p{border-bottom:1px dotted #aaa;padding:5px}</style><body>$receiptHtml</body></html>", "text/html", "UTF-8", null)
                            }) { Text("چاپ رسید") }
                            TextButton(onClick = {
                                val currentPaid = safeTomanTotal(payments.filter { it.orderId == selectedOrder.id }.map { it.amountToman })
                                val currentBalance = safeTomanSubtract(selectedOrder.wageToman, currentPaid)
                                val shareText = buildString {
                                    appendLine("رسید دریافت وجه — مزون مصطفوی")
                                    appendLine("شماره رسید: ${payment.id}")
                                    appendLine("شماره سفارش: ${selectedOrder.id}")
                                    appendLine("مشتری: $customerName")
                                    appendLine("سفارش: ${selectedOrder.title}")
                                    appendLine("تاریخ پرداخت: ${payment.paymentDateJalali}")
                                    appendLine("روش دریافت: ${payment.paymentMethod}")
                                    appendLine("مبلغ دریافتی: ${"%,d".format(payment.amountToman)} تومان")
                                    appendLine("شرح پرداخت: ${payment.note.ifBlank { "—" }}")
                                    appendLine("اجرت کل: ${"%,d".format(selectedOrder.wageToman)} تومان")
                                    appendLine("مجموع پرداختی: ${"%,d".format(currentPaid)} تومان")
                                    appendLine("مانده حساب: ${"%,d".format(currentBalance)} تومان")
                                    appendLine("با سپاس — مزون مصطفوی")
                                }
                                shareReceiptPdf(
                                    context,
                                    "رسید پرداخت شماره ${payment.id} - مزون مصطفوی",
                                    shareText
                                )
                            }) { Text("ارسال رسید") }
                            TextButton(onClick = {
                                editPaymentTarget = payment; editPaymentAmount = payment.amountToman.toString()
                                editPaymentDate = payment.paymentDateJalali; editPaymentNote = payment.note; editPaymentMethod = payment.paymentMethod
                            }) { Text("ویرایش") }
                            TextButton(onClick = { deletePaymentTarget = payment }) { Text("حذف") }
                        }
                    }
                }
            }
            Text("تاریخچه تغییرات مالی (شامل پرداخت‌های حذف‌شده)", style = MaterialTheme.typography.titleSmall)
            val orderAudit = paymentHistory.filter { it.orderId == selectedOrder.id }
            if (orderAudit.isEmpty()) Text("هنوز رویداد مالی ثبت نشده است.", style = MaterialTheme.typography.bodySmall)
            orderAudit.forEach { event ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${event.action} • ${java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.ROOT).format(java.util.Date(event.changedAtMillis))}")
                        if (event.oldAmountToman != null || event.newAmountToman != null) Text("مبلغ: ${event.oldAmountToman?.let { "%,d".format(it) } ?: "—"} ← ${event.newAmountToman?.let { "%,d".format(it) } ?: "—"} تومان")
                        if (event.oldPaymentDateJalali != null || event.newPaymentDateJalali != null) Text("تاریخ: ${event.oldPaymentDateJalali ?: "—"} ← ${event.newPaymentDateJalali ?: "—"}")
                        if (event.oldNote != null || event.newNote != null) Text("توضیحات قبلی: ${event.oldNote ?: "—"} | جدید: ${event.newNote ?: "—"}")
                    }
                }
            }
            Text("تاریخ پرداخت را وارد کن تا سابقه مالی مرتب بماند.", style = MaterialTheme.typography.bodySmall)
        } else {
            Text("برای ثبت پرداخت، ابتدا یک سفارش انتخاب کن.")
        }
    }
    editPaymentTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { editPaymentTarget = null },
            title = { Text("ویرایش پرداخت") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(editPaymentAmount, { editPaymentAmount = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text("مبلغ به تومان") })
                    val editedAmount = MoneyInput.parseNonNegative(editPaymentAmount)
                    val targetOrder = orders.firstOrNull { it.id == target.orderId }
                    val editPreview = if (targetOrder != null && editedAmount != null && editedAmount > 0L)
                        AccountCalculator.previewEditedPayment(targetOrder.wageToman, payments, target.id, editedAmount)
                    else null
                    editPreview?.let { result ->
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                            containerColor = if (result.overpaymentToman > 0L) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
                        )) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("مانده حساب پس از ویرایش: ${"%,d".format(result.balanceAfterPayment)} تومان")
                                when {
                                    result.overpaymentToman > 0L -> Text("هشدار: پس از این ویرایش، ${"%,d".format(result.overpaymentToman)} تومان اضافه‌پرداخت ثبت می‌شود.", color = MaterialTheme.colorScheme.onErrorContainer)
                                    result.isSettled -> Text("با این مبلغ، حساب سفارش تسویه می‌شود.")
                                    else -> Text("پس از ویرایش هنوز مبلغی از سفارش باقی می‌ماند.")
                                }
                            }
                        }
                    }
                    if (editPaymentAmount.isNotBlank() && editedAmount == null) Text("مبلغ معتبر نیست یا بیش از ظرفیت عددی است.", color = MaterialTheme.colorScheme.error)
                    JalaliDatePickerField(value = editPaymentDate, onValueChange = { editPaymentDate = it }, label = "تاریخ پرداخت")
                    Box {
                        OutlinedButton(onClick = { editPaymentMethodExpanded = true }, modifier = Modifier.fillMaxWidth()) { Text("روش دریافت: $editPaymentMethod") }
                        DropdownMenu(expanded = editPaymentMethodExpanded, onDismissRequest = { editPaymentMethodExpanded = false }) {
                            listOf("کارت‌خوان (پوز)", "نقدی", "حواله").forEach { method ->
                                DropdownMenuItem(text = { Text(method) }, onClick = { editPaymentMethod = method; editPaymentMethodExpanded = false })
                            }
                        }
                    }
                    OutlinedTextField(editPaymentNote, { editPaymentNote = it }, label = { Text("توضیحات") })
                    if (editPaymentDate.isNotBlank() && JalaliDate.normalize(editPaymentDate) == null) Text("قالب تاریخ معتبر نیست.", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton(enabled = MoneyInput.parseNonNegative(editPaymentAmount)?.let { it > 0L } == true && JalaliDate.normalize(editPaymentDate) != null, onClick = {
                onUpdatePayment(target.copy(amountToman = MoneyInput.parseNonNegative(editPaymentAmount)!!, paymentDateJalali = JalaliDate.normalize(editPaymentDate)!!, note = editPaymentNote.trim(), paymentMethod = editPaymentMethod))
                editPaymentTarget = null
            }) { Text("ذخیره تغییرات") } },
            dismissButton = { TextButton(onClick = { editPaymentTarget = null }) { Text("انصراف") } }
        )
    }
    deletePaymentTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deletePaymentTarget = null },
            title = { Text("حذف پرداخت") },
            text = { Text("پرداخت ${"%,d".format(target.amountToman)} تومان در تاریخ ${target.paymentDateJalali} حذف شود؟ این کار مانده حساب را تغییر می‌دهد.") },
            confirmButton = { TextButton(onClick = { onDeletePayment(target); deletePaymentTarget = null }) { Text("حذف قطعی") } },
            dismissButton = { TextButton(onClick = { deletePaymentTarget = null }) { Text("انصراف") } }
        )
    }
}


@Composable
private fun RepairScreen(
    customers: List<Customer>,
    repairs: List<RepairOrder>,
    staffMembers: List<StaffMember>,
    staffCommissions: List<StaffCommission>,
    repairPayments: List<RepairPayment>,
    repairPaymentHistory: List<RepairPaymentHistory>,
    repairExpenses: List<RepairExpense>,
    modifier: Modifier = Modifier,
    onAdd: (Long, String, String, String, Long, Long?, Double?) -> Unit,
    onStatus: (RepairOrder, String) -> Unit,
    onUpdate: (RepairOrder) -> Unit,
    onDelete: (RepairOrder) -> Unit,
    onAddRepairPayment: (Long, Long, String, String) -> Unit,
    onUpdateRepairPayment: (RepairPayment) -> Unit,
    onDeleteRepairPayment: (RepairPayment) -> Unit,
    onAddRepairExpense: (Long, String, Long, String, String) -> Unit,
    onDeleteRepairExpense: (RepairExpense) -> Unit
) {
    var customerId by remember { mutableStateOf<Long?>(null) }
    var customerMenu by remember { mutableStateOf(false) }
    var garment by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var due by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var repairStaffId by remember { mutableStateOf<Long?>(null) }
    var repairPercentText by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<RepairOrder?>(null) }
    var deleteTarget by remember { mutableStateOf<RepairOrder?>(null) }
    var showCompleted by remember { mutableStateOf(true) }
    var searchText by remember { mutableStateOf("") }
    var paymentTarget by remember { mutableStateOf<RepairOrder?>(null) }
    var expenseTarget by remember { mutableStateOf<RepairOrder?>(null) }
    val context = LocalContext.current
    val selectedCustomer = customers.firstOrNull { it.id == customerId }
    val visibleRepairs = repairs.filter { repair ->
        val customerName = customers.firstOrNull { it.id == repair.customerId }?.fullName.orEmpty()
        (showCompleted || repair.status != "تکمیل‌شده") &&
            (searchText.isBlank() || listOf(customerName, repair.garmentName, repair.repairDescription, repair.dueDateJalali).any { it.contains(searchText.trim(), ignoreCase = true) })
    }
    val totalValue = repairs.fold(0L) { total, item ->
        if (Long.MAX_VALUE - total < item.priceToman.coerceAtLeast(0L)) Long.MAX_VALUE else total + item.priceToman.coerceAtLeast(0L)
    }

    fun clearForm() {
        customerId = null
        garment = ""
        description = ""
        due = ""
        price = ""
        repairStaffId = null
        repairPercentText = ""
        editing = null
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("ثبت و مدیریت تعمیرات لباس", style = MaterialTheme.typography.titleLarge)
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("کل تعمیرات: ${repairs.size}")
                    Text("در انتظار انجام: ${repairs.count { it.status != "تکمیل‌شده" }}")
                }
                Column {
                    Text("ارزش اجرت‌ها")
                    Text("${"%,d".format(totalValue)} تومان", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Text(if (editing == null) "ثبت تعمیر جدید" else "ویرایش تعمیر شماره ${editing!!.id}", style = MaterialTheme.typography.titleMedium)
        Box {
            OutlinedButton(onClick = { customerMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text(selectedCustomer?.fullName ?: "انتخاب مشتری")
            }
            DropdownMenu(expanded = customerMenu, onDismissRequest = { customerMenu = false }) {
                customers.forEach { c -> DropdownMenuItem(text = { Text(c.fullName) }, onClick = { customerId = c.id; customerMenu = false }) }
            }
        }
        OutlinedTextField(garment, { garment = it }, label = { Text("نوع لباس؛ مثلاً شلوار یا مانتو") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(description, { description = it }, label = { Text("شرح تعمیر؛ مثلاً کوتاهی، تعویض زیپ") }, modifier = Modifier.fillMaxWidth())
        JalaliDatePickerField(value = due, onValueChange = { due = it }, label = "تاریخ تحویل")
        OutlinedTextField(price, { price = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text("اجرت تعمیر به تومان") }, modifier = Modifier.fillMaxWidth())
        Text("مسئول انجام تعمیر", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = repairStaffId == null, onClick = { repairStaffId = null; repairPercentText = "" }, label = { Text("خودم") })
            staffMembers.filter { it.isActive }.forEach { member ->
                FilterChip(selected = repairStaffId == member.id, onClick = { repairStaffId = member.id }, label = { Text(member.fullName) })
            }
        }
        if (repairStaffId != null) {
            OutlinedTextField(
                value = repairPercentText,
                onValueChange = { input -> repairPercentText = input.filter { it.isDigit() || it in "۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩" }.take(3) },
                label = { Text("درصد سهم چرخکار از اجرت تعمیر (۰ تا ۱۰۰)") },
                supportingText = {
                    val percent = MoneyInput.parseNonNegative(repairPercentText)?.toDouble()
                    val amount = percent?.takeIf { it <= 100.0 }?.let { kotlin.math.round((MoneyInput.parseNonNegative(price) ?: 0L) * it / 100.0).toLong() }
                    Text(if (amount != null) "سهم چرخکار: ${"%,d".format(amount)} تومان" else "درصدی بین ۰ تا ۱۰۰ وارد کن.")
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = customerId != null && garment.isNotBlank() && MoneyInput.parseNonNegative(price) != null &&
                    (repairStaffId == null || (MoneyInput.parseNonNegative(repairPercentText)?.let { it <= 100L } == true)),
                onClick = {
                    val amount = MoneyInput.parseNonNegative(price) ?: return@Button
                    val date = JalaliDate.normalize(due) ?: due.trim()
                    val current = editing
                    val percent = if (repairStaffId != null) MoneyInput.parseNonNegative(repairPercentText)?.toDouble() else null
                    if (current == null) onAdd(customerId!!, garment.trim(), description.trim(), date, amount, repairStaffId, percent)
                    else onUpdate(current.copy(customerId = customerId!!, garmentName = garment.trim(), repairDescription = description.trim(), dueDateJalali = date, priceToman = amount, sewingStaffId = repairStaffId, repairWorkerPercent = percent))
                    clearForm()
                }, modifier = Modifier.weight(1f)
            ) { Text(if (editing == null) "ثبت تعمیر" else "ذخیره ویرایش") }
            if (editing != null) OutlinedButton(onClick = { clearForm() }) { Text("لغو") }
        }
        HorizontalDivider()
        OutlinedTextField(
            value = searchText,
            onValueChange = { searchText = it },
            label = { Text("جست‌وجوی مشتری، لباس یا نوع تعمیر") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        var repairReportFrom by remember { mutableStateOf(JalaliDate.today().take(7) + "/01") }
        var repairReportTo by remember { mutableStateOf(JalaliDate.today()) }
        val repairFrom = JalaliDate.normalize(repairReportFrom).orEmpty()
        val repairTo = JalaliDate.normalize(repairReportTo).orEmpty()
        val repairReportValid = repairFrom.isNotBlank() && repairTo.isNotBlank() && repairFrom <= repairTo
        val periodRepairs = repairs.filter { repair ->
            val createdDate = JalaliDate.dateOf(repair.createdAt)
            repairReportValid && createdDate >= repairFrom && createdDate <= repairTo
        }
        // Ignore orphaned payment/expense rows so deleted or damaged repair references
        // cannot inflate totals or appear as blank repair lines in the exported report.
        val existingRepairIds = repairs.asSequence().map { it.id }.toHashSet()
        val periodRepairPayments = repairPayments.filter { payment ->
            val d = JalaliDate.normalize(payment.paymentDateJalali).orEmpty()
            payment.repairOrderId in existingRepairIds && repairReportValid && d >= repairFrom && d <= repairTo
        }
        val periodRepairExpenses = repairExpenses.filter { expense ->
            val d = JalaliDate.normalize(expense.expenseDateJalali).orEmpty()
            expense.repairOrderId in existingRepairIds && repairReportValid && d >= repairFrom && d <= repairTo
        }
        val repairWagesInPeriod = safeTomanTotal(periodRepairs.map { it.priceToman })
        val repairReceivedInPeriod = safeTomanTotal(periodRepairPayments.map { it.amountToman })
        val repairCostsInPeriod = safeTomanTotal(periodRepairExpenses.map { it.amountToman })
        val repairOutstanding = safeTomanTotal(repairs.map { repair ->
            val received = safeTomanTotal(repairPayments.filter { it.repairOrderId == repair.id }.map { it.amountToman })
            safeTomanSubtract(repair.priceToman, received).coerceAtLeast(0L)
        })
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("گزارش تعمیرات", style = MaterialTheme.typography.titleMedium)
                Text("تعداد و وضعیت تعمیرات بر اساس تاریخ ثبت در بازه انتخابی است؛ مانده حساب، مجموع بدهی همه تعمیرات را نشان می‌دهد.", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(repairReportFrom, { repairReportFrom = it }, modifier = Modifier.weight(1f), label = { Text("از تاریخ") }, singleLine = true)
                    OutlinedTextField(repairReportTo, { repairReportTo = it }, modifier = Modifier.weight(1f), label = { Text("تا تاریخ") }, singleLine = true)
                }
                if (!repairReportValid) Text("بازه تاریخ معتبر نیست؛ تاریخ‌ها را به قالب سال/ماه/روز وارد کن.", color = MaterialTheme.colorScheme.error)
                else {
                    ReportLine("تعداد تعمیرات ثبت‌شده در بازه", periodRepairs.size.toLong())
                    ReportLine("وضعیت فعلی: تکمیل‌شده", periodRepairs.count { it.status == "تکمیل‌شده" }.toLong())
                    ReportLine("وضعیت فعلی: در انتظار", periodRepairs.count { it.status != "تکمیل‌شده" }.toLong())
                    ReportLine("مجموع اجرت تعمیرات ثبت‌شده در بازه", repairWagesInPeriod)
                    ReportLine("دریافتی در بازه", repairReceivedInPeriod, emphasize = true)
                    ReportLine("هزینه تعمیرات در بازه", repairCostsInPeriod)
                    ReportLine("خالص دریافتی پس از هزینه در بازه", safeTomanSubtract(repairReceivedInPeriod, repairCostsInPeriod), emphasize = true)
                    ReportLine("مانده کل حساب تعمیرات", repairOutstanding)
                    Button(onClick = {
                        val reportText = buildString {
                            append("گزارش تعمیرات مزون مصطفوی\n")
                            append("بازه مالی: $repairFrom تا $repairTo\n\n")
                            append("تعداد تعمیرات ثبت‌شده در بازه: ${periodRepairs.size}\n")
                            append("وضعیت فعلی تکمیل‌شده: ${periodRepairs.count { it.status == "تکمیل‌شده" }}\n")
                            append("وضعیت فعلی در انتظار: ${periodRepairs.count { it.status != "تکمیل‌شده" }}\n")
       append("مجموع اجرت تعمیرات ثبت‌شده در بازه: ${"%,d".format(safeTomanTotal(periodRepairs.map { it.priceToman }))} تومان\n")
                            append("دریافتی بازه: ${"%,d".format(repairReceivedInPeriod)} تومان\n")
                            append("هزینه بازه: ${"%,d".format(repairCostsInPeriod)} تومان\n")
                            append("خالص بازه: ${"%,d".format(safeTomanSubtract(repairReceivedInPeriod, repairCostsInPeriod))} تومان\n")
                            append("مانده کل حساب تعمیرات: ${"%,d".format(repairOutstanding)} تومان\n\n")
                            append("جزئیات دریافت‌ها:\n")
                            periodRepairPayments.forEach { p ->
                                val repair = repairs.firstOrNull { it.id == p.repairOrderId }
                                val customer = customers.firstOrNull { it.id == repair?.customerId }
                                append("${p.paymentDateJalali} | ${customer?.fullName.orEmpty()} | ${repair?.garmentName.orEmpty()} | ${"%,d".format(p.amountToman)} تومان | ${p.note}\n")
                            }
                            append("\nجزئیات هزینه‌ها:\n")
                            periodRepairExpenses.forEach { e ->
                                val repair = repairs.firstOrNull { it.id == e.repairOrderId }
                                append("${e.expenseDateJalali} | ${e.title} | ${repair?.garmentName.orEmpty()} | ${"%,d".format(e.amountToman)} تومان | ${e.note}\n")
                            }
                        }
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "گزارش تعمیرات مزون مصطفوی")
                            putExtra(Intent.EXTRA_TEXT, reportText)
                        }
                        context.startActivity(Intent.createChooser(intent, "ارسال گزارش تعمیرات"))
                    }, modifier = Modifier.fillMaxWidth()) { Text("تهیه و ارسال گزارش تعمیرات") }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("فهرست تعمیرات (${visibleRepairs.size})", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { showCompleted = !showCompleted }) { Text(if (showCompleted) "فقط در انتظار" else "نمایش همه") }
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(visibleRepairs, key = { it.id }) { repair ->
                val name = customers.firstOrNull { it.id == repair.customerId }?.fullName ?: "مشتری حذف‌شده"
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$name — ${repair.garmentName}", style = MaterialTheme.typography.titleMedium)
                        Text("مسئول تعمیر: ${staffMembers.firstOrNull { it.id == repair.sewingStaffId }?.fullName ?: "خودم"}", style = MaterialTheme.typography.bodySmall)
                        if (repair.repairDescription.isNotBlank()) Text(repair.repairDescription)
                        val repairFinancials = RepairProfitCalculator.summarize(repair, repairPayments, repairExpenses)
                        val paid = repairFinancials.received
                        val balance = repairFinancials.balanceDue
                        val credit = repairFinancials.overpaid
                        Text("موعد: ${repair.dueDateJalali.ifBlank { "ثبت نشده" }} | اجرت: ${"%,d".format(repairFinancials.agreedPrice)} تومان")
                        Text("دریافتی: ${"%,d".format(paid)} تومان | مانده: ${"%,d".format(balance)} تومان" + if (credit > 0L) " | اضافه‌دریافتی: ${"%,d".format(credit)} تومان" else "")
                        val directCosts = repairFinancials.directCosts
                        val workerCommission = staffCommissions.filter { it.repairOrderId == repair.id }.fold(0L) { total, commission ->
                            val amount = commission.amountToman.coerceAtLeast(0L)
                            if (Long.MAX_VALUE - total < amount) Long.MAX_VALUE else total + amount
                        }
                        val estimatedProfit = runCatching {
                            Math.subtractExact(repairFinancials.estimatedProfit, workerCommission)
                        }.getOrDefault(Long.MIN_VALUE)
                        Text("هزینه مستقیم: ${"%,d".format(directCosts)} تومان • سهم چرخکار: ${"%,d".format(workerCommission)} تومان | سود برآوردی: ${"%,d".format(estimatedProfit)} تومان", style = MaterialTheme.typography.bodySmall)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("وضعیت: ${repair.status}")
                            TextButton(onClick = {
                                editing = repair
                                customerId = repair.customerId
                                garment = repair.garmentName
                                description = repair.repairDescription
                                due = repair.dueDateJalali
                                price = repair.priceToman.toString()
                                repairStaffId = repair.sewingStaffId
                                repairPercentText = repair.repairWorkerPercent?.toInt()?.toString() ?: ""
                            }) { Text("ویرایش") }
                            TextButton(onClick = { onStatus(repair, if (repair.status == "تکمیل‌شده") "ثبت‌شده" else "تکمیل‌شده") }) { Text(if (repair.status == "تکمیل‌شده") "بازگشایی" else "تکمیل شد") }
                            TextButton(onClick = { paymentTarget = repair }) { Text("پرداخت‌ها") }
                            TextButton(onClick = { expenseTarget = repair }) { Text("هزینه‌ها") }
                            TextButton(onClick = {
                                val customer = customers.firstOrNull { it.id == repair.customerId }
                                val paidNow = repairPayments.filter { it.repairOrderId == repair.id }.fold(0L) { total, p ->
                                    if (Long.MAX_VALUE - total < p.amountToman.coerceAtLeast(0L)) Long.MAX_VALUE else total + p.amountToman.coerceAtLeast(0L)
                                }
                                val remainingNow = safeTomanSubtract(repair.priceToman, paidNow).coerceAtLeast(0L)
                                val receipt = buildString {
                                    appendLine("مزون مصطفوی")
                                    appendLine("رسید تعمیر لباس")
                                    appendLine("شماره پیگیری: ${repair.id}")
                                    appendLine("مشتری: ${customer?.fullName ?: "مشتری نامشخص"}")
                                    if (!customer?.phone.isNullOrBlank()) appendLine("تلفن: ${customer?.phone}")
                                    appendLine("لباس: ${repair.garmentName}")
                                    appendLine("شرح تعمیر: ${repair.repairDescription.ifBlank { "—" }}")
                                    appendLine("موعد تحویل: ${repair.dueDateJalali.ifBlank { "تعیین نشده" }}")
                                    appendLine("اجرت: ${"%,d".format(repair.priceToman)} تومان")
                                    appendLine("دریافتی: ${"%,d".format(paidNow)} تومان")
                                    appendLine("مانده: ${"%,d".format(remainingNow)} تومان")
                                    appendLine("وضعیت: ${repair.status}")
                                    appendLine("با سپاس — مزون مصطفوی")
                                }
                                shareReceiptPdf(
                                    context,
                                    "رسید تعمیر شماره ${repair.id} - مزون مصطفوی",
                                    receipt
                                )
                            }) { Text("رسید") }
                            TextButton(onClick = { deleteTarget = repair }) { Text("حذف") }
                        }
                    }
                }
            }
        }
    }
    paymentTarget?.let { target ->
        RepairPaymentDialog(
            repair = target,
            payments = repairPayments.filter { it.repairOrderId == target.id },
            history = repairPaymentHistory.filter { it.repairOrderId == target.id },
            onDismiss = { paymentTarget = null },
            onAdd = onAddRepairPayment,
            onUpdate = onUpdateRepairPayment,
            onDelete = onDeleteRepairPayment
        )
    }
    expenseTarget?.let { target ->
        RepairExpenseDialog(
            repair = target,
            expenses = repairExpenses.filter { it.repairOrderId == target.id },
            onDismiss = { expenseTarget = null },
            onAdd = onAddRepairExpense,
            onDelete = onDeleteRepairExpense
        )
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("حذف تعمیر") },
            text = { Text("تعمیر «${target.garmentName}» حذف شود؟ این عملیات قابل بازگشت نیست.") },
            confirmButton = { TextButton(onClick = { onDelete(target); if (editing?.id == target.id) clearForm(); deleteTarget = null }) { Text("حذف قطعی") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("انصراف") } }
        )
    }
}

@Composable
private fun RepairExpenseDialog(
    repair: RepairOrder,
    expenses: List<RepairExpense>,
    onDismiss: () -> Unit,
    onAdd: (Long, String, Long, String, String) -> Unit,
    onDelete: (RepairExpense) -> Unit
) {
    var title by remember(repair.id) { mutableStateOf("") }
    var amount by remember(repair.id) { mutableStateOf("") }
    var date by remember(repair.id) { mutableStateOf(JalaliDate.today()) }
    var note by remember(repair.id) { mutableStateOf("") }
    val total = expenses.fold(0L) { sum, item -> if (Long.MAX_VALUE - sum < item.amountToman.coerceAtLeast(0L)) Long.MAX_VALUE else sum + item.amountToman.coerceAtLeast(0L) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("هزینه‌های تعمیر شماره ${repair.id}") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("مجموع هزینه مستقیم: ${"%,d".format(total)} تومان")
                OutlinedTextField(title, { title = it }, label = { Text("عنوان هزینه؛ مثلاً زیپ یا دکمه") }, singleLine = true)
                OutlinedTextField(amount, { amount = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text("مبلغ به تومان") }, singleLine = true)
                JalaliDatePickerField(value = date, onValueChange = { date = it }, label = "تاریخ هزینه")
                OutlinedTextField(note, { note = it }, label = { Text("توضیحات") })
                Button(enabled = title.isNotBlank() && MoneyInput.parseNonNegative(amount)?.let { it > 0L } == true, onClick = {
                    val parsed = MoneyInput.parseNonNegative(amount) ?: return@Button
                    onAdd(repair.id, title.trim(), parsed, JalaliDate.normalize(date) ?: date.trim(), note.trim())
                    title = ""; amount = ""; note = ""; date = JalaliDate.today()
                }, modifier = Modifier.fillMaxWidth()) { Text("ثبت هزینه") }
                HorizontalDivider()
                if (expenses.isEmpty()) Text("هنوز هزینه‌ای برای این تعمیر ثبت نشده است.")
                expenses.forEach { expense ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(expense.title)
                            Text("${expense.expenseDateJalali} • ${"%,d".format(expense.amountToman)} تومان", style = MaterialTheme.typography.bodySmall)
                            if (expense.note.isNotBlank()) Text(expense.note, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { onDelete(expense) }) { Text("حذف") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("بستن") } }
    )
}

@Composable
private fun RepairPaymentDialog(
    repair: RepairOrder,
    payments: List<RepairPayment>,
    history: List<RepairPaymentHistory>,
    onDismiss: () -> Unit,
    onAdd: (Long, Long, String, String) -> Unit,
    onUpdate: (RepairPayment) -> Unit,
    onDelete: (RepairPayment) -> Unit
) {
    var amount by remember(repair.id) { mutableStateOf("") }
    var date by remember(repair.id) { mutableStateOf(JalaliDate.today()) }
    var note by remember(repair.id) { mutableStateOf("") }
    var editing by remember { mutableStateOf<RepairPayment?>(null) }
    var deleteTarget by remember { mutableStateOf<RepairPayment?>(null) }
    val paid = payments.fold(0L) { total, p -> if (Long.MAX_VALUE - total < p.amountToman.coerceAtLeast(0L)) Long.MAX_VALUE else total + p.amountToman.coerceAtLeast(0L) }
    val balance = safeTomanSubtract(repair.priceToman, paid).coerceAtLeast(0L)
    val credit = safeTomanSubtract(paid, repair.priceToman).coerceAtLeast(0L)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("پرداخت‌های تعمیر — ${repair.garmentName}") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("اجرت: ${"%,d".format(repair.priceToman)} | دریافتی: ${"%,d".format(paid)} | مانده: ${"%,d".format(balance)} تومان" + if (credit > 0L) " | اضافه‌دریافتی: ${"%,d".format(credit)} تومان" else "")
                OutlinedTextField(amount, { amount = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text("مبلغ پرداختی (تومان)") }, modifier = Modifier.fillMaxWidth())
                JalaliDatePickerField(value = date, onValueChange = { date = it }, label = "تاریخ پرداخت")
                OutlinedTextField(note, { note = it }, label = { Text("توضیحات") }, modifier = Modifier.fillMaxWidth())
                Button(enabled = MoneyInput.parseNonNegative(amount)?.let { it > 0L } == true, onClick = {
                    val value = MoneyInput.parseNonNegative(amount) ?: return@Button
                    val normalized = JalaliDate.normalize(date) ?: date.trim()
                    val current = editing
                    if (current == null) onAdd(repair.id, value, normalized, note.trim())
                    else onUpdate(current.copy(amountToman = value, paymentDateJalali = normalized, note = note.trim()))
                    amount = ""; date = JalaliDate.today(); note = ""; editing = null
                }, modifier = Modifier.fillMaxWidth()) { Text(if (editing == null) "ثبت پرداخت" else "ذخیره ویرایش پرداخت") }
                if (editing != null) TextButton(onClick = { editing = null; amount = ""; note = ""; date = JalaliDate.today() }) { Text("لغو ویرایش") }
                HorizontalDivider()
                Text("فهرست پرداخت‌ها", style = MaterialTheme.typography.titleSmall)
                payments.forEach { payment ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp)) {
                            Text("${"%,d".format(payment.amountToman)} تومان — ${payment.paymentDateJalali}")
                            if (payment.note.isNotBlank()) Text(payment.note)
                            Row {
                                TextButton(onClick = { editing = payment; amount = payment.amountToman.toString(); date = payment.paymentDateJalali; note = payment.note }) { Text("ویرایش") }
                                TextButton(onClick = { deleteTarget = payment }) { Text("حذف") }
                            }
                        }
                    }
                }
                if (history.isNotEmpty()) {
                    HorizontalDivider()
                    Text("تاریخچه پرداخت‌ها", style = MaterialTheme.typography.titleSmall)
                    history.take(30).forEach { event ->
                        val amountText = when (event.action) {
                            "ثبت اولیه" -> "مبلغ ${"%,d".format(event.newAmountToman ?: 0)} تومان"
                            "حذف" -> "مبلغ حذف‌شده ${"%,d".format(event.oldAmountToman ?: 0)} تومان"
                            else -> "${"%,d".format(event.oldAmountToman ?: 0)} ← ${"%,d".format(event.newAmountToman ?: 0)} تومان"
                        }
                        Text("${event.action}: $amountText | تاریخ: ${event.newPaymentDateJalali ?: event.oldPaymentDateJalali ?: "بدون تاریخ"}", style = MaterialTheme.typography.bodySmall)
                        if (event.action == "ویرایش" && event.oldPaymentDateJalali != event.newPaymentDateJalali) Text("تغییر تاریخ: ${event.oldPaymentDateJalali} ← ${event.newPaymentDateJalali}", style = MaterialTheme.typography.bodySmall)
                        if (event.action == "ویرایش" && event.oldNote != event.newNote) Text("توضیح قبلی: ${event.oldNote.orEmpty()} | توضیح جدید: ${event.newNote.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                        if (event.action == "ثبت اولیه" && !event.newNote.isNullOrBlank()) Text("توضیح: ${event.newNote}", style = MaterialTheme.typography.bodySmall)
                        if (event.action == "حذف" && !event.oldNote.isNullOrBlank()) Text("توضیح حذف‌شده: ${event.oldNote}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("بستن") } }
    )
    deleteTarget?.let { target ->
        AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text("حذف پرداخت") },
            text = { Text("این پرداخت حذف شود؟ سابقه مالی آن حفظ خواهد شد.") },
            confirmButton = { TextButton(onClick = { onDelete(target); deleteTarget = null }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("انصراف") } })
    }
}

@Composable
private fun GarmentWorkflowScreen(
    orders: List<SewingOrder>,
    customers: List<Customer>,
    garments: List<Garment>,
    corrections: List<GarmentCorrection>,
    stageChecks: List<GarmentStageCheck>,
    staffMembers: List<StaffMember>,
    modifier: Modifier = Modifier,
    onAdd: (Long, String, String, String, Long) -> Unit,
    onStageChange: (Garment, String) -> Unit,
    onStageCheck: (Garment, String, Boolean) -> Unit,
    onUpdateGarment: (Garment) -> Unit,
    onDeleteGarment: (Garment) -> Unit,
    onAddCorrection: (GarmentCorrection) -> Unit,
    onUpdateCorrection: (GarmentCorrection) -> Unit,
    onDeleteCorrection: (GarmentCorrection) -> Unit
) {
    val stages = GarmentWorkflowStages.ordered
    var customerSearch by remember { mutableStateOf("") }
    var selectedCustomerId by remember { mutableStateOf<Long?>(null) }
    var dateFrom by remember { mutableStateOf("") }
    var dateTo by remember { mutableStateOf("") }
    var selectedStage by remember { mutableStateOf<String?>(null) }
    var selectedGarmentId by remember { mutableStateOf<Long?>(null) }
    var sewingAssignmentTarget by remember { mutableStateOf<Garment?>(null) }
    var sewingAssignmentPercentText by remember { mutableStateOf("") }
    var sewingAssignmentStages by remember { mutableStateOf<Map<Long, Set<String>>>(emptyMap()) }
    var sewingAssignmentAmounts by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var sewingAssignmentPercents by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }

    var stageMenus by remember { mutableStateOf(setOf<Long>()) }
    var deleteGarmentTarget by remember { mutableStateOf<Garment?>(null) }
    var editGarmentTarget by remember { mutableStateOf<Garment?>(null) }
    var editGarmentName by remember { mutableStateOf("") }
    var editFabric by remember { mutableStateOf("") }
    var editDetails by remember { mutableStateOf("") }
    var editGarmentWage by remember { mutableStateOf("") }
    var editGarmentDueDate by remember { mutableStateOf("") }
    var editCuttingDate by remember { mutableStateOf("") }
    var editFirstFittingDate by remember { mutableStateOf("") }
    var editSecondFittingDate by remember { mutableStateOf("") }
    var editThirdFittingDate by remember { mutableStateOf("") }
    var editGarmentPhoto by remember { mutableStateOf<String?>(null) }
    var pendingEditGarmentPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var correctionTarget by remember { mutableStateOf<Garment?>(null) }
    var editingCorrection by remember { mutableStateOf<GarmentCorrection?>(null) }
    var correctionTitle by remember { mutableStateOf("") }
    var correctionDescription by remember { mutableStateOf("") }
    var correctionStage by remember { mutableStateOf("پرو اول") }
    var correctionDate by remember { mutableStateOf(JalaliDate.today()) }
    var correctionBeforePhoto by remember { mutableStateOf<String?>(null) }
    var correctionAfterPhoto by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var pendingBeforeCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingAfterCameraUri by remember { mutableStateOf<Uri?>(null) }
    val beforePhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            correctionBeforePhoto = uri.toString()
        }
    }
    val afterPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            correctionAfterPhoto = uri.toString()
        }
    }
    val beforeCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        if (saved) correctionBeforePhoto = pendingBeforeCameraUri?.toString()
    }
    val afterCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        if (saved) correctionAfterPhoto = pendingAfterCameraUri?.toString()
    }
    val editGarmentPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }; editGarmentPhoto = uri.toString() }
    }
    val editGarmentPhotoCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        if (saved) editGarmentPhoto = pendingEditGarmentPhotoUri?.toString()
    }
    var correctionDeleteTarget by remember { mutableStateOf<GarmentCorrection?>(null) }

    val normalizedFrom = dateFrom.takeIf { it.isNotBlank() }?.let { JalaliDate.normalize(it) }
    val normalizedTo = dateTo.takeIf { it.isNotBlank() }?.let { JalaliDate.normalize(it) }
    val today = JalaliDate.today()
    val useDailyDefaultView = customerSearch.isBlank() && selectedCustomerId == null &&
        dateFrom.isBlank() && dateTo.isBlank() && selectedStage == null
    val customerOrders = orders.filter { order ->
        (selectedCustomerId == null || order.customerId == selectedCustomerId) &&
            (normalizedFrom == null || JalaliDate.dateOf(order.createdAt) >= normalizedFrom) &&
            (normalizedTo == null || JalaliDate.dateOf(order.createdAt) <= normalizedTo)
    }
    val scopedOrderIds = customerOrders.map { it.id }.toSet()
    val scopedGarments = garments.filter { garment ->
        if (garment.orderId !in scopedOrderIds) return@filter false
        if (!useDailyDefaultView) return@filter true
        val order = customerOrders.firstOrNull { it.id == garment.orderId }
        val plannedForToday = listOf(
            garment.cuttingDateJalali,
            garment.firstFittingDateJalali,
            garment.secondFittingDateJalali,
            garment.thirdFittingDateJalali,
            garment.dueDateJalali.ifBlank { order?.dueDateJalali.orEmpty() }
        ).any { JalaliDate.normalize(it) == today }
        val completedToday = stageChecks.any { check ->
            check.garmentId == garment.id && check.isCompleted &&
                check.completedAtMillis?.let { JalaliDate.dateOf(it) == today } == true
        }
        plannedForToday || completedToday
    }
    val selectedCustomer = customers.firstOrNull { it.id == selectedCustomerId }
    val matchingCustomers = if (customerSearch.isBlank()) emptyList() else {
        val query = customerSearch.trim()
        val digits = query.filter(Char::isDigit)
        customers.filter { customer ->
            customer.fullName.contains(query, ignoreCase = true) ||
                (digits.isNotBlank() && customer.phone.filter(Char::isDigit).contains(digits))
        }.take(30)
    }
    val selectedGarment = scopedGarments.firstOrNull { it.id == selectedGarmentId }
        ?: garments.firstOrNull { it.id == selectedGarmentId }
    val selectedGarmentOrder = selectedGarment?.let { garment -> orders.firstOrNull { it.id == garment.orderId } }
    val selectedGarmentCustomer = selectedGarmentOrder?.let { order -> customers.firstOrNull { it.id == order.customerId } }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("پیگیری مراحل سفارش‌ها", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = customerSearch,
            onValueChange = { customerSearch = it; selectedCustomerId = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("جست‌وجوی مشتری با نام یا شماره تلفن") },
            placeholder = { Text("برای همه سفارش‌ها خالی بگذارید") },
            singleLine = true,
            trailingIcon = {
                if (customerSearch.isNotBlank() || selectedCustomerId != null) {
                    TextButton(onClick = { customerSearch = ""; selectedCustomerId = null }) { Text("همه مشتریان") }
                }
            }
        )
        if (customerSearch.isNotBlank() && selectedCustomerId == null) {
            Card(Modifier.fillMaxWidth()) {
                if (matchingCustomers.isEmpty()) {
                    Text("مشتری‌ای با این نام یا شماره پیدا نشد.", Modifier.padding(12.dp))
                } else {
                    Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        matchingCustomers.forEach { customer ->
                            TextButton(
                                onClick = {
                                    selectedCustomerId = customer.id
                                    customerSearch = customer.fullName
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(customer.fullName, style = MaterialTheme.typography.titleMedium)
                                    if (customer.phone.isNotBlank()) Text(customer.phone, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (customer != matchingCustomers.last()) HorizontalDivider()
                        }
                    }
                }
            }
        }
        if (selectedCustomer != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("گزارش مشتری: ${selectedCustomer.fullName}", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { selectedCustomerId = null; customerSearch = "" }) { Text("حذف فیلتر") }
            }
        }
        Text("فیلتر بازه زمانی بر اساس تاریخ ثبت سفارش", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                JalaliDatePickerField(value = dateFrom, onValueChange = { dateFrom = it }, label = "از تاریخ")
            }
            Column(Modifier.weight(1f)) {
                JalaliDatePickerField(value = dateTo, onValueChange = { dateTo = it }, label = "تا تاریخ")
            }
        }
        if ((dateFrom.isNotBlank() && normalizedFrom == null) || (dateTo.isNotBlank() && normalizedTo == null)) {
            Text("تاریخ واردشده معتبر نیست.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (dateFrom.isNotBlank() && dateTo.isNotBlank() && normalizedFrom != null && normalizedTo != null && normalizedFrom > normalizedTo) {
            Text("تاریخ شروع نباید بعد از تاریخ پایان باشد.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (dateFrom.isNotBlank() || dateTo.isNotBlank()) {
            TextButton(onClick = { dateFrom = ""; dateTo = "" }) { Text("پاک‌کردن بازه زمانی") }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (selectedCustomer == null) "خلاصه همه سفارش‌ها" else "خلاصه سفارش‌های مشتری")
                Text("سفارش‌ها: ${customerOrders.size}    لباس‌ها: ${scopedGarments.size}", style = MaterialTheme.typography.titleMedium)
                Text("در جریان: ${scopedGarments.count { !GarmentWorkflowStages.isDelivered(it.stage) }}    تحویل‌شده: ${scopedGarments.count { GarmentWorkflowStages.isDelivered(it.stage) }}")
            }
        }
        Text("تعداد لباس‌ها در هر مرحله", style = MaterialTheme.typography.titleMedium)
        stages.chunked(2).forEach { stageRow ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                stageRow.forEach { stage ->
                    val count = scopedGarments.count { GarmentWorkflowStages.indexOf(it.stage) == GarmentWorkflowStages.indexOf(stage) }
                    Card(Modifier.weight(1f)) {
                        TextButton(
                            onClick = { selectedStage = if (selectedStage == stage) null else stage },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(stage, style = MaterialTheme.typography.bodyMedium)
                                Text(count.toString(), style = MaterialTheme.typography.headlineSmall, color = if (selectedStage == stage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                if (stageRow.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(selectedStage?.let { "لباس‌های مرحله: $it" } ?: "همه لباس‌های سفارش‌های انتخاب‌شده", style = MaterialTheme.typography.titleMedium)
            if (selectedStage != null) TextButton(onClick = { selectedStage = null }) { Text("نمایش همه") }
        }
        val visibleGarments = scopedGarments.filter { garment ->
            selectedStage?.let { stage ->
                GarmentWorkflowStages.indexOf(garment.stage) == GarmentWorkflowStages.indexOf(stage)
            } ?: true
        }
        if (visibleGarments.isEmpty()) {
            Text("در این بازه و با این فیلتر، لباسی پیدا نشد.")
        } else {
            visibleGarments.groupBy { it.orderId }.forEach { (orderId, orderGarments) ->
                val order = customerOrders.firstOrNull { it.id == orderId } ?: orders.firstOrNull { it.id == orderId }
                val customer = order?.let { o -> customers.firstOrNull { it.id == o.customerId } }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(customer?.fullName ?: "مشتری", style = MaterialTheme.typography.titleMedium)
                        Text(order?.title.orEmpty(), style = MaterialTheme.typography.bodySmall)
                        orderGarments.forEach { garment ->
                            HorizontalDivider()
                            TextButton(onClick = { selectedGarmentId = garment.id }, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(garment.garmentName, style = MaterialTheme.typography.titleMedium)
                                    Text("مرحله فعلی: ${garment.stage}", style = MaterialTheme.typography.bodySmall)
                                    if (garment.fabric.isNotBlank()) Text("پارچه: ${garment.fabric}", style = MaterialTheme.typography.bodySmall)
                                    if (!garment.photoUri.isNullOrBlank()) {
                                        PhotoEvidence(garment.photoUri, "عکس مدل لباس")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (selectedGarment != null) {
        val garment = selectedGarment
        val garmentNotes = corrections.filter { it.garmentId == garment.id }.sortedByDescending { it.correctionDateJalali }
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { selectedGarmentId = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("پرونده لباس", style = MaterialTheme.typography.headlineSmall)
                        TextButton(onClick = { selectedGarmentId = null }) { Text("بازگشت") }
                    }
                    Text("مشتری: ${selectedGarmentCustomer?.fullName.orEmpty()}", style = MaterialTheme.typography.titleMedium)
                    Text("سفارش: ${selectedGarmentOrder?.title.orEmpty()}", style = MaterialTheme.typography.bodyMedium)
                    Text(garment.garmentName, style = MaterialTheme.typography.titleLarge)
                    if (!garment.photoUri.isNullOrBlank()) {
                        PhotoEvidence(garment.photoUri, "عکس مدل لباس", width = 240.dp, height = 220.dp)
                    }
                    if (garment.fabric.isNotBlank()) Text("پارچه: ${garment.fabric}")
                    if (garment.details.isNotBlank()) Text("توضیحات: ${garment.details}")
                    Text("اجرت: ${"%,d".format(garment.wageToman)} تومان")
                    Text("علامت‌گذاری مراحل لباس", style = MaterialTheme.typography.titleMedium)
                    stages.forEach { milestone ->
                        val checked = stageChecks.any { it.garmentId == garment.id && it.stage == milestone && it.isCompleted }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = checked, onCheckedChange = { onStageCheck(garment, milestone, it) })
                            Text(milestone, modifier = Modifier.weight(1f))
                        }
                    }
                    val cuttingCompleted = stageChecks.any { it.garmentId == garment.id && it.stage == "برش پارچه" && it.isCompleted }
                    val savedAssignments = readGarmentWorkerAssignments(garment.sewingAssignmentsJson)
                    val assignedStaff = staffMembers.firstOrNull { it.id == garment.sewingAssignedStaffId }
                    HorizontalDivider()
                    Text("مسئولان مراحل دوخت", style = MaterialTheme.typography.titleMedium)
                    if (savedAssignments.isNotEmpty()) {
                        savedAssignments.forEach { assignment ->
                            val workerName = staffMembers.firstOrNull { it.id == assignment.staffId }?.fullName ?: "خیاط حذف‌شده"
                            Text("$workerName: ${assignment.stages.joinToString("، ")}")
                            if (assignment.percent.isNotBlank() || assignment.amountToman.isNotBlank()) {
                                Text(listOfNotNull(
                                    assignment.percent.takeIf { it.isNotBlank() }?.let { "درصد: $it" },
                                    assignment.amountToman.takeIf { it.isNotBlank() }?.let { "مبلغ: $it تومان" }
                                ).joinToString(" • "), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    } else if (garment.sewingAssignedToSelf) {
                        Text("مسئول دوخت قبلی: خودم")
                    } else if (assignedStaff != null) {
                        Text("مسئول دوخت قبلی: ${assignedStaff.fullName}")
                    } else {
                        Text("برای این لباس هنوز خیاطی تعیین نشده است.")
                    }
                    OutlinedButton(onClick = {
                        val existing = readGarmentWorkerAssignments(garment.sewingAssignmentsJson)
                        sewingAssignmentStages = existing.associate { it.staffId to it.stages.toSet() }
                        sewingAssignmentAmounts = existing.associate { it.staffId to it.amountToman }
                        sewingAssignmentPercents = existing.associate { it.staffId to it.percent }
                        sewingAssignmentTarget = garment
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("تعیین خیاط و مراحل کاری")
                    }
                    HorizontalDivider()
                    Text("توضیحات و اصلاحات (${garmentNotes.size})", style = MaterialTheme.typography.titleMedium)
                    garmentNotes.forEach { note ->
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${note.fittingStage} • ${note.correctionDateJalali}", style = MaterialTheme.typography.labelMedium)
                                Text(note.title, fontWeight = FontWeight.SemiBold)
                                Text(note.description)
                                if (!note.beforePhotoUri.isNullOrBlank() || !note.afterPhotoUri.isNullOrBlank()) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        note.beforePhotoUri?.let { PhotoEvidence(it, "قبل اصلاح") }
                                        note.afterPhotoUri?.let { PhotoEvidence(it, "بعد اصلاح") }
                                    }
                                }
                                Row {
                                    TextButton(onClick = {
                                        editingCorrection = note
                                        correctionTitle = note.title
                                        correctionDescription = note.description
                                        correctionStage = note.fittingStage
                                        correctionDate = note.correctionDateJalali
                                        correctionBeforePhoto = note.beforePhotoUri
                                        correctionAfterPhoto = note.afterPhotoUri
                                    }) { Text("ویرایش") }
                                    TextButton(onClick = { correctionDeleteTarget = note }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            correctionTarget = garment
                            editingCorrection = null
                            correctionTitle = ""
                            correctionDescription = ""
                            correctionStage = when (garment.stage) {
                                GarmentWorkflowStages.SECOND_FITTING -> "پرو دوم"
                                GarmentWorkflowStages.THIRD_FITTING -> "پرو سوم"
                                else -> "پرو اول"
                            }
                            correctionDate = JalaliDate.today()
                            correctionBeforePhoto = null
                            correctionAfterPhoto = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("+ ثبت توضیحات و اصلاحات این لباس") }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                editGarmentTarget = garment
                                editGarmentName = garment.garmentName
                                editFabric = garment.fabric
                                editDetails = garment.details
                                editGarmentWage = garment.wageToman.toString()
                                editGarmentDueDate = garment.dueDateJalali
                                editGarmentPhoto = garment.photoUri
                                editCuttingDate = garment.cuttingDateJalali
                                editFirstFittingDate = garment.firstFittingDateJalali
                                editSecondFittingDate = garment.secondFittingDateJalali
                                editThirdFittingDate = garment.thirdFittingDateJalali
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("ویرایش مشخصات لباس") }
                        OutlinedButton(onClick = { deleteGarmentTarget = garment }, modifier = Modifier.weight(1f)) { Text("حذف لباس") }
                    }
                }
            }
        }
    }
    val activeCorrectionTarget = correctionTarget ?: editingCorrection?.let { note -> garments.firstOrNull { it.id == note.garmentId } }
    if (activeCorrectionTarget != null) {
        val isEditing = editingCorrection != null
        AlertDialog(
            onDismissRequest = { correctionTarget = null; editingCorrection = null; correctionBeforePhoto = null; correctionAfterPhoto = null },
            title = { Text(if (isEditing) "ویرایش اصلاح لباس" else "ثبت توضیحات و اصلاحات — ${activeCorrectionTarget.garmentName}") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(correctionTitle, { correctionTitle = it }, label = { Text("عنوان اصلاح؛ مثلاً کوتاه کردن آستین") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(correctionDescription, { correctionDescription = it }, label = { Text("شرح کار و تغییر انجام‌شده") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                    Text("مرحله پرو", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("پرو اول", "پرو دوم", "اصلاح نهایی").forEach { stage -> FilterChip(selected = correctionStage == stage, onClick = { correctionStage = stage }, label = { Text(stage) }) }
                    }
                    JalaliDatePickerField(value = correctionDate, onValueChange = { correctionDate = it }, label = "تاریخ اصلاح")
                    Text("عکس‌های قبل و بعد از اصلاح", style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { beforePhotoPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f)) { Text("گالری عکس قبل") }
                        OutlinedButton(onClick = {
                            runCatching { createPhotoCaptureUri(context, "correction_before_") }
                                .onSuccess { uri -> pendingBeforeCameraUri = uri; beforeCamera.launch(uri) }
                        }, modifier = Modifier.weight(1f)) { Text("دوربین قبل") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { afterPhotoPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f)) { Text("گالری عکس بعد") }
                        OutlinedButton(onClick = {
                            runCatching { createPhotoCaptureUri(context, "correction_after_") }
                                .onSuccess { uri -> pendingAfterCameraUri = uri; afterCamera.launch(uri) }
                        }, modifier = Modifier.weight(1f)) { Text("دوربین بعد") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        correctionBeforePhoto?.let { PhotoEvidence(it, "قبل", width = 112.dp, height = 120.dp) }
                        correctionAfterPhoto?.let { PhotoEvidence(it, "بعد", width = 112.dp, height = 120.dp) }
                    }
                    if (correctionBeforePhoto != null) TextButton(onClick = { correctionBeforePhoto = null }) { Text("حذف عکس قبل") }
                    if (correctionAfterPhoto != null) TextButton(onClick = { correctionAfterPhoto = null }) { Text("حذف عکس بعد") }
                }
            },
            confirmButton = {
                TextButton(enabled = correctionTitle.isNotBlank() && correctionDescription.isNotBlank() && JalaliDate.normalize(correctionDate) != null, onClick = {
                    val normalized = JalaliDate.normalize(correctionDate)!!
                    if (isEditing) {
                        onUpdateCorrection(editingCorrection!!.copy(fittingStage = correctionStage, title = correctionTitle.trim(), description = correctionDescription.trim(), correctionDateJalali = normalized, beforePhotoUri = correctionBeforePhoto, afterPhotoUri = correctionAfterPhoto))
                    } else {
                        onAddCorrection(GarmentCorrection(garmentId = activeCorrectionTarget.id, fittingStage = correctionStage, title = correctionTitle.trim(), description = correctionDescription.trim(), correctionDateJalali = normalized, beforePhotoUri = correctionBeforePhoto, afterPhotoUri = correctionAfterPhoto))
                    }
                    correctionTarget = null; editingCorrection = null; correctionBeforePhoto = null; correctionAfterPhoto = null
                }) { Text("ذخیره") }
            },
            dismissButton = { TextButton(onClick = { correctionTarget = null; editingCorrection = null; correctionBeforePhoto = null; correctionAfterPhoto = null }) { Text("انصراف") } }
        )
    }
    correctionDeleteTarget?.let { target ->
        AlertDialog(onDismissRequest = { correctionDeleteTarget = null }, title = { Text("حذف اصلاح؟") }, text = { Text("«${target.title}» از سوابق اصلاحات این لباس حذف شود؟") }, confirmButton = { TextButton(onClick = { onDeleteCorrection(target); correctionDeleteTarget = null }) { Text("حذف") } }, dismissButton = { TextButton(onClick = { correctionDeleteTarget = null }) { Text("انصراف") } })
    }

    sewingAssignmentTarget?.let { target ->
        val activeWorkers = staffMembers.filter { it.isActive || it.id in sewingAssignmentStages.keys }
        AlertDialog(
            onDismissRequest = { sewingAssignmentTarget = null },
            title = { Text("تعیین خیاط و مراحل کاری") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("لباس: ${target.garmentName}")
                    Text("برای هر خیاط، یک یا چند مرحله را انتخاب کن. درصد و مبلغ اجباری نیست و مقدار پیش‌فرضی هم ثبت نمی‌شود.", style = MaterialTheme.typography.bodySmall)
                    activeWorkers.forEach { member ->
                        val selectedStages = sewingAssignmentStages[member.id].orEmpty()
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = member.id in sewingAssignmentStages,
                                        onCheckedChange = { checked ->
                                            sewingAssignmentStages = if (checked) {
                                                sewingAssignmentStages + (member.id to selectedStages)
                                            } else {
                                                sewingAssignmentStages - member.id
                                            }
                                        }
                                    )
                                    Text(member.fullName, fontWeight = FontWeight.SemiBold)
                                }
                                if (member.id in sewingAssignmentStages) {
                                    garmentWorkerStages.forEach { stageName ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(
                                                checked = stageName in selectedStages,
                                                onCheckedChange = { checked ->
                                                    val updated = if (checked) selectedStages + stageName else selectedStages - stageName
                                                    sewingAssignmentStages = if (updated.isEmpty()) sewingAssignmentStages - member.id
                                                        else sewingAssignmentStages + (member.id to updated)
                                                }
                                            )
                                            Text(stageName)
                                        }
                                    }
                                    OutlinedTextField(
                                        value = sewingAssignmentPercents[member.id].orEmpty(),
                                        onValueChange = { rawValue ->
                                            val value = rawValue.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }
                                            sewingAssignmentPercents = sewingAssignmentPercents + (member.id to value)
                                            if (value.isBlank()) {
                                                sewingAssignmentAmounts = sewingAssignmentAmounts + (member.id to "")
                                            } else {
                                                val percent = value.replace(',', '.').toDoubleOrNull()
                                                if (percent != null && percent in 0.0..100.0) {
                                                    val amount = kotlin.math.round(target.wageToman * percent / 100.0).toLong()
                                                    sewingAssignmentAmounts = sewingAssignmentAmounts + (member.id to amount.toString())
                                                }
                                            }
                                        },
                                        label = { Text("درصد سهم (ورود دستی)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        "هرکدام از مبلغ یا درصد را دستی وارد کنی، مقدار متناظر محاسبه می‌شود. اگر هیچ‌کدام را وارد نکنی، سهمی ثبت نمی‌شود.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    OutlinedTextField(
                                        value = sewingAssignmentAmounts[member.id].orEmpty(),
                                        onValueChange = { rawValue ->
                                            val value = rawValue.filter { ch -> ch.isDigit() || ch == ',' || ch == '٬' }
                                            sewingAssignmentAmounts = sewingAssignmentAmounts + (member.id to value)
                                            if (value.isBlank()) {
                                                sewingAssignmentPercents = sewingAssignmentPercents + (member.id to "")
                                            } else {
                                                val amount = MoneyInput.parseNonNegative(value)
                                                if (amount != null && target.wageToman > 0L) {
                                                    val percent = amount.toDouble() * 100.0 / target.wageToman.toDouble()
                                                    sewingAssignmentPercents = sewingAssignmentPercents + (member.id to String.format(java.util.Locale.US, "%.2f", percent))
                                                }
                                            }
                                        },
                                        label = { Text("مبلغ پرداختی به خیاط (تومان، ورود دستی)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                    if (activeWorkers.isEmpty()) Text("ابتدا خیاط‌ها را در بخش کارکنان ثبت و فعال کن.")
                    Text("برش پارچه در این بخش نیست و طبق روال، توسط خودت انجام می‌شود.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val assignments = sewingAssignmentStages.mapNotNull { (staffId, stages) ->
                        if (stages.isEmpty()) null else GarmentWorkerAssignment(
                            staffId = staffId,
                            stages = garmentWorkerStages.filter { it in stages },
                            percent = sewingAssignmentPercents[staffId].orEmpty().trim(),
                            amountToman = sewingAssignmentAmounts[staffId].orEmpty().trim()
                        )
                    }
                    onUpdateGarment(target.copy(
                        sewingAssignmentsJson = writeGarmentWorkerAssignments(assignments)
                    ))
                    sewingAssignmentTarget = null
                }) { Text("ذخیره") }
            },
            dismissButton = { TextButton(onClick = { sewingAssignmentTarget = null }) { Text("انصراف") } }
        )
    }

    editGarmentTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { editGarmentTarget = null },
            title = { Text("ویرایش لباس") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(editGarmentName, { editGarmentName = it }, label = { Text("نام لباس") })
                    OutlinedTextField(editFabric, { editFabric = it }, label = { Text("نوع پارچه") })
                    OutlinedTextField(editDetails, { editDetails = it }, label = { Text("توضیحات") })
                    OutlinedTextField(editGarmentWage, { editGarmentWage = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text("اجرت این لباس به تومان") })
                     Text("عکس لباس", style = MaterialTheme.typography.labelLarge)
                     Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                         OutlinedButton(onClick = { editGarmentPhotoPicker.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) { Text("انتخاب از گالری") }
                         OutlinedButton(onClick = { runCatching { createPhotoCaptureUri(context, "edit_stage_garment_") }.onSuccess { uri -> pendingEditGarmentPhotoUri = uri; editGarmentPhotoCamera.launch(uri) } }, modifier = Modifier.weight(1f)) { Text("دوربین") }
                     }
                     if (!editGarmentPhoto.isNullOrBlank()) {
                         AndroidView(factory = { view -> ImageView(view).apply { setImageURI(Uri.parse(editGarmentPhoto)); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER } }, modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp))
                         TextButton(onClick = { editGarmentPhoto = null }) { Text("حذف عکس فعلی") }
                     } else Text("برای این لباس عکسی انتخاب نشده است.", style = MaterialTheme.typography.bodySmall)
                    JalaliDatePickerField(value = editGarmentDueDate, onValueChange = { editGarmentDueDate = it }, label = "موعد تحویل همین لباس (اختیاری؛ خالی باشد از موعد کل سفارش استفاده می‌شود)")
                     JalaliDatePickerField(value = editFirstFittingDate, onValueChange = { editFirstFittingDate = it }, label = "موعد پرو اول این لباس (اختیاری)")
                    JalaliDatePickerField(value = editSecondFittingDate, onValueChange = { editSecondFittingDate = it }, label = "موعد پرو دوم این لباس (اختیاری)")
                    JalaliDatePickerField(value = editThirdFittingDate, onValueChange = { editThirdFittingDate = it }, label = "موعد پرو سوم این لباس (اختیاری)")
                    Text("برای هر لباس می‌توان موعد مستقل هر سه پرو را تعیین کرد. با خالی‌گذاشتن تاریخ، یادآوری آن مرحله غیرفعال می‌شود.", style = MaterialTheme.typography.bodySmall)
                    Text("تغییر اجرت این لباس، جمع اجرت و مانده حساب سفارش را به‌روزرسانی می‌کند.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(enabled = editGarmentName.isNotBlank() && MoneyInput.parseNonNegative(editGarmentWage) != null && (editGarmentDueDate.isBlank() || JalaliDate.normalize(editGarmentDueDate) != null) && (editCuttingDate.isBlank() || JalaliDate.normalize(editCuttingDate) != null) && (editFirstFittingDate.isBlank() || JalaliDate.normalize(editFirstFittingDate) != null) && (editSecondFittingDate.isBlank() || JalaliDate.normalize(editSecondFittingDate) != null) && (editThirdFittingDate.isBlank() || JalaliDate.normalize(editThirdFittingDate) != null), onClick = {
                onUpdateGarment(target.copy(garmentName = editGarmentName.trim(), fabric = editFabric.trim(), details = editDetails.trim(), wageToman = MoneyInput.parseNonNegative(editGarmentWage)!!, firstFittingDateJalali = if (editFirstFittingDate.isBlank()) "" else JalaliDate.normalize(editFirstFittingDate).orEmpty(), secondFittingDateJalali = if (editSecondFittingDate.isBlank()) "" else JalaliDate.normalize(editSecondFittingDate).orEmpty(), thirdFittingDateJalali = if (editThirdFittingDate.isBlank()) "" else JalaliDate.normalize(editThirdFittingDate).orEmpty(), cuttingDateJalali = if (editCuttingDate.isBlank()) "" else JalaliDate.normalize(editCuttingDate).orEmpty(), dueDateJalali = if (editGarmentDueDate.isBlank()) "" else JalaliDate.normalize(editGarmentDueDate).orEmpty(), photoUri = editGarmentPhoto))
                editGarmentTarget = null
            }) { Text("ذخیره تغییرات") } },
            dismissButton = { TextButton(onClick = { editGarmentTarget = null }) { Text("انصراف") } }
        )
    }
    deleteGarmentTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteGarmentTarget = null },
            title = { Text("حذف لباس") },
            text = { Text("لباس «${target.garmentName}» از این سفارش حذف شود؟ این کار قابل بازگشت نیست.") },
            confirmButton = { TextButton(onClick = { onDeleteGarment(target); deleteGarmentTarget = null }) { Text("حذف قطعی") } },
            dismissButton = { TextButton(onClick = { deleteGarmentTarget = null }) { Text("انصراف") } }
        )
    }
}


@Composable
private fun PhotoEvidence(
    uri: String,
    label: String,
    width: androidx.compose.ui.unit.Dp = 112.dp,
    height: androidx.compose.ui.unit.Dp = 92.dp
) {
    val context = LocalContext.current
    var showFullScreen by remember(uri) { mutableStateOf(false) }
    var thumbnailDragX by remember(uri) { mutableFloatStateOf(0f) }
    var thumbnailDragY by remember(uri) { mutableFloatStateOf(0f) }
    val bitmap = remember(uri) {
        runCatching {
            context.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
                BitmapFactory.decodeStream(input)
            }
        }.getOrNull()
    }

    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        AndroidView(
            factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
            update = { view -> view.setImageBitmap(bitmap) },
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .graphicsLayer {
                    translationX = thumbnailDragX
                    translationY = thumbnailDragY
                }
                .pointerInput(uri) {
                    detectDragGesturesAfterLongPress(
                        onDrag = { change, dragAmount ->
                            change.consume()
                            thumbnailDragX += dragAmount.x
                            thumbnailDragY += dragAmount.y
                        }
                    )
                }
                .clickable(enabled = bitmap != null) { showFullScreen = true }
        )
        Text(label, style = MaterialTheme.typography.labelSmall)
    }

    if (showFullScreen && bitmap != null) {
        var scale by remember(uri) { mutableFloatStateOf(1f) }
        var offsetX by remember(uri) { mutableFloatStateOf(0f) }
        var offsetY by remember(uri) { mutableFloatStateOf(0f) }
        val transformState = rememberTransformableState { zoomChange, panChange, _ ->
            scale = (scale * zoomChange).coerceIn(1f, 5f)
            if (scale == 1f) {
                offsetX = 0f
                offsetY = 0f
            } else {
                offsetX += panChange.x
                offsetY += panChange.y
            }
        }
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showFullScreen = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color.Black)
            ) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                        .transformable(transformState)
                        .clickable {
                            if (scale > 1f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                )
                TextButton(
                    onClick = { showFullScreen = false },
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                ) {
                    Text("بستن", color = androidx.compose.ui.graphics.Color.White)
                }
                Text(
                    "برای بزرگ‌نمایی دو انگشت را روی عکس حرکت بده",
                    color = androidx.compose.ui.graphics.Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
                )
            }
        }
    }
}

@Composable
private fun BackupScreen(
    db: AppDatabase,
    modifier: Modifier = Modifier,
    onRestored: (AppDatabase) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var autoBackupFolder by remember { mutableStateOf(BackupManager.getAutoBackupFolder(context)) }
    var message by remember { mutableStateOf("برای پشتیبان‌گیری خودکار، یک پوشه انتخاب کن.") }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                BackupManager.setAutoBackupFolder(context, uri)
                autoBackupFolder = uri
                message = "پوشه ذخیره پشتیبان خودکار انتخاب شد."
            } catch (e: Exception) {
                message = "ذخیره دسترسی پوشه ناموفق بود: ${e.localizedMessage ?: "خطای نامشخص"}"
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                message = "در حال تهیه نسخه پشتیبان..."
                try {
                    BackupManager.export(context, db, uri)
                    message = "فایل پشتیبان ذخیره شد."
                } catch (e: Exception) {
                    message = "تهیه پشتیبان ناموفق بود: ${e.localizedMessage ?: "خطای نامشخص"}"
                } finally { busy = false }
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingRestoreUri = uri
    }

    pendingRestoreUri?.let { selectedUri ->
        AlertDialog(
            onDismissRequest = { if (!busy) pendingRestoreUri = null },
            title = { Text("تأیید جایگزینی اطلاعات") },
            text = {
                Text(
                    "با بازیابی این فایل، اطلاعات فعلی مشتریان، سفارش‌ها، لباس‌ها و پرداخت‌ها " +
                        "با محتوای نسخه پشتیبان جایگزین می‌شود. این کار را فقط در صورت اطمینان انجام بده. " +
                        "آیا ادامه می‌دهی؟"
                )
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    pendingRestoreUri = null
                    scope.launch {
                        busy = true
                        message = "در حال بررسی و بازیابی فایل..."
                        try {
                            val restored = BackupManager.restore(context, db, selectedUri)
                            onRestored(restored)
                            message = "بازیابی انجام شد. اطلاعات برنامه با محتوای فایل پشتیبان جایگزین شد."
                        } catch (e: Exception) {
                            runCatching { onRestored(AppDatabase.get(context)) }
                            message = "بازیابی انجام نشد: ${e.localizedMessage ?: "خطای نامشخص"}"
                        } finally { busy = false }
                    }
                }) { Text("بله، جایگزین کن") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pendingRestoreUri = null }) { Text("انصراف") }
            }
        )
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("پشتیبان‌گیری و بازیابی", style = MaterialTheme.typography.titleLarge)
        Text("فایل پشتیبان شامل اطلاعات مشتریان، سفارش‌ها، پرداخت‌ها، اندازه‌ها و عکس‌های ثبت‌شده است.")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("پشتیبان‌گیری خودکار هنگام خروج", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (autoBackupFolder != null)
                        "پوشه ذخیره‌سازی انتخاب شده است. با خارج شدن از برنامه یا رفتن آن به پس‌زمینه، یک فایل پشتیبان جدید در همین پوشه ساخته می‌شود."
                    else
                        "هنوز پوشه‌ای انتخاب نشده است. یک بار پوشه دلخواهت را انتخاب کن تا پشتیبان‌گیری خودکار فعال شود."
                )
                OutlinedButton(
                    enabled = !busy,
                    onClick = { folderPicker.launch(autoBackupFolder) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (autoBackupFolder == null) "انتخاب پوشه پشتیبان" else "تغییر پوشه پشتیبان") }
                if (autoBackupFolder != null) {
                    Text("نام فایل‌ها با تاریخ و ساعت ساخته می‌شود و فایل‌های قبلی پاک یا جایگزین نمی‌شوند.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Button(
            enabled = !busy,
            onClick = { exportLauncher.launch("MostafaviSewing_Backup.zip") },
            modifier = Modifier.fillMaxWidth()
        ) { Text("تهیه فایل پشتیبان دستی") }
        OutlinedButton(
            enabled = !busy,
            onClick = { restoreLauncher.launch(arrayOf("*/*")) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("بازیابی از فایل پشتیبان") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(message, style = MaterialTheme.typography.bodyMedium)
        Text(
            "توجه: پشتیبان‌گیری خودکار هنگام رفتن برنامه به پس‌زمینه انجام می‌شود؛ اگر سیستم گوشی برنامه را ناگهانی متوقف کند یا گوشی خاموش شود، اجرای آن تضمین‌شده نیست. برای اطمینان، گاهی پشتیبان دستی هم بگیر.",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            "فایل پشتیبان را در محلی خارج از گوشی، مانند رایانه یا فضای ابری شخصی، نگهداری کنید.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun ExpenseScreen(
    expenses: List<Expense>,
    modifier: Modifier = Modifier,
    onAdd: (String, String, String, Long, String, String) -> Unit,
    onUpdate: (Expense) -> Unit,
    onDelete: (Expense) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("اجاره") }
    var expenseType by remember { mutableStateOf(ExpenseCalculator.FIXED) }
    var amountText by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(JalaliDate.today()) }
    var note by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Expense?>(null) }
    var deleteTarget by remember { mutableStateOf<Expense?>(null) }
    val categories = listOf("اجاره", "برق و آب و گاز", "لوازم خیاطی", "تعمیرات", "حمل‌ونقل", "تبلیغات", "سایر")

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ثبت هزینه‌های مزون", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(title, { title = it }, label = { Text("عنوان هزینه") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text("نوع هزینه", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ExpenseCalculator.FIXED, ExpenseCalculator.VARIABLE).forEach { item ->
                FilterChip(selected = expenseType == item, onClick = { expenseType = item }, label = { Text(item) })
            }
        }
        Text("ثابت: هزینه‌های تکرارشونده؛ متغیر: هزینه‌هایی که با میزان فعالیت تغییر می‌کنند.", style = MaterialTheme.typography.bodySmall)
        Text("دسته‌بندی هزینه", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            categories.forEach { item -> FilterChip(selected = category == item, onClick = { category = item }, label = { Text(item) }) }
        }
        OutlinedTextField(amountText, { amountText = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text("مبلغ به تومان") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (amountText.isNotBlank() && MoneyInput.parseNonNegative(amountText)?.let { it > 0 } != true) {
            Text("مبلغ باید عددی معتبر و بیشتر از صفر باشد.", color = MaterialTheme.colorScheme.error)
        }
        JalaliDatePickerField(value = date, onValueChange = { date = it }, label = "تاریخ هزینه")
        OutlinedTextField(note, { note = it }, label = { Text("توضیحات (اختیاری)") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            val amount = MoneyInput.parseNonNegative(amountText) ?: return@Button
            onAdd(title.trim(), category, expenseType, amount, JalaliDate.normalize(date)!!, note.trim())
            title = ""; amountText = ""; note = ""; date = JalaliDate.today(); expenseType = ExpenseCalculator.FIXED
        }, enabled = title.isNotBlank() && (MoneyInput.parseNonNegative(amountText) ?: 0L) > 0L && JalaliDate.normalize(date) != null, modifier = Modifier.fillMaxWidth()) { Text("ثبت هزینه") }
        HorizontalDivider()
        Text("سوابق هزینه‌ها", style = MaterialTheme.typography.titleMedium)
        Text("جمع هزینه‌ها: ${"%,d".format(ExpenseCalculator.total(expenses))} تومان", style = MaterialTheme.typography.titleSmall)
        if (expenses.isEmpty()) Text("هنوز هزینه‌ای ثبت نشده است.")
        expenses.forEach { expense ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(expense.title, style = MaterialTheme.typography.titleMedium)
                    Text("${expense.category} • ${ExpenseCalculator.normalizeType(expense.expenseType)} • ${expense.expenseDateJalali}")
                    Text("${"%,d".format(expense.amountToman)} تومان", style = MaterialTheme.typography.titleSmall)
                    if (expense.note.isNotBlank()) Text(expense.note, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { editing = expense }) { Text("ویرایش") }
                        TextButton(onClick = { deleteTarget = expense }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
    editing?.let { target ->
        var editTitle by remember(target.id) { mutableStateOf(target.title) }
        var editCategory by remember(target.id) { mutableStateOf(target.category) }
        var editType by remember(target.id) { mutableStateOf(ExpenseCalculator.normalizeType(target.expenseType)) }
        var editAmount by remember(target.id) { mutableStateOf(target.amountToman.toString()) }
        var editDate by remember(target.id) { mutableStateOf(target.expenseDateJalali) }
        var editNote by remember(target.id) { mutableStateOf(target.note) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("ویرایش هزینه") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(editTitle, { editTitle = it }, label = { Text("عنوان") })
                OutlinedTextField(editCategory, { editCategory = it }, label = { Text("دسته‌بندی") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(ExpenseCalculator.FIXED, ExpenseCalculator.VARIABLE).forEach { item ->
                        FilterChip(selected = editType == item, onClick = { editType = item }, label = { Text(item) })
                    }
                }
                OutlinedTextField(editAmount, { editAmount = it }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text("مبلغ تومان") })
                JalaliDatePickerField(value = editDate, onValueChange = { editDate = it }, label = "تاریخ هزینه")
                OutlinedTextField(editNote, { editNote = it }, label = { Text("توضیحات") })
            }
        }, confirmButton = {
            TextButton(enabled = editTitle.isNotBlank() && (MoneyInput.parseNonNegative(editAmount) ?: 0L) > 0L && JalaliDate.normalize(editDate) != null, onClick = {
                onUpdate(target.copy(title = editTitle.trim(), category = editCategory.trim().ifBlank { "سایر" }, expenseType = editType, amountToman = MoneyInput.parseNonNegative(editAmount)!!, expenseDateJalali = JalaliDate.normalize(editDate)!!, note = editNote.trim()))
                editing = null
            }) { Text("ذخیره") }
        }, dismissButton = { TextButton(onClick = { editing = null }) { Text("انصراف") } })
    }
    deleteTarget?.let { target ->
        AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text("حذف هزینه؟") }, text = { Text("هزینه «${target.title}» به مبلغ ${"%,d".format(target.amountToman)} تومان حذف شود؟") }, confirmButton = {
            TextButton(onClick = { onDelete(target); deleteTarget = null }) { Text("حذف") }
        }, dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("انصراف") } })
    }
}

/** Number of Persian-calendar days from today to a validated Jalali date. */
private fun jalaliDaysUntil(date: String): Int? {
    val normalized = JalaliDate.normalize(date) ?: return null
    return runCatching {
        fun millis(value: String): Long {
            val parts = value.split("/").map { it.toInt() }
            val calendar = newPersianCalendar(
                android.icu.util.TimeZone.getTimeZone("UTC")
            ).apply {
                clear()
                set(android.icu.util.Calendar.YEAR, parts[0])
                set(android.icu.util.Calendar.MONTH, parts[1] - 1)
                set(android.icu.util.Calendar.DAY_OF_MONTH, parts[2])
                set(android.icu.util.Calendar.HOUR_OF_DAY, 12)
            }
            return calendar.timeInMillis
        }
        ((millis(normalized) - millis(JalaliDate.today())) / 86_400_000L).toInt()
    }.getOrNull()
}

@Composable
private fun ProductionSearchReport(
    customers: List<Customer>,
    orders: List<SewingOrder>,
    garments: List<Garment>,
    sewingPatterns: List<SewingPattern>
) {
    var searchText by remember { mutableStateOf("") }
    var fromDate by remember { mutableStateOf("") }
    var toDate by remember { mutableStateOf("") }
    val normalizedFrom = JalaliDate.normalize(fromDate).orEmpty()
    val normalizedTo = JalaliDate.normalize(toDate).orEmpty()
    val filtered = garments.filter { garment ->
        val order = orders.firstOrNull { it.id == garment.orderId } ?: return@filter false
        val customer = customers.firstOrNull { it.id == order.customerId }
        val orderDate = JalaliDate.dateOf(order.createdAt)
        val dateMatches = (normalizedFrom.isBlank() || orderDate >= normalizedFrom) &&
            (normalizedTo.isBlank() || orderDate <= normalizedTo)
        val searchable = listOf(
            garment.garmentName, garment.fabric, garment.details, garment.stage,
            order.title, order.description, customer?.fullName.orEmpty(), customer?.phone.orEmpty(),
            garment.patternId?.toString().orEmpty(),
            sewingPatterns.firstOrNull { it.id == garment.patternId }?.let { pattern ->
                listOf(pattern.name, pattern.category, pattern.method, pattern.description).joinToString(" ")
            }.orEmpty()
        ).joinToString(" ").lowercase()
        dateMatches && (searchText.isBlank() || searchable.contains(searchText.trim().lowercase()))
    }
    val countsByGarment = filtered.groupingBy { it.garmentName.ifBlank { "بدون نام" } }
        .eachCount().toList().sortedByDescending { it.second }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("جست‌وجو و آمار تولید لباس", style = MaterialTheme.typography.titleMedium)
            Text(
                "بازه زمانی بر اساس تاریخ ثبت سفارش محاسبه می‌شود. جست‌وجو در نام لباس، پارچه، توضیحات و مدل ثبت‌شده، عنوان سفارش و مشخصات مشتری انجام می‌شود.",
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedTextField(
                value = searchText, onValueChange = { searchText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("جست‌وجوی هر مشخصه یا نام مشتری") },
                placeholder = { Text("مثلاً شلوار، کت یقه انگلیسی، مانتو کرب...") },
                singleLine = true
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = fromDate, onValueChange = { fromDate = it },
                    modifier = Modifier.weight(1f), label = { Text("از تاریخ شمسی") },
                    placeholder = { Text("۱۴۰۵/۰۱/۰۱") }, singleLine = true
                )
                OutlinedTextField(
                    value = toDate, onValueChange = { toDate = it },
                    modifier = Modifier.weight(1f), label = { Text("تا تاریخ شمسی") },
                    placeholder = { Text("۱۴۰۵/۱۲/۲۹") }, singleLine = true
                )
            }
            if ((fromDate.isNotBlank() && normalizedFrom.isBlank()) ||
                (toDate.isNotBlank() && normalizedTo.isBlank())) {
                Text("تاریخ را به شکل سال/ماه/روز وارد کن؛ مثلاً ۱۴۰۵/۰۲/۱۵.", color = MaterialTheme.colorScheme.error)
            }
            if (normalizedFrom.isNotBlank() && normalizedTo.isNotBlank() && normalizedFrom > normalizedTo) {
                Text("تاریخ شروع نباید بعد از تاریخ پایان باشد.", color = MaterialTheme.colorScheme.error)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReportMetric("تعداد لباس", filtered.size.toString(), Modifier.weight(1f))
                    ReportMetric("تعداد نوع لباس", countsByGarment.size.toString(), Modifier.weight(1f))
                }
                if (countsByGarment.isEmpty()) {
                    Text("لباسی با این مشخصات در این بازه پیدا نشد.")
                } else {
                    Text("تعداد به تفکیک نام لباس", style = MaterialTheme.typography.titleSmall)
                    countsByGarment.forEach { (name, count) -> ReportLine(name, count.toLong()) }
                    HorizontalDivider()
                    Text("جزئیات لباس‌های پیدا شده", style = MaterialTheme.typography.titleSmall)
                    filtered.take(100).forEach { garment ->
                        val order = orders.firstOrNull { it.id == garment.orderId }
                        val customer = customers.firstOrNull { it.id == order?.customerId }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(garment.garmentName, fontWeight = FontWeight.SemiBold)
                                Text("مشتری: ${customer?.fullName ?: "نامشخص"}")
                                Text("تاریخ ثبت: ${order?.let { JalaliDate.dateOf(it.createdAt) }.orEmpty()}")
                                if (garment.fabric.isNotBlank()) Text("پارچه: ${garment.fabric}")
                                if (garment.details.isNotBlank()) Text("مشخصات و مدل: ${garment.details}")
                                if (order?.title?.isNotBlank() == true) Text("عنوان سفارش: ${order.title}")
                            }
                        }
                    }
                    if (filtered.size > 100) Text("۱۰۰ مورد اول نمایش داده شده؛ شمارش بالا شامل همه موارد است.")
                }
            }
            TextButton(onClick = { searchText = ""; fromDate = ""; toDate = "" }) {
                Text("پاک کردن فیلترها")
            }
        }
    }
}

@Composable
private fun StaffScreen(
    staffMembers: List<StaffMember>,
    staffPayments: List<StaffPayment>,
    commissionSettings: CommissionSettings,
    staffCommissions: List<StaffCommission>,
    modifier: Modifier = Modifier,
    onAddMember: (StaffMember) -> Unit,
    onUpdateMember: (StaffMember) -> Unit,
    onDeleteMember: (StaffMember) -> Unit,
    onAddPayment: (StaffPayment) -> Unit,
    onDeletePayment: (StaffPayment) -> Unit,
    onSaveCommissionSettings: (CommissionSettings) -> Unit
) {
    var fullName by remember { mutableStateOf("") }
    var jobTitle by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var memberNote by remember { mutableStateOf("") }
    var selectedStaffId by remember { mutableStateOf<Long?>(null) }
    var amountText by remember { mutableStateOf("") }
    var paymentDate by remember { mutableStateOf(JalaliDate.today()) }
    var periodMonth by remember { mutableStateOf("") }
    var paymentNote by remember { mutableStateOf("") }
    var editTarget by remember { mutableStateOf<StaffMember?>(null) }
    var deleteTarget by remember { mutableStateOf<StaffMember?>(null) }
    val context = LocalContext.current
    val selectedStaff = staffMembers.firstOrNull { it.id == selectedStaffId }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("ثبت نیروی جدید", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(fullName, { fullName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("نام و نام خانوادگی") }, singleLine = true)
        OutlinedTextField(jobTitle, { jobTitle = it }, modifier = Modifier.fillMaxWidth(), label = { Text("سمت یا تخصص؛ مثلاً خیاط، برشکار، اتوکش") }, singleLine = true)
        OutlinedTextField(phone, { phone = it }, modifier = Modifier.fillMaxWidth(), label = { Text("شماره تماس (اختیاری)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true)
        OutlinedTextField(memberNote, { memberNote = it }, modifier = Modifier.fillMaxWidth(), label = { Text("توضیحات (اختیاری)") })
        Button(onClick = {
            onAddMember(StaffMember(fullName = fullName.trim(), jobTitle = jobTitle.trim(), phone = phone.trim(), note = memberNote.trim()))
            fullName = ""; jobTitle = ""; phone = ""; memberNote = ""
        }, enabled = fullName.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("ثبت نیروی مزون") }
        HorizontalDivider()
        Text("ثبت پرداخت حقوق یا دستمزد", style = MaterialTheme.typography.titleMedium)
        if (staffMembers.isEmpty()) Text("ابتدا نیروی مزون را ثبت کن.")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            staffMembers.filter { it.isActive }.forEach { member ->
                FilterChip(selected = selectedStaffId == member.id, onClick = { selectedStaffId = member.id }, label = { Text(member.fullName) })
            }
        }
        if (selectedStaff != null) {
            Text("پرداخت برای: ${selectedStaff.fullName}", style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(amountText, { amountText = it }, modifier = Modifier.fillMaxWidth(), label = { Text("مبلغ پرداختی به تومان") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            JalaliDatePickerField(value = paymentDate, onValueChange = { paymentDate = it }, label = "تاریخ پرداخت")
            OutlinedTextField(periodMonth, { periodMonth = it }, modifier = Modifier.fillMaxWidth(), label = { Text("بابت ماه (مثلاً ۱۴۰۵/۰۹)") }, singleLine = true)
            OutlinedTextField(paymentNote, { paymentNote = it }, modifier = Modifier.fillMaxWidth(), label = { Text("توضیحات؛ مثلاً حقوق کامل یا مساعده") })
            Button(onClick = {
                val amount = MoneyInput.parseNonNegative(amountText) ?: return@Button
                onAddPayment(StaffPayment(staffId = selectedStaff.id, amountToman = amount, paymentDateJalali = JalaliDate.normalize(paymentDate)!!, periodMonth = periodMonth.trim(), note = paymentNote.trim()))
                amountText = ""; paymentNote = ""; paymentDate = JalaliDate.today()
            }, enabled = (MoneyInput.parseNonNegative(amountText) ?: 0L) > 0L && JalaliDate.normalize(paymentDate) != null, modifier = Modifier.fillMaxWidth()) { Text("ثبت پرداخت حقوق") }
        }
        HorizontalDivider()
        var reportFrom by remember { mutableStateOf(JalaliDate.today().take(7) + "/01") }
        var reportTo by remember { mutableStateOf(JalaliDate.today()) }
        var reportStaffId by remember { mutableStateOf<Long?>(null) }
        val normalizedFrom = JalaliDate.normalize(reportFrom).orEmpty()
        val normalizedTo = JalaliDate.normalize(reportTo).orEmpty()
        val validReportRange = normalizedFrom.isNotBlank() && normalizedTo.isNotBlank() && normalizedFrom <= normalizedTo
        val reportPayments = staffPayments.filter { payment ->
            val date = JalaliDate.normalize(payment.paymentDateJalali).orEmpty()
            validReportRange && date >= normalizedFrom && date <= normalizedTo &&
                (reportStaffId == null || payment.staffId == reportStaffId)
        }
        val reportCommissions = staffCommissions.filter { commission ->
            val earnedDate = JalaliDate.dateOf(commission.createdAtMillis)
            validReportRange && earnedDate >= normalizedFrom && earnedDate <= normalizedTo &&
                (reportStaffId == null || commission.staffId == reportStaffId)
        }
        val reportEarned = safeTomanTotal(reportCommissions.map { it.amountToman })
        val reportPaid = safeTomanTotal(reportPayments.map { it.amountToman })
        val reportBalance = safeTomanSubtract(reportEarned, reportPaid)
        Text("گزارش حقوق و دستمزد", style = MaterialTheme.typography.titleMedium)
        Text("بازه گزارش را به تاریخ شمسی مشخص کن؛ می‌توانی گزارش یک کارمند یا همه کارکنان را تهیه کنی.", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(reportFrom, { reportFrom = it }, modifier = Modifier.weight(1f), label = { Text("از تاریخ") }, singleLine = true)
            OutlinedTextField(reportTo, { reportTo = it }, modifier = Modifier.weight(1f), label = { Text("تا تاریخ") }, singleLine = true)
        }
        Text("کارمند موردنظر", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = reportStaffId == null, onClick = { reportStaffId = null }, label = { Text("همه کارکنان") })
            staffMembers.forEach { member ->
                FilterChip(selected = reportStaffId == member.id, onClick = { reportStaffId = member.id }, label = { Text(member.fullName) })
            }
        }
        if (!validReportRange) Text("بازه تاریخ معتبر نیست؛ تاریخ‌ها را به قالب سال/ماه/روز وارد کن.", color = MaterialTheme.colorScheme.error)
        else {
            ReportLine("مجموع دستمزد محاسبه‌شده در بازه", reportEarned)
            ReportLine("مجموع حقوق پرداخت‌شده در بازه", reportPaid)
            ReportLine(if (reportBalance >= 0L) "مانده دستمزد همین بازه" else "اضافه‌پرداخت در همین بازه", safeTomanMagnitude(reportBalance))
            Button(onClick = {
                val rows = staffMembers.filter { reportStaffId == null || it.id == reportStaffId }
                val reportText = buildString {
                    append("گزارش حقوق و دستمزد مزون مصطفوی\\n")
                    append("از $normalizedFrom تا $normalizedTo\\n\\n")
                    rows.forEach { member ->
                        val periodEarned = safeTomanTotal(reportCommissions.filter { it.staffId == member.id }.map { it.amountToman })
                        val periodRows = reportPayments.filter { it.staffId == member.id }
                        val periodPaid = safeTomanTotal(periodRows.map { it.amountToman })
                        val periodBalance = safeTomanSubtract(periodEarned, periodPaid)
                        val allEarned = safeTomanTotal(staffCommissions.filter { it.staffId == member.id }.map { it.amountToman })
                        val allPaid = safeTomanTotal(staffPayments.filter { it.staffId == member.id }.map { it.amountToman })
                        append("کارمند: ${member.fullName}\\n")
                        append("سمت: ${member.jobTitle.ifBlank { "ثبت نشده" }}\\n")
                        append("دستمزد محاسبه‌شده در بازه: ${"%,d".format(periodEarned)} تومان\\n")
                        append("دستمزد کل سوابق: ${"%,d".format(allEarned)} تومان\\n")
                        append("پرداخت کل ثبت‌شده: ${"%,d".format(allPaid)} تومان\\n")
                        append((if (periodBalance >= 0L) "مانده همین بازه: " else "اضافه‌پرداخت همین بازه: ") + "${"%,d".format(safeTomanMagnitude(periodBalance))} تومان\\n")
                        val lifetimeBalance = safeTomanSubtract(allEarned, allPaid)
                        append((if (lifetimeBalance >= 0L) "مانده کل سوابق: " else "اضافه‌پرداخت کل سوابق: ") + "${"%,d".format(safeTomanMagnitude(lifetimeBalance))} تومان\\n")
                        append("پرداخت‌های این بازه: ${"%,d".format(safeTomanTotal(periodRows.map { it.amountToman }))} تومان\\n")
                        periodRows.forEach { append("  ${it.paymentDateJalali} | ${it.periodMonth} | ${"%,d".format(it.amountToman)} تومان | ${it.note}\\n") }
                        append("--------------------\\n")
                    }
                    append("جمع پرداخت این بازه: ${"%,d".format(reportPaid)} تومان")
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "گزارش حقوق و دستمزد مزون مصطفوی")
                    putExtra(Intent.EXTRA_TEXT, reportText)
                }
                context.startActivity(Intent.createChooser(intent, "ارسال گزارش حقوق"))
            }, enabled = validReportRange && staffMembers.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("تهیه و ارسال گزارش حقوق") }
        }
        HorizontalDivider()
        Text("گزارش دستمزد محاسبه‌شده", style = MaterialTheme.typography.titleMedium)
        staffMembers.forEach { member ->
            val earned = safeTomanTotal(staffCommissions.filter { it.staffId == member.id }.map { it.amountToman })
            val paid = safeTomanTotal(staffPayments.filter { it.staffId == member.id }.map { it.amountToman })
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text(member.fullName, fontWeight = FontWeight.SemiBold)
                    ReportLine("دستمزد محاسبه‌شده", earned)
                    ReportLine("پرداخت‌شده", paid)
                    ReportLine(if (earned >= paid) "مانده قابل پرداخت" else "اضافه‌پرداخت به کارمند", safeTomanMagnitude(safeTomanSubtract(earned, paid)))
                    staffCommissions.filter { it.staffId == member.id }.forEach { entry ->
                        Text("${entry.description} • ${entry.percent}%")
                        Text("%,d تومان".format(entry.amountToman), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Text("فهرست کارکنان و سوابق حقوق", style = MaterialTheme.typography.titleMedium)
        if (staffMembers.isEmpty()) Text("هنوز نیرویی ثبت نشده است.")
        staffMembers.forEach { member ->
            val rows = staffPayments.filter { it.staffId == member.id }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(member.fullName, style = MaterialTheme.typography.titleMedium)
                    Text(listOf(member.jobTitle, member.phone).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "سمت ثبت نشده" })
                    Text(if (member.isActive) "وضعیت: شاغل" else "وضعیت: غیرفعال")
                    ReportLine("مجموع پرداخت ثبت‌شده", safeTomanTotal(rows.map { it.amountToman }))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { selectedStaffId = member.id }) { Text("ثبت حقوق") }
                        TextButton(onClick = { onUpdateMember(member.copy(isActive = !member.isActive)) }) { Text(if (member.isActive) "غیرفعال‌کردن" else "فعال‌کردن") }
                        TextButton(onClick = { editTarget = member }) { Text("ویرایش") }
                        TextButton(onClick = { deleteTarget = member }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                    }
                    rows.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${row.paymentDateJalali} • ${row.periodMonth.ifBlank { "ماه نامشخص" }}")
                                Text("%,d تومان".format(row.amountToman))
                                if (row.note.isNotBlank()) Text(row.note, style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { onDeletePayment(row) }) { Text("حذف پرداخت") }
                        }
                    }
                }
            }
        }
    }
    editTarget?.let { target ->
        var editName by remember(target.id) { mutableStateOf(target.fullName) }
        var editJob by remember(target.id) { mutableStateOf(target.jobTitle) }
        var editPhone by remember(target.id) { mutableStateOf(target.phone) }
        var editNote by remember(target.id) { mutableStateOf(target.note) }
        AlertDialog(onDismissRequest = { editTarget = null }, title = { Text("ویرایش مشخصات نیرو") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(editName, { editName = it }, label = { Text("نام") })
                OutlinedTextField(editJob, { editJob = it }, label = { Text("سمت") })
                OutlinedTextField(editPhone, { editPhone = it }, label = { Text("شماره تماس") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(editNote, { editNote = it }, label = { Text("توضیحات") })
            }
        }, confirmButton = {
            TextButton(enabled = editName.isNotBlank(), onClick = { onUpdateMember(target.copy(fullName = editName.trim(), jobTitle = editJob.trim(), phone = editPhone.trim(), note = editNote.trim())); editTarget = null }) { Text("ذخیره") }
        }, dismissButton = { TextButton(onClick = { editTarget = null }) { Text("انصراف") } })
    }
    deleteTarget?.let { target ->
        AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text("غیرفعال‌کردن نیروی مزون") }, text = { Text("این نیرو از فهرست افراد قابل واگذاری خارج می‌شود، اما سوابق پورسانت و پرداخت‌های قبلی او برای گزارش‌ها حفظ خواهد شد.") }, confirmButton = {
            TextButton(onClick = { onDeleteMember(target); if (selectedStaffId == target.id) selectedStaffId = null; deleteTarget = null }) { Text("غیرفعال‌کردن") }
        }, dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("انصراف") } })
    }
}

@Composable
private fun FinancialPeriodReport(
    orders: List<SewingOrder>,
    garments: List<Garment>,
    payments: List<Payment>,
    repairPayments: List<RepairPayment>,
    expenses: List<Expense>,
    repairExpenses: List<RepairExpense>,
    staffPayments: List<StaffPayment>,
    staffMembers: List<StaffMember>
) {
    var fromDate by remember { mutableStateOf(JalaliDate.today().take(7) + "/01") }
    var toDate by remember { mutableStateOf(JalaliDate.today()) }
    val from = JalaliDate.normalize(fromDate).orEmpty()
    val to = JalaliDate.normalize(toDate).orEmpty()
    val validRange = from.isNotBlank() && to.isNotBlank() && from <= to
    val inRange: (String) -> Boolean = { raw -> JalaliDate.normalize(raw)?.let { validRange && it >= from && it <= to } == true }
    val sewingIncome = safeTomanTotal(payments.filter { inRange(it.paymentDateJalali) }.map { it.amountToman })
    val repairIncome = safeTomanTotal(repairPayments.filter { inRange(it.paymentDateJalali) }.map { it.amountToman })
    // خرج‌کار ثبت‌شده برای مشتریان، جدا از دریافتی نقدی گزارش می‌شود تا با پرداخت‌ها دوباره‌شماری نشود.
    val periodOrderIds = orders.filter { inRange(JalaliDate.dateOf(it.createdAt)) }.map { it.id }.toSet()
    val customerSuppliesCharges = safeTomanTotal(garments.filter { it.orderId in periodOrderIds }.map { it.suppliesCostToman })
    val periodExpenses = expenses.filter { inRange(it.expenseDateJalali) }
    val normalExpenses = safeTomanTotal(periodExpenses.map { it.amountToman })
    val periodRepairExpenses = repairExpenses.filter { inRange(it.expenseDateJalali) }
    val repairExpenseTotal = safeTomanTotal(periodRepairExpenses.map { it.amountToman })
    val allOperatingExpenses = safeTomanTotal(listOf(normalExpenses, repairExpenseTotal))
    val payroll = staffPayments.filter { inRange(it.paymentDateJalali) }
    val payrollTotal = safeTomanTotal(payroll.map { it.amountToman })
    val totalIncome = safeTomanTotal(listOf(sewingIncome, repairIncome))
    val categoryTotals = (periodExpenses.groupBy { it.category.ifBlank { "سایر" } }.mapValues { (_, rows) -> safeTomanTotal(rows.map { it.amountToman }) } + mapOf("هزینه تعمیرات" to repairExpenseTotal)).toList().sortedByDescending { it.second }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("گزارش مالی بازه دلخواه", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(fromDate, { fromDate = it }, modifier = Modifier.weight(1f), label = { Text("از تاریخ") }, singleLine = true)
                OutlinedTextField(toDate, { toDate = it }, modifier = Modifier.weight(1f), label = { Text("تا تاریخ") }, singleLine = true)
            }
            Text("تاریخ‌ها شمسی و با قالب سال/ماه/روز باشند.", style = MaterialTheme.typography.bodySmall)
            if (!validRange) {
                Text("بازه تاریخ معتبر نیست؛ تاریخ شروع و پایان را بررسی کن.", color = MaterialTheme.colorScheme.error)
            } else {
                ReportLine("دریافتی سفارش‌های دوخت", sewingIncome)
                ReportLine("خرج‌کار ثبت‌شده برای دریافت از مشتری", customerSuppliesCharges)
                Text("مبلغ خرج‌کار جدا از دریافتی نقدی نمایش داده شده و در جمع درآمد نقدی دوباره محاسبه نمی‌شود.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ReportLine("دریافتی تعمیرات", repairIncome)
                ReportLine("مجموع درآمد نقدی", totalIncome, emphasize = true)
                HorizontalDivider()
                Text("هزینه‌های ثبت‌شده به تفکیک دسته", style = MaterialTheme.typography.titleSmall)
                if (categoryTotals.isEmpty()) Text("هزینه‌ای در این بازه ثبت نشده است.")
                categoryTotals.forEach { (category, amount) -> ReportLine(category, amount) }
                ReportLine("هزینه‌های ثابت", safeTomanTotal(periodExpenses.filter { ExpenseCalculator.normalizeType(it.expenseType) == ExpenseCalculator.FIXED }.map { it.amountToman }))
                ReportLine("هزینه‌های متغیر", safeTomanTotal(periodExpenses.filter { ExpenseCalculator.normalizeType(it.expenseType) != ExpenseCalculator.FIXED }.map { it.amountToman }))
                ReportLine("هزینه‌های مستقیم تعمیرات", repairExpenseTotal)
                ReportLine("جمع هزینه‌های جاری و تعمیرات", allOperatingExpenses, emphasize = true)
                Text("حقوق پرداختی به تفکیک کارکنان", style = MaterialTheme.typography.titleSmall)
                if (payroll.isEmpty()) Text("پرداخت حقوقی در این بازه ثبت نشده است.")
                staffMembers.forEach { member ->
                    val amount = safeTomanTotal(payroll.filter { it.staffId == member.id }.map { it.amountToman })
                    if (amount > 0L) ReportLine(member.fullName, amount)
                }
                ReportLine("جمع حقوق پرداختی", payrollTotal, emphasize = true)
                ReportLine("کل هزینه‌ها با احتساب تعمیرات و حقوق", allOperatingExpenses + payrollTotal, emphasize = true)
                ReportLine("خالص درآمد پس از هزینه و حقوق", totalIncome - allOperatingExpenses - payrollTotal, emphasize = true)
            }
        }
    }
}

@Composable
private fun ReportsScreen(
    customers: List<Customer>,
    orders: List<SewingOrder>,
    garments: List<Garment>,
    sewingPatterns: List<SewingPattern>,
    payments: List<Payment>,
    expenses: List<Expense>,
    stageHistory: List<GarmentStageHistory>,
    repairs: List<RepairOrder>,
    repairPayments: List<RepairPayment>,
    repairExpenses: List<RepairExpense>,
    customerMeasurements: List<CustomerMeasurement>,
    orderSnapshots: List<OrderMeasurementSnapshot>,
    corrections: List<GarmentCorrection>,
    paymentHistory: List<PaymentHistory>,
    repairPaymentHistory: List<RepairPaymentHistory>,
    stageChecks: List<GarmentStageCheck>,
    staffMembers: List<StaffMember>,
    staffPayments: List<StaffPayment>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val today = JalaliDate.today()
    val totalWage = safeTomanTotal(orders.map { it.wageToman })
    val totalPaid = safeTomanTotal(payments.map { it.amountToman })
    val balance = totalWage - totalPaid
    val totalExpenses = ExpenseCalculator.total(expenses)
    val repairWages = repairs.fold(0L) { total, repair ->
        if (Long.MAX_VALUE - total < repair.priceToman.coerceAtLeast(0L)) Long.MAX_VALUE else total + repair.priceToman.coerceAtLeast(0L)
    }
    val repairReceived = repairPayments.fold(0L) { total, payment ->
        if (Long.MAX_VALUE - total < payment.amountToman.coerceAtLeast(0L)) Long.MAX_VALUE else total + payment.amountToman.coerceAtLeast(0L)
    }
    val allReceived = if (Long.MAX_VALUE - totalPaid < repairReceived) Long.MAX_VALUE else totalPaid + repairReceived
    val sewingNetCash = ExpenseCalculator.netCashAfterExpenses(payments, expenses)
    val cashAfterExpenses = when {
        repairReceived > 0L && sewingNetCash > Long.MAX_VALUE - repairReceived -> Long.MAX_VALUE
        repairReceived > 0L && sewingNetCash < Long.MIN_VALUE + repairReceived -> Long.MIN_VALUE
        else -> sewingNetCash + repairReceived
    }
    val monthlyExpenses = ExpenseCalculator.byMonth(expenses).toList().sortedByDescending { it.first }
    val expenseCategories = ExpenseCalculator.byCategory(expenses).toList().sortedByDescending { it.second }
    val fixedExpenses = ExpenseCalculator.totalByType(expenses, ExpenseCalculator.FIXED)
    val variableExpenses = ExpenseCalculator.totalByType(expenses, ExpenseCalculator.VARIABLE)
    val monthlyCashSummary = ExpenseCalculator.monthlyCashSummary(payments, expenses, repairPayments, repairExpenses, staffPayments)
    val ready = garments.count { it.stage == GarmentWorkflowStages.READY_FOR_DELIVERY }
    val delivered = garments.count { GarmentWorkflowStages.isDelivered(it.stage) }
    val active = garments.size - ready - delivered
    val monthlyDeliverySummary = DeliveryReportCalculator.build(orders, garments, JalaliDate::monthOf)
    val todayStageActivity = StageHistoryCalculator.byPeriod(stageHistory, JalaliDate::dateOf).firstOrNull { it.period == today }
    val monthlyStageActivity = StageHistoryCalculator.byPeriod(stageHistory, JalaliDate::monthOf)
    val garmentCountByStage = garments.groupingBy { it.stage }.eachCount()
    val deliveryDeadlineRows = buildList<Triple<SewingOrder, Garment?, String>> {
        orders.forEach { order ->
            val related = garments.filter { it.orderId == order.id }
            val orderDue = JalaliDate.normalize(order.dueDateJalali)
            if (related.isEmpty()) {
                orderDue?.let { add(Triple(order, null, it)) }
            } else {
                related.filterNot { GarmentWorkflowStages.isDelivered(it.stage) }.forEach { garment ->
                    (JalaliDate.normalize(garment.dueDateJalali) ?: orderDue)?.let { date ->
                        add(Triple(order, garment, date))
                    }
                }
            }
        }
    }
    val overdueOrders = deliveryDeadlineRows.filter { it.third < today }.sortedBy { it.third }
    val upcomingOrders = deliveryDeadlineRows.filter { row ->
        val days = jalaliDaysUntil(row.third)
        days != null && days in 0..7
    }.sortedBy { it.third }
    val normalizedPayments = payments.mapNotNull { payment ->
        JalaliDate.normalize(payment.paymentDateJalali)?.let { normalized -> payment to normalized }
    }
    val monthlyPayments = normalizedPayments
        .groupBy { it.second.substring(0, 7) }
        .mapValues { (_, rows) -> safeTomanTotal(rows.map { it.first.amountToman }) }
        .toList().sortedByDescending { it.first }
    val yearlyPayments = normalizedPayments
        .groupBy { it.second.substring(0, 4) }
        .mapValues { (_, rows) -> safeTomanTotal(rows.map { it.first.amountToman }) }
        .toList().sortedByDescending { it.first }
    val integrityIssues = remember(customers, orders, garments, payments, expenses) {
        DataIntegrityAudit.inspect(
        customers, orders, garments, payments, expenses,
        repairs = repairs, repairPayments = repairPayments, repairExpenses = repairExpenses,
        stageHistory = stageHistory, orderSnapshots = orderSnapshots, corrections = corrections,
        paymentHistory = paymentHistory, repairPaymentHistory = repairPaymentHistory, stageChecks = stageChecks
    )
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                    writer.write(CsvReport.build(
                        customers, orders, garments, payments, expenses, stageHistory, repairs, repairPayments,
                        repairExpenses, customerMeasurements, orderSnapshots, corrections, paymentHistory,
                        repairPaymentHistory, stageChecks, staffMembers, staffPayments
                    ))
                } ?: error("امکان نوشتن فایل وجود ندارد")
            }.onSuccess {
                android.widget.Toast.makeText(context, "گزارش CSV ذخیره شد.", android.widget.Toast.LENGTH_LONG).show()
            }.onFailure { error ->
                android.widget.Toast.makeText(context, "ذخیره گزارش ناموفق بود: ${error.localizedMessage}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("گزارش مدیریتی مزون", style = MaterialTheme.typography.titleLarge)
        Text("تاریخ امروز: $today", style = MaterialTheme.typography.bodySmall)
        ProductionSearchReport(customers = customers, orders = orders, garments = garments, sewingPatterns = sewingPatterns)
        FinancialPeriodReport(orders = orders, garments = garments, payments = payments, repairPayments = repairPayments, expenses = expenses, repairExpenses = repairExpenses, staffPayments = staffPayments, staffMembers = staffMembers)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetric("مشتریان", customers.size.toString(), Modifier.weight(1f))
            ReportMetric("سفارش‌ها", orders.size.toString(), Modifier.weight(1f))
            ReportMetric("قطعات لباس", garments.size.toString(), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetric("در جریان کار", active.toString(), Modifier.weight(1f))
            ReportMetric("در پرو دوم", ready.toString(), Modifier.weight(1f))
            ReportMetric("تحویل لباس", delivered.toString(), Modifier.weight(1f))
        }
        HorizontalDivider()
        Text("عملکرد کارگاه امروز", style = MaterialTheme.typography.titleMedium)
        Text("این آمار بر اساس تغییر مرحله‌هایی است که از نسخه ۰٫۲۷ به بعد ثبت شده‌اند؛ سوابق قدیمی به‌صورت حدسی وارد نشده‌اند.", style = MaterialTheme.typography.bodySmall)
        if (todayStageActivity == null) {
            Text("امروز هنوز تغییر مرحله‌ای ثبت نشده است.")
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportMetric("برش پارچه", todayStageActivity.cutCount.toString(), Modifier.weight(1f))
                ReportMetric("الگوسازی", todayStageActivity.sewingCount.toString(), Modifier.weight(1f))
                ReportMetric("تحویل لباس", todayStageActivity.deliveredCount.toString(), Modifier.weight(1f))
            }
            ReportLine("اندازه‌گیری و تحویل پارچه", todayStageActivity.measurementAndFabricCount.toLong())
            ReportLine("پرو اول", todayStageActivity.firstFittingCount.toLong())
            ReportLine("پرو دوم", todayStageActivity.deliveryReadyCount.toLong())
            ReportLine("کل رویدادهای ثبت‌شده", todayStageActivity.totalEvents.toLong())
        }
        Text("عملکرد ماهانه کارگاه", style = MaterialTheme.typography.titleMedium)
        if (monthlyStageActivity.isEmpty()) Text("هنوز تاریخچه مرحله‌ای برای گزارش ثبت نشده است.")
        monthlyStageActivity.take(12).forEach { activity ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(activity.period, style = MaterialTheme.typography.titleSmall)
                    ReportLine("برش‌خورده", activity.cutCount.toLong())
                    ReportLine("ورود به مرحله دوخت", activity.sewingCount.toLong())
                    ReportLine("اندازه‌گیری و تحویل پارچه", activity.measurementAndFabricCount.toLong())
                    ReportLine("پرو اول", activity.firstFittingCount.toLong())
                    ReportLine("پرو دوم", activity.deliveryReadyCount.toLong())
                    ReportLine("تحویل لباس", activity.deliveredCount.toLong())
                    ReportLine("مجموع رویدادهای ثبت‌شده", activity.totalEvents.toLong(), emphasize = true)
                }
            }
        }
        HorizontalDivider()
        Text("خلاصه مالی", style = MaterialTheme.typography.titleMedium)
        ReportLine("مجموع اجرت سفارش‌ها", totalWage)
        ReportLine("مجموع دریافتی دوخت", totalPaid)
        ReportLine("اجرت تعمیرات", repairWages)
        ReportLine("دریافتی تعمیرات", repairReceived)
        ReportLine("مانده تعمیرات", (repairWages - repairReceived).coerceAtLeast(0L))
        ReportLine("مجموع دریافتی دوخت و تعمیرات", allReceived, emphasize = true)
        ReportLine("مانده حساب سفارش‌های دوخت", balance, emphasize = true)
        ReportLine("مجموع هزینه‌های ثبت‌شده", totalExpenses)
        ReportLine("هزینه‌های ثابت", fixedExpenses)
        ReportLine("هزینه‌های متغیر", variableExpenses)
        ReportLine("دریافتی منهای هزینه‌ها (خالص نقدی کل دوره)", cashAfterExpenses, emphasize = true)
        Text("گزارش سفارش‌های تکمیل و تحویل لباس به تفکیک ماه", style = MaterialTheme.typography.titleMedium)
        Text(
            "اجرت سفارش فقط در ماهی ثبت می‌شود که همه لباس‌های آن تحویل شده باشند. برای لباس‌های تحویل‌شده پیش از این نسخه، تاریخ تحویل قابل بازیابی نیست و در گزارش ماهانه وارد نمی‌شوند.",
            style = MaterialTheme.typography.bodySmall
        )
        if (monthlyDeliverySummary.isEmpty()) Text("هنوز تحویل تاریخ‌دار قابل گزارش ثبت نشده است.")
        monthlyDeliverySummary.take(12).forEach { summary ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(summary.month, style = MaterialTheme.typography.titleSmall)
                    ReportLine("سفارش‌های تکمیل‌شده", summary.completedOrderCount.toLong())
                    ReportLine("لباس‌های تحویل‌لباس‌شده", summary.deliveredGarmentCount.toLong())
                    ReportLine("اجرت سفارش‌های تکمیل‌شده", summary.completedOrderWageToman, emphasize = true)
                }
            }
        }
        Text("گردش نقدی ماهانه (بر اساس تاریخ پرداخت و هزینه)", style = MaterialTheme.typography.titleMedium)
        Text("این گزارش جریان نقدی ثبت‌شده است؛ پیش‌پرداخت‌ها نیز در ماه دریافت شمرده می‌شوند و با سود حسابداری یکسان نیست.", style = MaterialTheme.typography.bodySmall)
        if (monthlyCashSummary.isEmpty()) Text("برای گزارش ماهانه اطلاعات تاریخ‌دار کافی وجود ندارد.")
        monthlyCashSummary.take(12).forEach { summary ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(summary.month, style = MaterialTheme.typography.titleSmall)
                    ReportLine("دریافتی دوخت", summary.received)
                    ReportLine("دریافتی تعمیرات", summary.repairReceived)
                    ReportLine("هزینه ثابت مزون", summary.fixedExpenses)
                    ReportLine("هزینه متغیر مزون", summary.variableExpenses)
                    ReportLine("هزینه تعمیرات", summary.repairExpenses)
                    ReportLine("حقوق پرداختی", summary.payrollExpenses)
                    ReportLine("خالص جریان نقدی", summary.netCash, emphasize = true)
                }
            }
        }
        Text("هزینه به تفکیک ماه شمسی", style = MaterialTheme.typography.titleMedium)
        if (monthlyExpenses.isEmpty()) Text("هزینه تاریخ‌دار ثبت نشده است.")
        monthlyExpenses.take(12).forEach { (month, amount) -> ReportLine(month, amount) }
        Text("هزینه به تفکیک دسته‌بندی", style = MaterialTheme.typography.titleMedium)
        if (expenseCategories.isEmpty()) Text("هزینه‌ای ثبت نشده است.")
        expenseCategories.forEach { (category, amount) -> ReportLine(category, amount) }
        HorizontalDivider()
        CustomerAccountSection(
            customers = customers,
            orders = orders,
            garments = garments,
            payments = payments
        )
        HorizontalDivider()
        CustomerPerformanceSection(
            customers = customers,
            orders = orders,
            garments = garments,
            payments = payments
        )
        HorizontalDivider()
        Text("دریافتی به تفکیک سال شمسی", style = MaterialTheme.typography.titleMedium)
        if (yearlyPayments.isEmpty()) Text("هنوز پرداخت تاریخ‌دار ثبت نشده است.")
        yearlyPayments.forEach { (year, amount) -> ReportLine(year, amount) }
        Text("دریافتی به تفکیک ماه شمسی", style = MaterialTheme.typography.titleMedium)
        if (monthlyPayments.isEmpty()) Text("اطلاعاتی برای نمایش وجود ندارد.")
        monthlyPayments.take(12).forEach { (month, amount) -> ReportLine(month, amount) }
        HorizontalDivider()
        Text("وضعیت مراحل دوخت", style = MaterialTheme.typography.titleMedium)
        if (garments.isEmpty()) {
            Text("هنوز لباسی در بخش مراحل دوخت ثبت نشده است.")
        } else {
            garmentCountByStage.toList().sortedByDescending { it.second }.forEach { (stage, count) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stage)
                    Text(count.toString(), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        HorizontalDivider()
        Text("موعدهای تحویل", style = MaterialTheme.typography.titleMedium)
        Text("برای ${deliveryDeadlineRows.size} لباس/سفارش، موعد معتبر ثبت شده است.")
        ReportMetric("سفارش‌های عقب‌افتاده", overdueOrders.size.toString(), Modifier.fillMaxWidth())
        if (overdueOrders.isEmpty()) {
            Text("سفارش عقب‌افتاده‌ای شناسایی نشد.")
        } else {
            overdueOrders.forEach { (order, garment, date) ->
                val customerName = customers.firstOrNull { it.id == order.customerId }?.fullName ?: "مشتری نامشخص"
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text(garment?.garmentName ?: order.title, style = MaterialTheme.typography.titleSmall)
                        Text("$customerName • موعد: $date • سفارش: ${order.title}")
                        Text("اجرت: ${"%,d".format(garment?.wageToman ?: order.wageToman)} تومان", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        HorizontalDivider()
        Text("یادآوری پرو و تحویل", style = MaterialTheme.typography.titleMedium)
        Text("سفارش‌های تحویل‌نشده‌ای که موعدشان امروز یا طی ۷ روز آینده است.", style = MaterialTheme.typography.bodySmall)
        ReportMetric("موعدهای نزدیک", upcomingOrders.size.toString(), Modifier.fillMaxWidth())
        if (upcomingOrders.isEmpty()) {
            Text("در ۷ روز آینده موعد فعالی ثبت نشده است.")
        } else {
            upcomingOrders.forEach { (order, garment, date) ->
                val customer = customers.firstOrNull { it.id == order.customerId }
                val days = jalaliDaysUntil(date)
                val whenText = when (days) { 0 -> "موعد امروز"; 1 -> "فردا"; else -> "تا موعد $days روز" }
                val garmentLabel = garment?.garmentName ?: order.title
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(garmentLabel, style = MaterialTheme.typography.titleSmall)
                        Text("${customer?.fullName ?: "مشتری نامشخص"} • $date • $whenText • سفارش: ${order.title}")
                        Text("اجرت: ${"%,d".format(garment?.wageToman ?: order.wageToman)} تومان", style = MaterialTheme.typography.bodySmall)
                        if (!customer?.phone.isNullOrBlank()) {
                            OutlinedButton(onClick = {
                                val message = "سلام ${customer?.fullName ?: ""}، یادآوری تحویل ${garmentLabel} از سفارش ${order.title} مزون مصطفوی؛ موعد ثبت‌شده $date است. با تشکر"
                                val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${customer?.phone}" )).apply { putExtra("sms_body", message) }
                                runCatching { context.startActivity(sms) }
                            }) { Text("ارسال یادآوری پیامکی") }
                        } else {
                            Text("شماره تماس ثبت نشده است؛ برای پیامک، شماره مشتری را تکمیل کنید.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        HorizontalDivider()
        Text("بازبینی سلامت اطلاعات", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetric("خطاهای مهم", integrityIssues.count { it.severity == AuditSeverity.ERROR }.toString(), Modifier.weight(1f))
            ReportMetric("هشدارها", integrityIssues.count { it.severity == AuditSeverity.WARNING }.toString(), Modifier.weight(1f))
        }
        if (integrityIssues.isEmpty()) {
            Text("مورد مشکوکی در ارتباط اطلاعات مشتری، سفارش، لباس و پرداخت پیدا نشد.", color = MaterialTheme.colorScheme.primary)
        } else {
            Text("این بخش فقط موارد مشکوک را گزارش می‌کند و هیچ اطلاعاتی را خودکار تغییر یا حذف نمی‌کند.", style = MaterialTheme.typography.bodySmall)
            integrityIssues.take(40).forEach { finding ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("${finding.recordType} #${finding.recordId} • ${if (finding.severity == AuditSeverity.ERROR) "نیازمند بررسی" else "هشدار"}", style = MaterialTheme.typography.titleSmall,
                            color = if (finding.severity == AuditSeverity.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        Text(finding.message, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (integrityIssues.size > 40) Text("۴۰ مورد از ${integrityIssues.size} مورد نمایش داده شد.", style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(
            onClick = { exportLauncher.launch("MostafaviSewing_Report.csv") },
            modifier = Modifier.fillMaxWidth()
        ) { Text("خروجی اکسل‌خوان (CSV) از اطلاعات مزون") }
        Text(
            "گزارش CSV شامل مشتریان، سفارش‌ها، لباس‌ها، پرداخت‌های دوخت و تعمیرات، تعمیرات و هزینه‌هاست. فایل را مانند هر گزارش مالی محرمانه نگهداری کنید.",
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            "ارقام مالی بر اساس اجرت کل سفارش‌ها و همه پرداخت‌های ثبت‌شده محاسبه می‌شوند. اگر برای یک سفارش چند لباس ثبت شده باشد، اجرت همان سفارش فقط یک‌بار شمرده می‌شود. سفارش عقب‌افتاده یعنی موعد آن قبل از امروز است و دست‌کم یک لباس هنوز تحویل نشده؛ اگر سفارش لباس نداشته باشد نیز عقب‌افتاده محسوب می‌شود.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun CustomerPerformanceSection(
    customers: List<Customer>,
    orders: List<SewingOrder>,
    garments: List<Garment>,
    payments: List<Payment>
) {
    Text("عملکرد مشتریان", style = MaterialTheme.typography.titleMedium)
    Text(
        "خلاصه مادام‌العمر سفارش‌ها و وضعیت لباس‌های هر مشتری؛ این بخش فقط گزارش است و اطلاعاتی را تغییر نمی‌دهد.",
        style = MaterialTheme.typography.bodySmall
    )
    val summaries = CustomerPerformanceCalculator.build(customers, orders, garments, payments)
        .sortedWith(compareByDescending<CustomerPerformanceSummary> { it.orderCount }
            .thenByDescending { it.totalPaidToman }
            .thenBy { it.customerName })
    if (summaries.isEmpty()) {
        Text("مشتری‌ای برای گزارش وجود ندارد.")
    } else {
        summaries.take(10).forEach { summary ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(summary.customerName, style = MaterialTheme.typography.titleSmall)
                    if (summary.phone.isNotBlank()) Text(summary.phone, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${summary.orderCount} سفارش • ${summary.garmentCount} لباس")
                        Text("${summary.deliveredGarmentCount} تحویل لباس")
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("پرو دوم: ${summary.readyGarmentCount}")
                        Text("پرداخت: ${"%,d".format(summary.totalPaidToman)} تومان")
                    }
                    ReportLine("مانده حساب", summary.balanceToman, emphasize = true)
                }
            }
        }
        if (summaries.size > 10) {
            Text("۱۰ مشتری نخست از ${summaries.size} مشتری، بر اساس تعداد سفارش نمایش داده شده‌اند.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CustomerAccountSection(
    customers: List<Customer>,
    orders: List<SewingOrder>,
    garments: List<Garment>,
    payments: List<Payment>
) {
    var expandedCustomerId by remember { mutableStateOf<Long?>(null) }
    var searchText by remember { mutableStateOf("") }
    var accountFilter by remember { mutableStateOf("همه") }
    val accountRows = customers.map { customer ->
        val base = AccountCalculator.forCustomer(customer, orders, payments)
        val customerGarments = garments.filter { garment -> orders.any { it.id == garment.orderId && it.customerId == customer.id } }
        val supplies = safeTomanTotal(customerGarments.map { it.suppliesCostToman })
        val totalCharge = safeTomanTotal(listOf(base.wageToman, supplies))
        customer to base.copy(wageToman = totalCharge, balanceToman = safeTomanSubtract(totalCharge, base.paidToman))
    }
    val receivables = accountRows.asSequence()
        .map { it.second.balanceToman }
        .filter { it > 0L }
        .fold(0L) { total, amount ->
            if (Long.MAX_VALUE - total < amount) Long.MAX_VALUE else total + amount
        }
    val customerCredits = accountRows.asSequence()
        .map { it.second.balanceToman }
        .filter { it < 0L }
        .fold(0L) { total, balance ->
            val credit = if (balance == Long.MIN_VALUE) Long.MAX_VALUE else -balance
            if (Long.MAX_VALUE - total < credit) Long.MAX_VALUE else total + credit
        }
    val settledCount = accountRows.count { it.second.balanceToman == 0L && it.second.orderCount > 0 }
    val debtorCount = accountRows.count { it.second.balanceToman > 0L }
    val creditCount = accountRows.count { it.second.balanceToman < 0L }
    Text("داشبورد مالی و صورتحساب مشتریان", style = MaterialTheme.typography.titleMedium)
    Text(
        "مانده هر مشتری از مجموع اجرت دوخت و خرج‌کار قابل دریافت از مشتری، منهای تمام پرداخت‌های ثبت‌شده محاسبه می‌شود. عدد منفی به معنی بستانکاری مشتری است.",
        style = MaterialTheme.typography.bodySmall
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetric("طلب مزون", "%,d".format(receivables), Modifier.weight(1f))
            ReportMetric("بستانکاری مشتریان", "%,d".format(customerCredits), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetric("بدهکار", debtorCount.toString(), Modifier.weight(1f))
            ReportMetric("تسویه‌شده", settledCount.toString(), Modifier.weight(1f))
            ReportMetric("بستانکار", creditCount.toString(), Modifier.weight(1f))
        }
    }
    OutlinedTextField(
        value = searchText,
        onValueChange = { searchText = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("جست‌وجوی نام یا شماره مشتری") },
        singleLine = true
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("همه", "بدهکار", "تسویه‌شده", "بستانکار").forEach { filter ->
            FilterChip(selected = accountFilter == filter, onClick = { accountFilter = filter }, label = { Text(filter) })
        }
    }
    if (customers.isEmpty()) {
        Text("هنوز مشتری‌ای ثبت نشده است.")
        return
    }
    val visibleCustomers = accountRows.filter { (customer, account) ->
        val matchesSearch = customer.fullName.contains(searchText.trim(), ignoreCase = true) || customer.phone.contains(searchText.trim())
        val matchesFilter = when (accountFilter) {
            "بدهکار" -> account.balanceToman > 0L
            "تسویه‌شده" -> account.balanceToman == 0L && account.orderCount > 0
            "بستانکار" -> account.balanceToman < 0L
            else -> true
        }
        matchesSearch && matchesFilter
    }.sortedWith(compareByDescending<Pair<Customer, CustomerAccountSummary>> { it.second.balanceToman > 0L }
        .thenByDescending { it.second.balanceToman }.thenBy { it.first.fullName })
    if (visibleCustomers.isEmpty()) Text("مشتری‌ای با این جست‌وجو و فیلتر پیدا نشد.")
    visibleCustomers.forEach { (customer, account) ->
        val customerOrders = orders.filter { it.customerId == customer.id }
        val customerPayments = payments.filter { payment -> customerOrders.any { it.id == payment.orderId } }
        val wage = account.wageToman
        val paid = account.paidToman
        val remaining = account.balanceToman
        val expanded = expandedCustomerId == customer.id
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(customer.fullName, style = MaterialTheme.typography.titleSmall)
                        if (customer.phone.isNotBlank()) Text(customer.phone, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = {
                        expandedCustomerId = if (expanded) null else customer.id
                    }) { Text(if (expanded) "بستن" else "جزئیات") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${customerOrders.size} سفارش", style = MaterialTheme.typography.bodySmall)
                    Text("مانده: ${"%,d".format(remaining)} تومان", style = MaterialTheme.typography.titleSmall)
                }
                if (expanded) {
                    HorizontalDivider()
                    ReportLine("مجموع اجرت و خرج‌کار قابل دریافت", wage)
                    ReportLine("مجموع پرداخت", paid)
                    ReportLine("مانده", remaining, emphasize = true)
                    if (customerOrders.isEmpty()) {
                        Text("برای این مشتری سفارشی ثبت نشده است.")
                    } else {
                        customerOrders.sortedByDescending { it.createdAt }.forEach { order ->
                            val orderPayments = customerPayments.filter { it.orderId == order.id }
                            val orderAccount = AccountCalculator.forOrder(order, orderPayments)
                            val orderPaid = orderAccount.paidToman
                            val orderGarments = garments.filter { it.orderId == order.id }
                            val orderSupplies = safeTomanTotal(orderGarments.map { it.suppliesCostToman })
                            val orderChargeTotal = safeTomanTotal(listOf(order.wageToman, orderSupplies))
                            val orderBalance = safeTomanSubtract(orderChargeTotal, orderPaid)
                            HorizontalDivider()
                            Text(order.title, style = MaterialTheme.typography.titleSmall)
                            Text("موعد: ${order.dueDateJalali.ifBlank { "ثبت نشده" }}")
                            ReportLine("اجرت دوخت", order.wageToman)
                            ReportLine("خرج‌کار قابل دریافت", orderSupplies)
                            ReportLine("جمع قابل دریافت", orderChargeTotal, emphasize = true)
                            ReportLine("پرداخت‌شده", orderPaid)
                            ReportLine("مانده سفارش", orderBalance, emphasize = true)
                            if (orderGarments.isNotEmpty()) {
                                Text("وضعیت لباس‌ها:", style = MaterialTheme.typography.bodySmall)
                                orderGarments.forEach { garment ->
                                    Text("• ${garment.garmentName}: ${garment.stage}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (orderPayments.isNotEmpty()) {
                                Text("سوابق پرداخت:", style = MaterialTheme.typography.bodySmall)
                                orderPayments.sortedByDescending { it.createdAt }.forEach { payment ->
                                    Text(
                                        "• ${payment.paymentDateJalali}: ${"%,d".format(payment.amountToman)} تومان${if (payment.note.isNotBlank()) " — ${payment.note}" else ""}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            } else {
                                Text("برای این سفارش پرداختی ثبت نشده است.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ReportLine(label: String, amount: Long, emphasize: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = if (emphasize) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
        Text(
            "%,d تومان".format(amount),
            style = if (emphasize) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
        )
    }
}


private data class FittingDeliveryReminderRow(
    val date: String,
    val title: String,
    val detail: String,
    val overdue: Boolean,
    val phone: String = "",
    val debtAmountToman: Long = 0L
)

@Composable
private fun FittingDeliveryReminderScreen(
    orders: List<SewingOrder>,
    garments: List<Garment>,
    customers: List<Customer>,
    modifier: Modifier = Modifier
) {
    val today = JalaliDate.today()
    var selectedReminderDate by remember { mutableStateOf("") }
    var reminderSearch by remember { mutableStateOf("") }
    // Show only dates explicitly entered by the user. Never invent or persist suggested dates.
    val rows = buildList {
        orders.forEach { order ->
            val customer = customers.firstOrNull { it.id == order.customerId }
            val related = garments.filter { it.orderId == order.id }
            val active = related.filterNot { GarmentWorkflowStages.isDelivered(it.stage) }
            val orderDue = JalaliDate.normalize(order.dueDateJalali)
            if (related.isEmpty() && orderDue != null) {
                add(FittingDeliveryReminderRow(orderDue, "موعد تحویل سفارش", "${customer?.fullName.orEmpty()} • ${order.title}${customer?.phone?.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()}", orderDue < today))
            } else {
                // Each active garment uses its own saved date; legacy/blank dates fall back to the order date.
                active.forEach { garment ->
                    val garmentDue = JalaliDate.normalize(garment.dueDateJalali) ?: orderDue
                    if (garmentDue != null) {
                        val deliveryDetail = "${customer?.fullName.orEmpty()} • ${customer?.phone?.takeIf { it.isNotBlank() }?.let { "$it • " }.orEmpty()}${garment.garmentName} • ${order.title}"
                        add(FittingDeliveryReminderRow(garmentDue, "موعد تحویل ${garment.garmentName}", deliveryDetail, garmentDue < today))
                    }
                }
            }
            active.forEach { garment ->
                val stageIndex = GarmentWorkflowStages.indexOf(garment.stage)
                val customerLabel = "${customer?.fullName.orEmpty()} • ${customer?.phone?.takeIf { it.isNotBlank() }?.let { "$it • " }.orEmpty()}${garment.garmentName} • ${order.title}"
                if (stageIndex in 0..3) {
                    JalaliDate.normalize(garment.cuttingDateJalali)?.let { date ->
                        add(FittingDeliveryReminderRow(date, "برش", customerLabel, date < today))
                    }
                }
                listOf(
                    Triple(garment.firstFittingDateJalali, "پرو اول", 4),
                    Triple(garment.secondFittingDateJalali, "پرو دوم", 5),
                    Triple(garment.thirdFittingDateJalali, "پرو سوم", 6)
                ).forEach { (raw, label, lastStage) ->
                    if (stageIndex <= lastStage) {
                        JalaliDate.normalize(raw)?.let { date ->
                            add(FittingDeliveryReminderRow(date, label, customerLabel, date < today))
                        }
                    }
                }
            }
        }
    }.sortedWith(compareBy<FittingDeliveryReminderRow> { it.date }.thenBy { it.title })

    // Daily workload uses only dates explicitly saved on active orders and garments.
    val dailyStatus = buildList {
        orders.forEach { order ->
            val orderGarments = garments.filter { it.orderId == order.id }
            val activeGarments = orderGarments.filterNot { GarmentWorkflowStages.isDelivered(it.stage) }
            val orderDue = JalaliDate.normalize(order.dueDateJalali)
            if (orderGarments.isEmpty()) {
                orderDue?.takeIf { it >= today }?.let { date -> add(Triple(date, "order:${order.id}", "تحویل")) }
            } else {
                activeGarments.forEach { garment ->
                    val date = JalaliDate.normalize(garment.dueDateJalali) ?: orderDue
                    date?.takeIf { it >= today }?.let { add(Triple(it, "garment:${garment.id}", "تحویل")) }
                }
            }
            activeGarments.forEach { garment ->
                val garmentKey = "garment:${garment.id}"
                val stageIndex = GarmentWorkflowStages.indexOf(garment.stage)
                if (stageIndex in 0..3) {
                    JalaliDate.normalize(garment.cuttingDateJalali)?.let { if (it >= today) add(Triple(it, garmentKey, "برش")) }
                }
                if (stageIndex in 0..4) {
                    JalaliDate.normalize(garment.firstFittingDateJalali)?.let { if (it >= today) add(Triple(it, garmentKey, "پرو اول")) }
                }
                if (stageIndex in 0..5) {
                    JalaliDate.normalize(garment.secondFittingDateJalali)?.let { if (it >= today) add(Triple(it, garmentKey, "پرو دوم")) }
                }
                if (stageIndex in 0..6) {
                    JalaliDate.normalize(garment.thirdFittingDateJalali)?.let { if (it >= today) add(Triple(it, garmentKey, "پرو سوم")) }
                }
            }
        }
    }.groupBy { it.first }.toSortedMap().map { (date, tasks) ->
        val relatedGarmentKeys = tasks.map { it.second }.distinct()
        val cuttingCount = tasks.count { it.third == "برش" }
        val fittingCount = tasks.count { it.third.startsWith("پرو") }
        val deliveryCount = tasks.count { it.third == "تحویل" }
        Triple(date, relatedGarmentKeys.size, listOf(cuttingCount, fittingCount, deliveryCount))
    }
    val todayRows = rows.filter { it.date == today }
    val overdueRows = rows.filter { it.date < today }
    val upcomingRows = rows.filter { it.date > today }
    val scheduledGarmentCount = orders.sumOf { order ->
        val related = garments.filter { it.orderId == order.id }
        if (related.isEmpty()) {
            if (JalaliDate.normalize(order.dueDateJalali) != null) 1 else 0
        } else {
            related.count { garment ->
                !GarmentWorkflowStages.isDelivered(garment.stage) &&
                    (JalaliDate.normalize(garment.dueDateJalali) ?: JalaliDate.normalize(order.dueDateJalali)) != null
            }
        }
    }
    val lastReminderDate = rows.maxOfOrNull { it.date }
    val dateFilteredRows = if (selectedReminderDate.isBlank()) rows else rows.filter { it.date == selectedReminderDate }
    val visibleRows = dateFilteredRows.filter { item ->
        reminderSearch.isBlank() ||
            item.title.contains(reminderSearch.trim(), ignoreCase = true) ||
            item.detail.contains(reminderSearch.trim(), ignoreCase = true) ||
            item.date.contains(reminderSearch.trim(), ignoreCase = true)
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("یادآوری پرو و تحویل", style = MaterialTheme.typography.titleLarge)
        Text("تاریخ امروز: $today", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("خلاصه خودکار وضعیت سفارش‌ها", style = MaterialTheme.typography.titleMedium)
                Text("بازه بررسی: از امروز تا آخرین موعد ثبت‌شده ${lastReminderDate ?: "—"}")
                Text("موارد سررسید امروز: ${todayRows.size}")
                Text("یادآوری‌های آینده (مراحل و موعدها): ${upcomingRows.size}")
                Text("موارد معوق: ${overdueRows.size}", color = if (overdueRows.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Text("مجموع یادآوری‌های برنامه‌ریزی‌شده: ${rows.size}")
                Text("تعداد لباس‌های دارای موعد تحویل: $scheduledGarmentCount")
            }
        }
        Text("برنامه کارگاه بر اساس تاریخ‌های ثبت‌شده", style = MaterialTheme.typography.titleMedium)
        Text("فقط تاریخ‌هایی نمایش داده می‌شوند که خودت برای برش، پرو یا تحویل ثبت کرده‌ای. برای افزودن یا ویرایش تاریخ‌ها از «مراحل دوخت» و گزینه «ویرایش مشخصات لباس» استفاده کن.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (dailyStatus.isEmpty()) {
            Text("برای سفارش‌های فعال، تاریخ برش، پرو یا موعد تحویل ثبت‌شده‌ای وجود ندارد.")
        } else {
            dailyStatus.forEach { (date, garmentCount, stageCounts) ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(date, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("تعداد لباس‌ها: $garmentCount")
                        Text("کارهای برش برنامه‌ریزی‌شده: ${stageCounts[0]}")
                        Text("کارهای پرو برنامه‌ریزی‌شده: ${stageCounts[1]}")
                        Text("موعدهای تحویل لباس: ${stageCounts[2]}")
                    }
                }
            }
        }
        Text("جست‌وجوی مشتری، مدل یا تاریخ", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = reminderSearch,
            onValueChange = { reminderSearch = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("نام مشتری، شماره تماس، مدل یا تاریخ") },
            singleLine = true
        )
        Text("جست‌وجوی وضعیت در یک روز مشخص", style = MaterialTheme.typography.titleMedium)
        JalaliDatePickerField(
            value = selectedReminderDate,
            onValueChange = { selectedReminderDate = it },
            label = "انتخاب روز موردنظر"
        )
        if (selectedReminderDate.isNotBlank()) {
            TextButton(onClick = { selectedReminderDate = "" }) { Text("نمایش همه روزها") }
        }
        Text(if (selectedReminderDate.isBlank()) "همه موعدهای ثبت‌شده" else "موعدهای تاریخ $selectedReminderDate")
        Text("تعداد موارد مطابق جست‌وجو: ${visibleRows.size}", style = MaterialTheme.typography.bodySmall)
        if (visibleRows.isEmpty()) {
            Text(if (selectedReminderDate.isBlank()) "در حال حاضر موعد پرو یا تحویل ثبت‌شده‌ای وجود ندارد." else "برای این تاریخ موردی ثبت نشده است.")
        } else {
            visibleRows.forEach { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(item.title, fontWeight = FontWeight.SemiBold)
                            if (item.overdue) Text("معوق", color = MaterialTheme.colorScheme.error)
                        }
                        Text(item.detail)
                        Text("تاریخ: ${item.date}", color = if (item.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}


@Composable
private fun RateManagementScreen(
    sheets: List<RateSheet>,
    activeSheet: RateSheet?,
    rates: List<SewingRate>,
    modifier: Modifier = Modifier,
    onUpdateRate: (SewingRate) -> Unit,
    onCreateVersion: (String) -> Unit,
    onActivate: (RateSheet) -> Unit
) {
    var editing by remember { mutableStateOf<SewingRate?>(null) }
    var amountText by remember(editing?.id) { mutableStateOf(editing?.basePriceToman?.toString() ?: "") }
    var collarExtra by remember(editing?.id) { mutableStateOf(editing?.collarExtraToman?.toString() ?: "0") }
    var sleeveExtra by remember(editing?.id) { mutableStateOf(editing?.sleeveExtraToman?.toString() ?: "0") }
    var liningExtra by remember(editing?.id) { mutableStateOf(editing?.liningExtraToman?.toString() ?: "0") }
    var pocketExtra by remember(editing?.id) { mutableStateOf(editing?.pocketExtraToman?.toString() ?: "0") }
    var cuttingExtra by remember(editing?.id) { mutableStateOf(editing?.cuttingExtraToman?.toString() ?: "0") }
    var decorationExtra by remember(editing?.id) { mutableStateOf(editing?.decorationExtraToman?.toString() ?: "0") }
    var otherExtra by remember(editing?.id) { mutableStateOf(editing?.otherExtraToman?.toString() ?: "0") }
    var moderateDifficultyExtra by remember(editing?.id) { mutableStateOf(editing?.moderateDifficultyExtraToman?.toString() ?: "0") }
    var hardDifficultyExtra by remember(editing?.id) { mutableStateOf(editing?.hardDifficultyExtraToman?.toString() ?: "0") }
    fun parseRateAmount(value: String): Long = MoneyInput.parseNonNegative(value) ?: 0L
    var newVersion by remember { mutableStateOf(false) }
    var effectiveDate by remember { mutableStateOf("1405/09/01") }
    val money = remember { java.text.NumberFormat.getNumberInstance(java.util.Locale("fa", "IR")) }
    val context = LocalContext.current
    val shareCategoryText: (String, List<SewingRate>) -> Unit = { category, entries ->
        val content = buildString {
            appendLine("✂️ مزون مصطفوی")
            appendLine("نرخ اجرت دوخت • $category")
            appendLine("نسخه: ${activeSheet?.title ?: "نرخ‌نامه"}")
            appendLine("شروع اعتبار: ${activeSheet?.effectiveFromJalali ?: "—"}")
            appendLine("قیمت‌ها به تومان هستند و اجرت شروع دوخت را نشان می‌دهند.")
            appendLine("پارچه توسط مشتری تهیه می‌شود.")
            appendLine()
            entries.forEach { entry ->
                appendLine("• ${entry.model}: از ${money.format(entry.basePriceToman)} تومان")
                if (entry.moderateDifficultyExtraToman > 0) appendLine("  اضافه سختی متوسط: +${money.format(entry.moderateDifficultyExtraToman)} تومان")
                if (entry.hardDifficultyExtraToman > 0) appendLine("  اضافه سختی دشوار: +${money.format(entry.hardDifficultyExtraToman)} تومان")
            }
            appendLine()
            appendLine("قیمت نهایی پس از بررسی مدل، جنس پارچه و جزئیات دوخت تعیین می‌شود.")
            appendLine("مزون مصطفوی")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "نرخ اجرت دوخت $category - مزون مصطفوی")
            putExtra(Intent.EXTRA_TEXT, content)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "ارسال نرخ $category به‌صورت متن")) }
    }
    val shareCategoryImage: (String, List<SewingRate>) -> Unit = { category, entries ->
        runCatching {
            val lines = entries.map { entry ->
                buildString {
                    append("${entry.model} — ${money.format(entry.basePriceToman)} تومان")
                    if (entry.moderateDifficultyExtraToman > 0) append(" | متوسط +${money.format(entry.moderateDifficultyExtraToman)}")
                    if (entry.hardDifficultyExtraToman > 0) append(" | دشوار +${money.format(entry.hardDifficultyExtraToman)}")
                }
            }
            val uri = createRateCategoryImage(context, category, lines, activeSheet?.effectiveFromJalali ?: "—")
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(context.contentResolver, "نرخ‌نامه $category", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "ارسال تصویر نرخ $category"))
        }.onFailure { android.widget.Toast.makeText(context, "ساخت تصویر نرخ‌نامه ناموفق بود", android.widget.Toast.LENGTH_LONG).show() }
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("مدیریت نرخ‌نامه مزون", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("نرخ‌نامه فعال: ${activeSheet?.title ?: "ثبت نشده"} • اعتبار از ${activeSheet?.effectiveFromJalali ?: "—"}")
        Text("قیمت‌ها اجرت شروع دوخت هستند؛ هزینه پارچه مشتری در این مبالغ کسر نمی‌شود.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { effectiveDate = JalaliDate.today(); newVersion = true }, modifier = Modifier.fillMaxWidth()) { Text("ایجاد نسخه جدید از نرخ‌نامه فعلی") }
        Text("برای ارسال، گروه موردنظر مشتری را انتخاب کن:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text("آرشیو نسخه‌ها", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        sheets.forEach { sheet ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(sheet.title, fontWeight = FontWeight.SemiBold)
                        Text("شروع اعتبار: ${sheet.effectiveFromJalali}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (sheet.isActive) Text("فعال", color = MaterialTheme.colorScheme.primary)
                    else TextButton(onClick = { onActivate(sheet) }) { Text("فعال‌سازی") }
                }
            }
        }
        Text("نرخ‌های نسخه فعال", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        rates.groupBy { it.category }.forEach { (category, entries) ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(category, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    entries.forEach { rate ->
                        Row(Modifier.fillMaxWidth().clickable { editing = rate }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(rate.model, Modifier.weight(1f))
                            Text("${money.format(rate.basePriceToman)} تومان", fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { editing = rate }) { Text("ویرایش") }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { shareCategoryText(category, entries) }, modifier = Modifier.weight(1f)) { Text("ارسال متن") }
                        Button(onClick = { shareCategoryImage(category, entries) }, modifier = Modifier.weight(1f)) { Text("ارسال عکس") }
                    }
                }
            }
        }
        Text("برای ویرایش نرخ پایه و مبالغ تکمیلی هر مدل، ردیف آن را لمس کن. نسخه‌های قبلی جداگانه حفظ می‌شوند.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (editing != null) {
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("ویرایش اجرت شروع") },
            text = { Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(editing?.model.orEmpty())
                OutlinedTextField(value = amountText, onValueChange = { amountText = it }, label = { Text("اجرت پایه (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("مبالغ اضافه برای جزئیات دوخت", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(value = collarExtra, onValueChange = { collarExtra = it }, label = { Text("یقه (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = sleeveExtra, onValueChange = { sleeveExtra = it }, label = { Text("آستین (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = liningExtra, onValueChange = { liningExtra = it }, label = { Text("آستر (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pocketExtra, onValueChange = { pocketExtra = it }, label = { Text("جیب (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = cuttingExtra, onValueChange = { cuttingExtra = it }, label = { Text("برش و پیلی (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = decorationExtra, onValueChange = { decorationExtra = it }, label = { Text("تزئینات (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = otherExtra, onValueChange = { otherExtra = it }, label = { Text("سایر موارد (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                Text("اضافه اجرت سختی دوخت", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(value = moderateDifficultyExtra, onValueChange = { moderateDifficultyExtra = it }, label = { Text("سختی متوسط (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = hardDifficultyExtra, onValueChange = { hardDifficultyExtra = it }, label = { Text("سختی دشوار (تومان)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            } },
            confirmButton = { TextButton(onClick = {
                val amount = parseRateAmount(amountText)
                if (amount > 0) {
                    editing?.let { onUpdateRate(it.copy(
                        basePriceToman = amount,
                        collarExtraToman = parseRateAmount(collarExtra),
                        sleeveExtraToman = parseRateAmount(sleeveExtra),
                        liningExtraToman = parseRateAmount(liningExtra),
                        pocketExtraToman = parseRateAmount(pocketExtra),
                        cuttingExtraToman = parseRateAmount(cuttingExtra),
                        decorationExtraToman = parseRateAmount(decorationExtra),
                        otherExtraToman = parseRateAmount(otherExtra),
                        moderateDifficultyExtraToman = parseRateAmount(moderateDifficultyExtra),
                        hardDifficultyExtraToman = parseRateAmount(hardDifficultyExtra)
                    )) }
                    editing = null
                }
            }) { Text("ذخیره") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("انصراف") } })
    }
    if (newVersion) {
        AlertDialog(onDismissRequest = { newVersion = false }, title = { Text("نسخه جدید نرخ‌نامه") },
            text = { OutlinedTextField(value = effectiveDate, onValueChange = { effectiveDate = it }, label = { Text("تاریخ شروع اعتبار (شمسی)") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { if (effectiveDate.matches(Regex("\\d{4}/\\d{2}/\\d{2}"))) { onCreateVersion(effectiveDate); newVersion = false } }) { Text("ساخت نسخه") } },
            dismissButton = { TextButton(onClick = { newVersion = false }) { Text("انصراف") } })
    }
}

