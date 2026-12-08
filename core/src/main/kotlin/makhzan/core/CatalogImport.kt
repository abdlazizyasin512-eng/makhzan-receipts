package makhzan.core

/** وحدة كما كُتبت في الملف. factor = كم وحدة صغرى (معامل 1) تحوي هذه الوحدة. */
data class UnitSpec(val name: String, val factor: String? = null)

/** صف من ملف الأصناف. الصنف قد يتكرر في عدة صفوف، صف لكل وحدة. */
data class ImportRow(
    val rowNumber: Int, val code: String?, val name: String?, val units: List<UnitSpec> = emptyList(),
    val category: String? = null, val barcode: String? = null,
)

data class FieldChange(val field: String, val old: String?, val new: String?)
data class RowError(val rowNumber: Int, val code: String, val detail: String = "")
data class Planned(val rowNumber: Int, val item: Item, val changes: List<FieldChange>)

data class ImportPlan(
    val creates: List<Planned>, val updates: List<Planned>, val unchanged: Int,
    val errors: List<RowError>, val warnings: List<RowError>,
    /** أصناف نشطة غير موجودة في الملف. لا يحدث لها شيء تلقائياً. */
    val missingIds: List<String>,
)

object CatalogImport {
    private val EXCEL_DAMAGED = Regex("""\d(\.\d+)?E\+\d+""")

    /** يبني خطة للمعاينة دون تعديل شيء. */
    fun plan(user: User, existing: List<Item>, rows: List<ImportRow>, newId: () -> String): ImportPlan {
        Permissions.require(user, Action.IMPORT_CATALOG)
        val byCode = existing.associateBy { Text.normalizeCode(it.code) }
        val barcodeOwner = HashMap<String, String>()
        existing.forEach { i -> i.barcodes.forEach { barcodeOwner[it] = i.id } }

        val errors = mutableListOf<RowError>(); val warnings = mutableListOf<RowError>()
        val groups = LinkedHashMap<String, MutableList<ImportRow>>()
        for (r in rows) {
            val code = Text.normalizeCode(r.code.orEmpty())
            if (code.isEmpty()) errors += RowError(r.rowNumber, "MISSING_CODE") else groups.getOrPut(code) { mutableListOf() } += r
        }
        fun barcodesOf(g: List<ImportRow>) = g.mapNotNull { Text.normalizeCode(it.barcode.orEmpty()).ifEmpty { null } }.toSet()
        val barcodeCodes = HashMap<String, MutableSet<String>>()
        groups.forEach { (code, g) -> barcodesOf(g).forEach { barcodeCodes.getOrPut(it) { mutableSetOf() } += code } }

        val creates = mutableListOf<Planned>(); val updates = mutableListOf<Planned>()
        var unchanged = 0
        val seen = HashSet<String>()

        for ((code, g) in groups) {
            val at = g.first().rowNumber
            fun fail(c: String, d: String = "") { errors += RowError(at, c, d) }
            fun warn(c: String, d: String = "") { warnings += RowError(at, c, d) }
            val old = byCode[code]
            if (old != null) seen += old.id
            if (code.startsWith("TMP-")) { fail("RESERVED_CODE", code); continue }
            if (EXCEL_DAMAGED.matches(code)) { fail("CODE_DAMAGED_BY_EXCEL", code); continue }

            val bars = barcodesOf(g)
            val dupBarcode = bars.firstOrNull { (barcodeCodes[it]?.size ?: 0) > 1 }
            if (dupBarcode != null) { fail("DUPLICATE_BARCODE_IN_FILE", dupBarcode); continue }
            var tempMatch: String? = null
            var conflict = false
            for (b in bars) {
                val owner = barcodeOwner[b]?.takeIf { it != old?.id } ?: continue
                val o = existing.first { it.id == owner }
                // باركود يملكه صنف مؤقت: ننبه المدير ليقرر الدمج، ولا ننقله تلقائياً
                if (o.isTemporary) tempMatch = owner else { fail("BARCODE_BELONGS_TO_OTHER_ITEM", o.code); conflict = true }
            }
            if (conflict) continue

            try {
                val names = g.mapNotNull { it.name?.trim()?.ifEmpty { null } }
                if (names.map(Text::normalizeName).toSet().size > 1) throw RuleViolation("CONFLICTING_NAMES", names.distinct().joinToString(" | "))
                val name = names.firstOrNull().orEmpty()
                val category = g.firstNotNullOfOrNull { it.category?.trim()?.ifEmpty { null } }
                if (old != null && !old.isActive) warn("ITEM_IS_INACTIVE", old.code)
                if (old == null && name.isEmpty()) throw RuleViolation("MISSING_NAME")

                val base = old ?: Item(newId(), code, name)
                // إملاء الوحدة المحفوظ هو المعتمد (حبه = حبة)، حتى لا يظهر تغيير وهمي
                fun canon(n: String) = (base.units.map { it.name } + listOfNotNull(base.defaultUnit))
                    .firstOrNull { Text.normalizeName(it) == Text.normalizeName(n) } ?: n

                // الوحدات: معاملها نسبة إلى الوحدة الصغرى (معامل 1)
                val specs = g.flatMap { it.units }.filter { it.name.isNotBlank() }.map { s ->
                    val f = s.factor?.trim()?.ifEmpty { null }?.let(Qty::parse)
                    if (f != null && f !in 1_000..Qty.MAX) throw RuleViolation("CONTENT_OUT_OF_RANGE", "${s.name}: ${s.factor}")
                    canon(s.name.trim()) to f
                }
                if (specs.map { Text.normalizeName(it.first) }.let { it.toSet().size != it.size }) throw RuleViolation("DUPLICATE_UNIT")
                val smallest = specs.firstOrNull { it.second == Qty.SCALE }?.first
                val defaultUnit = smallest ?: specs.singleOrNull()?.first
                val incoming = specs.map { (n, f) ->
                    when {
                        f == null || n == smallest -> ItemUnit(n)
                        smallest == null -> { warn("CONTENT_NEEDS_SMALLEST_UNIT", n); ItemUnit(n) }
                        else -> ItemUnit(n, Content(f, smallest))
                    }
                }

                var units = base.units
                for (inc in incoming) {
                    val i = units.indexOfFirst { Text.normalizeName(it.name) == Text.normalizeName(inc.name) }
                    if (i < 0) { units = units + inc; continue }
                    val prev = units[i]
                    if (prev.content != null && inc.content != null && prev.content != inc.content) warn("CONTENT_CHANGED", prev.name)
                    // الاسم القديم يبقى، والمحتوى الفارغ لا يمسح قيمة
                    units = units.toMutableList().also { it[i] = prev.copy(content = inc.content ?: prev.content) }
                }
                if (tempMatch != null) warn("MATCHES_TEMP_ITEM", tempMatch)
                val next = base.copy(
                    name = name.ifEmpty { base.name },
                    defaultUnit = defaultUnit ?: base.defaultUnit,
                    category = category ?: base.category,
                    units = units,
                    barcodes = if (tempMatch == null) base.barcodes + bars else base.barcodes,
                )
                if (old == null) creates += Planned(at, next, emptyList())
                else diff(old, next).let { if (it.isEmpty()) unchanged++ else updates += Planned(at, next, it) }
            } catch (e: RuleViolation) { fail(e.code, e.message.orEmpty()) }
        }
        val missing = existing.filter { it.isActive && !it.isTemporary && it.id !in seen }.map { it.id }
        return ImportPlan(creates, updates, unchanged, errors, warnings, missing)
    }

    /** لا حذف أبداً. التعطيل اختياري وبتأكيد إضافي إذا تجاوز 10%. */
    fun apply(
        existing: List<Item>, plan: ImportPlan,
        deactivateMissing: Boolean = false, confirmMassDeactivation: Boolean = false,
    ): List<Item> {
        val missing = if (deactivateMissing) plan.missingIds.toSet() else emptySet()
        if (deactivateMissing) {
            if (plan.errors.isNotEmpty()) throw RuleViolation("FIX_ERRORS_BEFORE_DEACTIVATING")
            if (missing.size * 10 > existing.count { it.isActive } && !confirmMassDeactivation) throw RuleViolation("MASS_DEACTIVATION")
        }
        val changed = plan.updates.associate { it.item.id to it.item }
        return existing.map { i ->
            val n = changed[i.id] ?: i
            if (i.id in missing) n.copy(isActive = false) else n
        } + plan.creates.map { it.item }
    }

    private fun diff(a: Item, b: Item) = listOf(
        Triple("name", a.name, b.name),
        Triple("unit", a.defaultUnit, b.defaultUnit),
        Triple("category", a.category, b.category),
        Triple("units", describe(a.units), describe(b.units)),
        Triple("barcodes", a.barcodes.sorted().joinToString(), b.barcodes.sorted().joinToString()),
    ).filter { it.second != it.third }.map { FieldChange(it.first, it.second, it.third) }

    private fun describe(u: List<ItemUnit>) = u.joinToString { i ->
        i.name + (i.content?.let { "=${Qty.format(it.milli)} ${it.unit}" } ?: "")
    }
}
