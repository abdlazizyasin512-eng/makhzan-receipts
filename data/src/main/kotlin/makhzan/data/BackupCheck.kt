package makhzan.data

/** حقائق عن ملف نسخة احتياطية مرشّحة، يجمعها تطبيق أندرويد ثم يحكم عليها هذا المنطق القابل للاختبار. */
data class BackupFacts(
    val header: ByteArray, val integrity: String, val userVersion: Int, val tables: Set<String>,
    val receipts: Long, val shortageReports: Long, val items: Long,
)

sealed interface BackupVerdict {
    data class Ok(val receipts: Long, val shortageReports: Long, val items: Long, val olderSchema: Boolean) : BackupVerdict
    data class Rejected(val reason: String) : BackupVerdict
}

object BackupCheck {
    val REQUIRED_TABLES = setOf("users", "suppliers", "items", "receipts", "receipt_lines", "shortage_reports", "shortage_lines", "app_meta")
    private val MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)

    /** appUserVersion: إصدار مخطط التطبيق الحالي. النسخة الأحدث منه تُرفض لأن التطبيق لا يفهمها. */
    fun judge(f: BackupFacts, appUserVersion: Int): BackupVerdict {
        if (f.header.size < MAGIC.size || !f.header.copyOf(MAGIC.size).contentEquals(MAGIC)) return BackupVerdict.Rejected("الملف ليس نسخة احتياطية صالحة")
        if (f.integrity.lowercase() != "ok") return BackupVerdict.Rejected("الملف تالف (فشل فحص السلامة)")
        val missing = REQUIRED_TABLES - f.tables
        if (missing.isNotEmpty()) return BackupVerdict.Rejected("الملف لا يخص هذا التطبيق")
        if (f.userVersion > appUserVersion) return BackupVerdict.Rejected("النسخة أحدث من هذا التطبيق. حدّث التطبيق أولاً")
        return BackupVerdict.Ok(f.receipts, f.shortageReports, f.items, olderSchema = f.userVersion < appUserVersion)
    }
}
