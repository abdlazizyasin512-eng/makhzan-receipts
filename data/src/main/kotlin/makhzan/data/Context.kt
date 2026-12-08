package makhzan.data

import makhzan.core.*
import java.util.UUID

/** ما تشترك فيه المستودعات. الصلاحية تُقرأ من القاعدة، لا مما يرسله المستدعي. */
class Context(
    val db: SqlDb,
    val deviceCode: String,
    val clock: () -> Long = System::currentTimeMillis,
    val newId: () -> String = { UUID.randomUUID().toString() },
) {
    init { require(Regex("[A-Z0-9]{1,8}").matches(deviceCode)) }

    fun user(id: String): User = db.query("SELECT role,is_active FROM users WHERE id=?", id) {
        User(id, Role.valueOf(it.s(0)), it.b(1))
    }.singleOrNull() ?: throw RuleViolation("UNKNOWN_USER")

    fun authorize(userId: String, a: Action): User = user(userId).also { Permissions.require(it, a) }

    fun nextSequence(key: String): Long = db.tx {
        db.exec("INSERT OR IGNORE INTO app_meta(key,value) VALUES(?,0)", key)
        db.exec("UPDATE app_meta SET value=value+1 WHERE key=?", key)
        db.query("SELECT value FROM app_meta WHERE key=?", key) { it.l(0) }.single()
    }

    /** يُستدعى داخل معاملة التغيير نفسها. */
    fun outbox(entity: String, entityId: String, fields: Map<String, Any?>) = db.exec(
        "INSERT INTO outbox(op_id,entity,entity_id,payload,created_at) VALUES(?,?,?,?,?)",
        newId(), entity, entityId, json(fields), clock(),
    )

    private fun json(v: Any?): String = when (v) {
        null -> "null"
        is Number, is Boolean -> v.toString()
        is Map<*, *> -> v.entries.joinToString(",", "{", "}") { json(it.key.toString()) + ":" + json(it.value) }
        is Iterable<*> -> v.joinToString(",", "[", "]") { json(it) }
        else -> buildString {
            append('"')
            for (c in v.toString()) when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
            append('"')
        }
    }
}
