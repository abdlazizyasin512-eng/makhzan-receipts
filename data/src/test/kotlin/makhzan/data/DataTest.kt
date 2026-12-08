package makhzan.data

import makhzan.core.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

fun rejects(code: String, block: () -> Unit) {
    try { block() } catch (e: RuleViolation) { assertEquals(code, e.code); return }
    fail("كان يجب رفض العملية: $code")
}

fun failsInDb(sql: String? = null, block: () -> Unit) {
    try { block() } catch (e: RuntimeException) { if (e is RuleViolation) throw e; return }
    fail("كان يجب أن ترفض القاعدة العملية ${sql.orEmpty()}")
}

/** يبني ملف XLSX صغيراً: خلايا نصية مضمنة، أو XML صفوف خام. */
fun xlsxRaw(sheetData: String, extra: Map<String, String> = emptyMap()): ByteArray {
    val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    val files = mapOf(
        "xl/workbook.xml" to """<workbook xmlns="$ns" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="S" sheetId="1" r:id="r1"/></sheets></workbook>""",
        "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="r1" Target="worksheets/sheet1.xml"/></Relationships>""",
        "xl/worksheets/sheet1.xml" to """<worksheet xmlns="$ns"><sheetData>$sheetData</sheetData></worksheet>""",
    ) + extra
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { z -> files.forEach { (n, s) -> z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray()) } }
    return out.toByteArray()
}

fun xlsx(vararg rows: List<String?>): ByteArray = xlsxRaw(rows.joinToString("") { r ->
    "<row>" + r.joinToString("") { v ->
        if (v == null) "<c/>" else "<c t=\"inlineStr\"><is><t>${v.replace("&", "&amp;").replace("<", "&lt;")}</t></is></c>"
    } + "</row>"
})

private val HEAD = listOf("رقم الصنف", "اسم الصنف", "الوحدة", "المعامل")

class Fixture(path: String = ":memory:") : AutoCloseable {
    var now = 1_000L
    private var ids = 0
    val db: ScriptDb = openDb(path).also { Migrator.migrate(it) }
    val c = Context(db, "D1", { ++now }, { "id${++ids}" })
    val users = UserRepository(c); val suppliers = SupplierRepository(c); val catalog = CatalogRepository(c)
    val receipts = ReceiptRepository(c); val shortages = ShortageRepository(c); val imports = CatalogImportService(c)
    val reports = ReportService(c)
    val manager by lazy { users.bootstrapManager("المدير", "1234") }
    val keeper by lazy { users.create(manager, "المخزن", Role.STOREKEEPER, "5678") }
    val s1 by lazy { suppliers.create(manager, "مورد الماء") }
    val s2 by lazy { suppliers.create(manager, "مورد آخر") }
    fun load(vararg rows: List<String?>) = imports.apply(manager, imports.preview(manager, "f.xlsx", xlsx(*rows)))
    /** ماء: حبة، وكرتون = 24 حبة */
    fun water(): Item {
        load(HEAD, listOf("1001", "ماء", "حبة", "1"), listOf("1001", "ماء", "كرتون", "24"))
        return catalog.search("1001").single()
    }
    fun receive(item: String, supplier: String, unit: String, q: Long, invoice: String? = null): String {
        val r = receipts.createDraft(keeper); receipts.addLine(keeper, r, item, supplier, unit, q, invoiceNo = invoice); receipts.post(keeper, r); return r
    }
    fun count(sql: String) = db.query("SELECT count(*) FROM $sql") { it.num(0)!! }.single()
    override fun close() = db.close()
}

abstract class Base { val f = Fixture(); @After fun done() = f.close() }

class MigrationTest {
    private val all = Migrator.bundled()
    private val extra = Migration(2, "ALTER TABLE suppliers ADD COLUMN phone TEXT;")
    private fun one(db: SqlDb, sql: String) = db.query(sql) { it.str(0) }.single()
    private fun seeded() = openDb(":memory:").also {
        Migrator.migrate(it, all)
        it.script("INSERT INTO suppliers(id,name,name_norm) VALUES('s','أ','ا')")
    }

    @Test fun freshDatabase() = openDb(":memory:").use { Migrator.migrate(it); Migrator.migrate(it); assertEquals(2, Migrator.version(it)) }

    @Test fun upgradeKeepsData() = seeded().use { db ->
        var backedUp = 0
        Migrator.migrate(db, all + extra) { backedUp = it }
        assertEquals(2, backedUp); assertEquals(3, Migrator.version(db))
        assertEquals("أ", one(db, "SELECT name FROM suppliers")); assertNull(db.query("SELECT phone FROM suppliers") { it.str(0) }.single())
    }
    @Test fun freshDatabaseNeedsNoBackup() = openDb(":memory:").use { Migrator.migrate(it, all + extra) { error("لا نسخة لقاعدة فارغة") } }
    @Test fun failedBackupStopsUpgrade() = seeded().use { db ->
        try { Migrator.migrate(db, all + extra) { error("القرص ممتلئ") }; fail() } catch (_: IllegalStateException) { }
        assertEquals(2, Migrator.version(db))
    }
    @Test fun brokenMigrationRollsBack() = seeded().use { db ->
        try { Migrator.migrate(db, all + Migration(2, "CREATE TABLE half(a);\nTHIS IS NOT SQL;")); fail() } catch (_: RuntimeException) { }
        assertEquals(2, Migrator.version(db))
        assertEquals("0", one(db, "SELECT count(*) FROM sqlite_master WHERE name='half'"))
    }
    @Test fun newerDatabaseRefused() = seeded().use { db -> db.script("PRAGMA user_version=99"); rejects("DATABASE_NEWER_THAN_APP") { Migrator.migrate(db) } }
}

class XlsxTest {
    private fun fixture(name: String) = CatalogSheet.parse(XlsxReader.read(javaClass.getResourceAsStream("/$name")!!))

    private fun check(name: String) {
        val p = fixture(name)
        assertFalse(p.headerless)
        assertEquals(listOf("1001", "00045", "000077", "1002"), p.rows.map { it.code })
        assertEquals("زيت & خل <ممتاز>", p.rows[3].name)
        assertEquals("6281234567890", p.rows[0].barcode)
        assertEquals(listOf(4, 5, 6, 8), p.rows.map { it.rowNumber })
        assertEquals(listOf("السعر"), p.ignoredColumns)
    }
    @Test fun openpyxlFile() = check("openpyxl.xlsx")
    @Test fun libreOfficeFile() = check("libreoffice.xlsx")

    @Test fun realShopFileHasNoHeaderAndRepeatsItemsPerUnit() {
        val p = fixture("shop_sample.xlsx")
        assertTrue(p.headerless); assertEquals(39, p.rows.size); assertTrue(p.cellErrors.isEmpty() && p.warnings.isEmpty())
        assertEquals("001-00001", p.rows[0].code); assertEquals(UnitSpec("حبه", "1"), p.rows[0].units.single())
        assertEquals(UnitSpec("كرتون", "6"), p.rows[1].units.single())
    }
    @Test fun scientificNumberCellAndRichText() {
        val ss = """<sst xmlns="x"><si><t>رقم الصنف</t></si><si><t>اسم الصنف</t></si><si><r><t>ماء </t></r><r><t>صحي</t></r><rPh><t>zz</t></rPh></si></sst>"""
        val p = CatalogSheet.parse(XlsxReader.read(xlsxRaw(
            """<row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>
               <row r="2"><c r="A2"><v>6.28123456789E12</v></c><c r="B2" t="s"><v>2</v></c></row>""",
            mapOf("xl/sharedStrings.xml" to ss))))
        assertEquals("6281234567890", p.rows.single().code); assertEquals("ماء صحي", p.rows.single().name)
    }
    @Test fun damagedCellsDropTheWholeItem() {
        val p = CatalogSheet.parse(XlsxReader.read(xlsxRaw(
            """<row><c t="inlineStr"><is><t>رقم الصنف</t></is></c><c t="inlineStr"><is><t>اسم الصنف</t></is></c></row>
               <row><c><v>1234567890123456789</v></c><c t="inlineStr"><is><t>أ</t></is></c></row>
               <row><c t="inlineStr"><is><t>B1</t></is></c><c t="e"><v>#N/A</v></c></row>
               <row><c t="inlineStr"><is><t>B1</t></is></c><c t="inlineStr"><is><t>ب</t></is></c></row>""")))
        assertEquals(listOf("NUMBER_TOO_LONG", "CELL_ERROR", "ITEM_HAS_BROKEN_ROWS"), p.cellErrors.map { it.code }.sortedBy { listOf("NUMBER_TOO_LONG", "CELL_ERROR", "ITEM_HAS_BROKEN_ROWS").indexOf(it) })
        assertTrue(p.rows.isEmpty())
    }
    @Test fun headerlessFirstRowThatLooksLikeHeaderWarns() {
        val p = CatalogSheet.parse(XlsxReader.read(xlsx(listOf("الرقم", "الاسم", "الوحدة"), listOf("5", "ماء", "حبة"))))
        assertEquals("FIRST_ROW_LOOKS_LIKE_HEADER", p.warnings.single().code)
    }
    @Test fun unitColumnWithoutNameWarns() =
        assertEquals("FACTOR_WITHOUT_UNIT", CatalogSheet.parse(XlsxReader.read(xlsx(HEAD, listOf("1", "أ", "", "6")))).warnings.single().code)
    @Test fun emptyFile() = rejects("EMPTY_FILE") { CatalogSheet.parse(XlsxReader.read(xlsx())) }
    @Test fun duplicateColumn() = rejects("DUPLICATE_COLUMN") { CatalogSheet.parse(XlsxReader.read(xlsx(HEAD + "اسم الصنف"))) }
    @Test fun oldXls() = rejects("OLD_XLS_OR_PASSWORD") { XlsxReader.read(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 1)) }
    @Test fun notXlsx() = rejects("NOT_XLSX") { XlsxReader.read("a,b".toByteArray()) }
    @Test fun doctypeRejected() = rejects("UNSAFE_XML") { XlsxReader.read(xlsxRaw("", mapOf("xl/sharedStrings.xml" to "<!DOCTYPE a [<!ENTITY x \"y\">]><sst/>"))) }
}

class ImportServiceTest : Base() {
    @Test fun realShopFileImportsTwentyItemsWithCartons() {
        val bytes = javaClass.getResourceAsStream("/shop_sample.xlsx")!!.readBytes()
        val p = f.imports.preview(f.manager, "shop.xlsx", bytes)
        assertTrue(p.headerless); assertEquals(0, p.plan.errors.size); assertEquals(20, p.plan.creates.size)
        assertEquals(0L, f.count("items"))
        f.imports.apply(f.manager, p)
        val i = f.catalog.search("001-00001").single()
        assertEquals("ضغاط الحقبي رقم 16 * 6 ح", i.name); assertEquals("حبه", i.defaultUnit)
        assertEquals(Content(6_000, "حبه"), i.suggestedContent("كرتون"))
        assertEquals(Content(4_000, "حبه"), f.catalog.search("001-00007").single().suggestedContent("كرتون"))
        assertNull(f.catalog.search("001-00054").single().suggestedContent("كرتون"))   // صنف أخير بصف واحد فقط
        assertEquals(20L, f.count("items")); assertEquals(1L, f.count("import_batches"))
        // إعادة نفس الملف لا تغير شيئاً
        val again = f.imports.preview(f.manager, "shop.xlsx", bytes)
        assertEquals(20, again.plan.unchanged); assertTrue(again.plan.creates.isEmpty() && again.plan.updates.isEmpty())
    }

    @Test fun onlyTwoColumns() {
        val p = f.imports.preview(f.manager, "a.xlsx", xlsx(listOf("رقم الصنف", "اسم الصنف"), listOf("1", "ماء"), listOf("2", "سكر")))
        f.imports.apply(f.manager, p)
        assertTrue(f.catalog.all().all { it.defaultUnit == null && it.units.isEmpty() })
        assertEquals(2L, f.count("item_history")); assertEquals(1L, f.count("import_batches"))
    }
    @Test fun emptyCellAndAbsentColumnKeepValues() {
        val w = f.water()
        f.load(HEAD, listOf("1001", "", "", ""))
        f.load(listOf("رقم الصنف", "اسم الصنف"), listOf("1001", "ماء جديد"))
        val n = f.catalog.get(w.id)
        assertEquals("ماء جديد", n.name); assertEquals(w.units, n.units); assertEquals("حبة", n.defaultUnit)
    }
    @Test fun reimportChangesNothing() {
        f.water(); val before = f.catalog.all(); val sent = f.count("outbox")
        f.water()
        assertEquals(before, f.catalog.all()); assertEquals(sent, f.count("outbox"))
    }
    @Test fun updateNeverTouchesPastRecords() {
        val w = f.water(); val r = f.receive(w.id, f.s1, "كرتون", 2_000)
        f.load(HEAD, listOf("1001", "اسم آخر", "حبة", "1"), listOf("1001", "اسم آخر", "كرتون", "12"))
        val l = f.receipts.get(r).lines.single()
        assertEquals("ماء", l.itemName); assertEquals(48_000L, l.measure.totalMilli)
        assertEquals(Content(12_000, "حبة"), f.catalog.get(w.id).suggestedContent("كرتون"))
    }
    @Test fun stalePreviewRejected() {
        val p = f.imports.preview(f.manager, "a", xlsx(HEAD, listOf("1", "ماء", "", "")))
        f.load(HEAD, listOf("1", "غيره", "", ""))
        rejects("STALE_PREVIEW") { f.imports.apply(f.manager, p) }
    }
    @Test fun failureRollsBackEverything() {
        f.manager
        f.db.script("CREATE TRIGGER boom BEFORE INSERT ON items WHEN NEW.code='3'\nBEGIN SELECT RAISE(ABORT,'BOOM'); END;")
        failsInDb { f.load(HEAD, listOf("1", "أ", "", ""), listOf("2", "ب", "", ""), listOf("3", "ج", "", "")) }
        assertEquals(0L, f.count("items")); assertEquals(0L, f.count("import_batches")); assertEquals(1L, f.count("outbox"))
    }
    @Test fun keeperCannotImport() = rejects("FORBIDDEN") { f.imports.preview(f.keeper, "a", xlsx(HEAD)) }
    @Test fun deactivationIsOptionalAndKeepsItem() {
        f.load(HEAD, listOf("1", "أ", "", ""), listOf("2", "ب", "", ""))
        val p = f.imports.preview(f.manager, "a", xlsx(HEAD, listOf("1", "أ", "", "")))
        rejects("MASS_DEACTIVATION") { f.imports.apply(f.manager, p, true) }
        f.imports.apply(f.manager, p, true, true)
        assertEquals(2L, f.count("items")); assertEquals(1L, f.count("items WHERE is_active=0"))
    }
    @Test fun fourAndHalfThousandItems() {
        val rows = arrayOf(HEAD) + (1..4500).flatMap { listOf(listOf("C$it", "صنف رقم $it", "حبة", "1"), listOf("C$it", "صنف رقم $it", "كرتون", "12")) }
        val t0 = System.nanoTime(); f.load(*rows); val t1 = System.nanoTime()
        assertEquals(4500, f.imports.preview(f.manager, "a", xlsx(*rows)).plan.unchanged)
        val t2 = System.nanoTime(); assertEquals(1, f.catalog.search("C4321").size); val t3 = System.nanoTime()
        println("\nimport4500=${(t1 - t0) / 1_000_000}ms search=${(t3 - t2) / 1_000_000}ms")
    }
}

class AccessTest : Base() {
    @Test fun managerOnlyOperations() {
        val w = f.water(); val r = f.receive(w.id, f.s1, "حبة", 1_000)
        val t = f.catalog.addTemporary(f.keeper, "جديد", "حبة")
        rejects("FORBIDDEN") { f.receipts.void(f.keeper, r, "x") }
        rejects("FORBIDDEN") { f.catalog.merge(f.keeper, t.id, w.id) }
        rejects("FORBIDDEN") { f.suppliers.create(f.keeper, "z") }
        rejects("FORBIDDEN") { f.suppliers.setActive(f.keeper, f.s1, false) }
        rejects("FORBIDDEN") { f.users.create(f.keeper, "z", Role.MANAGER, "1111") }
    }
    @Test fun keeperCanDoHisJob() {
        val w = f.water(); val r = f.receive(w.id, f.s1, "حبة", 1_000)
        val rep = f.shortages.create(f.keeper); f.shortages.putLine(f.keeper, rep, w.id, emptyList()); f.shortages.submit(f.keeper, rep)
        assertEquals(1, f.reports.shortages(f.keeper, rep).size); assertEquals(ReceiptStatus.POSTED, f.receipts.get(r).status)
        assertEquals(1, f.reports.receipts(f.keeper, 0, Long.MAX_VALUE).sections.size)
    }
    @Test fun lastManagerProtected() = rejects("LAST_MANAGER") { f.users.setActive(f.manager, f.manager, false) }
    @Test fun disabledUserBlocked() { f.users.setActive(f.manager, f.keeper, false); rejects("FORBIDDEN") { f.receipts.createDraft(f.keeper) } }
    @Test fun pins() {
        assertTrue(f.users.verifyPin(f.manager, "١٢٣٤")); assertFalse(f.users.verifyPin(f.manager, "0000"))
        assertEquals(0L, f.count("users WHERE pin_hash LIKE '%1234'"))
        rejects("ALREADY_INITIALIZED") { f.users.bootstrapManager("x", "9999") }
    }
    @Test fun duplicateSupplierByNormalizedName() { f.suppliers.create(f.manager, "أحمد"); rejects("DUPLICATE_SUPPLIER") { f.suppliers.create(f.manager, "احمد") } }
}

class ReceiptStoreTest : Base() {
    @Test fun severalSuppliersTemporaryItemAndTotals() {
        val w = f.water(); val t = f.catalog.addTemporary(f.keeper, "عصير", "حبة", listOf(ItemUnit("حبة"), ItemUnit("كرتون", Content(12_000, "حبة"))))
        val r = f.receipts.createDraft(f.keeper)
        val a = f.receipts.addLine(f.keeper, r, w.id, f.s1, "كرتون", 3_000, invoiceNo = "٧٧")
        f.receipts.addLine(f.keeper, r, t.id, f.s2, "كرتون", 500, invoiceNo = "5")
        val extra = f.receipts.addLine(f.keeper, r, w.id, f.s2, "حبة", 1_000)
        f.receipts.removeLine(f.keeper, r, extra.id)
        f.receipts.post(f.keeper, r)
        val saved = f.receipts.get(r)
        assertEquals(2, saved.supplierIds.size); assertEquals("77", a.invoiceNo)
        assertEquals(listOf(72_000L, 6_000L), saved.lines.map { it.measure.totalMilli })
        assertTrue(saved.lines[1].temporary)
        rejects("WRONG_STATUS") { f.receipts.post(f.keeper, r) }
        f.receipts.void(f.manager, r, "خطأ")
        assertEquals(ReceiptStatus.VOIDED, f.receipts.get(r).status)
    }
    @Test fun contentCanBeOverriddenAndAbsent() {
        val w = f.water(); val r = f.receipts.createDraft(f.keeper)
        f.receipts.addLine(f.keeper, r, w.id, f.s1, "كرتون", 1_000, content = Content(20_000, "حبة"))
        f.receipts.addLine(f.keeper, r, w.id, f.s1, "كرتون", 1_000, content = null)
        assertEquals(listOf(20_000L, null), f.receipts.get(r).lines.map { it.measure.totalMilli })
    }
    @Test fun duplicateInvoiceWarningLookup() {
        val w = f.water(); val r1 = f.receive(w.id, f.s1, "حبة", 1_000, "10")
        val draft = f.receipts.createDraft(f.keeper)
        assertEquals(listOf(f.receipts.get(r1).number), f.receipts.invoiceUsedIn(f.s1, "١٠", draft))
        assertTrue(f.receipts.invoiceUsedIn(f.s2, "10", draft).isEmpty())
    }
    @Test fun voidedReceiptCanBeCopiedAsCorrection() {
        val w = f.water(); val r = f.receive(w.id, f.s1, "كرتون", 2_000, "9")
        f.receipts.void(f.manager, r, "كمية خاطئة")
        val copy = f.receipts.copyAsDraft(f.keeper, r)
        assertEquals(ReceiptStatus.DRAFT, f.receipts.get(copy).status); assertEquals("9", f.receipts.get(copy).lines.single().invoiceNo)
        assertEquals(ReceiptStatus.VOIDED, f.receipts.get(r).status)
    }
    @Test fun mergeKeepsOldRecordsAndMovesBarcodeAndSupplierLink() {
        val w = f.water(); val t = f.catalog.addTemporary(f.keeper, "ماء٢", "حبة", barcode = "999")
        val r = f.receive(t.id, f.s2, "حبة", 5_000)
        f.catalog.merge(f.manager, t.id, w.id)
        assertEquals(w.id, f.catalog.search("999").single().id)
        assertEquals(t.code, f.receipts.get(r).lines.single().itemCode)          // السطر القديم كما كُتب
        val rep = f.shortages.create(f.keeper, f.s2)
        assertEquals(listOf(w.id), f.shortages.supplierItems(rep).map { it.item.id })
        rejects("ITEM_MERGED") { f.receipts.addLine(f.keeper, f.receipts.createDraft(f.keeper), t.id, f.s2, "حبة", 1_000) }
    }
    @Test fun reportsMatchTheInvoiceLineByLine() {
        val w = f.water()
        f.receive(w.id, f.s1, "كرتون", 2_000, "77"); f.receive(w.id, f.s1, "كرتون", 3_000, "77")
        val bad = f.receive(w.id, f.s1, "كرتون", 9_000, "77"); f.receipts.void(f.manager, bad, "خطأ")
        val rep = f.reports.receipts(f.keeper, 0, Long.MAX_VALUE)
        assertEquals(listOf("2", "3"), rep.sections.single().rows.map { it.quantity })
        assertEquals(listOf(f.receipts.get(bad).number), rep.voidedNumbers)
    }
    @Test fun survivesRestart() {
        val file = File.createTempFile("makhzan", ".db").also { it.delete() }
        val number = Fixture(file.path).use { a -> val w = a.water(); a.receipts.get(a.receive(w.id, a.s1, "كرتون", 1_000)).number }
        Fixture(file.path).use { b -> assertEquals(number, b.receipts.between(0, Long.MAX_VALUE).single().number) }
        file.delete()
    }
}

class ShortageStoreTest : Base() {
    @Test fun supplierWorksheetListsItemsFromHisReceipts() {
        val w = f.water(); f.receive(w.id, f.s1, "كرتون", 10_000)
        val rep = f.shortages.create(f.keeper, f.s1)
        assertEquals(listOf(w.id), f.shortages.supplierItems(rep).map { it.item.id })
        assertTrue(f.shortages.supplierItems(f.shortages.create(f.keeper, f.s2)).isEmpty())
    }
    @Test fun remainingWithZeroAndUnitsIsStoredAndReplaced() {
        val w = f.water(); val rep = f.shortages.create(f.keeper, f.s1)
        val carton = Content(24_000, "حبة")
        f.shortages.putLine(f.keeper, rep, w.id, listOf(Measure("كرتون", 2_000, carton), Measure("حبة", 5_000)), Measure("كرتون", 3_000), "للمراجعة")
        var l = f.shortages.get(rep).lines.single()
        assertEquals(Content(53_000, "حبة"), Shortages.total(l.remaining)); assertEquals(3_000L, l.requested!!.qtyMilli)
        f.shortages.putLine(f.keeper, rep, w.id, listOf(Measure("حبة", 0)))
        l = f.shortages.get(rep).lines.single()
        assertEquals(0L, l.remaining.single().qtyMilli); assertNull(l.requested)
        assertEquals(1L, f.count("shortage_lines"))
    }
    @Test fun nothingStatedIsNotZero() {
        val w = f.water(); val rep = f.shortages.create(f.keeper)
        f.shortages.putLine(f.keeper, rep, w.id, emptyList())
        assertTrue(f.shortages.get(rep).lines.single().remaining.isEmpty()); assertEquals(0L, f.count("shortage_parts"))
        assertEquals(Reports.NOT_STATED, f.shortages.run { f.reports.run { submitAndRows(rep) } }.single().remaining)
    }
    private fun submitAndRows(rep: String): List<ShortageRow> { f.shortages.submit(f.keeper, rep); return f.reports.shortages(f.keeper, rep) }

    @Test fun submittedReportIsFrozenAndDraftCannotBeExported() {
        val w = f.water(); val rep = f.shortages.create(f.keeper, f.s1)
        f.shortages.putLine(f.keeper, rep, w.id, listOf(Measure("حبة", 4_000)))
        rejects("WRONG_STATUS") { f.reports.shortages(f.keeper, rep) }
        f.shortages.submit(f.keeper, rep)
        rejects("WRONG_STATUS") { f.shortages.putLine(f.keeper, rep, w.id, emptyList()) }
        failsInDb { f.db.script("UPDATE shortage_parts SET qty_milli=1") }
        failsInDb { f.db.script("DELETE FROM shortage_lines") }
        assertEquals("4 حبة", f.reports.shortages(f.keeper, rep).single().remaining)
        // الصنف صار مرتبطاً بالمورد
        assertEquals(1, f.shortages.supplierItems(f.shortages.create(f.keeper, f.s1)).size)
    }
    @Test fun reportsAreIndependentOfReceipts() {
        val w = f.water(); val rep = f.shortages.create(f.keeper)
        f.shortages.putLine(f.keeper, rep, w.id, listOf(Measure("حبة", 3_000)))
        assertEquals(0L, f.count("receipts")); f.receive(w.id, f.s1, "كرتون", 5_000)
        assertEquals(3_000L, f.shortages.get(rep).lines.single().remaining.single().qtyMilli)   // لا يتأثر بالوارد
    }
    @Test fun badInputWritesNothing() {
        val w = f.water(); val rep = f.shortages.create(f.keeper)
        rejects("BAD_REQUESTED_QTY") { f.shortages.putLine(f.keeper, rep, w.id, emptyList(), Measure("كرتون", 0)) }
        rejects("DUPLICATE_UNIT") { f.shortages.putLine(f.keeper, rep, w.id, listOf(Measure("حبة", 1_000), Measure("حبة", 2_000))) }
        assertEquals(0L, f.count("shortage_lines"))
    }
}
