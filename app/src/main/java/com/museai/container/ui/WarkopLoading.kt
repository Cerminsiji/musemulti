package com.museai.container.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Lightweight Compose loading animation: a little Muse mascot holding a
 * steaming coffee cup. Drawn with Canvas only, so it adds no image asset,
 * no Lottie runtime, and stops automatically when it leaves composition.
 */
@Composable
fun WarkopCoffeeLoading(
    statusText: String,
    modifier: Modifier = Modifier,
    size: Dp = 92.dp,
    textColor: Color = MuseColors.TextPrimary,
    compact: Boolean = false
) {
    val transition = rememberInfiniteTransition(label = "warkop_coffee_loading")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "steam_phase"
    )

    Column(
        modifier = modifier.semantics { contentDescription = statusText },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val w = this.size.width
            val h = this.size.height
            val bob = sin(phase) * h * 0.018f
            val cream = Color(0xFFFFF1DC)
            val outline = Color(0xFF4A2C14)
            val coffee = Color(0xFF7C3F16)
            val caramel = Color(0xFFD97706)
            val green = Color(0xFF14532D)

            // Mascot body/head: one rounded cream blob.
            drawRoundRect(
                color = cream,
                topLeft = Offset(w * 0.20f, h * 0.16f + bob),
                size = Size(w * 0.60f, h * 0.66f),
                cornerRadius = CornerRadius(w * 0.30f, w * 0.30f)
            )
            drawRoundRect(
                color = outline,
                topLeft = Offset(w * 0.20f, h * 0.16f + bob),
                size = Size(w * 0.60f, h * 0.66f),
                cornerRadius = CornerRadius(w * 0.30f, w * 0.30f),
                style = Stroke(width = w * 0.035f)
            )
            // Face.
            drawCircle(outline, w * 0.035f, Offset(w * 0.41f, h * 0.42f + bob))
            drawCircle(outline, w * 0.035f, Offset(w * 0.59f, h * 0.42f + bob))
            drawArc(
                color = outline,
                startAngle = 15f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(w * 0.43f, h * 0.44f + bob),
                size = Size(w * 0.14f, h * 0.10f),
                style = Stroke(width = w * 0.030f, cap = StrokeCap.Round)
            )
            // Arms reaching to the cup.
            drawLine(outline, Offset(w * 0.25f, h * 0.66f + bob), Offset(w * 0.40f, h * 0.72f + bob), w * 0.045f, StrokeCap.Round)
            drawLine(outline, Offset(w * 0.75f, h * 0.66f + bob), Offset(w * 0.62f, h * 0.72f + bob), w * 0.045f, StrokeCap.Round)

            // Steam: three soft wavy strokes drifting upward.
            for (i in 0..2) {
                val x = w * (0.42f + i * 0.08f)
                val lift = ((phase / (2f * PI.toFloat())) + i * 0.18f) % 1f
                val alpha = (1f - lift).coerceIn(0.15f, 0.9f)
                val yBase = h * (0.62f - lift * 0.10f) + bob
                val path = Path().apply {
                    moveTo(x, yBase)
                    cubicTo(
                        x - w * 0.035f, yBase - h * 0.05f,
                        x + w * 0.035f, yBase - h * 0.09f,
                        x, yBase - h * 0.14f
                    )
                }
                drawPath(path, green.copy(alpha = alpha), style = Stroke(width = w * 0.028f, cap = StrokeCap.Round))
            }

            // Coffee cup + handle + saucer.
            drawRoundRect(
                color = caramel,
                topLeft = Offset(w * 0.36f, h * 0.64f + bob),
                size = Size(w * 0.28f, h * 0.20f),
                cornerRadius = CornerRadius(w * 0.05f, w * 0.05f)
            )
            drawRoundRect(
                color = coffee,
                topLeft = Offset(w * 0.385f, h * 0.655f + bob),
                size = Size(w * 0.23f, h * 0.045f),
                cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
            )
            drawArc(
                color = caramel,
                startAngle = -65f,
                sweepAngle = 130f,
                useCenter = false,
                topLeft = Offset(w * 0.60f, h * 0.66f + bob),
                size = Size(w * 0.13f, h * 0.14f),
                style = Stroke(width = w * 0.040f, cap = StrokeCap.Round)
            )
            drawRoundRect(
                color = outline,
                topLeft = Offset(w * 0.30f, h * 0.86f + bob),
                size = Size(w * 0.40f, h * 0.035f),
                cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
            )
        }
        if (!compact) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = textColor,
                textAlign = TextAlign.Center
            )
        }
    }
}
