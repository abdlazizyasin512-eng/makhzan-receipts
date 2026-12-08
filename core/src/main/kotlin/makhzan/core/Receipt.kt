package makhzan.core

data class ReceiptLine(
    val id: String, val itemId: String, val supplierId: String,
    // لقطة وقت التسجيل
    val itemCode: String, val itemName: String, val temporary: Boolean, val supplierName: String,
    val measure: Measure, val invoiceNo: String? = null, val note: String? = null,
) {
    companion object {
        fun create(
            id: String, item: Item, supplier: Supplier, unit: String, qtyMilli: Long,
            content: Content? = item.suggestedContent(unit), invoiceNo: String? = null, note: String? = null,
        ): ReceiptLine {
            item.requireUsable()
            if (!supplier.isActive) throw RuleViolation("SUPPLIER_INACTIVE")
            if (qtyMilli <= 0) throw RuleViolation("QTY_OUT_OF_RANGE")
            return ReceiptLine(
                id, item.id, supplier.id, item.code, item.name, item.isTemporary, supplier.name,
                Measure(unit.trim(), qtyMilli, content),
                invoiceNo?.let { Text.asciiDigits(it).trim() }?.ifEmpty { null }, note?.trim()?.ifEmpty { null },
            )
        }
    }
}

enum class ReceiptStatus { DRAFT, POSTED, VOIDED }

/** سند استلام: وثيقة لما وصل. لا يزيد رصيداً ولا ينقصه. */
data class Receipt(
    val id: String, val number: String, val occurredAt: Long, val lines: List<ReceiptLine> = emptyList(),
    val status: ReceiptStatus = ReceiptStatus.DRAFT, val voidReason: String? = null,
) {
    val supplierIds: Set<String> get() = lines.map { it.supplierId }.toSet()

    fun add(line: ReceiptLine): Receipt {
        requireStatus(ReceiptStatus.DRAFT)
        if (lines.any { it.id == line.id }) throw RuleViolation("DUPLICATE_LINE")
        return copy(lines = lines + line)
    }

    fun post(user: User, now: Long): Receipt {
        Permissions.require(user, Action.RECORD_RECEIPT)
        requireStatus(ReceiptStatus.DRAFT)
        if (lines.isEmpty()) throw RuleViolation("RECEIPT_EMPTY")
        if (occurredAt > now) throw RuleViolation("DATE_IN_FUTURE")
        return copy(status = ReceiptStatus.POSTED)
    }

    fun void(user: User, reason: String): Receipt {
        Permissions.require(user, Action.VOID_RECEIPT)
        requireStatus(ReceiptStatus.POSTED)
        if (reason.isBlank()) throw RuleViolation("REASON_REQUIRED")
        return copy(status = ReceiptStatus.VOIDED, voidReason = reason.trim())
    }

    private fun requireStatus(s: ReceiptStatus) {
        if (status != s) throw RuleViolation("WRONG_STATUS", "الحالة $status لا تسمح بالعملية")
    }
}
