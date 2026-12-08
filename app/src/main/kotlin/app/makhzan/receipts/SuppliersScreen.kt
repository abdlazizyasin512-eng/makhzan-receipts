package app.makhzan.receipts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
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
import makhzan.core.Session
import makhzan.core.Supplier
import makhzan.data.Messages

/** إدارة الموردين (للمدير): إضافة وتعديل الاسم وتعطيل. التعطيل لا يمس السندات السابقة. */
@Composable
fun SuppliersScreen(env: AppEnv, session: Session, onBack: () -> Unit, onHome: () -> Unit) {
    var list by remember { mutableStateOf<List<Supplier>>(emptyList()) }
    var reload by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Supplier?>(null) }
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) { list = env.attempt { env.suppliers.list(includeInactive = true) }.getOrDefault(emptyList()) }
    fun act(block: () -> Unit) {
        error = null
        scope.launch { env.attempt(block).fold({ editing = null; adding = false; name = ""; reload++ }, { error = Messages.of(it) }) }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("الموردون", onBack, onHome)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ErrorText(error)
            if (adding || editing != null) {
                Card2 {
                    Text(if (adding) "مورد جديد" else "تعديل اسم المورد", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(name, { name = it.take(80) }, label = { Text("اسم المورد") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    BigButton("حفظ", Palette.GREEN, enabled = name.isNotBlank()) {
                        val e = editing
                        act { if (e == null) env.suppliers.create(session.userId, name) else env.suppliers.rename(session.userId, e.id, name) }
                    }
                    SoftButton("إلغاء") { adding = false; editing = null; name = ""; error = null }
                }
            } else {
                BigButton("إضافة مورد", Palette.GREEN) { adding = true; name = ""; error = null }
                if (list.isEmpty()) Text("لا يوجد موردون بعد. أضف أول مورد ليظهر في شاشة الوارد.", fontSize = 15.sp)
                list.forEach { s ->
                    Card2 {
                        Text(s.name + if (!s.isActive) "  ·  معطَّل" else "", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftButton("تعديل الاسم", Modifier.weight(1f)) { editing = s; name = s.name; error = null }
                            SoftButton(if (s.isActive) "تعطيل" else "تفعيل", Modifier.weight(1f)) { act { env.suppliers.setActive(session.userId, s.id, !s.isActive) } }
                        }
                    }
                }
            }
        }
    }
}
