package makhzan.data

import makhzan.core.RuleViolation

/** n.sqm يرقّي من الإصدار n إلى n+1، وهو نفس ترقيم SQLDelight. */
data class Migration(val from: Int, val sql: String)

object Migrator {
    val FILES = 1..1

    fun bundled(): List<Migration> = FILES.map { n ->
        val s = Migrator::class.java.getResourceAsStream("/makhzan/db/$n.sqm") ?: error("ملف الترحيل $n مفقود")
        Migration(n, s.use { it.readBytes().toString(Charsets.UTF_8) })
    }

    fun version(db: SqlDb): Int = db.query("PRAGMA user_version") { it.l(0).toInt() }.single()

    /** backup تُستدعى قبل ترقية قاعدة فيها بيانات؛ فشلها يوقف الترقية. */
    fun migrate(db: ScriptDb, migrations: List<Migration> = bundled(), backup: (Int) -> Unit = {}) {
        db.script("PRAGMA foreign_keys=ON")
        db.script("PRAGMA recursive_triggers=ON")
        val current = version(db)
        val target = migrations.maxOf { it.from } + 1
        // نسخة أقدم من التطبيق لا تلمس قاعدة أحدث منها
        if (current > target) throw RuleViolation("DATABASE_NEWER_THAN_APP")
        if (current == target) return
        if (current > 0) backup(current)
        db.tx {
            migrations.sortedBy { it.from }.filter { it.from >= maxOf(current, 1) }.forEach { db.script(it.sql) }
            if (db.query("PRAGMA foreign_key_check") { 1 }.isNotEmpty()) throw RuleViolation("MIGRATION_BROKE_REFERENCES")
            db.script("PRAGMA user_version = $target")
        }
    }
}
