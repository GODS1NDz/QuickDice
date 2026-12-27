package com.quickdice.app

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText

class MainActivity : AppCompatActivity() {

    private lateinit var diceCanvas: DiceCanvasView
    private lateinit var tvStageResult: TextView
    private lateinit var tvStageHint: TextView
    private lateinit var btnAddTile: MaterialButton
    private lateinit var modeToggleGroup: MaterialButtonToggleGroup
    private lateinit var poolEditorContainer: LinearLayout
    private lateinit var etPoolOptions: TextInputEditText
    private lateinit var btnSavePool: MaterialButton
    private lateinit var switchHaptic: MaterialSwitch
    private lateinit var switchAnim: MaterialSwitch
    private lateinit var tvHistory: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var isRolling = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        diceCanvas = findViewById(R.id.diceCanvas)
        tvStageResult = findViewById(R.id.tvStageResult)
        tvStageHint = findViewById(R.id.tvStageHint)
        btnAddTile = findViewById(R.id.btnAddTile)
        modeToggleGroup = findViewById(R.id.modeToggleGroup)
        poolEditorContainer = findViewById(R.id.poolEditorContainer)
        etPoolOptions = findViewById(R.id.etPoolOptions)
        btnSavePool = findViewById(R.id.btnSavePool)
        switchHaptic = findViewById(R.id.switchHaptic)
        switchAnim = findViewById(R.id.switchAnim)
        tvHistory = findViewById(R.id.tvHistory)

        setupListeners()
        syncUiFromPrefs()
    }

    override fun onResume() {
        super.onResume()
        syncUiFromPrefs()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }

    private fun setupListeners() {
        diceCanvas.setOnClickListener {
            rollInApp()
        }

        btnAddTile.setOnClickListener {
            requestAddQuickTile()
        }

        modeToggleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val newMode = when (checkedId) {
                R.id.btnModeCoin -> DecisionMode.COIN
                R.id.btnModePool -> DecisionMode.POOL
                else -> DecisionMode.DICE
            }
            if (DicePrefs.getMode(this) != newMode) {
                DicePrefs.setMode(this, newMode)
            }
            updateStageDisplay()
            poolEditorContainer.visibility =
                if (newMode == DecisionMode.POOL) View.VISIBLE else View.GONE
        }

        findViewById<Chip>(R.id.chipPresetFood).setOnClickListener {
            etPoolOptions.setText("火锅, 烤肉, 麻辣烫, 日料, 轻食, 汉堡, 螺蛳粉")
            savePoolOptions()
        }

        findViewById<Chip>(R.id.chipPresetWeekend).setOnClickListener {
            etPoolOptions.setText("在家躺平, 看电影, 逛公园, 咖啡馆发呆, 整理房间, 约朋友吃饭")
            savePoolOptions()
        }

        findViewById<Chip>(R.id.chipPresetBuy).setOnClickListener {
            etPoolOptions.setText("立刻买！, 再等三天, 看看平替, 算了省钱")
            savePoolOptions()
        }

        btnSavePool.setOnClickListener {
            savePoolOptions()
        }

        switchHaptic.setOnCheckedChangeListener { _, isChecked ->
            DicePrefs.setHapticEnabled(this, isChecked)
            if (isChecked) DicePrefs.vibrateTick(this)
        }

        switchAnim.setOnCheckedChangeListener { _, isChecked ->
            DicePrefs.setAnimEnabled(this, isChecked)
        }
    }

    private fun savePoolOptions() {
        val text = etPoolOptions.text?.toString().orEmpty()
        DicePrefs.setPoolRaw(this, text)
        Toast.makeText(this, "已同步到顶部下拉栏", Toast.LENGTH_SHORT).show()
        updateStageDisplay()
    }

    private fun syncUiFromPrefs() {
        val mode = DicePrefs.getMode(this)
        val targetBtnId = when (mode) {
            DecisionMode.DICE -> R.id.btnModeDice
            DecisionMode.COIN -> R.id.btnModeCoin
            DecisionMode.POOL -> R.id.btnModePool
        }
        if (modeToggleGroup.checkedButtonId != targetBtnId) {
            modeToggleGroup.check(targetBtnId)
        }
        poolEditorContainer.visibility =
            if (mode == DecisionMode.POOL) View.VISIBLE else View.GONE

        if (etPoolOptions.text.isNullOrEmpty()) {
            etPoolOptions.setText(DicePrefs.getPoolRaw(this))
        }

        switchHaptic.isChecked = DicePrefs.isHapticEnabled(this)
        switchAnim.isChecked = DicePrefs.isAnimEnabled(this)

        updateStageDisplay()
        updateHistoryDisplay()
    }

    private fun updateStageDisplay() {
        val mode = DicePrefs.getMode(this)
        diceCanvas.mode = mode
        when (mode) {
            DecisionMode.DICE -> {
                val last = DicePrefs.getLastDice(this)
                diceCanvas.diceValue = last
                tvStageResult.text = "$last 点"
                tvStageHint.text = "轻触骰子即可重摇"
            }
            DecisionMode.COIN -> {
                val isYes = DicePrefs.getLastCoinYes(this)
                diceCanvas.coinYes = isYes
                tvStageResult.text = if (isYes) "冲！去做" else "算了吧"
                tvStageHint.text = "轻触硬币再抛一次"
            }
            DecisionMode.POOL -> {
                val last = DicePrefs.getLastPoolResult(this).ifEmpty { "点击抽签" }
                diceCanvas.poolLabel = last
                tvStageResult.text = last
                tvStageHint.text = "轻触卡片随机抽取"
            }
        }
    }

    private fun updateHistoryDisplay() {
        val history = DicePrefs.getHistory(this)
        if (history.isEmpty()) {
            tvHistory.text = getString(R.string.history_empty)
        } else {
            tvHistory.text = history.joinToString("   ·   ")
        }
    }

    private fun rollInApp() {
        if (isRolling) return
        val mode = DicePrefs.getMode(this)

        if (!DicePrefs.isAnimEnabled(this)) {
            applyFinalInAppResult(mode)
            return
        }

        isRolling = true
        val frameDelays = longArrayOf(0L, 55L, 120L, 200L, 300L, 420L)
        var lastPreview = diceCanvas.diceValue

        // Subtle tactile tumble animation
        diceCanvas.animate()
            .scaleX(0.90f)
            .scaleY(0.90f)
            .rotationBy(360f)
            .setDuration(420L)
            .start()

        frameDelays.forEachIndexed { index, delayMs ->
            handler.postDelayed({
                if (index < frameDelays.lastIndex) {
                    DicePrefs.vibrateTick(this)
                    when (mode) {
                        DecisionMode.DICE -> {
                            lastPreview = DicePrefs.nextDice(avoid = lastPreview)
                            diceCanvas.diceValue = lastPreview
                            tvStageResult.text = "摇一摇…"
                        }
                        DecisionMode.COIN -> {
                            diceCanvas.coinYes = (index % 2 == 0)
                            tvStageResult.text = "抛起中…"
                        }
                        DecisionMode.POOL -> {
                            val items = DicePrefs.getPoolItems(this)
                            val item = items[index % items.size]
                            diceCanvas.poolLabel = item
                            tvStageResult.text = item
                        }
                    }
                } else {
                    diceCanvas.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setInterpolator(OvershootInterpolator(2.0f))
                        .setDuration(200L)
                        .start()
                    applyFinalInAppResult(mode)
                    isRolling = false
                }
            }, delayMs)
        }
    }

    private fun applyFinalInAppResult(mode: DecisionMode) {
        DicePrefs.vibrateLand(this)
        when (mode) {
            DecisionMode.DICE -> {
                val result = DicePrefs.nextDiceFair()
                DicePrefs.setLastDice(this, result)
                DicePrefs.addHistory(this, "骰子 $result 点")
            }
            DecisionMode.COIN -> {
                val isYes = DicePrefs.nextCoinFair()
                DicePrefs.setLastCoinYes(this, isYes)
                val text = if (isYes) "冲！去做" else "算了吧"
                DicePrefs.addHistory(this, "硬币：$text")
            }
            DecisionMode.POOL -> {
                val chosen = DicePrefs.nextPoolFair(this)
                DicePrefs.setLastPoolResult(this, chosen)
                DicePrefs.addHistory(this, "抽签：$chosen")
            }
        }
        DicePrefs.requestTileSync(this)
        updateStageDisplay()
        updateHistoryDisplay()
    }

    private fun requestAddQuickTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusBarManager = getSystemService(StatusBarManager::class.java)
            statusBarManager.requestAddTileService(
                ComponentName(this, DiceTileService::class.java),
                getString(R.string.tile_default_label),
                Icon.createWithResource(this, R.drawable.ic_dice_6),
                mainExecutor
            ) { resultCode ->
                val msg = when (resultCode) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                        "已添加到顶部控制中心！下拉即可使用"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        "已经在你的顶部下拉栏里啦"
                    else ->
                        "你也可以下拉状态栏 → 点右上角编辑按钮手动拖入「摇骰子」"
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        } else {
            AlertDialog.Builder(this)
                .setTitle("添加到顶部下拉栏")
                .setMessage("1. 从手机屏幕顶部向下滑动，展开控制中心\n2. 点击右上角的「编辑 / 铅笔」图标\n3. 在下方未添加区域找到「摇骰子」，拖到常用区即可")
                .setPositiveButton("知道了", null)
                .show()
        }
    }
}
