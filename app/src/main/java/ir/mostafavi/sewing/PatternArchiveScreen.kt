package ir.mostafavi.sewing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import ir.mostafavi.sewing.data.AppDatabase
import ir.mostafavi.sewing.data.PatternArchiveState
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

private data class ArchiveCover(val id: Long, val name: String, val size: String, val note: String)
private data class ArchivePattern(val id: Long, val coverId: Long, val name: String, val category: String, val method: String, val note: String, val photo: String = "")
private data class ArchiveClient(val id: Long, val name: String, val phone: String, val note: String)
private data class ArchiveUse(val id: Long, val patternId: Long, val clientId: Long, val date: String, val note: String, val photos: List<String> = emptyList())
private data class ArchiveData(
    val covers: List<ArchiveCover> = emptyList(),
    val patterns: List<ArchivePattern> = emptyList(),
    val clients: List<ArchiveClient> = emptyList(),
    val uses: List<ArchiveUse> = emptyList()
)

private fun ArchiveData.toJson(): String {
    val root = JSONObject()
    root.put("covers", JSONArray().apply { covers.forEach { put(JSONObject().put("id",it.id).put("name",it.name).put("size",it.size).put("note",it.note)) } })
    root.put("patterns", JSONArray().apply { patterns.forEach { put(JSONObject().put("id",it.id).put("coverId",it.coverId).put("name",it.name).put("category",it.category).put("method",it.method).put("note",it.note).put("photo",it.photo)) } })
    root.put("clients", JSONArray().apply { clients.forEach { put(JSONObject().put("id",it.id).put("name",it.name).put("phone",it.phone).put("note",it.note)) } })
    root.put("uses", JSONArray().apply { uses.forEach { u -> put(JSONObject().put("id",u.id).put("patternId",u.patternId).put("clientId",u.clientId).put("date",u.date).put("note",u.note).put("photos",JSONArray(u.photos))) } })
    return root.toString()
}
private fun archiveLong(o: JSONObject, k: String) = o.optLong(k, 0L)
private fun ArchiveData.CompanionNotUsed() = Unit
private fun parseArchive(json: String?): ArchiveData {
    if (json.isNullOrBlank()) return ArchiveData()
    return runCatching {
        val root = JSONObject(json)
        fun arr(key: String) = root.optJSONArray(key) ?: JSONArray()
        val covers = (0 until arr("covers").length()).map { arr("covers").getJSONObject(it) }.map { ArchiveCover(archiveLong(it,"id"),it.optString("name"),it.optString("size"),it.optString("note")) }
        val patterns = (0 until arr("patterns").length()).map { arr("patterns").getJSONObject(it) }.map { ArchivePattern(archiveLong(it,"id"),archiveLong(it,"coverId"),it.optString("name"),it.optString("category"),it.optString("method"),it.optString("note"),it.optString("photo")) }
        val clients = (0 until arr("clients").length()).map { arr("clients").getJSONObject(it) }.map { ArchiveClient(archiveLong(it,"id"),it.optString("name"),it.optString("phone"),it.optString("note")) }
        val uses = (0 until arr("uses").length()).map { arr("uses").getJSONObject(it) }.map { o ->
            val photos = o.optJSONArray("photos") ?: JSONArray()
            ArchiveUse(archiveLong(o,"id"),archiveLong(o,"patternId"),archiveLong(o,"clientId"),o.optString("date"),o.optString("note"),(0 until photos.length()).map { photos.optString(it) })
        }
        ArchiveData(covers,patterns,clients,uses)
    }.getOrDefault(ArchiveData())
}
private fun archiveImage(bitmap: Bitmap): String {
    val max = 1500
    val scale = minOf(1f, max.toFloat() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
    val resized = if (scale < 1f) Bitmap.createScaledBitmap(bitmap,(bitmap.width*scale).toInt().coerceAtLeast(1),(bitmap.height*scale).toInt().coerceAtLeast(1),true) else bitmap
    val out = ByteArrayOutputStream()
    resized.compress(Bitmap.CompressFormat.JPEG, 78, out)
    if (resized !== bitmap) resized.recycle()
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}
private fun decodeArchiveImage(value: String): Bitmap? = runCatching { BitmapFactory.decodeByteArray(Base64.decode(value,Base64.DEFAULT),0,Base64.decode(value,Base64.DEFAULT).size) }.getOrNull()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatternArchiveScreen(db: AppDatabase, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf(ArchiveData()) }
    var ready by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf("") }
    var activeCover by remember { mutableLongStateOf(0L) }
    var activePattern by remember { mutableLongStateOf(0L) }
    var coverName by remember { mutableStateOf("") }; var coverSize by remember { mutableStateOf("") }; var coverNote by remember { mutableStateOf("") }
    var patternName by remember { mutableStateOf("") }; var category by remember { mutableStateOf("مانتو") }; var method by remember { mutableStateOf("مولر") }; var patternNote by remember { mutableStateOf("") }
    var clientName by remember { mutableStateOf("") }; var clientPhone by remember { mutableStateOf("") }; var clientNote by remember { mutableStateOf("") }
    var useClient by remember { mutableStateOf(0L) }; var useDate by remember { mutableStateOf("") }; var useNote by remember { mutableStateOf("") }
    var pendingPhotoTarget by remember { mutableStateOf("") }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }?.let { bitmap ->
                val encoded = archiveImage(bitmap); bitmap.recycle()
                when (pendingPhotoTarget) {
                    "pattern" -> data = data.copy(patterns=data.patterns.map { if(it.id==activePattern) it.copy(photo=encoded) else it })
                    "use" -> data = data.copy(uses=data.uses.map { if(it.id==activePattern) it.copy(photos=it.photos+encoded) else it })
                }
                scope.launch { db.patternArchiveDao().save(PatternArchiveState(dataJson=data.toJson())) }
            }
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) {
            val encoded = archiveImage(bitmap); bitmap.recycle()
            when (pendingPhotoTarget) {
                "pattern" -> data = data.copy(patterns=data.patterns.map { if(it.id==activePattern) it.copy(photo=encoded) else it })
                "use" -> data = data.copy(uses=data.uses.map { if(it.id==activePattern) it.copy(photos=it.photos+encoded) else it })
            }
            scope.launch { db.patternArchiveDao().save(PatternArchiveState(dataJson=data.toJson())) }
        }
    }
    LaunchedEffect(db) { db.patternArchiveDao().observe().collect { data = parseArchive(it?.dataJson); ready = true } }
    fun persist(next: ArchiveData) { data=next; scope.launch { db.patternArchiveDao().save(PatternArchiveState(dataJson=next.toJson())) } }
    val categories = listOf("مانتو","کت","شومیز","شلوار","پیراهن مجلسی","پالتو","پانچ و شنل","جلیقه / وست","تاپ","سایر")
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("آرشیو الگوها", style=MaterialTheme.typography.headlineSmall, fontWeight=FontWeight.Bold)
        Text("کاورها، الگوها، متدهای رسم و سوابق پرو در کنار اطلاعات مزون ذخیره می‌شوند.", style=MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("کاورها و الگوها","مشتری‌ها").forEachIndexed { index, label ->
                FilterChip(selected=tab==index,onClick={tab=index},label={Text(label)})
            }
        }
        if (!ready) { CircularProgressIndicator() }
        else if (tab==0) {
            OutlinedTextField(value=search,onValueChange={search=it},label={Text("جست‌وجوی الگو، نوع لباس، سایز یا متد")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            Button(onClick={dialog="cover";coverName="";coverSize="";coverNote=""},modifier=Modifier.fillMaxWidth()) { Text("＋ ثبت کاور جدید") }
            val q=search.trim().lowercase()
            val found=data.patterns.filter { p ->
                val c=data.covers.firstOrNull{it.id==p.coverId}
                q.isBlank() || listOf(p.name,p.category,p.method,p.note,c?.name.orEmpty(),c?.size.orEmpty()).any{it.lowercase().contains(q)}
            }
            data.covers.forEach { cover ->
                if (q.isBlank() || cover.name.contains(q,true) || cover.size.contains(q,true) || found.any{it.coverId==cover.id}) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(cover.name,fontWeight=FontWeight.Bold); Text("سایز: ${cover.size.ifBlank{"—"}}",style=MaterialTheme.typography.bodySmall) }
                                TextButton(onClick={activeCover=cover.id;dialog="pattern";patternName="";patternNote=""}) { Text("افزودن الگو") }
                            }
                            if (cover.note.isNotBlank()) Text(cover.note,style=MaterialTheme.typography.bodySmall)
                            data.patterns.filter { it.coverId==cover.id && (q.isBlank() || found.any{f->f.id==it.id}) }.forEach { p ->
                                HorizontalDivider()
                                Text(p.name,fontWeight=FontWeight.SemiBold)
                                Text("${p.category} · ${p.method}",style=MaterialTheme.typography.bodySmall)
                                if(p.note.isNotBlank()) Text(p.note,style=MaterialTheme.typography.bodySmall)
                                ArchiveImage(p.photo)
                                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(onClick={activePattern=p.id;pendingPhotoTarget="pattern";dialog="photo"}) { Text(if(p.photo.isBlank()) "عکس الگو" else "تغییر عکس") }
                                    OutlinedButton(onClick={activePattern=p.id;useClient=data.clients.firstOrNull()?.id?:0L;useDate=JalaliDate.today();useNote="";dialog="use"}) { Text("ثبت استفاده / پرو") }
                                    TextButton(onClick={persist(data.copy(patterns=data.patterns.filterNot{it.id==p.id},uses=data.uses.filterNot{it.patternId==p.id}))}) { Text("حذف",color=MaterialTheme.colorScheme.error) }
                                }
                                data.uses.filter{it.patternId==p.id}.forEach { u ->
                                    val client=data.clients.firstOrNull{it.id==u.clientId}
                                    Card(colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceVariant)) {
                                        Column(Modifier.padding(9.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                            Text("مشتری: ${client?.name ?: "حذف‌شده"} · تاریخ: ${u.date}")
                                            Text(u.note.ifBlank{"بدون توضیحات اصلاحات"},style=MaterialTheme.typography.bodySmall)
                                            u.photos.forEach { ArchiveImage(it) }
                                            TextButton(onClick={activePattern=u.id;pendingPhotoTarget="use";dialog="photo"}) { Text("افزودن عکس پرو") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if(data.covers.isEmpty()) Text("هنوز کاوری ثبت نشده است.",modifier=Modifier.fillMaxWidth().padding(20.dp),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        } else {
            Button(onClick={dialog="client";clientName="";clientPhone="";clientNote=""},modifier=Modifier.fillMaxWidth()) { Text("＋ ثبت مشتری") }
            data.clients.forEach { c ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    Text(c.name,fontWeight=FontWeight.Bold); if(c.phone.isNotBlank()) Text(c.phone)
                    if(c.note.isNotBlank()) Text(c.note,style=MaterialTheme.typography.bodySmall)
                    Text("سوابق استفاده: ${data.uses.count{it.clientId==c.id}}",style=MaterialTheme.typography.bodySmall)
                    TextButton(onClick={persist(data.copy(clients=data.clients.filterNot{it.id==c.id},uses=data.uses.filterNot{it.clientId==c.id}))}) { Text("حذف مشتری",color=MaterialTheme.colorScheme.error) }
                } }
            }
            if(data.clients.isEmpty()) Text("هنوز مشتری آرشیو ثبت نشده است.")
        }
    }
    when(dialog) {
        "cover" -> AlertDialog(onDismissRequest={dialog=""},title={Text("ثبت کاور جدید")},text={Column(verticalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(coverName,{coverName=it},label={Text("نام یا شماره کاور")});OutlinedTextField(coverSize,{coverSize=it},label={Text("سایز")});OutlinedTextField(coverNote,{coverNote=it},label={Text("توضیحات")})}},confirmButton={TextButton(onClick={if(coverName.isNotBlank()){persist(data.copy(covers=data.covers+ArchiveCover(System.currentTimeMillis(),coverName.trim(),coverSize.trim(),coverNote.trim())));dialog=""}}){Text("ذخیره")}},dismissButton={TextButton(onClick={dialog=""}){Text("انصراف")}})
        "pattern" -> AlertDialog(onDismissRequest={dialog=""},title={Text("ثبت الگو")},text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(patternName,{patternName=it},label={Text("نام الگو")});Text("نوع لباس");categories.forEach{item->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=category==item,onClick={category=item});Text(item)}};OutlinedTextField(method,{method=it},label={Text("متد رسم (مولر، متریک و...)")});OutlinedTextField(patternNote,{patternNote=it},label={Text("توضیحات")})}},confirmButton={TextButton(onClick={if(patternName.isNotBlank()){persist(data.copy(patterns=data.patterns+ArchivePattern(System.currentTimeMillis(),activeCover,patternName.trim(),category,method.trim(),patternNote.trim())));dialog=""}}){Text("ذخیره")}},dismissButton={TextButton(onClick={dialog=""}){Text("انصراف")}})
        "client" -> AlertDialog(onDismissRequest={dialog=""},title={Text("ثبت مشتری آرشیو")},text={Column{OutlinedTextField(clientName,{clientName=it},label={Text("نام مشتری")});OutlinedTextField(clientPhone,{clientPhone=it},label={Text("شماره تماس")});OutlinedTextField(clientNote,{clientNote=it},label={Text("یادداشت")})}},confirmButton={TextButton(onClick={if(clientName.isNotBlank()){persist(data.copy(clients=data.clients+ArchiveClient(System.currentTimeMillis(),clientName.trim(),clientPhone.trim(),clientNote.trim())));dialog=""}}){Text("ذخیره")}},dismissButton={TextButton(onClick={dialog=""}){Text("انصراف")}})
        "use" -> AlertDialog(onDismissRequest={dialog=""},title={Text("ثبت استفاده از الگو")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){if(data.clients.isEmpty()) Text("ابتدا در زبانه مشتری‌ها مشتری ثبت کنید.") else data.clients.forEach{c->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=useClient==c.id,onClick={useClient=c.id});Text(c.name)}};OutlinedTextField(useDate,{useDate=it},label={Text("تاریخ استفاده / پرو")});OutlinedTextField(useNote,{useNote=it},label={Text("اصلاحات و توضیحات پرو")})}},confirmButton={TextButton(onClick={if(useClient!=0L){persist(data.copy(uses=data.uses+ArchiveUse(System.currentTimeMillis(),activePattern,useClient,useDate.trim(),useNote.trim())));dialog=""}}){Text("ثبت")}},dismissButton={TextButton(onClick={dialog=""}){Text("انصراف")}})
        "photo" -> AlertDialog(onDismissRequest={dialog=""},title={Text("افزودن عکس")},text={Text("عکس را از گالری انتخاب کنید یا با دوربین بگیرید. تصاویر در پشتیبان پایگاه داده نیز نگهداری می‌شوند.")},confirmButton={Row{TextButton(onClick={gallery.launch("image/*");dialog=""}){Text("گالری")};TextButton(onClick={camera.launch(null);dialog=""}){Text("دوربین")}}},dismissButton={TextButton(onClick={dialog=""}){Text("بستن")}})
    }
}

@Composable
private fun ArchiveImage(encoded: String) {
    if(encoded.isBlank()) return
    val bitmap=remember(encoded){decodeArchiveImage(encoded)}
    if(bitmap!=null) Image(bitmap.asImageBitmap(),contentDescription="تصویر الگو یا لباس",modifier=Modifier.fillMaxWidth().heightIn(max=220.dp),contentScale=ContentScale.Fit)
}
