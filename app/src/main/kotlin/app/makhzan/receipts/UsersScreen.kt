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
import makhzan.core.Role
import makhzan.core.Session
import makhzan.data.Messages
import makhzan.data.UserInfo

private fun roleName(r: Role) = if (r == Role.MANAGER) "المدير" else "مسؤول المخزن"

@Composable
fun UsersScreen(env: AppEnv, session: Session, onBack: () -> Unit) {
    var users by remember { mutableStateOf<List<UserInfo>>(emptyList()) }
    var reload by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf<String?>(null) }
    var resetFor by remember { mutableStateOf<UserInfo?>(null) }
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) { users = env.attempt { env.users.list(includeInactive = true) }.getOrDefault(emptyList()) }

    fun run(done: String, block: () -> Unit) {
        error = null; ok = null
        scope.launch { env.attempt(block).fold({ ok = done; resetFor = null; adding = false; reload++ }, { error = Messages.of(it) }) }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("المستخدمون", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ok?.let { Banner(it, Palette.GREEN) }
            ErrorText(error)
            if (adding) AddUserForm(onCancel = { adding = false }) { name, role, pin, confirm ->
                run("تمت إضافة المستخدم") { env.auth.addUser(session.userId, name, role, pin, confirm) }
            } else resetFor?.let { u ->
                PinForm("تغيير رمز ${u.name}", onCancel = { resetFor = null }) { pin, confirm ->
                    run("تم تغيير الرمز") { env.auth.resetPin(session.userId, u.id, pin, confirm) }
                }
            } ?: run {
                BigButton("إضافة مستخدم", Palette.GREEN) { adding = true; ok = null; error = null }
                users.forEach { u ->
                    Card2 {
                        Text(u.name + if (u.id == session.userId) "  (أنت)" else "", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(roleName(u.role) + if (!u.isActive) "  ·  معطَّل" else "", fontSize = 15.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftButton("تغيير الرمز", Modifier.weight(1f)) { resetFor = u; ok = null; error = null }
                            if (u.id != session.userId)
                                SoftButton(if (u.isActive) "تعطيل" else "تفعيل", Modifier.weight(1f)) {
                                    run(if (u.isActive) "تم التعطيل" else "تم التفعيل") { env.users.setActive(session.userId, u.id, !u.isActive) }
                                }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddUserForm(onCancel: () -> Unit, onSave: (String, Role, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(Role.STOREKEEPER) }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    Card2 {
        Text("مستخدم جديد", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in listOf(Role.STOREKEEPER, Role.MANAGER)) {
                if (role == r) BigButton(roleName(r), Palette.NAVY, Modifier.weight(1f)) { }
                else SoftButton(roleName(r), Modifier.weight(1f)) { role = r }
            }
        }
        PinField("الرمز السري", pin) { pin = it }
        PinField("تأكيد الرمز", confirm) { confirm = it }
        BigButton("حفظ", Palette.GREEN, enabled = name.isNotBlank() && pin.length >= 4) { onSave(name, role, pin, confirm) }
        SoftButton("إلغاء", onClick = onCancel)
    }
}

@Composable
private fun PinForm(title: String, onCancel: () -> Unit, onSave: (String, String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    Card2 {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        PinField("الرمز الجديد", pin) { pin = it }
        PinField("تأكيد الرمز", confirm) { confirm = it }
        BigButton("حفظ", Palette.GREEN, enabled = pin.length >= 4) { onSave(pin, confirm) }
        SoftButton("إلغاء", onClick = onCancel)
    }
}
