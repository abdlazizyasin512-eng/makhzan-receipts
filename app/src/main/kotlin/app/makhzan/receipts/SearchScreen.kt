package app.makhzan.receipts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import makhzan.core.Item
import makhzan.core.Palette
import makhzan.core.Qty
import makhzan.core.Session
import makhzan.data.Messages

/** بحث عن صنف وعرض بياناته (بلا أي أرصدة). للمدير: دمج الصنف المؤقت في صنف من القائمة. */
@Composable
fun SearchScreen(env: AppEnv, session: Session, onBack: () -> Unit, onHome: () -> Unit) {
    val scope = rememberCoroutineScope()
    var item by remember { mutableStateOf<Item?>(null) }
    var merging by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<Item?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("البحث عن صنف", onBack, onHome)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ok?.let { Banner(it, Palette.GREEN) }
            ErrorText(error)
            val cur = item
            if (merging && cur != null) {
                Text("اختر الصنف الصحيح الذي سيُدمج فيه «${cur.name}»:", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                ItemSearch(env, onPick = { target = it }, onAddTemporary = null)
                SoftButton("إلغاء الدمج") { merging = false }
            } else {
                ItemSearch(env, onPick = { item = it; ok = null; error = null }, onAddTemporary = null)
                if (cur != null) Card2 {
                    Text(cur.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = col(Palette.NAVY))
                    Text("رقم الصنف: ${cur.code}", fontSize = 15.sp)
                    if (cur.isTemporary) Text("صنف مؤقت" + if (cur.mergedIntoId != null) " (مدموج)" else " — بانتظار دمج المدير", fontSize = 15.sp, color = col(Palette.ORANGE), fontWeight = FontWeight.Bold)
                    if (!cur.isActive) Text("معطّل", fontSize = 15.sp, color = col(Palette.RED))
                    cur.category?.let { Text("التصنيف: $it", fontSize = 14.sp) }
                    if (cur.units.isEmpty()) Text("الوحدة: ${cur.defaultUnit ?: "—"}", fontSize = 15.sp)
                    cur.units.forEach { u -> Text("• ${u.name}" + (u.content?.let { c -> "  = ${Qty.format(c.milli)} ${c.unit}" } ?: ""), fontSize = 15.sp) }
                    if (cur.barcodes.isNotEmpty()) Text("باركود: ${cur.barcodes.joinToString("، ")}", fontSize = 13.sp)
                    if (session.can(Action.MERGE_ITEMS) && cur.isTemporary && cur.mergedIntoId == null)
                        SoftButton("دمج في صنف من القائمة") { merging = true; error = null }
                }
            }
        }
    }
    val t = target
    val src = item
    if (t != null && src != null) AlertDialog(
        onDismissRequest = { target = null },
        title = { Text("تأكيد الدمج") },
        text = { Text("سيُربط «${src.name}» (مؤقت) بـ «${t.name}» (${t.code}) في التقارير. السندات القديمة تبقى كما كُتبت ولا تتغير.") },
        confirmButton = {
            TextButton(onClick = {
                target = null
                scope.launch {
                    env.attempt { env.catalog.merge(session.userId, src.id, t.id) }.fold(
                        { ok = "تم دمج «${src.name}» في «${t.name}»."; merging = false; item = null }, { error = Messages.of(it) })
                }
            }) { Text("دمج") }
        },
        dismissButton = { TextButton(onClick = { target = null }) { Text("إلغاء") } },
    )
}
