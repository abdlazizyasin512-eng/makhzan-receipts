package makhzan.data

import makhzan.core.Action
import makhzan.core.Measure
import makhzan.core.Receipt
import makhzan.core.ReceiptLine
import makhzan.core.ReceiptStatus
import makhzan.core.ReceiptSummary

class ReceiptRepository(private val c: Context) {
    private val db = c.db
    private val catalog = CatalogRepository(c)
    private val suppliers = SupplierRepository(c)

    fun latestDraft(actor: String): String? {
        c.authorize(actor, Action.RECORD_RECEIPT)
        return db.queryOne("SELECT id FROM receipts WHERE status='DRAFT' ORDER BY occurred_at DESC LIMIT 1") { it.string(0) }
    }

    fun createDraft(actor: String, occurredAt: Long): Receipt = db.tx {
        c.authorize(actor, Action.RECORD_RECEIPT)
        val id = c.newId()
        val number = c.nextNumber("RCV")
        db.exec("INSERT INTO receipts(id,number,status,occurred_at,created_by) VALUES(?,?,?,?,?)",
            id, number, ReceiptStatus.DRAFT.name, occurredAt, actor)
        get(id)
    }

    fun setDate(actor: String, receiptId: String, occurredAt: Long) = db.tx {
        c.authorize(actor, Action.RECORD_RECEIPT)
        requireDraft(receiptId)
        db.exec("UPDATE receipts SET occurred_at=? WHERE id=?", occurredAt, receiptId)
    }

    fun addLine(
        actor: String, receiptId: String, itemId: String, supplierId: String?,
        unit: String, qtyMilli: Long, content: Measure?, invoiceNo: String?, note: String?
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
        val r = get(receiptId).void(c.user(actor), reason, now)
        db.exec("UPDATE receipts SET status='VOID',voided_at=?,voided_by=?,void_reason=? WHERE id=?", now, actor, reason.trim(), r.id)
        c.outbox("receipt", r.id, mapOf("status" to "VOID", "number" to r.number, "reason" to reason.trim(), "by" to actor))
    }

    fun copyAsDraft(actor: String, sourceReceiptId: String): Receipt = db.tx {
        c.authorize(actor, Action.RECORD_RECEIPT)
        val src = get(sourceReceiptId)
        val id = c.newId()
        val number = c.nextNumber("RCV")
        db.exec("INSERT INTO receipts(id,number,status,occurred_at,created_by) VALUES(?,?,?,?,?)",
            id, number, ReceiptStatus.DRAFT.name, c.clock(), actor)
        src.lines.forEach { l -> insert(id, l.copy(id = c.newId())) }
        get(id)
    }

    fun get(id: String): Receipt {
        val row = db.queryOne("SELECT id,number,status,occurred_at,posted_at,voided_at,void_reason FROM receipts WHERE id=?", id) {
            listOf(it.string(0), it.string(1), it.string(2), it.long(3), it.longOrNull(4), it.longOrNull(5), it.stringOrNull(6))
        } ?: error("NOT_FOUND")
        val lines = db.query(
            """SELECT l.id,l.item_id,l.item_code,l.item_name,l.item_temp,l.supplier_id,s.name,
                      l.unit,l.qty_milli,l.content_milli,l.content_unit,l.invoice_no,l.note
               FROM receipt_lines l JOIN suppliers s ON s.id=l.supplier_id
               WHERE l.receipt_id=? ORDER BY l.position""", id
        ) { r ->
            val content = r.longOrNull(9)?.let { m -> Measure(r.string(10), m, null) }
            ReceiptLine(r.string(0), r.string(1), r.string(2), r.string(3), r.bool(4), r.string(5), r.string(6),
                Measure(r.string(7), r.long(8), content), r.stringOrNull(11), r.stringOrNull(12))
        }
        return Receipt(row[0] as String, row[1] as String, ReceiptStatus.valueOf(row[2] as String),
            row[3] as Long, row[4] as Long?, row[5] as Long?, row[6] as String?, lines)
    }

    fun summaries(): List<ReceiptSummary> = db.query(
        """SELECT r.id,r.number,r.status,r.occurred_at,r.void_reason,
                  (SELECT COUNT(*) FROM receipt_lines l WHERE l.receipt_id=r.id),
                  (SELECT GROUP_CONCAT(DISTINCT s.name) FROM receipt_lines l JOIN suppliers s ON s.id=l.supplier_id WHERE l.receipt_id=r.id)
           FROM receipts r WHERE r.status!='DRAFT' ORDER BY r.occurred_at DESC"""
    ) { r ->
        val suppliers = r.stringOrNull(6)?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
        ReceiptSummary(r.string(0), r.string(1), ReceiptStatus.valueOf(r.string(2)), r.long(3), r.stringOrNull(4), r.int(5), suppliers)
    }

    fun invoiceUsedIn(supplierId: String, invoiceNo: String, excludeReceiptId: String): List<String> {
        val clean = invoiceNo.trim()
        if (clean.isEmpty()) return emptyList()
        return db.query(
            """SELECT DISTINCT r.number FROM receipt_lines l JOIN receipts r ON r.id=l.receipt_id
               WHERE l.supplier_id=? AND lower(trim(l.invoice_no))=lower(?) AND r.id<>? AND r.status<>'VOID'""",
            supplierId, clean, excludeReceiptId
        ) { it.string(0) }
    }

    private fun requireDraft(id: String) {
        val status = db.queryOne("SELECT status FROM receipts WHERE id=?", id) { it.string(0) } ?: error("NOT_FOUND")
        if (status != ReceiptStatus.DRAFT.name) error("RECEIPT_LOCKED")
    }

    private fun insert(receiptId: String, l: ReceiptLine) {
        val pos = db.queryOne("SELECT COALESCE(MAX(position),-1)+1 FROM receipt_lines WHERE receipt_id=?", receiptId) { it.int(0) } ?: 0
        db.exec(
            """INSERT INTO receipt_lines(id,receipt_id,position,item_id,item_code,item_name,item_temp,supplier_id,unit,qty_milli,content_milli,content_unit,invoice_no,note)
               VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            l.id, receiptId, pos, l.itemId, l.itemCode, l.itemName, l.temporary, l.supplierId,
            l.measure.unit, l.measure.qtyMilli, l.measure.content?.milli, l.measure.content?.unit, l.invoiceNo, l.note
        )
    }
}
