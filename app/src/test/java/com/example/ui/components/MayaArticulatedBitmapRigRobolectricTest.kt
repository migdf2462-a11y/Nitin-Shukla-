package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.example.control.MayaEmotion
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MayaArticulatedBitmapRigRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun bitmapLayerExtractor_cleanlySeparatesTorsoLeftArmAndRightArmFromPortrait() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val raw = BitmapFactory.decodeResource(context.resources, R.drawable.img_maya_character, opts)
        assertEquals(560, raw.width)
        assertEquals(815, raw.height)

        val layers = MayaBitmapLayerExtractor.buildLayers(raw)
        assertEquals(560, layers.torsoHeadBitmap.width)
        assertEquals(815, layers.torsoHeadBitmap.height)
        assertEquals(MayaArticulatedRigMath.LEFT_ARM_CROP.cropWidth, layers.leftArmBitmap.width)
        assertEquals(MayaArticulatedRigMath.LEFT_ARM_CROP.cropHeight, layers.leftArmBitmap.height)
        assertEquals(MayaArticulatedRigMath.RIGHT_ARM_CROP.cropWidth, layers.rightArmBitmap.width)
        assertEquals(MayaArticulatedRigMath.RIGHT_ARM_CROP.cropHeight, layers.rightArmBitmap.height)

        // Left sleeve mid-bicep center in local crop coordinates (approx ref x=132 -> cropX=86, ref y=410 -> cropY=165)
        val leftSleevePixel = layers.leftArmBitmap.getPixel(86, 165)
        assertTrue("Left sleeve pixel must remain opaque, alpha=${Color.alpha(leftSleevePixel)}", Color.alpha(leftSleevePixel) > 220)

        // Outer navy margin pixel inside left arm crop (ref x=52 -> cropX=6, ref y=410 -> cropY=165) must key transparent
        val leftMarginPixel = layers.leftArmBitmap.getPixel(6, 165)
        assertTrue("Background around left arm must be transparent, alpha=${Color.alpha(leftMarginPixel)}", Color.alpha(leftMarginPixel) < 30)

        // Torso layer where resting left sleeve used to hang (ref x=120, y=420) must be cleanly inpainted to dark navy
        val inpaintedLeft = layers.torsoHeadBitmap.getPixel(120, 420)
        assertTrue(
            "Inpainted resting arm region on torso must match dark navy background, rgb=(${Color.red(inpaintedLeft)},${Color.green(inpaintedLeft)},${Color.blue(inpaintedLeft)})",
            Color.red(inpaintedLeft) < 40 && Color.green(inpaintedLeft) < 45 && Color.blue(inpaintedLeft) < 75,
        )

        // Right sleeve cat-logo forearm area in local crop coordinates (ref x=436 -> cropX=64, ref y=410 -> cropY=170)
        val rightSleevePixel = layers.rightArmBitmap.getPixel(64, 170)
        assertTrue("Right sleeve pixel must remain opaque, alpha=${Color.alpha(rightSleevePixel)}", Color.alpha(rightSleevePixel) > 220)
    }

    @Test
    fun realisticComposeCharacterStage_rendersWithoutCrashAcrossAllActivityModes() {
        val mouthOpen = MutableStateFlow(0f)
        val mouthRound = MutableStateFlow(0.25f)
        val signalState = androidx.compose.runtime.mutableStateOf(MayaCharacterSignal())

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val s = signalState.value
            RealisticComposeCharacterStage(
                isSpeaking = s.isSpeaking,
                isThinking = s.isThinking,
                isListening = s.isListening,
                isWorking = s.isWorking,
                isHappy = s.isHappy,
                isDiwaliContext = s.isDiwaliContext,
                emotion = s.emotion,
                mouthOpennessFlow = mouthOpen,
                mouthRoundnessFlow = mouthRound,
                blendBackground = ComposeColor(0xFF0A0E24),
                primaryColor = ComposeColor(0xFF4F8CFF),
            )
        }

        val modes = listOf(
            MayaCharacterSignal(),
            MayaCharacterSignal(isListening = true),
            MayaCharacterSignal(isThinking = true, emotion = MayaEmotion.THINKING),
            MayaCharacterSignal(isWorking = true, isDiwaliContext = false),
            MayaCharacterSignal(isWorking = true, isDiwaliContext = true),
            MayaCharacterSignal(isSpeaking = true, isDiwaliContext = true, isHappy = true, emotion = MayaEmotion.HAPPY),
            MayaCharacterSignal(isSpeaking = true, emotion = MayaEmotion.NEUTRAL),
        )

        for (mode in modes) {
            signalState.value = mode
            mouthOpen.value = if (mode.isSpeaking) 0.72f else 0f
            repeat(20) {
                composeRule.mainClock.advanceTimeBy(16L)
            }
        }
    }
}
