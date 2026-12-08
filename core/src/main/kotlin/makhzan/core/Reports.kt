package makhzan.core

/** محتوى التقارير كبيانات، ليرسمها PDF لاحقاً. */
data class ReceiptRow(
    val seq: Int, val occurredAt: Long, val receiptNumber: String, val itemCode: String, val itemName: String,
    val unit: String, val quantity: String, val content: String, val total: String, val note: String,
    val flags: List<String>,
    /** للتذييل فقط: الصنف وما كُتب. */
    val itemId: String = "", val measure: Measure? = null,
)

data class ReceiptSection(val supplierName: String, val invoiceNo: String?, val rows: List<ReceiptRow>)
data class ReceiptsReport(val sections: List<ReceiptSection>, val voidedNumbers: List<String>)

data class ShortageRow(
    val seq: Int, val itemCode: String, val itemName: String, val remaining: String, val remainingTotal: String,
    val requested: String, val note: String, val flags: List<String>,
)

object Reports {
    const val NOT_STATED = "—"

    /**
     * مقسم حسب المورد ثم رقم الفاتورة. كل سطر مستلم يظهر كما سُجل:
     * لا دمج ولا جمع للكميات، حتى تُطابق الفاتورة سطراً بسطر.
     * المسودات لا تظهر، والملغاة تُذكر أرقامها فقط.
     */
    fun receipts(
        receipts: List<Receipt>, from: Long, until: Long, supplierId: String? = null,
        items: Map<String, Item> = emptyMap(),
    ): ReceiptsReport {
        val inRange = receipts.filter { it.occurredAt >= from && it.occurredAt < until }
            .filter { r -> supplierId == null || r.lines.any { it.supplierId == supplierId } }
            .sortedWith(compareBy({ it.occurredAt }, { it.number }))
        val lines = inRange.filter { it.status == ReceiptStatus.POSTED }
            .flatMap { r -> r.lines.filter { supplierId == null || it.supplierId == supplierId }.map { r to it } }
        val sections = lines.groupBy { it.second.supplierId to it.second.invoiceNo }.values
            .map { group ->
                val repeated = group.groupingBy { it.second.itemId to it.second.measure.unit }.eachCount()
                ReceiptSection(group.first().second.supplierName, group.first().second.invoiceNo,
                    group.mapIndexed { i, (r, l) ->
                        val m = l.measure
                        ReceiptRow(
                            i + 1, r.occurredAt, r.number, l.itemCode, l.itemName, m.unit, Qty.format(m.qtyMilli),
                            m.content?.let { "${Qty.format(it.milli)} ${it.unit}" } ?: NOT_STATED,
                            m.totalMilli?.let { "${Qty.format(it)} ${m.content!!.unit}" } ?: NOT_STATED,
                            l.note.orEmpty(),
                            flags(l.itemId, l.temporary, items) +
                                listOfNotNull("مكرر في الفاتورة".takeIf { repeated.getValue(l.itemId to m.unit) > 1 }),
                            l.itemId, m,
                        )
                    })
            }
            .sortedWith(compareBy({ Text.normalizeName(it.supplierName) }, { it.invoiceNo == null }, { it.invoiceNo }))
        return ReceiptsReport(sections, inRange.filter { it.status == ReceiptStatus.VOIDED }.map { it.number })
    }

    fun shortages(report: ShortageReport, items: Map<String, Item> = emptyMap()): List<ShortageRow> =
        report.lines.mapIndexed { i, l ->
            ShortageRow(
                i + 1, l.itemCode, l.itemName,
                if (l.remaining.isEmpty()) NOT_STATED else l.remaining.joinToString(" + ") { it.describe() },
                Shortages.displayTotal(l.remaining)?.let { "${Qty.format(it.milli)} ${it.unit}" } ?: NOT_STATED,
                l.requested?.describe() ?: NOT_STATED, l.note.orEmpty(), flags(l.itemId, l.temporary, items),
            )
        }

    private fun flags(itemId: String, temporary: Boolean, items: Map<String, Item>): List<String> {
        if (!temporary) return emptyList()
        val target = items[itemId]?.mergedIntoId?.let { items[it] }
        return listOf(if (target == null) "صنف مؤقت" else "صنف مؤقت، دُمج في ${target.code}")
    }
}
