package com.ska.phone.core.webrtc.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.ska.phone.core.webrtc.BlockedNumberDao
import com.ska.phone.core.webrtc.CachedLinkPreviewDao
import com.ska.phone.core.webrtc.CallNoteDao
import com.ska.phone.core.webrtc.CallRecordingDao
import com.ska.phone.core.webrtc.CallerFeedbackDao
import com.ska.phone.core.webrtc.ChatDisappearingSettingDao
import com.ska.phone.core.webrtc.PhoneDatabase
import com.ska.phone.core.webrtc.PhoneStorageHelper
import com.ska.phone.core.webrtc.ScheduledMessageDao
import com.ska.phone.core.webrtc.SpaceDao
import com.ska.phone.core.webrtc.SpaceMemberDao
import com.ska.phone.core.webrtc.SpaceMessageDao
import com.ska.phone.core.webrtc.StreamWebRtcCallEngine
import com.ska.phone.core.webrtc.VirtualCallRecordDao
import com.ska.phone.core.webrtc.VirtualContactDao
import com.ska.phone.core.webrtc.VoicemailDao
import com.ska.phone.core.webrtc.WebRtcCallEngine
import com.ska.phone.core.webrtc.WebRtcMessageDao
import com.ska.phone.core.webrtc.network.DefaultSignalingRepository
import com.ska.phone.core.webrtc.network.SignalingRepository
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object WebRtcProvidesModule {
    @Provides
    @Singleton
    fun provideMoshi(): Moshi {
        return Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        return OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): PhoneDatabase {
        val dbName = PhoneStorageHelper.ensureInternalDatabaseReady(context)
        return Room.databaseBuilder(
            context,
            PhoneDatabase::class.java,
            dbName
        )
            .addMigrations(MIGRATION_2_3)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    super.onOpen(db)
                    runCatching {
                        db.query("PRAGMA synchronous = NORMAL").use { it.moveToFirst() }
                        db.query("PRAGMA temp_store = MEMORY").use { it.moveToFirst() }
                        db.query("PRAGMA cache_size = -8192").use { it.moveToFirst() }
                    }
                }
            })
            .build()
    }

    @Provides
    fun provideCallNoteDao(db: PhoneDatabase): CallNoteDao = db.callNoteDao()

    @Provides
    fun provideVirtualContactDao(db: PhoneDatabase): VirtualContactDao = db.virtualContactDao()

    @Provides
    fun provideWebRtcMessageDao(db: PhoneDatabase): WebRtcMessageDao = db.webRtcMessageDao()

    @Provides
    fun provideVirtualCallRecordDao(db: PhoneDatabase): VirtualCallRecordDao = db.virtualCallRecordDao()

    @Provides
    fun provideBlockedNumberDao(db: PhoneDatabase): BlockedNumberDao = db.blockedNumberDao()

    @Provides
    fun provideCallerFeedbackDao(db: PhoneDatabase): CallerFeedbackDao = db.callerFeedbackDao()

    @Provides
    fun provideScheduledMessageDao(db: PhoneDatabase): ScheduledMessageDao = db.scheduledMessageDao()

    @Provides
    fun provideVoicemailDao(db: PhoneDatabase): VoicemailDao = db.voicemailDao()

    @Provides
    fun provideCallRecordingDao(db: PhoneDatabase): CallRecordingDao = db.callRecordingDao()

    @Provides
    fun provideChatDisappearingSettingDao(db: PhoneDatabase): ChatDisappearingSettingDao = db.chatDisappearingSettingDao()

    @Provides
    fun provideCachedLinkPreviewDao(db: PhoneDatabase): CachedLinkPreviewDao = db.cachedLinkPreviewDao()

    @Provides
    fun provideSpaceDao(db: PhoneDatabase): SpaceDao = db.spaceDao()

    @Provides
    fun provideSpaceMemberDao(db: PhoneDatabase): SpaceMemberDao = db.spaceMemberDao()

    @Provides
    fun provideSpaceMessageDao(db: PhoneDatabase): SpaceMessageDao = db.spaceMessageDao()

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE spaces ADD COLUMN avatarLocalUri TEXT")
            db.execSQL("ALTER TABLE spaces ADD COLUMN avatarUpdatedAtMillis INTEGER NOT NULL DEFAULT 0")
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WebRtcBindsModule {
    @Binds
    @Singleton
    abstract fun bindSignalingRepository(impl: DefaultSignalingRepository): SignalingRepository

    @Binds
    @Singleton
    abstract fun bindWebRtcCallEngine(impl: StreamWebRtcCallEngine): WebRtcCallEngine
}
