package makhzan.data

import makhzan.core.*

data class Issue(val row: Int, val text: String)
data class NewItemLine(val row: Int, val code: String, val name: String, val unit: String, val units: String)
data class ChangeLine(val row: Int, val code: String, val name: String, val changes: List<String>)

/** ما تعرضه شاشة المعاينة. القوائم مقصوصة لـ LIST_LIMIT، والأعداد كاملة. */
data class ImportSummary(
    val fileName: String, val headerless: Boolean, val ignoredColumns: List<String>,
    val newCount: Int, val updatedCount: Int, val unchangedCount: Int, val errorCount: Int, val warningCount: Int, val missingCount: Int,
    val newItems: List<NewItemLine>, val updates: List<ChangeLine>, val errors: List<Issue>, val warnings: List<Issue>,
    /** يمكن الاعتماد إن كان هناك ما يُضاف أو يُحدَّث. الصفوف ذات الأخطاء تُتخطى وبقية الصفوف تُطبَّق. */
    val canApply: Boolean,
    /** تعطيل الغائبين متاح فقط إن خلت المعاينة من الأخطاء. */
    val canDeactivate: Boolean,
    /** تعطيل أكثر من 10% من الأصناف النشطة يلزمه تأكيد ثانٍ. */
    val deactivationNeedsConfirm: Boolean,
) { companion object { const val LIST_LIMIT = 100 } }

data class ImportResult(val batchId: String, val created: Int, val updated: Int, val deactivated: Int)

/** تدفق الاستيراد لشاشة واحدة: معاينة ثم اعتماد. يحتفظ بآخر معاينة فقط. */
class ImportFlow(private val c: Context, private val service: CatalogImportService = CatalogImportService(c)) {
    private var current: ImportPreview? = null

    fun preview(actor: String, fileName: String, bytes: ByteArray): ImportSummary {
        current = null
        val p = service.preview(actor, fileName, bytes)
        val plan = p.plan
        val active = c.db.query("SELECT count(*) FROM items WHERE is_active=1") { it.l(0) }.single().toInt()
        current = p
        val lim = ImportSummary.LIST_LIMIT
        return ImportSummary(
            fileName, p.headerless, p.ignoredColumns,
            plan.creates.size, plan.updates.size, plan.unchanged, plan.errors.size, plan.warnings.size, plan.missingIds.size,
            plan.creates.take(lim).map { NewItemLine(it.rowNumber, it.item.code, it.item.name, it.item.defaultUnit ?: "—", unitsText(it.item)) },
            plan.updates.take(lim).map { u ->
                ChangeLine(u.rowNumber, u.item.code, u.item.name, u.changes.map { "${Messages.field(it.field)}: ${it.old ?: "—"} ← ${it.new ?: "—"}" })
            },
            plan.errors.take(lim).map { Issue(it.rowNumber, Messages.row(it)) },
            plan.warnings.take(lim).map { Issue(it.rowNumber, Messages.row(it)) },
            canApply = plan.creates.isNotEmpty() || plan.updates.isNotEmpty() || false,
            canDeactivate = plan.errors.isEmpty() && plan.missingIds.isNotEmpty(),
            deactivationNeedsConfirm = plan.missingIds.size * 10 > active,
        )
    }

    fun apply(actor: String, deactivateMissing: Boolean = false, confirmMass: Boolean = false): ImportResult {
        c.authorize(actor, Action.IMPORT_CATALOG)
        val p = current ?: throw RuleViolation("STALE_PREVIEW")
        val batch = service.apply(actor, p, deactivateMissing, confirmMass)
        current = null
        return ImportResult(batch, p.plan.creates.size, p.plan.updates.size, if (deactivateMissing) p.plan.missingIds.size else 0)
    }

    fun discard() { current = null }

    private fun unitsText(i: Item) = i.units.joinToString("، ") { u -> u.name + (u.content?.let { " = ${Qty.format(it.milli)} ${it.unit}" } ?: "") }.ifEmpty { "—" }
}
