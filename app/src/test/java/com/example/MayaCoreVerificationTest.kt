package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.control.MayaCommandParser
import com.example.control.MayaDeviceCommand
import com.example.control.MayaDeviceController
import com.example.data.ai.MayaMemoryLearner
import com.example.data.ai.MayaOfflineResponder
import com.example.data.local.MayaDatabase
import com.example.data.prefs.MayaUserSettings
import com.example.data.voice.HinglishTtsNormalizer
import com.example.voice.MayaAudioEffectsHelper
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MayaCoreVerificationTest {

    @Test
    fun hinglishNormalizer_handlesGreetingVsEmphaticParticle() {
        val greeting = HinglishTtsNormalizer.toTtsFriendlyHinglish("Hi Maya, kaise ho?", "hinglish")
        assertTrue("Expected greeting 'हाय' in: $greeting", greeting.contains("हाय"))
        assertTrue("Expected 'माया' in: $greeting", greeting.contains("माया"))

        val emphatic = HinglishTtsNormalizer.toTtsFriendlyHinglish("main hi karungi ye kaam", "hinglish")
        assertTrue("Expected emphatic 'ही' in: $emphatic", emphatic.contains("ही"))
        assertTrue("Expected 'मैं' in: $emphatic", emphatic.contains("मैं"))

        val englishOnly = HinglishTtsNormalizer.toTtsFriendlyHinglish("Open YouTube and check battery", "english")
        assertEquals("Open YouTube and check battery", englishOnly)
    }

    @Test
    fun commandParser_parsesHindiHinglishAndEnglishCommands() {
        assertTrue(MayaCommandParser.parseDirect("torch on karo") is MayaDeviceCommand.Torch)
        assertTrue(MayaCommandParser.parseDirect("flashlight off") is MayaDeviceCommand.Torch)
        assertTrue(MayaCommandParser.parseDirect("whatsapp kholo") is MayaDeviceCommand.OpenApp)
        assertTrue(MayaCommandParser.parseDirect("youtube pe kesariya bajao") is MayaDeviceCommand.PlayYouTube)
        assertTrue(MayaCommandParser.parseDirect("mummy ko call lagao") is MayaDeviceCommand.MakeCall)
        assertTrue(MayaCommandParser.parseDirect("subah 6 baje ka alarm lagao") is MayaDeviceCommand.AlarmTime)
        assertTrue(MayaCommandParser.parseDirect("5 min ka timer") is MayaDeviceCommand.TimerSeconds)
        assertTrue(MayaCommandParser.parseDirect("phone silent mode") is MayaDeviceCommand.RingerMode)
        assertTrue(MayaCommandParser.parseDirect("scroll down") is MayaDeviceCommand.Scroll)
        assertNotNull(MayaCommandParser.parseDirect("whatsapp rahul ko hello bhejo"))
    }

    @Test
    fun memoryLearner_blocksSensitiveInfoAndExtractsSafeFacts() {
        assertTrue(MayaMemoryLearner.containsSensitiveInfo("mera otp 482910 hai"))
        assertTrue(MayaMemoryLearner.containsSensitiveInfo("my password is secret123"))
        assertTrue(MayaMemoryLearner.containsSensitiveInfo("upi pin 1234 yaad rakhna"))
        assertTrue(MayaMemoryLearner.containsSensitiveInfo("api key AIzaSyAbcdef"))
        assertTrue(MayaMemoryLearner.containsSensitiveInfo("card 4111 2222 3333 4444"))

        assertTrue(
            "Sensitive OTP must never be extracted into memory",
            MayaMemoryLearner.extractLocalMemories("yaad rakhna mera otp 482910 hai").isEmpty(),
        )
        assertFalse(MayaMemoryLearner.containsSensitiveInfo("mera naam Rahul hai"))
        val extracted = MayaMemoryLearner.extractLocalMemories("mera naam Rahul hai")
        assertTrue(extracted.any { it.first.contains("Rahul", ignoreCase = true) })
    }

    @Test
    fun memoryLearner_deduplicatesAndDeletesByQuery() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MayaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.mayaDao()
            val addedFirst = MayaMemoryLearner.saveUniqueMemories(
                candidates = listOf(
                    "Likes Arijit Singh songs" to "Preference",
                    "Likes Arijit Singh songs" to "Preference",
                    "mera otp 123456 hai" to "General",
                    "Rahul is user's friend" to "People",
                ),
                dao = dao,
            )
            assertEquals("Should store 2 unique non-sensitive memories", 2, addedFirst)

            val deleted = MayaMemoryLearner.deleteMatchingMemories("rahul", dao)
            assertEquals(1, deleted)
            val remaining = dao.getAllMemories()
            assertEquals(1, remaining.size)
            assertTrue(remaining.first().content.contains("Arijit"))
        } finally {
            db.close()
        }
    }

    @Test
    fun offlineResponder_returnsImmediateLocalReplies() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MayaUserSettings(language = "hinglish")
        val timeReply = MayaOfflineResponder.replyForLocalOrOffline(context, "abhi time kya hua", settings)
        assertTrue("Expected offline time reply: $timeReply", timeReply.contains("baj rahe", ignoreCase = true))

        val offlineReply = MayaOfflineResponder.replyForLocalOrOffline(context, "kal ka weather kaisa hoga", settings)
        assertTrue("Expected clear offline status: $offlineReply", offlineReply.contains("internet", ignoreCase = true))
    }

    @Test
    fun audioEffectsHelper_fallsBackGracefullyOnUnsupportedSession() {
        val helper = MayaAudioEffectsHelper()
        val status = helper.attachToSession(0)
        assertFalse(status.aecEnabled)
        assertFalse(status.nsEnabled)
        assertFalse(status.agcEnabled)
        assertTrue(status.summary().contains("Software VAD"))
        helper.release()
    }

    @Test
    fun deviceController_returnsHonestFailureForUnknownApp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = MayaDeviceController(context)
        val result = controller.openAppByName("nonexistent_app_xyz_999")
        assertFalse(result.success)
        assertTrue(result.spokenFeedback.isNotBlank())
    }
}
