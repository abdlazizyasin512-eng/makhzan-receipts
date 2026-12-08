package app.makhzan.receipts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import makhzan.core.Palette
import makhzan.core.ReceiptsReport
import makhzan.core.ReportDocs
import makhzan.core.Session
import makhzan.core.Supplier
import makhzan.data.Messages
import java.time.LocalDate
import java.time.ZoneId

private val PRESETS = listOf("اليوم", "آخر 7 أيام", "هذا الشهر", "فترة محددة")

private fun LocalDate.millis(zone: ZoneId) = atStartOfDay(zone).toInstant().toEpochMilli()
private fun LocalDate.noon(zone: ZoneId) = atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

/** تقارير الوارد: اختر الفترة والمورد، ثم أنشئ التقرير وشاركه PDF. التقرير مقسم حسب المورد ثم الفاتورة. */
@Composable
fun ReportsScreen(env: AppEnv, session: Session, onBack: () -> Unit, onHome: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val scope = rememberCoroutineScope()
    var preset by remember { mutableStateOf(0) }
    var from by remember { mutableStateOf(today) }
    var to by remember { mutableStateOf(today) }
    var suppliers by remember { mutableStateOf<List<Supplier>>(emptyList()) }
    var supplier by remember { mutableStateOf<Supplier?>(null) }
    var report by remember { mutableStateOf<ReceiptsReport?>(null) }
    var shown by remember { mutableStateOf<Triple<LocalDate, LocalDate, String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { suppliers = env.attempt { env.suppliers.list(includeInactive = true) }.getOrDefault(emptyList()) }

    fun choose(i: Int) {
        preset = i; report = null
        when (i) {
            0 -> { from = today; to = today }
            1 -> { from = today.minusDays(6); to = today }
            2 -> { from = today.withDayOfMonth(1); to = today }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("تقارير الوارد", onBack, onHome)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("الفترة", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            PRESETS.chunked(2).forEachIndexed { r, pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEachIndexed { k, name ->
                        val i = r * 2 + k
                        if (preset == i) BigButton(name, Palette.NAVY, Modifier.weight(1f)) { }
                        else SoftButton(name, Modifier.weight(1f)) { choose(i) }
                    }
                }
            }
            if (preset == 3) {
                LabeledRow("من") { DateField(from.noon(zone), zone) { d -> from = d; if (to.isBefore(d)) to = d; report = null } }
                LabeledRow("إلى") { DateField(to.noon(zone), zone) { d -> to = d; if (from.isAfter(d)) from = d; report = null } }
            } else Text("من ${from} إلى ${to}".replace('-', '/'), fontSize = 14.sp)
            LabeledRow("المورد") {
                DropdownField(supplier?.name ?: "كل الموردين", listOf("كل الموردين") + suppliers.map { it.name }, { i -> supplier = if (i == 0) null else suppliers[i - 1]; report = null })
            }
            ErrorText(error)
            BigButton(if (busy) "جارٍ الإنشاء…" else "إنشاء التقرير", Palette.ORANGE, enabled = !busy) {
                busy = true; error = null
                scope.launch {
                    env.attempt { env.reports.receipts(session.userId, from.millis(zone), to.plusDays(1).millis(zone), supplier?.id) }
                        .fold({ report = it; shown = Triple(from, to, supplier?.name ?: "كل الموردين") }, { error = Messages.of(it) })
                    busy = false
                }
            }
            val r = report
            val s = shown
            if (r != null && s != null) {
                Card2 {
                    val lines = r.sections.sumOf { it.rows.size }
                    if (lines == 0) Text("لا توجد سندات معتمدة في هذه الفترة.", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    else {
                        Text("$lines سطر في ${r.sections.size} مجموعة (مورد/فاتورة)", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        r.sections.take(12).forEach { sec -> Text("• ${sec.supplierName} — " + (sec.invoiceNo?.let { "فاتورة $it" } ?: "بدون فاتورة") + " (${sec.rows.size})", fontSize = 14.sp) }
                        if (r.sections.size > 12) Text("… و${r.sections.size - 12} أخرى في الملف", fontSize = 13.sp)
                    }
                    if (r.voidedNumbers.isNotEmpty()) Text("سندات ملغاة في الفترة: ${r.voidedNumbers.joinToString("، ")}", fontSize = 14.sp, color = col(Palette.RED))
                }
                PdfButtons(env, { ReportDocs.receipts(r, s.first, s.second, s.third, zone, System.currentTimeMillis()) }) { error = it }
            }
        }
    }
}
