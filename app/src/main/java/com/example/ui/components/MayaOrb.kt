package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.LocalMayaTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class OrbVisualMode {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
}

fun resolveOrbColors(persona: String, hueTheme: String, fallbackPrimary: Color): Pair<Color, Color> {
    return when (hueTheme) {
        "cyan" -> Color(0xFF22D3EE) to Color(0xFF0EA5E9)
        "blue" -> Color(0xFF3BA3FF) to Color(0xFF2563EB)
        "gold" -> Color(0xFFFBBF24) to Color(0xFFF59E0B)
        "orange" -> Color(0xFFFF8A3D) to Color(0xFFEA580C)
        "violet" -> Color(0xFFA78BFA) to Color(0xFF7C3AED)
        "pink" -> Color(0xFFF472B6) to Color(0xFFDB2777)
        "green" -> Color(0xFF34D399) to Color(0xFF059669)
        "red" -> Color(0xFFF87171) to Color(0xFFDC2626)
        else -> when (persona) {
            "jarvis" -> Color(0xFFFF9F45) to Color(0xFFEF6C00)
            "friday" -> Color(0xFFFACC15) to Color(0xFFEAB308)
            "venom" -> Color(0xFF38BDF8) to Color(0xFF9333EA)
            else -> fallbackPrimary to Color(0xFF7C3AED)
        }
    }
}

@Composable
fun MayaOrb(
    mode: OrbVisualMode,
    orbStyle: String,
    orbHueTheme: String,
    persona: String,
    showRays: Boolean,
    showAvatar: Boolean,
    avatarDrawableName: String,
    size: Dp = 220.dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val (coreColor, secondaryColor) = resolveOrbColors(persona, orbHueTheme, palette.primary)
    val transition = rememberInfiniteTransition(label = "maya_orb")

    val breatheDuration = when (mode) {
        OrbVisualMode.LISTENING -> 900
        OrbVisualMode.SPEAKING -> 750
        OrbVisualMode.THINKING -> 1100
        OrbVisualMode.IDLE -> 3200
    }
    val breatheState = transition.animateFloat(
        initialValue = 0.90f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(breatheDuration, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathe",
    )
    val rotationState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (mode == OrbVisualMode.THINKING) 3600 else 11000,
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ring_spin",
    )
    val outerDashEffect = remember(orbStyle) {
        when (orbStyle) {
            "neural_core", "jarvis_3d", "friday" -> PathEffect.dashPathEffect(floatArrayOf(28f, 16f, 10f, 16f))
            "shard", "ultron_3d" -> PathEffect.dashPathEffect(floatArrayOf(40f, 14f))
            else -> PathEffect.dashPathEffect(floatArrayOf(54f, 18f))
        }
    }
    val innerDashEffect = remember {
        PathEffect.dashPathEffect(floatArrayOf(18f, 22f))
    }
    val particles = remember {
        List(16) { idx ->
            val angle = (idx * 22.5f)
            val dist = 0.56f + (idx % 3) * 0.14f
            val r = 2.2f + (idx % 4) * 1.1f
            Triple(angle, dist, r)
        }
    }

    val context = LocalContext.current
    val avatarResId = remember(avatarDrawableName) {
        val id = context.resources.getIdentifier(avatarDrawableName, "drawable", context.packageName)
        if (id != 0) id else R.drawable.agent_technologist
    }
    val talkDesc = stringResource(R.string.cd_mic_orb)

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .testTag("home_maya_orb")
            .semantics { contentDescription = talkDesc }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val breathe = breatheState.value
            val rotation = rotationState.value
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val maxR = this.size.minDimension / 2f

            // Ambient radial halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreColor.copy(alpha = if (mode == OrbVisualMode.IDLE) 0.28f else 0.48f),
                        secondaryColor.copy(alpha = 0.14f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = maxR,
                ),
                radius = maxR,
                center = center,
            )

            // Spotlight particles
            if (showRays) {
                particles.forEachIndexed { idx, (baseAngle, distFrac, dotRadius) ->
                    val theta = ((baseAngle + rotation * if (idx % 2 == 0) 0.35f else -0.25f) * PI / 180.0)
                    val px = center.x + (cos(theta) * maxR * distFrac * breathe).toFloat()
                    val py = center.y + (sin(theta) * maxR * distFrac * breathe).toFloat()
                    drawCircle(
                        color = (if (idx % 2 == 0) coreColor else secondaryColor).copy(alpha = 0.65f),
                        radius = dotRadius * density / 2.2f,
                        center = Offset(px, py),
                    )
                }
            }

            // Outer HUD rings
            val ringRadius = maxR * 0.72f * breathe
            rotate(degrees = rotation, pivot = center) {
                drawCircle(
                    color = coreColor.copy(alpha = 0.55f),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(
                        width = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = outerDashEffect,
                    ),
                )
            }

            rotate(degrees = -rotation * 1.4f, pivot = center) {
                drawCircle(
                    color = secondaryColor.copy(alpha = 0.45f),
                    radius = maxR * 0.58f * (2f - breathe),
                    center = center,
                    style = Stroke(
                        width = 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = innerDashEffect,
                    ),
                )
            }

            if (!showAvatar) {
                // Core glowing sphere
                val coreR = maxR * 0.44f * breathe
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.92f),
                            coreColor,
                            secondaryColor.copy(alpha = 0.90f),
                        ),
                        center = Offset(center.x - coreR * 0.25f, center.y - coreR * 0.25f),
                        radius = coreR * 1.25f,
                    ),
                    radius = coreR,
                    center = center,
                )
            }
        }

        if (showAvatar) {
            Box(
                modifier = Modifier
                    .size(size * 0.52f)
                    .clip(CircleShape)
                    .background(palette.surface.copy(alpha = 0.9f))
                    .padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = avatarResId),
                    contentDescription = "Maya character avatar",
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}
