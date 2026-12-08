package app.makhzan.receipts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import makhzan.core.Palette
import makhzan.core.Session
import makhzan.data.Messages
import makhzan.data.UserInfo

@Composable
fun PinField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.filter { ch -> ch.isDigit() }.take(12)) }, label = { Text(label) },
        singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
    )
}

@Composable
fun ErrorText(text: String?) { if (text != null) Banner(text, Palette.RED) }

/** أول تشغيل: إنشاء حساب المدير. */
@Composable
fun SetupScreen(env: AppEnv, onDone: (Session) -> Unit) {
    var name by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("مرحباً بك في إدارة المخازن", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("أنشئ حساب المدير الأول. يمكنك لاحقاً إضافة مسؤول المخزن من شاشة المستخدمين.", fontSize = 16.sp)
        OutlinedTextField(name, { name = it }, label = { Text("اسم المدير") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        PinField("الرمز السري (4 إلى 12 رقماً)", pin) { pin = it }
        PinField("تأكيد الرمز السري", confirm) { confirm = it }
        ErrorText(error)
        BigButton("إنشاء الحساب", Palette.NAVY, enabled = !busy) {
            busy = true; error = null
            scope.launch {
                env.attempt { env.auth.setup(name, pin, confirm) }.fold({ onDone(it) }, { error = Messages.of(it); busy = false })
            }
        }
        Text("احتفظ بالرمز في مكان آمن. لا يمكن استرجاعه، لكن المدير يستطيع تغيير رمز أي مستخدم.", fontSize = 14.sp)
    }
}

@Composable
fun LoginScreen(env: AppEnv, onDone: (Session) -> Unit) {
    var users by remember { mutableStateOf<List<UserInfo>>(emptyList()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        users = env.attempt { env.auth.loginChoices() }.getOrDefault(emptyList())
        selected = users.firstOrNull()?.id
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("تسجيل الدخول", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("اختر المستخدم", fontSize = 16.sp)
        users.forEach { u ->
            val on = u.id == selected
            if (on) BigButton("${u.name}  (${if (u.role == makhzan.core.Role.MANAGER) "المدير" else "مسؤول المخزن"})", Palette.NAVY) { }
            else SoftButton("${u.name}  (${if (u.role == makhzan.core.Role.MANAGER) "المدير" else "مسؤول المخزن"})") { selected = u.id; error = null; pin = "" }
        }
        PinField("الرمز السري", pin) { pin = it }
        ErrorText(error)
        BigButton("دخول", Palette.GREEN, enabled = !busy && selected != null && pin.length >= 4) {
            busy = true; error = null
            scope.launch {
                env.attempt { env.auth.login(selected!!, pin) }.fold({ onDone(it) }, { error = Messages.of(it); pin = ""; busy = false })
            }
        }
    }
}
