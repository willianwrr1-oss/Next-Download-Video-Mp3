package com.willian.nextdownload.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.sin

/** Abertura "som que vira download": barras de equalizador que dão lugar à seta. */
@Composable
fun Splash(onDone: () -> Unit) {
    val t = remember { Animatable(0f) }
    val resolver = LocalContext.current.contentResolver
    LaunchedEffect(Unit) {
        val scale = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (scale > 0f) t.animateTo(1f, tween(1700, easing = LinearEasing))
        onDone()
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF8F2818)),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(160.dp)) {
            val u = size.width / 160f
            val v = t.value
            val bars = (1f - (v - 0.5f) / 0.15f).coerceIn(0f, 1f)
            val arrow = ((v - 0.55f) / 0.25f).coerceIn(0f, 1f)
            for (i in 0 until 5) {
                val h = (20f + 80f * abs(sin(v * 14f + i * 0.8f))) * bars
                drawRoundRect(
                    Color(0xFFFFB4A4).copy(alpha = bars),
                    Offset((24f + i * 24f) * u, (80f - h / 2) * u),
                    Size(16f * u, h * u),
                    CornerRadius(8f * u),
                )
            }
            val dy = (arrow - 1f) * 24f
            val path = Path().apply {
                moveTo(80f * u, (26f + dy) * u); lineTo(80f * u, (118f + dy) * u)
                moveTo(44f * u, (86f + dy) * u); lineTo(80f * u, (122f + dy) * u); lineTo(116f * u, (86f + dy) * u)
            }
            drawPath(path, Color.White.copy(alpha = arrow), style = Stroke(14f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Spacer(Modifier.height(32.dp))
        Text(
            "Next Download", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.alpha(((t.value - 0.45f) / 0.25f).coerceIn(0f, 1f)),
        )
    }
}
