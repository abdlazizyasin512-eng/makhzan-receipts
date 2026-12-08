package makhzan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private val mgr = Session("m", "أبو جواد", Role.MANAGER)
private val keeper = Session("k", "المخزن", Role.STOREKEEPER)

class PaletteTest {
    @Test fun everyButtonColorReadsWithWhiteText() {
        for (c in Palette.buttons) assertTrue("0x${c.toString(16)} = ${Palette.contrast(c, Palette.WHITE)}", Palette.contrast(c, Palette.WHITE) >= 4.5)
    }
    @Test fun bodyTextOnSurface() = assertTrue(Palette.contrast(Palette.TEXT, Palette.SURFACE) >= 7.0)
    @Test fun contrastFormulaIsRight() {
        assertEquals(21.0, Palette.contrast(0xFF000000, 0xFFFFFFFF), 0.01)
        assertEquals(1.0, Palette.contrast(0xFF777777, 0xFF777777), 0.001)
    }
    @Test fun everyHomeButtonColorIsInThePalette() = assertTrue(HomeId.values().all { it.color in Palette.buttons })
}

class HomeTest {
    private val none = emptySet<HomeId>()
    @Test fun managerSeesEverything() = assertEquals(HomeId.values().toList(), HomeModel.buttons(mgr, none).map { it.id })
    @Test fun storekeeperDoesNotSeeManagerButtons() {
        val ids = HomeModel.buttons(keeper, none).map { it.id }
        assertEquals(setOf(HomeId.RECEIPT, HomeId.SHORTAGES, HomeId.RECEIPT_REPORTS, HomeId.SEARCH, HomeId.ARCHIVE, HomeId.SETTINGS), ids.toSet())
        for (h in listOf(HomeId.ITEMS, HomeId.SUPPLIERS, HomeId.BACKUP, HomeId.USERS)) assertFalse(h in ids)
    }
    @Test fun unbuiltScreensAreDisabledNotHidden() {
        val b = HomeModel.buttons(mgr, setOf(HomeId.ITEMS)).associate { it.id to it.available }
        assertTrue(b.getValue(HomeId.ITEMS)); assertFalse(b.getValue(HomeId.RECEIPT))
    }
    @Test fun buttonVisibilityMatchesThePermissionMatrix() {
        for (s in listOf(mgr, keeper)) for (h in HomeModel.buttons(s, none)) h.id.requires?.let { assertTrue(s.can(it)) }
    }
    @Test fun roleLabels() { assertEquals("المدير", mgr.roleLabel); assertEquals("مسؤول المخزن", keeper.roleLabel) }
    @Test fun sessionOfDisabledRoleLogicStillFollowsMatrix() = assertFalse(keeper.can(Action.IMPORT_CATALOG))
}

class DeviceCodeTest {
    @Test fun shapeAndNoAmbiguousCharacters() {
        val r = Random(7)
        repeat(500) { val c = DeviceCode.generate(r); assertTrue(Regex("[A-Z2-9]{4}").matches(c)); assertTrue(c.none { it in "O01I" }) }
    }
    @Test fun variesBetweenCalls() = assertTrue((1..50).map { DeviceCode.generate() }.toSet().size > 40)
}


class EntryTest {
    @Test fun stepperClampsAndParses() {
        assertEquals("1", Stepper.step("", 1)); assertEquals("0", Stepper.step("0", -1)); assertEquals("1", Stepper.step("1", -1, min = 1000))
        assertEquals("3.5", Stepper.step("2.5", 1)); assertEquals("6", Stepper.step("٥", 1)); assertEquals("1", Stepper.step("abc", 1))
    }
    @Test fun footerGroupsPerUnitAndCountsItems() {
        val f = Footer.of(listOf("a" to Measure("كرتون", 3_000), "b" to Measure("كرتون", 5_000), "a" to Measure("حبة", 2_500)))
        assertEquals(3, f.lines); assertEquals(2, f.items)
        assertEquals(listOf("كرتون" to 8_000L, "حبة" to 2_500L), f.perUnit); assertEquals("كرتون: 8، حبة: 2.5", f.unitsText())
        assertEquals(0, Footer.of(emptyList()).lines)
    }
    @Test fun contentHint() {
        val i = Item("1", "1", "ماء", "حبة", listOf(ItemUnit("حبة"), ItemUnit("كرتون", Content(24_000, "حبة"))), emptySet(), null, false, true, null, null)
        assertEquals("حبة", ContentHint.unit(i, "كرتون")); assertEquals(listOf("حبة", "كرتون"), ContentHint.unitsOf(i))
        val bare = Item("2", "2", "س", null, emptyList(), emptySet(), null, true, true, null, null)
        assertEquals("حبة", ContentHint.unit(bare, "علبة")); assertTrue(ContentHint.unitsOf(bare).isEmpty())
    }
    @Test fun dates() {
        val z = java.time.ZoneId.of("Asia/Aden")
        val now = java.time.LocalDate.of(2026, 12, 8).atTime(10, 30).atZone(z).toInstant().toEpochMilli()
        assertEquals("2026/12/08", Dates.format(now, z))
        assertEquals(now, Dates.at(java.time.LocalDate.of(2026, 12, 8), now, z))
        val past = Dates.at(java.time.LocalDate.of(2026, 12, 1), now, z)
        assertEquals("2026/12/01", Dates.format(past, z)); assertTrue(past < now)
        assertEquals(java.time.LocalDate.of(2026, 12, 1), Dates.day(past, z))
    }
    @Test fun measureForm() {
        assertEquals("250 حبة", MeasureForm.totalText("كرتون", "5", "50", "حبة"))
        assertEquals("—", MeasureForm.totalText("كرتون", "5", "", "حبة"))
        assertEquals("—", MeasureForm.totalText("كرتون", "5", "0", "حبة"))
        assertEquals("—", MeasureForm.totalText("كرتون", "x", "50", "حبة"))
        assertEquals("—", MeasureForm.totalText("كرتون", "5", "50", "كرتون"))
        assertEquals(0L, MeasureForm.build("علبة", "0", "", "حبة").qtyMilli)
        assertEquals(null, MeasureForm.build("علبة", "2", " ", "حبة").content)
        assertEquals("53 حبة".let { 53_000L }, Shortages.total(listOf(MeasureForm.build("كرتون", "2", "24", "حبة"), MeasureForm.build("حبة", "5", "", "x")))!!.milli)
    }
}


class UpdatesTest {
    private val repo = "owner/shop"
    private fun json(tag: String, apk: String = "https://github.com/owner/shop/releases/download/$tag/app.apk") =
        """{"url":"x","html_url":"https://github.com/owner/shop/releases/tag/$tag","tag_name":"$tag","assets":[{"name":"app.apk","browser_download_url":"$apk"}]}"""

    @Test fun versionCodeMatchesReleaseScript() {
        assertEquals(1_002_003L, Updates.versionCode("v1.2.3")); assertEquals(1_000L, Updates.versionCode("0.1.0")); assertEquals(null, Updates.versionCode("beta"))
    }
    @Test fun newerAvailableSameOrOlderIsUpToDate() {
        val a = Updates.evaluate(json("v1.2.0"), 1_001_000, repo) as UpdateResult.Available
        assertEquals("v1.2.0", a.tag); assertTrue(a.apkUrl!!.endsWith("app.apk")); assertEquals("https://github.com/owner/shop/releases/tag/v1.2.0", a.pageUrl)
        assertEquals(UpdateResult.UpToDate, Updates.evaluate(json("v1.1.0"), 1_001_000, repo))
        assertEquals(UpdateResult.UpToDate, Updates.evaluate(json("v1.0.9"), 1_001_000, repo))
    }
    @Test fun apkFromAnotherHostIsNeverOffered() {
        val a = Updates.evaluate(json("v2.0.0", "https://evil.example/app.apk"), 1_000, repo) as UpdateResult.Available
        assertEquals(null, a.apkUrl)
    }
    @Test fun garbageIsHarmless() {
        assertTrue(Updates.evaluate("<html>", 1, repo) is UpdateResult.Unreadable)
        assertTrue(Updates.evaluate("""{"tag_name":"nightly"}""", 1, repo) is UpdateResult.Unreadable)
        assertTrue(Updates.validRepo("owner/shop")); assertFalse(Updates.validRepo("owner")); assertFalse(Updates.validRepo("a/b/c")); assertFalse(Updates.validRepo(""))
    }
}

class ReportDocsTest {
    private val z = java.time.ZoneId.of("Asia/Aden")
    private val sup = Supplier("s1", "مورد أ"); private val sup2 = Supplier("s2", "مورد ب")
    private val water = Item("w", "1001", "ماء", "حبة", listOf(ItemUnit("حبة"), ItemUnit("كرتون", Content(24_000, "حبة"))))
    private val tmp = Item.temporary("t", "D1", 1, "عصير", "حبة")
    private val user = User("k", Role.STOREKEEPER)
    private val t = java.time.LocalDate.of(2026, 12, 8).atTime(10, 0).atZone(z).toInstant().toEpochMilli()

    private fun receipt(): Receipt {
        var r = Receipt("r1", "D1-1", t)
        r = r.add(ReceiptLine.create("l1", water, sup, "كرتون", 3_000, invoiceNo = "77"))
        r = r.add(ReceiptLine.create("l2", water, sup, "حبة", 5_000, invoiceNo = "77", note = "تالف"))
        r = r.add(ReceiptLine.create("l3", tmp, sup2, "حبة", 2_500, invoiceNo = null))
        return r.post(user, t + 1)
    }
    private fun voided() = Receipt("r2", "D1-2", t).add(ReceiptLine.create("l9", water, sup, "حبة", 1_000)).post(user, t + 1).void(User("m", Role.MANAGER), "خطأ")

    @Test fun receiptDocGroupsKeepsLinesAndFootersPerUnit() {
        val rep = Reports.receipts(listOf(receipt(), voided()), t - 1000, t + 1000)
        val d = ReportDocs.receipts(rep, java.time.LocalDate.of(2026, 12, 8), java.time.LocalDate.of(2026, 12, 8), "الكل", z, t)
        val heads = d.blocks.filterIsInstance<Block.Heading>().map { it.text }
        assertEquals(listOf("المورد: مورد أ   ·   رقم الفاتورة: 77", "المورد: مورد ب   ·   بدون رقم فاتورة", "الإجمالي العام (كل وحدة على حدة)"), heads)
        val first = d.blocks.filterIsInstance<Block.Table>().first()
        assertEquals(2, first.rows.size); assertEquals(first.headers.size, first.rows[0].cells.size); assertEquals(first.headers.size, first.weights.size)
        assertEquals("72 حبة", first.rows[0].cells[8]); assertEquals("—", first.rows[1].cells[8]); assertTrue(first.rows[1].cells[9] == "تالف")
        val paras = d.blocks.filterIsInstance<Block.Para>().map { it.text }
        assertTrue(paras.any { "كرتون: 3، حبة: 5" in it }); assertTrue(paras.any { "حبة: 7.5" in it && "كرتون: 3" in it })
        assertTrue(paras.any { "D1-2" in it }); assertEquals(Tint.TEMP, d.blocks.filterIsInstance<Block.Table>()[1].rows[0].tint)
        assertTrue(d.blocks.filterIsInstance<Block.Table>()[1].rows[0].cells[4].contains("صنف مؤقت"))
        assertTrue(d.meta.any { it.contains("2026/12/08") })
    }
    @Test fun emptyPeriodSaysSo() {
        val d = ReportDocs.receipts(Reports.receipts(emptyList(), 0, 1), java.time.LocalDate.of(2026, 12, 1), java.time.LocalDate.of(2026, 12, 8), "الكل", z, t)
        assertTrue((d.blocks.single() as Block.Para).text.contains("لا توجد"))
    }
    @Test fun shortageDocMarksZeroAsOutOfStock() {
        var rp = ShortageReport("s", "D1-N1", t, "s1", "مورد أ")
        rp = rp.put(ShortageLine.create("a", water, listOf(Measure("كرتون", 2_000, Content(24_000, "حبة")), Measure("حبة", 5_000))))
        rp = rp.put(ShortageLine.create("b", Item("x", "2", "سكر", "كيس"), listOf(Measure("كيس", 0))))
        rp = rp.submit(user)
        val d = ReportDocs.shortages(rp, Reports.shortages(rp), z, t)
        val table = d.blocks.filterIsInstance<Block.Table>().single()
        assertEquals("53 حبة", table.rows[0].cells[4]); assertEquals(Tint.NONE, table.rows[0].tint)
        assertEquals(Tint.ZERO, table.rows[1].tint); assertTrue(table.rows[1].cells[5].contains("نفاد المخزون"))
        assertTrue((d.blocks.last() as Block.Para).text.contains("نافد: 1")); assertTrue(d.meta.any { "معتمد" in it })
    }
}
