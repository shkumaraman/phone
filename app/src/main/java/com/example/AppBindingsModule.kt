package com.example

import com.ska.phone.core.telecom.SimManager
import com.ska.phone.core.webrtc.DetectedSimLine
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.SimIdentityProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppBindingsModule {
    @Provides
    @Singleton
    fun provideSimIdentityProvider(simManager: SimManager): SimIdentityProvider {
        return object : SimIdentityProvider {
            override suspend fun getDetectedSimLines(): List<DetectedSimLine> {
                return simManager.getActiveSimSlots().map { slot ->
                    DetectedSimLine(
                        subscriptionId = slot.subscriptionId,
                        slotIndex = slot.slotIndex,
                        carrierName = slot.carrierName,
                        number = IndianVirtualNumberGenerator.normalizeToE164(slot.number)
                    )
                }
            }

            override fun observeSimChanges(): Flow<Unit> = simManager.observeSubscriptionChanges()
        }
    }
}
