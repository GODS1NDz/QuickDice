package com.quickdice.app

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.service.quicksettings.TileService
import java.security.SecureRandom

enum class DecisionMode(val id: String) {
    DICE("dice"),
    COIN("coin"),
    POOL("pool");

    companion object {
        fun fromId(id: String?): DecisionMode =
            entries.firstOrNull { it.id == id } ?: DICE
    }
}

object DicePrefs {
    private const val PREF_NAME = "quick_dice_prefs"
    private const val KEY_MODE = "mode"
    private const val KEY_LAST_DICE = "last_dice"
    private const val KEY_LAST_COIN = "last_coin"
    private const val KEY_LAST_POOL = "last_pool"
    private const val KEY_POOL_ITEMS = "pool_items"
    private const val KEY_HAPTIC = "haptic_enabled"
    private const val KEY_ANIM = "anim_enabled"
    private const val KEY_HISTORY = "history"

    private const val DEFAULT_POOL = "火锅, 烤肉, 麻辣烫, 日料, 汉堡, 轻食"
    private val random = SecureRandom()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getMode(context: Context): DecisionMode =
        DecisionMode.fromId(prefs(context).getString(KEY_MODE, DecisionMode.DICE.id))

    fun setMode(context: Context, mode: DecisionMode) {
        prefs(context).edit().putString(KEY_MODE, mode.id).apply()
        requestTileSync(context)
    }

    fun getLastDice(context: Context): Int =
        prefs(context).getInt(KEY_LAST_DICE, 6).coerceIn(1, 6)

    fun setLastDice(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_LAST_DICE, value.coerceIn(1, 6)).apply()
    }

    fun getLastCoinYes(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LAST_COIN, true)

    fun setLastCoinYes(context: Context, isYes: Boolean) {
        prefs(context).edit().putBoolean(KEY_LAST_COIN, isYes).apply()
    }

    fun getPoolRaw(context: Context): String =
        prefs(context).getString(KEY_POOL_ITEMS, DEFAULT_POOL) ?: DEFAULT_POOL

    fun setPoolRaw(context: Context, raw: String) {
        val cleaned = raw.trim().ifEmpty { DEFAULT_POOL }
        prefs(context).edit().putString(KEY_POOL_ITEMS, cleaned).apply()
        requestTileSync(context)
    }

    fun getPoolItems(context: Context): List<String> {
        return getPoolRaw(context)
            .split(",", "，", "\n", "、", ";", "；")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("火锅", "烤肉", "日料") }
    }

    fun getLastPoolResult(context: Context): String =
        prefs(context).getString(KEY_LAST_POOL, "") ?: ""

    fun setLastPoolResult(context: Context, value: String) {
        prefs(context).edit().putString(KEY_LAST_POOL, value).apply()
    }

    fun isHapticEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC, true)

    fun setHapticEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC, enabled).apply()
    }

    fun isAnimEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ANIM, true)

    fun setAnimEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ANIM, enabled).apply()
    }

    fun addHistory(context: Context, entry: String) {
        val current = getHistory(context).toMutableList()
        current.add(0, entry)
        val trimmed = current.take(10)
        prefs(context).edit().putString(KEY_HISTORY, trimmed.joinToString("||")).apply()
    }

    fun getHistory(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_HISTORY, "") ?: ""
        if (raw.isEmpty()) return emptyList()
        return raw.split("||").filter { it.isNotBlank() }
    }

    fun nextDice(avoid: Int? = null): Int {
        var value = random.nextInt(6) + 1
        if (avoid != null && value == avoid) {
            value = (value % 6) + 1
        }
        return value
    }

    fun nextDiceFair(): Int = random.nextInt(6) + 1

    fun nextCoinFair(): Boolean = random.nextBoolean()

    fun nextPoolFair(context: Context): String {
        val items = getPoolItems(context)
        return items[random.nextInt(items.size)]
    }

    fun diceIconRes(value: Int): Int = when (value) {
        1 -> R.drawable.ic_dice_1
        2 -> R.drawable.ic_dice_2
        3 -> R.drawable.ic_dice_3
        4 -> R.drawable.ic_dice_4
        5 -> R.drawable.ic_dice_5
        else -> R.drawable.ic_dice_6
    }

    fun requestTileSync(context: Context) {
        try {
            TileService.requestListeningState(
                context,
                ComponentName(context, DiceTileService::class.java)
            )
        } catch (_: Exception) {
            // Safe to ignore if tile hasn't been added yet
        }
    }

    fun vibrateTick(context: Context) {
        if (!isHapticEnabled(context)) return
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        } else {
            vibrator.vibrate(VibrationEffect.createOneShot(12L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    fun vibrateLand(context: Context) {
        if (!isHapticEnabled(context)) return
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
        } else {
            vibrator.vibrate(VibrationEffect.createOneShot(32L, VibrationEffect.DEFAULT_AMPLITUDE))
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
