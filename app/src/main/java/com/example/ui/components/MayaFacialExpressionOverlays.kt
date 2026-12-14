package com.example.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.control.MayaEmotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.random.Random

private class MouthRenderCache {
    var cachedW: Float = -1f
    var skinBlur: BlurMaskFilter? = null
    var lipBlur: BlurMaskFilter? = null
    var shadowBlur: BlurMaskFilter? = null
    var cavityBlur: BlurMaskFilter? = null
    var innerDetailBlur: BlurMaskFilter? = null

    fun ensure(w: Float) {
        if (w == cachedW && (skinBlur != null || MayaEmulatorDetector.isLikelyEmulator)) return
        cachedW = w
        if (MayaEmulatorDetector.isLikelyEmulator) {
            skinBlur = null
            lipBlur = null
            shadowBlur = null
            cavityBlur = null
            innerDetailBlur = null
            return
        }
        val scale = (w / 560f).coerceAtLeast(0.5f)
        skinBlur = BlurMaskFilter((2.6f * scale).coerceIn(1.5f, 9.5f), BlurMaskFilter.Blur.NORMAL)
        lipBlur = BlurMaskFilter((1.10f * scale).coerceIn(0.65f, 4.2f), BlurMaskFilter.Blur.NORMAL)
        shadowBlur = BlurMaskFilter((1.65f * scale).coerceIn(0.95f, 6.0f), BlurMaskFilter.Blur.NORMAL)
        cavityBlur = BlurMaskFilter((0.55f * scale).coerceIn(0.35f, 2.2f), BlurMaskFilter.Blur.NORMAL)
        innerDetailBlur = BlurMaskFilter((0.60f * scale).coerceIn(0.35f, 2.3f), BlurMaskFilter.Blur.NORMAL)
    }
}

@Composable
internal fun MayaLipSyncOverlay(
    isSpeaking: Boolean,
    emotion: MayaEmotion,
    poseProvider: () -> MayaPoseFrame,
    mouthOpennessFlow: StateFlow<Float>,
    mouthRoundnessFlow: StateFlow<Float>,
    modifier: Modifier = Modifier,
) {
    val rawMouth by mouthOpennessFlow.collectAsStateWithLifecycle()
    val rawRound by mouthRoundnessFlow.collectAsStateWithLifecycle()
    val emotionOpenMultiplier = when (emotion) {
        MayaEmotion.HAPPY, MayaEmotion.PLAYFUL -> 1.08f
        MayaEmotion.CARING -> 0.90f
        MayaEmotion.THINKING -> 0.84f
        MayaEmotion.NEUTRAL -> 1.0f
    }
    val targetOpen = if (isSpeaking) (rawMouth * emotionOpenMultiplier).coerceIn(0f, 1f) else 0f
    val targetRound = if (isSpeaking) rawRound.coerceIn(0f, 1f) else 0.25f

    val smoothMouthState = animateFloatAsState(
        targetValue = targetOpen,
        animationSpec = if (isSpeaking) {
            tween(durationMillis = 42, easing = FastOutSlowInEasing)
        } else {
            tween(durationMillis = 115, easing = FastOutSlowInEasing)
        },
        label = "smooth_mouth_open",
    )
    val smoothRoundState = animateFloatAsState(
        targetValue = targetRound,
        animationSpec = tween(durationMillis = 72, easing = FastOutSlowInEasing),
        label = "smooth_mouth_round",
    )

    val skinMaskPath = remember { android.graphics.Path() }
    val chinShadowPath = remember { android.graphics.Path() }
    val lowerLipPath = remember { android.graphics.Path() }
    val lipSheenPath = remember { android.graphics.Path() }
    val cavityPath = remember { android.graphics.Path() }
    val innerShadowPath = remember { android.graphics.Path() }
    val teethPath = remember { android.graphics.Path() }
    val tonguePath = remember { android.graphics.Path() }
    val smileLinePath = remember { android.graphics.Path() }
    val renderCache = remember { MouthRenderCache() }

    val softSkinPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val softLipPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val cavityPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val detailPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val smilePaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
    }

    Canvas(modifier = modifier) {
        val pose = poseProvider()
        val op = smoothMouthState.value.coerceIn(0f, 1f)
        val smileLift = pose.mouthSmileLift.coerceIn(0f, 1f)
        if (op <= 0.02f && smileLift <= 0.12f) return@Canvas
        val rnd = smoothRoundState.value.coerceIn(0f, 1f)

        val w = size.width
        val h = size.height
        val sx = w / MayaArticulatedRigMath.REF_W
        val sy = h / MayaArticulatedRigMath.REF_H
        val scale = sx.coerceAtLeast(0.5f)
        renderCache.ensure(w)

        // Anchor mouth corners tightly to head deformation transform
        val p0Ref = MayaArticulatedRigMath.deformHeadTorsoPoint(264.5f, 171.8f, pose)
        val p1Ref = MayaArticulatedRigMath.deformHeadTorsoPoint(298.5f, 160.2f, pose)
        val p0x = p0Ref.x * sx
        val p0y = p0Ref.y * sy
        val p1x = p1Ref.x * sx
        val p1y = p1Ref.y * sy

        val dx = p1x - p0x
        val dy = p1y - p0y
        val len = hypot(dx, dy).coerceAtLeast(1f)
        val ux = dx / len
        val uy = dy / len
        val nx = -uy
        val ny = ux

        val midChordX = 0.5f * (p0x + p1x)
        val midChordY = 0.5f * (p0y + p1y)

        // Subtle warm smile corner extension when Happy / Diwali / Caring
        if (smileLift > 0.12f) {
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                val lift = smileLift * 2.2f * scale
                val spread = smileLift * 2.1f * scale
                smileLinePath.reset()
                smileLinePath.moveTo(p0x + ux * (1.2f * scale), p0y + uy * (1.2f * scale) + nx * (1.5f * scale))
                smileLinePath.quadTo(
                    p0x - ux * (spread * 0.5f) - nx * (lift * 0.45f),
                    p0y - uy * (spread * 0.5f) - ny * (lift * 0.45f),
                    p0x - ux * spread - nx * lift,
                    p0y - uy * spread - ny * lift,
                )
                smileLinePath.moveTo(p1x - ux * (1.2f * scale), p1y - uy * (1.2f * scale) + nx * (1.5f * scale))
                smileLinePath.quadTo(
                    p1x + ux * (spread * 0.5f) - nx * (lift * 0.45f),
                    p1y + uy * (spread * 0.5f) - ny * (lift * 0.45f),
                    p1x + ux * spread - nx * lift,
                    p1y + uy * spread - ny * lift,
                )
                smilePaint.color = 0xFF9C4D46.toInt()
                smilePaint.alpha = (smileLift * 145f).toInt().coerceIn(0, 150)
                smilePaint.strokeWidth = (1.1f * scale).coerceIn(0.8f, 3.0f)
                smilePaint.maskFilter = renderCache.lipBlur
                nc.drawPath(smileLinePath, smilePaint)
            }
        }

        if (op <= 0.02f) return@Canvas
        val blend = (op * 2.8f).coerceIn(0f, 1f)

        val uMid = (2.8f - 0.55f * op) * scale
        val openGap = (0.4f + 8.3f * op) * (1f - 0.14f * rnd) * scale
        val lMid = uMid + openGap

        val uCtrlD = uMid / 0.75f
        val lCtrlD = lMid / 0.75f

        val cornerTuck = (0.4f + 2.2f * rnd) * op * scale
        val cp0x = p0x + ux * (1.8f * scale + cornerTuck)
        val cp0y = p0y + uy * (1.8f * scale + cornerTuck)
        val cp1x = p1x - ux * (1.8f * scale + cornerTuck)
        val cp1y = p1y - uy * (1.8f * scale + cornerTuck)

        val wSpan = hypot(cp1x - cp0x, cp1y - cp0y).coerceAtLeast(1f)

        val uOff = wSpan * (0.28f - 0.04f * rnd)
        val uC1x = cp0x + ux * uOff + nx * uCtrlD
        val uC1y = cp0y + uy * uOff + ny * uCtrlD
        val uC2x = cp1x - ux * uOff + nx * uCtrlD
        val uC2y = cp1y - uy * uOff + ny * uCtrlD

        val lOff = wSpan * (0.24f - 0.02f * rnd)
        val lC1x = cp0x + ux * lOff + nx * lCtrlD
        val lC1y = cp0y + uy * lOff + ny * lCtrlD
        val lC2x = cp1x - ux * lOff + nx * lCtrlD
        val lC2y = cp1y - uy * lOff + ny * lCtrlD

        val lipThickMid = (4.8f + 0.55f * rnd - 0.35f * op) * scale
        val loMid = lMid + lipThickMid
        val loCtrlD = loMid / 0.75f

        val lp0x = p0x + ux * (1.0f * scale + cornerTuck * 0.65f)
        val lp0y = p0y + uy * (1.0f * scale + cornerTuck * 0.65f)
        val lp1x = p1x - ux * (1.0f * scale + cornerTuck * 0.65f)
        val lp1y = p1y - uy * (1.0f * scale + cornerTuck * 0.65f)

        val loC1x = lp0x + ux * (wSpan * 0.22f) + nx * loCtrlD
        val loC1y = lp0y + uy * (wSpan * 0.22f) + ny * loCtrlD
        val loC2x = lp1x - ux * (wSpan * 0.22f) + nx * loCtrlD
        val loC2y = lp1y - uy * (wSpan * 0.22f) + ny * loCtrlD

        val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()

        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas

            if (op > 0.03f) {
                val maskAlpha = ((((op - 0.03f) / 0.97f) * 1.35f).coerceIn(0f, 0.94f) * 255f).toInt()
                val sp0x = p0x - ux * (1.0f * scale)
                val sp0y = p0y - uy * (1.0f * scale)
                val sp1x = p1x + ux * (1.0f * scale)
                val sp1y = p1y + uy * (1.0f * scale)
                val skinTopX = midChordX + nx * (uMid + 1.0f * scale)
                val skinTopY = midChordY + ny * (uMid + 1.0f * scale)
                val skinBotX = midChordX + nx * (loMid * 1.65f + 2.4f * scale)
                val skinBotY = midChordY + ny * (loMid * 1.65f + 2.4f * scale)

                skinMaskPath.reset()
                skinMaskPath.moveTo(sp0x, sp0y)
                skinMaskPath.quadTo(skinTopX, skinTopY, sp1x, sp1y)
                skinMaskPath.quadTo(skinBotX, skinBotY, sp0x, sp0y)
                skinMaskPath.close()

                softSkinPaint.color = 0xFFDFB7A9.toInt()
                softSkinPaint.alpha = maskAlpha
                softSkinPaint.maskFilter = renderCache.skinBlur
                nc.drawPath(skinMaskPath, softSkinPaint)
            }

            val shP0x = lp0x + ux * (4.0f * scale) + nx * (1.0f * scale)
            val shP0y = lp0y + uy * (4.0f * scale) + ny * (1.0f * scale)
            val shP1x = lp1x - ux * (4.0f * scale) + nx * (1.0f * scale)
            val shP1y = lp1y - uy * (4.0f * scale) + ny * (1.0f * scale)
            val shTopX = midChordX + nx * (loMid * 1.90f)
            val shTopY = midChordY + ny * (loMid * 1.90f)
            val shBotX = midChordX + nx * ((loMid + 3.0f * scale) * 1.95f)
            val shBotY = midChordY + ny * ((loMid + 3.0f * scale) * 1.95f)
            chinShadowPath.reset()
            chinShadowPath.moveTo(shP0x, shP0y)
            chinShadowPath.quadTo(shTopX, shTopY, shP1x, shP1y)
            chinShadowPath.quadTo(shBotX, shBotY, shP0x, shP0y)
            chinShadowPath.close()

            softLipPaint.color = 0xFFC48F81.toInt()
            softLipPaint.alpha = (96f * blend).toInt()
            softLipPaint.maskFilter = renderCache.shadowBlur
            nc.drawPath(chinShadowPath, softLipPaint)

            cavityPath.reset()
            cavityPath.moveTo(cp0x, cp0y)
            cavityPath.cubicTo(uC1x, uC1y, uC2x, uC2y, cp1x, cp1y)
            cavityPath.cubicTo(lC2x, lC2y, lC1x, lC1y, cp0x, cp0y)
            cavityPath.close()

            cavityPaint.color = 0xFF581E26.toInt()
            cavityPaint.alpha = (247f * blend).toInt()
            cavityPaint.maskFilter = renderCache.cavityBlur
            nc.drawPath(cavityPath, cavityPaint)

            nc.save()
            nc.clipPath(cavityPath)
            detailPaint.maskFilter = renderCache.innerDetailBlur

            val midCavX = midChordX + nx * (uMid + openGap * 0.50f)
            val midCavY = midChordY + ny * (uMid + openGap * 0.50f)
            val cavRx = wSpan * 0.36f
            val cavRy = maxOf(1.4f * scale, openGap * 0.44f)
            nc.save()
            nc.rotate(angleDeg, midCavX, midCavY)
            detailPaint.color = 0xFF2E0D14.toInt()
            detailPaint.alpha = (224f * blend).toInt()
            innerShadowPath.reset()
            innerShadowPath.addOval(
                midCavX - cavRx,
                midCavY - cavRy,
                midCavX + cavRx,
                midCavY + cavRy,
                android.graphics.Path.Direction.CW,
            )
            nc.drawPath(innerShadowPath, detailPaint)
            nc.restore()

            if (op > 0.45f) {
                val ta = (((op - 0.45f) / 0.55f).coerceIn(0f, 1f) * 126f).toInt()
                val midTX = midChordX + nx * (lMid - 0.4f * scale)
                val midTY = midChordY + ny * (lMid - 0.4f * scale)
                val tRx = 5.6f * (1f - 0.18f * rnd) * scale
                val tRy = (1.6f + 1.6f * op) * scale

                nc.save()
                nc.rotate(angleDeg, midTX, midTY)
                detailPaint.color = 0xFFB0545A.toInt()
                detailPaint.alpha = ta
                tonguePath.reset()
                tonguePath.addOval(
                    midTX - tRx,
                    midTY - tRy,
                    midTX + tRx,
                    midTY + tRy,
                    android.graphics.Path.Direction.CW,
                )
                nc.drawPath(tonguePath, detailPaint)
                nc.restore()
            }

            if (op > 0.10f) {
                val teethVis = ((0.55f + 0.25f * op) * (1f - 0.48f * rnd)).coerceIn(0f, 0.82f)
                val tea = (teethVis * blend * 255f).toInt()
                val ep0x = cp0x + ux * (3.2f * scale)
                val ep0y = cp0y + uy * (3.2f * scale)
                val ep1x = cp1x - ux * (3.2f * scale)
                val ep1y = cp1y - uy * (3.2f * scale)
                val teethDrop = minOf(2.0f * scale, openGap * 0.28f + 0.3f * scale)
                val tTopX = midChordX + nx * (uMid * 1.40f)
                val tTopY = midChordY + ny * (uMid * 1.40f)
                val tBotX = midChordX + nx * ((uMid + teethDrop) * 1.85f)
                val tBotY = midChordY + ny * ((uMid + teethDrop) * 1.85f)

                teethPath.reset()
                teethPath.moveTo(ep0x, ep0y)
                teethPath.quadTo(tTopX, tTopY, ep1x, ep1y)
                teethPath.quadTo(tBotX, tBotY, ep0x, ep0y)
                teethPath.close()

                detailPaint.color = 0xFFF4EAE4.toInt()
                detailPaint.alpha = tea
                nc.drawPath(teethPath, detailPaint)
            }
            nc.restore()

            lowerLipPath.reset()
            lowerLipPath.moveTo(lp0x, lp0y)
            lowerLipPath.cubicTo(
                lC1x - nx * (0.3f * scale),
                lC1y - ny * (0.3f * scale),
                lC2x - nx * (0.3f * scale),
                lC2y - ny * (0.3f * scale),
                lp1x,
                lp1y,
            )
            lowerLipPath.cubicTo(loC2x, loC2y, loC1x, loC1y, lp0x, lp0y)
            lowerLipPath.close()

            softLipPaint.color = when (emotion) {
                MayaEmotion.HAPPY, MayaEmotion.PLAYFUL -> 0xFFD07468.toInt()
                MayaEmotion.CARING -> 0xFFC56C63.toInt()
                else -> 0xFFC77064.toInt()
            }
            softLipPaint.alpha = (247f * blend).toInt()
            softLipPaint.maskFilter = renderCache.lipBlur
            nc.drawPath(lowerLipPath, softLipPaint)

            val hp0x = lp0x + ux * (wSpan * 0.24f)
            val hp0y = lp0y + uy * (wSpan * 0.24f)
            val hp1x = lp1x - ux * (wSpan * 0.24f)
            val hp1y = lp1y - uy * (wSpan * 0.24f)
            val hMidInX = midChordX + nx * ((lMid + lipThickMid * 0.22f) * 1.85f)
            val hMidInY = midChordY + ny * ((lMid + lipThickMid * 0.22f) * 1.85f)
            val hMidOutX = midChordX + nx * ((lMid + lipThickMid * 0.68f) * 1.85f)
            val hMidOutY = midChordY + ny * ((lMid + lipThickMid * 0.68f) * 1.85f)

            lipSheenPath.reset()
            lipSheenPath.moveTo(hp0x, hp0y)
            lipSheenPath.quadTo(hMidInX, hMidInY, hp1x, hp1y)
            lipSheenPath.quadTo(hMidOutX, hMidOutY, hp0x, hp0y)
            lipSheenPath.close()

            softLipPaint.color = 0xFFEBA89A.toInt()
            softLipPaint.alpha = (142f * blend).toInt()
            nc.drawPath(lipSheenPath, softLipPaint)
        }
    }
}

/**
 * Adds lively anime-realism micro-expressions on Maya's eyes, eyebrows, and cheeks:
 * - Expressive arched eyebrows lifting on Listening / Talking / Happy and subtly knitting on Thinking / Working
 * - Dynamic iris catchlight sparkle & subtle pupil gaze tracking
 * - Soft rosy cheek blush warmth on Happy / Caring / Diwali
 */
private class EyeGazeRenderCache {
    var cachedW: Float = -1f
    var browBlur: BlurMaskFilter? = null
    var smileBlur: BlurMaskFilter? = null
    val normalBlushShader: RadialGradient = RadialGradient(
        0f,
        0f,
        1f,
        intArrayOf(0xFFFF7A88.toInt(), 0x00FF7A88),
        floatArrayOf(0.15f, 1.0f),
        Shader.TileMode.CLAMP,
    )
    val diwaliBlushShader: RadialGradient = RadialGradient(
        0f,
        0f,
        1f,
        intArrayOf(0xFFFF8F7A.toInt(), 0x00FF8F7A),
        floatArrayOf(0.15f, 1.0f),
        Shader.TileMode.CLAMP,
    )

    fun ensure(w: Float, scale: Float) {
        if (w == cachedW && (browBlur != null || MayaEmulatorDetector.isLikelyEmulator)) return
        cachedW = w
        if (MayaEmulatorDetector.isLikelyEmulator) {
            browBlur = null
            smileBlur = null
            return
        }
        browBlur = BlurMaskFilter((1.2f * scale).coerceIn(0.6f, 4f), BlurMaskFilter.Blur.NORMAL)
        smileBlur = BlurMaskFilter((1.9f * scale).coerceIn(0.8f, 6f), BlurMaskFilter.Blur.NORMAL)
    }
}

@Composable
internal fun MayaEyeGazeBrowBlushOverlay(
    poseProvider: () -> MayaPoseFrame,
    modifier: Modifier = Modifier,
) {
    val browPath = remember { android.graphics.Path() }
    val blushPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val browPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND
            color = 0xFF422720.toInt()
        }
    }
    val catchlightPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
            color = 0xFFFFFFFF.toInt()
        }
    }
    val eyeSmilePaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
            color = 0xFFD9AA9A.toInt()
        }
    }
    val renderCache = remember { EyeGazeRenderCache() }

    Canvas(modifier = modifier) {
        val pose = poseProvider()
        val w = size.width
        val h = size.height
        val sx = w / MayaArticulatedRigMath.REF_W
        val sy = h / MayaArticulatedRigMath.REF_H
        val scale = sx.coerceAtLeast(0.5f)
        renderCache.ensure(w, scale)

        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas

            // 1. Rosy warm cheek blush anchored to cheeks (cached unit RadialGradient, 0 allocations, 0 BlurMaskFilter)
            val blushAlpha = (pose.cheekBlush * 105f).toInt().coerceIn(0, 120)
            if (blushAlpha > 4) {
                val lCheek = MayaArticulatedRigMath.deformHeadTorsoPoint(236f, 154f, pose)
                val rCheek = MayaArticulatedRigMath.deformHeadTorsoPoint(306f, 140f, pose)
                val radL = 16.0f * scale
                val radR = 15.0f * scale
                blushPaint.shader = if (pose.diwaliFestiveGlow > 0.35f) {
                    renderCache.diwaliBlushShader
                } else {
                    renderCache.normalBlushShader
                }
                blushPaint.alpha = blushAlpha

                nc.save()
                nc.translate(lCheek.x * sx, lCheek.y * sy)
                nc.scale(radL, radL)
                nc.drawCircle(0f, 0f, 1f, blushPaint)
                nc.restore()

                nc.save()
                nc.translate(rCheek.x * sx, rCheek.y * sy)
                nc.scale(radR, radR)
                nc.drawCircle(0f, 0f, 1f, blushPaint)
                nc.restore()
            }

            // 2. Subtle Iris Catchlight & Gaze Tracking (follows head deformation + gaze vector)
            val gx = pose.gazeX * 1.9f
            val gy = pose.gazeY * 1.4f
            val lEyeCatch = MayaArticulatedRigMath.deformHeadTorsoPoint(242.5f + gx, 134.8f + gy, pose)
            val rEyeCatch = MayaArticulatedRigMath.deformHeadTorsoPoint(293.0f + gx, 120.2f + gy, pose)
            val sparkleAlpha = (140 + (pose.happyWeight + pose.diwaliFestiveGlow) * 65f).toInt().coerceIn(90, 230)
            catchlightPaint.alpha = sparkleAlpha
            nc.drawCircle(lEyeCatch.x * sx, lEyeCatch.y * sy, (1.45f * scale).coerceIn(0.8f, 3.8f), catchlightPaint)
            nc.drawCircle(rEyeCatch.x * sx, rEyeCatch.y * sy, (1.45f * scale).coerceIn(0.8f, 3.8f), catchlightPaint)

            // 3. Cute Happy Eye-Smile Lower Cheek Lift ("Duchenne eye smile")
            if (pose.eyeSmile > 0.16f) {
                eyeSmilePaint.maskFilter = renderCache.smileBlur
                eyeSmilePaint.alpha = (pose.eyeSmile * 130f).toInt().coerceIn(0, 145)
                val liftPx = pose.eyeSmile * 2.8f
                val le0 = MayaArticulatedRigMath.deformHeadTorsoPoint(230.5f, 142.2f, pose)
                val leMid = MayaArticulatedRigMath.deformHeadTorsoPoint(243.5f, 144.8f - liftPx, pose)
                val le1 = MayaArticulatedRigMath.deformHeadTorsoPoint(256.5f, 138.0f, pose)
                val leBot = MayaArticulatedRigMath.deformHeadTorsoPoint(244.0f, 148.5f, pose)

                browPath.reset()
                browPath.moveTo(le0.x * sx, le0.y * sy)
                browPath.quadTo(leMid.x * sx, leMid.y * sy, le1.x * sx, le1.y * sy)
                browPath.quadTo(leBot.x * sx, leBot.y * sy, le0.x * sx, le0.y * sy)
                browPath.close()
                nc.drawPath(browPath, eyeSmilePaint)

                val re0 = MayaArticulatedRigMath.deformHeadTorsoPoint(281.5f, 128.5f, pose)
                val reMid = MayaArticulatedRigMath.deformHeadTorsoPoint(294.5f, 129.5f - liftPx, pose)
                val re1 = MayaArticulatedRigMath.deformHeadTorsoPoint(306.0f, 117.5f, pose)
                val reBot = MayaArticulatedRigMath.deformHeadTorsoPoint(295.5f, 132.5f, pose)
                browPath.reset()
                browPath.moveTo(re0.x * sx, re0.y * sy)
                browPath.quadTo(reMid.x * sx, reMid.y * sy, re1.x * sx, re1.y * sy)
                browPath.quadTo(reBot.x * sx, reBot.y * sy, re0.x * sx, re0.y * sy)
                browPath.close()
                nc.drawPath(browPath, eyeSmilePaint)
            }

            // 4. Expressive Eyebrow Lift / Knit
            if (kotlin.math.abs(pose.browRaise) > 0.06f) {
                val liftY = -pose.browRaise * 3.1f
                val browAlpha = (kotlin.math.abs(pose.browRaise) * 145f).toInt().coerceIn(0, 145)
                browPaint.alpha = browAlpha
                browPaint.strokeWidth = (1.5f * scale).coerceIn(1.0f, 3.8f)
                browPaint.maskFilter = renderCache.browBlur

                val lb0 = MayaArticulatedRigMath.deformHeadTorsoPoint(227f, 117f + liftY * 0.6f, pose)
                val lbM = MayaArticulatedRigMath.deformHeadTorsoPoint(242f, 111f + liftY, pose)
                val lb1 = MayaArticulatedRigMath.deformHeadTorsoPoint(256f, 112f + liftY * 0.4f, pose)
                browPath.reset()
                browPath.moveTo(lb0.x * sx, lb0.y * sy)
                browPath.quadTo(lbM.x * sx, lbM.y * sy, lb1.x * sx, lb1.y * sy)
                nc.drawPath(browPath, browPaint)

                val rb0 = MayaArticulatedRigMath.deformHeadTorsoPoint(277f, 105f + liftY * 0.4f, pose)
                val rbM = MayaArticulatedRigMath.deformHeadTorsoPoint(291f, 95f + liftY, pose)
                val rb1 = MayaArticulatedRigMath.deformHeadTorsoPoint(306f, 95f + liftY * 0.6f, pose)
                browPath.reset()
                browPath.moveTo(rb0.x * sx, rb0.y * sy)
                browPath.quadTo(rbM.x * sx, rbM.y * sy, rb1.x * sx, rb1.y * sy)
                nc.drawPath(browPath, browPaint)
            }
        }
    }
}

private val HumanEyeOpenEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

private data class EyeBlinkLandmarks(
    val p0x: Float,
    val p0y: Float,
    val p1x: Float,
    val p1y: Float,
    val cTopX: Float,
    val cTopY: Float,
    val cUpX: Float,
    val cUpY: Float,
    val cClosedX: Float,
    val cClosedY: Float,
    val cLowerOuterX: Float,
    val cLowerOuterY: Float,
    val cLowerOpenX: Float,
    val cLowerOpenY: Float,
    val gradTopArgb: Int,
    val gradMidArgb: Int,
    val gradBotArgb: Int,
    val lowerLidArgb: Int,
    val creaseArgb: Int,
    val isRightEyeOnScreen: Boolean,
)

private val MayaLeftEyeLandmarks = EyeBlinkLandmarks(
    p0x = 229.5f,
    p0y = 141.0f,
    p1x = 257.0f,
    p1y = 136.5f,
    cTopX = 242.0f,
    cTopY = 117.5f,
    cUpX = 241.8f,
    cUpY = 122.2f,
    cClosedX = 243.8f,
    cClosedY = 145.5f,
    cLowerOuterX = 244.0f,
    cLowerOuterY = 148.5f,
    cLowerOpenX = 243.8f,
    cLowerOpenY = 147.2f,
    gradTopArgb = 0xFFAE8274.toInt(),
    gradMidArgb = 0xFFC49788.toInt(),
    gradBotArgb = 0xFFB58478.toInt(),
    lowerLidArgb = 0xFFBA8579.toInt(),
    creaseArgb = 0xFF8C6154.toInt(),
    isRightEyeOnScreen = false,
)

private val MayaRightEyeLandmarks = EyeBlinkLandmarks(
    p0x = 281.0f,
    p0y = 127.5f,
    p1x = 306.5f,
    p1y = 115.5f,
    cTopX = 291.2f,
    cTopY = 98.5f,
    cUpX = 291.2f,
    cUpY = 104.5f,
    cClosedX = 295.8f,
    cClosedY = 128.8f,
    cLowerOuterX = 296.5f,
    cLowerOuterY = 131.5f,
    cLowerOpenX = 296.2f,
    cLowerOpenY = 130.4f,
    gradTopArgb = 0xFFA47B6E.toInt(),
    gradMidArgb = 0xFFC09385.toInt(),
    gradBotArgb = 0xFFB58478.toInt(),
    lowerLidArgb = 0xFFBD8A7E.toInt(),
    creaseArgb = 0xFF7F574C.toInt(),
    isRightEyeOnScreen = true,
)

private class EyeBlinkRenderCache {
    var cachedW: Float = -1f
    var cachedH: Float = -1f
    var skinBlur: BlurMaskFilter? = null
    var creaseBlur: BlurMaskFilter? = null
    var lashBlur: BlurMaskFilter? = null
    var leftLidShader: LinearGradient? = null
    var rightLidShader: LinearGradient? = null

    fun ensure(w: Float, h: Float) {
        if (w == cachedW && h == cachedH && leftLidShader != null) return
        cachedW = w
        cachedH = h
        val scale = (w / 560f).coerceAtLeast(0.5f)
        if (MayaEmulatorDetector.isLikelyEmulator) {
            skinBlur = null
            creaseBlur = null
            lashBlur = null
        } else {
            skinBlur = BlurMaskFilter((2.1f * scale).coerceIn(1.4f, 8.5f), BlurMaskFilter.Blur.NORMAL)
            creaseBlur = BlurMaskFilter((1.6f * scale).coerceIn(1.0f, 6.5f), BlurMaskFilter.Blur.NORMAL)
            lashBlur = BlurMaskFilter((0.75f * scale).coerceIn(0.5f, 3.0f), BlurMaskFilter.Blur.NORMAL)
        }
        leftLidShader = buildShader(MayaLeftEyeLandmarks, w, h, scale)
        rightLidShader = buildShader(MayaRightEyeLandmarks, w, h, scale)
    }

    private fun buildShader(e: EyeBlinkLandmarks, w: Float, h: Float, scale: Float): LinearGradient {
        val midX = (e.p0x + e.p1x) * 0.5f * (w / 560f)
        val midY = (e.p0y + e.p1y) * 0.5f * (h / 815f)
        return LinearGradient(
            midX,
            midY - 12.5f * scale,
            midX,
            midY + 9.0f * scale,
            intArrayOf(e.gradTopArgb, e.gradMidArgb, e.gradBotArgb),
            floatArrayOf(0.0f, 0.52f, 1.0f),
            Shader.TileMode.CLAMP,
        )
    }
}

@Composable
internal fun MayaEyeBlinkOverlay(
    isSpeaking: Boolean,
    isThinking: Boolean = false,
    poseProvider: () -> MayaPoseFrame,
    modifier: Modifier = Modifier,
) {
    val blinkProgress = remember { Animatable(0f) }
    val speakingRef = remember { mutableStateOf(isSpeaking) }
    val thinkingRef = remember { mutableStateOf(isThinking) }
    speakingRef.value = isSpeaking
    thinkingRef.value = isThinking

    LaunchedEffect(Unit) {
        delay(850L)
        while (true) {
            val roll = Random.nextFloat()
            val closeMs = Random.nextInt(65, 82)
            val holdMs = if (thinkingRef.value) Random.nextLong(55L, 95L) else Random.nextLong(22L, 38L)
            val openMs = Random.nextInt(142, 178)

            if (roll < 0.10f || (thinkingRef.value && roll < 0.35f)) {
                blinkProgress.animateTo(
                    targetValue = if (thinkingRef.value) 0.52f else 0.78f,
                    animationSpec = tween(durationMillis = closeMs + 25, easing = FastOutLinearInEasing),
                )
                delay(if (thinkingRef.value) 180L else 15L)
                blinkProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = openMs + 25, easing = HumanEyeOpenEasing),
                )
            } else {
                blinkProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = closeMs, easing = FastOutLinearInEasing),
                )
                delay(holdMs)
                blinkProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = openMs, easing = HumanEyeOpenEasing),
                )

                if (roll > 0.84f) {
                    delay(Random.nextLong(145L, 215L))
                    blinkProgress.animateTo(
                        targetValue = 0.98f,
                        animationSpec = tween(durationMillis = Random.nextInt(62, 76), easing = FastOutLinearInEasing),
                    )
                    delay(Random.nextLong(18L, 30L))
                    blinkProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = Random.nextInt(135, 165), easing = HumanEyeOpenEasing),
                    )
                }
            }

            val nextGapMs = when {
                speakingRef.value -> Random.nextLong(1900L, 3600L)
                thinkingRef.value -> Random.nextLong(1500L, 2800L)
                else -> Random.nextLong(2500L, 5200L)
            }
            delay(nextGapMs)
        }
    }

    val upperLidPath = remember { android.graphics.Path() }
    val lowerLidPath = remember { android.graphics.Path() }
    val creasePath = remember { android.graphics.Path() }
    val lashPath = remember { android.graphics.Path() }
    val renderCache = remember { EyeBlinkRenderCache() }

    val upperLidPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val lowerLidPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val creasePaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
    }
    val lashPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }

    Canvas(modifier = modifier) {
        val b = blinkProgress.value.coerceIn(0f, 1f)
        if (b <= 0.02f) return@Canvas
        val pose = poseProvider()

        val w = size.width
        val h = size.height
        val sx = w / MayaArticulatedRigMath.REF_W
        val sy = h / MayaArticulatedRigMath.REF_H
        val scale = sx.coerceAtLeast(0.5f)
        renderCache.ensure(w, h)

        val lidAlpha = ((b * 3.8f).coerceIn(0f, 1f) * 250f).toInt()
        val lashAlpha = ((0.35f + 0.61f * b).coerceIn(0f, 0.94f) * 255f).toInt()

        fun drawAnchoredHumanEye(
            eye: EyeBlinkLandmarks,
            lidShader: LinearGradient?,
        ) {
            val dp0 = MayaArticulatedRigMath.deformHeadTorsoPoint(eye.p0x, eye.p0y, pose)
            val dp1 = MayaArticulatedRigMath.deformHeadTorsoPoint(eye.p1x, eye.p1y, pose)
            val dcTop = MayaArticulatedRigMath.deformHeadTorsoPoint(eye.cTopX, eye.cTopY, pose)
            val dcUp = MayaArticulatedRigMath.deformHeadTorsoPoint(eye.cUpX, eye.cUpY, pose)
            val dcCl = MayaArticulatedRigMath.deformHeadTorsoPoint(eye.cClosedX, eye.cClosedY, pose)
            val dcLoOut = MayaArticulatedRigMath.deformHeadTorsoPoint(eye.cLowerOuterX, eye.cLowerOuterY, pose)
            val dcLoOpen = MayaArticulatedRigMath.deformHeadTorsoPoint(eye.cLowerOpenX, eye.cLowerOpenY, pose)

            val p0x = dp0.x * sx
            val p0y = dp0.y * sy
            val p1x = dp1.x * sx
            val p1y = dp1.y * sy

            val cTopX = dcTop.x * sx
            val cTopY = dcTop.y * sy
            val cUpX = dcUp.x * sx
            val cUpY = dcUp.y * sy
            val cClX = dcCl.x * sx
            val cClY = dcCl.y * sy

            val cCurrX = cUpX + (cClX - cUpX) * b
            val cCurrY = cUpY + (cClY - cUpY) * b

            val dx = p1x - p0x
            val dy = p1y - p0y
            val len = hypot(dx, dy).coerceAtLeast(1f)
            val ux = dx / len
            val uy = dy / len
            val nx = -uy
            val ny = ux

            val leftBleed = (if (eye.isRightEyeOnScreen) 1.7f else 2.3f) * scale
            val rightBleed = (if (eye.isRightEyeOnScreen) 2.4f else 1.7f) * scale
            val sp0x = p0x - ux * leftBleed
            val sp0y = p0y - uy * leftBleed
            val sp1x = p1x + ux * rightBleed
            val sp1y = p1y + uy * rightBleed

            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas

                if (b > 0.35f) {
                    val lt = ((b - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    val cLoOpenX = dcLoOpen.x * sx
                    val cLoOpenY = dcLoOpen.y * sy
                    val cLoTopX = cLoOpenX + (cClX - cLoOpenX) * (lt * 0.86f)
                    val cLoTopY = cLoOpenY + (cClY - cLoOpenY) * (lt * 0.86f)
                    val cLoBotX = dcLoOut.x * sx + nx * (2.8f * scale)
                    val cLoBotY = dcLoOut.y * sy + ny * (2.8f * scale)

                    lowerLidPath.reset()
                    lowerLidPath.moveTo(sp0x, sp0y)
                    lowerLidPath.quadTo(cLoTopX, cLoTopY, sp1x, sp1y)
                    lowerLidPath.quadTo(cLoBotX, cLoBotY, sp0x, sp0y)
                    lowerLidPath.close()

                    lowerLidPaint.color = eye.lowerLidArgb
                    lowerLidPaint.alpha = (235f * lt).toInt()
                    lowerLidPaint.maskFilter = renderCache.skinBlur
                    nc.drawPath(lowerLidPath, lowerLidPaint)
                }

                val cSkinBotX = cCurrX + nx * (0.9f * scale)
                val cSkinBotY = cCurrY + ny * (0.9f * scale)
                upperLidPath.reset()
                upperLidPath.moveTo(sp0x, sp0y)
                upperLidPath.quadTo(cTopX, cTopY, sp1x, sp1y)
                upperLidPath.quadTo(cSkinBotX, cSkinBotY, sp0x, sp0y)
                upperLidPath.close()

                upperLidPaint.shader = lidShader
                upperLidPaint.alpha = lidAlpha
                upperLidPaint.maskFilter = renderCache.skinBlur
                nc.drawPath(upperLidPath, upperLidPaint)

                if (b > 0.30f) {
                    val ct = ((b - 0.30f) / 0.70f).coerceIn(0f, 1f)
                    val cp0x = p0x + ux * (3.5f * scale) - nx * (2.2f * scale)
                    val cp0y = p0y + uy * (3.5f * scale) - ny * (2.2f * scale)
                    val cp1x = p1x - ux * (3.5f * scale) - nx * (2.2f * scale)
                    val cp1y = p1y - uy * (3.5f * scale) - ny * (2.2f * scale)
                    val cCreaseStartX = cTopX + nx * (2.0f * scale)
                    val cCreaseStartY = cTopY + ny * (2.0f * scale)
                    val cCreaseEndX = cCurrX - nx * (8.5f * scale)
                    val cCreaseEndY = cCurrY - ny * (8.5f * scale)
                    val cCreaseX = cCreaseStartX + (cCreaseEndX - cCreaseStartX) * ct
                    val cCreaseY = cCreaseStartY + (cCreaseEndY - cCreaseStartY) * ct

                    creasePath.reset()
                    creasePath.moveTo(cp0x, cp0y)
                    creasePath.quadTo(cCreaseX, cCreaseY, cp1x, cp1y)

                    creasePaint.color = eye.creaseArgb
                    creasePaint.alpha = (80f * ct).toInt()
                    creasePaint.strokeWidth = (1.25f * scale).coerceIn(1.0f, 3.6f)
                    creasePaint.maskFilter = renderCache.creaseBlur
                    nc.drawPath(creasePath, creasePaint)
                }

                val lp0x: Float
                val lp0y: Float
                val lp1x: Float
                val lp1y: Float
                if (!eye.isRightEyeOnScreen) {
                    lp0x = p0x - ux * (0.6f * scale)
                    lp0y = p0y - uy * (0.6f * scale)
                    lp1x = p1x - ux * (1.6f * scale)
                    lp1y = p1y - uy * (1.6f * scale)
                } else {
                    lp0x = p0x + ux * (1.6f * scale)
                    lp0y = p0y + uy * (1.6f * scale)
                    lp1x = p1x + ux * (0.6f * scale)
                    lp1y = p1y + uy * (0.6f * scale)
                }

                val lashThick = (1.65f + 0.95f * b) * scale
                val cLashUpX = cCurrX - nx * (lashThick * 0.55f)
                val cLashUpY = cCurrY - ny * (lashThick * 0.55f)
                val cLashDnX = cCurrX + nx * (lashThick * 0.65f)
                val cLashDnY = cCurrY + ny * (lashThick * 0.65f)

                lashPath.reset()
                lashPath.moveTo(lp0x, lp0y)
                lashPath.quadTo(cLashUpX, cLashUpY, lp1x, lp1y)
                lashPath.quadTo(cLashDnX, cLashDnY, lp0x, lp0y)
                lashPath.close()

                lashPaint.color = 0xFF351C16.toInt()
                lashPaint.alpha = lashAlpha
                lashPaint.maskFilter = renderCache.lashBlur
                nc.drawPath(lashPath, lashPaint)
            }
        }

        drawAnchoredHumanEye(MayaLeftEyeLandmarks, renderCache.leftLidShader)
        drawAnchoredHumanEye(MayaRightEyeLandmarks, renderCache.rightLidShader)
    }
}
