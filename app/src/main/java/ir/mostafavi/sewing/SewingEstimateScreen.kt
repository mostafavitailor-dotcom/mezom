package ir.mostafavi.sewing

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import ir.mostafavi.sewing.data.*
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToLong

@Composable
fun SewingEstimateScreen(
    customers: List<Customer>,
    rates: List<SewingRate>,
    activeSheet: RateSheet?,
    estimates: List<SewingEstimate>,
    modifier: Modifier = Modifier,
    onSave: (SewingEstimate) -> Unit,
    onUpdate: (SewingEstimate) -> Unit,
    onDelete: (SewingEstimate) -> Unit
) {
    val context = LocalContext.current
    val money = remember { NumberFormat.getNumberInstance(Locale("fa", "IR")) }
    var editing by remember { mutableStateOf<SewingEstimate?>(null) }
    var questionStep by remember { mutableIntStateOf(-1) }
    var customerId by remember { mutableStateOf<Long?>(null) }
    var customerMenu by remember { mutableStateOf(false) }
    var categoryMenu by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf(rates.firstOrNull()?.category.orEmpty()) }
    var rateId by remember { mutableStateOf(rates.firstOrNull()?.id) }
    var photoUri by remember { mutableStateOf<String?>(null) }
    var pendingCamera by remember { mutableStateOf<Uri?>(null) }
    var fabric by remember { mutableStateOf("") }
    var collar by remember { mutableStateOf("") }; var sleeve by remember { mutableStateOf("") }
    var lining by remember { mutableStateOf("") }; var pockets by remember { mutableStateOf("") }
    var cutting by remember { mutableStateOf("") }; var decoration by remember { mutableStateOf("") }
    var other by remember { mutableStateOf("") }
    var collarFee by remember { mutableStateOf("0") }; var sleeveFee by remember { mutableStateOf("0") }
    var liningFee by remember { mutableStateOf("0") }; var pocketFee by remember { mutableStateOf("0") }
    var cuttingFee by remember { mutableStateOf("0") }; var decorationFee by remember { mutableStateOf("0") }
    var otherFee by remember { mutableStateOf("0") }; var approved by remember { mutableStateOf("") }
    var difficultyLevel by remember { mutableStateOf("معمولی") }
    var urgentPercent by remember { mutableIntStateOf(0) }

    fun amount(s: String): Long = s.map { c -> when (c) { in '۰'..'۹' -> c - '۰'; in '٠'..'٩' -> c - '٠'; else -> c } }
        .filter { it.isDigit() }.joinToString("").toLongOrNull() ?: 0L
    fun digits(s: String) = s.filter { it.isDigit() || it in '۰'..'۹' || it in '٠'..'٩' }
    val rate = rates.firstOrNull { it.id == rateId }
    // Editing an older estimate must retain its historical rate snapshot.
    // The active sheet may have changed since that estimate was created.
    val editingHistoricalRate = editing != null && (rate == null || rate.rateSheetId != editing?.rateSheetId)
    val base = if (editingHistoricalRate) editing?.basePriceToman ?: 0L else rate?.basePriceToman ?: editing?.basePriceToman ?: 0L
    val difficultyExtra = when (difficultyLevel) {
        "متوسط" -> if (editingHistoricalRate) editing?.difficultyExtraToman ?: 0L else rate?.moderateDifficultyExtraToman ?: editing?.difficultyExtraToman ?: 0L
        "دشوار" -> if (editingHistoricalRate) editing?.difficultyExtraToman ?: 0L else rate?.hardDifficultyExtraToman ?: editing?.difficultyExtraToman ?: 0L
        else -> 0L
    }
    val extras = amount(collarFee) + amount(sleeveFee) + amount(liningFee) + amount(pocketFee) + amount(cuttingFee) + amount(decorationFee) + amount(otherFee) + difficultyExtra
    val total = base + extras
    val selectedCustomer = customers.firstOrNull { it.id == customerId }
    val categoryOptions = rates.map { it.category }.distinct()
    val modelOptions = rates.filter { it.category == category }
    // Reuse a correction only when the complete set of garment details matches.
    // This prevents a correction for a different fabric/collar/sleeve from leaking
    // into an estimate that happens to use the same model and rate-sheet version.
    val currentRateSheetId = if (editing != null) editing?.rateSheetId else activeSheet?.id
    val currentDetails = listOf(fabric, collar, sleeve, lining, pockets, cutting, decoration, other)
        .map { it.trim() }
    val learnedExamples = estimates.filter { example ->
        if (example.id == editing?.id ||
            example.category != (rate?.category ?: editing?.category) ||
            example.model != (rate?.model ?: editing?.model) ||
            example.approvedPriceToman == null ||
            example.rateSheetId != currentRateSheetId ||
            example.difficultyLevel != difficultyLevel
        ) {
            false
        } else {
            val previousDetails = listOf(
                example.fabric, example.collarDetail, example.sleeveDetail, example.liningDetail,
                example.pocketDetail, example.cuttingDetail, example.decorationDetail, example.otherDetails
            ).map { it.trim() }
            currentDetails == previousDetails
        }
    }
    val learnedDeltas = learnedExamples.map { example ->
        val originalCalculated = example.basePriceToman + example.collarExtraToman + example.sleeveExtraToman +
            example.liningExtraToman + example.pocketExtraToman + example.cuttingExtraToman +
            example.decorationExtraToman + example.otherExtraToman + example.difficultyExtraToman
        example.approvedPriceToman!! - originalCalculated
    }.sorted()
    val learnedAdjustment = if (learnedDeltas.isEmpty()) 0L else learnedDeltas[learnedDeltas.size / 2]
    val learnedTotal = (total + learnedAdjustment).coerceAtLeast(0L)
    val urgentExtra = (learnedTotal * urgentPercent / 100.0).roundToLong()
    val suggestedTotal = learnedTotal + urgentExtra

    val questionTitle = when (questionStep) {
        0 -> "جنس و حالت پارچه چگونه است؟"
        1 -> "مدل یقه و جزئیات آن چیست؟"
        2 -> "مدل آستین و سرآستین چیست؟"
        3 -> "لباس آستر دارد؟ نوع آستر چیست؟"
        4 -> "جیب‌ها چندتا و چه مدلی هستند؟"
        5 -> "برش، پیلی یا چین خاصی دارد؟"
        6 -> "تزئینات و ظرافت‌کاری‌ها چیست؟"
        7 -> "چه جزئیات دیگری روی اجرت اثر دارد؟"
        else -> ""
    }
    val questionValue = when (questionStep) {
        0 -> fabric; 1 -> collar; 2 -> sleeve; 3 -> lining
        4 -> pockets; 5 -> cutting; 6 -> decoration; 7 -> other
        else -> ""
    }
    fun updateQuestionAnswer(value: String) {
        when (questionStep) {
            0 -> fabric = value
            1 -> collar = value
            2 -> sleeve = value
            3 -> lining = value
            4 -> pockets = value
            5 -> cutting = value
            6 -> decoration = value
            7 -> other = value
        }
    }

    fun report(item: SewingEstimate): String = buildString {
        appendLine("✂️ مزون مصطفوی | گزارش تفصیلی برآورد اجرت")
        appendLine("تاریخ: ${item.estimateDateJalali}")
        appendLine("مشتری: ${customers.firstOrNull { it.id == item.customerId }?.fullName ?: "ثبت نشده"}")
        appendLine("مدل: ${item.category} • ${item.model}")
        if (item.fabric.isNotBlank()) appendLine("پارچه: ${item.fabric}")
        appendLine("اجرت پایه: ${money.format(item.basePriceToman)} تومان")
        appendLine("یقه: ${item.collarDetail.ifBlank { "ذکر نشده" }} | اضافه: ${money.format(item.collarExtraToman)}")
        appendLine("آستین: ${item.sleeveDetail.ifBlank { "ذکر نشده" }} | اضافه: ${money.format(item.sleeveExtraToman)}")
        appendLine("آستر: ${item.liningDetail.ifBlank { "ذکر نشده" }} | اضافه: ${money.format(item.liningExtraToman)}")
        appendLine("جیب: ${item.pocketDetail.ifBlank { "ذکر نشده" }} | اضافه: ${money.format(item.pocketExtraToman)}")
        appendLine("برش و پیلی: ${item.cuttingDetail.ifBlank { "ذکر نشده" }} | اضافه: ${money.format(item.cuttingExtraToman)}")
        appendLine("تزئینات: ${item.decorationDetail.ifBlank { "ذکر نشده" }} | اضافه: ${money.format(item.decorationExtraToman)}")
        appendLine("سختی دوخت: ${item.difficultyLevel} | اضافه: ${money.format(item.difficultyExtraToman)}")
        if (item.otherDetails.isNotBlank() || item.otherExtraToman > 0) {
            appendLine("سایر موارد: ${item.otherDetails.ifBlank { "ذکر نشده" }} | اضافه: ${money.format(item.otherExtraToman)}")
        }
        val rateCalculated = item.basePriceToman + item.collarExtraToman + item.sleeveExtraToman +
            item.liningExtraToman + item.pocketExtraToman + item.cuttingExtraToman +
            item.decorationExtraToman + item.otherExtraToman + item.difficultyExtraToman
        appendLine("جمع پایه و موارد اضافه: ${money.format(rateCalculated)} تومان")
        val learningAdjustment = item.totalToman - item.urgentExtraToman - rateCalculated
        if (learningAdjustment != 0L) {
            appendLine("تعدیل بر اساس اصلاحات قبلی: ${if (learningAdjustment > 0) "+" else ""}${money.format(learningAdjustment)} تومان")
        }
        appendLine("اجرت پس از اصلاحات قبلی: ${money.format(item.totalToman - item.urgentExtraToman)} تومان")
        if (item.urgentPercent > 0) appendLine("سفارش فوری: ${item.urgentPercent}٪ | اضافه‌اجرت فوری: ${money.format(item.urgentExtraToman)} تومان")
        appendLine("اجرت پیشنهادی نهایی: ${money.format(item.totalToman)} تومان")
        item.approvedPriceToman?.let { appendLine("مبلغ نهایی تأییدشده: ${money.format(it)} تومان") }
        appendLine("نرخ‌نامه: ${item.rateSheetTitle} | اعتبار از ${item.rateEffectiveFromJalali}")
        appendLine("این برآورد پیشنهادی است و مبلغ نهایی با تأیید مزون معتبر می‌شود.")
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            photoUri = uri.toString()
            questionStep = 0
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        if (saved) {
            photoUri = pendingCamera?.toString()
            questionStep = 0
        }
    }
    LaunchedEffect(rateId, editing?.id) {
        if (editing == null) {
            rate?.let { selected ->
                collarFee = selected.collarExtraToman.toString()
                sleeveFee = selected.sleeveExtraToman.toString()
                liningFee = selected.liningExtraToman.toString()
                pocketFee = selected.pocketExtraToman.toString()
                cuttingFee = selected.cuttingExtraToman.toString()
                decorationFee = selected.decorationExtraToman.toString()
                otherFee = selected.otherExtraToman.toString()
            }
        }
    }
    LaunchedEffect(editing?.id) {
        val item = editing
        if (item == null) {
            customerId = null; category = rates.firstOrNull()?.category.orEmpty(); rateId = rates.firstOrNull()?.id
            photoUri = null; fabric = ""; collar = ""; sleeve = ""; lining = ""; pockets = ""; cutting = ""; decoration = ""; other = ""
            collarFee = "0"; sleeveFee = "0"; liningFee = "0"; pocketFee = "0"; cuttingFee = "0"; decorationFee = "0"; otherFee = "0"; approved = ""
            difficultyLevel = "معمولی"; urgentPercent = 0
        } else {
            customerId = item.customerId; category = item.category
            rateId = rates.firstOrNull { it.category == item.category && it.model == item.model }?.id
            photoUri = item.photoUri; fabric = item.fabric
            collar = item.collarDetail; sleeve = item.sleeveDetail; lining = item.liningDetail; pockets = item.pocketDetail
            cutting = item.cuttingDetail; decoration = item.decorationDetail; other = item.otherDetails
            collarFee = item.collarExtraToman.toString(); sleeveFee = item.sleeveExtraToman.toString()
            liningFee = item.liningExtraToman.toString(); pocketFee = item.pocketExtraToman.toString()
            cuttingFee = item.cuttingExtraToman.toString(); decorationFee = item.decorationExtraToman.toString()
            otherFee = item.otherExtraToman.toString(); approved = item.approvedPriceToman?.toString().orEmpty()
            difficultyLevel = item.difficultyLevel
            urgentPercent = item.urgentPercent
        }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("برآورد تفصیلی اجرت دوخت", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("عکس را وارد کن؛ برنامه با چند سؤال جزئیات نامشخص را از تو می‌پرسد و بر اساس نرخ‌نامه اجرت را حساب می‌کند. پاسخ‌ها و اصلاحات تأییدشده برای برآوردهای بعدی ذخیره می‌شوند. تحلیل عکس بدون سرویس هوش مصنوعی خارجی انجام می‌شود.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("عکس و مشتری", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { gallery.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) { Text("انتخاب از گالری") }
                OutlinedButton(onClick = { val uri = createPhotoCaptureUri(context, "estimate_"); pendingCamera = uri; camera.launch(uri) }, modifier = Modifier.weight(1f)) { Text("گرفتن عکس") }
            }
            Text(if (photoUri == null) "عکسی انتخاب نشده" else "عکس مدل انتخاب شده است")
            if (!photoUri.isNullOrBlank()) {
                AndroidView(
                    factory = { view -> ImageView(view).apply {
                        setImageURI(Uri.parse(photoUri))
                        adjustViewBounds = true
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    } },
                    update = { it.setImageURI(Uri.parse(photoUri)) },
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)
                )
                OutlinedButton(onClick = { questionStep = 0 }, modifier = Modifier.fillMaxWidth()) {
                    Text("پرسش مرحله‌به‌مرحله درباره جزئیات لباس")
                }
            }
            Box {
                OutlinedButton(onClick = { customerMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(selectedCustomer?.let { "مشتری: ${it.fullName}" } ?: "اتصال به پرونده مشتری (اختیاری)") }
                DropdownMenu(expanded = customerMenu, onDismissRequest = { customerMenu = false }) {
                    DropdownMenuItem(text = { Text("بدون اتصال به مشتری") }, onClick = { customerId = null; customerMenu = false })
                    customers.forEach { c -> DropdownMenuItem(text = { Text("${c.fullName} • ${c.phone}") }, onClick = { customerId = c.id; customerMenu = false }) }
                }
            }
            OutlinedTextField(value = fabric, onValueChange = { fabric = it }, label = { Text("نوع پارچه") }, modifier = Modifier.fillMaxWidth())
        } }
        Card { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("انتخاب نرخ پایه", fontWeight = FontWeight.Bold)
            Text("نرخ‌نامه: ${activeSheet?.title ?: "ثبت نشده"} • اعتبار از ${activeSheet?.effectiveFromJalali ?: "—"}", style = MaterialTheme.typography.bodySmall)
            Box {
                OutlinedButton(onClick = { categoryMenu = true }, modifier = Modifier.fillMaxWidth()) { Text("دسته لباس: ${category.ifBlank { "انتخاب نشده" }}") }
                DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                    categoryOptions.forEach { c -> DropdownMenuItem(text = { Text(c) }, onClick = { category = c; rateId = rates.firstOrNull { it.category == c }?.id; categoryMenu = false }) }
                }
            }
            Box {
                OutlinedButton(onClick = { modelMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(rate?.model ?: editing?.model ?: "انتخاب مدل") }
                DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                    modelOptions.forEach { r -> DropdownMenuItem(text = { Text("${r.model} • ${money.format(r.basePriceToman)} تومان") }, onClick = { rateId = r.id; modelMenu = false }) }
                }
            }
            Text("اجرت پایه: ${money.format(base)} تومان", fontWeight = FontWeight.SemiBold)
        } }
        Card { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("جزئیات دوخت و مبالغ تکمیلی", fontWeight = FontWeight.Bold)
            Text("میزان سختی دوخت")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("معمولی", "متوسط", "دشوار").forEach { level ->
                    FilterChip(selected = difficultyLevel == level, onClick = { difficultyLevel = level }, label = { Text(level) })
                }
            }
            if (difficultyLevel != "معمولی") Text("اضافه اجرت سختی: ${money.format(difficultyExtra)} تومان")
            EstimateDetailField("یقه", collar, { collar = it }, collarFee, { collarFee = digits(it) })
            EstimateDetailField("آستین", sleeve, { sleeve = it }, sleeveFee, { sleeveFee = digits(it) })
            EstimateDetailField("آستر", lining, { lining = it }, liningFee, { liningFee = digits(it) })
            EstimateDetailField("جیب", pockets, { pockets = it }, pocketFee, { pocketFee = digits(it) })
            EstimateDetailField("برش و پیلی", cutting, { cutting = it }, cuttingFee, { cuttingFee = digits(it) })
            EstimateDetailField("تزئینات", decoration, { decoration = it }, decorationFee, { decorationFee = digits(it) })
            EstimateDetailField("سایر موارد", other, { other = it }, otherFee, { otherFee = digits(it) })
        } }
        Card { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("سفارش فوری و خارج از نوبت", fontWeight = FontWeight.Bold)
            Text("در صورت پذیرش سفارش فوری، درصد اضافه‌اجرت را انتخاب کن. این درصد روی اجرت محاسبه‌شده پس از اصلاحات قبلی اعمال می‌شود.")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 30, 35, 40, 45, 50).forEach { percent ->
                    FilterChip(selected = urgentPercent == percent, onClick = { urgentPercent = percent }, label = { Text(if (percent == 0) "عادی" else "$percent٪") })
                }
            }
            if (urgentPercent > 0) Text("اضافه‌اجرت فوری: ${money.format(urgentExtra)} تومان")
        } }
        Card { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("جمع‌بندی", fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("اجرت پایه"); Text("${money.format(base)} تومان") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("مجموع موارد تکمیلی و سختی دوخت"); Text("${money.format(extras)} تومان") }
            HorizontalDivider()
            Text("محاسبه پایه طبق نرخ‌نامه: ${money.format(total)} تومان")
            if (learnedExamples.isNotEmpty()) {
                Text(
                    "بر اساس ${learnedExamples.size} اصلاح قبلی برای همین مدل، تعدیل پیشنهادی حافظه: ${if (learnedAdjustment >= 0) "+" else ""}${money.format(learnedAdjustment)} تومان",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            if (urgentPercent > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("اضافه‌اجرت فوری ($urgentPercent٪)"); Text("${money.format(urgentExtra)} تومان") }
            Text("اجرت پیشنهادی نهایی: ${money.format(suggestedTotal)} تومان", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            OutlinedTextField(value = approved, onValueChange = { approved = digits(it) }, label = { Text("مبلغ نهایی مورد تأیید شما (اختیاری)") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Button(onClick = {
                val item = SewingEstimate(
                    id = editing?.id ?: 0, customerId = customerId, photoUri = photoUri,
                    category = rate?.category ?: editing?.category.orEmpty(), model = rate?.model ?: editing?.model.orEmpty(),
                    fabric = fabric, collarDetail = collar, sleeveDetail = sleeve, liningDetail = lining, pocketDetail = pockets,
                    difficultyLevel = difficultyLevel, difficultyExtraToman = difficultyExtra,
                    urgentPercent = urgentPercent, urgentExtraToman = urgentExtra,
                    cuttingDetail = cutting, decorationDetail = decoration, otherDetails = other,
                    basePriceToman = base, collarExtraToman = amount(collarFee), sleeveExtraToman = amount(sleeveFee),
                    liningExtraToman = amount(liningFee), pocketExtraToman = amount(pocketFee), cuttingExtraToman = amount(cuttingFee),
                    decorationExtraToman = amount(decorationFee), otherExtraToman = amount(otherFee), totalToman = suggestedTotal,
                    approvedPriceToman = approved.takeIf { it.isNotBlank() }?.let { amount(it) },
                    rateSheetId = if (editing != null) editing?.rateSheetId else activeSheet?.id,
                    rateSheetTitle = if (editing != null) editing?.rateSheetTitle.orEmpty() else activeSheet?.title.orEmpty(),
                    rateEffectiveFromJalali = if (editing != null) editing?.rateEffectiveFromJalali.orEmpty() else activeSheet?.effectiveFromJalali.orEmpty(),
                    estimateDateJalali = editing?.estimateDateJalali ?: JalaliDate.today(), createdAt = editing?.createdAt ?: System.currentTimeMillis()
                )
                if (item.model.isBlank() || item.basePriceToman <= 0) {
                    android.widget.Toast.makeText(context, "ابتدا یک مدل دارای نرخ پایه انتخاب کن.", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    if (editing == null) onSave(item) else onUpdate(item)
                    editing = null
                    android.widget.Toast.makeText(context, "برآورد ذخیره شد.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(if (editing == null) "ذخیره برآورد" else "ذخیره تغییرات") }
            OutlinedButton(onClick = { editing = null }, modifier = Modifier.fillMaxWidth()) { Text("برآورد جدید") }
        } }
        Text("برآوردهای ذخیره‌شده", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (estimates.isEmpty()) Text("هنوز برآوردی ثبت نشده است.")
        estimates.forEach { item ->
            Card { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("${item.model} • ${item.estimateDateJalali}", fontWeight = FontWeight.Bold)
                Text("مشتری: ${customers.firstOrNull { it.id == item.customerId }?.fullName ?: "بدون اتصال"}")
                Text("اجرت پیشنهادی: ${money.format(item.totalToman)} تومان")
                item.approvedPriceToman?.let { Text("مبلغ تأییدشده: ${money.format(it)} تومان", color = MaterialTheme.colorScheme.primary) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { editing = item }) { Text("ویرایش") }
                    TextButton(onClick = {
                        val uri = item.photoUri?.let(Uri::parse)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = if (uri == null) "text/plain" else "image/*"
                            putExtra(Intent.EXTRA_SUBJECT, "برآورد اجرت دوخت - مزون مصطفوی")
                            putExtra(Intent.EXTRA_TEXT, report(item))
                            if (uri != null) { putExtra(Intent.EXTRA_STREAM, uri); clipData = ClipData.newUri(context.contentResolver, "تصویر مدل", uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                        }
                        runCatching { context.startActivity(Intent.createChooser(intent, "ارسال گزارش برای مشتری")) }
                    }) { Text("ارسال گزارش") }
                    TextButton(onClick = { onDelete(item) }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                }
            } }
        }
    }
    if (questionStep in 0..7) {
        AlertDialog(
            onDismissRequest = { questionStep = -1 },
            title = { Text("جزئیات لباس • سؤال ${questionStep + 1} از ۸") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(questionTitle, fontWeight = FontWeight.SemiBold)
                    Text("اگر از روی عکس یا بررسی لباس مطمئن نیستی، بنویس «نامشخص»؛ برنامه چیزی را حدس نمی‌زند.")
                    OutlinedTextField(
                        value = questionValue,
                        onValueChange = { updateQuestionAnswer(it) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        label = { Text("پاسخ شما") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    questionStep = if (questionStep == 7) -1 else questionStep + 1
                }) { Text(if (questionStep == 7) "پایان پرسش‌ها" else "سؤال بعدی") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { questionStep = -1 }) { Text("فعلاً بستن") }
                    TextButton(onClick = { questionStep = if (questionStep == 7) -1 else questionStep + 1 }) { Text("رد کردن") }
                }
            }
        )
    }
}

@Composable
private fun EstimateDetailField(title: String, detail: String, onDetail: (String) -> Unit, amount: String, onAmount: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(value = detail, onValueChange = onDetail, label = { Text("جزئیات $title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(value = amount, onValueChange = onAmount, label = { Text("اجرت اضافه $title (تومان)") }, modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    }
}
