package makhzan.data

import makhzan.core.RowError
import makhzan.core.RuleViolation

/** نصوص الأخطاء بالعربية. أي رمز غير معروف يظهر برمزه ولا يُخفى. */
object Messages {
    val codes: Map<String, String> = mapOf(
        // عام
        "FORBIDDEN" to "لا تملك صلاحية هذه العملية",
        "UNKNOWN_USER" to "المستخدم غير موجود",
        "NAME_REQUIRED" to "الاسم مطلوب",
        "BAD_PIN" to "الرمز السري يجب أن يكون من 4 إلى 12 رقماً",
        "PIN_MISMATCH" to "الرمزان غير متطابقين",
        "WEAK_PIN" to "رمز سهل التخمين (أرقام متكررة أو متسلسلة)، اختر غيره",
        "DUPLICATE_USER" to "يوجد مستخدم بهذا الاسم",
        "LAST_MANAGER" to "لا يمكن تعطيل آخر مدير",
        "ALREADY_INITIALIZED" to "التطبيق مهيأ مسبقاً",
        "LOCKED" to "الحساب مقفل مؤقتاً بسبب محاولات خاطئة",
        "UNKNOWN_ITEM" to "الصنف غير موجود", "UNKNOWN_SUPPLIER" to "المورد غير موجود",
        "UNKNOWN_RECEIPT" to "السند غير موجود", "UNKNOWN_REPORT" to "التقرير غير موجود",
        "DUPLICATE_SUPPLIER" to "يوجد مورد بهذا الاسم",
        "ITEM_INACTIVE" to "الصنف معطّل", "ITEM_MERGED" to "الصنف مدموج في صنف آخر",
        "SUPPLIER_INACTIVE" to "المورد معطّل",
        "WRONG_STATUS" to "حالة السند أو التقرير لا تسمح بهذه العملية",
        "RECEIPT_EMPTY" to "السند بلا أسطر", "REPORT_EMPTY" to "التقرير بلا أسطر",
        "DATE_IN_FUTURE" to "التاريخ في المستقبل", "REASON_REQUIRED" to "السبب مطلوب",
        "DUPLICATE_LINE" to "السطر مكرر", "UNIT_REQUIRED" to "الوحدة مطلوبة",
        "CONTENT_UNIT_REQUIRED" to "وحدة المحتوى مطلوبة", "CONTENT_SAME_AS_UNIT" to "محتوى الوحدة لا يكون من الوحدة نفسها",
        "BAD_UNIT" to "وحدة غير صالحة", "BARCODE_IN_USE" to "الباركود مستخدم لصنف آخر",
        "BAD_REQUESTED_QTY" to "الكمية المطلوبة يجب أن تكون أكبر من صفر",
        "INVALID_MERGE_TARGET" to "لا يمكن الدمج في هذا الصنف", "SOURCE_NOT_TEMPORARY" to "المصدر ليس صنفاً مؤقتاً",
        "BAD_NUMBER" to "رقم غير صالح", "TOO_PRECISE" to "أكثر من 3 خانات عشرية",
        "QTY_OUT_OF_RANGE" to "الكمية خارج الحد المسموح", "CONTENT_OUT_OF_RANGE" to "المعامل أو المحتوى خارج الحد المسموح",
        "INEXACT_TOTAL" to "الناتج لا يُحسب بدقة، راجع الكمية والمحتوى",
        // ملف Excel
        "FILE_TOO_LARGE" to "الملف أكبر من 20 ميغابايت",
        "OLD_XLS_OR_PASSWORD" to "صيغة قديمة أو محمي بكلمة مرور. احفظه بصيغة XLSX دون كلمة مرور",
        "NOT_XLSX" to "الملف ليس بصيغة XLSX", "CORRUPT_XLSX" to "الملف تالف أو لا يمكن قراءته",
        "UNSAFE_XML" to "محتوى الملف غير آمن", "TOO_MANY_ROWS" to "عدد الصفوف أكبر من الحد (100 ألف)",
        "EMPTY_FILE" to "الملف فارغ", "DUPLICATE_COLUMN" to "عمود مكرر في صف العناوين",
        "HEADERS_NOT_FOUND" to "لم تُوجد عناوين الأعمدة المطلوبة",
        "STALE_PREVIEW" to "تغيرت البيانات بعد المعاينة. أعد اختيار الملف",
        "MASS_DEACTIVATION" to "تعطيل أكثر من 10% من الأصناف يحتاج تأكيداً إضافياً",
        "FIX_ERRORS_BEFORE_DEACTIVATING" to "صحّح أخطاء الملف قبل تعطيل الأصناف الغائبة",
        // صفوف الاستيراد
        "MISSING_CODE" to "رقم الصنف فارغ", "MISSING_NAME" to "اسم الصنف فارغ لصنف جديد",
        "RESERVED_CODE" to "الرقم يبدأ بـ TMP- وهو محجوز للأصناف المؤقتة",
        "CODE_DAMAGED_BY_EXCEL" to "الرقم تضرر بصيغة علمية من Excel. نسّق العمود كنص",
        "NUMBER_TOO_LONG" to "رقم أطول من 15 خانة فقد دقته في Excel. نسّق العمود كنص",
        "CELL_ERROR" to "خلية فيها خطأ من Excel", "ITEM_HAS_BROKEN_ROWS" to "رُفض الصنف كله لأن أحد صفوفه تالف",
        "CONFLICTING_NAMES" to "أسماء مختلفة لنفس الرقم", "DUPLICATE_BARCODE_IN_FILE" to "باركود مكرر في الملف",
        "BARCODE_BELONGS_TO_OTHER_ITEM" to "الباركود يخص صنفاً آخر", "DUPLICATE_UNIT" to "وحدة مكررة لنفس الصنف",
        "CONTENT_NEEDS_SMALLEST_UNIT" to "لا توجد وحدة صغرى (معامل 1) لهذا الصنف، حُفظت العبوة دون محتوى",
        "CONTENT_CHANGED" to "تغيّر محتوى العبوة (السجلات القديمة لا تتأثر)",
        "ITEM_IS_INACTIVE" to "الصنف معطّل حالياً", "MATCHES_TEMP_ITEM" to "الباركود يطابق صنفاً مؤقتاً، ادمجه من إدارة الأصناف",
        "FACTOR_WITHOUT_UNIT" to "معامل بلا وحدة، تجاهلته",
        "FIRST_ROW_LOOKS_LIKE_HEADER" to "الصف الأول يشبه عناوين وقد استُورد كصنف. إن كان عناوين فأضف «رقم الصنف» و«اسم الصنف»",
        "WRONG_PIN" to "الرمز السري غير صحيح",
    )

    fun of(code: String, detail: String = ""): String {
        val base = codes[code] ?: return "خطأ غير متوقع ($code)"
        return when {
            code == "LOCKED" -> "$base. حاول بعد $detail ثانية"
            detail.isBlank() || detail == code -> base
            code in withDetail -> "$base: $detail"
            else -> base
        }
    }
    private val withDetail = setOf("CONFLICTING_NAMES", "BARCODE_BELONGS_TO_OTHER_ITEM", "DUPLICATE_BARCODE_IN_FILE", "RESERVED_CODE",
        "CODE_DAMAGED_BY_EXCEL", "CONTENT_OUT_OF_RANGE", "CONTENT_CHANGED", "MATCHES_TEMP_ITEM", "BAD_NUMBER", "ITEM_HAS_BROKEN_ROWS", "CONTENT_NEEDS_SMALLEST_UNIT")

    fun of(e: Throwable): String = when (e) {
        is RuleViolation -> of(e.code, e.message.orEmpty())
        is WrongPin -> if (e.remaining > 0) "الرمز السري غير صحيح. المحاولات المتبقية: ${e.remaining}" else "الرمز غير صحيح. قُفل الحساب دقيقة"
        else -> "تعذر تنفيذ العملية: ${e.message ?: e.javaClass.simpleName}"
    }

    fun row(e: RowError): String = "الصف ${e.rowNumber}: " + of(e.code, e.detail)

    fun field(f: String) = when (f) {
        "name" -> "الاسم"; "unit" -> "الوحدة الأساسية"; "category" -> "التصنيف"; "units" -> "الوحدات والعبوات"; "barcodes" -> "الباركود"; else -> f
    }
}
