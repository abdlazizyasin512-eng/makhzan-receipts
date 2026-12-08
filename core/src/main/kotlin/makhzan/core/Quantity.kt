package makhzan.core

import java.math.BigDecimal

class RuleViolation(val code: String, message: String = code) : IllegalArgumentException(message)

/** الكميات أعداد صحيحة بأجزاء الألف (1.5 = 1500). لا Float ولا Double. */
object Qty {
    const val SCALE = 1000L
    const val MAX = 1_000_000_000L   // مليون، ويمنع تجاوز Long عند الضرب

    fun parse(text: String): Long {
        val s = Text.asciiDigits(text.trim()).replace('٫', '.')
        // الفاصلة "," مرفوضة عمداً: قد تعني آلافاً أو عشرية
        if (!Regex("""\d{1,12}(\.\d+)?""").matches(s)) throw RuleViolation("BAD_NUMBER", "رقم غير صالح: $text")
        return try {
            BigDecimal(s).movePointRight(3).longValueExact()
        } catch (e: ArithmeticException) {
            throw RuleViolation("TOO_PRECISE", "أكثر من 3 خانات عشرية: $text")
        }
    }

    fun format(milli: Long): String = BigDecimal.valueOf(milli, 3).stripTrailingZeros().toPlainString()

    /** الكمية × محتوى الوحدة. ترفض أي نتيجة تحتاج تقريباً. */
    fun multiply(qtyMilli: Long, contentMilli: Long): Long {
        if (qtyMilli !in 0..MAX) throw RuleViolation("QTY_OUT_OF_RANGE")
        if (contentMilli !in 1..MAX) throw RuleViolation("CONTENT_OUT_OF_RANGE")
        val p = Math.multiplyExact(qtyMilli, contentMilli)
        if (p % SCALE != 0L) throw RuleViolation("INEXACT_TOTAL")
        return p / SCALE
    }
}

/** محتوى الوحدة الواحدة، مثل: 24 حبة. */
data class Content(val milli: Long, val unit: String)

/** ما كُتب فعلاً: وحدة وكمية، ومحتوى وإجمالي إن وُجدا. لا تحويل إلى وحدة أساسية. */
data class Measure(val unit: String, val qtyMilli: Long, val content: Content? = null) {
    val totalMilli: Long?

    init {
        if (unit.isBlank()) throw RuleViolation("UNIT_REQUIRED")
        if (qtyMilli !in 0..Qty.MAX) throw RuleViolation("QTY_OUT_OF_RANGE")
        if (content != null) {
            if (content.unit.isBlank()) throw RuleViolation("CONTENT_UNIT_REQUIRED")
            if (content.unit.trim() == unit.trim()) throw RuleViolation("CONTENT_SAME_AS_UNIT")
        }
        totalMilli = content?.let { Qty.multiply(qtyMilli, it.milli) }
    }

    fun describe(): String = "${Qty.format(qtyMilli)} $unit" +
        (content?.let { " × ${Qty.format(it.milli)} ${it.unit}" } ?: "")
}
