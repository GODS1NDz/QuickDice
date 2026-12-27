package com.quickdice.app

import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class DiceTileService : TileService() {

    private val handler = Handler(Looper.getMainLooper())
    private var isRolling = false

    override fun onStartListening() {
        super.onStartListening()
        if (!isRolling) {
            renderIdleTile()
        }
    }

    override fun onStopListening() {
        super.onStopListening()
        handler.removeCallbacksAndMessages(null)
        isRolling = false
    }

    override fun onClick() {
        super.onClick()
        if (isRolling) return

        val mode = DicePrefs.getMode(this)
        val animate = DicePrefs.isAnimEnabled(this)

        if (!animate) {
            finishRoll(mode)
            return
        }

        isRolling = true
        val frameDelays = longArrayOf(0L, 55L, 120L, 200L, 300L, 420L)
        var lastPreview = DicePrefs.getLastDice(this)

        frameDelays.forEachIndexed { index, delayMs ->
            handler.postDelayed({
                if (index < frameDelays.lastIndex) {
                    DicePrefs.vibrateTick(this)
                    when (mode) {
                        DecisionMode.DICE -> {
                            lastPreview = DicePrefs.nextDice(avoid = lastPreview)
                            updateTile(
                                iconRes = DicePrefs.diceIconRes(lastPreview),
                                label = "摇一摇…",
                                subtitle = "1-6 骰子",
                                state = Tile.STATE_ACTIVE
                            )
                        }
                        DecisionMode.COIN -> {
                            val previewYes = (index % 2 == 0)
                            updateTile(
                                iconRes = if (previewYes) R.drawable.ic_coin_yes else R.drawable.ic_coin_no,
                                label = if (previewYes) "去…" else "不去…",
                                subtitle = "命运硬币",
                                state = Tile.STATE_ACTIVE
                            )
                        }
                        DecisionMode.POOL -> {
                            val items = DicePrefs.getPoolItems(this)
                            val previewItem = items[index % items.size]
                            updateTile(
                                iconRes = R.drawable.ic_pool,
                                label = previewItem,
                                subtitle = "抽取中…",
                                state = Tile.STATE_ACTIVE
                            )
                        }
                    }
                } else {
                    finishRoll(mode)
                    isRolling = false
                }
            }, delayMs)
        }
    }

    private fun finishRoll(mode: DecisionMode) {
        DicePrefs.vibrateLand(this)
        when (mode) {
            DecisionMode.DICE -> {
                val result = DicePrefs.nextDiceFair()
                DicePrefs.setLastDice(this, result)
                DicePrefs.addHistory(this, "骰子 $result 点")
                updateTile(
                    iconRes = DicePrefs.diceIconRes(result),
                    label = "骰子 · $result",
                    subtitle = "点击重摇",
                    state = Tile.STATE_ACTIVE
                )
            }
            DecisionMode.COIN -> {
                val isYes = DicePrefs.nextCoinFair()
                DicePrefs.setLastCoinYes(this, isYes)
                val text = if (isYes) "冲！去做" else "算了吧"
                DicePrefs.addHistory(this, "硬币：$text")
                updateTile(
                    iconRes = if (isYes) R.drawable.ic_coin_yes else R.drawable.ic_coin_no,
                    label = text,
                    subtitle = "点击重抛",
                    state = Tile.STATE_ACTIVE
                )
            }
            DecisionMode.POOL -> {
                val chosen = DicePrefs.nextPoolFair(this)
                DicePrefs.setLastPoolResult(this, chosen)
                DicePrefs.addHistory(this, "抽签：$chosen")
                updateTile(
                    iconRes = R.drawable.ic_pool,
                    label = chosen,
                    subtitle = "就选它了",
                    state = Tile.STATE_ACTIVE
                )
            }
        }
    }

    private fun renderIdleTile() {
        when (DicePrefs.getMode(this)) {
            DecisionMode.DICE -> {
                val last = DicePrefs.getLastDice(this)
                updateTile(
                    iconRes = DicePrefs.diceIconRes(last),
                    label = "骰子 · $last",
                    subtitle = "点击摇一摇",
                    state = Tile.STATE_ACTIVE
                )
            }
            DecisionMode.COIN -> {
                val isYes = DicePrefs.getLastCoinYes(this)
                updateTile(
                    iconRes = if (isYes) R.drawable.ic_coin_yes else R.drawable.ic_coin_no,
                    label = if (isYes) "冲！去做" else "算了吧",
                    subtitle = "去 / 不去",
                    state = Tile.STATE_ACTIVE
                )
            }
            DecisionMode.POOL -> {
                val last = DicePrefs.getLastPoolResult(this).ifEmpty { "抽个签" }
                updateTile(
                    iconRes = R.drawable.ic_pool,
                    label = last,
                    subtitle = "自定义池",
                    state = Tile.STATE_ACTIVE
                )
            }
        }
    }

    private fun updateTile(iconRes: Int, label: String, subtitle: String, state: Int) {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(this, iconRes)
        tile.label = label
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle
        }
        tile.state = state
        tile.updateTile()
    }
}
