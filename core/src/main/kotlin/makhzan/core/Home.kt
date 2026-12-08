package makhzan.core

enum class HomeId(val title: String, val emoji: String, val requires: Action?, val color: Long, val wide: Boolean = false) {
    RECEIPT("تسجيل وارد جديد", "🚚", Action.RECORD_RECEIPT, Palette.GREEN),
    SHORTAGES("النواقص والمتبقي", "📝", Action.RECORD_SHORTAGE, Palette.BLUE),
    RECEIPT_REPORTS("تقارير الوارد", "📄", Action.EXPORT_REPORT, Palette.ORANGE),
    SEARCH("البحث عن صنف", "🔍", null, Palette.PURPLE),
    ITEMS("إدارة الأصناف", "📦", Action.IMPORT_CATALOG, Palette.INDIGO),
    SUPPLIERS("إدارة الموردين", "👥", Action.MANAGE_SUPPLIERS, Palette.TEAL),
    ARCHIVE("أرشيف العمليات", "🕘", null, Palette.OLIVE),
    BACKUP("النسخ الاحتياطي", "💾", Action.MANAGE_BACKUP, Palette.CYAN),
    USERS("المستخدمون", "🔑", Action.MANAGE_USERS, Palette.NAVY),
    SETTINGS("الإعدادات", "⚙", null, Palette.GRAY, wide = true),
}

/** available = false: الشاشة لم تُبنَ بعد، فيظهر الزر معطلاً بعبارة «قريباً». ما لا تسمح به الصلاحية لا يظهر أصلاً. */
data class HomeButton(val id: HomeId, val available: Boolean)

object HomeModel {
    fun buttons(session: Session, built: Set<HomeId>): List<HomeButton> =
        HomeId.values().filter { it.requires == null || session.can(it.requires) }.map { HomeButton(it, it in built) }
}
