package app.makhzan.receipts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import makhzan.core.Palette

fun col(argb: Long) = Color(argb)

@Composable
fun MakhzanTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = lightColorScheme(
            primary = col(Palette.NAVY), onPrimary = Color.White,
            background = col(Palette.SURFACE), onBackground = col(Palette.TEXT),
            surface = col(Palette.SURFACE), onSurface = col(Palette.TEXT), error = col(Palette.RED),
        )) { Surface(color = MaterialTheme.colorScheme.background) { content() } }
    }
}

/** زر كبير بنص أبيض على لون عالي التباين (الألوان مختبرة في PaletteTest). */
@Composable
fun BigButton(text: String, color: Long, modifier: Modifier = Modifier.fillMaxWidth(), enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 60.dp), shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = col(color), contentColor = Color.White,
            disabledContainerColor = col(Palette.GRAY).copy(alpha = 0.35f), disabledContentColor = Color.White),
    ) { Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier.fillMaxWidth(), enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp),
        border = BorderStroke(2.dp, col(Palette.NAVY))) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = col(Palette.NAVY)) }
}

@Composable
fun ScreenHeader(title: String, onBack: (() -> Unit)?, onHome: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().background(col(Palette.NAVY)).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        // في RTL يشير السهم إلى اليمين (رجوع)، والبيت في الطرف الآخر
        if (onBack != null) Text("→", color = Color.White, fontSize = 30.sp, modifier = Modifier.clickable(onClick = onBack).padding(end = 16.dp))
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onHome != null) Text("🏠", fontSize = 26.sp, modifier = Modifier.clickable(onClick = onHome).padding(start = 12.dp))
    }
}

@Composable
fun Banner(text: String, color: Long) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(col(color)).padding(14.dp)) {
        Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Start)
    }
}

@Composable
fun Card2(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}
