package makhzan.core

/** سطر نواقص: ما شوهد من المتبقي (ولو صفراً) وما يُطلب. remaining فارغة = لم يُذكر المتبقي. */
data class ShortageLine(
    val id: String, val itemId: String, val itemCode: String, val itemName: String, val temporary: Boolean,
    val remaining: List<Measure> = emptyList(), val requested: Measure? = null, val note: String? = null,
) {
    companion object {
        fun create(id: String, item: Item, remaining: List<Measure>, requested: Measure? = null, note: String? = null): ShortageLine {
            item.requireUsable()
            if (remaining.map { it.unit }.toSet().size != remaining.size) throw RuleViolation("DUPLICATE_UNIT")
            if (requested != null && requested.qtyMilli == 0L) throw RuleViolation("BAD_REQUESTED_QTY")
            Shortages.total(remaining)
            return ShortageLine(id, item.id, item.code, item.name, item.isTemporary, remaining, requested, note?.trim()?.ifEmpty { null })
        }
    }
}

object Shortages {
    /**
     * المتبقي داخل السطر الواحد بوحدة واحدة، مثل: 2 كرتون × 24 حبة + 5 حبة = 53 حبة.
     * الجزء بلا محتوى يُحسب بوحدته نفسها. null إذا اختلفت الوحدات فلا يمكن جمعها.
     * لا جمع بين الأسطر أو التقارير.
     */
    fun total(parts: List<Measure>): Content? {
        if (parts.isEmpty()) return null
        val units = parts.map { it.content?.unit ?: it.unit }.toSet()
        val unit = units.singleOrNull() ?: return null
        var sum = 0L
        for (p in parts) sum = Math.addExact(sum, p.totalMilli ?: p.qtyMilli)
        return Content(sum, unit)
    }

    /** يُعرض الإجمالي فقط إذا أضاف معلومة: وُجد محتوى للتحويل أو أكثر من جزء. */
    fun displayTotal(parts: List<Measure>): Content? =
        total(parts)?.takeIf { parts.size > 1 || parts.any { it.content != null } }
}

enum class ShortageStatus { DRAFT, SUBMITTED }

data class ShortageReport(
    val id: String, val number: String, val createdAt: Long,
    val supplierId: String? = null, val supplierName: String? = null,
    val lines: List<ShortageLine> = emptyList(), val status: ShortageStatus = ShortageStatus.DRAFT,
) {
    /** سطر واحد لكل صنف: إعادة التسجيل تستبدل السابق في مكانه. */
    fun put(line: ShortageLine): ShortageReport {
        requireDraft()
        val i = lines.indexOfFirst { it.itemId == line.itemId }
        return copy(lines = if (i < 0) lines + line else lines.toMutableList().also { it[i] = line })
    }

    fun submit(user: User): ShortageReport {
        Permissions.require(user, Action.RECORD_SHORTAGE)
        requireDraft()
        if (lines.isEmpty()) throw RuleViolation("REPORT_EMPTY")
        return copy(status = ShortageStatus.SUBMITTED)
    }

    private fun requireDraft() { if (status != ShortageStatus.DRAFT) throw RuleViolation("WRONG_STATUS") }
}
