package com.example.ui.components

import com.example.control.MayaEmotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure Kotlin semantic character state & smooth continuous pose choreography engine for Maya.
 * Zero Android framework dependencies so every movement curve and transition can be tested
 * deterministically on JVM at 60fps.
 */
enum class MayaCharacterActivity {
    IDLE,
    LISTENING,
    TALKING,
    THINKING,
    WORKING,
    HAPPY,
}

data class MayaCharacterSignal(
    val isSpeaking: Boolean = false,
    val isListening: Boolean = false,
    val isThinking: Boolean = false,
    val isWorking: Boolean = false,
    val isHappy: Boolean = false,
    val isDiwaliContext: Boolean = false,
    val emotion: MayaEmotion = MayaEmotion.NEUTRAL,
    val speechEnergy: Float = 0f,
) {
    fun primaryActivity(): MayaCharacterActivity = when {
        isWorking -> MayaCharacterActivity.WORKING
        isThinking && !isSpeaking -> MayaCharacterActivity.THINKING
        isSpeaking && (isHappy || emotion == MayaEmotion.HAPPY || emotion == MayaEmotion.PLAYFUL) ->
            MayaCharacterActivity.HAPPY
        isSpeaking -> MayaCharacterActivity.TALKING
        isListening -> MayaCharacterActivity.LISTENING
        isHappy || emotion == MayaEmotion.HAPPY || emotion == MayaEmotion.PLAYFUL ->
            MayaCharacterActivity.HAPPY
        else -> MayaCharacterActivity.IDLE
    }

    companion object {
        private val DIWALI_KEYWORDS = listOf(
            "diwali",
            "deepawali",
            "deepavali",
            "diya",
            "rangoli",
            "lantern",
            "festiv",
            "patakhe",
            "shubh",
            "lakshmi",
            "celebrat",
        )

        private val WORKING_KEYWORDS = listOf(
            "website",
            "webpage",
            "code",
            "html",
            "script",
            "program",
            "build",
            "creating",
            "decoration",
            "planning",
            "planner",
            "itinerary",
            "writing",
            "design",
        )

        fun detectDiwaliContext(vararg texts: String?): Boolean {
            val combined = texts.filterNotNull().joinToString(" ").lowercase()
            if (combined.isBlank()) return false
            return DIWALI_KEYWORDS.any { combined.contains(it) }
        }

        fun detectWorkingContext(
            isLiveCodeActive: Boolean,
            isLiveCodeCompleted: Boolean,
            isLoadingOrStreaming: Boolean,
            vararg texts: String?,
        ): Boolean {
            if (isLiveCodeActive && !isLiveCodeCompleted) return true
            if (!isLoadingOrStreaming) return false
            val combined = texts.filterNotNull().joinToString(" ").lowercase()
            return WORKING_KEYWORDS.any { combined.contains(it) }
        }
    }
}

/**
 * Full-body articulated pose snapshot in normalized 560x815 Maya coordinate space.
 * Left = viewer's left (Maya's right arm), Right = viewer's right (Maya's left arm).
 */
data class MayaPoseFrame(
    val idleWeight: Float = 1f,
    val listenWeight: Float = 0f,
    val talkWeight: Float = 0f,
    val thinkWeight: Float = 0f,
    val workWeight: Float = 0f,
    val happyWeight: Float = 0f,
    val diwaliWeight: Float = 0f,

    // Upper body / torso / head kinematics
    val torsoBreathScaleY: Float = 1f,
    val torsoSwayX: Float = 0f,
    val torsoBounceY: Float = 0f,
    val headTiltDeg: Float = 0f,
    val headNodPx: Float = 0f,
    val headTurnShiftPx: Float = 0f,
    val hairSwayPx: Float = 0f,

    // Articulated wrist targets in Maya 560x815 reference pixels
    val leftWristX: Float = LEFT_WRIST_REST_X,
    val leftWristY: Float = LEFT_WRIST_REST_Y,
    val leftWristCurlDeg: Float = 0f,

    val rightWristX: Float = RIGHT_WRIST_REST_X,
    val rightWristY: Float = RIGHT_WRIST_REST_Y,
    val rightWristCurlDeg: Float = 0f,

    // Facial & eye expressions
    val gazeX: Float = 0f,
    val gazeY: Float = 0f,
    val browRaise: Float = 0f,
    val eyeSmile: Float = 0f,
    val mouthSmileLift: Float = 0f,
    val cheekBlush: Float = 0.14f,

    // Contextual stage props
    val laptopVisibility: Float = 0f,
    val typingPhaseLeft: Float = 0f,
    val typingPhaseRight: Float = 0f,
    val diwaliFestiveGlow: Float = 0f,
    val diyaOrbX: Float = 368f,
    val diyaOrbY: Float = 382f,
) {
    companion object {
        const val REF_W = 560f
        const val REF_H = 815f

        const val LEFT_SHOULDER_X = 174f
        const val LEFT_SHOULDER_Y = 285f
        const val LEFT_ELBOW_REST_X = 132f
        const val LEFT_ELBOW_REST_Y = 432f
        const val LEFT_WRIST_REST_X = 134f
        const val LEFT_WRIST_REST_Y = 576f

        const val RIGHT_SHOULDER_X = 394f
        const val RIGHT_SHOULDER_Y = 278f
        const val RIGHT_ELBOW_REST_X = 442f
        const val RIGHT_ELBOW_REST_Y = 436f
        const val RIGHT_WRIST_REST_X = 434f
        const val RIGHT_WRIST_REST_Y = 580f
    }
}

/**
 * Stateful, critically-damped continuous blender converting discrete UI/Voice/AI signals
 * into smooth 60/120fps articulated Maya pose frames with zero abrupt pose snapping.
 */
class MayaPoseBlender {
    private var elapsedSec: Float = 0f
    private var smoothedSpeech: Float = 0f

    // Smooth activity blend weights (exponential critically-damped filtering)
    private var wListen = 0f
    private var wTalk = 0f
    private var wThink = 0f
    private var wWork = 0f
    private var wHappy = 0f
    private var wDiwali = 0f

    // Smooth pose channel state to guarantee C1-smooth hand/head transitions even across rapid state switches
    private var curHeadTilt = 0f
    private var curHeadNod = 0f
    private var curHeadShift = 0f
    private var curTorsoSway = 0f
    private var curTorsoBounce = 0f
    private var curHairSway = 0f

    private var curLeftWristX = MayaPoseFrame.LEFT_WRIST_REST_X
    private var curLeftWristY = MayaPoseFrame.LEFT_WRIST_REST_Y
    private var curLeftCurl = 0f

    private var curRightWristX = MayaPoseFrame.RIGHT_WRIST_REST_X
    private var curRightWristY = MayaPoseFrame.RIGHT_WRIST_REST_Y
    private var curRightCurl = 0f

    private var curGazeX = 0f
    private var curGazeY = 0f
    private var curBrowRaise = 0f
    private var curEyeSmile = 0f
    private var curMouthSmile = 0f
    private var curCheekBlush = 0.14f
    private var curLaptopVis = 0f
    private var curDiwaliGlow = 0f

    fun step(dtSeconds: Float, signal: MayaCharacterSignal): MayaPoseFrame {
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)
        elapsedSec += dt
        val t = elapsedSec

        val targetSpeak = if (signal.isSpeaking) 1f else 0f
        val targetWork = if (signal.isWorking) 1f else 0f
        val targetThink = if (signal.isThinking && !signal.isWorking && !signal.isSpeaking) 1f else 0f
        val targetListen = if (signal.isListening && !signal.isSpeaking && !signal.isWorking && !signal.isThinking) 1f else 0f
        val targetHappy = if (
            signal.isHappy ||
            signal.emotion == MayaEmotion.HAPPY ||
            signal.emotion == MayaEmotion.PLAYFUL ||
            (signal.isDiwaliContext && signal.isSpeaking)
        ) 1f else 0f
        val targetDiwali = if (signal.isDiwaliContext) 1f else 0f

        wTalk = smoothApproach(wTalk, targetSpeak, dt, speed = 5.5f)
        wWork = smoothApproach(wWork, targetWork, dt, speed = 4.2f)
        wThink = smoothApproach(wThink, targetThink, dt, speed = 4.4f)
        wListen = smoothApproach(wListen, targetListen, dt, speed = 4.8f)
        wHappy = smoothApproach(wHappy, targetHappy, dt, speed = 4.0f)
        wDiwali = smoothApproach(wDiwali, targetDiwali, dt, speed = 3.6f)

        val activeSum = (wTalk + wWork + wThink + wListen).coerceIn(0f, 1f)
        val wIdle = (1f - activeSum).coerceIn(0f, 1f)

        smoothedSpeech = smoothApproach(
            smoothedSpeech,
            if (signal.isSpeaking) signal.speechEnergy.coerceIn(0f, 1f) else 0f,
            dt,
            speed = 14.0f,
        )

        // Multi-harmonic organic clock curves
        val breathPhase = t * (2f * PI.toFloat() / 4.1f)
        val swayPhase = t * (2f * PI.toFloat() / 5.7f)
        val gestureSlow = t * (2f * PI.toFloat() / 2.9f)
        val gestureMed = t * (2f * PI.toFloat() / 1.85f)
        val microPhase = t * 4.7f
        val typingLeftWave = sin(t * 15.5f)
        val typingRightWave = sin(t * 15.5f + 2.6f)

        val breathWave = sin(breathPhase)
        val swayWave = sin(swayPhase)
        val caringFactor = if (signal.emotion == MayaEmotion.CARING) 1f else 0f

        // --- 1. Target Head & Upper Body Kinematics ---
        val idleHeadTilt = 1.6f * swayWave + 0.6f * sin(t * 0.72f)
        val listenHeadTilt = 5.2f + 1.1f * sin(t * 1.4f) // Curious attentive tilt
        val talkHeadTilt = (3.4f * sin(gestureSlow) + 1.8f * smoothedSpeech * sin(gestureMed))
        val thinkHeadTilt = -6.8f + 0.9f * sin(t * 1.2f) // Thoughtful tilt toward chin-hand
        val workHeadTilt = -2.2f + 1.1f * sin(t * 1.6f)
        val happyExtraTilt = 2.6f * sin(t * 2.4f)

        val targetHeadTilt =
            wIdle * idleHeadTilt +
                wListen * listenHeadTilt +
                wTalk * talkHeadTilt +
                wThink * thinkHeadTilt +
                wWork * workHeadTilt +
                wHappy * happyExtraTilt * (0.4f + 0.6f * wTalk + 0.5f * wIdle)

        val idleHeadNod = -0.9f * breathWave
        val listenHeadNod = 2.0f + 1.9f * sin(t * 2.2f).coerceAtLeast(0f) // Subtle encouraging listening nod
        val talkHeadNod = 3.2f * smoothedSpeech + 1.6f * sin(gestureMed)
        val thinkHeadNod = -2.4f + 0.8f * sin(t * 1.1f)
        val workHeadNod = 6.2f + 1.2f * sin(t * 4.2f) // Looking down softly at laptop screen
        val happyHeadNod = -1.8f * abs(sin(t * 3.1f))

        val targetHeadNod =
            wIdle * idleHeadNod +
                wListen * listenHeadNod +
                wTalk * talkHeadNod +
                wThink * thinkHeadNod +
                wWork * workHeadNod +
                wHappy * happyHeadNod * 0.55f

        val targetHeadShift =
            wIdle * (1.8f * swayWave) +
                wListen * 2.5f +
                wTalk * (2.6f * sin(gestureSlow * 0.85f)) +
                wThink * -3.8f +
                wWork * (1.4f * sin(t * 2.0f))

        val targetTorsoSway =
            wIdle * (2.4f * swayWave) +
                wListen * (1.8f * swayWave) +
                wTalk * (3.6f * sin(gestureSlow * 0.7f)) +
                wThink * -2.2f +
                wWork * (1.1f * sin(t * 2.8f)) +
                wHappy * (2.4f * sin(t * 2.5f))

        val targetTorsoBounce =
            (-1.2f * breathWave) +
                wTalk * (-2.6f * smoothedSpeech) +
                wWork * (2.0f + 0.7f * abs(typingLeftWave)) +
                wHappy * (-3.2f * abs(sin(t * 3.2f)))

        val targetHairSway = targetTorsoSway * 1.35f + targetHeadTilt * 0.45f + 1.4f * sin(t * 1.7f)

        // --- 2. Target Arm & Wrist Choreography (Classic static resting pose with subtle breathing) ---
        val targetLX = MayaPoseFrame.LEFT_WRIST_REST_X + 2.0f * swayWave
        val targetLY = MayaPoseFrame.LEFT_WRIST_REST_Y - 3.0f * (0.5f + 0.5f * breathWave)
        val targetRX = MayaPoseFrame.RIGHT_WRIST_REST_X - 2.0f * swayWave
        val targetRY = MayaPoseFrame.RIGHT_WRIST_REST_Y - 3.0f * (0.5f + 0.5f * breathWave)

        val targetLeftCurl = 0f
        val targetRightCurl = 0f

        // --- 3. Facial Gaze, Brows, Eye Smile & Blush ---
        val targetGazeX =
            wIdle * (0.28f * sin(t * 0.85f)) +
                wListen * (0.06f * sin(t * 0.9f)) + // Steady warm eye contact
                wTalk * (0.18f * sin(t * 1.4f)) +
                wThink * 0.58f + // Thoughtful look up-right
                wWork * (0.45f * sin(t * 2.8f)) // Scanning laptop screen left-to-right

        val targetGazeY =
            wIdle * (0.08f * sin(t * 0.7f)) +
                wListen * -0.04f +
                wTalk * (-0.06f * smoothedSpeech) +
                wThink * -0.45f + // Thoughtful upward glance
                wWork * 0.62f // Focused down on laptop screen

        val targetBrowRaise =
            wListen * 0.42f +
                wTalk * (0.35f + 0.45f * smoothedSpeech) +
                wHappy * 0.55f +
                wThink * -0.25f + // Slight contemplative brow knit
                wWork * -0.18f +
                wDiwali * 0.22f

        val targetEyeSmile = (wHappy * 0.85f + wDiwali * 0.42f + caringFactor * 0.25f + wTalk * 0.20f * smoothedSpeech)
            .coerceIn(0f, 1f)

        val targetMouthSmile = (wHappy * 0.90f + wDiwali * 0.48f + caringFactor * 0.35f + wListen * 0.22f)
            .coerceIn(0f, 1f)

        val targetCheekBlush = (0.14f + wHappy * 0.42f + wDiwali * 0.24f + caringFactor * 0.22f + wTalk * 0.14f)
            .coerceIn(0.10f, 0.78f)

        // Smooth all pose channels continuously with exponential damping
        curHeadTilt = smoothApproach(curHeadTilt, targetHeadTilt, dt, 6.2f)
        curHeadNod = smoothApproach(curHeadNod, targetHeadNod, dt, 7.5f)
        curHeadShift = smoothApproach(curHeadShift, targetHeadShift, dt, 5.8f)
        curTorsoSway = smoothApproach(curTorsoSway, targetTorsoSway, dt, 5.2f)
        curTorsoBounce = smoothApproach(curTorsoBounce, targetTorsoBounce, dt, 7.5f)
        curHairSway = smoothApproach(curHairSway, targetHairSway, dt, 4.5f)

        curLeftWristX = smoothApproach(curLeftWristX, targetLX, dt, 6.8f)
        curLeftWristY = smoothApproach(curLeftWristY, targetLY, dt, 6.8f)
        curLeftCurl = smoothApproach(curLeftCurl, targetLeftCurl, dt, 6.5f)

        curRightWristX = smoothApproach(curRightWristX, targetRX, dt, 6.8f)
        curRightWristY = smoothApproach(curRightWristY, targetRY, dt, 6.8f)
        curRightCurl = smoothApproach(curRightCurl, targetRightCurl, dt, 6.5f)

        curGazeX = smoothApproach(curGazeX, targetGazeX, dt, 7.0f)
        curGazeY = smoothApproach(curGazeY, targetGazeY, dt, 7.0f)
        curBrowRaise = smoothApproach(curBrowRaise, targetBrowRaise, dt, 6.5f)
        curEyeSmile = smoothApproach(curEyeSmile, targetEyeSmile, dt, 5.0f)
        curMouthSmile = smoothApproach(curMouthSmile, targetMouthSmile, dt, 5.0f)
        curCheekBlush = smoothApproach(curCheekBlush, targetCheekBlush, dt, 4.0f)

        curLaptopVis = smoothApproach(curLaptopVis, wWork.coerceIn(0f, 1f), dt, 5.5f)
        curDiwaliGlow = smoothApproach(
            curDiwaliGlow,
            (wDiwali * (0.55f + 0.45f * (0.5f + 0.5f * sin(microPhase * 0.7f)))).coerceIn(0f, 1f),
            dt,
            4.5f,
        )

        val breathScale = 1.0f + 0.0085f * (0.5f + 0.5f * breathWave) + 0.004f * wTalk * smoothedSpeech
        val diyaOrbX = (curRightWristX - 18f).coerceIn(120f, 460f)
        val diyaOrbY = (curRightWristY - 26f).coerceIn(180f, 520f)

        return MayaPoseFrame(
            idleWeight = wIdle,
            listenWeight = wListen,
            talkWeight = wTalk,
            thinkWeight = wThink,
            workWeight = wWork,
            happyWeight = wHappy,
            diwaliWeight = wDiwali,
            torsoBreathScaleY = breathScale,
            torsoSwayX = curTorsoSway,
            torsoBounceY = curTorsoBounce,
            headTiltDeg = curHeadTilt,
            headNodPx = curHeadNod,
            headTurnShiftPx = curHeadShift,
            hairSwayPx = curHairSway,
            leftWristX = curLeftWristX,
            leftWristY = curLeftWristY,
            leftWristCurlDeg = curLeftCurl,
            rightWristX = curRightWristX,
            rightWristY = curRightWristY,
            rightWristCurlDeg = curRightCurl,
            gazeX = curGazeX,
            gazeY = curGazeY,
            browRaise = curBrowRaise,
            eyeSmile = curEyeSmile,
            mouthSmileLift = curMouthSmile,
            cheekBlush = curCheekBlush,
            laptopVisibility = curLaptopVis,
            typingPhaseLeft = if (curLaptopVis > 0.02f) (0.5f + 0.5f * typingLeftWave) else 0f,
            typingPhaseRight = if (curLaptopVis > 0.02f) (0.5f + 0.5f * typingRightWave) else 0f,
            diwaliFestiveGlow = curDiwaliGlow,
            diyaOrbX = diyaOrbX,
            diyaOrbY = diyaOrbY,
        )
    }

    private fun smoothApproach(current: Float, target: Float, dt: Float, speed: Float): Float {
        val alpha = (1f - exp((-speed * dt).toDouble()).toFloat()).coerceIn(0f, 1f)
        return current + (target - current) * alpha
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

    private fun cosApprox(angle: Float): Float = sin(angle + (PI.toFloat() * 0.5f))
}
