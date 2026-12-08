package makhzan.core

/** المستخدم الحالي بعد الدخول. الصلاحية تُعاد قراءتها من القاعدة عند كل عملية، فلا يعتمد عليها وحدها. */
data class Session(val userId: String, val name: String, val role: Role) {
    fun can(a: Action) = Permissions.can(User(userId, role), a)
    val roleLabel: String get() = if (role == Role.MANAGER) "المدير" else "مسؤول المخزن"
}
