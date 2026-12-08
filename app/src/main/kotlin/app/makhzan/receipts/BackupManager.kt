package app.makhzan.receipts

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import makhzan.data.BackupFacts
import makhzan.data.SqlDb
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * النسخ الاحتياطي = نسخة كاملة من ملف قاعدة البيانات (فيها كل السندات والأصناف والمستخدمين ورموزهم المشفرة).
 * الحكم على صلاحية النسخة المرشحة في BackupCheck (مختبر)، وهنا فقط جمع الحقائق ونسخ الملفات.
 */
class BackupManager(private val app: MakhzanApp, private val db: SqlDb) {
    private val live: File get() = app.getDatabasePath("makhzan.db")

    private fun checkpoint() { runCatching { db.query("PRAGMA wal_checkpoint(TRUNCATE)") { it.num(0) } } }

    fun suggestedName(): String = "makhzan-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".db"

    /** يُنفَّذ على خيط القاعدة حتى لا تتخلله كتابة. */
    fun export(to: OutputStream) {
        checkpoint()
        live.inputStream().use { it.copyTo(to) }
        mark()
    }

    fun stage(ctx: Context): File {
        val f = File(Files.dir(ctx, "backup"), suggestedName())
        f.outputStream().use { export(it) }
        return f
    }

    fun lastBackupAt(): Long = app.env.prefs.getLong("last_backup", 0L)
    private fun mark() { app.env.prefs.edit().putLong("last_backup", System.currentTimeMillis()).apply() }

    /** يفحص الملف المرشح دون أن يمس القاعدة الحالية. */
    fun inspect(candidate: File, userVersionOfApp: Int): BackupFacts {
        val head = ByteArray(16)
        val read = candidate.inputStream().use { it.read(head) }
        val empty = BackupFacts(head.copyOf(maxOf(read, 0)), "?", 0, emptySet(), 0, 0, 0)
        if (read < 16 || String(head, Charsets.ISO_8859_1) != "SQLite format 3\u0000") return empty
        return try {
            SQLiteDatabase.openDatabase(candidate.path, null, SQLiteDatabase.OPEN_READWRITE).use { d ->
                fun one(sql: String): String = d.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else "" }
                val tables = d.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
                fun count(t: String) = if (t in tables) runCatching { one("SELECT count(*) FROM $t").toLong() }.getOrDefault(0) else 0
                BackupFacts(head, one("PRAGMA integrity_check"), d.version, tables, count("receipts"), count("shortage_reports"), count("items"))
            }
        } catch (e: Exception) { empty }
    }

    /** يحفظ نسخة أمان من الحالية، يغلق القاعدة، يستبدل الملف. بعدها يجب إعادة تشغيل التطبيق فوراً. */
    fun restore(candidate: File) {
        checkpoint()
        val safety = File(app.filesDir, "safety").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        live.copyTo(File(safety, "before-restore-$stamp.db"), overwrite = true)
        safety.listFiles()?.sortedByDescending { it.lastModified() }?.drop(3)?.forEach { it.delete() }
        app.closeDatabase()
        listOf("-wal", "-shm", "-journal").forEach { File(live.path + it).delete() }
        val tmp = File(live.parentFile, "restore.tmp")
        candidate.copyTo(tmp, overwrite = true)
        if (!tmp.renameTo(live)) { live.delete(); check(tmp.renameTo(live)) { "تعذر استبدال ملف البيانات" } }
    }

    fun restartApp(ctx: Context) {
        val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(i)
        Runtime.getRuntime().exit(0)
    }
}
