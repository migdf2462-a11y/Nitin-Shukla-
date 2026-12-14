package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders contextual animated stage props synchronized with Maya's articulated rig:
 * - Working mode: translucent holographic coding/planning laptop under Maya's typing hands
 *   with animated active keycaps and live glowing screen motifs (cyber-cyan or festive gold).
 * - Diwali mode: warm flickering golden Diya near Maya's celebratory gesture + floating
 *   Diwali sparkler/marigold embers across the portrait aura.
 * - Thinking mode: luminous drifting thought-sparks beside Maya's temple.
 */
@Composable
internal fun MayaStagePropsOverlay(
    poseProvider: () -> MayaPoseFrame,
    phaseProvider: () -> Float,
    primaryColorProvider: () -> Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val pose = poseProvider()
        val hasLaptop = pose.laptopVisibility > 0.02f
        val hasDiwali = pose.diwaliFestiveGlow > 0.02f
        val hasThinking = pose.thinkWeight > 0.04f
        if (!hasLaptop && !hasDiwali && !hasThinking) return@Canvas

        val phaseSec = phaseProvider()
        val primaryColor = primaryColorProvider()
        val sx = size.width / MayaArticulatedRigMath.REF_W
        val sy = size.height / MayaArticulatedRigMath.REF_H

        // 1. Floating Thinking Orbs beside head
        if (hasThinking) {
            val w = pose.thinkWeight
            val headBase = MayaArticulatedRigMath.deformHeadTorsoPoint(355f, 158f, pose)
            for (i in 0..2) {
                val p = phaseSec * 1.9f + i * 2.1f
                val rise = ((sin(p) + 1f) * 0.5f)
                val ox = (headBase.x + i * 16f + sin(p * 1.2f) * 7f) * sx
                val oy = (headBase.y - i * 15f - rise * 14f) * sy
                val r = (3.8f + i * 2.0f) * sx * (0.85f + 0.2f * rise)
                val a = (w * (0.35f + 0.48f * rise)).coerceIn(0f, 0.9f)
                drawCircle(
                    color = primaryColor.copy(alpha = a * 0.35f),
                    radius = r * 2.3f,
                    center = Offset(ox, oy),
                )
                drawCircle(
                    color = Color.White.copy(alpha = a),
                    radius = r,
                    center = Offset(ox, oy),
                )
            }
        }

        // 2. Translucent Holographic Typing Laptop (when Working / Coding / Diwali Planning)
        if (hasLaptop) {
            val alpha = pose.laptopVisibility.coerceIn(0f, 1f)
            val isDiwaliWork = pose.diwaliFestiveGlow > 0.25f
            val accent = if (isDiwaliWork) Color(0xFFFFB74D) else Color(0xFF38BDF8)
            val secondaryAccent = if (isDiwaliWork) Color(0xFFFF6E40) else Color(0xFF818CF8)

            // Center right below Maya's animated left & right typing wrists
            val cx = 283f * sx
            val deckTopY = 486f * sy
            val deckBotY = 548f * sy
            val topHalfW = 114f * sx
            val botHalfW = 136f * sx

            // Warm laptop upward illumination cast toward chest/hands
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.28f * alpha),
                        accent.copy(alpha = 0.10f * alpha),
                        Color.Transparent,
                    ),
                    center = Offset(cx, deckTopY),
                    radius = 165f * sx,
                ),
                radius = 165f * sx,
                center = Offset(cx, deckTopY),
            )

            // Holographic upright screen card floating neatly behind keyboard deck (translucent so Maya stays visible)
            val scrH = 66f * sy
            val scrW = 176f * sx
            val scrTopLeft = Offset(cx - scrW * 0.5f, deckTopY - scrH + 6f * sy)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0A1429).copy(alpha = 0.72f * alpha),
                        Color(0xFF0E1D3B).copy(alpha = 0.80f * alpha),
                    ),
                    startY = scrTopLeft.y,
                    endY = scrTopLeft.y + scrH,
                ),
                topLeft = scrTopLeft,
                size = Size(scrW, scrH),
                cornerRadius = CornerRadius(10f * sx, 10f * sx),
            )
            drawRoundRect(
                color = accent.copy(alpha = 0.75f * alpha),
                topLeft = scrTopLeft,
                size = Size(scrW, scrH),
                cornerRadius = CornerRadius(10f * sx, 10f * sx),
                style = Stroke(width = 1.6f * sx),
            )

            if (isDiwaliWork) {
                // Miniature glowing Diya / festive rangoli lines on the laptop screen
                val diyaCx = cx
                val diyaCy = scrTopLeft.y + scrH * 0.62f
                val flicker = 0.85f + 0.15f * sin(phaseSec * 11f)
                drawCircle(
                    color = Color(0xFFFFD54F).copy(alpha = 0.85f * alpha * flicker),
                    radius = 9f * sx,
                    center = Offset(diyaCx, diyaCy - 14f * sy),
                )
                drawOval(
                    color = Color(0xFFFF8F00).copy(alpha = 0.9f * alpha),
                    topLeft = Offset(diyaCx - 16f * sx, diyaCy - 4f * sy),
                    size = Size(32f * sx, 11f * sy),
                )
                for (row in 0..2) {
                    val lineW = (44f + (row % 2) * 24f) * sx
                    drawLine(
                        color = accent.copy(alpha = 0.65f * alpha),
                        start = Offset(scrTopLeft.x + 14f * sx, scrTopLeft.y + (16f + row * 14f) * sy),
                        end = Offset(scrTopLeft.x + 14f * sx + lineW * 0.5f, scrTopLeft.y + (16f + row * 14f) * sy),
                        strokeWidth = 2.2f * sx,
                    )
                }
            } else {
                // Animated flowing code lines on translucent laptop display
                for (row in 0..3) {
                    val indent = if (row % 2 == 1) 12f * sx else 0f
                    val animFill = 0.55f + 0.45f * sin(phaseSec * 4.5f + row * 1.1f).coerceAtLeast(0f)
                    val lineLen = (68f + (row % 3) * 26f) * sx * animFill
                    drawLine(
                        color = (if (row % 2 == 0) accent else secondaryAccent).copy(alpha = 0.78f * alpha),
                        start = Offset(scrTopLeft.x + 14f * sx + indent, scrTopLeft.y + (15f + row * 13f) * sy),
                        end = Offset(scrTopLeft.x + 14f * sx + indent + lineLen, scrTopLeft.y + (15f + row * 13f) * sy),
                        strokeWidth = 2.4f * sx,
                    )
                }
            }

            // Sleek angled Keyboard Deck right under Maya's fingertips
            val deckPath = Path().apply {
                moveTo(cx - topHalfW, deckTopY)
                lineTo(cx + topHalfW, deckTopY)
                lineTo(cx + botHalfW, deckBotY)
                lineTo(cx - botHalfW, deckBotY)
                close()
            }
            drawPath(
                path = deckPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0F1B36).copy(alpha = 0.88f * alpha),
                        Color(0xFF17274A).copy(alpha = 0.94f * alpha),
                    ),
                ),
            )
            drawPath(
                path = deckPath,
                color = accent.copy(alpha = 0.65f * alpha),
                style = Stroke(width = 1.5f * sx),
            )

            // Animated Illuminated Key Rows reacting to left/right typing phase
            for (r in 0..2) {
                val frac = (r + 0.5f) / 3.2f
                val rowY = deckTopY + (deckBotY - deckTopY) * (0.18f + frac * 0.66f)
                val rowHalfW = (topHalfW + (botHalfW - topHalfW) * frac) * 0.86f
                val keys = 10
                val keyW = (rowHalfW * 2f) / keys
                for (k in 0 until keys) {
                    val isLeftSide = k < keys / 2
                    val keyActive = if (isLeftSide) {
                        ((k + r) % 3 == ((phaseSec * 7f).toInt() % 3)) && pose.typingPhaseLeft > 0.55f
                    } else {
                        ((k + r) % 3 == ((phaseSec * 7.5f + 1f).toInt() % 3)) && pose.typingPhaseRight > 0.55f
                    }
                    val kx = cx - rowHalfW + k * keyW + keyW * 0.14f
                    drawRoundRect(
                        color = if (keyActive) {
                            accent.copy(alpha = 0.88f * alpha)
                        } else {
                            Color(0xFF93C5FD).copy(alpha = 0.20f * alpha)
                        },
                        topLeft = Offset(kx, rowY),
                        size = Size(keyW * 0.72f, 7.5f * sy),
                        cornerRadius = CornerRadius(2.5f * sx, 2.5f * sx),
                    )
                }
            }
        }
    }
}

/**
 * Foreground festive Diwali Diya flame & floating golden marigold embers hovering cleanly
 * near Maya's raised celebratory hand (or beside her Diwali workspace laptop).
 */
@Composable
internal fun MayaDiwaliFestiveOverlay(
    poseProvider: () -> MayaPoseFrame,
    phaseProvider: () -> Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val pose = poseProvider()
        if (pose.diwaliFestiveGlow <= 0.02f) return@Canvas

        val phaseSec = phaseProvider()
        val sx = size.width / MayaArticulatedRigMath.REF_W
        val sy = size.height / MayaArticulatedRigMath.REF_H
        val gAlpha = pose.diwaliFestiveGlow.coerceIn(0f, 1f)
        val diyaScale = (1f - pose.workWeight * 0.35f)
        val dx = if (pose.workWeight > 0.4f) 422f * sx else pose.diyaOrbX * sx
        val dy = if (pose.workWeight > 0.4f) 468f * sy else pose.diyaOrbY * sy
        val flicker = 0.88f + 0.12f * sin(phaseSec * 12.5f)

        // Warm golden Diya ambient halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFD54F).copy(alpha = 0.42f * gAlpha * flicker),
                    Color(0xFFFF8F00).copy(alpha = 0.18f * gAlpha),
                    Color.Transparent,
                ),
                center = Offset(dx, dy - 10f * sy),
                radius = 52f * sx * diyaScale,
            ),
            radius = 52f * sx * diyaScale,
            center = Offset(dx, dy - 10f * sy),
        )

        // Brass Diya Bowl
        val bowlW = 32f * sx * diyaScale
        val bowlH = 12f * sy * diyaScale
        drawOval(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color(0xFFB45309).copy(alpha = gAlpha),
                    Color(0xFFF59E0B).copy(alpha = gAlpha),
                    Color(0xFFD97706).copy(alpha = gAlpha),
                ),
            ),
            topLeft = Offset(dx - bowlW * 0.5f, dy),
            size = Size(bowlW, bowlH),
        )

        // Teardrop Flickering Flame
        val swayX = sin(phaseSec * 8.2f) * 2.2f * sx
        val flameTopY = dy - (20f * sy * diyaScale * flicker)
        val flamePath = Path().apply {
            moveTo(dx, dy + 2f * sy)
            quadraticTo(dx - 8f * sx * diyaScale, dy - 9f * sy * diyaScale, dx + swayX, flameTopY)
            quadraticTo(dx + 8f * sx * diyaScale, dy - 9f * sy * diyaScale, dx, dy + 2f * sy)
            close()
        }
        drawPath(
            path = flamePath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFFFFDE7).copy(alpha = 0.96f * gAlpha),
                    Color(0xFFFFC107).copy(alpha = 0.92f * gAlpha),
                    Color(0xFFFF6D00).copy(alpha = 0.86f * gAlpha),
                ),
            ),
        )

        // Floating Festive Marigold / Golden Embers around Maya
        for (i in 0 until 12) {
            val angle = phaseSec * (0.7f + (i % 3) * 0.25f) + i * (2f * PI.toFloat() / 12f)
            val orbitR = (108f + (i % 4) * 32f) * sx
            val px = (280f * sx) + cos(angle) * orbitR
            val driftY = sin(phaseSec * 1.6f + i * 0.9f) * 28f * sy
            val py = (150f + (i * 38f) % 410f) * sy + driftY
            val sparkAlpha = gAlpha * (0.35f + 0.55f * (0.5f + 0.5f * sin(phaseSec * 4.5f + i)))
            val r = (2.0f + (i % 3) * 1.1f) * sx
            drawCircle(
                color = Color(0xFFFFD54F).copy(alpha = sparkAlpha * 0.35f),
                radius = r * 2.6f,
                center = Offset(px, py),
            )
            drawCircle(
                color = if (i % 2 == 0) Color(0xFFFFF8E1).copy(alpha = sparkAlpha) else Color(0xFFFFB74D).copy(alpha = sparkAlpha),
                radius = r,
                center = Offset(px, py),
            )
        }
    }
}
