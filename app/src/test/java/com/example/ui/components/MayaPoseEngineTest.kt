package com.example.ui.components

import com.example.control.MayaEmotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class MayaPoseEngineTest {

    private fun runFrames(
        blender: MayaPoseBlender,
        signal: MayaCharacterSignal,
        seconds: Float,
        fps: Int = 60,
    ): List<MayaPoseFrame> {
        val dt = 1f / fps.toFloat()
        val steps = (seconds * fps).toInt().coerceAtLeast(1)
        val out = ArrayList<MayaPoseFrame>(steps)
        repeat(steps) { idx ->
            // Modulate speech energy realistically when speaking
            val sig = if (signal.isSpeaking && signal.speechEnergy <= 0f) {
                val e = 0.25f + 0.65f * abs(kotlin.math.sin(idx * 0.23f))
                signal.copy(speechEnergy = e)
            } else {
                signal
            }
            out.add(blender.step(dt, sig))
        }
        return out
    }

    @Test
    fun idleState_exhibitsContinuousBreathingSwayAndSubtleWristMotion() {
        val blender = MayaPoseBlender()
        val frames = runFrames(blender, MayaCharacterSignal(), seconds = 5.0f)

        val minBreath = frames.minOf { it.torsoBreathScaleY }
        val maxBreath = frames.maxOf { it.torsoBreathScaleY }
        val minSway = frames.minOf { it.torsoSwayX }
        val maxSway = frames.maxOf { it.torsoSwayX }
        val minTilt = frames.minOf { it.headTiltDeg }
        val maxTilt = frames.maxOf { it.headTiltDeg }
        val leftRangeY = frames.maxOf { it.leftWristY } - frames.minOf { it.leftWristY }
        val rightRangeY = frames.maxOf { it.rightWristY } - frames.minOf { it.rightWristY }

        assertTrue("Expected chest breathing scale variation, got [$minBreath..$maxBreath]", maxBreath - minBreath > 0.004f)
        assertTrue("Expected gentle posture sway, got [$minSway..$maxSway]", maxSway - minSway > 2.0f)
        assertTrue("Expected natural head tilt sway, got [$minTilt..$maxTilt]", maxTilt - minTilt > 1.5f)
        assertTrue("Expected subtle idle left wrist breathing drift: $leftRangeY", leftRangeY > 2.5f)
        assertTrue("Expected subtle idle right wrist breathing drift: $rightRangeY", rightRangeY > 2.5f)
    }

    @Test
    fun talkingState_liftsHandsIntoConversationalGesturesAndModulatesHead() {
        val blender = MayaPoseBlender()
        val frames = runFrames(
            blender,
            MayaCharacterSignal(isSpeaking = true, emotion = MayaEmotion.NEUTRAL),
            seconds = 2.5f,
        )
        val settled = frames.drop(60)
        val minRightY = settled.minOf { it.rightWristY }
        val rightSpanY = settled.maxOf { it.rightWristY } - minRightY
        val headNodSpan = settled.maxOf { it.headNodPx } - settled.minOf { it.headNodPx }
        val headTiltSpan = settled.maxOf { it.headTiltDeg } - settled.minOf { it.headTiltDeg }

        assertTrue("Talking right hand should raise well above rest (y<445), got minY=$minRightY", minRightY < 445f)
        assertTrue("Talking hand should animate continuously, got spanY=$rightSpanY", rightSpanY > 18f)
        assertTrue("Talking head should nod expressively, got span=$headNodSpan", headNodSpan > 1.5f)
        assertTrue("Talking head should tilt expressively, got span=$headTiltSpan", headTiltSpan > 2.0f)
    }

    @Test
    fun listeningState_tiltsHeadAttentivelyKeepsEyeContactAndRaisesBrow() {
        val blender = MayaPoseBlender()
        val frames = runFrames(
            blender,
            MayaCharacterSignal(isListening = true),
            seconds = 2.0f,
        )
        val last = frames.last()
        val maxAbsGazeX = frames.drop(50).maxOf { abs(it.gazeX) }

        assertTrue("Listening should blend weight > 0.85, got ${last.listenWeight}", last.listenWeight > 0.85f)
        assertTrue("Listening should tilt head curiously (>3.5 deg), got ${last.headTiltDeg}", last.headTiltDeg > 3.5f)
        assertTrue("Listening should keep steady eye contact (|gazeX| < 0.22), got $maxAbsGazeX", maxAbsGazeX < 0.22f)
        assertTrue("Listening should raise brows attentively (>0.25), got ${last.browRaise}", last.browRaise > 0.25f)
        assertTrue("Listening should raise right hand slightly from rest (<460), got ${last.rightWristY}", last.rightWristY < 460f)
    }

    @Test
    fun thinkingState_movesRightHandToChinTiltsHeadAndGlancesUpRight() {
        val blender = MayaPoseBlender()
        val frames = runFrames(
            blender,
            MayaCharacterSignal(isThinking = true, emotion = MayaEmotion.THINKING),
            seconds = 2.0f,
        )
        val last = frames.last()
        val rightIk = MayaArticulatedRigMath.solveTwoBoneIk(
            crop = MayaArticulatedRigMath.RIGHT_ARM_CROP,
            shoulderLive = MayaArticulatedRigMath.deformHeadTorsoPoint(
                MayaPoseFrame.RIGHT_SHOULDER_X,
                MayaPoseFrame.RIGHT_SHOULDER_Y,
                last,
            ),
            targetWrist = Vec2(last.rightWristX, last.rightWristY),
            wristCurlDeg = last.rightWristCurlDeg,
        )

        assertTrue("Thinking weight should exceed 0.85, got ${last.thinkWeight}", last.thinkWeight > 0.85f)
        assertTrue("Thinking head should tilt negatively toward chin-hand (<-4.5 deg), got ${last.headTiltDeg}", last.headTiltDeg < -4.5f)
        assertTrue("Thinking right wrist should rise near chin zone (<310), got ${last.rightWristY}", last.rightWristY < 310f)
        assertTrue("Thinking fingertips should touch chin area (x in 265..335, y in 175..240), got ${rightIk.fingertips}",
            rightIk.fingertips.x in 265f..335f && rightIk.fingertips.y in 175f..240f,
        )
        assertTrue("Thinking gaze should glance thoughtfully up-right, got (${last.gazeX}, ${last.gazeY})",
            last.gazeX > 0.35f && last.gazeY < -0.25f,
        )
    }

    @Test
    fun workingState_bringsBothHandsToLaptopWithAlternatingTypingMotion() {
        val blender = MayaPoseBlender()
        val frames = runFrames(
            blender,
            MayaCharacterSignal(isWorking = true, isDiwaliContext = false),
            seconds = 2.0f,
        )
        val settled = frames.drop(60)
        val last = settled.last()
        val leftYRange = settled.maxOf { it.leftWristY } - settled.minOf { it.leftWristY }
        val rightYRange = settled.maxOf { it.rightWristY } - settled.minOf { it.rightWristY }
        val maxPhaseDiff = settled.maxOf { abs(it.typingPhaseLeft - it.typingPhaseRight) }

        val leftIk = MayaArticulatedRigMath.solveTwoBoneIk(
            crop = MayaArticulatedRigMath.LEFT_ARM_CROP,
            shoulderLive = MayaArticulatedRigMath.deformHeadTorsoPoint(
                MayaPoseFrame.LEFT_SHOULDER_X,
                MayaPoseFrame.LEFT_SHOULDER_Y,
                last,
            ),
            targetWrist = Vec2(last.leftWristX, last.leftWristY),
            wristCurlDeg = last.leftWristCurlDeg,
        )
        val rightIk = MayaArticulatedRigMath.solveTwoBoneIk(
            crop = MayaArticulatedRigMath.RIGHT_ARM_CROP,
            shoulderLive = MayaArticulatedRigMath.deformHeadTorsoPoint(
                MayaPoseFrame.RIGHT_SHOULDER_X,
                MayaPoseFrame.RIGHT_SHOULDER_Y,
                last,
            ),
            targetWrist = Vec2(last.rightWristX, last.rightWristY),
            wristCurlDeg = last.rightWristCurlDeg,
        )

        assertTrue("Laptop should become clearly visible (>0.85), got ${last.laptopVisibility}", last.laptopVisibility > 0.85f)
        assertTrue("Left fingertips should reach keyboard area (x in 230..320, y in 475..545), got ${leftIk.fingertips}",
            leftIk.fingertips.x in 230f..320f && leftIk.fingertips.y in 475f..545f,
        )
        assertTrue("Right fingertips should reach keyboard area (x in 240..335, y in 475..545), got ${rightIk.fingertips}",
            rightIk.fingertips.x in 240f..335f && rightIk.fingertips.y in 475f..545f,
        )
        assertTrue("Left wrist should bounce while typing, got range=$leftYRange", leftYRange > 4.0f)
        assertTrue("Right wrist should bounce while typing, got range=$rightYRange", rightYRange > 4.0f)
        assertTrue("Left & right typing phases must alternate, got maxDiff=$maxPhaseDiff", maxPhaseDiff > 0.35f)
        assertTrue("Maya should focus head & gaze down on laptop (nod>3.5, gazeY>0.35), got nod=${last.headNodPx}, gazeY=${last.gazeY}",
            last.headNodPx > 3.5f && last.gazeY > 0.35f,
        )
    }

    @Test
    fun happyState_drivesCuteSmileEyeCrescentBlushAndExcitedHandWave() {
        val blender = MayaPoseBlender()
        val frames = runFrames(
            blender,
            MayaCharacterSignal(isHappy = true, isSpeaking = true, emotion = MayaEmotion.HAPPY),
            seconds = 2.0f,
        )
        val settled = frames.drop(60)
        val last = settled.last()
        val rightWaveSpanX = settled.maxOf { it.rightWristX } - settled.minOf { it.rightWristX }

        assertTrue("Happy eyeSmile should brighten (>0.6), got ${last.eyeSmile}", last.eyeSmile > 0.6f)
        assertTrue("Happy mouthSmileLift should widen (>0.6), got ${last.mouthSmileLift}", last.mouthSmileLift > 0.6f)
        assertTrue("Happy cheekBlush should warm (>0.45), got ${last.cheekBlush}", last.cheekBlush > 0.45f)
        assertTrue("Happy right hand should lift cheerfully (<410), got ${last.rightWristY}", last.rightWristY < 410f)
        assertTrue("Happy hand should wave dynamically, got spanX=$rightWaveSpanX", rightWaveSpanX > 14f)
    }

    @Test
    fun diwaliExample_distinguishesFestiveTalkingVsDiwaliLaptopPlanning() {
        assertTrue(MayaCharacterSignal.detectDiwaliContext("Diwali website banao na Maya"))
        assertTrue(MayaCharacterSignal.detectDiwaliContext("Happy Deepawali decoration idea batao"))
        assertFalse(MayaCharacterSignal.detectDiwaliContext("Aaj ka weather kaisa hai"))

        assertTrue(
            MayaCharacterSignal.detectWorkingContext(
                isLiveCodeActive = true,
                isLiveCodeCompleted = false,
                isLoadingOrStreaming = true,
                "Diwali website banao",
            )
        )
        assertTrue(
            MayaCharacterSignal.detectWorkingContext(
                isLiveCodeActive = false,
                isLiveCodeCompleted = false,
                isLoadingOrStreaming = true,
                "Diwali decoration planning checklist design karo",
            )
        )

        val blender = MayaPoseBlender()
        val diwaliTalking = runFrames(
            blender,
            MayaCharacterSignal(isSpeaking = true, isDiwaliContext = true, emotion = MayaEmotion.HAPPY),
            seconds = 1.8f,
        ).last()
        assertTrue("Diwali talking glow should activate (>0.4), got ${diwaliTalking.diwaliFestiveGlow}", diwaliTalking.diwaliFestiveGlow > 0.4f)
        assertTrue("Diwali talking keeps laptop hidden (<0.1), got ${diwaliTalking.laptopVisibility}", diwaliTalking.laptopVisibility < 0.1f)

        val diwaliWorking = runFrames(
            blender,
            MayaCharacterSignal(isWorking = true, isDiwaliContext = true),
            seconds = 1.8f,
        ).last()
        assertTrue("Diwali working glow should stay bright (>0.4), got ${diwaliWorking.diwaliFestiveGlow}", diwaliWorking.diwaliFestiveGlow > 0.4f)
        assertTrue("Diwali website building must reveal laptop (>0.85), got ${diwaliWorking.laptopVisibility}", diwaliWorking.laptopVisibility > 0.85f)
    }

    @Test
    fun rapidStateTransitions_blendSmoothlyWithoutAbruptSnapsOrNaNs() {
        val blender = MayaPoseBlender()
        val sequence = listOf(
            MayaCharacterSignal(), // Idle
            MayaCharacterSignal(isListening = true), // Listening
            MayaCharacterSignal(isThinking = true, emotion = MayaEmotion.THINKING), // Thinking
            MayaCharacterSignal(isWorking = true, isDiwaliContext = true), // Diwali Working
            MayaCharacterSignal(isSpeaking = true, isDiwaliContext = true, emotion = MayaEmotion.HAPPY), // Diwali Talking
            MayaCharacterSignal(isHappy = true, emotion = MayaEmotion.HAPPY), // Happy
            MayaCharacterSignal(), // Back to Idle
        )

        var prev: MayaPoseFrame? = null
        var maxDeltaWrist = 0f
        var maxDeltaTilt = 0f

        for (sig in sequence) {
            val seg = runFrames(blender, sig, seconds = 1.0f)
            for (frame in seg) {
                assertFalse(frame.leftWristX.isNaN() || frame.leftWristY.isNaN())
                assertFalse(frame.rightWristX.isNaN() || frame.rightWristY.isNaN())
                assertFalse(frame.headTiltDeg.isNaN() || frame.laptopVisibility.isNaN())

                prev?.let { p ->
                    val dL = hypot(frame.leftWristX - p.leftWristX, frame.leftWristY - p.leftWristY)
                    val dR = hypot(frame.rightWristX - p.rightWristX, frame.rightWristY - p.rightWristY)
                    val dT = abs(frame.headTiltDeg - p.headTiltDeg)
                    maxDeltaWrist = maxOf(maxDeltaWrist, maxOf(dL, dR))
                    maxDeltaTilt = maxOf(maxDeltaTilt, dT)
                }
                prev = frame
            }
        }

        // Across 1/60s frames even instantaneous signal flips must never jump sharply
        assertTrue("Max single-frame wrist delta exceeded smooth bound (<=35px): $maxDeltaWrist", maxDeltaWrist <= 35f)
        assertTrue("Max single-frame head tilt delta exceeded smooth bound (<=2.0 deg): $maxDeltaTilt", maxDeltaTilt <= 2.0f)
    }

    @Test
    fun articulatedRigMath_preservesBoneLengthsMeshCountsAndOutwardElbowPole() {
        val pose = MayaPoseFrame(
            headTiltDeg = -6f,
            headNodPx = 3f,
            torsoSwayX = -2f,
            torsoBreathScaleY = 1.008f,
            leftWristX = 222f,
            leftWristY = 466f,
            rightWristX = 308f,
            rightWristY = 276f,
        )

        val torsoVerts = MayaArticulatedRigMath.buildHeadTorsoMeshVerts(pose, stageWidth = 560f, stageHeight = 815f)
        val expectedTorsoLen = (MayaArticulatedRigMath.TORSO_MESH_COLS + 1) * (MayaArticulatedRigMath.TORSO_MESH_ROWS + 1) * 2
        assertEquals(expectedTorsoLen, torsoVerts.size)
        assertTrue(torsoVerts.all { it.isFinite() })

        // Verify neck seam continuity (no abrupt jump between y=254 torso and y=192 head)
        val belowNeck = MayaArticulatedRigMath.deformHeadTorsoPoint(278f, 255f, pose)
        val midNeck = MayaArticulatedRigMath.deformHeadTorsoPoint(278f, 223f, pose)
        val aboveNeck = MayaArticulatedRigMath.deformHeadTorsoPoint(278f, 191f, pose)
        assertTrue("Neck seam must deform smoothly", hypot(aboveNeck.x - midNeck.x, aboveNeck.y - midNeck.y) < 40f)
        assertTrue("Neck seam must deform smoothly", hypot(midNeck.x - belowNeck.x, midNeck.y - belowNeck.y) < 40f)

        val lShoulder = MayaArticulatedRigMath.deformHeadTorsoPoint(MayaPoseFrame.LEFT_SHOULDER_X, MayaPoseFrame.LEFT_SHOULDER_Y, pose)
        val rShoulder = MayaArticulatedRigMath.deformHeadTorsoPoint(MayaPoseFrame.RIGHT_SHOULDER_X, MayaPoseFrame.RIGHT_SHOULDER_Y, pose)
        val leftIk = MayaArticulatedRigMath.solveTwoBoneIk(MayaArticulatedRigMath.LEFT_ARM_CROP, lShoulder, Vec2(pose.leftWristX, pose.leftWristY), 8f)
        val rightIk = MayaArticulatedRigMath.solveTwoBoneIk(MayaArticulatedRigMath.RIGHT_ARM_CROP, rShoulder, Vec2(pose.rightWristX, pose.rightWristY), 16f)

        val actualL1 = hypot(leftIk.elbow.x - leftIk.shoulder.x, leftIk.elbow.y - leftIk.shoulder.y)
        val actualL2 = hypot(leftIk.wrist.x - leftIk.elbow.x, leftIk.wrist.y - leftIk.elbow.y)
        assertEquals(MayaArticulatedRigMath.LEFT_ARM_CROP.boneL1, actualL1, 0.5f)
        assertEquals(MayaArticulatedRigMath.LEFT_ARM_CROP.boneL2, actualL2, 0.5f)
        assertTrue("Left elbow must bend outward/downward below shoulder", leftIk.elbow.y > leftIk.shoulder.y)
        assertTrue("Right elbow must bend downward below chin-touch wrist", rightIk.elbow.y > rightIk.wrist.y)

        val leftVerts = MayaArticulatedRigMath.buildArmIkMeshVerts(MayaArticulatedRigMath.LEFT_ARM_CROP, leftIk, 560f, 815f)
        val expectedArmLen = (MayaArticulatedRigMath.ARM_MESH_COLS + 1) * (MayaArticulatedRigMath.ARM_MESH_ROWS + 1) * 2
        assertEquals(expectedArmLen, leftVerts.size)
        assertTrue(leftVerts.all { it.isFinite() })
    }
}
