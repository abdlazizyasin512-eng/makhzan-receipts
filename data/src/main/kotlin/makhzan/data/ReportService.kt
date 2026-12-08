package makhzan.data

import makhzan.core.*

class ReportService(private val c: Context) {
    fun receipts(actor: String, from: Long, until: Long, supplierId: String? = null): ReceiptsReport = c.db.tx {
        c.authorize(actor, Action.EXPORT_REPORT)
        Reports.receipts(ReceiptRepository(c).between(from, until), from, until, supplierId, items())
    }

    fun shortages(actor: String, reportId: String): List<ShortageRow> = c.db.tx {
        c.authorize(actor, Action.EXPORT_REPORT)
        val report = ShortageRepository(c).get(reportId)
        // المسودة لا تُصدّر حتى لا تُشارك نسخة قابلة للتغيير
        if (report.status != ShortageStatus.SUBMITTED) throw RuleViolation("WRONG_STATUS")
        Reports.shortages(report, items())
    }

    private fun items() = CatalogRepository(c).all().associateBy { it.id }
}
