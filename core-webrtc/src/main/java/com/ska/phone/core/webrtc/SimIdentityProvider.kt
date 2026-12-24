package com.ska.phone.core.webrtc

import kotlinx.coroutines.flow.Flow

data class DetectedSimLine(
    val subscriptionId: Int,
    val slotIndex: Int,
    val carrierName: String,
    val number: String
) {
    val shortLabel: String
        get() = "SIM ${slotIndex + 1}"
}

interface SimIdentityProvider {
    suspend fun getDetectedSimLines(): List<DetectedSimLine>
    fun observeSimChanges(): Flow<Unit>
}
