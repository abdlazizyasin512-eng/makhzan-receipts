package makhzan.data

import makhzan.core.*

/** الدخول بالرمز السري مع قفل مؤقت بعد محاولات خاطئة متكررة، محفوظ في القاعدة فلا يزول بإعادة تشغيل التطبيق. */
class AuthService(private val c: Context, private val users: UserRepository) {
    private val db = c.db

    fun needsSetup(): Boolean = db.query("SELECT 1 FROM users LIMIT 1") { 1 }.isEmpty()

    fun setup(name: String, pin: String, confirm: String): Session {
        if (name.isBlank()) throw RuleViolation("NAME_REQUIRED")
        checkNewPin(pin, confirm)
        val id = users.bootstrapManager(name, pin)
        return Session(id, name.trim(), Role.MANAGER)
    }

    /** المعطّلون لا يظهرون. */
    fun loginChoices(): List<UserInfo> = users.list()

    fun login(userId: String, pin: String): Session {
        // العداد يُحفظ داخل المعاملة، والرفض يُرمى بعد اكتمالها وإلا تراجعت المعاملة عن العداد
        val (session, remaining) = db.tx {
            val u = users.list().firstOrNull { it.id == userId } ?: throw RuleViolation("UNKNOWN_USER")
            val now = c.clock()
            val until = meta("lock:$userId")
            if (until > now) throw RuleViolation("LOCKED", ((until - now + 999) / 1000).toString())
            if (users.verifyPin(userId, pin)) {
                put("fails:$userId", 0); put("lock:$userId", 0)
                Session(u.id, u.name, u.role) to 0L
            } else {
                val fails = meta("fails:$userId") + 1
                if (fails >= MAX_FAILS) { put("fails:$userId", 0); put("lock:$userId", now + LOCK_MS) } else put("fails:$userId", fails)
                null to (MAX_FAILS - fails).coerceAtLeast(0)
            }
        }
        return session ?: throw WrongPin(remaining)
    }

    fun addUser(actor: String, name: String, role: Role, pin: String, confirm: String): String {
        checkNewPin(pin, confirm)
        return users.create(actor, name, role, pin)
    }

    fun resetPin(actor: String, userId: String, pin: String, confirm: String) {
        checkNewPin(pin, confirm)
        users.resetPin(actor, userId, pin)
        db.tx { put("fails:$userId", 0); put("lock:$userId", 0) }
    }

    private fun checkNewPin(pin: String, confirm: String) {
        val p = Text.asciiDigits(pin.trim())
        if (!Regex("[0-9]{4,12}").matches(p)) throw RuleViolation("BAD_PIN")
        if (p != Text.asciiDigits(confirm.trim())) throw RuleViolation("PIN_MISMATCH")
        if (p.all { it == p[0] } || "01234567890123456789".contains(p) || "98765432109876543210".contains(p)) throw RuleViolation("WEAK_PIN")
    }

    private fun meta(key: String): Long = db.query("SELECT value FROM app_meta WHERE key=?", key) { it.l(0) }.firstOrNull() ?: 0L
    private fun put(key: String, v: Long) = db.exec("INSERT OR REPLACE INTO app_meta(key,value) VALUES(?,?)", key, v)

    companion object { const val MAX_FAILS = 5; const val LOCK_MS = 60_000L }
}

/** رمز خاطئ. remaining = المحاولات قبل القفل. تُرمى بعد حفظ العداد. */
class WrongPin(val remaining: Long) : RuntimeException("WRONG_PIN")
