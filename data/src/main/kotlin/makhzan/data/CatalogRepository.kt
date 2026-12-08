package makhzan.data

import makhzan.core.*

class CatalogRepository(private val c: Context) {
    private val db = c.db
    private val columns = "id,code,name,default_unit,category,is_temporary,is_active,merged_into_id,merged_at"

    fun all(): List<Item> = load("1=1")
    fun get(id: String): Item = load("id=?", id).singleOrNull() ?: throw RuleViolation("UNKNOWN_ITEM")

    /** بحث بالاسم أو بداية الرمز أو الباركود كاملاً. */
    fun search(text: String, limit: Int = 50): List<Item> {
        val name = Text.normalizeName(text)
        val code = Text.normalizeCode(text)
        if (name.isEmpty()) return emptyList()
        fun esc(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return load(
            """is_active=1 AND (name_norm LIKE ? ESCAPE '\' OR code LIKE ? ESCAPE '\'
               OR id IN (SELECT item_id FROM item_barcodes WHERE barcode=?))""",
            "%${esc(name)}%", "${esc(code)}%", code, limit = limit,
        )
    }

    fun addTemporary(actor: String, name: String, unit: String? = null, units: List<ItemUnit> = emptyList(), barcode: String? = null): Item = db.tx {
        c.authorize(actor, Action.ADD_TEMP_ITEM)
        if (units.any { it.name.isBlank() } || units.map { it.name }.toSet().size != units.size) throw RuleViolation("BAD_UNIT")
        val item = Item.temporary(c.newId(), c.deviceCode, c.nextSequence("temp").toInt(), name, unit)
            .copy(units = units, barcodes = setOfNotNull(barcode?.let(Text::normalizeCode)?.ifEmpty { null }))
        item.barcodes.forEach {
            if (db.query("SELECT 1 FROM item_barcodes WHERE barcode=?", it) { 1 }.isNotEmpty()) throw RuleViolation("BARCODE_IN_USE")
        }
        insert(item)
        item
    }

    fun merge(actor: String, tempId: String, targetId: String) = db.tx {
        val user = c.authorize(actor, Action.MERGE_ITEMS)
        val now = c.clock()
        val (temp, target) = Item.merge(get(tempId), get(targetId), user, now)
        db.exec("UPDATE items SET is_active=0,merged_into_id=?,merged_at=?,updated_at=? WHERE id=?", target.id, now, now, temp.id)
        db.exec("UPDATE item_barcodes SET item_id=? WHERE item_id=?", target.id, temp.id)
        db.exec("INSERT OR IGNORE INTO item_suppliers(item_id,supplier_id) SELECT ?,supplier_id FROM item_suppliers WHERE item_id=?", target.id, temp.id)
        update(target)
        history(temp.id, "merged_into", null, target.id, actor, null)
        c.outbox("item_merge", temp.id, mapOf("target" to target.id, "at" to now))
    }

    // ---- داخلي: يُستدعى ضمن معاملة ----
    internal fun insert(i: Item) {
        db.exec(
            """INSERT INTO items(id,code,name,name_norm,category,default_unit,is_temporary,is_active,updated_at)
               VALUES(?,?,?,?,?,?,?,?,?)""",
            i.id, i.code, i.name, Text.normalizeName(i.name), i.category, i.defaultUnit, i.isTemporary, i.isActive, c.clock(),
        )
        children(i)
        c.outbox("item", i.id, fields(i))
    }

    internal fun update(i: Item) {
        db.exec("UPDATE items SET name=?,name_norm=?,category=?,default_unit=?,is_active=?,updated_at=? WHERE id=?",
            i.name, Text.normalizeName(i.name), i.category, i.defaultUnit, i.isActive, c.clock(), i.id)
        children(i)
        c.outbox("item", i.id, fields(i))
    }

    internal fun history(item: String, field: String, old: String?, new: String?, by: String, batch: String?) = db.exec(
        "INSERT INTO item_history(item_id,field,old_value,new_value,changed_at,changed_by,import_batch_id) VALUES(?,?,?,?,?,?,?)",
        item, field, old, new, c.clock(), by, batch,
    )

    private fun children(i: Item) {
        i.units.forEach {
            db.exec("INSERT OR IGNORE INTO item_units(item_id,name) VALUES(?,?)", i.id, it.name)
            db.exec("UPDATE item_units SET content_milli=?,content_unit=? WHERE item_id=? AND name=?", it.content?.milli, it.content?.unit, i.id, it.name)
        }
        i.barcodes.forEach {
            db.exec("INSERT OR IGNORE INTO item_barcodes(barcode,item_id) VALUES(?,?)", it, i.id)
            if (db.query("SELECT item_id FROM item_barcodes WHERE barcode=?", it) { r -> r.s(0) }.single() != i.id)
                throw RuleViolation("BARCODE_IN_USE")
        }
    }

    private fun fields(i: Item) = mapOf(
        "code" to i.code, "name" to i.name, "category" to i.category, "unit" to i.defaultUnit,
        "temporary" to i.isTemporary, "active" to i.isActive,
        "units" to i.units.map { mapOf("name" to it.name, "content" to it.content?.milli, "contentUnit" to it.content?.unit) },
        "barcodes" to i.barcodes.sorted(),
    )

    private fun load(where: String, vararg args: Any?, limit: Int? = null): List<Item> {
        val sql = "FROM items WHERE $where ORDER BY name_norm,code" + (limit?.let { " LIMIT $it" } ?: "")
        val units = db.query("SELECT item_id,name,content_milli,content_unit FROM item_units WHERE item_id IN (SELECT id $sql)", *args) {
            it.s(0) to ItemUnit(it.s(1), it.num(2)?.let { m -> Content(m, it.s(3)) })
        }.groupBy({ it.first }, { it.second })
        val bars = db.query("SELECT item_id,barcode FROM item_barcodes WHERE item_id IN (SELECT id $sql)", *args) {
            it.s(0) to it.s(1)
        }.groupBy({ it.first }, { it.second })
        return db.query("SELECT $columns $sql", *args) {
            val id = it.s(0)
            Item(
                id = id, code = it.s(1), name = it.s(2), defaultUnit = it.str(3), category = it.str(4),
                isTemporary = it.b(5), isActive = it.b(6), mergedIntoId = it.str(7), mergedAt = it.num(8),
                units = units[id].orEmpty().sortedBy { u -> u.name }, barcodes = bars[id].orEmpty().toSet(),
            )
        }
    }
}
