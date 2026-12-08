package makhzan.data

/** محرك الاختبار المحلي: libsqlite3 مباشرة عبر FFM. وفي Gradle يُستبدل بـ JdbcSqlite. */
fun openDb(path: String): ScriptDb = NativeSqlite(path)
