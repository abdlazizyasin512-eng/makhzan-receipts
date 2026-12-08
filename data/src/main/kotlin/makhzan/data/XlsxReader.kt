package makhzan.data

import makhzan.core.RuleViolation
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.math.BigDecimal
import java.math.MathContext
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/** error = خلية خطأ (#N/A) أو رقم فقد دقته. */
data class Cell(val text: String, val error: String? = null)
data class SheetRow(val number: Int, val cells: Map<Int, Cell>)
data class Sheet(val name: String, val rows: List<SheetRow>)

/** قارئ XLSX صغير بلا مكتبات خارجية. يقرأ القيم المحفوظة ولا يحسب الصيغ. */
object XlsxReader {
    private const val MAX_FILE = 20L * 1024 * 1024
    private const val MAX_UNZIPPED = 100L * 1024 * 1024
    private const val MAX_ROWS = 100_000

    fun read(input: InputStream): List<Sheet> = read(load(input))

    /** يقرأ الملف بحد أقصى 20 ميغابايت، ويتوقف عند تجاوزه دون تحميله كله في الذاكرة. */
    fun load(input: InputStream): ByteArray = readLimited(input, MAX_FILE)

    fun read(bytes: ByteArray): List<Sheet> {
        if (bytes.size > MAX_FILE) throw RuleViolation("FILE_TOO_LARGE")
        if (bytes.size >= 2 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte())
            throw RuleViolation("OLD_XLS_OR_PASSWORD", "احفظ الملف بصيغة XLSX دون كلمة مرور")
        val parts = try { unzip(bytes) } catch (e: java.util.zip.ZipException) { throw RuleViolation("NOT_XLSX") }
        val workbook = parts["xl/workbook.xml"] ?: throw RuleViolation("NOT_XLSX")
        try {
            val targets = HashMap<String, String>()
            parse(parts["xl/_rels/workbook.xml.rels"] ?: throw RuleViolation("NOT_XLSX"), start = { n, a ->
                if (n == "Relationship") targets[a.getValue("Id")] = a.getValue("Target")
            })
            val sheets = mutableListOf<Pair<String, String>>()
            parse(workbook, start = { n, a ->
                if (n == "sheet" && (a.getValue("state") ?: "visible") == "visible") {
                    val rid = (0 until a.length).first { a.getLocalName(it) == "id" }.let(a::getValue)
                    val t = targets.getValue(rid)
                    sheets += a.getValue("name") to if (t.startsWith("/")) t.drop(1) else "xl/$t"
                }
            })
            val shared = parts["xl/sharedStrings.xml"]?.let(::sharedStrings).orEmpty()
            val pads = parts["xl/styles.xml"]?.let(::zeroPads).orEmpty()
            return sheets.map { (name, path) -> Sheet(name, rows(parts[path] ?: throw RuleViolation("NOT_XLSX"), shared, pads)) }
        } catch (e: RuleViolation) {
            throw e
        } catch (e: Exception) {
            throw RuleViolation("CORRUPT_XLSX", "تعذر قراءة الملف: ${e.message}")
        }
    }

    private fun readLimited(s: InputStream, max: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = s.read(buf)
            if (n < 0) return out.toByteArray()
            out.write(buf, 0, n)
            if (out.size() > max) throw RuleViolation("FILE_TOO_LARGE")
        }
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val out = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.name.endsWith(".xml") && !e.name.endsWith(".rels")) continue
                val data = readLimited(z, MAX_UNZIPPED - total)
                total += data.size
                out[e.name] = data
            }
        }
        return out
    }

    private fun parse(xml: ByteArray, start: (String, Attributes) -> Unit = { _, _ -> }, end: (String, String) -> Unit = { _, _ -> }) {
        // ملفات Excel لا تحوي DOCTYPE ولا ترميز غير UTF-8
        if (xml.take(2000).any { it == 0.toByte() } || String(xml, 0, minOf(xml.size, 4000), Charsets.UTF_8).contains("<!DOCTYPE"))
            throw RuleViolation("UNSAFE_XML")
        val f = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        f.newSAXParser().parse(ByteArrayInputStream(xml), object : DefaultHandler() {
            val text = StringBuilder()
            override fun startElement(u: String, local: String, q: String, a: Attributes) { text.setLength(0); start(local, a) }
            override fun characters(ch: CharArray, s: Int, l: Int) { text.append(ch, s, l) }
            override fun endElement(u: String, local: String, q: String) { end(local, text.toString()); text.setLength(0) }
            override fun resolveEntity(p: String?, s: String?) = InputSource(StringReader(""))
        })
    }

    private fun sharedStrings(xml: ByteArray): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var phonetic = false
        parse(xml, start = { n, _ -> if (n == "si") cur.setLength(0); if (n == "rPh") phonetic = true }, end = { n, t ->
            when (n) {
                "t" -> if (!phonetic) cur.append(t)
                "rPh" -> phonetic = false
                "si" -> out += cur.toString()
            }
        })
        return out
    }

    /** تنسيق مثل 000000 يعني أن الأصفار البادئة جزء مما يراه المستخدم. */
    private fun zeroPads(xml: ByteArray): Map<Int, Int> {
        val formats = HashMap<String, Int>()
        val styles = HashMap<Int, Int>()
        var inXfs = false
        var index = 0
        parse(xml, start = { n, a ->
            if (n == "numFmt") {
                val code = a.getValue("formatCode").substringBefore(';')
                if (code.isNotEmpty() && code.all { it == '0' }) formats[a.getValue("numFmtId")] = code.length
            }
            if (n == "cellXfs") inXfs = true
            if (n == "xf" && inXfs) { formats[a.getValue("numFmtId")]?.let { styles[index] = it }; index++ }
        }, end = { n, _ -> if (n == "cellXfs") inXfs = false })
        return styles
    }

    private fun column(ref: String): Int = ref.takeWhile { it.isLetter() }.fold(0) { a, ch -> a * 26 + (ch.uppercaseChar() - 'A' + 1) } - 1

    private fun rows(xml: ByteArray, shared: List<String>, pads: Map<Int, Int>): List<SheetRow> {
        val out = mutableListOf<SheetRow>()
        var cells = HashMap<Int, Cell>()
        var rowNo = 0; var col = -1; var type = "n"; var style = 0
        var value: String? = null
        val inline = StringBuilder()
        var phonetic = false
        parse(xml, start = { n, a ->
            when (n) {
                "row" -> { rowNo = a.getValue("r")?.toInt() ?: (rowNo + 1); cells = HashMap(); col = -1 }
                "c" -> {
                    col = a.getValue("r")?.let(::column) ?: (col + 1)
                    type = a.getValue("t") ?: "n"; style = a.getValue("s")?.toInt() ?: 0
                    value = null; inline.setLength(0)
                }
                "rPh" -> phonetic = true
            }
        }, end = { n, t ->
            when (n) {
                "v" -> value = t
                "t" -> if (!phonetic) inline.append(t)
                "rPh" -> phonetic = false
                "c" -> {
                    val v = value
                    val cell = when {
                        type == "inlineStr" -> Cell(inline.toString())
                        v == null -> null
                        type == "s" -> Cell(shared[v.trim().toInt()])
                        type == "e" -> Cell("", "CELL_ERROR $v")
                        type == "n" -> number(v.trim(), pads[style])
                        else -> Cell(v)
                    }
                    if (cell != null && (cell.error != null || cell.text.isNotBlank())) cells[col] = cell
                }
                "row" -> if (cells.isNotEmpty()) {
                    if (out.size >= MAX_ROWS) throw RuleViolation("TOO_MANY_ROWS")
                    out += SheetRow(rowNo, cells)
                }
            }
        })
        return out
    }

    private fun number(v: String, pad: Int?): Cell {
        val exact = BigDecimal(v)
        val whole = exact.signum() == 0 || exact.stripTrailingZeros().scale() <= 0
        // Excel يحفظ 15 خانة معنوية فقط
        if (whole && exact.abs() >= BigDecimal("1000000000000000")) return Cell(v, "NUMBER_TOO_LONG")
        val s = exact.round(MathContext(15)).stripTrailingZeros().toPlainString()
        return Cell(if (pad != null && whole && exact.signum() >= 0) s.padStart(pad, '0') else s)
    }
}
