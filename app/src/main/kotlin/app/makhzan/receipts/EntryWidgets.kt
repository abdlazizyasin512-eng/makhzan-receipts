package app.makhzan.receipts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import makhzan.core.Dates
import makhzan.core.Item
import makhzan.core.Palette
import makhzan.core.Stepper
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

val FIELD_BG = Color(0xFFE3ECFA)

/** صف حقل بعنوان على اليمين (كما في النموذج). */
@Composable
fun LabeledRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(92.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

/** قائمة منسدلة بسيطة بنص كبير. */
@Composable
fun DropdownField(value: String, options: List<String>, onSelect: (Int) -> Unit, modifier: Modifier = Modifier.fillMaxWidth(), enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(FIELD_BG)
                .clickable(enabled = enabled && options.isNotEmpty()) { open = true }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(value.ifBlank { "اختر…" }, fontSize = 17.sp, modifier = Modifier.weight(1f))
            if (enabled) Text("▾", fontSize = 18.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, o -> DropdownMenuItem(text = { Text(o, fontSize = 17.sp) }, onClick = { open = false; onSelect(i) }) }
        }
    }
}

/** حقل كمية بأزرار + و - . min بأجزاء الألف. */
@Composable
fun QtyStepper(value: String, onChange: (String) -> Unit, min: Long = 0, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StepButton("+") { onChange(Stepper.step(value, +1, min)) }
        OutlinedTextField(
            value = value, onValueChange = { onChange(it.filter { ch -> ch.isDigit() || ch == '.' || ch == '٫' || ch in '٠'..'٩' }.take(12)) },
            singleLine = true, modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 20.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold),
        )
        StepButton("−") { onChange(Stepper.step(value, -1, min)) }
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    Box(Modifier.size52().clip(RoundedCornerShape(12.dp)).background(FIELD_BG).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = col(Palette.NAVY))
    }
}

private fun Modifier.size52() = this.then(Modifier.width(52.dp).heightIn(min = 52.dp))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(millis: Long, zone: ZoneId, enabled: Boolean = true, onPick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(FIELD_BG)
            .clickable(enabled = enabled) { open = true }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("📅", fontSize = 20.sp)
        Text(Dates.format(millis, zone), fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        if (enabled) Text("▾", fontSize = 18.sp)
    }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = Dates.day(millis, zone).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    state.selectedDateMillis?.let { onPick(java.time.Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                }) { Text("تم") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("إلغاء") } },
        ) { DatePicker(state = state) }
    }
}

/** بحث فوري في أكثر من 4000 صنف: يؤجَّل 150ms بعد آخر ضغطة، ويُلغى الطلب القديم تلقائياً. */
@Composable
fun ItemSearch(env: AppEnv, onPick: (Item) -> Unit, onAddTemporary: (() -> Unit)?) {
    var text by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Item>>(emptyList()) }
    LaunchedEffect(text) {
        if (text.isBlank()) { results = emptyList(); return@LaunchedEffect }
        delay(150)
        results = env.attempt { env.catalog.search(text, 30) }.getOrDefault(emptyList())
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("🔍  ابحث عن صنف برقم أو اسم…") }, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 17.sp),
        )
        if (text.isNotBlank()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White)) {
                if (results.isEmpty()) Text("لا توجد نتائج لـ «$text»", Modifier.padding(14.dp), fontSize = 15.sp)
                results.forEach { it ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(it); text = ""; results = emptyList() }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(it.name + if (it.isTemporary) "   (مؤقت)" else "", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(it.code, fontSize = 13.sp)
                    }
                }
            }
            if (onAddTemporary != null) SoftButton("+  إضافة صنف مؤقت", onClick = onAddTemporary)
        }
    }
}

/** نافذة صنف مؤقت: اسم ووحدة. يُميَّز في كل مكان بكلمة «مؤقت» ويدمجه المدير لاحقاً. */
@Composable
fun TempItemDialog(onDismiss: () -> Unit, onSave: (name: String, unit: String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة صنف مؤقت") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("للصنف غير الموجود في القائمة. يظهر في التقارير بعلامة «مؤقت» ليدمجه المدير لاحقاً.", fontSize = 14.sp)
                OutlinedTextField(name, { name = it }, label = { Text("اسم الصنف") }, singleLine = true)
                OutlinedTextField(unit, { unit = it }, label = { Text("الوحدة (مثل: كرتون)") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank() && unit.isNotBlank(), onClick = { onSave(name, unit) }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

/** خلية جدول بعرض ثابت لتمرير أفقي على الشاشات الضيقة. */
@Composable
fun Cell(text: String, w: Int, bold: Boolean = false, color: Color = Color.Unspecified) {
    Text(text, Modifier.width(w.dp).padding(horizontal = 4.dp, vertical = 8.dp), fontSize = 13.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center, color = color)
}
