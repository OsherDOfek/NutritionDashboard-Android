package com.osherdofek.nutritiondashboard

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val addModes = listOf("טקסט","תמונה","ברקוד","ידני","אימון")

@Composable
internal fun AddScreen(model: JournalViewModel, state: JournalState, modifier: Modifier) {
    val context = LocalContext.current
    val busy by model.busy.collectAsStateWithLifecycle()
    val result by model.proposal.collectAsStateWithLifecycle()
    val product by model.scanned.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf(0) }
    var text by rememberSaveable { mutableStateOf("") }
    var camera by remember { mutableStateOf<String?>(null) }
    var requested by remember { mutableStateOf("photo") }
    var photos by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var details by rememberSaveable { mutableStateOf("") }
    var barcode by rememberSaveable { mutableStateOf("") }
    var scannedOnce by rememberSaveable { mutableStateOf(false) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { galleryItems ->
        photos = ArrayList((photos + galleryItems.map(Uri::toString)).distinct().take(4))
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) camera=requested else model.repo.notice.value="הרשאת מצלמה נדרשת לצילום או לסריקה."
    }
    fun startCamera(kind: String) {
        requested=kind
        if (ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) camera=kind
        else permission.launch(Manifest.permission.CAMERA)
    }
    fun removePhoto(path: String) {
        val uri = Uri.parse(path)
        if (uri.scheme=="file") uri.path?.let { filePath ->
            val file = File(filePath)
            if (file.parentFile==context.cacheDir && file.name.startsWith("nutrition-photo-")) file.delete()
        }
        photos=ArrayList(photos.filterNot { it==path })
    }
    fun save(food: Food) = model.submit(foodsEntry(listOf(food)),food.name)
    camera?.let { active ->
        CameraDialog(active=="barcode",{camera=null},{ uri ->
            photos=ArrayList((photos+uri.toString()).take(4)); camera=null
        }, { code ->
            camera=null; barcode=code; scannedOnce=true; model.barcode(code)
        })
    }
    ScreenBody(modifier) {
        ScreenTitle("דיווח חדש",today().format(fullDate))
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            addModes.forEachIndexed { index,label ->
                FilterChip(selected=mode==index,onClick={mode=index},label={Text(label)})
            }
        }
        if (busy) CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
        StatusText(state.notice)
        when (mode) {
            0 -> Panel {
                SectionTitle("מה תרצה לרשום?")
                Caption("אפשר לכתוב בעברית או באנגלית ולדווח על כמה מאכלים יחד.")
                OutlinedTextField(text,{text=it.replace('\n',' ').take(600)},Modifier.fillMaxWidth(),minLines=4,
                    label={Text("אוכל, משקל או אימון היום")},
                    placeholder={Text("אכלתי שתי ביצים קשות ולחמנייה.")})
                Button(enabled=!busy && validText(text.trim(),600),onClick={
                    val input=text.trim()
                    model.submit(LocalReports.parse(input),input); text=""
                }) { Text("שליחת דיווח") }
            }
            1 -> {
                Panel {
                    SectionTitle("צילום או בחירה מהגלריה")
                    Caption("אפשר לבחור עד ארבע תמונות של אותו מוצר, כולל צד האריזה והתווית.")
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        TextButton(enabled=photos.size<4&&!busy,onClick={startCamera("photo")}) { Text("פתיחת מצלמה") }
                        TextButton(enabled=photos.size<4&&!busy,onClick={
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) { Text("בחירה מהגלריה") }
                    }
                    photos.forEachIndexed { index,path ->
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            AsyncImage(Uri.parse(path),"תמונת מזון ${index+1}",Modifier.size(62.dp),contentScale=ContentScale.Crop)
                            TextButton(enabled=!busy,onClick={removePhoto(path)}) { Text("הסרת תמונה ${index+1}") }
                        }
                    }
                    OutlinedTextField(details,{details=it.take(400)},Modifier.fillMaxWidth(),
                        label={Text("פרטים נוספים, אם יש")})
                    Button(enabled=!busy&&photos.isNotEmpty()&&(details.isBlank()||validText(details.trim(),400)),
                        onClick={model.image(details,photos.map(Uri::parse))}) { Text("ניתוח תמונות") }
                }
                result?.let { proposal ->
                    key(proposal) {
                        FoodEditor(proposal=proposal,busy=busy,onSave={
                            save(it); model.proposal.value=null; photos.toList().forEach(::removePhoto); details=""
                        },onRecipe={model.saveFavorite(it,true)})
                    }
                }
            }
            2 -> {
                Panel {
                    SectionTitle("ברקוד מוצר")
                    Button(enabled=!busy,onClick={startCamera("barcode")}) { Text("סריקה במצלמה") }
                    OutlinedTextField(barcode,{barcode=it.filter(Char::isDigit).take(14)},Modifier.fillMaxWidth(),
                        label={Text("או הזנת ברקוד")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
                    TextButton(enabled=!busy&&barcodePattern.matches(barcode),onClick={scannedOnce=true; model.barcode(barcode)}) {
                        Text("חיפוש מוצר")
                    }
                    if (scannedOnce && product==null && !busy) {
                        Row {
                            TextButton(onClick={mode=1}) { Text("ניתוח תמונה") }
                            TextButton(onClick={mode=3}) { Text("הזנה ידנית") }
                        }
                    }
                }
                product?.let { item ->
                    key(item) { FoodEditor(product=item,busy=busy,onSave={save(it); model.scanned.value=null},onRecipe={model.saveFavorite(it,false)}) }
                }
            }
            3 -> FoodEditor(busy=busy,onSave={save(it)},onRecipe={model.saveFavorite(it,true)})
            4 -> WorkoutForm(model,busy)
        }
        if (state.queue.isNotEmpty()) QueuePanel(model,state.queue)
    }
}

@Composable
internal fun FoodEditor(
    product: LibraryFood? = null, proposal: Proposal? = null, busy: Boolean,
    onSave: (Food) -> Unit, onRecipe: (LibraryFood) -> Unit
) {
    val per100 = proposal?.basis=="per100" || (product?.grams ?: 0.0)>0
    val scale = if (product?.grams != null && per100) 100.0/product.grams else 1.0
    val baseCalories = proposal?.calories ?: product?.calories?.times(scale)
    val baseProtein = proposal?.protein ?: product?.protein?.times(scale)
    val baseFat = proposal?.fat ?: product?.fat?.times(scale)
    fun field(value: Double?) = value?.let { (kotlin.math.round(it*100)/100).toString() }.orEmpty()
    var name by rememberSaveable { mutableStateOf(proposal?.name ?: product?.name.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(if (per100 || proposal!=null) "" else product?.quantity.orEmpty()) }
    var calories by rememberSaveable { mutableStateOf(field(baseCalories)) }
    var protein by rememberSaveable { mutableStateOf(field(baseProtein)) }
    var fat by rememberSaveable { mutableStateOf(field(baseFat)) }
    val factor = if (per100) amount.number()?.takeIf { it in 0.1..20000.0 }?.div(100)
        else if (proposal!=null) amount.number()?.takeIf { it in 0.01..10.0 } else 1.0
    val source = when {
        proposal!=null && (calories!=field(baseCalories)||protein!=field(baseProtein)||fat!=field(baseFat)) -> "manual"
        proposal!=null -> proposal.source
        else -> product?.source ?: "manual"
    }
    val quantity = when {
        per100 -> amount.number()?.let { fmt(it)+" גרם" }.orEmpty()
        proposal!=null -> amount.number()?.toString()?.plus(" מהמנה המצולמת").orEmpty()
        else -> amount.trim()
    }
    val food = factor?.let { f ->
        Food(name.trim(),quantity,(calories.number()?:-1.0)*f,(protein.number()?:-1.0)*f,(fat.number()?:-1.0)*f,source)
    }?.takeIf(Food::valid)
    Panel {
        SectionTitle(if (product!=null||proposal!=null) "בדיקה ואישור" else "מנה בהזנה ידנית")
        product?.image?.let { AsyncImage(it,product.name,Modifier.fillMaxWidth().height(140.dp),contentScale=ContentScale.Fit) }
        proposal?.let {
            Text(if (it.source=="label") "ערכים מתווית תזונתית" else "ערכים בהערכת AI",color=if (it.source=="label") Green else Yellow)
            if (it.brand.isNotBlank()) Caption(it.brand)
            Caption(it.detail)
            if (it.packageGrams!=null) {
                Caption("משקל האריזה שזוהה: ${fmt(it.packageGrams)} גרם")
                if (per100) TextButton(onClick={amount=it.packageGrams.toString()}) { Text("אכלתי אריזה שלמה") }
            }
            if (!per100&&it.estimatedGrams!=null) Caption("משקל המנה המצולמת בהערכה: ${fmt(it.estimatedGrams)} גרם")
        }
        if (per100) Caption(if (product?.source=="barcode") "Open Food Facts · ערכים ל־100 גרם" else "ערכים ל־100 גרם")
        else if (proposal!=null) Caption("הערכים למנה המצולמת. הזן את החלק שאכלת, למשל 0.5 לחצי מנה.")
        OutlinedTextField(name,{name=it.take(100)},Modifier.fillMaxWidth(),label={Text("שם המאכל")},singleLine=true)
        val portionLabel = if (per100) "כמות שנאכלה בגרמים" else if (proposal!=null) "חלק מהמנה שנאכל" else "כמות שנאכלה"
        if (per100||proposal!=null) DecimalField(amount,{amount=it},portionLabel)
        else OutlinedTextField(amount,{amount=it.take(100)},Modifier.fillMaxWidth(),label={Text(portionLabel)},singleLine=true)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            DecimalField(calories,{calories=it},"קק״ל",Modifier.weight(1f))
            DecimalField(protein,{protein=it},"חלבון (ג׳)",Modifier.weight(1f))
            DecimalField(fat,{fat=it},"שומן (ג׳)",Modifier.weight(1f))
        }
        if (food!=null) Caption("מנה לצריכה · ${fmt(food.calories)} קק״ל · ${fmt(food.protein)} ג׳ חלבון · ${fmt(food.fat)} ג׳ שומן")
        Button(enabled=food!=null&&!busy,onClick={
            food?.let(onSave)
            if (product==null&&proposal==null) { name="";amount="";calories="";protein="";fat="" }
        }) { Text("שמירה ביומן") }
        TextButton(enabled=food!=null&&!busy,onClick={
            food?.let { onRecipe(LibraryFood(it.name,it.quantity,it.calories,it.protein,it.fat,"saved",
                amount.number()?.takeIf { per100 },product?.barcode,product?.image)) }
        }) { Text(if (product!=null) "שמירה במועדפים" else "שמירה כמנה לשימוש חוזר") }
    }
}

@Composable
internal fun DecimalField(value: String, change: (String) -> Unit, label: String, modifier: Modifier = Modifier.fillMaxWidth()) {
    OutlinedTextField(value,{change(it.filter { c->c.isDigit()||c=='.'||c==',' }.take(8))},modifier,
        label={Text(label)},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
}

@Composable
private fun WorkoutForm(model: JournalViewModel,busy: Boolean) {
    var type by rememberSaveable { mutableStateOf("") }
    var muscles by rememberSaveable { mutableStateOf("") }
    var minutes by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(today().toString()) }
    var rest by rememberSaveable { mutableStateOf(false) }
    Panel {
        SectionTitle("אימון או יום מנוחה")
        DayButton(LocalDate.parse(date)) { date=it.toString() }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(!rest,{rest=false},{Text("אימון")})
            FilterChip(rest,{rest=true},{Text("מנוחה")})
        }
        if (!rest) {
            OutlinedTextField(type,{type=it.take(80)},Modifier.fillMaxWidth(),label={Text("סוג אימון")})
            OutlinedTextField(muscles,{muscles=it.take(80)},Modifier.fillMaxWidth(),label={Text("קבוצות שרירים")})
            DecimalField(minutes,{minutes=it},"משך בדקות")
        }
        val duration=minutes.toIntOrNull()?.takeIf { it in 1..300 }
        Button(enabled=!busy&&(rest||duration!=null&&validText(type.trim(),80)&&
            (muscles.isBlank()||validText(muscles.trim(),80))),onClick={
            if(rest) model.submit(entry("rest"),"יום מנוחה",LocalDate.parse(date))
            else if(duration!=null) model.submit(workoutEntry(type.trim(),muscles.trim(),duration),type.trim(),LocalDate.parse(date))
            type="";muscles="";minutes=""
        }) { Text("שמירה ביומן") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayButton(date: LocalDate,selected: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick={open=true}) { Text("תאריך  ${date.format(shortDate)}") }
    if (open) {
        val toMillis: (LocalDate)->Long = {it.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()}
        val state = rememberDatePickerState(initialSelectedDateMillis=toMillis(date),selectableDates=object:SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis<=toMillis(today())
            override fun isSelectableYear(year: Int) = year<=today().year
        })
        DatePickerDialog(onDismissRequest={open=false},confirmButton={
            TextButton(onClick={
                state.selectedDateMillis?.let { selected(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                open=false
            }) { Text("אישור") }
        },dismissButton={TextButton(onClick={open=false}) { Text("ביטול") }}) {
            DatePicker(state=state,showModeToggle=false,title={Text("בחירת תאריך")},headline=null)
        }
    }
}
