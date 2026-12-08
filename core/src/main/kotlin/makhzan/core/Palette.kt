package makhzan.core

import kotlin.math.pow

/** ألوان الواجهة (ARGB). كل لون خلفية يمر باختبار تباين WCAG مع الأبيض. */
object Palette {
    const val NAVY = 0xFF0B2E6F
    const val GREEN = 0xFF1B7F3B
    const val BLUE = 0xFF1565C0
    const val ORANGE = 0xFFB24500
    const val PURPLE = 0xFF6A1B9A
    const val INDIGO = 0xFF3949AB
    const val TEAL = 0xFF00796B
    const val OLIVE = 0xFF4A6B1F
    const val CYAN = 0xFF00697C
    const val GRAY = 0xFF455A64
    const val RED = 0xFFB3261E
    const val SURFACE = 0xFFF4F6FB
    const val TEXT = 0xFF14213D
    const val WHITE = 0xFFFFFFFF

    val buttons = listOf(GREEN, BLUE, ORANGE, PURPLE, INDIGO, TEAL, OLIVE, CYAN, GRAY, NAVY, RED)

    private fun channel(c: Long): Double { val v = c / 255.0; return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
    fun luminance(argb: Long): Double =
        0.2126 * channel((argb shr 16) and 0xFF) + 0.7152 * channel((argb shr 8) and 0xFF) + 0.0722 * channel(argb and 0xFF)
    fun contrast(a: Long, b: Long): Double {
        val (hi, lo) = luminance(a).let { x -> luminance(b).let { y -> maxOf(x, y) to minOf(x, y) } }
        return (hi + 0.05) / (lo + 0.05)
    }
}
