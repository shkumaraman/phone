package com.ska.phone.core.telecom

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class MmsSendResult(
    val requestId: String,
    val address: String,
    val caption: String,
    val mediaUri: String,
    val mimeType: String,
    val success: Boolean,
    val errorMessage: String? = null
)

object MmsStatusEventBus {
    private val _results = MutableSharedFlow<MmsSendResult>(extraBufferCapacity = 16)
    val results: SharedFlow<MmsSendResult> = _results.asSharedFlow()

    fun emit(result: MmsSendResult) {
        _results.tryEmit(result)
    }
}

class MmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MMS_SENT) return
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
        val address = intent.getStringExtra(EXTRA_ADDRESS).orEmpty()
        val caption = intent.getStringExtra(EXTRA_CAPTION).orEmpty()
        val mediaUri = intent.getStringExtra(EXTRA_MEDIA_URI).orEmpty()
        val mimeType = intent.getStringExtra(EXTRA_MIME_TYPE).orEmpty().ifBlank { "image/jpeg" }
        val isSuccess = resultCode == Activity.RESULT_OK
        val errorMessage = if (isSuccess) null else describeMmsError(resultCode)
        MmsStatusEventBus.emit(
            MmsSendResult(
                requestId = requestId,
                address = address,
                caption = caption,
                mediaUri = mediaUri,
                mimeType = mimeType,
                success = isSuccess,
                errorMessage = errorMessage
            )
        )
    }

    private fun describeMmsError(code: Int): String {
        return when (code) {
            SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS -> "Unable to connect to carrier MMS network."
            SmsManager.MMS_ERROR_CONFIGURATION_ERROR -> "Carrier MMS APN is not configured on this SIM."
            SmsManager.MMS_ERROR_HTTP_FAILURE -> "Carrier MMS server failed to accept the message."
            SmsManager.MMS_ERROR_IO_ERROR -> "Network I/O error while sending MMS."
            SmsManager.MMS_ERROR_NO_DATA_NETWORK -> "Mobile data is required to send carrier MMS."
            SmsManager.MMS_ERROR_INVALID_APN -> "Invalid carrier MMS APN settings."
            SmsManager.MMS_ERROR_RETRY -> "Temporary carrier error while sending MMS."
            else -> "Carrier rejected the MMS image (code $code)."
        }
    }

    companion object {
        const val ACTION_MMS_SENT = "com.ska.phone.ACTION_MMS_SENT"
        const val EXTRA_REQUEST_ID = "mms_request_id"
        const val EXTRA_ADDRESS = "mms_address"
        const val EXTRA_CAPTION = "mms_caption"
        const val EXTRA_MEDIA_URI = "mms_media_uri"
        const val EXTRA_MIME_TYPE = "mms_mime_type"
    }
}
