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
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.random.Random

class DiceNotificationService : Service() {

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
                if (!isRolling) {
                    triggerRoll()
                } else {
                    startForegroundCompat(buildIdleNotification(this, DicePrefs.getLastDice(this)))
                }
            }

            ACTION_SYNC -> {
                if (!isRolling) {
                    val notif = buildIdleNotification(this, DicePrefs.getLastDice(this))
                    startForegroundCompat(notif)
                }
            }

            else -> {
                DicePrefs.setPinned(this, true)
                val notif = buildIdleNotification(this, DicePrefs.getLastDice(this))
                startForegroundCompat(notif)
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        isRolling = false
    }

    /**
     * Smooth 11-frame decelerating 3D physics roll right inside the notification ImageView:
     * ~12 fps during launch & high-air spin -> smooth table bounce -> 2-stage landing settle.
     * Calibrated against AOSP RateEstimator (peak ~5.8/s idle, ~8.4/s rapid spam < 10.0/s limit).
     */
    private fun triggerRoll() {
        isRolling = true
        val finalResult = DicePrefs.nextDiceFair()
        broadcastUiSync(finalResult, rolling = true)

        // Pick one of two 9-frame continuous 3D spin trajectories (Variant A: 0..8, Variant B: 9..17)
        val baseOffset = if (Random.nextBoolean()) 0 else 9

        // Frame 0 (0ms): Launch toss upward
        val f0 = buildFrameNotification(this, DicePrefs.diceRollRes(baseOffset + 0), rolling = true, diceValue = finalResult)
        startForegroundCompat(f0)
        DicePrefs.vibrateToss(this)

        // Frames 1..7: Silky ~12 -> 8 fps mid-air 3D tumble + table impact bounce + rebound
        val midSchedule = arrayOf(
            82L to (baseOffset + 1),
            166L to (baseOffset + 2),
            254L to (baseOffset + 3),
            348L to (baseOffset + 4),
            450L to (baseOffset + 5),
            562L to (baseOffset + 6), // First table impact
            686L to (baseOffset + 7)  // Rebound hop
        )
        for ((delayMs, frameIdx) in midSchedule) {
            handler.postDelayed({
                notifyManager(
                    buildFrameNotification(
                        this,
                        DicePrefs.diceRollRes(frameIdx),
                        rolling = true,
                        diceValue = finalResult
                    )
                )
                when (delayMs) {
                    254L -> DicePrefs.vibrateBounce(this, 0.28f)
                    562L -> DicePrefs.vibrateBounce(this, 0.68f)
                    686L -> DicePrefs.vibrateBounce(this, 0.40f)
                }
            }, delayMs)
        }

        // Frame 8 (824ms): Landing Bounce A (20-degree diagonal impact tilt of the actual rolled face)
        handler.postDelayed({
            notifyManager(
                buildFrameNotification(
                    this,
                    DicePrefs.diceLandARes(finalResult),
                    rolling = true,
                    diceValue = finalResult
                )
            )
            DicePrefs.vibrateBounce(this, 0.50f)
        }, 824L)

        // Frame 9 (976ms): Landing Settle B (subtle 5-degree micro-rock right before flat rest)
        handler.postDelayed({
            notifyManager(
                buildFrameNotification(
                    this,
                    DicePrefs.diceLandBRes(finalResult),
                    rolling = true,
                    diceValue = finalResult
                )
            )
        }, 976L)

        // Frame 10 (1145ms): Final crisp settled 3D satin-pearl die + record history + heavy land haptic
        handler.postDelayed({
            DicePrefs.setLastDice(this, finalResult)
            DicePrefs.addHistory(this, finalResult)
            notifyManager(buildIdleNotification(this, finalResult))
            DicePrefs.vibrateLand(this)
            isRolling = false
            broadcastUiSync(finalResult, rolling = false)
        }, 1145L)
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
        private const val LEGACY_CHANNEL_V2 = "quickdice_pinned_v2"
        private const val LEGACY_CHANNEL_V3 = "quickdice_pinned_v3"
        const val CHANNEL_ID = "quickdice_pinned_v4"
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
                ensureChannel(context)
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildIdleNotification(context, DicePrefs.getLastDice(context)))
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
            // Clean up legacy v2/v3 channels so new lockscreen-hidden default takes effect immediately
            if (nm.getNotificationChannel(LEGACY_CHANNEL_V2) != null) {
                nm.deleteNotificationChannel(LEGACY_CHANNEL_V2)
            }
            if (nm.getNotificationChannel(LEGACY_CHANNEL_V3) != null) {
                nm.deleteNotificationChannel(LEGACY_CHANNEL_V3)
            }
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return

            // IMPORTANCE_LOW + VISIBILITY_SECRET keeps it pinned in the unlocked notification shade
            // while hiding it cleanly from the lock screen by default (including HyperOS/MIUI).
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_desc)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
            nm.createNotificationChannel(channel)
        }

        fun buildIdleNotification(context: Context, diceValue: Int): Notification =
            buildFrameNotification(
                context = context,
                diceDrawableRes = DicePrefs.diceFaceRes(diceValue),
                rolling = false,
                diceValue = diceValue
            )

        private fun buildFrameNotification(
            context: Context,
            diceDrawableRes: Int,
            rolling: Boolean,
            diceValue: Int
        ): Notification {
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

            val collapsed = RemoteViews(context.packageName, R.layout.notification_dice_idle)
            val expanded = RemoteViews(context.packageName, R.layout.notification_dice_idle_big)

            bindRemoteViews(context, collapsed, diceDrawableRes, rolling, diceValue, rollPi, openPi)
            bindRemoteViews(context, expanded, diceDrawableRes, rolling, diceValue, rollPi, openPi)

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_dice)
                .setColor(0xFFE8C148.toInt())
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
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
            diceDrawableRes: Int,
            rolling: Boolean,
            diceValue: Int,
            rollPi: PendingIntent,
            openPi: PendingIntent
        ) {
            rv.setImageViewResource(R.id.ivNotifDice, diceDrawableRes)

            if (rolling) {
                rv.setTextViewText(R.id.tvNotifNumber, "···")
                rv.setViewVisibility(R.id.tvNotifContent, View.GONE)
            } else {
                val mode = DicePrefs.getMode(context)
                rv.setTextViewText(R.id.tvNotifNumber, "$diceValue 点")
                if (mode == DiceMode.CONTENT) {
                    val slot = DicePrefs.getSlotText(context, diceValue).trim()
                    if (slot.isNotEmpty()) {
                        rv.setTextViewText(R.id.tvNotifContent, slot)
                        rv.setViewVisibility(R.id.tvNotifContent, View.VISIBLE)
                    } else {
                        rv.setViewVisibility(R.id.tvNotifContent, View.GONE)
                    }
                } else {
                    rv.setViewVisibility(R.id.tvNotifContent, View.GONE)
                }
            }

            rv.setOnClickPendingIntent(R.id.notifRoot, rollPi)
            rv.setOnClickPendingIntent(R.id.notifDiceWell, rollPi)
            rv.setOnClickPendingIntent(R.id.btnNotifEdit, openPi)
        }
    }
}
