package com.ska.phone.core.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

object SmsEventBus {
    private val _incomingSms = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 16)
    val incomingSms: SharedFlow<Pair<String, String>> = _incomingSms.asSharedFlow()

    fun emitIncoming(address: String, body: String) {
        _incomingSms.tryEmit(address to body)
    }
}

@Singleton
class SmsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun hasReadSms(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasSendSms(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    suspend fun getThreadSummaries(limit: Int = 100): List<SmsThreadSummary> = withContext(Dispatchers.IO) {
        if (!hasReadSms()) return@withContext emptyList()
        val map = linkedMapOf<String, MutableList<SmsMessageRecord>>()
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE,
            Telephony.Sms.READ,
            Telephony.Sms.STATUS,
            Telephony.Sms.SUBSCRIPTION_ID
        )
        try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
                val threadIdx = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val readIdx = cursor.getColumnIndex(Telephony.Sms.READ)
                val statusIdx = cursor.getColumnIndex(Telephony.Sms.STATUS)
                val subIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

                var count = 0
                while (cursor.moveToNext() && count < 600) {
                    val address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty() else ""
                    if (address.isBlank()) continue
                    val normalizedKey = normalizePhoneNumber(address).ifBlank { address }
                    val record = SmsMessageRecord(
                        id = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else "$count",
                        threadId = if (threadIdx >= 0) cursor.getString(threadIdx).orEmpty() else normalizedKey,
                        address = address,
                        body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else "",
                        timestampMillis = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L,
                        isOutgoing = if (typeIdx >= 0) cursor.getInt(typeIdx) != Telephony.Sms.MESSAGE_TYPE_INBOX else false,
                        isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true,
                        status = if (statusIdx >= 0) cursor.getInt(statusIdx) else Telephony.Sms.STATUS_NONE,
                        subscriptionId = if (subIdx >= 0) cursor.getInt(subIdx) else null
                    )
                    map.getOrPut(normalizedKey) { mutableListOf() }.add(record)
                    count++
                }
            }
        } catch (_: SecurityException) {
            return@withContext emptyList()
        } catch (_: Exception) {
            return@withContext emptyList()
        }

        map.entries.take(limit).map { (key, messages) ->
            val latest = messages.maxByOrNull { it.timestampMillis } ?: messages.first()
            SmsThreadSummary(
                threadId = latest.threadId.ifBlank { key },
                address = latest.address,
                snippet = latest.body,
                timestampMillis = latest.timestampMillis,
                unreadCount = messages.count { !it.isOutgoing && !it.isRead },
                messageCount = messages.size,
                subscriptionId = latest.subscriptionId
            )
        }.sortedByDescending { it.timestampMillis }
    }

    suspend fun getMessagesForAddress(address: String): List<SmsMessageRecord> = withContext(Dispatchers.IO) {
        if (!hasReadSms()) return@withContext emptyList()
        val targetNormalized = normalizePhoneNumber(address)
        val result = mutableListOf<SmsMessageRecord>()
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE,
            Telephony.Sms.READ,
            Telephony.Sms.STATUS,
            Telephony.Sms.SUBSCRIPTION_ID
        )
        try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
                val threadIdx = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val readIdx = cursor.getColumnIndex(Telephony.Sms.READ)
                val statusIdx = cursor.getColumnIndex(Telephony.Sms.STATUS)
                val subIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

                while (cursor.moveToNext()) {
                    val rowAddress = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty() else ""
                    val rowNormalized = normalizePhoneNumber(rowAddress)
                    val matches = rowAddress.equals(address, ignoreCase = true) ||
                        (targetNormalized.length >= 7 && rowNormalized.endsWith(targetNormalized.takeLast(10)))
                    if (!matches) continue
                    result.add(
                        SmsMessageRecord(
                            id = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else "${result.size}",
                            threadId = if (threadIdx >= 0) cursor.getString(threadIdx).orEmpty() else "",
                            address = rowAddress,
                            body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else "",
                            timestampMillis = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L,
                            isOutgoing = if (typeIdx >= 0) cursor.getInt(typeIdx) != Telephony.Sms.MESSAGE_TYPE_INBOX else false,
                            isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true,
                            status = if (statusIdx >= 0) cursor.getInt(statusIdx) else Telephony.Sms.STATUS_NONE,
                            subscriptionId = if (subIdx >= 0) cursor.getInt(subIdx) else null
                        )
                    )
                }
            }
        } catch (_: Exception) {
            return@withContext emptyList()
        }
        result
    }

    suspend fun sendSms(address: String, body: String, subscriptionId: Int?): Result<Unit> = withContext(Dispatchers.IO) {
        if (!hasSendSms()) {
            return@withContext Result.failure(SecurityException("Send SMS permission is required."))
        }
        if (address.isBlank() || body.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Recipient and message are required."))
        }
        return@withContext try {
            val smsManager = resolveSmsManager(subscriptionId)
            val parts = smsManager.divideMessage(body)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(address, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(address, null, body, null, null)
            }
            if (Telephony.Sms.getDefaultSmsPackage(context) == context.packageName) {
                val values = ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, address)
                    put(Telephony.Sms.BODY, body)
                    put(Telephony.Sms.DATE, System.currentTimeMillis())
                    put(Telephony.Sms.READ, 1)
                    put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
                    if (subscriptionId != null && subscriptionId >= 0) {
                        put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId)
                    }
                }
                context.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendMmsImage(
        address: String,
        caption: String,
        imageUriString: String,
        mimeType: String = "image/jpeg",
        subscriptionId: Int?,
        requestId: String = java.util.UUID.randomUUID().toString()
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!hasSendSms()) {
            return@withContext Result.failure(SecurityException("Send SMS permission is required for MMS."))
        }
        if (address.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Recipient is required."))
        }
        val airplaneOn = runCatching {
            android.provider.Settings.Global.getInt(
                context.contentResolver,
                android.provider.Settings.Global.AIRPLANE_MODE_ON,
                0
            ) == 1
        }.getOrDefault(false)
        if (airplaneOn) {
            return@withContext Result.failure(IllegalStateException("Airplane mode is on. Turn it off to send MMS."))
        }
        return@withContext try {
            val mmsMedia = MediaCompressionHelper.recompressForMms(context, imageUriString)
                .getOrElse { return@withContext Result.failure(it) }
            val imageBytes = mmsMedia.file.readBytes()
            val pduBytes = MmsPduBuilder.buildSendReq(
                toAddress = address,
                imageBytes = imageBytes,
                imageMimeType = mimeType,
                caption = caption
            )
            val (pduFile, pduUri) = MediaCompressionHelper.createMmsPduFile(context)
            pduFile.writeBytes(pduBytes)

            val sentIntent = android.content.Intent(context, MmsStatusReceiver::class.java).apply {
                action = MmsStatusReceiver.ACTION_MMS_SENT
                putExtra(MmsStatusReceiver.EXTRA_REQUEST_ID, requestId)
                putExtra(MmsStatusReceiver.EXTRA_ADDRESS, address)
                putExtra(MmsStatusReceiver.EXTRA_CAPTION, caption)
                putExtra(MmsStatusReceiver.EXTRA_MEDIA_URI, imageUriString)
                putExtra(MmsStatusReceiver.EXTRA_MIME_TYPE, mimeType)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
            } else {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = android.app.PendingIntent.getBroadcast(
                context,
                requestId.hashCode(),
                sentIntent,
                flags
            )

            val smsManager = resolveSmsManager(subscriptionId)
            smsManager.sendMultimediaMessage(context, pduUri, null, null, pendingIntent)
            Result.success(requestId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun createSystemMmsShareIntent(
        address: String,
        caption: String,
        imageUriString: String,
        mimeType: String = "image/jpeg"
    ): android.content.Intent? {
        val shareUri = MediaCompressionHelper.toShareableUri(context, imageUriString) ?: return null
        return android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra("address", address)
            if (caption.isNotBlank()) {
                putExtra("sms_body", caption)
                putExtra(android.content.Intent.EXTRA_TEXT, caption)
            }
            putExtra(android.content.Intent.EXTRA_STREAM, shareUri)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun markThreadRead(address: String): Unit = withContext(Dispatchers.IO) {
        if (!hasReadSms()) return@withContext
        try {
            val values = ContentValues().apply {
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
            }
            context.contentResolver.update(
                Telephony.Sms.Inbox.CONTENT_URI,
                values,
                "${Telephony.Sms.ADDRESS} = ? AND ${Telephony.Sms.READ} = 0",
                arrayOf(address)
            )
        } catch (_: Exception) {
        }
    }

    suspend fun deleteMessage(id: String): Boolean = withContext(Dispatchers.IO) {
        val rawId = id.removePrefix("sms_")
        return@withContext try {
            context.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms._ID} = ?",
                arrayOf(rawId)
            ) > 0
        } catch (_: Exception) {
            false
        }
    }

    suspend fun deleteThread(address: String): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            context.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms.ADDRESS} = ?",
                arrayOf(address)
            ) > 0
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveSmsManager(subscriptionId: Int?): SmsManager {
        return if (subscriptionId != null && subscriptionId >= 0) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java).createForSubscriptionId(subscriptionId)
            } else {
                SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                SmsManager.getDefault()
            }
        }
    }
}
