package makhzan.data

import makhzan.core.Action
import makhzan.core.Measure
import makhzan.core.ShortageLine
import makhzan.core.ShortageReport
import makhzan.core.ShortageStatus
import makhzan.core.ShortageSummary

class ShortageRepository(private val c: Context) {
    private val db = c.db
    private val catalog = CatalogRepository(c)

    fun latestDraft(actor: String): String? {
        c.authorize(actor, Action.RECORD_SHORTAGE)
        return db.queryOne("SELECT id FROM shortage_reports WHERE status='DRAFT' ORDER BY created_at DESC LIMIT 1") { it.string(0) }
    }

    fun create(actor: String, supplierId: String?): ShortageReport = db.tx {
        c.authorize(actor, Action.RECORD_SHORTAGE)
        val id = c.newId()
        val number = c.nextNumber("SHT")
        db.exec("INSERT INTO shortage_reports(id,number,status,supplier_id,created_at,created_by) VALUES(?,?,?,?,?,?)",
            id, number, ShortageStatus.DRAFT.name, supplierId, c.clock(), actor)
        get(id)
    }

    fun putLine(actor: String, reportId: String, itemId: String, remaining: List<Measure>, requested: Measure?, note: String?) = db.tx {
        c.authorize(actor, Action.RECORD_SHORTAGE)
        requireDraft(reportId)
        val item = catalog.get(itemId)
        val line = ShortageLine.create(c.newId(), item, remaining, requested, note)
        val existingId = db.queryOne("SELECT id FROM shortage_lines WHERE report_id=? AND item_id=?", reportId, itemId) { it.string(0) }
        val position = if (existingId != null) {
            db.exec("DELETE FROM shortage_parts WHERE line_id=?", existingId)
            db.queryOne("SELECT position FROM shortage_lines WHERE id=?", existingId) { it.int(0) } ?: 0
        } else {
            db.queryOne("SELECT COALESCE(MAX(position),-1)+1 FROM shortage_lines WHERE report_id=?", reportId) { it.int(0) } ?: 0
        }
        db.exec("DELETE FROM shortage_lines WHERE report_id=? AND item_id=?", reportId, itemId)
        db.exec("INSERT INTO shortage_lines VALUES(?,?,?,?,?,?,?,?)",
            line.id, reportId, position, itemId, line.itemCode, line.itemName, line.temporary, line.note)
        line.remaining.forEachIndexed { i, m -> part(line.id, "REMAINING", i, m) }
        line.requested?.let { part(line.id, "REQUESTED", 0, it) }
    }

    fun removeLine(actor: String, reportId: String, itemId: String) = db.tx {
        c.authorize(actor, Action.RECORD_SHORTAGE)
        requireDraft(reportId)
        delete(reportId, itemId)
    }

    fun deleteDraft(actor: String, reportId: String) = db.tx {
        c.authorize(actor, Action.RECORD_SHORTAGE)
        requireDraft(reportId)
        db.exec("DELETE FROM shortage_parts WHERE line_id IN (SELECT id FROM shortage_lines WHERE report_id=?)", reportId)
        db.exec("DELETE FROM shortage_lines WHERE report_id=?", reportId)
        db.exec("DELETE FROM shortage_reports WHERE id=? AND status='DRAFT'", reportId)
        c.outbox("shortage_report", reportId, mapOf("status" to "DELETED_DRAFT", "by" to actor))
    }

    fun submit(actor: String, reportId: String) = db.tx {
        val r = get(reportId).submit(c.user(actor))
        db.exec("UPDATE shortage_reports SET status='SUBMITTED',submitted_at=?,submitted_by=? WHERE id=?", c.clock(), actor, r.id)
        c.outbox("shortage_report", r.id, mapOf("number" to r.number, "supplier" to r.supplierId, "by" to actor,
            "lines" to r.lines.map { l -> mapOf("item" to l.itemId, "code" to l.itemCode, "name" to l.itemName, "note" to l.note,
                "remaining" to l.remaining.map(::json), "requested" to l.requested?.let(::json)) }))
    }

    fun get(id: String): ShortageReport {
        val head = db.queryOne("SELECT id,number,status,supplier_id,created_at,submitted_at FROM shortage_reports WHERE id=?", id) {
            listOf(it.string(0), it.string(1), it.string(2), it.stringOrNull(3), it.long(4), it.longOrNull(5))
        } ?: error("NOT_FOUND")
        val lines = db.query("SELECT id,item_id,item_code,item_name,item_temp,note FROM shortage_lines WHERE report_id=? ORDER BY position", id) { r ->
            val lid = r.string(0)
            val parts = db.query("SELECT kind,unit,qty_milli,content_milli,content_unit FROM shortage_parts WHERE line_id=? ORDER BY kind,seq", lid) { p ->
                Triple(p.string(0), Measure(p.string(1), p.long(2), p.longOrNull(3)?.let { m -> Measure(p.string(4), m, null) }), p.string(0))
            }
            ShortageLine(lid, r.string(1), r.string(2), r.string(3), r.bool(4),
                parts.filter { it.first == "REMAINING" }.map { it.second },
                parts.firstOrNull { it.first == "REQUESTED" }?.second, r.stringOrNull(5))
        }
        return ShortageReport(head[0] as String, head[1] as String, ShortageStatus.valueOf(head[2] as String),
            head[3] as String?, head[4] as Long, head[5] as Long?, lines)
    }

    fun summaries(): List<ShortageSummary> = db.query(
        """SELECT r.id,r.number,r.status,r.created_at,s.name,
                  (SELECT COUNT(*) FROM shortage_lines l WHERE l.report_id=r.id)
           FROM shortage_reports r LEFT JOIN suppliers s ON s.id=r.supplier_id
           WHERE r.status!='DRAFT' ORDER BY r.created_at DESC"""
    ) { ShortageSummary(it.string(0), it.string(1), ShortageStatus.valueOf(it.string(2)), it.long(3), it.stringOrNull(4), it.int(5)) }

    private fun requireDraft(id: String) {
        val status = db.queryOne("SELECT status FROM shortage_reports WHERE id=?", id) { it.string(0) } ?: error("NOT_FOUND")
        if (status != ShortageStatus.DRAFT.name) error("SHORTAGE_LOCKED")
    }

    private fun delete(reportId: String, itemId: String) {
        val lid = db.queryOne("SELECT id FROM shortage_lines WHERE report_id=? AND item_id=?", reportId, itemId) { it.string(0) } ?: return
        db.exec("DELETE FROM shortage_parts WHERE line_id=?", lid)
        db.exec("DELETE FROM shortage_lines WHERE id=?", lid)
    }

    private fun part(lineId: String, kind: String, seq: Int, m: Measure) =
        db.exec("INSERT INTO shortage_parts VALUES(?,?,?,?,?,?)", lineId, kind, seq, m.unit, m.qtyMilli, m.content?.milli)

    private fun json(m: Measure) = mapOf("unit" to m.unit, "qty" to m.qtyMilli, "content" to m.content?.milli, "contentUnit" to m.content?.unit)
}
