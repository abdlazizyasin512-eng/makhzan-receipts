package app.makhzan.receipts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import makhzan.core.Block
import makhzan.core.PdfDoc
import makhzan.core.Tint
import java.io.File
import java.io.FileOutputStream

/**
 * يرسم PdfDoc على صفحات A4 أفقية، من اليمين إلى اليسار. الصفوف لا تُقسَم بين صفحتين، وترويسة الجدول تتكرر.
 * النصوص تمر عبر StaticLayout ليعمل تشكيل الحروف العربية واتجاه RTL كما في النظام.
 * ملاحظة: هذا الملف لم يُشغَّل بعد على جهاز؛ منطق المحتوى مختبر في ReportDocsTest.
 */
object PdfWriter {
    private const val W = 842
    private const val H = 595
    private const val M = 28f
    private const val BOTTOM = H - 34f

    fun write(ctx: Context, doc: PdfDoc, shop: String, out: File) {
        val logo = BitmapFactory.decodeResource(ctx.resources, R.drawable.logo)
        val counter = PdfDocument()
        val pages = render(counter, doc, shop, logo, 0)   // عدّ الصفحات أولاً ليُكتب «صفحة n من N»
        counter.close()
        val pdf = PdfDocument()
        render(pdf, doc, shop, logo, pages)
        out.parentFile?.mkdirs()
        FileOutputStream(out).use { pdf.writeTo(it) }
        pdf.close()
    }

    private fun paint(size: Float, bold: Boolean = false, color: Int = Color.rgb(20, 33, 61)) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun layout(text: String, p: TextPaint, width: Float, center: Boolean = false): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width.toInt().coerceAtLeast(10))
            .setAlignment(if (center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL).setIncludePad(false).build()

    private fun draw(c: Canvas, l: StaticLayout, left: Float, top: Float) { c.save(); c.translate(left, top); l.draw(c); c.restore() }

    private fun render(pdf: PdfDocument, doc: PdfDoc, shop: String, logo: Bitmap?, total: Int): Int {
        var n = 0
        var page: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = M
        val contentW = W - 2 * M
        val navy = Color.rgb(11, 46, 111)
        val fill = Paint().apply { style = Paint.Style.FILL }
        val line = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.6f; color = Color.rgb(150, 160, 180) }

        fun finish() {
            val p = page ?: return
            val cv = c!!
            val fp = paint(9f, color = Color.GRAY)
            draw(cv, layout("صفحة $n" + if (total > 0) " من $total" else "", fp, contentW, center = true), M, H - 24f)
            pdf.finishPage(p)
        }
        fun newPage() {
            finish()
            n++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(W, H, n).create()); c = page!!.canvas; y = M
            val cv = c!!
            if (n == 1) {
                fill.color = navy; cv.drawRoundRect(M, y, W - M, y + 74f, 10f, 10f, fill)
                var textRight = W - M - 12f
                logo?.let { b ->
                    val h = 58f; val w = h * b.width / b.height
                    cv.drawBitmap(b, null, android.graphics.RectF(W - M - 8f - w, y + 8f, W - M - 8f, y + 8f + h), null)
                    textRight = W - M - 8f - w - 14f
                }
                val tw = textRight - (M + 12f)
                draw(cv, layout(shop, paint(13f, true, Color.WHITE), tw), M + 12f, y + 12f)
                draw(cv, layout(doc.title, paint(22f, true, Color.WHITE), tw), M + 12f, y + 32f)
                y += 84f
                doc.meta.forEach { m -> val l = layout(m, paint(11f), contentW); draw(cv, l, M, y); y += l.height + 3f }
                y += 8f
            }
        }
        newPage()

        fun tableHeader(t: Block.Table, widths: List<Float>) {
            val cv = c!!
            val ls = t.headers.mapIndexed { i, h -> layout(h, paint(10f, true, Color.WHITE), widths[i] - 6f, center = true) }
            val h = ls.maxOf { it.height } + 8f
            fill.color = navy; cv.drawRect(M, y, W - M, y + h, fill)
            var right = W - M
            ls.forEachIndexed { i, l -> draw(cv, l, right - widths[i] + 3f, y + 4f); right -= widths[i] }
            y += h
        }

        for (b in doc.blocks) {
            when (b) {
                is Block.Heading -> {
                    val p = if (b.level == 1) paint(15f, true) else paint(12.5f, true, navy)
                    val l = layout(b.text, p, contentW - 12f)
                    if (y + l.height + 90 > BOTTOM) newPage()
                    val cv = c!!
                    if (b.level >= 2) { fill.color = Color.rgb(227, 236, 250); cv.drawRect(M, y, W - M, y + l.height + 8f, fill) }
                    draw(cv, l, M + 6f, y + 4f); y += l.height + 12f
                }
                is Block.Para -> {
                    val l = layout(b.text, paint(11f, b.emphasis), contentW)
                    if (y + l.height > BOTTOM) newPage()
                    draw(c!!, l, M, y); y += l.height + 8f
                }
                is Block.Table -> {
                    val sum = b.weights.sum()
                    val widths = b.weights.map { it / sum * contentW }
                    val rowPaint = paint(10f)
                    tableHeader(b, widths)
                    for (r in b.rows) {
                        val ls = r.cells.mapIndexed { i, s -> layout(s, rowPaint, widths[i] - 6f, center = true) }
                        val h = ls.maxOf { it.height } + 8f
                        if (y + h > BOTTOM) { newPage(); tableHeader(b, widths) }
                        val cv = c!!
                        when (r.tint) {
                            Tint.TEMP -> { fill.color = Color.rgb(255, 241, 214); cv.drawRect(M, y, W - M, y + h, fill) }
                            Tint.ZERO -> { fill.color = Color.rgb(253, 227, 227); cv.drawRect(M, y, W - M, y + h, fill) }
                            Tint.VOIDED -> { fill.color = Color.rgb(225, 225, 225); cv.drawRect(M, y, W - M, y + h, fill) }
                            Tint.NONE -> {}
                        }
                        var right = W - M
                        ls.forEachIndexed { i, l -> draw(cv, l, right - widths[i] + 3f, y + 4f); right -= widths[i] }
                        cv.drawLine(M, y + h, W - M, y + h, line)
                        y += h
                    }
                    y += 8f
                }
            }
        }
        finish()
        return n
    }
}
