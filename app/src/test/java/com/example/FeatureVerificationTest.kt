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
import android.net.Uri
import com.ska.phone.core.telecom.AppStorageDirs
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.MediaCompressionHelper
import com.ska.phone.core.telecom.SimSlotInfo
import com.ska.phone.core.webrtc.AppPreferencesState
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.PhoneStorageHelper
import com.ska.phone.core.webrtc.PhotoTimerMode
import com.ska.phone.core.webrtc.WebRtcMessageEntity
import com.ska.phone.core.webrtc.WebRtcMessageStatus
import com.ska.phone.core.webrtc.di.WebRtcProvidesModule
import com.ska.phone.feature.dialer.AddToContactsBottomSheet
import com.ska.phone.feature.dialer.ContactDraft
import com.ska.phone.feature.dialer.ContactsScreen
import com.ska.phone.feature.dialer.DialerUiState
import com.ska.phone.feature.messages.MessageThreadScreen
import com.ska.phone.feature.messages.MessagesUiState
import com.ska.phone.feature.messages.NewChatScreen
import com.ska.phone.feature.settings.SettingsScreen
import com.ska.phone.feature.settings.SettingsUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import java.io.File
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
    fun `add to contacts sheet hides favorite star suggests existing contacts and hands off draft`() {
        var handoffDraft: ContactDraft? = null
        var savedRequest: com.ska.phone.core.telecom.ContactSaveRequest? = null
        val googleTarget = ContactStorageTarget.GoogleAccount(
            accountName = "ska.user@gmail.com",
            accountType = "com.google"
        )
        val existingRahul = com.ska.phone.core.telecom.DeviceContact(
            id = "c_rahul",
            rawContactId = "r_rahul",
            firstName = "Rahul",
            lastName = "Kumar",
            displayName = "Rahul Kumar",
            numbers = listOf(com.ska.phone.core.telecom.LabeledPhoneNumber("+91 98765 00000", "Mobile")),
            storageTarget = googleTarget
        )
        composeRule.setContent {
            MaterialTheme {
                AddToContactsBottomSheet(
                    prefillNumber = "+91 62036 19986",
                    storageTargets = listOf(googleTarget, ContactStorageTarget.DevicePhone),
                    hasWriteContacts = true,
                    existingContacts = listOf(existingRahul),
                    onRequestWritePermission = {},
                    onSave = { savedRequest = it },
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
        assertEquals(0, composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("quick_add_favorite_button")).fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("quick_add_name_input").performTextInput("Rahul")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("quick_add_suggestions_card").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_add_suggestion_c_rahul").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("quick_add_linked_contact_banner").assertIsDisplayed()

        // Direct save from sheet appends new number to existing contact
        composeRule.onNodeWithTag("quick_add_save_button").performClick()
        composeRule.waitForIdle()
        assertEquals("c_rahul", savedRequest?.existingContactId)
        assertEquals(2, savedRequest?.resolvedPhoneNumbers?.size)

        // More details also hands off linked existing contact
        composeRule.onNodeWithTag("quick_add_more_details_button").performClick()
        composeRule.waitForIdle()

        assertNotNull(handoffDraft)
        assertEquals("Rahul", handoffDraft?.firstName)
        assertEquals("Kumar", handoffDraft?.lastName)
        assertEquals("+91 62036 19986", handoffDraft?.primaryNumber)
        assertEquals("c_rahul", handoffDraft?.existingContact?.id)
        assertEquals(googleTarget, handoffDraft?.selectedTarget)
    }

    @Test
    fun `create edit contact hides favorite star and supports unlimited labeled phone rows`() {
        var savedRequest: com.ska.phone.core.telecom.ContactSaveRequest? = null
        val simTarget = ContactStorageTarget.SimCard(
            subscriptionId = 1,
            slotIndex = 0,
            carrierName = "Jio",
            accountName = null,
            accountType = null
        )
        composeRule.setContent {
            MaterialTheme {
                com.ska.phone.feature.dialer.CreateEditContactScreen(
                    prefillNumber = "+91 98765 11111",
                    storageTargets = listOf(simTarget, ContactStorageTarget.DevicePhone),
                    hasWriteContacts = true,
                    onRequestWritePermission = {},
                    onSave = { savedRequest = it },
                    onCancel = {}
                )
            }
        }

        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("create_contact_favorite_button")).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("contact_phone_input").assertIsDisplayed()
        composeRule.onNodeWithTag("phone_label_dropdown_0").assertIsDisplayed()
        composeRule.onNodeWithTag("add_phone_row_button").assertIsDisplayed()

        composeRule.onNodeWithTag("add_phone_row_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("contact_phone_input_1").performTextInput("+91 98765 22222")
        composeRule.onNodeWithTag("add_phone_row_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("contact_phone_input_2").performTextInput("+91 98765 33333")
        composeRule.onNodeWithTag("save_contact_button").performClick()
        composeRule.waitForIdle()

        assertEquals(3, savedRequest?.resolvedPhoneNumbers?.size)
        assertEquals("Mobile", savedRequest?.resolvedPhoneNumbers?.get(0)?.label)
        assertEquals("Work", savedRequest?.resolvedPhoneNumbers?.get(1)?.label)
        assertEquals("Home", savedRequest?.resolvedPhoneNumbers?.get(2)?.label)
    }

    @Test
    fun `self chat hides sim smsip chips and photo timer badge`() {
        composeRule.setContent {
            MaterialTheme {
                MessageThreadScreen(
                    state = MessagesUiState(
                        activePeerAddress = "+919876500001",
                        activePeerName = "You",
                        composerChannel = CallChannel.VOIP,
                        isSelfChat = true,
                        simSlots = listOf(
                            SimSlotInfo(
                                subscriptionId = 1,
                                slotIndex = 0,
                                displayName = "Airtel",
                                carrierName = "Airtel",
                                number = "+919988776655"
                            )
                        )
                    ),
                    onBack = {},
                    onSelectChannel = {},
                    onSelectSim = {},
                    onAttachImage = {},
                    onRemoveAttachment = {},
                    onSend = {},
                    onDeleteMessage = { _, _ -> },
                    onSimCall = { _, _ -> },
                    onVoipCall = {},
                    onVideoCall = {},
                    onFallbackUseSim = {},
                    onFallbackQueue = {},
                    onFallbackDismiss = {},
                    onCreateMmsFallbackIntent = { null },
                    onSendMmsViaSmsip = {},
                    onDismissMmsFallback = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer_mode_sim_1").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_mode_voip").assertDoesNotExist()
        composeRule.onNodeWithTag("photo_timer_badge").assertDoesNotExist()
        composeRule.onNodeWithText("Message").assertIsDisplayed()
    }

    @Test
    fun `timed photos route to private internal cache and clear legacy external folder`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheCanonical = context.cacheDir.canonicalFile.path
        assertTrue(AppStorageDirs.timedMediaDir(context).canonicalFile.path.startsWith(cacheCanonical))
        assertTrue(PhoneStorageHelper.timedMediaDir(context).canonicalFile.path.startsWith(cacheCanonical))

        val legacyDir = File(AppStorageDirs.externalDataRoot(context), "TimedMedia").apply { mkdirs() }
        val legacyFile = File(legacyDir, "old_secret.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertTrue(legacyFile.exists())

        AppStorageDirs.initializeHierarchy(context)
        assertFalse(legacyFile.exists())

        val externalImage = File(AppStorageDirs.mediaImagesDir(context), "temp_send.jpg").apply {
            writeBytes(byteArrayOf(4, 5, 6, 7))
        }
        val movedUri = MediaCompressionHelper.moveFileToTimedCache(
            context = context,
            uriString = Uri.fromFile(externalImage).toString()
        )
        assertNotNull(movedUri)
        assertFalse("Original external image should be deleted after relocation", externalImage.exists())
        val movedFile = File(Uri.parse(movedUri!!).path!!)
        assertTrue(movedFile.exists())
        assertTrue(movedFile.canonicalFile.path.startsWith(cacheCanonical))
        MediaCompressionHelper.deleteLocalFileIfOwned(context, movedUri)
        assertFalse(movedFile.exists())
    }
}
