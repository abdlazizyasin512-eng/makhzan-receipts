package makhzan.core

import java.time.ZoneId

/**
 * نموذج مستند التقرير كبيانات صرفة (قابل للاختبار). مُحرّك الرسم في تطبيق أندرويد يرسمه فقط:
 * RTL، ترويسة، جداول بترقيم صفحات. لا منطق محاسبي هنا سوى التذييلات لكل وحدة على حدة.
 */
enum class Tint { NONE, TEMP, ZERO, VOIDED }

data class TableRow(val cells: List<String>, val tint: Tint = Tint.NONE)

sealed interface Block {
    data class Heading(val text: String, val level: Int = 1) : Block
    data class Para(val text: String, val emphasis: Boolean = false) : Block
    data class Table(val headers: List<String>, val weights: List<Float>, val rows: List<TableRow>) : Block
}

data class PdfDoc(val title: String, val meta: List<String>, val blocks: List<Block>, val fileStem: String)

object ReportDocs {
    private fun unitsLine(rows: List<ReceiptRow>): String {
        val f = Footer.of(rows.filter { it.measure != null }.map { it.itemId to it.measure!! })
        return "عدد الأسطر: ${rows.size}  ·  عدد الأصناف: ${f.items}" + if (f.perUnit.isNotEmpty()) "  ·  الإجمالي لكل وحدة: ${f.unitsText()}" else ""
    }

    private fun dayName(d: java.time.LocalDate) = "%04d/%02d/%02d".format(d.year, d.monthValue, d.dayOfMonth)

    /** تقرير الوارد: مورد ثم فاتورة، كل سطر كما سُجل. */
    fun receipts(
        report: ReceiptsReport, fromDay: java.time.LocalDate, toDay: java.time.LocalDate, supplierLabel: String,
        zone: ZoneId, generatedAt: Long,
    ): PdfDoc {
        val blocks = mutableListOf<Block>()
        val headers = listOf("م", "التاريخ", "رقم السند", "رقم الصنف", "الصنف", "الوحدة", "الكمية", "المحتوى", "الإجمالي", "ملاحظات")
        val weights = listOf(0.5f, 1.1f, 1.2f, 1.3f, 3.0f, 0.9f, 0.9f, 1.3f, 1.3f, 2.2f)
        if (report.sections.isEmpty()) blocks += Block.Para("لا توجد سندات معتمدة في هذه الفترة.", true)
        report.sections.forEach { sec ->
            blocks += Block.Heading("المورد: ${sec.supplierName}   ·   " + (sec.invoiceNo?.let { "رقم الفاتورة: $it" } ?: "بدون رقم فاتورة"), 2)
            blocks += Block.Table(headers, weights, sec.rows.map { r ->
                val name = r.itemName + if (r.flags.isNotEmpty()) "\n(" + r.flags.joinToString("، ") + ")" else ""
                val temp = r.flags.any { it.startsWith("صنف مؤقت") }
                TableRow(listOf(r.seq.toString(), Dates.format(r.occurredAt, zone), r.receiptNumber, r.itemCode, name, r.unit, r.quantity, r.content, r.total, r.note.ifEmpty { "—" }),
                    if (temp) Tint.TEMP else Tint.NONE)
            })
            blocks += Block.Para(unitsLine(sec.rows))
        }
        val all = report.sections.flatMap { it.rows }
        if (report.sections.size > 1) {
            blocks += Block.Heading("الإجمالي العام (كل وحدة على حدة)", 2)
            blocks += Block.Para(unitsLine(all), true)
        }
        if (report.voidedNumbers.isNotEmpty()) blocks += Block.Para("سندات ملغاة في هذه الفترة (لا تدخل في التقرير): " + report.voidedNumbers.joinToString("، "))
        return PdfDoc(
            "تقرير الوارد",
            listOf("الفترة: ${dayName(fromDay)} إلى ${dayName(toDay)}", "المورد: $supplierLabel", "تاريخ الإصدار: ${Dates.format(generatedAt, zone)}"),
            blocks, "receipts-${dayName(fromDay).replace('/', '-')}_${dayName(toDay).replace('/', '-')}",
        )
    }

    /** تقرير نواقص ومتبقي واحد (معتمد). الصفر يُميَّز «نفاد المخزون». */
    fun shortages(report: ShortageReport, rows: List<ShortageRow>, zone: ZoneId, generatedAt: Long): PdfDoc {
        val zero = report.lines.map { l -> l.remaining.isNotEmpty() && l.remaining.all { it.qtyMilli == 0L } }
        val table = Block.Table(
            listOf("م", "رقم الصنف", "الصنف", "المتبقي", "الإجمالي", "ملاحظات"), listOf(0.5f, 1.4f, 3.2f, 2.8f, 1.4f, 2.4f),
            rows.mapIndexed { i, r ->
                val z = zero[i]
                val name = r.itemName + if (r.flags.isNotEmpty()) "\n(" + r.flags.joinToString("، ") + ")" else ""
                val note = listOfNotNull("نفاد المخزون".takeIf { z }, r.note.ifEmpty { null }).joinToString(" — ").ifEmpty { "—" }
                TableRow(listOf(r.seq.toString(), r.itemCode, name, r.remaining, r.remainingTotal, note),
                    if (z) Tint.ZERO else if (r.flags.isNotEmpty()) Tint.TEMP else Tint.NONE)
            },
        )
        val zeros = zero.count { it }
        return PdfDoc(
            "تقرير النواقص والمتبقي",
            listOf("رقم التقرير: ${report.number}", "التاريخ: ${Dates.format(report.createdAt, zone)}", "المورد: ${report.supplierName ?: "غير محدد"}",
                "الحالة: " + if (report.status == ShortageStatus.SUBMITTED) "معتمد" else "مسودة"),
            listOf(table, Block.Para("عدد الأصناف: ${rows.size}" + if (zeros > 0) "  ·  نافد: $zeros" else "", true)),
            "shortages-${report.number}",
        )
    }
}
