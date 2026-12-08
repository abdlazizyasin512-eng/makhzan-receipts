package app.makhzan.receipts

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import makhzan.core.Palette
import makhzan.core.Session
import makhzan.data.BackupCheck
import makhzan.data.BackupVerdict
import makhzan.data.Messages
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class Pending(val file: File, val verdict: BackupVerdict.Ok)

/** النسخ الاحتياطي والاستعادة (للمدير). الاستعادة تستبدل كل البيانات وتحفظ قبلها نسخة أمان تلقائية. */
@Composable
fun BackupScreen(env: AppEnv, session: Session, onBack: () -> Unit, onHome: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val app = ctx.applicationContext as MakhzanApp
    val backup = remember { BackupManager(app, env.db) }
    var error by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf(backup.lastBackupAt()) }
    var pending by remember { mutableStateOf<Pending?>(null) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) {
            busy = true; error = null; ok = null
            scope.launch {
                env.attempt { ctx.contentResolver.openOutputStream(uri)!!.use { backup.export(it) } }
                    .fold({ ok = "تم حفظ النسخة الاحتياطية."; last = backup.lastBackupAt() }, { error = "تعذر حفظ النسخة: " + (it.message ?: "") })
                busy = false
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true; error = null; ok = null
            scope.launch {
                env.attempt {
                    val f = File(Files.dir(ctx, "backup"), "candidate.db")
                    ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                    val facts = backup.inspect(f, makhzan.db.MakhzanDb.Schema.version.toInt())
                    when (val v = BackupCheck.judge(facts, makhzan.db.MakhzanDb.Schema.version.toInt())) {
                        is BackupVerdict.Ok -> Pending(f, v)
                        is BackupVerdict.Rejected -> { f.delete(); throw IllegalStateException(v.reason) }
                    }
                }.fold({ pending = it }, { error = it.message ?: Messages.of(it) })
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("النسخ الاحتياطي والاستعادة", onBack, onHome)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card2 {
                Text("آخر نسخة احتياطية: " + if (last == 0L) "لم تُؤخذ بعد" else SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(last)), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("بيانات المحل كلها محفوظة على هذا الهاتف فقط. خذ نسخة بانتظام واحفظها خارج الهاتف (واتساب لنفسك، بريد، أو ذاكرة خارجية).", fontSize = 14.sp)
                Text("النسخة تحوي السندات والأصناف والمستخدمين ورموزهم المشفرة، فلا ترسلها لغير المدير.", fontSize = 14.sp)
            }
            ok?.let { Banner(it, Palette.GREEN) }
            ErrorText(error)
            BigButton("حفظ نسخة في ملف", Palette.CYAN, enabled = !busy) { save.launch(backup.suggestedName()) }
            BigButton("مشاركة نسخة", Palette.BLUE, enabled = !busy) {
                busy = true; error = null; ok = null
                scope.launch {
                    env.attempt { backup.stage(ctx) }.fold({ f -> last = backup.lastBackupAt(); Files.share(ctx, f, "application/octet-stream", "مشاركة النسخة الاحتياطية") }, { error = "تعذر تجهيز النسخة: " + (it.message ?: "") })
                    busy = false
                }
            }
            Text("الاستعادة", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("تستبدل كل ما في التطبيق الآن بمحتوى النسخة. تُحفظ قبلها نسخة أمان تلقائياً داخل التطبيق.", fontSize = 14.sp)
            BigButton("استعادة من ملف", Palette.RED, enabled = !busy) { pick.launch(arrayOf("*/*")) }
        }
    }

    pending?.let { p ->
        AlertDialog(
            onDismissRequest = { pending = null; p.file.delete() },
            title = { Text("استبدال البيانات الحالية؟") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("النسخة تحوي: ${p.verdict.receipts} سند وارد، ${p.verdict.shortageReports} تقرير نواقص، ${p.verdict.items} صنفاً.", fontSize = 15.sp)
                    Text("سيُستبدل كل ما في التطبيق الآن بها، ثم يُعاد تشغيل التطبيق وتسجّل الدخول من جديد بحسابات النسخة. لا يمكن التراجع إلا بنسخة أخرى.", fontSize = 14.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null; busy = true
                    scope.launch {
                        env.attempt { backup.restore(p.file) }.fold({ backup.restartApp(ctx) }, { error = "تعذرت الاستعادة: " + (it.message ?: ""); busy = false })
                    }
                }) { Text("استبدال") }
            },
            dismissButton = { TextButton(onClick = { pending = null; p.file.delete() }) { Text("إلغاء") } },
        )
    }
}
