package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.BioluminescentEmerald
import com.example.ui.theme.CoralPulse
import com.example.ui.theme.ElectricCyan
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun NeuralAuroraOrb(
    isListening: Boolean,
    isThinking: Boolean,
    isSpeaking: Boolean,
    micLevel: Float,
    modifier: Modifier = Modifier,
    orbSize: Dp = 128.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orb_transition")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when {
                    isThinking -> 2400
                    isSpeaking -> 3600
                    isListening -> 3000
                    else -> 9000
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_rotation"
    )

    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )

    val primaryColor = when {
        isListening -> BioluminescentEmerald
        isSpeaking -> ElectricCyan
        isThinking -> AuroraViolet
        else -> ElectricCyan.copy(alpha = 0.7f)
    }
    val secondaryColor = when {
        isListening -> ElectricCyan
        isSpeaking -> AuroraViolet
        isThinking -> CoralPulse
        else -> AuroraViolet.copy(alpha = 0.6f)
    }

    Canvas(modifier = modifier.size(orbSize)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val baseRadius = size.minDimension * 0.34f
        val dynamicBoost = if (isListening) micLevel * baseRadius * 0.45f else 0f
        val activeScale = if (isSpeaking || isThinking || isListening) pulse else 1f
        val radius = (baseRadius * activeScale + dynamicBoost).coerceAtMost(size.minDimension * 0.47f)

        // Outer ambient glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryColor.copy(alpha = 0.35f),
                    secondaryColor.copy(alpha = 0.14f),
                    Color.Transparent
                ),
                center = center,
                radius = radius * 1.45f
            ),
            radius = radius * 1.45f,
            center = center
        )

        // Rotating orbital rings
        rotate(degrees = rotation, pivot = center) {
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(primaryColor, secondaryColor, Color.Transparent, primaryColor)
                ),
                startAngle = 0f,
                sweepAngle = 250f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        rotate(degrees = -rotation * 1.4f, pivot = center) {
            val innerR = radius * 0.80f
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(secondaryColor, primaryColor, Color.Transparent, secondaryColor)
                ),
                startAngle = 45f,
                sweepAngle = 210f,
                useCenter = false,
                topLeft = Offset(center.x - innerR, center.y - innerR),
                size = Size(innerR * 2f, innerR * 2f),
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Core luminous sphere
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.9f),
                    primaryColor.copy(alpha = 0.85f),
                    secondaryColor.copy(alpha = 0.4f)
                ),
                center = Offset(center.x - radius * 0.12f, center.y - radius * 0.12f),
                radius = radius * 0.62f
            ),
            radius = radius * 0.52f,
            center = center
        )
    }
}

@Composable
fun LiveVoiceWaveform(
    isActive: Boolean,
    micLevel: Float,
    modifier: Modifier = Modifier,
    barCount: Int = 18,
    activeColor: Color = BioluminescentEmerald
) {
    val transition = rememberInfiniteTransition(label = "wave_transition")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Row(
        modifier = modifier.height(34.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until barCount) {
            val waveOffset = sin(phase + i * 0.55f)
            val centerBias = 1f - (kotlin.math.abs(i - barCount / 2f) / (barCount / 2f)) * 0.45f
            val level = if (isActive) {
                (0.18f + micLevel * 0.82f * centerBias + waveOffset * 0.14f).coerceIn(0.12f, 1f)
            } else {
                0.15f
            }
            Canvas(
                modifier = Modifier
                    .width(4.dp)
                    .height(32.dp)
                    .clip(RoundedCornerShape(4.dp))
            ) {
                val barHeight = size.height * level
                val topY = (size.height - barHeight) / 2f
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(activeColor, ElectricCyan)
                    ),
                    topLeft = Offset(0f, topY),
                    size = Size(size.width, barHeight),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
            }
        }
    }
}

@Composable
fun FormattedAiText(
    rawText: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val annotated = buildFormattedAnnotatedString(
        text = rawText,
        primaryColor = primaryColor,
        codeBg = codeBg
    )
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyLarge,
        color = color,
        modifier = modifier
    )
}

private fun buildFormattedAnnotatedString(
    text: String,
    primaryColor: Color,
    codeBg: Color
): AnnotatedString = buildAnnotatedString {
    val lines = text.lines()
    lines.forEachIndexed { idx, line ->
        val trimmed = line.trimStart()
        val displayLine = when {
            trimmed.startsWith("### ") -> trimmed.removePrefix("### ")
            trimmed.startsWith("## ") -> trimmed.removePrefix("## ")
            trimmed.startsWith("# ") -> trimmed.removePrefix("# ")
            trimmed.startsWith("* ") -> "• " + trimmed.removePrefix("* ")
            trimmed.startsWith("- ") -> "• " + trimmed.removePrefix("- ")
            else -> line
        }
        val isHeading = trimmed.startsWith("#")

        if (isHeading) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = primaryColor)) {
                appendStyledInline(displayLine, codeBg)
            }
        } else {
            appendStyledInline(displayLine, codeBg)
        }
        if (idx < lines.lastIndex) {
            append('\n')
        }
    }
}

private fun AnnotatedString.Builder.appendStyledInline(line: String, codeBg: Color) {
    var i = 0
    while (i < line.length) {
        when {
            line.startsWith("**", i) -> {
                val end = line.indexOf("**", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(line.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(line[i])
                    i++
                }
            }
            line[i] == '`' -> {
                val end = line.indexOf('`', i + 1)
                if (end != -1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBg
                        )
                    ) {
                        append(" ${line.substring(i + 1, end)} ")
                    }
                    i = end + 1
                } else {
                    append(line[i])
                    i++
                }
            }
            else -> {
                append(line[i])
                i++
            }
        }
    }
}
