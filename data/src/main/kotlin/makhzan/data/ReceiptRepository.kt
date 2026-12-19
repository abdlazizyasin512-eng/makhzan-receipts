package makhzan.data

import makhzan.core.*

internal fun Row.measure(at: Int): Measure =
    Measure(s(at), num(at + 1)!!, num(at + 2)?.let { Content(it, s(at + 3)) })

data class ReceiptSummary(val id: String, val number: String, val occurredAt: Long, val status: ReceiptStatus, val lines: Int, val suppliers: List<String>, val voidReason: String?)

class ReceiptRepository(private val c: Context) {
    private val db = c.db
    private val catalog = CatalogRepository(c)
    private val suppliers = SupplierRepository(c)

    fun createDraft(actor: String, occurredAt: Long = c.clock()): String = db.tx {
        c.authorize(actor, Action.RECORD_RECEIPT)
        val id = c.newId()
        db.exec("INSERT INTO receipts(id,number,occurred_at,created_at,created_by) VALUES(?,?,?,?,?)",
            id, "${c.deviceCode}-${c.nextSequence("receipt")}", occurredAt, c.clock(), actor)
        id
    }

    fun setDate(actor: String, receiptId: String, occurredAt: Long) = db.tx {
        c.authorize(actor, Action.RECORD_RECEIPT)
        requireDraft(receiptId)
        db.exec("UPDATE receipts SET occurred_at=? WHERE id=?", occurredAt, receiptId)
    }

    /** content: يُمرر ما في العبوة فعلاً. القيمة الافتراضية من القائمة إن وجدت. */
    fun addLine(
        actor: String, receiptId: String, itemId: String, supplierId: String?, unit: String, qtyMilli: Long,
        content: Content? = catalog.get(itemId).suggestedContent(unit), invoiceNo: String? = null, note: String? = null,
    ): ReceiptLine = db.tx {
        c.authorize(actor, Action.RECORD_RECEIPT)
        requireDraft(receiptId)
        val l = ReceiptLine.create(c.newId(), catalog.get(itemId), suppliers.get(supplierId ?: suppliers.ensureUnspecified()), unit, qtyMilli, content, invoiceNo, note)
        insert(receiptId, l)
        l
    }

    fun removeLine(actor: String, receiptId: String, lineId: String) = db.tx {
        c.authorize(actor, Action.RECORD_RECEIPT)
        requireDraft(receiptId)
        db.exec("DELETE FROM receipt_lines WHERE id=? AND receipt_id=?", lineId, receiptId)
    }

    fun deleteDraft(actor: String, receiptId: String) = db.tx {
        c.authorize(actor, Action.RECORD_RECEIPT)
        requireDraft(receiptId)
        db.exec("DELETE FROM receipt_lines WHERE receipt_id=?", receiptId)
        db.exec("DELETE FROM receipts WHERE id=? AND status='DRAFT'", receiptId)
        c.outbox("receipt", receiptId, mapOf("status" to "DELETED_DRAFT", "by" to actor))
    }

    fun deleteDraft(actor: String, receiptId: String) = db.tx {
        c.authorize(actor, Action.RECORD_RECEIPT)
        requireDraft(receiptId)
        db.exec("DELETE FROM receipt_lines WHERE receipt_id=?", receiptId)
        db.exec("DELETE FROM receipts WHERE id=? AND status='DRAFT'", receiptId)
        c.outbox("receipt", receiptId, mapOf("status" to "DELETED_DRAFT", "by" to actor))
    }



    fun post(actor: String, receiptId: String) = db.tx {
        val now = c.clock()
        val r = get(receiptId).post(c.user(actor), now)
        db.exec("UPDATE receipts SET status='POSTED',posted_at=?,posted_by=? WHERE id=?", now, actor, r.id)
        c.outbox("receipt", r.id, mapOf("status" to "POSTED", "number" to r.number, "occurredAt" to r.occurredAt, "by" to actor,
            "lines" to r.lines.map { mapOf("id" to it.id, "item" to it.itemId, "code" to it.itemCode, "name" to it.itemName,
                "supplier" to it.supplierId, "unit" to it.measure.unit, "qty" to it.measure.qtyMilli,
                "content" to it.measure.content?.milli, "contentUnit" to it.measure.content?.unit,
                "invoice" to it.invoiceNo, "note" to it.note) }))
    }

    fun void(actor: String, receiptId: String, reason: String) = db.tx {
        val now = c.clock()
        val r = get(receiptId).void(c.user(actor), reason)
        db.exec("UPDATE receipts SET status='VOIDED',voided_at=?,voided_by=?,void_reason=? WHERE id=?", now, actor, r.voidReason, r.id)
        c.outbox("receipt", r.id, mapOf("status" to "VOIDED", "reason" to r.voidReason, "at" to now, "by" to actor))
    }

    /** لتصحيح سند ملغى دون إعادة كتابته: مسودة جديدة بنفس الأسطر. */
    fun copyAsDraft(actor: String, receiptId: String): String = db.tx {
        val source = get(receiptId)
        val id = createDraft(actor, source.occurredAt)
        source.lines.forEach { insert(id, it.copy(id = c.newId())) }
        id
    }

    /** أرقام السندات المرحلة التي سبق فيها رقم فاتورة هذا المورد، للتنبيه من التسجيل المكرر. */
    fun invoiceUsedIn(supplierId: String, invoiceNo: String, excludingReceipt: String): List<String> = db.query(
        """SELECT DISTINCT r.number FROM receipt_lines l JOIN receipts r ON r.id=l.receipt_id
           WHERE l.supplier_id=? AND l.invoice_no=? AND r.status='POSTED' AND r.id<>? ORDER BY r.number""",
        supplierId, Text.asciiDigits(invoiceNo).trim(), excludingReceipt,
    ) { it.s(0) }

    /** آخر مسودة لهذا المستخدم، ليكمل منها بعد إغلاق التطبيق. */
    fun latestDraft(actor: String): String? = db.query(
        "SELECT id FROM receipts WHERE status='DRAFT' AND created_by=? ORDER BY created_at DESC,rowid DESC LIMIT 1", actor) { it.s(0) }.singleOrNull()


    /** الأحدث أولاً، كل الحالات. للأرشيف فقط. */
    fun summaries(limit: Int = 300): List<ReceiptSummary> {
        val names = db.query("SELECT DISTINCT receipt_id,supplier_name_snap FROM receipt_lines ORDER BY supplier_name_snap") { it.s(0) to it.s(1) }
            .groupBy({ it.first }, { it.second })
        return db.query(
            """SELECT r.id,r.number,r.occurred_at,r.status,r.void_reason,(SELECT count(*) FROM receipt_lines l WHERE l.receipt_id=r.id)
               FROM receipts r ORDER BY r.occurred_at DESC,r.created_at DESC,r.rowid DESC LIMIT ?""", limit.toLong()
        ) { ReceiptSummary(it.s(0), it.s(1), it.num(2)!!, ReceiptStatus.valueOf(it.s(3)), it.num(5)!!.toInt(), names[it.s(0)].orEmpty(), it.str(4)) }
    }

    fun between(from: Long, until: Long): List<Receipt> =
        db.query("SELECT id FROM receipts WHERE occurred_at>=? AND occurred_at<? ORDER BY occurred_at,number", from, until) { it.s(0) }
            .map(::get)

    fun get(id: String): Receipt {
        val lines = db.query(
            """SELECT id,item_id,supplier_id,item_code_snap,item_name_snap,temporary_snap,supplier_name_snap,
               unit_name,qty_milli,content_milli,content_unit,invoice_no,note FROM receipt_lines WHERE receipt_id=? ORDER BY rowid""", id
        ) { ReceiptLine(it.s(0), it.s(1), it.s(2), it.s(3), it.s(4), it.b(5), it.s(6), it.measure(7), it.str(11), it.str(12)) }
        return db.query("SELECT number,occurred_at,status,void_reason FROM receipts WHERE id=?", id) {
            Receipt(id, it.s(0), it.num(1)!!, lines, ReceiptStatus.valueOf(it.s(2)), it.str(3))
        }.singleOrNull() ?: throw RuleViolation("UNKNOWN_RECEIPT")
    }

    private fun insert(receiptId: String, l: ReceiptLine) = db.exec(
        "INSERT INTO receipt_lines VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        l.id, receiptId, l.itemId, l.supplierId, l.itemCode, l.itemName, l.temporary, l.supplierName,
        l.measure.unit, l.measure.qtyMilli, l.measure.content?.milli, l.measure.content?.unit, l.measure.totalMilli,
        l.invoiceNo, l.note,
    )

    private fun requireDraft(id: String) {
        if (get(id).status != ReceiptStatus.DRAFT) throw RuleViolation("WRONG_STATUS")
    }
}
