package app.makhzan.receipts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import makhzan.core.Action
import makhzan.core.Dates
import makhzan.core.Qty
import makhzan.core.Receipt
import makhzan.core.ReceiptStatus
import makhzan.core.ReportDocs
import makhzan.core.Reports
import makhzan.core.Session
import makhzan.core.ShortageReport
import makhzan.core.ShortageStatus
import makhzan.core.Shortages
import makhzan.data.Messages
import makhzan.data.ReceiptSummary
import makhzan.data.ShortageSummary
import java.time.ZoneId

private sealed interface Open {
    data class R(val id: String) : Open
    data class S(val id: String) : Open
}

private val Palette_ORANGE = makhzan.core.Palette.ORANGE
private val Palette_GREEN = makhzan.core.Palette.GREEN
private val Palette_RED = makhzan.core.Palette.RED

private fun statusLabel(s: ReceiptStatus): Pair<String, Long> = when (s) {
    ReceiptStatus.DRAFT -> "مسودة" to Palette_ORANGE
    ReceiptStatus.POSTED -> "معتمد" to Palette_GREEN
    ReceiptStatus.VOIDED -> "ملغى" to Palette_RED
}

/** أرشيف العمليات: كل السندات والتقارير السابقة (معتمدة، ملغاة، مسودات) للرجوع وإعادة التصدير. للقراءة فقط. */
@Composable
fun ArchiveScreen(env: AppEnv, session: Session, onBack: () -> Unit, onHome: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    var tab by remember { mutableStateOf(0) }
    var receipts by remember { mutableStateOf<List<ReceiptSummary>>(emptyList()) }
    var shortages by remember { mutableStateOf<List<ShortageSummary>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<Open?>(null) }
    LaunchedEffect(open) {
        receipts = env.attempt { env.receipts.summaries() }.getOrDefault(emptyList())
        shortages = env.attempt { env.shortages.summaries() }.getOrDefault(emptyList())
    }
    val o = open
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("أرشيف العمليات", { if (o != null) open = null else onBack() }, onHome)
        when (o) {
            is Open.R -> ReceiptDetail(env, session, o.id, zone)
            is Open.S -> ShortageDetail(env, session, o.id, zone)
            null -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("سندات الوارد (${receipts.size})", "تقارير النواقص (${shortages.size})").forEachIndexed { i, t ->
                        if (tab == i) BigButton(t, makhzan.core.Palette.NAVY, Modifier.weight(1f)) { } else SoftButton(t, Modifier.weight(1f)) { tab = i; query = "" }
                    }
                }
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("🔍  بحث برقم السند أو اسم المورد…") })
                val q = query.trim()
                if (tab == 0) {
                    val list = receipts.filter { q.isEmpty() || it.number.contains(q, true) || it.suppliers.any { s -> s.contains(q) } }
                    if (list.isEmpty()) Text("لا توجد سندات.", fontSize = 15.sp)
                    list.forEach { r ->
                        val (label, color) = statusLabel(r.status)
                        Card2(Modifier.clickable { open = Open.R(r.id) }) {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(r.number, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text(label, color = col(color), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                            Text(Dates.format(r.occurredAt, zone) + "  ·  ${r.lines} سطر", fontSize = 14.sp)
                            if (r.suppliers.isNotEmpty()) Text(r.suppliers.joinToString("، "), fontSize = 14.sp)
                        }
                    }
                } else {
                    val list = shortages.filter { q.isEmpty() || it.number.contains(q, true) || (it.supplierName ?: "").contains(q) }
                    if (list.isEmpty()) Text("لا توجد تقارير.", fontSize = 15.sp)
                    list.forEach { r ->
                        val sub = r.status == ShortageStatus.SUBMITTED
                        Card2(Modifier.clickable { open = Open.S(r.id) }) {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(r.number, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text(if (sub) "معتمد" else "مسودة", color = col(if (sub) Palette_GREEN else Palette_ORANGE), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                            Text(Dates.format(r.createdAt, zone) + "  ·  ${r.lines} صنف", fontSize = 14.sp)
                            Text(r.supplierName ?: "بدون مورد", fontSize = 14.sp)
                        }
                    }
                }
                Text("يُعرض الأحدث أولاً (حتى 300 عملية).", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ReceiptDetail(env: AppEnv, session: Session, id: String, zone: ZoneId) {
    val scope = rememberCoroutineScope()
    var r by remember { mutableStateOf<Receipt?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var voiding by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(reload) { env.attempt { env.receipts.get(id) }.fold({ r = it }, { error = Messages.of(it) }) }
    val rec = r ?: run { ErrorText(error); return }
    val (label, color) = statusLabel(rec.status)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("السند ${rec.number}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(Dates.format(rec.occurredAt, zone) + "  ·  " + label, fontSize = 16.sp, color = col(color), fontWeight = FontWeight.Bold)
        if (rec.status == ReceiptStatus.VOIDED) Banner("سند ملغى. السبب: ${rec.voidReason ?: "—"}", makhzan.core.Palette.RED)
        info?.let { Banner(it, makhzan.core.Palette.GREEN) }
        ErrorText(error)
        rec.lines.forEachIndexed { i, l ->
            Card2 {
                Text("${i + 1}.  ${l.itemName}" + if (l.temporary) "  (مؤقت)" else "", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("${l.itemCode}  ·  ${l.supplierName}" + (l.invoiceNo?.let { "  ·  فاتورة $it" } ?: ""), fontSize = 13.sp)
                Text(l.measure.describe() + (l.measure.totalMilli?.let { t -> "  =  ${Qty.format(t)} ${l.measure.content!!.unit}" } ?: ""), fontSize = 15.sp)
                l.note?.let { Text("ملاحظة: $it", fontSize = 13.sp) }
            }
        }
        if (rec.lines.isEmpty()) Text("لا توجد أسطر.", fontSize = 14.sp)
        if (rec.status == ReceiptStatus.POSTED) {
            PdfButtons(env, {
                val items = env.catalog.all().associateBy { it.id }
                ReportDocs.receipts(Reports.receipts(listOf(rec), rec.occurredAt, rec.occurredAt + 1, null, items),
                    Dates.day(rec.occurredAt, zone), Dates.day(rec.occurredAt, zone), "السند ${rec.number}", zone, System.currentTimeMillis())
            }) { error = it }
            if (session.can(Action.VOID_RECEIPT)) BigButton("إلغاء السند (للمدير)", makhzan.core.Palette.RED) { voiding = true; reason = "" }
        }
        if (rec.status == ReceiptStatus.VOIDED && info == null) SoftButton("نسخ كمسودة للتصحيح") {
            error = null
            scope.launch {
                env.attempt { env.receipts.copyAsDraft(session.userId, rec.id) }.fold(
                    { info = "أُنشئت مسودة بنفس الأسطر. أكملها من «تسجيل وارد جديد» ثم اعتمدها."  }, { error = Messages.of(it) })
            }
        }
        if (rec.status == ReceiptStatus.DRAFT) Text("هذه مسودة غير معتمدة. أكملها من «تسجيل وارد جديد».", fontSize = 14.sp)
    }
    if (voiding) AlertDialog(
        onDismissRequest = { voiding = false },
        title = { Text("إلغاء السند ${rec.number}؟") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("يبقى السند محفوظاً بحالة «ملغى» ولا يدخل في التقارير. اكتب السبب:", fontSize = 14.sp)
                OutlinedTextField(reason, { reason = it.take(200) }, singleLine = false)
            }
        },
        confirmButton = {
            TextButton(enabled = reason.isNotBlank(), onClick = {
                voiding = false
                scope.launch { env.attempt { env.receipts.void(session.userId, rec.id, reason) }.fold({ reload++ }, { error = Messages.of(it) }) }
            }) { Text("إلغاء السند") }
        },
        dismissButton = { TextButton(onClick = { voiding = false }) { Text("رجوع") } },
    )
}

@Composable
private fun ShortageDetail(env: AppEnv, session: Session, id: String, zone: ZoneId) {
    var r by remember { mutableStateOf<ShortageReport?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { env.attempt { env.shortages.get(id) }.fold({ r = it }, { error = Messages.of(it) }) }
    val rep = r ?: run { ErrorText(error); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("تقرير ${rep.number}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(Dates.format(rep.createdAt, zone) + "  ·  " + (rep.supplierName ?: "بدون مورد") + "  ·  " + if (rep.status == ShortageStatus.SUBMITTED) "معتمد" else "مسودة", fontSize = 15.sp)
        ErrorText(error)
        rep.lines.forEachIndexed { i, l ->
            val zero = l.remaining.isNotEmpty() && l.remaining.all { it.qtyMilli == 0L }
            Card2 {
                Text("${i + 1}.  ${l.itemName}" + if (l.temporary) "  (مؤقت)" else "", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(l.itemCode, fontSize = 13.sp)
                if (zero) Text("نفاد المخزون", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = col(makhzan.core.Palette.RED))
                else Text(l.remaining.joinToString(" + ") { it.describe() } + (Shortages.displayTotal(l.remaining)?.let { t -> "  =  ${Qty.format(t.milli)} ${t.unit}" } ?: ""), fontSize = 15.sp)
                l.note?.let { Text("ملاحظة: $it", fontSize = 13.sp) }
            }
        }
        if (rep.status == ShortageStatus.SUBMITTED) PdfButtons(env, {
            ReportDocs.shortages(rep, env.reports.shortages(session.userId, rep.id), zone, System.currentTimeMillis())
        }) { error = it }
        else Text("هذه مسودة. أكملها من «النواقص والمتبقي» ثم اعتمدها.", fontSize = 14.sp)
    }
}
