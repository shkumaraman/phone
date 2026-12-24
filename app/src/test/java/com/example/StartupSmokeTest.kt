package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.ska.phone.core.telecom.AppStorageDirs
import com.ska.phone.core.webrtc.CachedLinkPreviewEntity
import com.ska.phone.core.webrtc.ChatDisappearingSettingEntity
import com.ska.phone.core.webrtc.PhoneStorageHelper
import com.ska.phone.core.webrtc.WebRtcMessageEntity
import com.ska.phone.core.webrtc.di.WebRtcProvidesModule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StartupSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `main activity launches and navigates across all tabs without crashing`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_recents").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_keypad").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_contacts").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_messages").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_recents").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `database db initializes cleanly with Space tables and syncs snapshots`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("database.db")
        dbFile.parentFile?.mkdirs()
        listOf("", "-wal", "-shm").forEach { suffix ->
            File(dbFile.path + suffix).delete()
        }

        val db = WebRtcProvidesModule.provideDatabase(context)
        try {
            db.webRtcMessageDao().upsert(
                WebRtcMessageEntity(
                    id = "msg_v1_1",
                    peerNumber = "+919876543210",
                    body = "Timed photo",
                    isOutgoing = true,
                    status = "SENT",
                    isRead = true,
                    timestampMillis = 1700000001000L,
                    photoTimerMode = "ONCE"
                )
            )
            db.chatDisappearingSettingDao().upsert(
                ChatDisappearingSettingEntity(
                    normalizedPeerNumber = "+919876543210",
                    durationSeconds = 86400L
                )
            )
            db.cachedLinkPreviewDao().upsert(
                CachedLinkPreviewEntity(
                    url = "https://example.com",
                    domain = "example.com",
                    title = "Example"
                )
            )
            db.spaceDao().upsert(
                com.ska.phone.core.webrtc.SpaceEntity(
                    spaceId = "space_test_1",
                    name = "Team",
                    ownerNumber = "+919876543210"
                )
            )
            assertEquals("Team", db.spaceDao().getById("space_test_1")?.name)
            assertEquals(1, db.chatDisappearingSettingDao().observeAll().first().size)
            assertEquals("Example", db.cachedLinkPreviewDao().getByUrl("https://example.com")?.title)

            AppStorageDirs.initializeHierarchy(context)
            PhoneStorageHelper.syncDatabaseSnapshot(context, db)

            val dataBackup = File(PhoneStorageHelper.dataDatabasesDir(context), "database.db")
            val mediaBackup = File(PhoneStorageHelper.mediaDatabasesBackupDir(context), "database.db")
            assertTrue("Expected database.db live file", dbFile.exists())
            assertTrue("Expected Android/data DB snapshot", dataBackup.exists() && dataBackup.length() > 0L)
            assertTrue("Expected Android/media DB snapshot", mediaBackup.exists() && mediaBackup.length() > 0L)
        } finally {
            db.close()
        }
    }
}
