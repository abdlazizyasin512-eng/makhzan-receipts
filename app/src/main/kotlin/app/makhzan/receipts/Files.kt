package app.makhzan.receipts

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** مشاركة الملفات عبر قائمة المشاركة أو فتحها للمعاينة. الملفات مؤقتة في الذاكرة المؤقتة للتطبيق. */
object Files {
    fun dir(ctx: Context, name: String): File = File(ctx.cacheDir, name).apply {
        mkdirs()
        // لا نُبقي ملفات قديمة: التقرير يُعاد توليده عند الحاجة
        listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
    }

    fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)

    fun share(ctx: Context, f: File, mime: String, title: String) {
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri(ctx, f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, title))
    }

    /** false إن لم يوجد تطبيق يعرض الملف. */
    fun view(ctx: Context, f: File, mime: String): Boolean = try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(ctx, f), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    } catch (e: ActivityNotFoundException) { false }

    fun openUrl(ctx: Context, url: String): Boolean = try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))); true
    } catch (e: ActivityNotFoundException) { false }
}
