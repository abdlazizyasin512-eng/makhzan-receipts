package app.makhzan.receipts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import makhzan.core.Palette
import makhzan.core.PdfDoc
import makhzan.data.Messages

/** زرّا «مشاركة PDF» و«معاينة»: يُنشأ الملف عند الضغط من النموذج المعطى. */
@Composable
fun PdfButtons(env: AppEnv, doc: () -> PdfDoc, onError: (String?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun go(share: Boolean) {
        busy = true; onError(null)
        scope.launch {
            env.attempt { doc() }.fold({ d ->
                runCatching { buildPdf(env, ctx, d) }.fold({ f ->
                    if (share) Files.share(ctx, f, "application/pdf", "مشاركة التقرير")
                    else if (!Files.view(ctx, f, "application/pdf")) onError("لا يوجد تطبيق على الهاتف لعرض PDF. استخدم «مشاركة» لحفظه أو إرساله.")
                }, { onError("تعذر إنشاء ملف PDF: " + (it.message ?: "")) })
            }, { onError(Messages.of(it)) })
            busy = false
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BigButton("مشاركة PDF", Palette.GREEN, Modifier.weight(1f), enabled = !busy) { go(true) }
        BigButton("معاينة PDF", Palette.BLUE, Modifier.weight(1f), enabled = !busy) { go(false) }
    }
}
