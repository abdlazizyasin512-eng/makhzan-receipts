package app.makhzan.receipts

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import makhzan.core.Palette
import makhzan.core.Session
import makhzan.data.ImportResult
import makhzan.data.ImportSummary
import makhzan.data.Issue
import makhzan.data.Messages
import makhzan.data.XlsxReader

private fun displayName(context: android.content.Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: uri.lastPathSegment ?: "ملف"

@Composable
fun ImportScreen(env: AppEnv, session: Session, onBack: () -> Unit) {
    var summary by remember { mutableStateOf<ImportSummary?>(null) }
    var result by remember { mutableStateOf<ImportResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var deactivate by remember { mutableStateOf(false) }
    var confirmMass by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true; error = null; result = null; summary = null; deactivate = false; confirmMass = false
            scope.launch {
                env.attempt {
                    val name = displayName(context, uri)
                    val bytes = context.contentResolver.openInputStream(uri)?.use { XlsxReader.load(it) } ?: throw IllegalStateException("تعذر فتح الملف")
                    env.importFlow.preview(session.userId, name, bytes)
                }.fold({ summary = it }, { error = Messages.of(it) })
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("استيراد وتحديث الأصناف", onBack, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val s = summary
            val r = result
            if (r != null) {
                Banner("تم الاعتماد: ${r.created} صنف جديد، ${r.updated} محدَّث" + if (r.deactivated > 0) "، ${r.deactivated} معطَّل" else "", Palette.GREEN)
                BigButton("اختيار ملف آخر", Palette.BLUE) { picker.launch(arrayOf("*/*")) }
                SoftButton("رجوع للرئيسية", onClick = onBack)
            } else if (s == null) {
                Card2 {
                    Text("اختر ملف Excel (XLSX) بأصناف المحل.", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("ستظهر معاينة بما سيتغير قبل الاعتماد. لا يُحذف شيء، ولا تتأثر السندات السابقة. الخلية الفارغة لا تمسح قيمة محفوظة.", fontSize = 15.sp)
                }
                ErrorText(error)
                if (busy) { CircularProgressIndicator(); Text("جارٍ قراءة الملف…") }
                BigButton("اختيار ملف Excel", Palette.BLUE, enabled = !busy) { picker.launch(arrayOf("*/*")) }
            } else {
                Text(s.fileName, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (s.headerless) Banner("لم يُعثر على صف عناوين، فقُرئت الأعمدة بالترتيب: الرقم، الاسم، الوحدة، المعامل.", Palette.GRAY)
                if (s.ignoredColumns.isNotEmpty()) Text("أعمدة تم تجاهلها: ${s.ignoredColumns.joinToString("، ")}", fontSize = 14.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("جديد", s.newCount, Palette.GREEN, Modifier.weight(1f)); Stat("معدَّل", s.updatedCount, Palette.BLUE, Modifier.weight(1f)); Stat("دون تغيير", s.unchangedCount, Palette.GRAY, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("أخطاء", s.errorCount, Palette.RED, Modifier.weight(1f)); Stat("تنبيهات", s.warningCount, Palette.ORANGE, Modifier.weight(1f)); Stat("غائب عن الملف", s.missingCount, Palette.PURPLE, Modifier.weight(1f))
                }
                if (s.errorCount > 0) Banner("الصفوف التي فيها أخطاء ستُتخطى، وتُطبَّق بقية الصفوف.", Palette.ORANGE)
                Section("أخطاء", s.errorCount, Palette.RED, s.errors.map(Issue::text), open = true)
                Section("تنبيهات", s.warningCount, Palette.ORANGE, s.warnings.map(Issue::text))
                Section("أصناف جديدة", s.newCount, Palette.GREEN, s.newItems.map { "${it.code} — ${it.name}\nالوحدات: ${it.units}" })
                Section("تعديلات", s.updatedCount, Palette.BLUE, s.updates.map { "${it.code} — ${it.name}\n" + it.changes.joinToString("\n") })
                if (s.missingCount > 0) Card2 {
                    Text("${s.missingCount} صنف موجود في التطبيق وغائب عن الملف. سيبقى كما هو ما لم تختر تعطيله.", fontSize = 15.sp)
                    Check("عطّل الأصناف الغائبة عن الملف", deactivate, s.canDeactivate) { deactivate = it; if (!it) confirmMass = false }
                    if (!s.canDeactivate) Text("صحّح أخطاء الملف أولاً لتفعيل التعطيل.", fontSize = 13.sp)
                    if (deactivate && s.deactivationNeedsConfirm) Check("أؤكد تعطيل أكثر من 10% من الأصناف", confirmMass, true) { confirmMass = it }
                }
                ErrorText(error)
                val ready = s.canApply && !busy && (!deactivate || !s.deactivationNeedsConfirm || confirmMass)
                BigButton(if (s.canApply) "اعتماد الاستيراد" else "لا يوجد ما يُعتمد", Palette.GREEN, enabled = ready) {
                    busy = true; error = null
                    scope.launch { env.attempt { env.importFlow.apply(session.userId, deactivate, confirmMass) }.fold({ result = it; summary = null }, { error = Messages.of(it) }); busy = false }
                }
                SoftButton("إلغاء واختيار ملف آخر", enabled = !busy) { env.importFlow.discard(); summary = null; error = null }
            }
        }
    }
}

@Composable
private fun Stat(label: String, n: Int, color: Long, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(col(color)).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(n.toString(), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
private fun Check(text: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange, enabled = enabled)
        Text(text, fontSize = 15.sp)
    }
}

@Composable
private fun Section(title: String, count: Int, color: Long, lines: List<String>, open: Boolean = false) {
    if (count == 0) return
    var expanded by remember { mutableStateOf(open) }
    Card2 {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically) {
            Text("$title ($count)", color = col(color), fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(if (expanded) "▲" else "▼", color = col(color))
        }
        if (expanded) {
            lines.forEach { Text(it, fontSize = 14.sp) }
            if (count > lines.size) Text("… و${count - lines.size} أخرى (تُعرض أول ${lines.size})", fontSize = 13.sp)
        }
    }
}
