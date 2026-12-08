package makhzan.data

import makhzan.core.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

private val HEAD = listOf("رقم الصنف", "اسم الصنف", "الوحدة", "المعامل")

private fun wrong(block: () -> Unit): WrongPin = try { block(); fail("كان يجب رفض الرمز"); throw IllegalStateException() } catch (e: WrongPin) { e }

class AuthTest : Base() {
    private val auth = AuthService(f.c, f.users)

    @Test fun firstRunCreatesTheManagerOnce() {
        assertTrue(auth.needsSetup())
        val s = auth.setup("  أبو جواد ", "2580", "٢٥٨٠")
        assertEquals(Role.MANAGER, s.role); assertEquals("أبو جواد", s.name); assertFalse(auth.needsSetup())
        rejects("ALREADY_INITIALIZED") { auth.setup("آخر", "2580", "2580") }
        assertTrue(s.can(Action.IMPORT_CATALOG))
    }
    @Test fun setupValidation() {
        rejects("NAME_REQUIRED") { auth.setup("  ", "2580", "2580") }
        rejects("PIN_MISMATCH") { auth.setup("م", "2580", "2581") }
        rejects("BAD_PIN") { auth.setup("م", "12ab", "12ab") }
        for (p in listOf("1111", "1234", "4321", "123456", "000000")) rejects("WEAK_PIN") { auth.setup("م", p, p) }
        assertTrue(auth.needsSetup())          // لم يُنشأ شيء
    }
    @Test fun loginReturnsTheRoleAndCountersReset() {
        val m = auth.setup("المدير", "2580", "2580")
        val k = auth.addUser(m.userId, "المخزن", Role.STOREKEEPER, "1357", "1357")
        val s = auth.login(k, "١٣٥٧")
        assertEquals(Role.STOREKEEPER, s.role); assertFalse(s.can(Action.VOID_RECEIPT))
        assertEquals(4L, wrong { auth.login(k, "0000") }.remaining)
        auth.login(k, "1357")
        assertEquals(4L, wrong { auth.login(k, "0000") }.remaining)     // بدأ العد من جديد
    }
    @Test fun fiveWrongAttemptsLockThenExpire() {
        val m = auth.setup("المدير", "2580", "2580")
        repeat(4) { wrong { auth.login(m.userId, "0000") } }
        assertEquals(0L, wrong { auth.login(m.userId, "0000") }.remaining)
        try { auth.login(m.userId, "2580"); fail("الحساب مقفل") } catch (e: RuleViolation) {
            assertEquals("LOCKED", e.code); assertTrue(e.message!!.toLong() in 1..60)
            assertTrue(Messages.of(e).contains(e.message!!))
        }
        f.now += 61_000
        assertEquals("المدير", auth.login(m.userId, "2580").name)
    }
    @Test fun lockSurvivesRestartBecauseItIsInTheDatabase() {
        val m = auth.setup("المدير", "2580", "2580")
        repeat(5) { wrong { auth.login(m.userId, "0000") } }
        rejects("LOCKED") { AuthService(f.c, UserRepository(f.c)).login(m.userId, "2580") }
    }
    @Test fun lockingOneUserDoesNotLockAnother() {
        val m = auth.setup("المدير", "2580", "2580"); val k = auth.addUser(m.userId, "ك", Role.STOREKEEPER, "1357", "1357")
        repeat(5) { wrong { auth.login(m.userId, "0000") } }
        assertEquals(Role.STOREKEEPER, auth.login(k, "1357").role)
    }
    @Test fun disabledUserIsNotListedAndCannotLogIn() {
        val m = auth.setup("المدير", "2580", "2580"); val k = auth.addUser(m.userId, "المخزن", Role.STOREKEEPER, "1357", "1357")
        assertEquals(2, auth.loginChoices().size)
        f.users.setActive(m.userId, k, false)
        assertEquals(listOf("المدير"), auth.loginChoices().map { it.name })
        rejects("UNKNOWN_USER") { auth.login(k, "1357") }
    }
    @Test fun userAdministrationIsManagerOnly() {
        val m = auth.setup("المدير", "2580", "2580"); val k = auth.addUser(m.userId, "المخزن", Role.STOREKEEPER, "1357", "1357")
        rejects("FORBIDDEN") { auth.addUser(k, "آخر", Role.STOREKEEPER, "2468", "2468") }
        rejects("FORBIDDEN") { auth.resetPin(k, m.userId, "2468", "2468") }
        rejects("DUPLICATE_USER") { auth.addUser(m.userId, "المخزن", Role.STOREKEEPER, "2468", "2468") }
        rejects("DUPLICATE_USER") { auth.addUser(m.userId, "أبو جواد", Role.MANAGER, "2468", "2468").also { auth.addUser(m.userId, "ابو جواد", Role.MANAGER, "2469", "2469") } }
        rejects("PIN_MISMATCH") { auth.addUser(m.userId, "جديد", Role.STOREKEEPER, "2468", "2469") }
    }
    @Test fun resetPinChangesItAndClearsTheLock() {
        val m = auth.setup("المدير", "2580", "2580"); val k = auth.addUser(m.userId, "المخزن", Role.STOREKEEPER, "1357", "1357")
        repeat(5) { wrong { auth.login(k, "0000") } }
        auth.resetPin(m.userId, k, "2468", "2468")
        assertEquals(Role.STOREKEEPER, auth.login(k, "2468").role)
        wrong { auth.login(k, "1357") }
        rejects("WEAK_PIN") { auth.resetPin(m.userId, k, "1111", "1111") }
    }
    @Test fun lastManagerCannotBeDisabled() {
        val m = auth.setup("المدير", "2580", "2580")
        rejects("LAST_MANAGER") { f.users.setActive(m.userId, m.userId, false) }
    }
    @Test fun pinsAreNotStoredInTheClear() {
        auth.setup("المدير", "2580", "2580")
        assertEquals(0L, f.count("users WHERE pin_hash LIKE '%2580%' OR pin_salt LIKE '%2580%'"))
    }
}

class ImportFlowTest : Base() {
    private val flow by lazy { ImportFlow(f.c) }
    private fun rows(vararg r: List<String?>) = xlsx(HEAD, *r)
    private fun many(n: Int) = rows(*(1..n).map { listOf("C$it", "صنف $it", "حبة", "1") }.toTypedArray())

    @Test fun realShopFilePreviewThenApply() {
        val bytes = javaClass.getResourceAsStream("/shop_sample.xlsx")!!.readBytes()
        val s = flow.preview(f.manager, "shop.xlsx", bytes)
        assertEquals(20, s.newCount); assertEquals(0, s.errorCount); assertTrue(s.headerless); assertTrue(s.canApply)
        assertEquals(NewItemLine(2, "001-00001", "ضغاط الحقبي رقم 16 * 6 ح", "حبه", "حبه، كرتون = 6 حبه"), s.newItems.first())
        assertEquals(0L, f.count("items"))                                     // المعاينة لا تكتب
        val r = flow.apply(f.manager)
        assertEquals(20, r.created); assertEquals(20L, f.count("items"))
        val again = flow.preview(f.manager, "shop.xlsx", bytes)
        assertEquals(20, again.unchangedCount); assertFalse(again.canApply)
    }
    @Test fun updatesAreShownAsReadableChanges() {
        f.load(HEAD, listOf("1", "ماء", "حبة", "1"))
        val s = flow.preview(f.manager, "a", rows(listOf("1", "ماء جديد", "حبة", "1")))
        assertEquals(1, s.updatedCount)
        assertEquals(listOf("الاسم: ماء ← ماء جديد"), s.updates.single().changes)
    }
    @Test fun badRowsAreExplainedInArabicAndSkipped() {
        val s = flow.preview(f.manager, "a", rows(listOf("1", "أ", "حبة", "abc"), listOf("2", "ب", "حبة", "1")))
        assertEquals(1, s.errorCount); assertEquals(1, s.newCount); assertTrue(s.canApply)
        assertTrue(s.errors.single().text.startsWith("الصف 2:"))
        flow.apply(f.manager); assertEquals(1L, f.count("items"))
    }
    @Test fun onlyErrorsMeansNothingToApply() = assertFalse(flow.preview(f.manager, "a", rows(listOf("", "أ", "حبة", "1"))).canApply)

    @Test fun deactivationFlags() {
        f.load(*arrayOf(HEAD) + (1..10).map { listOf("C$it", "صنف $it", "حبة", "1") }.toTypedArray())
        val few = flow.preview(f.manager, "a", many(5))
        assertEquals(5, few.missingCount); assertTrue(few.canDeactivate); assertTrue(few.deactivationNeedsConfirm)
        rejects("MASS_DEACTIVATION") { flow.apply(f.manager, deactivateMissing = true) }
        flow.preview(f.manager, "a", many(5))
        val r = flow.apply(f.manager, deactivateMissing = true, confirmMass = true)
        assertEquals(5, r.deactivated); assertEquals(5L, f.count("items WHERE is_active=0"))
    }
    @Test fun smallDeactivationNeedsNoSecondConfirmation() {
        f.load(*arrayOf(HEAD) + (1..20).map { listOf("C$it", "صنف $it", "حبة", "1") }.toTypedArray())
        val s = flow.preview(f.manager, "a", many(19))
        assertEquals(1, s.missingCount); assertFalse(s.deactivationNeedsConfirm)
        assertEquals(1, flow.apply(f.manager, deactivateMissing = true).deactivated)
    }
    @Test fun cannotDeactivateWhileErrorsExist() {
        f.load(HEAD, listOf("1", "أ", "حبة", "1"), listOf("2", "ب", "حبة", "1"))
        assertFalse(flow.preview(f.manager, "a", rows(listOf("1", "أ", "حبة", "1"), listOf("", "x", "حبة", "1"))).canDeactivate)
    }
    @Test fun listsAreCappedButCountsAreNot() {
        val s = flow.preview(f.manager, "a", many(150))
        assertEquals(150, s.newCount); assertEquals(ImportSummary.LIST_LIMIT, s.newItems.size)
    }
    @Test fun applyNeedsAFreshPreviewAndIsOneShot() {
        rejects("STALE_PREVIEW") { flow.apply(f.manager) }
        flow.preview(f.manager, "a", many(2)); flow.apply(f.manager)
        rejects("STALE_PREVIEW") { flow.apply(f.manager) }
        flow.preview(f.manager, "a", many(3)); flow.discard()
        rejects("STALE_PREVIEW") { flow.apply(f.manager) }
    }
    @Test fun failedPreviewClearsTheOldOne() {
        flow.preview(f.manager, "a", many(2))
        rejects("NOT_XLSX") { flow.preview(f.manager, "b", "not a workbook".toByteArray()) }
        rejects("STALE_PREVIEW") { flow.apply(f.manager) }
    }
    @Test fun keeperIsRefused() { rejects("FORBIDDEN") { flow.preview(f.keeper, "a", many(1)) }; rejects("FORBIDDEN") { flow.apply(f.keeper) } }
    @Test fun oversizedFileIsRefusedWhileReading() =
        rejects("FILE_TOO_LARGE") { XlsxReader.load(ByteArrayInputStream(ByteArray(21 * 1024 * 1024))) }
}

class MessagesTest {
    private fun root(): File { var d = File(".").absoluteFile; while (!File(d, "settings.gradle.kts").exists()) d = d.parentFile ?: error("لم يُعثر على جذر المشروع"); return d }

    @Test fun everyCodeUsedInTheSourcesHasAnArabicMessage() {
        val rx = Regex("""(?:RuleViolation\(|fail\(|warn\(|RowError\([^"\n]*?)"([A-Z][A-Z_]{2,})"""")
        val used = mutableSetOf("NUMBER_TOO_LONG", "CELL_ERROR")
        for (dir in listOf("core/src/main", "data/src/main")) File(root(), dir).walkTopDown().filter { it.extension == "kt" }
            .forEach { f -> rx.findAll(f.readText()).forEach { used += it.groupValues[1] } }
        assertTrue("الرموز قليلة بشكل مريب: ${used.size}", used.size > 50)
        val missing = used.filter { it !in Messages.codes }
        assertTrue("رموز بلا رسالة عربية: $missing", missing.isEmpty())
    }
    @Test fun messagesAreArabic() = assertTrue(Messages.codes.values.all { m -> m.any { it in '؀'..'ۿ' } })
    @Test fun unknownCodeIsShownNotHidden() = assertEquals("خطأ غير متوقع (X_Y)", Messages.of("X_Y"))
    @Test fun detailAppearsWhereItHelps() {
        assertEquals("الصف 7: الباركود يخص صنفاً آخر: 001-5", Messages.row(RowError(7, "BARCODE_BELONGS_TO_OTHER_ITEM", "001-5")))
        assertEquals("الصف 3: رقم الصنف فارغ", Messages.row(RowError(3, "MISSING_CODE")))
    }
    @Test fun wrongPinWording() {
        assertTrue(Messages.of(WrongPin(3)).contains("3")); assertTrue(Messages.of(WrongPin(0)).contains("قُفل"))
    }
    @Test fun otherExceptionsDoNotCrashTheUi() = assertTrue(Messages.of(IllegalStateException("boom")).contains("boom"))
}


class Phase2StoreTest : Base() {
    @Test fun receiptWithoutSupplierUsesHiddenSystemSupplier() {
        val w = f.water(); val r = f.receipts.createDraft(f.keeper)
        val l = f.receipts.addLine(f.keeper, r, w.id, null, "حبة", 2_000)
        assertEquals(SupplierRepository.UNSPECIFIED_NAME, l.supplierName)
        f.receipts.addLine(f.keeper, r, w.id, null, "حبة", 1_000)
        assertEquals(1, f.count("suppliers WHERE id='unspecified'").toInt())
        f.s1
        assertEquals(listOf("مورد الماء"), f.suppliers.list().map { it.name })
        f.receipts.post(f.keeper, r)
    }
    @Test fun latestDraftResumesPerUserAndStopsAfterPosting() {
        assertEquals(null, f.receipts.latestDraft(f.keeper))
        val w = f.water(); val a = f.receipts.createDraft(f.keeper); val m = f.receipts.createDraft(f.manager)
        assertEquals(a, f.receipts.latestDraft(f.keeper)); assertEquals(m, f.receipts.latestDraft(f.manager))
        f.receipts.addLine(f.keeper, a, w.id, f.s1, "حبة", 1_000); f.receipts.post(f.keeper, a)
        assertEquals(null, f.receipts.latestDraft(f.keeper))
        val s = f.shortages.create(f.keeper); assertEquals(s, f.shortages.latestDraft(f.keeper))
        f.shortages.putLine(f.keeper, s, w.id, listOf(Measure("حبة", 0))); f.shortages.submit(f.keeper, s)
        assertEquals(null, f.shortages.latestDraft(f.keeper))
    }
    @Test fun zeroRemainingAndTwoPartsAreKept() {
        val w = f.water(); val s = f.shortages.create(f.keeper, f.s1)
        f.shortages.putLine(f.keeper, s, w.id, listOf(Measure("كرتون", 2_000, Content(24_000, "حبة")), Measure("حبة", 5_000)))
        assertEquals(53_000L, Shortages.total(f.shortages.get(s).lines.single().remaining)!!.milli)
        f.shortages.putLine(f.keeper, s, w.id, listOf(Measure("حبة", 0)))
        assertEquals(0L, f.shortages.get(s).lines.single().remaining.single().qtyMilli)
    }
}


class Phase3StoreTest : Base() {
    @Test fun archiveListsEveryStatusNewestFirst() {
        val w = f.water()
        val a = f.receive(w.id, f.s1, "حبة", 1_000, "1")
        val b = f.receive(w.id, f.s2, "حبة", 2_000, "2"); f.receipts.void(f.manager, b, "خطأ")
        val d = f.receipts.createDraft(f.keeper)
        val list = f.receipts.summaries()
        assertEquals(3, list.size)
        assertEquals(setOf(ReceiptStatus.POSTED, ReceiptStatus.VOIDED, ReceiptStatus.DRAFT), list.map { it.status }.toSet())
        assertEquals("خطأ", list.single { it.id == b }.voidReason); assertEquals(listOf("مورد آخر"), list.single { it.id == b }.suppliers)
        assertEquals(1, list.single { it.id == a }.lines); assertEquals(0, list.single { it.id == d }.lines)
        assertEquals(2, f.receipts.summaries(limit = 2).size)
    }
    @Test fun shortageArchive() {
        val w = f.water(); val s = f.shortages.create(f.keeper, f.s1)
        f.shortages.putLine(f.keeper, s, w.id, listOf(Measure("حبة", 0))); f.shortages.submit(f.keeper, s)
        val d = f.shortages.create(f.keeper)
        val list = f.shortages.summaries()
        assertEquals(listOf(ShortageStatus.DRAFT, ShortageStatus.SUBMITTED), list.map { it.status }.sortedBy { it.name })
        assertEquals("مورد الماء", list.single { it.id == s }.supplierName); assertEquals(1, list.single { it.id == s }.lines); assertEquals(0, list.single { it.id == d }.lines)
    }
    @Test fun voidedReceiptCanBeCopiedAsDraftForCorrection() {
        val w = f.water(); val a = f.receive(w.id, f.s1, "حبة", 1_000, "1"); f.receipts.void(f.manager, a, "خطأ")
        val copy = f.receipts.copyAsDraft(f.keeper, a)
        assertEquals(copy, f.receipts.latestDraft(f.keeper)); assertEquals(1, f.receipts.get(copy).lines.size)
    }
    @Test fun reportServiceWorksForSingleReceiptExport() {
        val w = f.water(); val a = f.receive(w.id, f.s1, "كرتون", 2_000, "9")
        val r = f.receipts.get(a)
        val rep = Reports.receipts(listOf(r), r.occurredAt, r.occurredAt + 1)
        assertEquals("48 حبة", rep.sections.single().rows.single().total)
    }
}

class BackupCheckTest {
    private val magic = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1) + ByteArray(80)
    private fun facts(header: ByteArray = magic, integrity: String = "ok", version: Int = 2, tables: Set<String> = BackupCheck.REQUIRED_TABLES) =
        BackupFacts(header, integrity, version, tables, 5, 2, 4000)
    private fun reason(f: BackupFacts) = (BackupCheck.judge(f, 2) as BackupVerdict.Rejected).reason

    @Test fun acceptsGoodFileAndReportsCounts() {
        val v = BackupCheck.judge(facts(), 2) as BackupVerdict.Ok
        assertEquals(5, v.receipts); assertEquals(4000, v.items); assertFalse(v.olderSchema)
        assertTrue((BackupCheck.judge(facts(version = 1), 2) as BackupVerdict.Ok).olderSchema)
    }
    @Test fun rejectsForeignCorruptedAndNewerFiles() {
        assertTrue(reason(facts(header = ByteArray(100))).contains("ليس نسخة"))
        assertTrue(reason(facts(header = ByteArray(3))).contains("ليس نسخة"))
        assertTrue(reason(facts(integrity = "*** in database main ***")).contains("تالف"))
        assertTrue(reason(facts(tables = setOf("x"))).contains("لا يخص"))
        assertTrue(reason(facts(version = 3)).contains("أحدث"))
    }
}
