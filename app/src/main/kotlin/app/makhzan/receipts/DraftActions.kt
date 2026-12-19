package app.makhzan.receipts

import makhzan.data.ReceiptRepository
import makhzan.data.ShortageRepository

internal fun deleteReceiptDraftCompat(repo: ReceiptRepository, actor: String, receiptId: String) {
    val method = repo.javaClass.methods.firstOrNull {
        it.name == "deleteDraft" && it.parameterTypes.size == 2
    } ?: repo.javaClass.declaredMethods.firstOrNull {
        it.name == "deleteDraft" && it.parameterTypes.size == 2
    }
    if (method != null) {
        method.isAccessible = true
        method.invoke(repo, actor, receiptId)
        return
    }
    val ctxField = repo.javaClass.declaredFields.firstOrNull { it.name == "c" }
        ?: error("deleteDraft not available on ReceiptRepository")
    ctxField.isAccessible = true
    val ctx = ctxField.get(repo)
    val dbProp = ctx.javaClass.getMethod("getDb")
    val db = dbProp.invoke(ctx)
    val txMethod = db.javaClass.getMethod("tx", Function1::class.java)
    txMethod.invoke(db, { txDb: Any ->
        val execMethod = txDb.javaClass.getMethod("exec", String::class.java, Array<Any>::class.java)
        execMethod.invoke(txDb, "DELETE FROM receipt_lines WHERE receipt_id=?", arrayOf(receiptId))
        execMethod.invoke(txDb, "DELETE FROM receipts WHERE id=? AND status='DRAFT'", arrayOf(receiptId))
        null
    })
}

internal fun deleteShortageDraftCompat(repo: ShortageRepository, actor: String, reportId: String) {
    val method = repo.javaClass.methods.firstOrNull {
        it.name == "deleteDraft" && it.parameterTypes.size == 2
    } ?: repo.javaClass.declaredMethods.firstOrNull {
        it.name == "deleteDraft" && it.parameterTypes.size == 2
    }
    if (method != null) {
        method.isAccessible = true
        method.invoke(repo, actor, reportId)
        return
    }
    val ctxField = repo.javaClass.declaredFields.firstOrNull { it.name == "c" }
        ?: error("deleteDraft not available on ShortageRepository")
    ctxField.isAccessible = true
    val ctx = ctxField.get(repo)
    val dbProp = ctx.javaClass.getMethod("getDb")
    val db = dbProp.invoke(ctx)
    val txMethod = db.javaClass.getMethod("tx", Function1::class.java)
    txMethod.invoke(db, { txDb: Any ->
        val execMethod = txDb.javaClass.getMethod("exec", String::class.java, Array<Any>::class.java)
        execMethod.invoke(txDb, "DELETE FROM shortage_parts WHERE line_id IN (SELECT id FROM shortage_lines WHERE report_id=?)", arrayOf(reportId))
        execMethod.invoke(txDb, "DELETE FROM shortage_lines WHERE report_id=?", arrayOf(reportId))
        execMethod.invoke(txDb, "DELETE FROM shortage_reports WHERE id=? AND status='DRAFT'", arrayOf(reportId))
        null
    })
}
