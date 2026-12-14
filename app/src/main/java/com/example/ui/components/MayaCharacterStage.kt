package com.example.ui.components

import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.util.Log
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.R
import com.example.control.MayaEmotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.math.sin

private const val STAGE_TAG = "MayaCharacterStage"

/**
 * Articulated Live2D-style Maya Portrait Stage:
 * - Preserves Maya's exact identity (`img_maya_character.jpg`: face, bow, hair, blue cat-logo hoodie, shorts).
 * - Decodes & extracts rig layers off the main thread once into a process cache so startup never hangs.
 * - Uses draw-phase state reads (0 recompositions per frame), reusable FloatArray mesh buffers,
 *   and adaptive lifecycle-aware frame pacing so both real phones and Android emulators stay buttery smooth.
 */
@Composable
fun RealisticComposeCharacterStage(
    isSpeaking: Boolean,
    isThinking: Boolean = false,
    isListening: Boolean = false,
    isWorking: Boolean = false,
    isHappy: Boolean = false,
    isDiwaliContext: Boolean = false,
    emotion: MayaEmotion,
    mouthOpennessFlow: StateFlow<Float>,
    mouthRoundnessFlow: StateFlow<Float>,
    blendBackground: Color,
    primaryColor: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isEmulator = remember { MayaEmulatorDetector.isLikelyEmulator }

    var rigData by remember { mutableStateOf(MayaRigLayerCache.getCached()) }
    LaunchedEffect(context) {
        if (rigData == null) {
            rigData = withContext(Dispatchers.Default) {
                MayaRigLayerCache.loadOrBuild(context.resources, R.drawable.img_maya_character)
            }
        }
    }

    val latestSignalMeta = rememberUpdatedState(
        MayaCharacterSignal(
            isSpeaking = isSpeaking,
            isListening = isListening,
            isThinking = isThinking,
            isWorking = isWorking,
            isHappy = isHappy,
            isDiwaliContext = isDiwaliContext,
            emotion = emotion,
            speechEnergy = 0f,
        )
    )
    val latestMouthFlow = rememberUpdatedState(mouthOpennessFlow)

    // Draw-phase only states: mutated inside frame loop, NEVER read during composition!
    val blender = remember { MayaPoseBlender() }
    val poseState = remember { mutableStateOf(MayaPoseFrame()) }
    val phaseState = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(lifecycleOwner, rigData != null) {
        if (rigData == null) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastNs = 0L
            var lastLoggedActivity: MayaCharacterActivity? = null
            var lastLoggedDiwali = false
            while (true) {
                val baseSig = latestSignalMeta.value
                val activeMotion = baseSig.isSpeaking ||
                    baseSig.isListening ||
                    baseSig.isThinking ||
                    baseSig.isWorking ||
                    baseSig.isDiwaliContext
                val frameDelayMs = when {
                    isEmulator && activeMotion -> 42L  // ~24fps smooth active on emulator
                    isEmulator -> 110L                 // ~9fps gentle idle breathing on emulator (saves ~85% CPU)
                    activeMotion -> 0L                 // Full 60fps active on real device
                    else -> 40L                        // ~25fps smooth idle breathing on real device
                }
                if (frameDelayMs > 0L) {
                    delay(frameDelayMs)
                }
                withFrameNanos { frameNs ->
                    val rawDt = if (lastNs == 0L) 1f / 60f else ((frameNs - lastNs) / 1_000_000_000f)
                    lastNs = frameNs
                    val dt = rawDt.coerceIn(0.004f, 0.12f)
                    phaseState.floatValue += dt

                    val speechEnergy = if (baseSig.isSpeaking) {
                        latestMouthFlow.value.value.coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val sig = if (speechEnergy != 0f) baseSig.copy(speechEnergy = speechEnergy) else baseSig
                    val nextPose = blender.step(dt, sig)
                    poseState.value = nextPose

                    val act = sig.primaryActivity()
                    if (act != lastLoggedActivity || sig.isDiwaliContext != lastLoggedDiwali) {
                        lastLoggedActivity = act
                        lastLoggedDiwali = sig.isDiwaliContext
                        Log.i(
                            STAGE_TAG,
                            "[MAYA_STAGE_POSE] activity=$act diwali=${sig.isDiwaliContext} emotion=${sig.emotion} headTilt=${"%.1f".format(nextPose.headTiltDeg)} rWrist=(${nextPose.rightWristX.toInt()},${nextPose.rightWristY.toInt()}) laptop=${"%.2f".format(nextPose.laptopVisibility)}",
                        )
                    }
                }
            }
        }
    }

    val targetAuraColor = when {
        isDiwaliContext -> Color(0xFFFFB74D)
        isWorking -> Color(0xFF38BDF8)
        isThinking && !isSpeaking -> Color(0xFF38BDF8)
        isHappy || emotion == MayaEmotion.HAPPY -> Color(0xFFFFB74D)
        emotion == MayaEmotion.CARING -> Color(0xFFF472B6)
        emotion == MayaEmotion.PLAYFUL -> Color(0xFFA78BFA)
        emotion == MayaEmotion.THINKING -> Color(0xFF38BDF8)
        else -> primaryColor
    }
    val auraColorState = animateColorAsState(
        targetValue = targetAuraColor,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "maya_emotion_aura",
    )

    val meshPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    }
    val shadowPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(0x30040916, PorterDuff.Mode.SRC_IN)
        }
    }
    // Pre-allocated mesh vertex buffers (0 per-frame FloatArray allocations)
    val torsoVertsBuf = remember {
        FloatArray((MayaArticulatedRigMath.TORSO_MESH_COLS + 1) * (MayaArticulatedRigMath.TORSO_MESH_ROWS + 1) * 2)
    }
    val leftArmVertsBuf = remember {
        FloatArray((MayaArticulatedRigMath.ARM_MESH_COLS + 1) * (MayaArticulatedRigMath.ARM_MESH_ROWS + 1) * 2)
    }
    val rightArmVertsBuf = remember {
        FloatArray((MayaArticulatedRigMath.ARM_MESH_COLS + 1) * (MayaArticulatedRigMath.ARM_MESH_ROWS + 1) * 2)
    }

    val poseProvider = remember { { poseState.value } }
    val phaseProvider = remember { { phaseState.floatValue } }
    val auraColorProvider = remember { { auraColorState.value } }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val loaded = rigData
        val aspect = loaded?.second ?: (560f / 815f)
        val topPadding = (maxHeight * 0.03f).coerceIn(10.dp, 28.dp)
        val displayH = minOf(maxHeight * 0.88f, (maxWidth * 1.15f) / aspect)
            .coerceAtLeast(maxHeight * 0.72f)
        val displayW = displayH * aspect

        // Ambient Aura Glow Backdrop (reads pose & phase strictly inside DrawScope)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pose = poseProvider()
            val phaseSec = phaseProvider()
            val auraColor = auraColorProvider()
            val auraCenter = Offset(size.width * 0.50f, size.height * 0.32f)
            val pulseWave = 0.90f + 0.14f * sin(phaseSec * (if (pose.talkWeight > 0.3f || pose.workWeight > 0.3f) 3.4f else 1.5f))
            val baseRadius = size.width * (0.62f + 0.08f * maxOf(pose.thinkWeight, pose.diwaliFestiveGlow, pose.workWeight)) * pulseWave
            val baseAlpha = (0.14f +
                0.18f * pose.talkWeight +
                0.16f * pose.workWeight +
                0.14f * pose.thinkWeight +
                0.12f * pose.listenWeight +
                0.18f * pose.diwaliFestiveGlow).coerceIn(0.12f, 0.42f)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraColor.copy(alpha = baseAlpha),
                        auraColor.copy(alpha = baseAlpha * 0.44f),
                        Color.Transparent,
                    ),
                    center = auraCenter,
                    radius = baseRadius.coerceAtLeast(120f),
                ),
                radius = baseRadius.coerceAtLeast(120f),
                center = auraCenter,
            )
        }

        // Articulated Portrait Stage Box (exact aspect of 560x815 portrait)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topPadding)
                .wrapContentSize(align = Alignment.TopCenter, unbounded = true),
        ) {
            Box(modifier = Modifier.size(width = displayW, height = displayH)) {
                if (loaded == null) {
                    // Instant first frame while background rig extraction finishes (~40ms)
                    Image(
                        painter = painterResource(id = R.drawable.img_maya_character),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    val layers = loaded.first

                    // Layer 1: Deformed Torso + Head + Hair Mesh (neck smoothly bends, zero cracks)
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        0.0f to blendBackground,
                                        0.06f to Color.Transparent,
                                        0.94f to Color.Transparent,
                                        1.0f to blendBackground,
                                    )
                                )
                            },
                    ) {
                        val pose = poseProvider()
                        val torsoVerts = MayaArticulatedRigMath.buildHeadTorsoMeshVerts(
                            pose = pose,
                            stageWidth = size.width,
                            stageHeight = size.height,
                            outVerts = torsoVertsBuf,
                        )
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawBitmapMesh(
                                layers.torsoHeadBitmap,
                                MayaArticulatedRigMath.TORSO_MESH_COLS,
                                MayaArticulatedRigMath.TORSO_MESH_ROWS,
                                torsoVerts,
                                0,
                                null,
                                0,
                                meshPaint,
                            )
                        }
                    }

                    // Layer 2: Facial Expressions anchored tightly via deformHeadTorsoPoint (draw-phase only)
                    MayaEyeGazeBrowBlushOverlay(
                        poseProvider = poseProvider,
                        modifier = Modifier.fillMaxSize(),
                    )

                    MayaLipSyncOverlay(
                        isSpeaking = isSpeaking,
                        emotion = emotion,
                        poseProvider = poseProvider,
                        mouthOpennessFlow = mouthOpennessFlow,
                        mouthRoundnessFlow = mouthRoundnessFlow,
                        modifier = Modifier.fillMaxSize(),
                    )

                    MayaEyeBlinkOverlay(
                        isSpeaking = isSpeaking,
                        isThinking = isThinking,
                        poseProvider = poseProvider,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Layer 3: Midground Stage Props (Translucent Laptop & Thinking Orbs behind typing forearms)
                    MayaStagePropsOverlay(
                        poseProvider = poseProvider,
                        phaseProvider = phaseProvider,
                        primaryColorProvider = auraColorProvider,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Layer 4: 2-Bone Analytical IK Articulated Hoodie Arms & Hands
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val pose = poseProvider()
                        val leftShoulderLive = MayaArticulatedRigMath.deformHeadTorsoPoint(
                            MayaPoseFrame.LEFT_SHOULDER_X,
                            MayaPoseFrame.LEFT_SHOULDER_Y,
                            pose,
                        )
                        val rightShoulderLive = MayaArticulatedRigMath.deformHeadTorsoPoint(
                            MayaPoseFrame.RIGHT_SHOULDER_X,
                            MayaPoseFrame.RIGHT_SHOULDER_Y,
                            pose,
                        )
                        val leftIk = MayaArticulatedRigMath.solveTwoBoneIk(
                            crop = layers.leftArmCrop,
                            shoulderLive = leftShoulderLive,
                            targetWrist = Vec2(pose.leftWristX, pose.leftWristY),
                            wristCurlDeg = pose.leftWristCurlDeg,
                        )
                        val rightIk = MayaArticulatedRigMath.solveTwoBoneIk(
                            crop = layers.rightArmCrop,
                            shoulderLive = rightShoulderLive,
                            targetWrist = Vec2(pose.rightWristX, pose.rightWristY),
                            wristCurlDeg = pose.rightWristCurlDeg,
                        )
                        val leftVerts = MayaArticulatedRigMath.buildArmIkMeshVerts(
                            crop = layers.leftArmCrop,
                            liveIk = leftIk,
                            stageWidth = size.width,
                            stageHeight = size.height,
                            outVerts = leftArmVertsBuf,
                        )
                        val rightVerts = MayaArticulatedRigMath.buildArmIkMeshVerts(
                            crop = layers.rightArmCrop,
                            liveIk = rightIk,
                            stageWidth = size.width,
                            stageHeight = size.height,
                            outVerts = rightArmVertsBuf,
                        )

                        drawIntoCanvas { canvas ->
                            val nc = canvas.nativeCanvas
                            val sx = size.width / MayaArticulatedRigMath.REF_W
                            val shadowOffX = 3f * sx
                            val shadowOffY = 4f * sx

                            // Soft drop shadow beneath raised arms (skipped on software emulator for speed)
                            if (!isEmulator && pose.thinkWeight + pose.workWeight + pose.talkWeight + pose.happyWeight > 0.12f) {
                                nc.save()
                                nc.translate(shadowOffX, shadowOffY)
                                nc.drawBitmapMesh(
                                    layers.leftArmBitmap,
                                    MayaArticulatedRigMath.ARM_MESH_COLS,
                                    MayaArticulatedRigMath.ARM_MESH_ROWS,
                                    leftVerts,
                                    0,
                                    null,
                                    0,
                                    shadowPaint,
                                )
                                nc.drawBitmapMesh(
                                    layers.rightArmBitmap,
                                    MayaArticulatedRigMath.ARM_MESH_COLS,
                                    MayaArticulatedRigMath.ARM_MESH_ROWS,
                                    rightVerts,
                                    0,
                                    null,
                                    0,
                                    shadowPaint,
                                )
                                nc.restore()
                            }

                            nc.drawBitmapMesh(
                                layers.leftArmBitmap,
                                MayaArticulatedRigMath.ARM_MESH_COLS,
                                MayaArticulatedRigMath.ARM_MESH_ROWS,
                                leftVerts,
                                0,
                                null,
                                0,
                                meshPaint,
                            )
                            nc.drawBitmapMesh(
                                layers.rightArmBitmap,
                                MayaArticulatedRigMath.ARM_MESH_COLS,
                                MayaArticulatedRigMath.ARM_MESH_ROWS,
                                rightVerts,
                                0,
                                null,
                                0,
                                meshPaint,
                            )
                        }
                    }

                    // Layer 5: Foreground Diwali Diya & Golden Sparkles beside her celebratory gesture
                    MayaDiwaliFestiveOverlay(
                        poseProvider = poseProvider,
                        phaseProvider = phaseProvider,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        // Bottom seamless backdrop gradient blend
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(84.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, blendBackground))),
        )
    }
}
