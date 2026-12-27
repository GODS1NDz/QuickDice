package com.quickdice.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class DiceNotificationService : Service() {

    enum class Phase { IDLE, ROLLING, LANDING }

    private val handler = Handler(Looper.getMainLooper())
    private var isRolling = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)

        when (intent?.action) {
            ACTION_STOP -> {
                handler.removeCallbacksAndMessages(null)
                isRolling = false
                DicePrefs.setPinned(this, false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_ROLL -> {
                val current = DicePrefs.getLastDice(this)
                if (!isRolling) {
                    // Immediately call startForeground with rolling state so Android 14+ FGS contract is satisfied instantly
                    triggerRoll()
                } else {
                    startForegroundCompat(buildNotification(this, Phase.ROLLING, current))
                }
            }

            ACTION_SYNC -> {
                val current = DicePrefs.getLastDice(this)
                if (!isRolling) {
                    val notif = buildNotification(this, Phase.IDLE, current)
                    startForegroundCompat(notif)
                    notifyManager(notif)
                }
            }

            else -> {
                DicePrefs.setPinned(this, true)
                val current = DicePrefs.getLastDice(this)
                val notif = buildNotification(this, if (isRolling) Phase.ROLLING else Phase.IDLE, current)
                startForegroundCompat(notif)
                notifyManager(notif)
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        isRolling = false
    }

    private fun triggerRoll() {
        isRolling = true
        val finalResult = DicePrefs.nextDiceFair()
        broadcastUiSync(finalResult, rolling = true)

        // Frame 0 (0ms): Inflate rolling layout containing ProgressBar + 16-frame 3D tumbling animation (~18 FPS in SystemUI)
        val rollingNotif = buildNotification(this, Phase.ROLLING, finalResult)
        startForegroundCompat(rollingNotif)
        notifyManager(rollingNotif)
        DicePrefs.vibrateToss(this)

        // Synchronized physics bounce haptics matching the mid-air toss & table bounces
        handler.postDelayed({ DicePrefs.vibrateBounce(this, 0.32f) }, 240L)
        handler.postDelayed({ DicePrefs.vibrateBounce(this, 0.68f) }, 480L)
        handler.postDelayed({ DicePrefs.vibrateBounce(this, 0.44f) }, 700L)

        // 880ms: Transition to tilted landing-bounce frame of the actual rolled face (only 2nd notification update!)
        handler.postDelayed({
            val landNotif = buildNotification(this, Phase.LANDING, finalResult)
            notifyManager(landNotif)
            DicePrefs.vibrateBounce(this, 0.56f)
        }, 880L)

        // 1040ms: Snap cleanly to final settled 3D skeuomorphic die + heavy land vibration (3rd and final update!)
        handler.postDelayed({
            DicePrefs.setLastDice(this, finalResult)
            val settledNotif = buildNotification(this, Phase.IDLE, finalResult)
            notifyManager(settledNotif)
            DicePrefs.vibrateLand(this)
            isRolling = false
            broadcastUiSync(finalResult, rolling = false)
        }, 1040L)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notifyManager(notification: Notification) {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, notification)
    }

    private fun broadcastUiSync(diceValue: Int, rolling: Boolean) {
        val intent = Intent(BROADCAST_DICE_UPDATED).apply {
            setPackage(packageName)
            putExtra(EXTRA_DICE_VALUE, diceValue)
            putExtra(EXTRA_IS_ROLLING, rolling)
        }
        sendBroadcast(intent)
    }

    companion object {
        const val CHANNEL_ID = "quickdice_pinned_v2"
        const val NOTIFICATION_ID = 2026

        const val ACTION_START = "com.quickdice.app.ACTION_START"
        const val ACTION_ROLL = "com.quickdice.app.ACTION_ROLL"
        const val ACTION_SYNC = "com.quickdice.app.ACTION_SYNC"
        const val ACTION_STOP = "com.quickdice.app.ACTION_STOP"

        const val BROADCAST_DICE_UPDATED = "com.quickdice.app.DICE_UPDATED"
        const val EXTRA_DICE_VALUE = "dice_value"
        const val EXTRA_IS_ROLLING = "is_rolling"

        fun startPinned(context: Context) {
            DicePrefs.setPinned(context, true)
            val intent = Intent(context, DiceNotificationService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun syncIfPinned(context: Context) {
            if (!DicePrefs.isPinned(context)) return
            val intent = Intent(context, DiceNotificationService::class.java).apply {
                action = ACTION_SYNC
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Fallback direct notification refresh if FGS start is deferred
                ensureChannel(context)
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildNotification(context, Phase.IDLE, DicePrefs.getLastDice(context)))
            }
        }

        fun stopPinned(context: Context) {
            DicePrefs.setPinned(context, false)
            val intent = Intent(context, DiceNotificationService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.cancel(NOTIFICATION_ID)
            }
        }

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return

            // IMPORTANCE_DEFAULT without sound/vibration prevents Chinese ROMs from hiding it in "Unimportant" drawer
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notif_channel_desc)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }

        fun buildNotification(context: Context, phase: Phase, diceValue: Int): Notification {
            val rollIntent = Intent(context, DiceNotificationService::class.java).apply {
                action = ACTION_ROLL
            }
            val rollPi = PendingIntent.getForegroundService(
                context,
                101,
                rollIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPi = PendingIntent.getActivity(
                context,
                102,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val isRolling = (phase == Phase.ROLLING)
            val collapsedLayout = if (isRolling) {
                R.layout.notification_dice_rolling
            } else {
                R.layout.notification_dice_idle
            }
            val expandedLayout = if (isRolling) {
                R.layout.notification_dice_rolling_big
            } else {
                R.layout.notification_dice_idle_big
            }

            val collapsed = RemoteViews(context.packageName, collapsedLayout)
            val expanded = RemoteViews(context.packageName, expandedLayout)

            bindRemoteViews(context, collapsed, phase, diceValue, rollPi, openPi)
            bindRemoteViews(context, expanded, phase, diceValue, rollPi, openPi)

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_dice)
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(collapsed)
                .setCustomBigContentView(expanded)
                .setContentIntent(rollPi)
                .build()
        }

        private fun bindRemoteViews(
            context: Context,
            rv: RemoteViews,
            phase: Phase,
            diceValue: Int,
            rollPi: PendingIntent,
            openPi: PendingIntent
        ) {
            val mode = DicePrefs.getMode(context)

            when (phase) {
                Phase.ROLLING -> {
                    rv.setTextViewText(R.id.tvNotifBadge, "掷骰中")
                    rv.setTextViewText(R.id.tvNotifTitle, "骰子翻滚中…")
                    rv.setTextViewText(R.id.tvNotifSubtitle, "正在空中旋转落定")
                }

                Phase.LANDING -> {
                    rv.setImageViewResource(R.id.ivNotifDice, DicePrefs.diceLandRes(diceValue))
                    rv.setTextViewText(R.id.tvNotifBadge, "$diceValue 点")
                    rv.setTextViewText(R.id.tvNotifTitle, "$diceValue 点")
                    rv.setTextViewText(R.id.tvNotifSubtitle, "回弹落定中…")
                }

                Phase.IDLE -> {
                    rv.setImageViewResource(R.id.ivNotifDice, DicePrefs.diceFaceRes(diceValue))
                    if (mode == DiceMode.NUMBER) {
                        rv.setTextViewText(R.id.tvNotifBadge, "纯数字")
                        rv.setTextViewText(R.id.tvNotifTitle, "$diceValue 点")
                        rv.setTextViewText(R.id.tvNotifSubtitle, "点击骰子再掷一次")
                    } else {
                        val slot = DicePrefs.getSlotText(context, diceValue).trim()
                        rv.setTextViewText(R.id.tvNotifBadge, "$diceValue 点")
                        if (slot.isNotEmpty()) {
                            rv.setTextViewText(R.id.tvNotifTitle, slot)
                            rv.setTextViewText(R.id.tvNotifSubtitle, "数字+内容 · 点击骰子再掷")
                        } else {
                            rv.setTextViewText(R.id.tvNotifTitle, "$diceValue 点")
                            rv.setTextViewText(R.id.tvNotifSubtitle, "点「设置」填写 $diceValue 点内容")
                        }
                    }
                }
            }

            // Clicking the dice well, text area, or roll button triggers roll WITHOUT collapsing notification shade
            rv.setOnClickPendingIntent(R.id.notifRoot, rollPi)
            rv.setOnClickPendingIntent(R.id.notifDiceWell, rollPi)
            rv.setOnClickPendingIntent(R.id.btnNotifRoll, rollPi)
            // Clicking Settings opens the App to switch mode or edit 1-6 labels
            rv.setOnClickPendingIntent(R.id.btnNotifEdit, openPi)
        }
    }
}
