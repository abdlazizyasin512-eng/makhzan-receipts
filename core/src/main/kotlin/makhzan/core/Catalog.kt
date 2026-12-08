package makhzan.core

/** عبوة معروفة للصنف: تُقترح عند التسجيل ويمكن للمستلم تغيير محتواها. */
data class ItemUnit(val name: String, val content: Content? = null)

data class Item(
    val id: String, val code: String, val name: String, val defaultUnit: String? = null,
    val units: List<ItemUnit> = emptyList(), val barcodes: Set<String> = emptySet(), val category: String? = null,
    val isTemporary: Boolean = false, val isActive: Boolean = true,
    val mergedIntoId: String? = null, val mergedAt: Long? = null,
) {
    fun suggestedContent(unit: String): Content? = units.firstOrNull { it.name == unit }?.content

    fun requireUsable() {
        if (mergedIntoId != null) throw RuleViolation("ITEM_MERGED")
        if (!isActive) throw RuleViolation("ITEM_INACTIVE")
    }

    companion object {
        fun temporary(id: String, deviceCode: String, seq: Int, name: String, unit: String? = null): Item {
            if (name.isBlank()) throw RuleViolation("NAME_REQUIRED")
            return Item(id, "TMP-$deviceCode-$seq", name.trim(), unit?.trim()?.ifEmpty { null }, isTemporary = true)
        }

        /** يغلق المؤقت ويربطه بالرسمي. السجلات القديمة تبقى كما كُتبت. */
        fun merge(temp: Item, target: Item, user: User, now: Long): Pair<Item, Item> {
            Permissions.require(user, Action.MERGE_ITEMS)
            if (!temp.isTemporary || temp.mergedIntoId != null) throw RuleViolation("SOURCE_NOT_TEMPORARY")
            if (target.id == temp.id || target.isTemporary || !target.isActive) throw RuleViolation("INVALID_MERGE_TARGET")
            val newUnits = temp.units.filter { u -> target.units.none { it.name == u.name } }
            return temp.copy(isActive = false, mergedIntoId = target.id, mergedAt = now, barcodes = emptySet()) to
                target.copy(barcodes = target.barcodes + temp.barcodes, units = target.units + newUnits)
        }
    }
}

data class Supplier(val id: String, val name: String, val isActive: Boolean = true)
