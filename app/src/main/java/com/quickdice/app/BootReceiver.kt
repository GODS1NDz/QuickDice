package com.quickdice.app

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!DicePrefs.isPinned(context)) return

        try {
            DiceNotificationService.startPinned(context)
        } catch (_: Exception) {
            // Android 15 may restrict FGS start from BOOT_COMPLETED; post ongoing notification directly as fallback
            try {
                DiceNotificationService.ensureChannel(context)
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.notify(
                    DiceNotificationService.NOTIFICATION_ID,
                    DiceNotificationService.buildNotification(
                        context,
                        DiceNotificationService.Phase.IDLE,
                        DicePrefs.getLastDice(context)
                    )
                )
            } catch (_: Exception) {
                // Ignore if notification permission was revoked
            }
        }
    }
}
