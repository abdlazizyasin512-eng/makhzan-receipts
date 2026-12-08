package app.makhzan.receipts

import android.content.Context
import kotlinx.coroutines.withContext
import makhzan.core.PdfDoc
import java.io.File

const val SHOP_TITLE = "الجبيري — إدارة المخازن"

/** يولّد ملف PDF مؤقتاً من نموذج المستند (على خيط العمل حتى لا تتجمد الواجهة). */
suspend fun buildPdf(env: AppEnv, ctx: Context, doc: PdfDoc): File = withContext(env.io) {
    val f = File(Files.dir(ctx, "reports"), doc.fileStem.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".pdf")
    PdfWriter.write(ctx, doc, SHOP_TITLE, f)
    f
}
