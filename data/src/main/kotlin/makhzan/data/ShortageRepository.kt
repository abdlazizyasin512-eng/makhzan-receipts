package makhzan.data

import makhzan.core.*

data class ShortageSummary(val id: String, val number: String, val createdAt: Long, val status: ShortageStatus, val supplierName: String?, val lines: Int)

data class SupplierItem(val item: Item, val line: ShortageLine?)

/** تقارير النواقص والمتبقي: ملاحظة مباشرة من الرف، مستقلة عن سندات الاستلام. */
class ShortageRepository(private val c: Context) {
    private val db = c.db
    private val catalog = CatalogRepository(c)

    fun create(actor: String, supplierId: String? = null): String = db.tx {
        c.authorize(actor, Action.RECORD_SHORTAGE)
        val supplier = supplierId?.let { SupplierRepository(c).get(it) }
        val id = c.newId()
        db.exec("INSERT INTO shortage_reports(id,number,supplier_id,supplier_name_snap,created_at,created_by) VALUES(?,?,?,?,?,?)",
            id, "${c.deviceCode}-N${c.nextSequence("shortage")}", supplierId, supplier?.name, c.clock(), actor)
        id
    }

    /** يُحفظ فوراً. إعادة تسجيل الصنف في المسودة تستبدل سطره. */
    fun putLine(
        actor: String, reportId: String, itemId: String, remaining: List<Measure>,
        requested: Measure? = null, note: String? = null,
    ) = db.tx {
        c.authorize(actor, Action.RECORD_SHORTAGE)
        requireDraft(reportId)
        val line = ShortageLine.create(c.newId(), catalog.get(itemId), remaining, requested, note)
        val position = db.query("SELECT position FROM shortage_lines WHERE report_id=? AND item_id=?", reportId, itemId) { it.num(0)!! }
            .singleOrNull()
            ?: db.query("SELECT coalesce(max(position),0)+1 FROM shortage_lines WHERE report_id=?", reportId) { it.num(0)!! }.single()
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

    fun deleteDraft(actor: String, reportId: String) = db.tx {
        c.authorize(actor, Action.RECORD_SHORTAGE)
        requireDraft(reportId)
        db.exec("DELETE FROM shortage_parts WHERE line_id IN (SELECT id FROM shortage_lines WHERE report_id=?)", reportId)
        db.exec("DELETE FROM shortage_lines WHERE report_id=?", reportId)
        db.exec("DELETE FROM shortage_reports WHERE id=? AND status='DRAFT'", reportId)
        c.outbox("shortage_report", reportId, mapOf("status" to "DELETED_DRAFT", "by" to actor))
    }



    }

    fun submit(actor: String, reportId: String) = db.tx {
        val r = get(reportId).submit(c.user(actor))
        db.exec("UPDATE shortage_reports SET status='SUBMITTED',submitted_at=?,submitted_by=? WHERE id=?", c.clock(), actor, r.id)
        c.outbox("shortage_report", r.id, mapOf("number" to r.number, "supplier" to r.supplierId, "by" to actor,
            "lines" to r.lines.map { l -> mapOf("item" to l.itemId, "code" to l.itemCode, "name" to l.itemName, "note" to l.note,
                "remaining" to l.remaining.map(::json), "requested" to l.requested?.let(::json)) }))
    }

    fun summaries(limit: Int = 300): List<ShortageSummary> = db.query(
        """SELECT r.id,r.number,r.created_at,r.status,r.supplier_name_snap,(SELECT count(*) FROM shortage_lines l WHERE l.report_id=r.id)
           FROM shortage_reports r ORDER BY r.created_at DESC,r.rowid DESC LIMIT ?""", limit.toLong()
    ) { ShortageSummary(it.s(0), it.s(1), it.num(2)!!, ShortageStatus.valueOf(it.s(3)), it.str(4), it.num(5)!!.toInt()) }

    fun latestDraft(actor: String): String? = db.query(
        "SELECT id FROM shortage_reports WHERE status='DRAFT' AND created_by=? ORDER BY created_at DESC,rowid DESC LIMIT 1", actor) { it.s(0) }.singleOrNull()


    /** أصناف المورد (مما ورد منه أو سُجل له سابقاً) مع سطرها في هذا التقرير إن وجد. */
    fun supplierItems(reportId: String): List<SupplierItem> {
        val report = get(reportId)
        val supplier = report.supplierId ?: return emptyList()
        val lines = report.lines.associateBy { it.itemId }
        return db.query(
            """SELECT DISTINCT i.id FROM item_suppliers s
               JOIN items x ON x.id=s.item_id JOIN items i ON i.id=coalesce(x.merged_into_id,x.id)
               WHERE s.supplier_id=? AND i.is_active=1 ORDER BY i.name_norm,i.code""", supplier
        ) { it.s(0) }.map { SupplierItem(catalog.get(it), lines[it]) }
    }

    fun get(id: String): ShortageReport {
        val parts = db.query(
            """SELECT p.line_id,p.role,p.unit_name,p.qty_milli,p.content_milli,p.content_unit
               FROM shortage_parts p JOIN shortage_lines l ON l.id=p.line_id WHERE l.report_id=? ORDER BY p.position""", id
        ) { Triple(it.s(0), it.s(1), it.measure(2)) }.groupBy { it.first }
        val lines = db.query(
            "SELECT id,item_id,item_code_snap,item_name_snap,temporary_snap,note FROM shortage_lines WHERE report_id=? ORDER BY position", id
        ) {
            val mine = parts[it.s(0)].orEmpty()
            ShortageLine(it.s(0), it.s(1), it.s(2), it.s(3), it.b(4),
                mine.filter { p -> p.second == "REMAINING" }.map { p -> p.third },
                mine.firstOrNull { p -> p.second == "REQUESTED" }?.third, it.str(5))
        }
        return db.query("SELECT number,created_at,supplier_id,supplier_name_snap,status FROM shortage_reports WHERE id=?", id) {
            ShortageReport(id, it.s(0), it.num(1)!!, it.str(2), it.str(3), lines, ShortageStatus.valueOf(it.s(4)))
        }.singleOrNull() ?: throw RuleViolation("UNKNOWN_REPORT")
    }

    private fun json(m: Measure) = mapOf("unit" to m.unit, "qty" to m.qtyMilli, "content" to m.content?.milli, "contentUnit" to m.content?.unit)

    private fun part(line: String, role: String, position: Int, m: Measure) = db.exec(
        "INSERT INTO shortage_parts VALUES(?,?,?,?,?,?,?,?)",
        line, role, position, m.unit, m.qtyMilli, m.content?.milli, m.content?.unit, m.totalMilli)

    private fun delete(reportId: String, itemId: String) {
        db.exec("DELETE FROM shortage_parts WHERE line_id IN (SELECT id FROM shortage_lines WHERE report_id=? AND item_id=?)", reportId, itemId)
        db.exec("DELETE FROM shortage_lines WHERE report_id=? AND item_id=?", reportId, itemId)
    }

    private fun requireDraft(id: String) {
        if (get(id).status != ShortageStatus.DRAFT) throw RuleViolation("WRONG_STATUS")
    }
}
