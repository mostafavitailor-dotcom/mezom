package ir.mostafavi.sewing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ir.mostafavi.sewing.data.*
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

private fun decodeArchivePhotos(value: String): List<String> = value.split('\n').filter { it.isNotBlank() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatternArchiveScreen(db: AppDatabase, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var covers by remember { mutableStateOf(emptyList<PatternCover>()) }
    var patterns by remember { mutableStateOf(emptyList<SewingPattern>()) }
    var uses by remember { mutableStateOf(emptyList<PatternUse>()) }
    var customers by remember { mutableStateOf(emptyList<Customer>()) }
    var tab by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf("") }
    var selectedCover by remember { mutableLongStateOf(0L) }
    var selectedPattern by remember { mutableLongStateOf(0L) }
    var selectedUse by remember { mutableLongStateOf(0L) }
    var coverName by remember { mutableStateOf("") }
    var coverSize by remember { mutableStateOf("") }
    var coverNote by remember { mutableStateOf("") }
    var editingCoverId by remember { mutableLongStateOf(0L) }
    var editingPatternId by remember { mutableLongStateOf(0L) }
    var patternName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("") }
    var patternNote by remember { mutableStateOf("") }
    var useCustomerId by remember { mutableLongStateOf(0L) }
    var useDate by remember { mutableStateOf(JalaliDate.today()) }
    var useNote by remember { mutableStateOf("") }
    var pendingPhoto by remember { mutableStateOf("") }
    var enlargedPhoto by remember { mutableStateOf<String?>(null) }
    var cameraCaptureUri by remember { mutableStateOf<Uri?>(null) }
    var cameraCaptureFile by remember { mutableStateOf<File?>(null) }
    val categories = listOf("مانتو","کت","شومیز","شلوار","پیراهن مجلسی","پالتو","پانچ و شنل","جلیقه / وست","تاپ","سایر")

    LaunchedEffect(db) {
        launch { db.patternCoverDao().observeAll().collect { covers = it } }
        launch { db.sewingPatternDao().observeAll().collect { patterns = it } }
        launch { db.patternUseDao().observeAll().collect { uses = it } }
        launch { db.customerDao().observeAll().collect { customers = it } }
    }

    fun persistPhoto(bitmap: Bitmap): String {
        val maxSide = 1600
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
        val resized = if (scale < 1f) Bitmap.createScaledBitmap(bitmap,(bitmap.width*scale).toInt().coerceAtLeast(1),(bitmap.height*scale).toInt().coerceAtLeast(1),true) else bitmap
        val folder = File(context.filesDir, "pattern_archive_photos").apply { mkdirs() }
        val file = File(folder, "pattern_${System.currentTimeMillis()}_${(0..9999).random()}.jpg")
        FileOutputStream(file).use { resized.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        if (resized !== bitmap) resized.recycle()
        return Uri.fromFile(file).toString()
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    ?: throw IllegalStateException("تصویر قابل خواندن نیست")
            }.onSuccess { bitmap ->
                val savedUri = persistPhoto(bitmap)
                bitmap.recycle()
                if (pendingPhoto == "pattern") {
                    patterns.firstOrNull { it.id == selectedPattern }?.let { db.sewingPatternDao().update(it.copy(photoUri=savedUri)) }
                } else {
                    uses.firstOrNull { it.id == selectedUse }?.let { use ->
                        val photos = decodeArchivePhotos(use.fittingPhotoUris) + savedUri
                        db.patternUseDao().update(use.copy(fittingPhotoUris=photos.joinToString("\n")))
                    }
                }
            }
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) scope.launch {
            val savedUri = cameraCaptureUri?.toString().orEmpty()
            if (savedUri.isNotBlank() && pendingPhoto == "pattern") {
                patterns.firstOrNull { it.id == selectedPattern }?.let { db.sewingPatternDao().update(it.copy(photoUri=savedUri)) }
            } else if (savedUri.isNotBlank()) {
                uses.firstOrNull { it.id == selectedUse }?.let { use ->
                    val photos = decodeArchivePhotos(use.fittingPhotoUris) + savedUri
                    db.patternUseDao().update(use.copy(fittingPhotoUris=photos.joinToString("\n")))
                }
            }
            cameraCaptureFile = null
        } else {
            cameraCaptureFile?.delete()
            cameraCaptureFile = null
            cameraCaptureUri = null
        }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("آرشیو الگوها",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
        Text("الگوها را در کاورها دسته‌بندی کنید و سابقه استفاده و اصلاحات پرو را به مشتریان مزون وصل کنید.")
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            FilterChip(selected=tab==0,onClick={tab=0},label={Text("کاورها و الگوها")})
            FilterChip(selected=tab==1,onClick={tab=1},label={Text("سوابق مشتری‌ها")})
        }
        if(tab==0) {
            OutlinedTextField(search,{search=it},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("جست‌وجوی نام الگو، نوع لباس، سایز یا متد")})
            Button(onClick={editingCoverId=0L;dialog="cover";coverName="";coverSize="";coverNote=""},modifier=Modifier.fillMaxWidth()){Text("＋ ثبت کاور جدید")}
            val q=search.trim().lowercase()
            covers.forEach { cover ->
                val coverPatterns=patterns.filter { it.coverId==cover.id }
                val matching=coverPatterns.filter { p -> q.isBlank() || listOf(p.name,p.category,p.method,p.description,cover.name,cover.size).any{it.contains(q,true)} }
                if(q.isBlank() || cover.name.contains(q,true) || cover.size.contains(q,true) || matching.isNotEmpty()) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(cover.name,fontWeight=FontWeight.Bold)
                                    Text("سایز: ${cover.size.ifBlank{"—"}} · تعداد الگو: ${coverPatterns.size}",style=MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick={editingCoverId=cover.id;coverName=cover.name;coverSize=cover.size;coverNote=cover.note;dialog="cover"}){Text("ویرایش کاور")}
                                TextButton(onClick={selectedCover=cover.id;editingPatternId=0L;dialog="pattern";patternName="";category="";method="";patternNote=""}){Text("افزودن الگو")}
                            }
                            if(cover.note.isNotBlank()) Text(cover.note,style=MaterialTheme.typography.bodySmall)
                            coverPatterns.filter { q.isBlank() || matching.any{m->m.id==it.id} }.forEach { pattern ->
                                HorizontalDivider()
                                Text(pattern.name,fontWeight=FontWeight.SemiBold)
                                                                if(pattern.description.isNotBlank()) Text(pattern.description,style=MaterialTheme.typography.bodySmall)
                                pattern.photoUri?.let { ArchivePhoto(it){enlargedPhoto=it} }
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick={editingPatternId=pattern.id;patternName=pattern.name;category=pattern.category;method=pattern.method;patternNote=pattern.description;dialog="pattern"}){Text("ویرایش الگو")}
                                    TextButton(onClick={selectedPattern=pattern.id;pendingPhoto="pattern";dialog="photo"}){Text(if(pattern.photoUri.isNullOrBlank())"عکس الگو" else "تغییر عکس")}
                                    TextButton(onClick={selectedPattern=pattern.id;useCustomerId=customers.firstOrNull()?.id?:0L;useDate=JalaliDate.today();useNote="";dialog="use"}){Text("ثبت استفاده")}
                                    TextButton(onClick={scope.launch {
                                        val usageCount = db.patternUseDao().countForPattern(pattern.id)
                                        val garmentCount = db.sewingPatternDao().countGarmentsUsingPattern(pattern.id)
                                        if (usageCount > 0 || garmentCount > 0) {
                                            android.widget.Toast.makeText(context, "این الگو سابقه استفاده یا سفارش مرتبط دارد؛ برای حفظ سوابق حذف نمی‌شود.", android.widget.Toast.LENGTH_LONG).show()
                                        } else {
                                            db.sewingPatternDao().deleteById(pattern.id)
                                        }
                                    }}){Text("حذف",color=MaterialTheme.colorScheme.error)}
                                }
                                uses.filter{it.patternId==pattern.id}.forEach { use ->
                                    val customer=customers.firstOrNull{it.id==use.customerId}
                                    Card(colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceVariant)) {
                                        Column(Modifier.padding(9.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                            Text("مشتری: ${customer?.fullName ?: "مشتری حذف‌شده"} · تاریخ: ${use.dateJalali}",fontWeight=FontWeight.SemiBold)
                                            Text(use.note.ifBlank{"بدون توضیحات اصلاحات"},style=MaterialTheme.typography.bodySmall)
                                            decodeArchivePhotos(use.fittingPhotoUris).forEach { uri -> ArchivePhoto(uri){enlargedPhoto=uri} }
                                            TextButton(onClick={selectedUse=use.id;pendingPhoto="use";dialog="photo"}){Text("افزودن عکس پرو")}
                                            TextButton(onClick={scope.launch { db.patternUseDao().deleteById(use.id) }}){Text("حذف سابقه",color=MaterialTheme.colorScheme.error)}
                                        }
                                    }
                                }
                            }
                            TextButton(enabled=coverPatterns.isEmpty(),onClick={scope.launch { db.patternCoverDao().deleteById(cover.id) }}){Text(if (coverPatterns.isEmpty()) "حذف کاور خالی" else "برای حذف کاور، ابتدا الگوهای بدون سابقه را جداگانه حذف کنید",color=MaterialTheme.colorScheme.error)}
                        }
                    }
                }
            }
            if(covers.isEmpty()) Text("هنوز کاوری ثبت نشده است. برای شروع، یک کاور با نام و سایز دلخواه بسازید.",modifier=Modifier.fillMaxWidth().padding(20.dp))
        } else {
            if(customers.isEmpty()) Text("ابتدا مشتری‌ها را از بخش مشتریان برنامه مزون ثبت کنید.")
            customers.forEach { customer ->
                val customerUses=uses.filter{it.customerId==customer.id}
                if(customerUses.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Text(customer.fullName,fontWeight=FontWeight.Bold)
                        if(customer.phone.isNotBlank()) Text(customer.phone,style=MaterialTheme.typography.bodySmall)
                        customerUses.forEach { use ->
                            val pattern=patterns.firstOrNull{it.id==use.patternId}
                            val cover=covers.firstOrNull{it.id==pattern?.coverId}
                            Text("• ${pattern?.name ?: "الگوی حذف‌شده"} · ${cover?.name ?: "کاور"} · ${use.dateJalali}")
                            if(use.note.isNotBlank()) Text(use.note,style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if(uses.isEmpty()) Text("هنوز سابقه استفاده‌ای ثبت نشده است.")
        }
    }

    when(dialog) {
        "cover" -> AlertDialog(onDismissRequest={dialog=""},title={Text(if(editingCoverId==0L)"ثبت کاور جدید" else "ویرایش کاور")},text={Column(verticalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(coverName,{coverName=it},label={Text("نام یا شماره کاور")});OutlinedTextField(coverSize,{coverSize=it},label={Text("سایز")});OutlinedTextField(coverNote,{coverNote=it},label={Text("توضیحات")})}},confirmButton={TextButton(onClick={if(coverName.isNotBlank()){scope.launch{if(editingCoverId==0L){db.patternCoverDao().insert(PatternCover(name=coverName.trim(),size=coverSize.trim(),note=coverNote.trim()))}else{covers.firstOrNull{it.id==editingCoverId}?.let{db.patternCoverDao().update(it.copy(name=coverName.trim(),size=coverSize.trim(),note=coverNote.trim()))}}};dialog="";editingCoverId=0L}}){Text("ذخیره تغییرات")}},dismissButton={TextButton(onClick={dialog="";editingCoverId=0L}){Text("انصراف")}})
        "pattern" -> AlertDialog(onDismissRequest={dialog="";editingPatternId=0L},title={Text(if(editingPatternId==0L)"ثبت الگو" else "ویرایش الگو")},text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)){OutlinedTextField(patternName,{patternName=it},modifier=Modifier.fillMaxWidth(),label={Text("نام الگو")},singleLine=true);OutlinedTextField(patternNote,{patternNote=it},modifier=Modifier.fillMaxWidth(),label={Text("توضیحات")},minLines=3)}},confirmButton={TextButton(onClick={if(patternName.isNotBlank()){scope.launch{if(editingPatternId==0L){db.sewingPatternDao().insert(SewingPattern(coverId=selectedCover,name=patternName.trim(),category=category,method=method,description=patternNote.trim()))}else{patterns.firstOrNull{it.id==editingPatternId}?.let{db.sewingPatternDao().update(it.copy(name=patternName.trim(),category=category,method=method.trim(),description=patternNote.trim()))}}};dialog="";editingPatternId=0L}}){Text("ذخیره")}},dismissButton={TextButton(onClick={dialog="";editingPatternId=0L}){Text("انصراف")}})
        "use" -> AlertDialog(onDismissRequest={dialog=""},title={Text("ثبت استفاده از الگو")},text={Column(Modifier.heightIn(max=350.dp).verticalScroll(rememberScrollState())){if(customers.isEmpty())Text("ابتدا مشتری را در برنامه مزون ثبت کنید.") else customers.forEach{c->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=useCustomerId==c.id,onClick={useCustomerId=c.id});Text(c.fullName)}};OutlinedTextField(useDate,{useDate=it},label={Text("تاریخ استفاده یا پرو")});OutlinedTextField(useNote,{useNote=it},label={Text("اصلاحات انجام‌شده هنگام پرو")})}},confirmButton={TextButton(onClick={if(useCustomerId!=0L){scope.launch{db.patternUseDao().insert(PatternUse(patternId=selectedPattern,customerId=useCustomerId,dateJalali=useDate.trim(),note=useNote.trim()))};dialog=""}}){Text("ثبت")}},dismissButton={TextButton(onClick={dialog=""}){Text("انصراف")}})
        "photo" -> AlertDialog(onDismissRequest={dialog=""},title={Text("افزودن عکس")},text={Text("عکس را از گالری انتخاب کنید یا با دوربین بگیرید. عکس‌ها در پوشه داخلی برنامه ذخیره می‌شوند.")},confirmButton={Row{TextButton(onClick={gallery.launch("image/*");dialog=""}){Text("گالری")};TextButton(onClick={val dir=File(context.filesDir,"captured_images").apply{mkdirs()};val file=File.createTempFile("pattern_archive_",".jpg",dir);val uri=FileProvider.getUriForFile(context,"${context.packageName}.fileprovider",file);cameraCaptureFile=file;cameraCaptureUri=uri;camera.launch(uri);dialog=""}){Text("دوربین")}}},dismissButton={TextButton(onClick={dialog=""}){Text("بستن")}})
    }
    enlargedPhoto?.let { uri -> AlertDialog(onDismissRequest={enlargedPhoto=null},confirmButton={TextButton(onClick={enlargedPhoto=null}){Text("بستن")}},text={ArchivePhoto(uri){}}) }
}

@Composable
private fun ArchivePhoto(uriText: String, onClick: () -> Unit) {
    val context = LocalContext.current
    val bitmap=remember(uriText) { runCatching {
        val uri=Uri.parse(uriText)
        when (uri.scheme) {
            "file" -> BitmapFactory.decodeFile(uri.path)
            "content" -> context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            else -> null
        }
    }.getOrNull() }
    if(bitmap!=null) Image(bitmap.asImageBitmap(),contentDescription="عکس الگو یا لباس",modifier=Modifier.fillMaxWidth().heightIn(max=210.dp).clickable(onClick=onClick),contentScale=ContentScale.Fit)
}
