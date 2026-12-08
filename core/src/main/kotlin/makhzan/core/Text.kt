package makhzan.core

object Text {
    fun asciiDigits(s: String): String = buildString {
        for (c in s) append(
            when (c) {
                in '٠'..'٩' -> '0' + (c - '٠')
                in '۰'..'۹' -> '0' + (c - '۰')
                else -> c
            }
        )
    }

    /** للبحث والمطابقة فقط، ولا يُعرض للمستخدم. */
    fun normalizeName(s: String): String = asciiDigits(s)
        .replace(Regex("[ً-ٰٟـ‎‏]"), "")
        .replace(Regex("[أإآٱ]"), "ا").replace('ى', 'ي').replace('ة', 'ه')
        .lowercase().trim().replace(Regex("\\s+"), " ")

    /** الأصفار البادئة جزء من الرمز ولا تُحذف. */
    fun normalizeCode(s: String): String =
        asciiDigits(s).replace(Regex("[\\s‎‏]"), "").uppercase()
}
