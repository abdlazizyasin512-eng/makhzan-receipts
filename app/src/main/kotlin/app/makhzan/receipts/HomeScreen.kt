package app.makhzan.receipts

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import makhzan.core.HomeButton
import makhzan.core.HomeId
import makhzan.core.HomeModel
import makhzan.core.Palette
import makhzan.core.Session

@Composable
fun HomeScreen(session: Session, version: String, built: Set<HomeId>, hint: String?, onOpen: (HomeId) -> Unit, onLogout: () -> Unit) {
    val buttons = remember(session, built) { HomeModel.buttons(session, built) }
    var note by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().background(Color(0xFF1C2A69)).padding(horizontal = 20.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Image(painterResource(R.drawable.logo), contentDescription = "الجبيري", modifier = Modifier.height(110.dp), contentScale = ContentScale.Fit)
            Text(stringResource(R.string.app_name), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("المستخدم: ${session.name}  ·  ${session.roleLabel}", color = Color.White, fontSize = 15.sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            note?.let { Banner(it, Palette.ORANGE) }
            hint?.let { Banner(it, Palette.GRAY) }
            buttons.filter { !it.id.wide }.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { b -> HomeTile(b, Modifier.weight(1f)) { if (b.available) { note = null; onOpen(b.id) } else note = "شاشة «${b.id.title}» ستُضاف في مرحلة لاحقة" } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            buttons.filter { it.id.wide }.forEach { b ->
                HomeTile(b, Modifier.fillMaxWidth(), compact = true) { if (b.available) onOpen(b.id) else note = "شاشة «${b.id.title}» ستُضاف في مرحلة لاحقة" }
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton("تسجيل الخروج", onClick = onLogout)
            Text("الإصدار $version", fontSize = 13.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun HomeTile(b: HomeButton, modifier: Modifier, compact: Boolean = false, onClick: () -> Unit) {
    val alpha = if (b.available) 1f else 0.55f
    Box(
        modifier.heightIn(min = if (compact) 64.dp else 124.dp).clip(RoundedCornerShape(18.dp))
            .background(col(b.id.color).copy(alpha = alpha)).clickable(onClick = onClick).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (compact) Text("${b.id.emoji}  ${b.id.title}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(b.id.emoji, fontSize = 36.sp)
            Text(b.id.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (!b.available) Text("قريباً", color = Color.White, fontSize = 13.sp)
        }
    }
}
