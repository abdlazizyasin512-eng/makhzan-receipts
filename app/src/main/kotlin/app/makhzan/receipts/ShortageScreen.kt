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
import makhzan.core.Item
import makhzan.core.Measure
import makhzan.core.MeasureForm
import makhzan.core.Palette
import makhzan.core.Qty
import makhzan.core.Session
import makhzan.core.ShortageLine
import makhzan.core.ShortageReport
import makhzan.core.ShortageStatus
import makhzan.core.Shortages
import makhzan.core.Supplier
import makhzan.data.Messages
import java.time.ZoneId

private val ZERO_BG = Color(0xFFFDE3E3)

private fun ShortageLine.isZero() = remaining.isNotEmpty() && remaining.all { it.qtyMilli == 0L }

@Composable
fun ShortageScreen(env: AppEnv, session: Session, onBack: () -> Unit, onHome: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<ShortageReport?>(null) }
    var suppliers by remember { mutableStateOf<List<Supplier>>(emptyList()) }
    var supplier by remember { mutableStateOf<Supplier?>(null) }
    var item by remember { mutableStateOf<Item?>(null) }
    var pending by remember { mutableStateOf<List<Measure>>(emptyList()) }
    var unit by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("0") }
    var content by remember { mutableStateOf("") }
    var contentUnit by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var showTemp by remember { mutableStateOf(false) }
    var confirmSubmit by remember { mutableStateOf(false) }
    var confirmDeleteDraft by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        suppliers = env.attempt { env.suppliers.list() }.getOrDefault(emptyList())
        env.attempt { env.shortages.latestDraft(session.userId)?.let(env.shortages::get) }.getOrNull()?.let { r ->
            report = r; supplier = r.supplierId?.let { id -> suppliers.firstOrNull { it.id == id } }
        }
    }

    fun clearItem() { item = null; pending = emptyList(); unit = ""; qty = "0"; content = ""; contentUnit = ""; note = "" }
    fun applyUnit(i: Item, u: String) {
        unit = u
        content = i.suggestedContent(u)?.let { Qty.format(it.milli) } ?: ""
        contentUnit = ContentHint.unit(i, u)
    }
    fun pick(i: Item) {
        error = null; item = i; pending = emptyList(); qty = "0"; note = ""
        applyUnit(i, i.defaultUnit ?: ContentHint.unitsOf(i).firstOrNull() ?: "")
    }
    fun edit(l: ShortageLine) {
        scope.launch {
            env.attempt { env.catalog.get(l.itemId) }.fold({ i ->
                error = null; item = i; pending = l.remaining.dropLast(1)
                val last = l.remaining.last()
                unit = last.unit; qty = Qty.format(last.qtyMilli)
                content = last.content?.let { Qty.format(it.milli) } ?: ""; contentUnit = last.content?.unit ?: ContentHint.unit(i, last.unit)
                note = l.note ?: ""
            }, { error = Messages.of(it) })
        }
    }
    fun act(block: () -> ShortageReport?, after: (ShortageReport?) -> Unit = {}) {
        busy = true; error = null
        scope.launch { env.attempt(block).fold({ after(it) }, { error = Messages.of(it) }); busy = false }
    }

    val current = report
    val frozen = current?.status == ShortageStatus.SUBMITTED
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("تسجيل النواقص والمتبقي", onBack, onHome)
        val lines = current?.lines.orEmpty()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LabeledRow("التاريخ") { DateField(current?.createdAt ?: System.currentTimeMillis(), zone, enabled = false) { } }
            LabeledRow("المورد") {
                val names = listOf("بدون مورد") + suppliers.map { it.name }
                DropdownField(if (current != null) (current.supplierName ?: "بدون مورد") else (supplier?.name ?: "بدون مورد"), names,
                    { i -> supplier = if (i == 0) null else suppliers[i - 1] }, enabled = current == null)
            }
            if (current != null && !frozen) Text("المورد مثبّت بعد أول صنف. لتغييره أرسل هذا التقرير ثم ابدأ تقريراً جديداً.", fontSize = 12.sp)
            if (frozen) Banner("تم اعتماد التقرير رقم ${current!!.number} وتجميده. لا يمكن تعديله.", Palette.GREEN)
            ErrorText(error)

            if (!frozen) {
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
                        pending.forEachIndexed { n, p ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FIELD_BG).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(p.describe(), fontSize = 16.sp, modifier = Modifier.weight(1f))
                                Text("✕", fontSize = 18.sp, modifier = Modifier.clickable { pending = pending.filterIndexed { i, _ -> i != n } }.padding(6.dp))
                            }
                        }
                        val units = ContentHint.unitsOf(cur)
                        LabeledRow("الوحدة") {
                            if (units.isEmpty()) OutlinedTextField(unit, { v -> unit = v }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("مثل: علبة") })
                            else DropdownField(unit, units, { i -> applyUnit(cur, units[i]) })
                        }
                        LabeledRow("الكمية المتبقية") { QtyStepper(qty, { v -> qty = v }, min = 0) }
                        if (qty.isNotBlank() && runCatching { Qty.parse(qty) }.getOrNull() == 0L && pending.isEmpty())
                            Text("الصفر يعني أن الصنف نفد.", fontSize = 13.sp, color = col(Palette.RED), fontWeight = FontWeight.Bold)
                        LabeledRow("عبوة الوحدة") {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QtyStepper(content, { v -> content = v }, modifier = Modifier.weight(1f))
                                OutlinedTextField(contentUnit, { v -> contentUnit = v }, singleLine = true, modifier = Modifier.width(88.dp), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp))
                            }
                        }
                        LabeledRow("الإجمالي") {
                            Text(MeasureForm.totalText(unit, qty, content, contentUnit), fontSize = 18.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FIELD_BG).padding(12.dp))
                        }
                        LabeledRow("ملاحظات") { OutlinedTextField(note, { v -> note = v.take(200) }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("اختيارية") }) }
                        SoftButton("+  جزء بوحدة أخرى (مثل: كرتون + حبات)", enabled = unit.isNotBlank()) {
                            runCatching { MeasureForm.build(unit, qty, content, contentUnit) }.fold(
                                { m ->
                                    if (pending.any { it.unit == m.unit }) error = Messages.of("DUPLICATE_UNIT")
                                    else { error = null; pending = pending + m; qty = "0"; content = ""; unit = ContentHint.unitsOf(cur).firstOrNull { u -> pending.none { it.unit == u } } ?: ""; if (unit.isNotEmpty()) applyUnit(cur, unit) }
                                },
                                { error = Messages.of(it) })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BigButton("✓  حفظ الصنف", Palette.GREEN, Modifier.weight(2f), enabled = !busy) {
                                act({
                                    val parts = pending + MeasureForm.build(unit, qty, content, contentUnit)
                                    val id = report?.id ?: env.shortages.create(session.userId, supplier?.id)
                                    env.shortages.putLine(session.userId, id, cur.id, parts, null, note.ifBlank { null })
                                    env.shortages.get(id)
                                }) { r -> report = r; clearItem() }
                            }
                            BigButton("إلغاء", Palette.GRAY, Modifier.weight(1f)) { clearItem() }
                        }
                    }
                }
            }

            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White)) {
                Text("قائمة النواقص والمتبقي (${lines.size})", Modifier.fillMaxWidth().background(col(Palette.NAVY)).padding(12.dp),
                    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (lines.isEmpty()) Text("لم تُضف أصناف بعد.", Modifier.padding(14.dp), fontSize = 14.sp)
                else Column(Modifier.horizontalScroll(rememberScrollState())) {
                    Row(Modifier.background(Color(0xFFDCE6F7))) {
                        Cell("م", 34, true); Cell("الصنف", 130, true); Cell("الوحدة", 80, true); Cell("المتبقي", 64, true)
                        Cell("العبوة", 90, true); Cell("الإجمالي", 80, true); Cell("ملاحظات", 100, true); if (!frozen) Cell("حذف", 48, true)
                    }
                    lines.forEachIndexed { n, l ->
                        Row(Modifier.background(if (l.isZero()) ZERO_BG else Color.Transparent), verticalAlignment = Alignment.CenterVertically) {
                            Cell("${n + 1}", 34)
                            Text(l.itemName + if (l.temporary) " (مؤقت)" else "", Modifier.width(130.dp).clickable(enabled = !frozen && !busy) { edit(l) }.padding(horizontal = 4.dp, vertical = 8.dp),
                                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (l.temporary) col(Palette.ORANGE) else col(Palette.TEXT))
                            Cell(l.remaining.joinToString(" + ") { it.unit }, 80)
                            Cell(l.remaining.joinToString(" + ") { Qty.format(it.qtyMilli) }, 64, bold = true, color = if (l.isZero()) col(Palette.RED) else Color.Unspecified)
                            Cell(l.remaining.joinToString("، ") { m -> m.content?.let { c -> "${Qty.format(c.milli)} ${c.unit}" } ?: "—" }, 90)
                            Cell(Shortages.displayTotal(l.remaining)?.let { t -> "${Qty.format(t.milli)} ${t.unit}" } ?: "—", 80)
                            Cell((if (l.isZero()) "نفاد المخزون" else l.note) ?: "—", 100)
                            if (!frozen) Text("🗑", Modifier.width(48.dp).clickable(enabled = !busy) {
                                act({ env.shortages.removeLine(session.userId, current!!.id, l.itemId); env.shortages.get(current.id) }) { r -> report = r }
                            }.padding(8.dp), fontSize = 18.sp)
                        }
                    }
                }
            }
            val zeros = lines.count { it.isZero() }
            Text("عدد الأصناف: ${lines.size}" + if (zeros > 0) "   ·   نافد: $zeros" else "", fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(FIELD_BG).padding(12.dp))
            if (!frozen) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigButton("تعديل", Palette.ORANGE, Modifier.weight(1f), enabled = lines.isNotEmpty() && !busy) { lines.firstOrNull()?.let { edit(it) } }
                    BigButton("حذف", Palette.RED, Modifier.weight(1f), enabled = current != null && !busy) { confirmDeleteDraft = true }
                    BigButton("اعتماد", Palette.BLUE, Modifier.weight(1f), enabled = lines.isNotEmpty() && !busy) { confirmSubmit = true }
                }
                SoftButton("حفظ كمسودة والخروج", onClick = onBack)
                Text("المسودة تُحفظ تلقائياً مع كل صنف. اضغط اسم الصنف في الجدول لتعديله.", fontSize = 12.sp)
            } else {
                BigButton("تقرير جديد", Palette.GREEN) { report = null; supplier = null; clearItem() }
                SoftButton("الرئيسية", onClick = onHome)
            }
        }
    }

    if (showTemp) TempItemDialog(onDismiss = { showTemp = false }) { name, u ->
        showTemp = false
        scope.launch { env.attempt { env.catalog.addTemporary(session.userId, name, u) }.fold({ pick(it) }, { error = Messages.of(it) }) }
    }
    if (confirmSubmit) AlertDialog(
        onDismissRequest = { confirmSubmit = false },
        title = { Text("اعتماد التقرير؟") },
        text = { Text("بعد الاعتماد تُجمَّد القائمة ولا يمكن تعديلها.") },
        confirmButton = {
            TextButton(onClick = {
                confirmSubmit = false
                val r = report!!
                act({ env.shortages.submit(session.userId, r.id); env.shortages.get(r.id) }) { report = it }
            }) { Text("اعتماد") }
        },
        dismissButton = { TextButton(onClick = { confirmSubmit = false }) { Text("رجوع") } },
    )
    if (confirmDeleteDraft && current != null) AlertDialog(
        onDismissRequest = { confirmDeleteDraft = false },
        title = { Text("تأكيد حذف العملية؟") },
        text = { Text("سيتم حذف مسودة النقص نهائياً قبل الاعتماد.") },
        confirmButton = {
            TextButton(onClick = {
                confirmDeleteDraft = false
                val draftId = current!!.id
                act({ deleteShortageDraftCompat(env.shortages, session.userId, draftId); null }) { report = null; supplier = null; clearItem() }
            }) { Text("حذف") }
        },
        dismissButton = { TextButton(onClick = { confirmDeleteDraft = false }) { Text("إلغاء") } },
    )
}
