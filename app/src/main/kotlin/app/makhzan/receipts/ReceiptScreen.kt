package app.makhzan.receipts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import makhzan.core.ContentHint
import makhzan.core.Dates
import makhzan.core.Footer
import makhzan.core.Item
import makhzan.core.MeasureForm
import makhzan.core.Palette
import makhzan.core.Qty
import makhzan.core.Receipt
import makhzan.core.ReceiptLine
import makhzan.core.Session
import makhzan.core.Supplier
import makhzan.data.Messages
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun ReceiptScreen(env: AppEnv, session: Session, onBack: () -> Unit, onHome: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val scope = rememberCoroutineScope()
    var receipt by remember { mutableStateOf<Receipt?>(null) }
    var dateMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    var suppliers by remember { mutableStateOf<List<Supplier>>(emptyList()) }
    var supplier by remember { mutableStateOf<Supplier?>(null) }
    var invoice by remember { mutableStateOf("") }
    var dup by remember { mutableStateOf<String?>(null) }
    var item by remember { mutableStateOf<Item?>(null) }
    var unit by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }
    var content by remember { mutableStateOf("") }
    var contentUnit by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var postedNumber by remember { mutableStateOf<String?>(null) }
    var showTemp by remember { mutableStateOf(false) }
    var confirmPost by remember { mutableStateOf(false) }
    var confirmDeleteDraft by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        suppliers = env.attempt { env.suppliers.list() }.getOrDefault(emptyList())
        env.attempt { env.receipts.latestDraft(session.userId)?.let(env.receipts::get) }.getOrNull()?.let { receipt = it; dateMillis = it.occurredAt }
    }
    LaunchedEffect(supplier, invoice, receipt?.id) {
        val s = supplier
        dup = if (s == null || invoice.isBlank()) null else {
            val used = env.attempt { env.receipts.invoiceUsedIn(s.id, invoice, receipt?.id ?: "") }.getOrDefault(emptyList())
            if (used.isEmpty()) null else "تنبيه: رقم الفاتورة $invoice سُجّل سابقاً لهذا المورد في السند: ${used.joinToString("، ")}"
        }
    }

    fun clearItem() { item = null; unit = ""; qty = "1"; content = ""; contentUnit = ""; note = "" }
    fun applyUnit(i: Item, u: String) {
        unit = u
        content = i.suggestedContent(u)?.let { Qty.format(it.milli) } ?: ""
        contentUnit = ContentHint.unit(i, u)
    }
    fun pick(i: Item) {
        error = null; item = i; qty = "1"; note = ""
        val u = i.defaultUnit ?: ContentHint.unitsOf(i).firstOrNull() ?: ""
        applyUnit(i, u)
    }
    fun act(block: () -> Receipt?, after: (Receipt?) -> Unit = {}) {
        busy = true; error = null
        scope.launch {
            env.attempt(block).fold({ after(it) }, { error = Messages.of(it) })
            busy = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("تسجيل الوارد", onBack, onHome)
        val posted = postedNumber
        if (posted != null) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Banner("تم اعتماد السند رقم $posted", Palette.GREEN)
                BigButton("سند جديد", Palette.GREEN) { postedNumber = null; receipt = null; dateMillis = System.currentTimeMillis(); invoice = ""; clearItem() }
                SoftButton("الرئيسية", onClick = onHome)
            }
            return@Column
        }
        val lines: List<ReceiptLine> = receipt?.lines.orEmpty()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LabeledRow("التاريخ") {
                DateField(dateMillis, zone) { day ->
                    if (day.isAfter(LocalDate.now(zone))) error = Messages.of("DATE_IN_FUTURE")
                    else {
                        error = null
                        val at = Dates.at(day, System.currentTimeMillis(), zone)
                        dateMillis = at
                        receipt?.let { r -> act({ env.receipts.setDate(session.userId, r.id, at); env.receipts.get(r.id) }) { receipt = it } }
                    }
                }
            }
            LabeledRow("المورد") {
                val names = listOf("بدون مورد") + suppliers.map { it.name }
                DropdownField(supplier?.name ?: "بدون مورد", names, { i -> supplier = if (i == 0) null else suppliers[i - 1] })
            }
            Text("يمكنك تغيير المورد بين الأسطر لتسجيل أكثر من مورد في السند نفسه. المورد المختار يُطبَّق على الأسطر التي تضيفها بعده.", fontSize = 12.sp)
            LabeledRow("رقم الفاتورة") {
                OutlinedTextField(invoice, { invoice = it.take(30) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("اختياري، يُسجَّل مع كل سطر") }, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp))
            }
            dup?.let { Banner(it, Palette.ORANGE) }
            ErrorText(error)

            if (item == null) {
                ItemSearch(env, onPick = ::pick, onAddTemporary = { showTemp = true })
            } else {
                val cur = item!!
                Card2 {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("الصنف", fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 10.dp))
                        Text(cur.name + if (cur.isTemporary) "  (مؤقت)" else "", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = col(Palette.NAVY))
                    }
                    Text(cur.code, fontSize = 13.sp)
                    val units = ContentHint.unitsOf(cur)
                    LabeledRow("الوحدة") {
                        if (units.isEmpty()) OutlinedTextField(unit, { v -> unit = v }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("مثل: كرتون") })
                        else DropdownField(unit, units, { i -> applyUnit(cur, units[i]) })
                    }
                    LabeledRow("الكمية") { QtyStepper(qty, { v -> qty = v }, min = 1000) }
                    LabeledRow("محتوى الوحدة") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QtyStepper(content, { v -> content = v }, modifier = Modifier.weight(1f))
                            OutlinedTextField(contentUnit, { v -> contentUnit = v }, singleLine = true, modifier = Modifier.width(88.dp), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp))
                        }
                    }
                    Text("اتركه فارغاً أو 0 إن كان المحتوى غير معروف.", fontSize = 12.sp)
                    LabeledRow("الإجمالي") {
                        Text(MeasureForm.totalText(unit, qty, content, contentUnit), fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FIELD_BG).padding(14.dp))
                    }
                    LabeledRow("ملاحظات") { OutlinedTextField(note, { v -> note = v.take(200) }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("اختيارية") }) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BigButton("✓  حفظ الصنف", Palette.GREEN, Modifier.weight(2f), enabled = !busy) {
                            act({
                                val m = MeasureForm.build(unit, qty, content, contentUnit)
                                val id = receipt?.id ?: env.receipts.createDraft(session.userId, dateMillis)
                                env.receipts.addLine(session.userId, id, cur.id, supplier?.id, m.unit, m.qtyMilli, m.content, invoice.ifBlank { null }, note.ifBlank { null })
                                env.receipts.get(id)
                            }) { r -> receipt = r; clearItem() }
                        }
                        BigButton("إعادة تفريغ", Palette.GRAY, Modifier.weight(1f)) { clearItem() }
                    }
                }
            }

            // الجدول المباشر
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White)) {
                Text("قائمة الأصناف في هذه العملية (${lines.size})", Modifier.fillMaxWidth().background(col(Palette.NAVY)).padding(12.dp),
                    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (lines.isEmpty()) Text("لم تُضف أصناف بعد.", Modifier.padding(14.dp), fontSize = 14.sp)
                else Column(Modifier.horizontalScroll(rememberScrollState())) {
                    Row(Modifier.background(Color(0xFFDCE6F7))) {
                        Cell("م", 34, true); Cell("الصنف", 130, true); Cell("الوحدة", 64, true); Cell("الكمية", 56, true); Cell("العبوة", 76, true)
                        Cell("الإجمالي", 76, true); Cell("الفاتورة", 70, true); Cell("المورد", 90, true); Cell("ملاحظات", 90, true); Cell("حذف", 48, true)
                    }
                    lines.forEachIndexed { n, l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Cell("${n + 1}", 34); Cell(l.itemName + if (l.temporary) " (مؤقت)" else "", 130, bold = true, color = if (l.temporary) col(Palette.ORANGE) else Color.Unspecified)
                            Cell(l.measure.unit, 64); Cell(Qty.format(l.measure.qtyMilli), 56)
                            Cell(l.measure.content?.let { c -> "${Qty.format(c.milli)} ${c.unit}" } ?: "—", 76)
                            Cell(l.measure.totalMilli?.let { t -> "${Qty.format(t)} ${l.measure.content!!.unit}" } ?: "—", 76)
                            Cell(l.invoiceNo ?: "—", 70); Cell(l.supplierName, 90); Cell(l.note ?: "—", 90)
                            Text("🗑", Modifier.width(48.dp).clickable(enabled = !busy) {
                                act({ env.receipts.removeLine(session.userId, receipt!!.id, l.id); env.receipts.get(receipt!!.id) }) { r -> receipt = r }
                            }.padding(8.dp), fontSize = 18.sp)
                        }
                    }
                }
            }
            val f = Footer.of(lines.map { it.itemId to it.measure })
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FIELD_BG).padding(12.dp)) {
                Text("عدد الأصناف: ${f.items}   ·   عدد الأسطر: ${f.lines}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (f.perUnit.isNotEmpty()) Text("الإجمالي لكل وحدة: ${f.unitsText()}", fontSize = 15.sp)
            }
            val isDraft = receipt == null || receipt?.status == makhzan.core.ReceiptStatus.DRAFT
            if (isDraft) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigButton("تعديل", Palette.ORANGE, Modifier.weight(1f), enabled = lines.isNotEmpty() && !busy) {
                        lines.firstOrNull()?.let { first ->
                            val matched = runCatching { env.catalog.get(first.itemId) }.getOrNull()
                            if (matched != null) {
                                pick(matched); unit = first.measure.unit; qty = Qty.format(first.measure.qtyMilli)
                                content = first.measure.content?.let { Qty.format(it.milli) } ?: ""; contentUnit = first.measure.content?.unit ?: ""
                                note = first.note ?: ""; if (!first.invoiceNo.isNullOrBlank()) invoice = first.invoiceNo!!
                            }
                        }
                    }
                    BigButton("حذف", Palette.RED, Modifier.weight(1f), enabled = receipt != null && !busy) { confirmDeleteDraft = true }
                    BigButton("اعتماد", Palette.BLUE, Modifier.weight(1f), enabled = lines.isNotEmpty() && !busy) { confirmPost = true }
                }
            }
            SoftButton("حفظ كمسودة والخروج", onClick = onBack)
            Text("المسودة تُحفظ تلقائياً مع كل صنف وتُستأنف عند العودة.", fontSize = 12.sp)
        }
    }

    if (showTemp) TempItemDialog(onDismiss = { showTemp = false }) { name, u ->
        showTemp = false
        scope.launch { env.attempt { env.catalog.addTemporary(session.userId, name, u) }.fold({ pick(it) }, { error = Messages.of(it) }) }
    }
    if (confirmPost) AlertDialog(
        onDismissRequest = { confirmPost = false },
        title = { Text("اعتماد السند؟") },
        text = { Text("بعد الاعتماد لا يمكن تعديل السند. الإلغاء للمدير فقط وبسبب مكتوب.") },
        confirmButton = {
            TextButton(onClick = {
                confirmPost = false
                val r = receipt!!
                act({ env.receipts.post(session.userId, r.id); env.receipts.get(r.id) }) { postedNumber = it!!.number }
            }) { Text("اعتماد") }
        },
        dismissButton = { TextButton(onClick = { confirmPost = false }) { Text("رجوع") } },
    )
    if (confirmDeleteDraft && receipt != null) AlertDialog(
        onDismissRequest = { confirmDeleteDraft = false },
        title = { Text("تأكيد حذف العملية؟") },
        text = { Text("سيتم حذف مسودة الوارد نهائياً قبل الاعتماد.") },
        confirmButton = {
            TextButton(onClick = {
                confirmDeleteDraft = false
                val draftId = receipt!!.id
                act({ deleteReceiptDraftCompat(env.receipts, session.userId, draftId); null }) { receipt = null; clearItem() }
            }) { Text("حذف") }
        },
        dismissButton = { TextButton(onClick = { confirmDeleteDraft = false }) { Text("إلغاء") } },
    )
}
