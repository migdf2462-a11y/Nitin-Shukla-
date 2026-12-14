package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal data class Vec2(val x: Float, val y: Float)

internal data class IkArmSkeleton(
    val shoulder: Vec2,
    val elbow: Vec2,
    val wrist: Vec2,
    val fingertips: Vec2,
)

internal data class ArmCropSpec(
    val isLeftArm: Boolean,
    val cropLeft: Int,
    val cropTop: Int,
    val cropWidth: Int,
    val cropHeight: Int,
    val restShoulder: Vec2,
    val restElbow: Vec2,
    val restWrist: Vec2,
    val restFingertips: Vec2,
    val boneL1: Float,
    val boneL2: Float,
    val handLength: Float,
)

internal data class MayaArticulatedLayers(
    val torsoHeadBitmap: Bitmap,
    val leftArmBitmap: Bitmap,
    val rightArmBitmap: Bitmap,
    val leftArmCrop: ArmCropSpec,
    val rightArmCrop: ArmCropSpec,
)

internal object MayaArticulatedRigMath {
    const val REF_W = MayaPoseFrame.REF_W
    const val REF_H = MayaPoseFrame.REF_H

    const val HEAD_PIVOT_X = 278f
    const val HEAD_PIVOT_Y = 220f
    const val TORSO_PIVOT_Y = 590f

    const val TORSO_MESH_COLS = 8
    const val TORSO_MESH_ROWS = 12
    const val ARM_MESH_COLS = 4
    const val ARM_MESH_ROWS = 10

    val LEFT_ARM_CROP = ArmCropSpec(
        isLeftArm = true,
        cropLeft = 46,
        cropTop = 245,
        cropWidth = 154,
        cropHeight = 430,
        restShoulder = Vec2(MayaPoseFrame.LEFT_SHOULDER_X, MayaPoseFrame.LEFT_SHOULDER_Y),
        restElbow = Vec2(MayaPoseFrame.LEFT_ELBOW_REST_X, MayaPoseFrame.LEFT_ELBOW_REST_Y),
        restWrist = Vec2(MayaPoseFrame.LEFT_WRIST_REST_X, MayaPoseFrame.LEFT_WRIST_REST_Y),
        restFingertips = Vec2(142f, 650f),
        boneL1 = hypot(
            MayaPoseFrame.LEFT_ELBOW_REST_X - MayaPoseFrame.LEFT_SHOULDER_X,
            MayaPoseFrame.LEFT_ELBOW_REST_Y - MayaPoseFrame.LEFT_SHOULDER_Y,
        ),
        boneL2 = hypot(
            MayaPoseFrame.LEFT_WRIST_REST_X - MayaPoseFrame.LEFT_ELBOW_REST_X,
            MayaPoseFrame.LEFT_WRIST_REST_Y - MayaPoseFrame.LEFT_ELBOW_REST_Y,
        ),
        handLength = hypot(142f - MayaPoseFrame.LEFT_WRIST_REST_X, 650f - MayaPoseFrame.LEFT_WRIST_REST_Y),
    )

    val RIGHT_ARM_CROP = ArmCropSpec(
        isLeftArm = false,
        cropLeft = 372,
        cropTop = 240,
        cropWidth = 148,
        cropHeight = 435,
        restShoulder = Vec2(MayaPoseFrame.RIGHT_SHOULDER_X, MayaPoseFrame.RIGHT_SHOULDER_Y),
        restElbow = Vec2(MayaPoseFrame.RIGHT_ELBOW_REST_X, MayaPoseFrame.RIGHT_ELBOW_REST_Y),
        restWrist = Vec2(MayaPoseFrame.RIGHT_WRIST_REST_X, MayaPoseFrame.RIGHT_WRIST_REST_Y),
        restFingertips = Vec2(420f, 655f),
        boneL1 = hypot(
            MayaPoseFrame.RIGHT_ELBOW_REST_X - MayaPoseFrame.RIGHT_SHOULDER_X,
            MayaPoseFrame.RIGHT_ELBOW_REST_Y - MayaPoseFrame.RIGHT_SHOULDER_Y,
        ),
        boneL2 = hypot(
            MayaPoseFrame.RIGHT_WRIST_REST_X - MayaPoseFrame.RIGHT_ELBOW_REST_X,
            MayaPoseFrame.RIGHT_WRIST_REST_Y - MayaPoseFrame.RIGHT_ELBOW_REST_Y,
        ),
        handLength = hypot(420f - MayaPoseFrame.RIGHT_WRIST_REST_X, 655f - MayaPoseFrame.RIGHT_WRIST_REST_Y),
    )

    /**
     * Exact piece-wise smooth contour separating Maya's outer left sleeve/hand from her torso/shorts/thigh.
     */
    fun leftTorsoContourX(y: Float): Float = when {
        y < 292f -> 158f
        y < 350f -> lerp(158f, 166f, (y - 292f) / 58f)
        y < 430f -> lerp(166f, 168f, (y - 350f) / 80f)
        y < 495f -> lerp(168f, 172f, (y - 430f) / 65f)
        y < 550f -> lerp(172f, 172f, (y - 495f) / 55f)
        y < 600f -> lerp(172f, 178f, (y - 550f) / 50f)
        else -> lerp(178f, 198f, ((y - 600f) / 75f).coerceIn(0f, 1f))
    }

    /**
     * Exact piece-wise smooth contour separating Maya's torso/shorts/thigh from her outer right cat-logo sleeve/hand.
     */
    fun rightTorsoContourX(y: Float): Float = when {
        y < 285f -> 394f
        y < 350f -> lerp(394f, 392f, (y - 285f) / 65f)
        y < 435f -> lerp(392f, 390f, (y - 350f) / 85f)
        y < 500f -> lerp(390f, 389f, (y - 435f) / 65f)
        y < 560f -> lerp(389f, 385f, (y - 500f) / 60f)
        y < 610f -> lerp(385f, 381f, (y - 560f) / 50f)
        else -> lerp(381f, 392f, ((y - 610f) / 65f).coerceIn(0f, 1f))
    }

    /**
     * Single source-of-truth upper-body + head deformation transform in 560x815 space.
     * Used identically by both the torso/head BitmapMesh AND facial eye/mouth/brow overlays
     * so facial expressions stay 100% locked to Maya's head tilt, nod, and breathing.
     */
    fun deformHeadTorsoPoint(refX: Float, refY: Float, pose: MayaPoseFrame): Vec2 {
        val upperWeight = smoothstep(690f, 340f, refY)
        val chestBreathWeight = smoothstep(540f, 250f, refY)
        val headWeight = smoothstep(254f, 192f, refY)
        val hairLockWeight = if (refX in 150f..240f && refY in 200f..375f) {
            smoothstep(375f, 240f, refY) * 0.45f
        } else {
            0f
        }

        // 1. Torso breathing & gentle posture sway
        var px = refX + pose.torsoSwayX * upperWeight
        var py = refY +
            pose.torsoBounceY * upperWeight -
            (pose.torsoBreathScaleY - 1f) * (TORSO_PIVOT_Y - refY).coerceAtLeast(0f) * chestBreathWeight

        // 2. Smooth neck-coupled head tilt, nod & subtle turn
        if (headWeight > 0.001f) {
            val rad = (pose.headTiltDeg * headWeight) * (PI.toFloat() / 180f)
            val dx = px - HEAD_PIVOT_X
            val dy = py - HEAD_PIVOT_Y
            val c = cos(rad)
            val s = sin(rad)
            px = HEAD_PIVOT_X + dx * c - dy * s + pose.headTurnShiftPx * headWeight
            py = HEAD_PIVOT_Y + dx * s + dy * c + pose.headNodPx * headWeight
        }

        // 3. Soft secondary hair-tip sway on chest hair locks
        if (hairLockWeight > 0.001f) {
            px += pose.hairSwayPx * hairLockWeight
        }
        return Vec2(px, py)
    }

    fun buildHeadTorsoMeshVerts(
        pose: MayaPoseFrame,
        stageWidth: Float,
        stageHeight: Float,
        outVerts: FloatArray? = null,
    ): FloatArray {
        val sx = stageWidth / REF_W
        val sy = stageHeight / REF_H
        val required = (TORSO_MESH_COLS + 1) * (TORSO_MESH_ROWS + 1) * 2
        val verts = if (outVerts != null && outVerts.size >= required) outVerts else FloatArray(required)
        val degToRad = PI.toFloat() / 180f
        var idx = 0
        for (r in 0..TORSO_MESH_ROWS) {
            val refY = (r.toFloat() / TORSO_MESH_ROWS.toFloat()) * REF_H
            val upperWeight = smoothstep(690f, 340f, refY)
            val chestBreathWeight = smoothstep(540f, 250f, refY)
            val headWeight = smoothstep(254f, 192f, refY)
            val hasHead = headWeight > 0.001f
            val rad = if (hasHead) (pose.headTiltDeg * headWeight) * degToRad else 0f
            val cosR = if (hasHead) cos(rad) else 1f
            val sinR = if (hasHead) sin(rad) else 0f
            val breathOffsetY = (pose.torsoBreathScaleY - 1f) * (TORSO_PIVOT_Y - refY).coerceAtLeast(0f) * chestBreathWeight
            val basePy = refY + pose.torsoBounceY * upperWeight - breathOffsetY
            val swayX = pose.torsoSwayX * upperWeight
            val hairRowWeight = if (refY in 200f..375f) smoothstep(375f, 240f, refY) * 0.45f else 0f

            for (c in 0..TORSO_MESH_COLS) {
                val refX = (c.toFloat() / TORSO_MESH_COLS.toFloat()) * REF_W
                var px = refX + swayX
                var py = basePy
                if (hasHead) {
                    val dx = px - HEAD_PIVOT_X
                    val dy = py - HEAD_PIVOT_Y
                    px = HEAD_PIVOT_X + dx * cosR - dy * sinR + pose.headTurnShiftPx * headWeight
                    py = HEAD_PIVOT_Y + dx * sinR + dy * cosR + pose.headNodPx * headWeight
                }
                if (hairRowWeight > 0.001f && refX in 150f..240f) {
                    px += pose.hairSwayPx * hairRowWeight
                }
                verts[idx++] = px * sx
                verts[idx++] = py * sy
            }
        }
        return verts
    }

    /**
     * Anatomical 2-bone analytical IK solver using pole-selected outward/downward elbow bending.
     * Guarantees constant bone lengths (zero sleeve stretching or flipping).
     */
    fun solveTwoBoneIk(
        crop: ArmCropSpec,
        shoulderLive: Vec2,
        targetWrist: Vec2,
        wristCurlDeg: Float,
    ): IkArmSkeleton {
        val l1 = crop.boneL1
        val l2 = crop.boneL2
        val rawDx = targetWrist.x - shoulderLive.x
        val rawDy = targetWrist.y - shoulderLive.y
        val rawDist = hypot(rawDx, rawDy).coerceAtLeast(1f)
        val minReach = maxOf(18f, abs(l1 - l2) + 10f)
        val maxReach = (l1 + l2) * 0.985f
        val clampedDist = rawDist.coerceIn(minReach, maxReach)

        val ux = rawDx / rawDist
        val uy = rawDy / rawDist
        val wrist = Vec2(
            x = shoulderLive.x + ux * clampedDist,
            y = shoulderLive.y + uy * clampedDist,
        )

        val cosAngle = ((l1 * l1 + clampedDist * clampedDist - l2 * l2) / (2f * l1 * clampedDist))
            .coerceIn(-0.998f, 0.998f)
        val along = l1 * cosAngle
        val perpH = l1 * kotlin.math.sqrt((1f - cosAngle * cosAngle).coerceAtLeast(0f))

        // Anatomical pole prefers outward + downward elbow posture
        val poleX = if (crop.isLeftArm) -0.52f else 0.52f
        val poleY = 0.85f
        val candAx = -uy
        val candAy = ux
        val candBx = uy
        val candBy = -ux
        val dotA = candAx * poleX + candAy * poleY
        val dotB = candBx * poleX + candBy * poleY
        val bestNx = if (dotA >= dotB) candAx else candBx
        val bestNy = if (dotA >= dotB) candAy else candBy

        val elbow = Vec2(
            x = shoulderLive.x + ux * along + bestNx * perpH,
            y = shoulderLive.y + uy * along + bestNy * perpH,
        )

        val foreDx = wrist.x - elbow.x
        val foreDy = wrist.y - elbow.y
        val foreAngle = atan2(foreDy, foreDx)
        val handAngle = foreAngle + wristCurlDeg * (PI.toFloat() / 180f)
        val fingertips = Vec2(
            x = wrist.x + cos(handAngle) * crop.handLength,
            y = wrist.y + sin(handAngle) * crop.handLength,
        )
        return IkArmSkeleton(
            shoulder = shoulderLive,
            elbow = elbow,
            wrist = wrist,
            fingertips = fingertips,
        )
    }

    /**
     * Generates smooth curved mesh vertices for a single cropped arm bitmap driven by [liveIk].
     */
    fun buildArmIkMeshVerts(
        crop: ArmCropSpec,
        liveIk: IkArmSkeleton,
        stageWidth: Float,
        stageHeight: Float,
        outVerts: FloatArray? = null,
    ): FloatArray {
        val sx = stageWidth / REF_W
        val sy = stageHeight / REF_H
        val cols = ARM_MESH_COLS
        val rows = ARM_MESH_ROWS
        val required = (cols + 1) * (rows + 1) * 2
        val verts = if (outVerts != null && outVerts.size >= required) outVerts else FloatArray(required)

        val r1 = unitVec(crop.restShoulder, crop.restElbow)
        val r2 = unitVec(crop.restElbow, crop.restWrist)
        val r3 = unitVec(crop.restWrist, crop.restFingertips)

        val l1Vec = unitVec(liveIk.shoulder, liveIk.elbow)
        val l2Vec = unitVec(liveIk.elbow, liveIk.wrist)
        val l3Vec = unitVec(liveIk.wrist, liveIk.fingertips)

        var idx = 0
        for (row in 0..rows) {
            val vFrac = row.toFloat() / rows.toFloat()
            val refY = crop.cropTop + vFrac * crop.cropHeight
            val restSample = sampleChainAtRefY(crop, refY, r1, r2, r3)
            val liveSample = sampleLiveChain(
                liveIk = liveIk,
                restSample = restSample,
                crop = crop,
                l1Vec = l1Vec,
                l2Vec = l2Vec,
                l3Vec = l3Vec,
            )

            for (col in 0..cols) {
                val uFrac = col.toFloat() / cols.toFloat()
                val refX = crop.cropLeft + uFrac * crop.cropWidth

                // Signed perpendicular distance from the rest arm spine
                val dx = refX - restSample.pos.x
                val dy = refY - restSample.pos.y
                val perp = dx * restSample.normal.x + dy * restSample.normal.y
                val outX = liveSample.pos.x + liveSample.normal.x * perp
                val outY = liveSample.pos.y + liveSample.normal.y * perp

                verts[idx++] = outX * sx
                verts[idx++] = outY * sy
            }
        }
        return verts
    }

    private data class ChainSample(
        val seg: Int,
        val localT: Float,
        val overhangPx: Float,
        val pos: Vec2,
        val normal: Vec2,
    )

    private fun sampleChainAtRefY(
        crop: ArmCropSpec,
        refY: Float,
        u1: Vec2,
        u2: Vec2,
        u3: Vec2,
    ): ChainSample {
        val sY = crop.restShoulder.y
        val eY = crop.restElbow.y
        val wY = crop.restWrist.y
        val fY = crop.restFingertips.y
        return when {
            refY <= sY -> {
                val overhang = refY - sY
                val pos = Vec2(crop.restShoulder.x + u1.x * overhang, refY)
                ChainSample(seg = 0, localT = 0f, overhangPx = overhang, pos = pos, normal = perpRight(u1))
            }
            refY <= eY -> {
                val t = ((refY - sY) / (eY - sY)).coerceIn(0f, 1f)
                val pos = Vec2(
                    lerp(crop.restShoulder.x, crop.restElbow.x, t),
                    lerp(sY, eY, t),
                )
                val dir = blendUnitDir(u1, u2, smoothstep(0.76f, 1.0f, t) * 0.5f)
                ChainSample(seg = 1, localT = t, overhangPx = 0f, pos = pos, normal = perpRight(dir))
            }
            refY <= wY -> {
                val t = ((refY - eY) / (wY - eY)).coerceIn(0f, 1f)
                val pos = Vec2(
                    lerp(crop.restElbow.x, crop.restWrist.x, t),
                    lerp(eY, wY, t),
                )
                val elbowBlend = (1f - smoothstep(0.0f, 0.24f, t)) * 0.5f
                val wristBlend = smoothstep(0.78f, 1.0f, t) * 0.5f
                val dir = when {
                    elbowBlend > 0.001f -> blendUnitDir(u2, u1, elbowBlend)
                    wristBlend > 0.001f -> blendUnitDir(u2, u3, wristBlend)
                    else -> u2
                }
                ChainSample(seg = 2, localT = t, overhangPx = 0f, pos = pos, normal = perpRight(dir))
            }
            else -> {
                val t = ((refY - wY) / (fY - wY)).coerceIn(0f, 1.35f)
                val pos = Vec2(
                    lerp(crop.restWrist.x, crop.restFingertips.x, t),
                    lerp(wY, fY, t),
                )
                val wBlend = (1f - smoothstep(0.0f, 0.25f, t)) * 0.5f
                val dir = blendUnitDir(u3, u2, wBlend)
                ChainSample(seg = 3, localT = t, overhangPx = 0f, pos = pos, normal = perpRight(dir))
            }
        }
    }

    private fun sampleLiveChain(
        liveIk: IkArmSkeleton,
        restSample: ChainSample,
        crop: ArmCropSpec,
        l1Vec: Vec2,
        l2Vec: Vec2,
        l3Vec: Vec2,
    ): ChainSample {
        return when (restSample.seg) {
            0 -> {
                // Shoulder cap overhang follows partial shoulder tilt cleanly
                val r1 = unitVec(crop.restShoulder, crop.restElbow)
                val capDir = blendUnitDir(r1, l1Vec, 0.32f)
                val pos = Vec2(
                    liveIk.shoulder.x + capDir.x * restSample.overhangPx,
                    liveIk.shoulder.y + capDir.y * restSample.overhangPx,
                )
                ChainSample(0, 0f, restSample.overhangPx, pos, perpRight(capDir))
            }
            1 -> {
                val t = restSample.localT
                val pos = Vec2(
                    lerp(liveIk.shoulder.x, liveIk.elbow.x, t),
                    lerp(liveIk.shoulder.y, liveIk.elbow.y, t),
                )
                val elbowBlend = smoothstep(0.76f, 1.0f, t) * 0.5f
                val dir = blendUnitDir(l1Vec, l2Vec, elbowBlend)
                ChainSample(1, t, 0f, pos, perpRight(dir))
            }
            2 -> {
                val t = restSample.localT
                val pos = Vec2(
                    lerp(liveIk.elbow.x, liveIk.wrist.x, t),
                    lerp(liveIk.elbow.y, liveIk.wrist.y, t),
                )
                val elbowBlend = (1f - smoothstep(0.0f, 0.24f, t)) * 0.5f
                val wristBlend = smoothstep(0.78f, 1.0f, t) * 0.5f
                val dir = when {
                    elbowBlend > 0.001f -> blendUnitDir(l2Vec, l1Vec, elbowBlend)
                    wristBlend > 0.001f -> blendUnitDir(l2Vec, l3Vec, wristBlend)
                    else -> l2Vec
                }
                ChainSample(2, t, 0f, pos, perpRight(dir))
            }
            else -> {
                val t = restSample.localT
                val pos = Vec2(
                    lerp(liveIk.wrist.x, liveIk.fingertips.x, t),
                    lerp(liveIk.wrist.y, liveIk.fingertips.y, t),
                )
                val wBlend = (1f - smoothstep(0.0f, 0.25f, t)) * 0.5f
                val dir = blendUnitDir(l3Vec, l2Vec, wBlend)
                ChainSample(3, t, 0f, pos, perpRight(dir))
            }
        }
    }

    private fun unitVec(a: Vec2, b: Vec2): Vec2 {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy).coerceAtLeast(1e-4f)
        return Vec2(dx / len, dy / len)
    }

    private fun perpRight(u: Vec2): Vec2 = Vec2(-u.y, u.x)

    private fun blendUnitDir(a: Vec2, b: Vec2, t: Float): Vec2 {
        val w = t.coerceIn(0f, 1f)
        val x = a.x * (1f - w) + b.x * w
        val y = a.y * (1f - w) + b.y * w
        val len = hypot(x, y).coerceAtLeast(1e-4f)
        return Vec2(x / len, y / len)
    }

    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge0 == edge1) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}

internal object MayaEmulatorDetector {
    val isLikelyEmulator: Boolean by lazy {
        val fingerprint = android.os.Build.FINGERPRINT.orEmpty().lowercase()
        val model = android.os.Build.MODEL.orEmpty().lowercase()
        val manufacturer = android.os.Build.MANUFACTURER.orEmpty().lowercase()
        val brand = android.os.Build.BRAND.orEmpty().lowercase()
        val device = android.os.Build.DEVICE.orEmpty().lowercase()
        val product = android.os.Build.PRODUCT.orEmpty().lowercase()
        val hardware = android.os.Build.HARDWARE.orEmpty().lowercase()
        fingerprint.startsWith("generic") ||
            fingerprint.startsWith("unknown") ||
            model.contains("google_sdk") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            manufacturer.contains("genymotion") ||
            (brand.startsWith("generic") && device.startsWith("generic")) ||
            product.contains("sdk") ||
            product.contains("emulator") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            hardware.contains("cutf")
    }
}

internal object MayaRigLayerCache {
    @Volatile
    private var cached: Pair<MayaArticulatedLayers, Float>? = null

    fun getCached(): Pair<MayaArticulatedLayers, Float>? = cached

    fun loadOrBuild(resources: android.content.res.Resources, resId: Int): Pair<MayaArticulatedLayers, Float> {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            // Decode bounds first so we never process an oversized bitmap on CPU/SwiftShader
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeResource(resources, resId, bounds)
            val targetMaxW = if (MayaEmulatorDetector.isLikelyEmulator) 420 else 600
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetMaxW) {
                sample *= 2
            }
            val opts = android.graphics.BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
                inSampleSize = sample
            }
            val raw = android.graphics.BitmapFactory.decodeResource(resources, resId, opts)
            val aspect = raw.width.toFloat() / raw.height.toFloat().coerceAtLeast(1f)
            val layers = MayaBitmapLayerExtractor.buildLayers(raw)
            if (raw != layers.torsoHeadBitmap) {
                raw.recycle()
            }
            val pair = layers to aspect
            cached = pair
            return pair
        }
    }
}

internal object MayaBitmapLayerExtractor {
    fun buildLayers(source: Bitmap): MayaArticulatedLayers {
        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)

        val torsoPixels = srcPixels.copyOf()
        val scaleX = w / MayaArticulatedRigMath.REF_W
        val scaleY = h / MayaArticulatedRigMath.REF_H

        // 1. Cleanly inpaint hanging arm zones on Torso layer using local horizontal navy background color
        for (y in 0 until h) {
            val refY = y / scaleY
            if (refY < 278f || refY > 685f) continue

            val bgLeft = srcPixels[y * w + (22f * scaleX).toInt().coerceIn(0, w - 1)]
            val bgRight = srcPixels[y * w + (w - 1 - (22f * scaleX).toInt()).coerceIn(0, w - 1)]

            val leftContour = MayaArticulatedRigMath.leftTorsoContourX(refY)
            val rightContour = MayaArticulatedRigMath.rightTorsoContourX(refY)
            val verticalFeatherL = MayaArticulatedRigMath.smoothstep(288f, 308f, refY)
            val verticalFeatherR = MayaArticulatedRigMath.smoothstep(278f, 298f, refY)

            if (verticalFeatherL > 0.001f) {
                val maxEraseX = ((leftContour + 2f) * scaleX).toInt().coerceIn(0, w)
                for (x in 0 until maxEraseX) {
                    val refX = x / scaleX
                    val edgeBlend = (1f - MayaArticulatedRigMath.smoothstep(leftContour - 6f, leftContour + 2f, refX)) * verticalFeatherL
                    if (edgeBlend > 0.01f) {
                        torsoPixels[y * w + x] = lerpArgb(torsoPixels[y * w + x], bgLeft, edgeBlend)
                    }
                }
            }

            if (verticalFeatherR > 0.001f) {
                val minEraseX = ((rightContour - 2f) * scaleX).toInt().coerceIn(0, w)
                for (x in minEraseX until w) {
                    val refX = x / scaleX
                    val edgeBlend = MayaArticulatedRigMath.smoothstep(rightContour - 2f, rightContour + 6f, refX) * verticalFeatherR
                    if (edgeBlend > 0.01f) {
                        torsoPixels[y * w + x] = lerpArgb(torsoPixels[y * w + x], bgRight, edgeBlend)
                    }
                }
            }
        }
        val torsoHeadBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(torsoPixels, 0, w, 0, 0, w, h)
        }

        // 2. Extract Left & Right Arm bitmaps with smooth background keying + shoulder feathering
        val leftSpec = MayaArticulatedRigMath.LEFT_ARM_CROP
        val rightSpec = MayaArticulatedRigMath.RIGHT_ARM_CROP
        val leftArmBitmap = extractArmCrop(srcPixels, w, h, scaleX, scaleY, leftSpec)
        val rightArmBitmap = extractArmCrop(srcPixels, w, h, scaleX, scaleY, rightSpec)

        return MayaArticulatedLayers(
            torsoHeadBitmap = torsoHeadBitmap,
            leftArmBitmap = leftArmBitmap,
            rightArmBitmap = rightArmBitmap,
            leftArmCrop = leftSpec,
            rightArmCrop = rightSpec,
        )
    }

    private fun extractArmCrop(
        srcPixels: IntArray,
        srcW: Int,
        srcH: Int,
        scaleX: Float,
        scaleY: Float,
        spec: ArmCropSpec,
    ): Bitmap {
        val cLeft = (spec.cropLeft * scaleX).toInt().coerceIn(0, srcW - 1)
        val cTop = (spec.cropTop * scaleY).toInt().coerceIn(0, srcH - 1)
        val cW = (spec.cropWidth * scaleX).toInt().coerceIn(1, srcW - cLeft)
        val cH = (spec.cropHeight * scaleY).toInt().coerceIn(1, srcH - cTop)
        val out = IntArray(cW * cH)

        for (cy in 0 until cH) {
            val sy = cTop + cy
            val refY = sy / scaleY
            // Top & bottom soft fade so shoulder cap blends cleanly onto hoodie
            val topFade = MayaArticulatedRigMath.smoothstep(spec.cropTop.toFloat(), spec.cropTop + 34f, refY)
            val botFade = 1f - MayaArticulatedRigMath.smoothstep(spec.cropTop + spec.cropHeight - 14f, spec.cropTop + spec.cropHeight.toFloat(), refY)

            val contourX = if (spec.isLeftArm) {
                MayaArticulatedRigMath.leftTorsoContourX(refY)
            } else {
                MayaArticulatedRigMath.rightTorsoContourX(refY)
            }

            for (cx in 0 until cW) {
                val sx = cLeft + cx
                val refX = sx / scaleX
                val pixel = srcPixels[sy * srcW + sx]
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)

                // Key out deep navy background (#131A36) while keeping bright sky-blue hoodie & peach hands opaque
                val luma = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                val maxCh = maxOf(r, g, b)
                val bgDist = hypot((r - 19).toFloat(), hypot((g - 26).toFloat(), (b - 54).toFloat()))
                val keyAlpha = if (luma < 0.25f && maxCh < 96) {
                    MayaArticulatedRigMath.smoothstep(24f, 52f, bgDist)
                } else {
                    1f
                }

                // Softly feather inner seam where arm leaves torso contour
                val seamAlpha = if (spec.isLeftArm) {
                    if (refY < 312f) {
                        1f - MayaArticulatedRigMath.smoothstep(contourX + 4f, contourX + 26f, refX)
                    } else {
                        1f - MayaArticulatedRigMath.smoothstep(contourX - 10f, contourX + 4f, refX)
                    }
                } else {
                    if (refY < 306f) {
                        MayaArticulatedRigMath.smoothstep(contourX - 22f, contourX + 2f, refX)
                    } else {
                        MayaArticulatedRigMath.smoothstep(contourX - 4f, contourX + 10f, refX)
                    }
                }

                val outerEdgeAlpha = if (spec.isLeftArm) {
                    MayaArticulatedRigMath.smoothstep(spec.cropLeft.toFloat(), spec.cropLeft + 10f, refX)
                } else {
                    1f - MayaArticulatedRigMath.smoothstep(spec.cropLeft + spec.cropWidth - 10f, (spec.cropLeft + spec.cropWidth).toFloat(), refX)
                }

                val alpha = (keyAlpha * seamAlpha * topFade * botFade * outerEdgeAlpha).coerceIn(0f, 1f)
                val aByte = (alpha * 255f).toInt().coerceIn(0, 255)
                out[cy * cW + cx] = (aByte shl 24) or (pixel and 0x00FFFFFF)
            }
        }

        return Bitmap.createBitmap(cW, cH, Bitmap.Config.ARGB_8888).apply {
            setPixels(out, 0, cW, 0, 0, cW, cH)
        }
    }

    private fun lerpArgb(c0: Int, c1: Int, t: Float): Int {
        val w = t.coerceIn(0f, 1f)
        val r = (Color.red(c0) * (1f - w) + Color.red(c1) * w).toInt().coerceIn(0, 255)
        val g = (Color.green(c0) * (1f - w) + Color.green(c1) * w).toInt().coerceIn(0, 255)
        val b = (Color.blue(c0) * (1f - w) + Color.blue(c1) * w).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
