package com.example

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasScrollAction
import androidx.test.core.app.ApplicationProvider
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.SimSlotInfo
import com.ska.phone.core.webrtc.AppPreferencesState
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.PhotoTimerMode
import com.ska.phone.core.webrtc.WebRtcMessageEntity
import com.ska.phone.core.webrtc.WebRtcMessageStatus
import com.ska.phone.core.webrtc.di.WebRtcProvidesModule
import com.ska.phone.feature.dialer.AddToContactsBottomSheet
import com.ska.phone.feature.dialer.ContactDraft
import com.ska.phone.feature.dialer.ContactsScreen
import com.ska.phone.feature.dialer.DialerUiState
import com.ska.phone.feature.messages.NewChatScreen
import com.ska.phone.feature.settings.SettingsScreen
import com.ska.phone.feature.settings.SettingsUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class FeatureVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `settings disappearing row and dialog do not use the word local`() {
        composeRule.setContent {
            MaterialTheme {
                SettingsScreen(
                    state = SettingsUiState(
                        preferences = AppPreferencesState(
                            virtualNumber = "+919876500001",
                            defaultDisappearingSeconds = 86400L
                        )
                    ),
                    onBack = {},
                    onRegenerateVirtualNumber = {},
                    onSetDynamicColor = {},
                    onSetThemeMode = {},
                    onOpenCallingAccounts = {},
                    onOpenSoundVibration = {},
                    onOpenVoicemail = {},
                    onOpenCallRecording = {},
                    onOpenPermissionsManager = {},
                    onOpenBlockedNumbers = {},
                    onOpenHelpFeedback = {},
                    onOpenAdvancedSignaling = {},
                    onSetDefaultDisappearingSeconds = {},
                    onCopyMessage = {}
                )
            }
        }

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("open_default_disappearing_row"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_default_disappearing_row").assertIsDisplayed()
        composeRule.onNodeWithText("24 hours · SMSIP timer").assertIsDisplayed()
        composeRule.onNodeWithText("local", substring = true, ignoreCase = true).assertDoesNotExist()

        composeRule.onNodeWithTag("open_default_disappearing_row").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(
            "Applies to new SMSIP messages unless customized in contact info."
        ).assertIsDisplayed()
        composeRule.onNodeWithText("local", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun `your info card hides phone numbers and opens sheet with all own numbers`() {
        val virtualNumber = "+919876500001"
        val simNumber = "+919988776655"
        val formattedVirtual = IndianVirtualNumberGenerator.formatDisplay(virtualNumber)
        val formattedSim = IndianVirtualNumberGenerator.formatDisplay(simNumber)
        var messagedNumber: String? = null

        composeRule.setContent {
            MaterialTheme {
                ContactsScreen(
                    state = DialerUiState(
                        virtualNumber = virtualNumber,
                        simSlots = listOf(
                            SimSlotInfo(
                                subscriptionId = 1,
                                slotIndex = 0,
                                displayName = "Airtel",
                                carrierName = "Airtel",
                                number = simNumber
                            )
                        )
                    ),
                    emptyIllustrationRes = android.R.drawable.ic_menu_myplaces,
                    onSearchChange = {},
                    onSelectAccountFilter = {},
                    onImportVCard = {},
                    onDismissImport = {},
                    onConfirmImport = {},
                    onExportVCard = {},
                    onBulkCopyMove = { _, _, _ -> },
                    onCleanDuplicateGroup = { _, _ -> },
                    onCleanAllDuplicates = {},
                    onContactClick = {},
                    onAddContact = {},
                    onRequestPermissions = {},
                    onOpenSettings = {},
                    onClearCallHistory = {},
                    onOpenHelpFeedback = {},
                    onMessageToast = {},
                    onMessageSelf = { messagedNumber = it }
                )
            }
        }

        composeRule.onNodeWithTag("your_info_card").assertIsDisplayed()
        composeRule.onNodeWithText("Your Info").assertIsDisplayed()
        composeRule.onNodeWithText(formattedVirtual, substring = true).assertDoesNotExist()
        composeRule.onNodeWithText(formattedSim, substring = true).assertDoesNotExist()

        composeRule.onNodeWithTag("your_info_card").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("your_info_line_virtual").assertIsDisplayed()
        composeRule.onNodeWithTag("your_info_line_sim_1").assertIsDisplayed()
        composeRule.onNodeWithText(formattedVirtual).assertIsDisplayed()
        composeRule.onNodeWithText(formattedSim).assertIsDisplayed()

        composeRule.onNodeWithTag("your_info_message_virtual").performClick()
        composeRule.waitForIdle()
        assertEquals(virtualNumber, messagedNumber)
    }

    @Test
    fun `self chat stores text timed photos and disappearing expiry in local room db`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = WebRtcProvidesModule.provideDatabase(context)
        try {
            val now = 1_750_000_000_000L
            val ttlSeconds = 86_400L
            val expiresAt = now + ttlSeconds * 1_000L

            val entries = listOf(
                WebRtcMessageEntity(
                    id = "self_text_1",
                    peerNumber = "+919876500001",
                    body = "Note to self",
                    isOutgoing = true,
                    status = WebRtcMessageStatus.READ.name,
                    isRead = true,
                    timestampMillis = now,
                    photoTimerMode = PhotoTimerMode.ALWAYS.name,
                    disappearingTtlSeconds = ttlSeconds,
                    expiresAtMillis = expiresAt
                ),
                WebRtcMessageEntity(
                    id = "self_photo_once",
                    peerNumber = "+919876500001",
                    body = "",
                    isOutgoing = true,
                    status = WebRtcMessageStatus.READ.name,
                    isRead = true,
                    timestampMillis = now + 1,
                    mediaUri = "file:///tmp/once.jpg",
                    mediaMimeType = "image/jpeg",
                    photoTimerMode = PhotoTimerMode.ONCE.name,
                    disappearingTtlSeconds = ttlSeconds,
                    expiresAtMillis = expiresAt
                ),
                WebRtcMessageEntity(
                    id = "self_photo_10s",
                    peerNumber = "+919988776655",
                    body = "",
                    isOutgoing = true,
                    status = WebRtcMessageStatus.READ.name,
                    isRead = true,
                    timestampMillis = now + 2,
                    mediaUri = "file:///tmp/10s.jpg",
                    mediaMimeType = "image/jpeg",
                    photoTimerMode = PhotoTimerMode.SEC_10.name,
                    disappearingTtlSeconds = ttlSeconds,
                    expiresAtMillis = expiresAt
                ),
                WebRtcMessageEntity(
                    id = "self_photo_30s",
                    peerNumber = "+919988776655",
                    body = "",
                    isOutgoing = true,
                    status = WebRtcMessageStatus.READ.name,
                    isRead = true,
                    timestampMillis = now + 3,
                    mediaUri = "file:///tmp/30s.jpg",
                    mediaMimeType = "image/jpeg",
                    photoTimerMode = PhotoTimerMode.SEC_30.name,
                    disappearingTtlSeconds = ttlSeconds,
                    expiresAtMillis = expiresAt
                )
            )

            entries.forEach { db.webRtcMessageDao().upsert(it) }

            val textRow = db.webRtcMessageDao().getById("self_text_1")
            assertNotNull(textRow)
            assertEquals(WebRtcMessageStatus.READ.name, textRow?.status)
            assertEquals(expiresAt, textRow?.expiresAtMillis)

            val onceRow = db.webRtcMessageDao().getById("self_photo_once")
            assertEquals(PhotoTimerMode.ONCE.name, onceRow?.photoTimerMode)

            val tenSecRow = db.webRtcMessageDao().getById("self_photo_10s")
            assertEquals(PhotoTimerMode.SEC_10.name, tenSecRow?.photoTimerMode)

            val thirtySecRow = db.webRtcMessageDao().getById("self_photo_30s")
            assertEquals(PhotoTimerMode.SEC_30.name, thirtySecRow?.photoTimerMode)
            assertTrue(thirtySecRow?.expiresAtMillis == expiresAt)
        } finally {
            db.close()
        }
    }

    @Test
    fun `new chat send to card does not display trailing message icon`() {
        var selected: String? = null
        composeRule.setContent {
            MaterialTheme {
                NewChatScreen(
                    contacts = emptyList(),
                    onBack = {},
                    onSelectRecipient = { selected = it }
                )
            }
        }

        composeRule.onNodeWithTag("new_chat_recipient_input").performTextInput("+919876543210")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("send_to_new_number_card").assertIsDisplayed()
        composeRule.onNodeWithText("Send to +919876543210").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Open chat").assertDoesNotExist()

        composeRule.onNodeWithTag("send_to_new_number_card").performClick()
        assertEquals("+919876543210", selected)
    }

    @Test
    fun `add to contacts sheet shows google dialer layout and hands off draft via more details`() {
        var handoffDraft: ContactDraft? = null
        val googleTarget = ContactStorageTarget.GoogleAccount(
            accountName = "ska.user@gmail.com",
            accountType = "com.google"
        )
        composeRule.setContent {
            MaterialTheme {
                AddToContactsBottomSheet(
                    prefillNumber = "+91 62036 19986",
                    storageTargets = listOf(googleTarget, ContactStorageTarget.DevicePhone),
                    hasWriteContacts = true,
                    onRequestWritePermission = {},
                    onSave = {},
                    onMoreDetails = { handoffDraft = it },
                    onDismiss = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Add to contacts").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_add_save_button").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_add_phone_input").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_add_storage_picker").assertIsDisplayed()
        composeRule.onNodeWithText("More details").assertIsDisplayed()

        composeRule.onNodeWithTag("quick_add_name_input").performTextInput("Rahul Kumar")
        composeRule.onNodeWithTag("quick_add_favorite_button").performClick()
        composeRule.onNodeWithTag("quick_add_expand_name_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("quick_add_first_name_input").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_add_last_name_input").assertIsDisplayed()

        composeRule.onNodeWithTag("quick_add_more_details_button").performClick()
        composeRule.waitForIdle()

        assertNotNull(handoffDraft)
        assertEquals("Rahul", handoffDraft?.firstName)
        assertEquals("Kumar", handoffDraft?.lastName)
        assertEquals("+91 62036 19986", handoffDraft?.primaryNumber)
        assertTrue(handoffDraft?.isFavorite == true)
        assertEquals(googleTarget, handoffDraft?.selectedTarget)
    }
}
