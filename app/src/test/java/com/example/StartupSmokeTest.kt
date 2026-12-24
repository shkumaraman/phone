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
    fun `room v5 to v6 migration succeeds and syncs snapshots to Android data and media`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("phone_local.db")
        dbFile.parentFile?.mkdirs()
        listOf("", "-wal", "-shm").forEach { suffix ->
            File(dbFile.path + suffix).delete()
        }

        val v5Db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            v5Db.execSQL("CREATE TABLE IF NOT EXISTS `call_notes` (`normalizedNumber` TEXT NOT NULL, `note` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`normalizedNumber`))")
            v5Db.execSQL("CREATE TABLE IF NOT EXISTS `virtual_contacts` (`id` TEXT NOT NULL, `firstName` TEXT NOT NULL, `lastName` TEXT NOT NULL, `displayName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `email` TEXT NOT NULL, `note` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            v5Db.execSQL("CREATE TABLE IF NOT EXISTS `webrtc_messages` (`id` TEXT NOT NULL, `peerNumber` TEXT NOT NULL, `body` TEXT NOT NULL, `isOutgoing` INTEGER NOT NULL, `status` TEXT NOT NULL, `isRead` INTEGER NOT NULL, `timestampMillis` INTEGER NOT NULL, `mediaUri` TEXT, `mediaMimeType` TEXT, `mediaSizeBytes` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            v5Db.execSQL("CREATE TABLE IF NOT EXISTS `virtual_call_records` (`id` TEXT NOT NULL, `peerNumber` TEXT NOT NULL, `peerName` TEXT NOT NULL, `direction` TEXT NOT NULL, `timestampMillis` INTEGER NOT NULL, `durationSeconds` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            v5Db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_numbers` (`normalizedNumber` TEXT NOT NULL, `displayNumber` TEXT NOT NULL, `label` TEXT NOT NULL, `blockedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`normalizedNumber`))")
            v5Db.execSQL("CREATE TABLE IF NOT EXISTS `caller_feedback` (`normalizedNumber` TEXT NOT NULL, `feedbackType` TEXT NOT NULL, `category` TEXT NOT NULL, `label` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`normalizedNumber`))")
            v5Db.execSQL("CREATE TABLE IF NOT EXISTS `scheduled_messages` (`id` TEXT NOT NULL, `peerAddress` TEXT NOT NULL, `peerName` TEXT NOT NULL, `body` TEXT NOT NULL, `channel` TEXT NOT NULL, `simSubscriptionId` INTEGER, `scheduledAtMillis` INTEGER NOT NULL, `status` TEXT NOT NULL, `errorMessage` TEXT, `createdAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            v5Db.execSQL("CREATE TABLE IF NOT EXISTS `voicemails` (`id` TEXT NOT NULL, `peerNumber` TEXT NOT NULL, `peerName` TEXT NOT NULL, `audioUri` TEXT NOT NULL, `durationSeconds` INTEGER NOT NULL, `timestampMillis` INTEGER NOT NULL, `isRead` INTEGER NOT NULL, `isOutgoing` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            v5Db.execSQL("CREATE TABLE IF NOT EXISTS `call_recordings` (`id` TEXT NOT NULL, `peerNumber` TEXT NOT NULL, `peerName` TEXT NOT NULL, `channel` TEXT NOT NULL, `filePath` TEXT NOT NULL, `durationSeconds` INTEGER NOT NULL, `fileSizeBytes` INTEGER NOT NULL, `timestampMillis` INTEGER NOT NULL, `isTwoWay` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            v5Db.execSQL(
                "INSERT INTO `webrtc_messages` (`id`, `peerNumber`, `body`, `isOutgoing`, `status`, `isRead`, `timestampMillis`, `mediaUri`, `mediaMimeType`, `mediaSizeBytes`) " +
                    "VALUES ('msg_v5_1', '+919876543210', 'Legacy v5 message', 1, 'SENT', 1, 1700000000000, NULL, NULL, 0)"
            )
            v5Db.version = 5
        } finally {
            v5Db.close()
        }

        val migratedDb = WebRtcProvidesModule.provideDatabase(context)
        try {
            val existing = migratedDb.webRtcMessageDao().getById("msg_v5_1")
            assertEquals("Legacy v5 message", existing?.body)
            assertEquals("ALWAYS", existing?.photoTimerMode)

            migratedDb.webRtcMessageDao().upsert(
                WebRtcMessageEntity(
                    id = "msg_v6_1",
                    peerNumber = "+919876543210",
                    body = "Timed photo",
                    isOutgoing = true,
                    status = "SENT",
                    isRead = true,
                    timestampMillis = 1700000001000L,
                    photoTimerMode = "ONCE"
                )
            )
            migratedDb.chatDisappearingSettingDao().upsert(
                ChatDisappearingSettingEntity(
                    normalizedPeerNumber = "+919876543210",
                    durationSeconds = 86400L
                )
            )
            migratedDb.cachedLinkPreviewDao().upsert(
                CachedLinkPreviewEntity(
                    url = "https://example.com",
                    domain = "example.com",
                    title = "Example"
                )
            )

            assertEquals(1, migratedDb.chatDisappearingSettingDao().observeAll().first().size)
            assertEquals("Example", migratedDb.cachedLinkPreviewDao().getByUrl("https://example.com")?.title)

            AppStorageDirs.initializeHierarchy(context)
            PhoneStorageHelper.syncDatabaseSnapshot(context, migratedDb)

            val dataBackup = File(PhoneStorageHelper.dataDatabasesDir(context), "phone_local.db")
            val mediaBackup = File(PhoneStorageHelper.mediaDatabasesBackupDir(context), "phone_local.db")
            assertTrue("Expected Android/data DB snapshot", dataBackup.exists() && dataBackup.length() > 0L)
            assertTrue("Expected Android/media DB snapshot", mediaBackup.exists() && mediaBackup.length() > 0L)
        } finally {
            migratedDb.close()
        }
    }
}
