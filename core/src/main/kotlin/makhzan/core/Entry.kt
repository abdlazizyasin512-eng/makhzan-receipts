package makhzan.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.LocalTime

/** منطق حقول الإدخال (أزرار + و -، التذييل، التاريخ) بعيداً عن الواجهة ليكون قابلاً للاختبار. */
object Stepper {
    /** يزيد أو ينقص النص بمقدار delta وحدة صحيحة، دون النزول عن min (بأجزاء الألف). النص الفارغ أو غير الصالح يُعامل صفراً. */
    fun step(text: String, delta: Int, min: Long = 0): String {
        val now = runCatching { Qty.parse(text) }.getOrDefault(0L)
        val next = (now + delta * Qty.SCALE).coerceIn(min, Qty.MAX)
        return Qty.format(next)
    }
}

/** تذييل الشاشة: عدد الأسطر، وعدد الأصناف المختلفة، والكميات مجمعة لكل وحدة على حدة داخل هذه الشاشة فقط. */
data class FooterInfo(val lines: Int, val items: Int, val perUnit: List<Pair<String, Long>>) {
    fun unitsText(): String = perUnit.joinToString("، ") { "${it.first}: ${Qty.format(it.second)}" }
}

object Footer {
    fun of(parts: List<Pair<String, Measure>>): FooterInfo {
        // parts = (معرّف الصنف، ما كُتب). لا يُخلط بين وحدتين مختلفتين.
        val perUnit = LinkedHashMap<String, Long>()
        parts.forEach { (_, m) -> perUnit.merge(m.unit, m.qtyMilli, Math::addExact) }
        return FooterInfo(parts.size, parts.map { it.first }.toSet().size, perUnit.toList())
    }
}

/** اقتراح وحدة المحتوى لصنف ما: من القائمة إن وُجد محتوى، وإلا الوحدة الأصغر المعروفة. */
object ContentHint {
    fun unit(item: Item, unit: String): String =
        item.suggestedContent(unit)?.unit
            ?: item.units.firstOrNull { it.content == null && it.name != unit }?.name
            ?: item.defaultUnit?.takeIf { it != unit }
            ?: "حبة"

    fun unitsOf(item: Item): List<String> = (item.units.map { it.name } + listOfNotNull(item.defaultUnit)).distinct()
}

object Dates {
    /** yyyy/MM/dd بأرقام لاتينية كما في النموذج. */
    fun format(millis: Long, zone: ZoneId): String {
        val d = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        return "%04d/%02d/%02d".format(d.year, d.monthValue, d.dayOfMonth)
    }

    /** اليوم المختار: إن كان اليوم نفسه تُحفظ اللحظة الحالية، وإلا الظهر. */
    fun at(day: LocalDate, nowMillis: Long, zone: ZoneId): Long {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return if (day == today) nowMillis else day.atTime(LocalTime.NOON).atZone(zone).toInstant().toEpochMilli()
    }

    fun day(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}

/** يحوّل حقول النموذج (نصوص) إلى Measure. المحتوى الفارغ أو الصفر يعني «غير معروف». */
object MeasureForm {
    fun build(unit: String, qtyText: String, contentText: String, contentUnit: String): Measure {
        val q = Qty.parse(qtyText.ifBlank { "0" })
        val cText = contentText.trim()
        val content = if (cText.isEmpty()) null else Qty.parse(cText).takeIf { it > 0 }?.let { Content(it, contentUnit.trim()) }
        return Measure(unit.trim(), q, content)
    }

    /** الإجمالي المعروض تحت الحقول: «250 حبة» أو «—» إن لم يُعرف المحتوى أو كانت المدخلات غير صالحة. */
    fun totalText(unit: String, qtyText: String, contentText: String, contentUnit: String): String {
        val m = runCatching { build(unit, qtyText, contentText, contentUnit) }.getOrNull() ?: return "—"
        val t = m.totalMilli ?: return "—"
        return "${Qty.format(t)} ${m.content!!.unit}"
    }
}
