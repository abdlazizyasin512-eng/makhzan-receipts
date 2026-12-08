package makhzan.data

interface Row {
    fun str(i: Int): String?
    fun num(i: Int): Long?
}

/** منفذ قاعدة البيانات. على Android ينفذه محوّل SQLDelight، وفي الاختبارات محرك SQLite مباشرة. */
interface SqlDb {
    fun exec(sql: String, vararg args: Any?)
    fun <T> query(sql: String, vararg args: Any?, map: (Row) -> T): List<T>
    /** معاملة ذرية. الاستدعاء المتداخل ينضم للمعاملة القائمة. */
    fun <T> tx(block: () -> T): T
}

interface ScriptDb : SqlDb, AutoCloseable { fun script(sql: String) }

class SqlError(message: String) : RuntimeException(message)

fun Row.s(i: Int): String = str(i)!!
fun Row.l(i: Int): Long = num(i)!!
fun Row.b(i: Int): Boolean = num(i) == 1L
