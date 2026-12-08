package app.makhzan.receipts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import makhzan.core.HomeId
import makhzan.core.Session

private sealed interface Screen {
    data object Loading : Screen
    data object Setup : Screen
    data object Login : Screen
    data class Home(val session: Session) : Screen
    data class Sub(val session: Session, val id: HomeId) : Screen
}

/** كل الشاشات مبنية. HomeModel يخفي ما لا تسمح به الصلاحية. */
private val BUILT = HomeId.values().toSet()

/** تذكير هادئ للمدير فقط بالنسخ الاحتياطي. */
private fun backupHint(env: AppEnv, session: Session): String? {
    if (!session.can(makhzan.core.Action.MANAGE_BACKUP)) return null
    val last = env.prefs.getLong("last_backup", 0L)
    if (last == 0L) return "لم تُؤخذ نسخة احتياطية بعد. افتح «النسخ الاحتياطي»."
    val days = (System.currentTimeMillis() - last) / 86_400_000L
    return if (days >= 7) "آخر نسخة احتياطية قبل $days يوماً." else null
}

@Composable
fun AppRoot(env: AppEnv, version: String) {
    var screen by remember { mutableStateOf<Screen>(Screen.Loading) }
    LaunchedEffect(Unit) {
        screen = if (env.attempt { env.auth.needsSetup() }.getOrDefault(false)) Screen.Setup else Screen.Login
    }
    val s = screen
    if (s is Screen.Sub) BackHandler { screen = Screen.Home(s.session) }
    Column(Modifier.fillMaxSize()) {
        when (s) {
            Screen.Loading -> {}
            Screen.Setup -> SetupScreen(env) { screen = Screen.Home(it) }
            Screen.Login -> LoginScreen(env) { screen = Screen.Home(it) }
            is Screen.Home -> HomeScreen(s.session, version, BUILT, backupHint(env, s.session), { screen = Screen.Sub(s.session, it) }) { screen = Screen.Login }
            is Screen.Sub -> {
                val back = { screen = Screen.Home(s.session) }
                when (s.id) {
                    HomeId.RECEIPT -> ReceiptScreen(env, s.session, back, back)
                    HomeId.SHORTAGES -> ShortageScreen(env, s.session, back, back)
                    HomeId.SUPPLIERS -> SuppliersScreen(env, s.session, back, back)
                    HomeId.ITEMS -> ImportScreen(env, s.session, back)
                    HomeId.USERS -> UsersScreen(env, s.session, back)
                    HomeId.RECEIPT_REPORTS -> ReportsScreen(env, s.session, back, back)
                    HomeId.ARCHIVE -> ArchiveScreen(env, s.session, back, back)
                    HomeId.BACKUP -> BackupScreen(env, s.session, back, back)
                    HomeId.SETTINGS -> SettingsScreen(env, s.session, back, back)
                    HomeId.SEARCH -> SearchScreen(env, s.session, back, back)
                }
            }
        }
    }
}
