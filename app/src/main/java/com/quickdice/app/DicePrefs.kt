package com.quickdice.app

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.security.SecureRandom

enum class DiceMode(val id: String) {
    NUMBER("number"),
    CONTENT("content");

    companion object {
        fun fromId(id: String?): DiceMode =
            entries.firstOrNull { it.id == id } ?: NUMBER
    }
}

object DicePrefs {
    private const val PREF_NAME = "quick_dice_v2_prefs"
    private const val KEY_MODE = "mode"
    private const val KEY_LAST_DICE = "last_dice"
    private const val KEY_PINNED = "pinned_notification"
    private const val KEY_HAPTIC = "haptic_enabled"
    private const val KEY_SLOT_PREFIX = "slot_text_"

    val SAMPLE_SLOTS = listOf(
        "火锅",
        "烤肉",
        "日料",
        "汉堡披萨",
        "轻食沙拉",
        "自己下厨"
    )

    private val random = SecureRandom()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getMode(context: Context): DiceMode =
        DiceMode.fromId(prefs(context).getString(KEY_MODE, DiceMode.NUMBER.id))

    fun setMode(context: Context, mode: DiceMode) {
        prefs(context).edit().putString(KEY_MODE, mode.id).apply()
    }

    fun getLastDice(context: Context): Int =
        prefs(context).getInt(KEY_LAST_DICE, 6).coerceIn(1, 6)

    fun setLastDice(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_LAST_DICE, value.coerceIn(1, 6)).apply()
    }

    fun getSlotText(context: Context, face: Int): String {
        val idx = face.coerceIn(1, 6)
        return prefs(context).getString("$KEY_SLOT_PREFIX$idx", "") ?: ""
    }

    fun setSlotText(context: Context, face: Int, text: String) {
        val idx = face.coerceIn(1, 6)
        prefs(context).edit().putString("$KEY_SLOT_PREFIX$idx", text.trim()).apply()
    }

    fun getAllSlots(context: Context): List<String> =
        (1..6).map { getSlotText(context, it) }

    fun setAllSlots(context: Context, items: List<String>) {
        val editor = prefs(context).edit()
        for (i in 1..6) {
            editor.putString("$KEY_SLOT_PREFIX$i", items.getOrElse(i - 1) { "" }.trim())
        }
        editor.apply()
    }

    fun isPinned(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PINNED, false)

    fun setPinned(context: Context, pinned: Boolean) {
        prefs(context).edit().putBoolean(KEY_PINNED, pinned).apply()
    }

    fun isHapticEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC, true)

    fun setHapticEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC, enabled).apply()
    }

    fun nextDiceFair(): Int = random.nextInt(6) + 1

    const val ROLL_FRAME_COUNT = 12

    fun diceRollRes(index: Int): Int = when (index.mod(ROLL_FRAME_COUNT)) {
        0 -> R.drawable.dice_roll_01
        1 -> R.drawable.dice_roll_02
        2 -> R.drawable.dice_roll_03
        3 -> R.drawable.dice_roll_04
        4 -> R.drawable.dice_roll_05
        5 -> R.drawable.dice_roll_06
        6 -> R.drawable.dice_roll_07
        7 -> R.drawable.dice_roll_08
        8 -> R.drawable.dice_roll_09
        9 -> R.drawable.dice_roll_10
        10 -> R.drawable.dice_roll_11
        else -> R.drawable.dice_roll_12
    }

    fun diceFaceRes(value: Int): Int = when (value) {
        1 -> R.drawable.dice_face_1
        2 -> R.drawable.dice_face_2
        3 -> R.drawable.dice_face_3
        4 -> R.drawable.dice_face_4
        5 -> R.drawable.dice_face_5
        else -> R.drawable.dice_face_6
    }

    fun diceLandRes(value: Int): Int = when (value) {
        1 -> R.drawable.dice_land_1
        2 -> R.drawable.dice_land_2
        3 -> R.drawable.dice_land_3
        4 -> R.drawable.dice_land_4
        5 -> R.drawable.dice_land_5
        else -> R.drawable.dice_land_6
    }

    fun diceSlotRes(value: Int): Int = when (value) {
        1 -> R.drawable.ic_dice_slot_1
        2 -> R.drawable.ic_dice_slot_2
        3 -> R.drawable.ic_dice_slot_3
        4 -> R.drawable.ic_dice_slot_4
        5 -> R.drawable.ic_dice_slot_5
        else -> R.drawable.ic_dice_slot_6
    }

    fun vibrateToss(context: Context) {
        if (!isHapticEnabled(context)) return
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
        } else {
            vibrator.vibrate(VibrationEffect.createOneShot(16L, 140))
        }
    }

    fun vibrateBounce(context: Context, strength: Float) {
        if (!isHapticEnabled(context)) return
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return
        val clamped = strength.coerceIn(0.2f, 1.0f)
        val duration = (10L + (14L * clamped).toLong())
        val amp = (65 + (155 * clamped).toInt()).coerceIn(1, 255)
        vibrator.vibrate(VibrationEffect.createOneShot(duration, amp))
    }

    fun vibrateLand(context: Context) {
        if (!isHapticEnabled(context)) return
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
        } else {
            vibrator.vibrate(VibrationEffect.createOneShot(28L, 220))
        }
    }

    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
