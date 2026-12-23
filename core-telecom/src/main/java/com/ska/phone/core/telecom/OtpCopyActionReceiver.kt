package com.ska.phone.core.telecom

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast

class OtpCopyActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_COPY_OTP) return
        val otp = intent.getStringExtra(EXTRA_OTP).orEmpty().trim()
        if (otp.isBlank()) return
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("OTP", otp))
        Toast.makeText(context, "OTP copied: $otp", Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val ACTION_COPY_OTP = "com.ska.phone.action.COPY_OTP"
        const val EXTRA_OTP = "extra_otp"
    }
}
