package makhzan.data

import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.SQLException

fun openDb(path: String): ScriptDb = JdbcSqlite(path)

/** يقسم سكربت SQL إلى عبارات. جسم المشغّل ينتهي بسطر END;. لا يدعم فواصل داخل نصوص. */
fun splitStatements(script: String): List<String> {
    val out = mutableListOf<String>(); val cur = StringBuilder()
    fun flush() { if (cur.isNotBlank()) out += cur.toString().trim().removeSuffix(";"); cur.setLength(0) }
    for (raw in script.lines()) {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("--")) continue
        cur.append(line).append('\n')
        val trigger = cur.trimStart().startsWith("CREATE TRIGGER", ignoreCase = true)
        if (if (trigger) line.endsWith("END;", ignoreCase = true) else line.endsWith(";")) flush()
    }
    flush()
    return out
}

/** مشغّل اختبار عبر JDBC (sqlite-jdbc). */
class JdbcSqlite(path: String) : ScriptDb {
    private val conn: Connection = DriverManager.getConnection("jdbc:sqlite:$path")
    private var depth = 0

    private inline fun <T> wrapSql(block: () -> T): T = try {
        block()
    } catch (e: SQLException) {
        throw SqlError(e.message ?: "SQLite error")
    }

    override fun script(sql: String) = wrapSql {
        splitStatements(sql).forEach { s -> conn.createStatement().use { it.execute(s) } }
    }

    private fun prepared(sql: String, args: Array<out Any?>): PreparedStatement = conn.prepareStatement(sql).also { st ->
        args.forEachIndexed { i, a ->
            when (a) {
                null -> st.setObject(i + 1, null)
                is String -> st.setString(i + 1, a)
                is Boolean -> st.setLong(i + 1, if (a) 1 else 0)
                is Number -> st.setLong(i + 1, a.toLong())
                else -> error("نوع غير مدعوم")
            }
        }
    }

    override fun exec(sql: String, vararg args: Any?): Unit = wrapSql { prepared(sql, args).use { it.execute(); Unit } }

    override fun <T> query(sql: String, vararg args: Any?, map: (Row) -> T): List<T> = wrapSql {
        prepared(sql, args).use { st ->
            st.executeQuery().use { rs ->
                val out = mutableListOf<T>()
                while (rs.next()) out += map(object : Row {
                    override fun str(i: Int): String? = rs.getString(i + 1)
                    override fun num(i: Int): Long? = rs.getLong(i + 1).takeUnless { rs.wasNull() }
                })
                out
            }
        }
    }

    override fun <T> tx(block: () -> T): T {
        if (depth > 0) return block()
        script("BEGIN IMMEDIATE")
        depth++
        var ok = false
        try { return block().also { script("COMMIT"); ok = true } }
        finally { depth--; if (!ok) runCatching { script("ROLLBACK") } }
    }

    override fun close() = wrapSql { conn.close() }
}
