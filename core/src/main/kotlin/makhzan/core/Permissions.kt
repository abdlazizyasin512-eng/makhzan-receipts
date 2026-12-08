package makhzan.core

enum class Role { MANAGER, STOREKEEPER }
data class User(val id: String, val role: Role, val isActive: Boolean = true)

enum class Action {
    RECORD_RECEIPT, RECORD_SHORTAGE, ADD_TEMP_ITEM, EXPORT_REPORT,
    VOID_RECEIPT, IMPORT_CATALOG, MERGE_ITEMS, MANAGE_USERS, MANAGE_SUPPLIERS, MANAGE_BACKUP,
}

object Permissions {
    private val storekeeper = setOf(Action.RECORD_RECEIPT, Action.RECORD_SHORTAGE, Action.ADD_TEMP_ITEM, Action.EXPORT_REPORT)

    fun can(user: User, a: Action) = user.isActive && (user.role == Role.MANAGER || a in storekeeper)

    fun require(user: User, a: Action) {
        if (!can(user, a)) throw RuleViolation("FORBIDDEN", "لا تملك صلاحية: $a")
    }
}
