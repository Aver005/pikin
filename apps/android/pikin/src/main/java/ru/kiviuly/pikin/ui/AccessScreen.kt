package ru.kiviuly.pikin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Один раз, до первого показа галереи. [partial] — дали доступ только к отдельным фото. */
@Composable
fun AccessScreen(partial: Boolean, onAllow: () -> Unit, onSkip: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Look.Ground).systemBarsPadding().padding(28.dp)) {
        Spacer(Modifier.weight(1f))
        Text(if (partial) "Видно не всё" else "Нужен доступ к фото", fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
        Text(
            if (partial) "Доступ есть только к выбранным снимкам. Выбери «Разрешить все», чтобы лента была полной."
            else "Выбери «Разрешить все», и лента откроется сразу. Больше спрашивать не буду.",
            Modifier.padding(top = 10.dp, bottom = 28.dp), Look.Dim, fontSize = 16.sp, lineHeight = 23.sp,
        )
        Box(
            Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(20.dp)).background(Look.Amber).clickable(onClick = onAllow),
            Alignment.Center,
        ) { Text("Открыть доступ", color = Look.OnAmber, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
        if (partial) {
            Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onSkip), Alignment.Center) {
                Text("Оставить так", color = Look.Dim)
            }
        }
    }
}
