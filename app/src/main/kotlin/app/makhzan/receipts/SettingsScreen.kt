package app.makhzan.receipts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import makhzan.core.Palette
import makhzan.core.Session
import makhzan.core.UpdateResult
import makhzan.core.Updates
import java.net.HttpURLConnection
import java.net.URL

private sealed interface Check {
    data object Idle : Check
    data object Running : Check
    data object NotConfigured : Check
    data class Done(val r: UpdateResult) : Check
    data class Failed(val why: String) : Check
}

private const val QUIET_HOURS = 12L

/** الشبكة هنا اختيارية تماماً: مهلة قصيرة، وأي فشل يُعرض بهدوء ولا يمنع أي عمل آخر. */
private suspend fun fetchLatest(repo: String): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val c = URL(Updates.apiUrl(repo)).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 6000; c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/vnd.github+json"); c.setRequestProperty("User-Agent", "makhzan-app")
            when (val code = c.responseCode) {
                200 -> c.inputStream.bufferedReader().use { it.readText().take(300_000) }
                404 -> error("لا يوجد إصدار منشور بعد، أو أن المستودع خاص.")
                else -> error("رد غير متوقع ($code)")
            }
        } finally { c.disconnect() }
    }
}

@Composable
fun SettingsScreen(env: AppEnv, session: Session, onBack: () -> Unit, onHome: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val info = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }
    val code = remember { PackageInfoCompat.getLongVersionCode(info) }
    val repo = BuildConfig.UPDATE_REPO
    var check by remember { mutableStateOf<Check>(if (Updates.validRepo(repo)) Check.Idle else Check.NotConfigured) }

    fun doCheck(quiet: Boolean) {
        if (check is Check.NotConfigured || check is Check.Running) return
        check = Check.Running
        scope.launch {
            fetchLatest(repo).fold(
                { json ->
                    env.prefs.edit().putLong("last_update_check", System.currentTimeMillis()).apply()
                    val r = Updates.evaluate(json, code, repo)
                    check = if (quiet && r !is UpdateResult.Available) Check.Idle else Check.Done(r)
                },
                { check = if (quiet) Check.Idle else Check.Failed("تعذّر الفحص الآن (قد لا يتوفر إنترنت). يعمل التطبيق كالمعتاد ويمكنك المحاولة لاحقاً.") },
            )
        }
    }
    // فحص هادئ مرة كل 12 ساعة عند فتح الإعدادات؛ لا يُظهر شيئاً إلا إن وُجد تحديث
    LaunchedEffect(Unit) {
        val since = System.currentTimeMillis() - env.prefs.getLong("last_update_check", 0L)
        if (since > QUIET_HOURS * 3600_000L) doCheck(quiet = true)
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("الإعدادات وحول التطبيق", onBack, onHome)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card2 {
                Text(stringResource(R.string.app_name), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("الإصدار: ${info.versionName}  (رقم $code)", fontSize = 15.sp)
                Text("رمز هذا الجهاز: ${env.deviceCode}", fontSize = 15.sp)
                Text("المستخدم: ${session.name}  ·  ${session.roleLabel}", fontSize = 15.sp)
                Text("يعمل التطبيق بالكامل دون إنترنت، وبياناته على هذا الهاتف. هو أداة توثيق ومطابقة فواتير وليس نظام مخزون.", fontSize = 13.sp)
            }
            Card2 {
                Text("التحديث", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                when (val c = check) {
                    Check.NotConfigured -> Text("فحص التحديث غير مُعدّ في هذه النسخة.", fontSize = 14.sp)
                    Check.Running -> Text("جارٍ الفحص…", fontSize = 14.sp)
                    Check.Idle -> Text("يفحص التطبيق بهدوء عند فتح هذه الصفحة، ويمكنك الفحص يدوياً.", fontSize = 14.sp)
                    is Check.Failed -> Text(c.why, fontSize = 14.sp)
                    is Check.Done -> when (val r = c.r) {
                        UpdateResult.UpToDate -> Text("أنت على آخر إصدار.", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = col(Palette.GREEN))
                        is UpdateResult.Unreadable -> Text("تعذرت قراءة معلومات الإصدار (${r.reason}).", fontSize = 14.sp)
                        is UpdateResult.Available -> {
                            Text("يتوفر إصدار أحدث: ${r.tag}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = col(Palette.ORANGE))
                            Text("بياناتك محفوظة عند التحديث. بعد التنزيل افتح الملف ووافق على التثبيت.", fontSize = 13.sp)
                            BigButton(if (r.apkUrl != null) "تنزيل التحديث" else "فتح صفحة الإصدار", Palette.GREEN) { Files.openUrl(ctx, r.apkUrl ?: r.pageUrl) }
                        }
                    }
                }
                SoftButton("فحص التحديث الآن", enabled = check !is Check.NotConfigured && check !is Check.Running) { doCheck(quiet = false) }
            }
            Text(stringResource(R.string.credit), fontSize = 13.sp, color = col(Palette.GRAY), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}
