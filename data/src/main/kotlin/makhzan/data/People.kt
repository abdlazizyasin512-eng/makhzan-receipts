package makhzan.data

import makhzan.core.*
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class UserInfo(val id: String, val name: String, val role: Role, val isActive: Boolean)

class UserRepository(private val c: Context) {
    private val db = c.db

    fun list(includeInactive: Boolean = false): List<UserInfo> =
        db.query("SELECT id,name,role,is_active FROM users" + (if (includeInactive) "" else " WHERE is_active=1") + " ORDER BY name,id") {
            UserInfo(it.s(0), it.s(1), Role.valueOf(it.s(2)), it.b(3))
        }

    fun info(id: String): UserInfo = list(true).firstOrNull { it.id == id } ?: throw RuleViolation("UNKNOWN_USER")

    fun resetPin(actor: String, userId: String, pin: String) = db.tx {
        c.authorize(actor, Action.MANAGE_USERS)
        info(userId)
        val p = clean(pin)
        if (!Regex("[0-9]{4,12}").matches(p)) throw RuleViolation("BAD_PIN")
        val salt = hex(ByteArray(16).also { SecureRandom().nextBytes(it) })
        db.exec("UPDATE users SET pin_hash=?,pin_salt=? WHERE id=?", hash(p, salt), salt, userId)
        c.outbox("user", userId, mapOf("pinReset" to true))
    }

    /** أول مدير فقط، على قاعدة بلا مستخدمين. */
    fun bootstrapManager(name: String, pin: String): String = db.tx {
        if (db.query("SELECT 1 FROM users LIMIT 1") { 1 }.isNotEmpty()) throw RuleViolation("ALREADY_INITIALIZED")
        insert(name, Role.MANAGER, pin)
    }

    fun create(actor: String, name: String, role: Role, pin: String): String = db.tx {
        c.authorize(actor, Action.MANAGE_USERS); insert(name, role, pin)
    }

    fun setActive(actor: String, userId: String, active: Boolean) = db.tx {
        c.authorize(actor, Action.MANAGE_USERS)
        val target = c.user(userId)
        if (!active && target.role == Role.MANAGER &&
            db.query("SELECT 1 FROM users WHERE role='MANAGER' AND is_active=1 AND id<>?", userId) { 1 }.isEmpty()
        ) throw RuleViolation("LAST_MANAGER")
        db.exec("UPDATE users SET is_active=? WHERE id=?", active, userId)
        c.outbox("user", userId, mapOf("active" to active))
    }

    fun verifyPin(userId: String, pin: String): Boolean =
        db.query("SELECT pin_hash,pin_salt FROM users WHERE id=? AND is_active=1", userId) {
            MessageDigest.isEqual(it.s(0).toByteArray(), hash(clean(pin), it.s(1)).toByteArray())
        }.singleOrNull() ?: false

    private fun insert(name: String, role: Role, pin: String): String {
        val norm = Text.normalizeName(name)
        if (norm.isEmpty()) throw RuleViolation("NAME_REQUIRED")
        if (list(true).any { Text.normalizeName(it.name) == norm }) throw RuleViolation("DUPLICATE_USER")
        val p = clean(pin)
        if (!Regex("[0-9]{4,12}").matches(p)) throw RuleViolation("BAD_PIN")
        val id = c.newId()
        val salt = hex(ByteArray(16).also { SecureRandom().nextBytes(it) })
        db.exec("INSERT INTO users(id,name,role,pin_hash,pin_salt) VALUES(?,?,?,?,?)",
            id, name.trim(), role.name, hash(p, salt), salt)
        c.outbox("user", id, mapOf("name" to name.trim(), "role" to role.name))
        return id
    }

    private fun clean(pin: String) = Text.asciiDigits(pin.trim())
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun hash(pin: String, salt: String) = hex(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt.toByteArray(), 120_000, 256)).encoded
    )
}

class SupplierRepository(private val c: Context) {
    companion object { const val UNSPECIFIED_ID = "unspecified"; const val UNSPECIFIED_NAME = "بدون مورد" }

    private val db = c.db

    fun create(actor: String, name: String): String = db.tx {
        c.authorize(actor, Action.MANAGE_SUPPLIERS)
        val norm = check(name, null)
        val id = c.newId()
        db.exec("INSERT INTO suppliers(id,name,name_norm) VALUES(?,?,?)", id, name.trim(), norm)
        c.outbox("supplier", id, mapOf("name" to name.trim()))
        id
    }

    fun rename(actor: String, id: String, name: String) = db.tx {
        c.authorize(actor, Action.MANAGE_SUPPLIERS)
        get(id)
        db.exec("UPDATE suppliers SET name=?,name_norm=? WHERE id=?", name.trim(), check(name, id), id)
        c.outbox("supplier", id, mapOf("name" to name.trim()))
    }

    fun setActive(actor: String, id: String, active: Boolean) = db.tx {
        c.authorize(actor, Action.MANAGE_SUPPLIERS)
        get(id)
        db.exec("UPDATE suppliers SET is_active=? WHERE id=?", active, id)
        c.outbox("supplier", id, mapOf("active" to active))
    }

    /** قائمة الموردين للشاشات. المورد النظامي «بدون مورد» لا يظهر فيها. */
    fun list(includeInactive: Boolean = false): List<Supplier> =
        db.query("SELECT id,name,is_active FROM suppliers WHERE id<>? " + (if (includeInactive) "" else "AND is_active=1 ") + "ORDER BY name_norm", UNSPECIFIED_ID) {
            Supplier(it.s(0), it.s(1), it.b(2))
        }

    /** يضمن وجود المورد النظامي لسندات لم يُحدَّد لها مورد. لا يحتاج صلاحية لأنه ليس مورداً حقيقياً. */
    internal fun ensureUnspecified(): String {
        db.exec("INSERT OR IGNORE INTO suppliers(id,name,name_norm) VALUES(?,?,?)", UNSPECIFIED_ID, UNSPECIFIED_NAME, Text.normalizeName(UNSPECIFIED_NAME))
        return UNSPECIFIED_ID
    }

    fun get(id: String): Supplier =
        db.query("SELECT name,is_active FROM suppliers WHERE id=?", id) { Supplier(id, it.s(0), it.b(1)) }
            .singleOrNull() ?: throw RuleViolation("UNKNOWN_SUPPLIER")

    private fun check(name: String, self: String?): String {
        val norm = Text.normalizeName(name)
        if (norm.isEmpty()) throw RuleViolation("NAME_REQUIRED")
        if (db.query("SELECT id FROM suppliers WHERE name_norm=?", norm) { it.s(0) }.any { it != self })
            throw RuleViolation("DUPLICATE_SUPPLIER")
        return norm
    }
}
