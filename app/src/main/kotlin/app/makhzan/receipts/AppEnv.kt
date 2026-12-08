package app.makhzan.receipts

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import makhzan.core.DeviceCode
import makhzan.data.AuthService
import makhzan.data.CatalogRepository
import makhzan.data.ReceiptRepository
import makhzan.data.ReportService
import makhzan.data.ShortageRepository
import makhzan.data.SupplierRepository
import makhzan.data.ImportFlow
import makhzan.data.SqlDb
import makhzan.data.UserRepository
import java.util.concurrent.Executors
import makhzan.data.Context as DataContext

/** كل الخدمات في مكان واحد. عمليات القاعدة تمر عبر خيط واحد حتى لا تتزاحم ولا تُجمّد الواجهة. */
class AppEnv(val app: Context, db: SqlDb) {
    val io: CoroutineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    val deviceCode: String = app.getSharedPreferences("makhzan", Context.MODE_PRIVATE).let { p ->
        p.getString("device", null) ?: DeviceCode.generate().also { p.edit().putString("device", it).apply() }
    }

    val ctx = DataContext(db, deviceCode)
    val users = UserRepository(ctx)
    val auth = AuthService(ctx, users)
    val importFlow = ImportFlow(ctx)
    val catalog = CatalogRepository(ctx)
    val suppliers = SupplierRepository(ctx)
    val receipts = ReceiptRepository(ctx)
    val shortages = ShortageRepository(ctx)
    val reports = ReportService(ctx)
    val db: SqlDb = db
    val prefs = app.getSharedPreferences("makhzan", Context.MODE_PRIVATE)
}

/** ينفذ العملية على خيط القاعدة ويعيد نتيجتها أو خطأها، ليعرضه الاستدعاء بالعربية. */
suspend fun <T> AppEnv.attempt(block: () -> T): Result<T> = withContext(io) { runCatching(block) }
