package com.ska.phone.core.webrtc.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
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
        val migration1To2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE webrtc_messages ADD COLUMN mediaUri TEXT")
                db.execSQL("ALTER TABLE webrtc_messages ADD COLUMN mediaMimeType TEXT")
                db.execSQL("ALTER TABLE webrtc_messages ADD COLUMN mediaSizeBytes INTEGER NOT NULL DEFAULT 0")
            }
        }
        val migration2To3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS caller_feedback (" +
                        "normalizedNumber TEXT NOT NULL PRIMARY KEY, " +
                        "feedbackType TEXT NOT NULL, " +
                        "category TEXT NOT NULL DEFAULT '', " +
                        "label TEXT NOT NULL DEFAULT '', " +
                        "updatedAtMillis INTEGER NOT NULL DEFAULT 0)"
                )
            }
        }
        val migration3To4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS scheduled_messages (" +
                        "id TEXT NOT NULL PRIMARY KEY, " +
                        "peerAddress TEXT NOT NULL, " +
                        "peerName TEXT NOT NULL, " +
                        "body TEXT NOT NULL, " +
                        "channel TEXT NOT NULL, " +
                        "simSubscriptionId INTEGER, " +
                        "scheduledAtMillis INTEGER NOT NULL, " +
                        "status TEXT NOT NULL DEFAULT 'SCHEDULED', " +
                        "errorMessage TEXT, " +
                        "createdAtMillis INTEGER NOT NULL DEFAULT 0)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS voicemails (" +
                        "id TEXT NOT NULL PRIMARY KEY, " +
                        "peerNumber TEXT NOT NULL, " +
                        "peerName TEXT NOT NULL, " +
                        "audioUri TEXT NOT NULL, " +
                        "durationSeconds INTEGER NOT NULL, " +
                        "timestampMillis INTEGER NOT NULL, " +
                        "isRead INTEGER NOT NULL DEFAULT 0, " +
                        "isOutgoing INTEGER NOT NULL DEFAULT 0)"
                )
            }
        }
        val migration4To5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS call_recordings (" +
                        "id TEXT NOT NULL PRIMARY KEY, " +
                        "peerNumber TEXT NOT NULL, " +
                        "peerName TEXT NOT NULL, " +
                        "channel TEXT NOT NULL, " +
                        "filePath TEXT NOT NULL, " +
                        "durationSeconds INTEGER NOT NULL, " +
                        "fileSizeBytes INTEGER NOT NULL, " +
                        "timestampMillis INTEGER NOT NULL, " +
                        "isTwoWay INTEGER NOT NULL DEFAULT 0)"
                )
            }
        }
        val migration5To6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE webrtc_messages ADD COLUMN photoTimerMode TEXT NOT NULL DEFAULT 'ALWAYS'")
                db.execSQL("ALTER TABLE webrtc_messages ADD COLUMN photoExpired INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE webrtc_messages ADD COLUMN disappearingTtlSeconds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE webrtc_messages ADD COLUMN expiresAtMillis INTEGER")
                db.execSQL("ALTER TABLE webrtc_messages ADD COLUMN deletedForEveryone INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS chat_disappearing_settings (" +
                        "normalizedPeerNumber TEXT NOT NULL PRIMARY KEY, " +
                        "durationSeconds INTEGER NOT NULL, " +
                        "updatedAtMillis INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS cached_link_previews (" +
                        "url TEXT NOT NULL PRIMARY KEY, " +
                        "domain TEXT NOT NULL, " +
                        "title TEXT NOT NULL, " +
                        "description TEXT, " +
                        "imageUrl TEXT, " +
                        "localThumbnailPath TEXT, " +
                        "fetchedAtMillis INTEGER NOT NULL)"
                )
            }
        }
        val dbFile = PhoneStorageHelper.resolveDatabaseFile(context)
        return Room.databaseBuilder(
            context,
            PhoneDatabase::class.java,
            dbFile.absolutePath
        ).addMigrations(migration1To2, migration2To3, migration3To4, migration4To5, migration5To6)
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
