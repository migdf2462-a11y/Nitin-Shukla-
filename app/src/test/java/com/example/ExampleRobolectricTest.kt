package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.control.MayaCommandParser
import com.example.control.MayaDeviceCommand
import com.example.data.ai.MayaOfflineResponder
import com.example.data.prefs.MayaUserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Maya", appName)
    }

    @Test
    fun `network truncation helper detects EOF errors`() {
        assertTrue(
            MayaOfflineResponder.isNetworkOrEofError(
                IllegalStateException("Expected end of the object '}', but had 'EOF'")
            )
        )
    }

    @Test
    fun `command parser and offline responder handle wake unlock youtube skip and banter`() {
        val yt = MayaCommandParser.parseDirect("Maya youtube pe kesariya song play karo")
        assertTrue(yt is MayaDeviceCommand.PlayYouTube)
        assertEquals("kesariya", (yt as MayaDeviceCommand.PlayYouTube).query)

        val unlock = MayaCommandParser.parseDirect("maya open my phone")
        assertTrue(unlock is MayaDeviceCommand.WakeAndUnlockPhone)

        val skip = MayaCommandParser.parseDirect("ad skip karo")
        assertTrue(skip is MayaDeviceCommand.SkipYouTubeAd)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val offlineReply = MayaOfflineResponder.replyForLocalOrOffline(context, "kaisi ho", MayaUserSettings())
        assertTrue("Unexpected offline reply: $offlineReply", offlineReply.contains("khush", ignoreCase = true))
    }
}
