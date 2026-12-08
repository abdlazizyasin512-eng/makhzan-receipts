// لم يُترجم في بيئة التطوير الحالية (مكتبة SQLDelight غير متوفرة فيها).
// على Android: فعّل foreign_keys و recursive_triggers عند فتح الاتصال (AndroidSqliteDriver.Callback)،
// وانسخ ملف القاعدة احتياطياً قبل إنشاء المشغّل إذا كان إصداره أقدم.
package makhzan.data

import app.cash.sqldelight.TransacterImpl
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement

class SqlDelightDb(private val driver: SqlDriver) : SqlDb {
    private val transacter = object : TransacterImpl(driver) {}

    override fun exec(sql: String, vararg args: Any?) {
        driver.execute(null, sql, args.size) { bind(args) }.value
    }

    override fun <T> query(sql: String, vararg args: Any?, map: (Row) -> T): List<T> =
        driver.executeQuery(null, sql, { cursor ->
            val out = mutableListOf<T>()
            while (cursor.next().value) out += map(CursorRow(cursor))
            QueryResult.Value(out.toList())
        }, args.size) { bind(args) }.value

    override fun <T> tx(block: () -> T): T = transacter.transactionWithResult { block() }

    private fun SqlPreparedStatement.bind(args: Array<out Any?>) = args.forEachIndexed { i, a ->
        when (a) {
            null -> bindString(i, null)
            is String -> bindString(i, a)
            is Long -> bindLong(i, a)
            is Int -> bindLong(i, a.toLong())
            is Boolean -> bindLong(i, if (a) 1L else 0L)
            else -> error("نوع غير مدعوم")
        }
    }

    private class CursorRow(private val c: SqlCursor) : Row {
        override fun str(i: Int) = c.getString(i)
        override fun num(i: Int) = c.getLong(i)
    }
}
