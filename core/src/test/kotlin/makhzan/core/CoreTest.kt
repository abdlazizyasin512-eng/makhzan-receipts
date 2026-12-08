package makhzan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private val manager = User("m", Role.MANAGER)
private val keeper = User("k", Role.STOREKEEPER)
private val sup1 = Supplier("s1", "مورد أ")
private val sup2 = Supplier("s2", "مورد ب")
private val water = Item("i1", "001-00123", "ماء معدني", "حبة",
    units = listOf(ItemUnit("حبة"), ItemUnit("كرتون", Content(24_000, "حبة"))), barcodes = setOf("628001"))
private val sugar = Item("i2", "S-2", "سكر", "كجم", units = listOf(ItemUnit("كجم"), ItemUnit("كيس")))

private fun rejects(code: String, block: () -> Unit) {
    try { block() } catch (e: RuleViolation) { assertEquals(code, e.code); return }
    fail("كان يجب رفض العملية: $code")
}
private fun ids(): () -> String { var n = 0; return { "new${++n}" } }
private fun line(id: String = "l1", item: Item = water, unit: String = "كرتون", q: Long = 3_000, s: Supplier = sup1, inv: String? = null) =
    ReceiptLine.create(id, item, s, unit, q, invoiceNo = inv)
private fun m(unit: String, q: Long, c: Content? = null) = Measure(unit, q, c)

class QuantityTest {
    @Test fun cartonsTimesContent() = assertEquals(72_000L, line().measure.totalMilli)
    @Test fun halfCarton() = assertEquals(12_000L, line(q = 500).measure.totalMilli)
    @Test fun noContentNoTotal() = assertNull(line(unit = "حبة", q = 7_000).measure.totalMilli)
    @Test fun contentCanBeOverriddenByReceiver() =
        assertEquals(60_000L, ReceiptLine.create("l", water, sup1, "كرتون", 5_000, Content(12_000, "حبة")).measure.totalMilli)
    @Test fun arabicDigits() { assertEquals(1_500L, Qty.parse("١٫٥")); assertEquals(24_000L, Qty.parse("۲۴")) }
    @Test fun noFloatingPointDrift() = assertEquals(300L, Qty.parse("0.1") + Qty.parse("0.2"))
    @Test fun badInput() {
        for (s in listOf("", "-1", "abc", "1,5", "1e3", "NaN")) rejects("BAD_NUMBER") { Qty.parse(s) }
        rejects("TOO_PRECISE") { Qty.parse("1.0001") }
    }
    @Test fun zeroReceiptRejected() = rejects("QTY_OUT_OF_RANGE") { line(q = 0) }
    @Test fun hugeRejected() = rejects("QTY_OUT_OF_RANGE") { line(q = Qty.MAX + 1) }
    @Test fun noSilentRounding() = rejects("INEXACT_TOTAL") { Qty.multiply(1, 1_500) }
    @Test fun contentSameAsUnit() = rejects("CONTENT_SAME_AS_UNIT") { m("كرتون", 1_000, Content(2_000, "كرتون")) }
    @Test fun describes() = assertEquals("3 كرتون × 24 حبة", line().measure.describe())
}

class ReceiptTest {
    private val draft = Receipt("r1", "D1-1", 100).add(line("l1")).add(line("l2", sugar, "كيس", 2_000, sup2))

    @Test fun severalSuppliersInOneReceipt() = assertEquals(setOf("s1", "s2"), draft.supplierIds)
    @Test fun postFreezes() { assertEquals(ReceiptStatus.POSTED, draft.post(keeper, 200).status); rejects("WRONG_STATUS") { draft.post(keeper, 200).add(line("l3")) } }
    @Test fun cannotPostTwice() = rejects("WRONG_STATUS") { draft.post(keeper, 200).post(keeper, 201) }
    @Test fun emptyRejected() = rejects("RECEIPT_EMPTY") { Receipt("r", "n", 1).post(keeper, 2) }
    @Test fun futureRejected() = rejects("DATE_IN_FUTURE") { draft.post(keeper, 50) }
    @Test fun keeperCannotVoid() = rejects("FORBIDDEN") { draft.post(keeper, 200).void(keeper, "خطأ") }
    @Test fun voidNeedsReason() = rejects("REASON_REQUIRED") { draft.post(keeper, 200).void(manager, " ") }
    @Test fun draftCannotBeVoided() = rejects("WRONG_STATUS") { draft.void(manager, "x") }
    @Test fun snapshotSurvivesItemChange() {
        val l = line()
        val changed = water.copy(name = "اسم جديد", units = listOf(ItemUnit("كرتون", Content(12_000, "حبة"))))
        assertEquals("ماء معدني", l.itemName); assertEquals(72_000L, l.measure.totalMilli)
        assertEquals(36_000L, line(item = changed).measure.totalMilli)
    }
    @Test fun inactiveItem() = rejects("ITEM_INACTIVE") { line(item = water.copy(isActive = false)) }
    @Test fun inactiveSupplier() = rejects("SUPPLIER_INACTIVE") { line(s = sup1.copy(isActive = false)) }
    @Test fun inactiveUser() = rejects("FORBIDDEN") { draft.post(keeper.copy(isActive = false), 200) }
    @Test fun invoiceDigitsNormalized() = assertEquals("1234", line(inv = " ١٢٣٤ ").invoiceNo)
    @Test fun temporaryItemFlagged() =
        assertTrue(line(item = Item.temporary("t", "D1", 1, "صنف جديد", "حبة"), unit = "حبة").temporary)
}

class ShortageTest {
    private val carton = Content(24_000, "حبة")

    @Test fun remainingContentIsComputed() = // 2 كرتون × 24 + 5 حبة = 53 حبة
        assertEquals(Content(53_000, "حبة"), Shortages.total(listOf(m("كرتون", 2_000, carton), m("حبة", 5_000))))
    @Test fun zeroIsAValidRemaining() {
        val l = ShortageLine.create("s", water, listOf(m("حبة", 0)))
        assertEquals(0L, l.remaining.single().qtyMilli); assertEquals(Content(0, "حبة"), Shortages.total(l.remaining))
    }
    @Test fun mixedUnitsWithoutContentGiveNoTotal() = assertNull(Shortages.total(listOf(m("كرتون", 2_000), m("حبة", 5_000))))
    @Test fun singlePlainPartTotalIsItselfButNotDisplayed() {
        assertEquals(Content(2_000, "كرتون"), Shortages.total(listOf(m("كرتون", 2_000))))
        assertNull(Shortages.displayTotal(listOf(m("كرتون", 2_000))))
    }
    @Test fun nothingStatedIsNotZero() = assertTrue(ShortageLine.create("s", water, emptyList()).remaining.isEmpty())
    @Test fun differentContentUnitsGiveNoTotal() =
        assertNull(Shortages.total(listOf(m("كرتون", 1_000, carton), m("دزينة", 1_000, Content(12_000, "قطعة")))))
    @Test fun duplicateUnit() = rejects("DUPLICATE_UNIT") { ShortageLine.create("s", water, listOf(m("حبة", 1_000), m("حبة", 2_000))) }
    @Test fun requestedMustBePositive() = rejects("BAD_REQUESTED_QTY") { ShortageLine.create("s", water, emptyList(), m("كرتون", 0)) }
    @Test fun inactiveItem() = rejects("ITEM_INACTIVE") { ShortageLine.create("s", water.copy(isActive = false), emptyList()) }

    private val report = ShortageReport("r", "D1-N1", 1)
    @Test fun resavingAnItemReplacesInPlace() {
        val r = report.put(ShortageLine.create("a", water, listOf(m("حبة", 5_000)))).put(ShortageLine.create("b", sugar, emptyList()))
            .put(ShortageLine.create("c", water, listOf(m("حبة", 0))))
        assertEquals(listOf("c", "b"), r.lines.map { it.id }); assertEquals(0L, r.lines[0].remaining.single().qtyMilli)
    }
    @Test fun emptyReportCannotBeSubmitted() = rejects("REPORT_EMPTY") { report.submit(keeper) }
    @Test fun submitFreezes() {
        val s = report.put(ShortageLine.create("a", water, emptyList())).submit(keeper)
        rejects("WRONG_STATUS") { s.put(ShortageLine.create("b", sugar, emptyList())) }
        rejects("WRONG_STATUS") { s.submit(keeper) }
    }
}

class ReportsTest {
    private val t = 1_000_000L
    private fun posted(id: String, at: Long, vararg l: ReceiptLine) =
        l.fold(Receipt(id, "N-$id", at)) { r, x -> r.add(x) }.post(keeper, at + 10)

    @Test fun groupsBySupplierThenInvoiceAndKeepsEveryLine() {
        val r = Reports.receipts(listOf(
            posted("1", t, line("a", inv = "77"), line("b", sugar, "كيس", 2_000, sup2, "5")),
            posted("2", t + 5, line("c", inv = "77"), line("d", inv = "78")),
        ), 0, t + 100)
        assertEquals(listOf("مورد أ" to "77", "مورد أ" to "78", "مورد ب" to "5"), r.sections.map { it.supplierName to it.invoiceNo })
        assertEquals(2, r.sections[0].rows.size)
        // لا دمج: نفس الصنف والوحدة مرتان يظهران سطرين مع تنبيه
        assertTrue(r.sections[0].rows.all { "مكرر في الفاتورة" in it.flags })
        assertEquals(listOf("3", "3"), r.sections[0].rows.map { it.quantity })
    }
    @Test fun noQuantityIsEverAddedAcrossLines() {
        val r = Reports.receipts(listOf(posted("1", t, line("a", q = 2_000), line("b", q = 3_000))), 0, t + 1)
        assertEquals(listOf("2", "3"), r.sections.single().rows.map { it.quantity })
        assertEquals(listOf("48 حبة", "72 حبة"), r.sections.single().rows.map { it.total })
    }
    @Test fun unknownsShowDash() {
        val row = Reports.receipts(listOf(posted("1", t, line("a", unit = "حبة", q = 4_000))), 0, t + 1).sections.single().rows.single()
        assertEquals(Reports.NOT_STATED, row.content); assertEquals(Reports.NOT_STATED, row.total)
    }
    @Test fun draftsExcludedVoidedListedOnly() {
        val draft = Receipt("d", "N-d", t).add(line("a"))
        val voided = posted("v", t, line("b")).void(manager, "خطأ")
        val r = Reports.receipts(listOf(draft, voided, posted("p", t, line("c"))), 0, t + 1)
        assertEquals(1, r.sections.single().rows.size); assertEquals(listOf("N-v"), r.voidedNumbers)
    }
    @Test fun dateRangeIsHalfOpen() {
        val rs = listOf(posted("1", 100, line("a")), posted("2", 200, line("b")))
        assertEquals(1, Reports.receipts(rs, 100, 200).sections.single().rows.size)
        assertTrue(Reports.receipts(rs, 201, 300).sections.isEmpty())
    }
    @Test fun supplierFilterKeepsOnlyThatSuppliersLines() {
        val r = Reports.receipts(listOf(posted("1", t, line("a"), line("b", sugar, "كيس", 1_000, sup2))), 0, t + 1, "s2")
        assertEquals("مورد ب", r.sections.single().supplierName); assertEquals(1, r.sections.single().rows.size)
    }
    @Test fun temporaryAndMergedAreFlagged() {
        val temp = Item.temporary("t", "D1", 1, "جديد", "حبة")
        val (closed, target) = Item.merge(temp, water, manager, 5)
        val l = ReceiptLine.create("x", temp, sup1, "حبة", 1_000)
        val before = Reports.receipts(listOf(posted("1", t, l)), 0, t + 1).sections.single().rows.single()
        val after = Reports.receipts(listOf(posted("1", t, l)), 0, t + 1, items = mapOf("t" to closed, target.id to target)).sections.single().rows.single()
        assertEquals(listOf("صنف مؤقت"), before.flags); assertEquals(listOf("صنف مؤقت، دُمج في 001-00123"), after.flags)
        assertEquals("TMP-D1-1", after.itemCode)   // السجل القديم لم يُعدّل
    }
    @Test fun shortageRows() {
        val rep = ShortageReport("r", "n", 1).put(ShortageLine.create("a", water, listOf(m("كرتون", 2_000, Content(24_000, "حبة")), m("حبة", 5_000)), m("كرتون", 3_000)))
            .put(ShortageLine.create("b", sugar, listOf(m("كجم", 0))))
            .put(ShortageLine.create("c", water.copy(id = "i3", code = "X"), emptyList()))
        val rows = Reports.shortages(rep)
        assertEquals("2 كرتون × 24 حبة + 5 حبة", rows[0].remaining); assertEquals("53 حبة", rows[0].remainingTotal); assertEquals("3 كرتون", rows[0].requested)
        assertEquals("0 كجم", rows[1].remaining); assertEquals(Reports.NOT_STATED, rows[1].remainingTotal); assertEquals(Reports.NOT_STATED, rows[1].requested)
        assertEquals(Reports.NOT_STATED, rows[2].remaining)
    }
    @Test fun noBalanceConceptExists() {
        for (n in listOf("Ledger", "Balance", "StockEvent", "Stocktake"))
            try { Class.forName("makhzan.core.$n"); fail("لا أرصدة في هذا التطبيق: $n") } catch (_: ClassNotFoundException) { }
    }
}

class MergeTest {
    private val temp = Item.temporary("t", "D1", 1, "ماء جديد", "حبة").copy(barcodes = setOf("777"), units = listOf(ItemUnit("حبة"), ItemUnit("شد", Content(6_000, "حبة"))))
    private val result = Item.merge(temp, water, manager, 50)

    @Test fun closesTempAndMovesBarcodeAndUnits() {
        assertEquals("i1", result.first.mergedIntoId); assertFalse(result.first.isActive); assertTrue(result.first.barcodes.isEmpty())
        assertEquals(setOf("628001", "777"), result.second.barcodes)
        assertEquals(listOf("حبة", "كرتون", "شد"), result.second.units.map { it.name })
    }
    @Test fun keeperCannot() = rejects("FORBIDDEN") { Item.merge(temp, water, keeper, 1) }
    @Test fun onlyTemporarySources() = rejects("SOURCE_NOT_TEMPORARY") { Item.merge(sugar, water, manager, 1) }
    @Test fun targetMustBeRealAndActive() {
        rejects("INVALID_MERGE_TARGET") { Item.merge(temp, temp.copy(id = "t2"), manager, 1) }
        rejects("INVALID_MERGE_TARGET") { Item.merge(temp, water.copy(isActive = false), manager, 1) }
    }
    @Test fun mergedItemClosedForNewLines() = rejects("ITEM_MERGED") { ReceiptLine.create("x", result.first, sup1, "حبة", 1_000) }
}

class ImportTest {
    private val catalog = listOf(water, sugar)
    private fun row(n: Int, code: String?, name: String?, unit: String? = null, factor: String? = null, bar: String? = null, cat: String? = null) =
        ImportRow(n, code, name, if (unit == null) emptyList() else listOf(UnitSpec(unit, factor)), cat, bar)
    private fun plan(vararg r: ImportRow, base: List<Item> = catalog) = CatalogImport.plan(manager, base, r.toList(), ids())
    private val sugarRow = row(3, "S-2", "سكر")

    @Test fun longFormatBuildsOneItemWithUnits() {
        val p = plan(row(2, "001-00001", "ضغاط", "حبه", "1"), row(3, "001-00001", "ضغاط", "كرتون", "6"), base = emptyList())
        val i = p.creates.single().item
        assertEquals("حبه", i.defaultUnit); assertEquals(listOf(ItemUnit("حبه"), ItemUnit("كرتون", Content(6_000, "حبه"))), i.units)
        assertTrue(p.errors.isEmpty())
    }
    @Test fun updateKeepsIdAndEmptyCellsKeepValues() {
        val p = plan(row(2, " 001-00123 ", "ماء صحي", cat = ""), sugarRow)
        val u = p.updates.single().item
        assertEquals("i1", u.id); assertEquals("ماء صحي", u.name); assertEquals(water.units, u.units); assertEquals("حبة", u.defaultUnit)
        assertEquals(1, p.unchanged); assertTrue(p.creates.isEmpty())
    }
    @Test fun spellingVariantDoesNotRenameUnits() {
        val p = plan(row(2, "001-00123", "ماء معدني", "حبه", "1"), row(3, "001-00123", "ماء معدني", "كرتون", "24"), sugarRow)
        assertEquals(listOf("حبة", "كرتون"), CatalogImport.apply(catalog, p).first { it.id == "i1" }.units.map { it.name })
    }
    @Test fun spellingVariantOfUnitIsTheSameUnit() {
        val p = plan(row(2, "001-00123", "ماء معدني", "حبه", "1"), row(3, "001-00123", "ماء معدني", "كرتون", "24"), sugarRow)
        assertEquals(2, p.unchanged); assertTrue(p.updates.isEmpty())
    }
    @Test fun contentChangeWarnsAndLeavesOldReceiptsAlone() {
        val p = plan(row(2, "001-00123", "ماء معدني", "حبة", "1"), row(3, "001-00123", "ماء معدني", "كرتون", "12"))
        assertEquals("CONTENT_CHANGED", p.warnings.single().code)
        assertEquals(Content(12_000, "حبة"), p.updates.single().item.units.first { it.name == "كرتون" }.content)
    }
    @Test fun idempotent() {
        val rows = arrayOf(row(2, "N1", "شاي", "علبة", "1", "999"), row(3, "N1", "شاي", "كرتون", "12"), row(4, "N2", "رز"))
        val after = CatalogImport.apply(catalog, plan(*rows))
        val again = plan(*rows, base = after)
        assertEquals(0, again.creates.size + again.updates.size); assertEquals(2, again.unchanged)
    }
    @Test fun leadingZerosAndDashesMatter() = assertEquals(1, plan(row(2, "123", "ماء")).creates.size)
    @Test fun missingItemsAreNeverDeleted() {
        val p = plan(sugarRow)
        assertEquals(listOf("i1"), p.missingIds)
        assertTrue(CatalogImport.apply(catalog, p).first { it.id == "i1" }.isActive)
    }
    @Test fun massDeactivationNeedsConfirmation() {
        val p = plan(sugarRow)
        rejects("MASS_DEACTIVATION") { CatalogImport.apply(catalog, p, deactivateMissing = true) }
        assertEquals(2, CatalogImport.apply(catalog, p, true, true).size)
    }
    @Test fun noDeactivationWithBadRows() = rejects("FIX_ERRORS_BEFORE_DEACTIVATING") { CatalogImport.apply(catalog, plan(row(2, "", "x")), true, true) }
    @Test fun sameCodeSameUnitTwiceRejected() {
        val p = plan(row(2, "N1", "أ", "حبة", "1"), row(3, "n1", "أ", "حبة", "1"), base = emptyList())
        assertEquals("DUPLICATE_UNIT", p.errors.single().code); assertTrue(p.creates.isEmpty())
    }
    @Test fun sameCodeDifferentNamesRejected() =
        assertEquals("CONFLICTING_NAMES", plan(row(2, "N1", "أ", "حبة", "1"), row(3, "N1", "ب", "كرتون", "6"), base = emptyList()).errors.single().code)
    @Test fun packWithoutSmallestUnitSavedWithoutContent() {
        val p = plan(row(2, "N1", "أ", "كرتون", "6"), base = emptyList())
        assertEquals("CONTENT_NEEDS_SMALLEST_UNIT", p.warnings.single().code); assertNull(p.creates.single().item.units.single().content)
    }
    @Test fun badFactor() {
        assertEquals("CONTENT_OUT_OF_RANGE", plan(row(2, "N1", "أ", "حبة", "0"), base = emptyList()).errors.single().code)
        assertEquals("BAD_NUMBER", plan(row(2, "N1", "أ", "حبة", "abc"), base = emptyList()).errors.single().code)
    }
    @Test fun barcodeConflict() = assertEquals("BARCODE_BELONGS_TO_OTHER_ITEM", plan(row(2, "N1", "x", bar = "628001")).errors.single().code)
    @Test fun barcodeTwiceInFile() =
        assertEquals(2, plan(row(2, "N1", "x", bar = "5"), row(3, "N2", "y", bar = "5"), base = emptyList()).errors.size)
    @Test fun scientificNotationRejected() = assertEquals("CODE_DAMAGED_BY_EXCEL", plan(row(2, "6.28E+12", "x")).errors.single().code)
    @Test fun reservedPrefix() = assertEquals("RESERVED_CODE", plan(row(2, "tmp-D1-1", "x")).errors.single().code)
    @Test fun tempMatchOnlyWarns() {
        val t = Item.temporary("t", "D1", 1, "جديد", "حبة").copy(barcodes = setOf("555"))
        val p = plan(row(2, "N1", "جديد", bar = "555"), base = catalog + t)
        assertEquals("MATCHES_TEMP_ITEM", p.warnings.single().code); assertTrue(p.creates.single().item.barcodes.isEmpty())
    }
    @Test fun oneBadRowDoesNotBlockOthers() {
        val p = plan(row(2, "N1", "x", "حبة", "abc"), row(3, "N2", "y"))
        assertEquals(1, p.errors.size); assertEquals(1, p.creates.size)
    }
    @Test fun newItemNeedsName() = assertEquals("MISSING_NAME", plan(row(2, "N1", null)).errors.single().code)
    @Test fun inactiveItemWarns() = assertEquals("ITEM_IS_INACTIVE", plan(sugarRow, base = listOf(sugar.copy(isActive = false))).warnings.single().code)
    @Test fun keeperCannotImport() = rejects("FORBIDDEN") { CatalogImport.plan(keeper, catalog, emptyList(), ids()) }
    @Test fun fourThousandItems() {
        val rows = (1..4500).flatMap { listOf(row(it * 2, "C$it", "صنف $it", "حبة", "1"), row(it * 2 + 1, "C$it", "صنف $it", "كرتون", "12")) }
        val first = CatalogImport.apply(emptyList(), CatalogImport.plan(manager, emptyList(), rows, ids()))
        assertEquals(4500, CatalogImport.plan(manager, first, rows, ids()).unchanged)
    }
    @Test fun arabicSearchNormalization() = assertEquals(Text.normalizeName("إسمنت  أبيضَ ممتازة"), Text.normalizeName("اسمنت ابيض ممتازه"))
}

class PermissionsTest {
    @Test fun matrix() {
        val keeperOk = setOf(Action.RECORD_RECEIPT, Action.RECORD_SHORTAGE, Action.ADD_TEMP_ITEM, Action.EXPORT_REPORT)
        for (a in Action.values()) { assertTrue(Permissions.can(manager, a)); assertEquals(a in keeperOk, Permissions.can(keeper, a)) }
    }
}
