package com.ska.phone.core.telecom

enum class CallChannel {
    SIM,
    VOIP
}

enum class CallDirection {
    INCOMING,
    OUTGOING,
    MISSED,
    REJECTED,
    BLOCKED
}

enum class CallPhase {
    IDLE,
    RINGING_INCOMING,
    DIALING,
    CONNECTING,
    ACTIVE,
    HOLD,
    ENDED
}

data class SimSlotInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val number: String
) {
    val shortLabel: String
        get() = "SIM ${slotIndex + 1}"
}

data class UnifiedCallState(
    val phase: CallPhase = CallPhase.IDLE,
    val channel: CallChannel = CallChannel.SIM,
    val simSlotLabel: String? = null,
    val subscriptionId: Int? = null,
    val remoteNumber: String = "",
    val remoteName: String = "",
    val remotePhotoUri: String? = null,
    val remoteLabel: String? = null,
    val isMuted: Boolean = false,
    val isSpeaker: Boolean = false,
    val isOnHold: Boolean = false,
    val isVideoCall: Boolean = false,
    val isCameraEnabled: Boolean = false,
    val isFrontCamera: Boolean = true,
    val canSwap: Boolean = false,
    val startedAtMillis: Long = 0L,
    val statusMessage: String? = null,
    val isSpamWarning: Boolean = false,
    val spamDetail: String? = null,
    val isRecording: Boolean = false,
    val isRecordingTwoWay: Boolean = false,
    val recordingStartedAtMillis: Long = 0L
)

data class CallLogEntry(
    val id: String,
    val number: String,
    val name: String,
    val direction: CallDirection,
    val channel: CallChannel,
    val timestampMillis: Long,
    val durationSeconds: Long,
    val simSubscriptionId: Int? = null,
    val simLabel: String? = null,
    val photoUri: String? = null
)

sealed interface ContactStorageTarget {
    val id: String
    val displayName: String
    val subtitle: String

    data object DevicePhone : ContactStorageTarget {
        override val id: String = "phone"
        override val displayName: String = "Phone"
        override val subtitle: String = "Saved on this device"
    }

    data class GoogleAccount(
        val accountName: String,
        val accountType: String = "com.google"
    ) : ContactStorageTarget {
        override val id: String = "google:$accountName"
        override val displayName: String = accountName
        override val subtitle: String = "Google account"
    }

    data class SimCard(
        val subscriptionId: Int,
        val slotIndex: Int,
        val carrierName: String,
        val accountName: String? = null,
        val accountType: String? = null
    ) : ContactStorageTarget {
        override val id: String = "sim:$subscriptionId"
        override val displayName: String = "SIM ${slotIndex + 1}"
        override val subtitle: String = carrierName.ifBlank { "SIM card storage" }
    }

    data object VoipVirtual : ContactStorageTarget {
        override val id: String = "voip"
        override val displayName: String = "VoIP Virtual"
        override val subtitle: String = "Local virtual directory"
    }
}

data class DeviceContact(
    val id: String,
    val rawContactId: String? = null,
    val firstName: String,
    val lastName: String,
    val displayName: String,
    val numbers: List<LabeledPhoneNumber>,
    val email: String = "",
    val note: String = "",
    val photoUri: String? = null,
    val storageTarget: ContactStorageTarget = ContactStorageTarget.DevicePhone,
    val isFavorite: Boolean = false,
    val isSaved: Boolean = true
)

data class LabeledPhoneNumber(
    val number: String,
    val label: String = "Mobile"
)

data class ContactSaveRequest(
    val existingContactId: String? = null,
    val existingRawContactId: String? = null,
    val firstName: String,
    val lastName: String,
    val primaryNumber: String,
    val primaryLabel: String = "Mobile",
    val secondaryNumber: String = "",
    val secondaryLabel: String = "Work",
    val phoneNumbers: List<LabeledPhoneNumber> = emptyList(),
    val email: String = "",
    val note: String = "",
    val photoBytes: ByteArray? = null,
    val target: ContactStorageTarget = ContactStorageTarget.DevicePhone,
    val isFavorite: Boolean = false
) {
    val fullName: String
        get() = listOf(firstName.trim(), lastName.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    val resolvedPhoneNumbers: List<LabeledPhoneNumber>
        get() {
            val fromList = phoneNumbers
                .map { it.copy(number = it.number.trim(), label = it.label.ifBlank { "Mobile" }) }
                .filter { it.number.isNotBlank() }
            if (fromList.isNotEmpty()) return fromList
            return buildList {
                if (primaryNumber.isNotBlank()) {
                    add(LabeledPhoneNumber(primaryNumber.trim(), primaryLabel.ifBlank { "Mobile" }))
                }
                if (secondaryNumber.isNotBlank()) {
                    add(LabeledPhoneNumber(secondaryNumber.trim(), secondaryLabel.ifBlank { "Work" }))
                }
            }
        }
}

data class SmsMessageRecord(
    val id: String,
    val threadId: String,
    val address: String,
    val body: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean,
    val isRead: Boolean,
    val status: Int,
    val subscriptionId: Int? = null,
    val mediaUri: String? = null,
    val mediaMimeType: String? = null
)

data class SmsThreadSummary(
    val threadId: String,
    val address: String,
    val snippet: String,
    val timestampMillis: Long,
    val unreadCount: Int,
    val messageCount: Int,
    val subscriptionId: Int? = null
)

data class PermissionStatusItem(
    val permission: String,
    val title: String,
    val description: String,
    val isGranted: Boolean
)

data class RoleStatusState(
    val isDefaultDialer: Boolean,
    val isDefaultSms: Boolean
)

fun normalizePhoneNumber(raw: String): String {
    val trimmed = raw.trim()
    val hasPlus = trimmed.startsWith("+")
    val digits = trimmed.filter { it.isDigit() }
    return if (hasPlus && digits.isNotEmpty()) "+$digits" else digits
}

fun phoneNumbersMatch(first: String, second: String): Boolean {
    val a = normalizePhoneNumber(first)
    val b = normalizePhoneNumber(second)
    if (a.isEmpty() || b.isEmpty()) return false
    if (a == b) return true
    val aDigits = a.filter { it.isDigit() }
    val bDigits = b.filter { it.isDigit() }
    if (aDigits.length >= 7 && bDigits.length >= 7) {
        val len = minOf(10, aDigits.length, bDigits.length)
        return aDigits.endsWith(bDigits.takeLast(len)) || bDigits.endsWith(aDigits.takeLast(len))
    }
    return false
}

fun List<DeviceContact>.findByPhoneNumber(number: String): DeviceContact? {
    if (number.isBlank()) return null
    val matches = filter { contact ->
        contact.numbers.any { phoneNumbersMatch(it.number, number) }
    }
    return matches.firstOrNull { !it.photoUri.isNullOrBlank() } ?: matches.firstOrNull()
}

class ContactPhoneIndex(contacts: List<DeviceContact>) {
    private val byExactNormalized = HashMap<String, MutableList<DeviceContact>>(contacts.size)
    private val byLast7 = HashMap<String, MutableList<DeviceContact>>(contacts.size)

    init {
        for (contact in contacts) {
            for (labeled in contact.numbers) {
                val norm = normalizePhoneNumber(labeled.number)
                if (norm.isEmpty()) continue
                byExactNormalized.getOrPut(norm) { ArrayList(2) }.add(contact)
                val digits = norm.filter { it.isDigit() }
                if (digits.length >= 7) {
                    byLast7.getOrPut(digits.takeLast(7)) { ArrayList(2) }.add(contact)
                }
            }
        }
    }

    fun find(number: String): DeviceContact? {
        if (number.isBlank()) return null
        val norm = normalizePhoneNumber(number)
        if (norm.isEmpty()) return null
        val digits = norm.filter { it.isDigit() }
        val candidates = if (digits.length >= 7) {
            byLast7[digits.takeLast(7)]
        } else {
            byExactNormalized[norm]
        } ?: return null

        var firstMatch: DeviceContact? = null
        for (contact in candidates) {
            val matched = contact.numbers.any { phoneNumbersMatch(it.number, norm) }
            if (matched) {
                if (!contact.photoUri.isNullOrBlank()) return contact
                if (firstMatch == null) firstMatch = contact
            }
        }
        return firstMatch
    }
}

fun safePositiveHashIndex(value: String, bucketCount: Int): Int {
    if (bucketCount <= 0) return 0
    return (value.hashCode() and 0x7fffffff) % bucketCount
}

fun shouldUsePersonAvatar(name: String): Boolean {
    val firstChar = name.trim().firstOrNull() ?: return true
    return firstChar == '+' || firstChar.isDigit() || !firstChar.isLetter()
}
