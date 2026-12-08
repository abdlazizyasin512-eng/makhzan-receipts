package makhzan.data

import makhzan.core.*
import java.security.MessageDigest

enum class Column(val required: Boolean, vararg val headers: String) {
    CODE(true, "رقم الصنف", "رمز الصنف", "كود الصنف"),
    NAME(true, "اسم الصنف"),
    UNIT(false, "الوحدة", "وحدة"),
    FACTOR(false, "المعامل", "معامل الوحدة", "محتوى الوحدة", "عدد الوحدات"),
    CATEGORY(false, "التصنيف", "المجموعة", "القسم"),
    BARCODE(false, "الباركود", "باركود"),
}

class ParsedCatalog(
    val sheet: String, val rows: List<ImportRow>, val cellErrors: List<RowError>, val warnings: List<RowError>,
    val badCodes: Set<String>, val ignoredColumns: List<String>,
    /** true: لم يُعثر على صف عناوين، فاعتُمد الترتيب: الرمز، الاسم، الوحدة، المعامل. */
    val headerless: Boolean,
)

/**
 * صيغتان:
 * 1) بعناوين (رقم الصنف + اسم الصنف إلزاميان، والباقي اختياري).
 * 2) بلا عناوين، وهي صيغة ملف المحل: رمز، اسم، وحدة، معامل. صف لكل وحدة، والصنف يتكرر.
 */
object CatalogSheet {
    private val POSITIONAL = listOf(Column.CODE, Column.NAME, Column.UNIT, Column.FACTOR)

    fun parse(sheets: List<Sheet>): ParsedCatalog {
        for (sheet in sheets) for (header in sheet.rows.take(10)) {
            val map = HashMap<Column, Int>()
            val ignored = mutableListOf<String>()
            for ((index, cell) in header.cells.toSortedMap()) {
                val title = Text.normalizeName(cell.text)
                val column = Column.values().firstOrNull { col -> col.headers.any { Text.normalizeName(it) == title } }
                if (column == null) ignored += cell.text.trim()
                else if (map.put(column, index) != null) throw RuleViolation("DUPLICATE_COLUMN", cell.text)
            }
            if (Column.values().filter { it.required }.all(map::containsKey)) return build(sheet, map, header.number, ignored, false)
        }
        val sheet = sheets.firstOrNull { it.rows.isNotEmpty() } ?: throw RuleViolation("EMPTY_FILE")
        return build(sheet, POSITIONAL.mapIndexed { i, c -> c to i }.toMap(), 0, emptyList(), true)
    }

    private fun build(sheet: Sheet, map: Map<Column, Int>, after: Int, ignored: List<String>, headerless: Boolean): ParsedCatalog {
        val errors = mutableListOf<RowError>(); val warnings = mutableListOf<RowError>()
        val bad = HashSet<String>()
        val rows = sheet.rows.filter { it.number > after }.mapNotNull { r ->
            val mine = map.mapValues { r.cells[it.value] }
            if (mine.values.all { it == null }) return@mapNotNull null
            val code = mine[Column.CODE]?.takeIf { it.error == null }?.text?.let(Text::normalizeCode)?.ifEmpty { null }
            val broken = mine.entries.firstOrNull { it.value?.error != null }
            if (broken != null) {
                errors += RowError(r.number, broken.value!!.error!!.substringBefore(' '), broken.key.headers.first())
                code?.let { bad += it }
                return@mapNotNull null
            }
            fun v(c: Column) = mine[c]?.text
            val unit = v(Column.UNIT)?.trim().orEmpty()
            if (unit.isEmpty() && !v(Column.FACTOR).isNullOrBlank()) warnings += RowError(r.number, "FACTOR_WITHOUT_UNIT")
            ImportRow(r.number, v(Column.CODE), v(Column.NAME), if (unit.isEmpty()) emptyList() else listOf(UnitSpec(unit, v(Column.FACTOR))),
                v(Column.CATEGORY), v(Column.BARCODE))
        }
        // صف تالف يُسقط الصنف كله، حتى لا يُحفظ ناقص الوحدات
        bad.forEach { b -> errors += RowError(rows.firstOrNull { Text.normalizeCode(it.code.orEmpty()) == b }?.rowNumber ?: 0, "ITEM_HAS_BROKEN_ROWS", b) }
        if (headerless) rows.firstOrNull()?.takeIf { r -> r.code.orEmpty().none { it.isDigit() } }
            ?.let { warnings += RowError(it.rowNumber, "FIRST_ROW_LOOKS_LIKE_HEADER", it.code.orEmpty()) }
        return ParsedCatalog(sheet.name, rows.filter { Text.normalizeCode(it.code.orEmpty()) !in bad }, errors, warnings, bad, ignored, headerless)
    }
}

class ImportPreview internal constructor(
    val fileName: String, val sha256: String, val sheet: String, val ignoredColumns: List<String>, val headerless: Boolean,
    val plan: ImportPlan, internal val snapshot: List<Item>,
)

class CatalogImportService(private val c: Context) {
    private val db = c.db
    private val catalog = CatalogRepository(c)

    /** لا يكتب شيئاً. */
    fun preview(actor: String, fileName: String, bytes: ByteArray): ImportPreview {
        val user = c.authorize(actor, Action.IMPORT_CATALOG)
        val parsed = CatalogSheet.parse(XlsxReader.read(bytes))
        val items = db.tx { catalog.all() }
        val plan = CatalogImport.plan(user, items, parsed.rows, c.newId)
        val badIds = items.filter { Text.normalizeCode(it.code) in parsed.badCodes }.map { it.id }.toSet()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return ImportPreview(fileName, sha, parsed.sheet, parsed.ignoredColumns, parsed.headerless, plan.copy(
            errors = (parsed.cellErrors + plan.errors).sortedBy { it.rowNumber },
            warnings = (parsed.warnings + plan.warnings).sortedBy { it.rowNumber },
            missingIds = plan.missingIds - badIds,
        ), items)
    }

    /** ذري: إما يُطبق كله أو لا شيء. */
    fun apply(actor: String, p: ImportPreview, deactivateMissing: Boolean = false, confirmMassDeactivation: Boolean = false): String = db.tx {
        c.authorize(actor, Action.IMPORT_CATALOG)
        val now = catalog.all()
        if (now != p.snapshot) throw RuleViolation("STALE_PREVIEW", "تغيرت البيانات بعد المعاينة")
        val result = CatalogImport.apply(now, p.plan, deactivateMissing, confirmMassDeactivation)
        val deactivated = if (deactivateMissing) result.filter { it.id in p.plan.missingIds } else emptyList()
        val batch = c.newId()
        db.exec("INSERT INTO import_batches VALUES(?,?,?,?,?,?,?,?)", batch, p.fileName, p.sha256, c.clock(), actor,
            p.plan.creates.size, p.plan.updates.size, p.plan.errors.size)
        p.plan.creates.forEach { catalog.insert(it.item); catalog.history(it.item.id, "created", null, it.item.name, actor, batch) }
        p.plan.updates.forEach { u ->
            catalog.update(u.item)
            u.changes.forEach { catalog.history(u.item.id, it.field, it.old, it.new, actor, batch) }
        }
        deactivated.forEach { catalog.update(it); catalog.history(it.id, "active", "true", "false", actor, batch) }
        batch
    }
}
