package com.quickdice.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var btnHapticToggle: TextView
    private lateinit var viewLedStatus: View
    private lateinit var tvPinStatusDesc: TextView
    private lateinit var switchPinNotif: SwitchCompat

    private lateinit var feltTray: FrameLayout
    private lateinit var dice3dView: SkeuomorphicDiceView
    private lateinit var tvTrayResult: TextView
    private lateinit var tvTraySub: TextView
    private lateinit var btnRollBig: TextView

    private lateinit var tabModeNumber: TextView
    private lateinit var tabModeContent: TextView
    private lateinit var slotsCard: LinearLayout
    private lateinit var btnFillSample: TextView
    private lateinit var btnClearSlots: TextView
    private lateinit var slotInputs: List<EditText>

    private val handler = Handler(Looper.getMainLooper())
    private var suppressSwitchEvent = false
    private var suppressSlotWatchers = false

    private val pendingSyncRunnable = Runnable {
        DiceNotificationService.syncIfPinned(this)
        updateTrayReadout()
    }

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                enablePinnedNotification()
            } else {
                suppressSwitchEvent = true
                switchPinNotif.isChecked = false
                suppressSwitchEvent = false
                DicePrefs.setPinned(this, false)
                updatePinUi(false)
                Toast.makeText(this, "需要通知权限才能将骰子固定在通知栏", Toast.LENGTH_LONG).show()
            }
        }

    private val serviceUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DiceNotificationService.BROADCAST_DICE_UPDATED) return
            val value = intent.getIntExtra(DiceNotificationService.EXTRA_DICE_VALUE, DicePrefs.getLastDice(this@MainActivity))
            val rolling = intent.getBooleanExtra(DiceNotificationService.EXTRA_IS_ROLLING, false)
            if (rolling) {
                if (!dice3dView.isRolling) {
                    tvTrayResult.text = "骰子翻滚中…"
                    tvTraySub.text = "正在空中旋转落定"
                    dice3dView.rollTo(targetValue = value, onLand = {
                        updateTrayReadout()
                    })
                }
            } else {
                dice3dView.diceValue = value
                updateTrayReadout()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupListeners()
        syncUiFromPrefs()
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            serviceUpdateReceiver,
            IntentFilter(DiceNotificationService.BROADCAST_DICE_UPDATED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onResume() {
        super.onResume()
        syncUiFromPrefs()
        // If user enabled pinning and permission is granted, ensure pinned notification is live
        if (DicePrefs.isPinned(this) && hasNotificationPermission()) {
            DiceNotificationService.syncIfPinned(this)
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(serviceUpdateReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }

    private fun bindViews() {
        btnHapticToggle = findViewById(R.id.btnHapticToggle)
        viewLedStatus = findViewById(R.id.viewLedStatus)
        tvPinStatusDesc = findViewById(R.id.tvPinStatusDesc)
        switchPinNotif = findViewById(R.id.switchPinNotif)

        feltTray = findViewById(R.id.feltTray)
        dice3dView = findViewById(R.id.dice3dView)
        tvTrayResult = findViewById(R.id.tvTrayResult)
        tvTraySub = findViewById(R.id.tvTraySub)
        btnRollBig = findViewById(R.id.btnRollBig)

        tabModeNumber = findViewById(R.id.tabModeNumber)
        tabModeContent = findViewById(R.id.tabModeContent)
        slotsCard = findViewById(R.id.slotsCard)
        btnFillSample = findViewById(R.id.btnFillSample)
        btnClearSlots = findViewById(R.id.btnClearSlots)

        slotInputs = listOf(
            findViewById(R.id.etSlot1),
            findViewById(R.id.etSlot2),
            findViewById(R.id.etSlot3),
            findViewById(R.id.etSlot4),
            findViewById(R.id.etSlot5),
            findViewById(R.id.etSlot6)
        )
    }

    private fun setupListeners() {
        btnHapticToggle.setOnClickListener {
            val next = !DicePrefs.isHapticEnabled(this)
            DicePrefs.setHapticEnabled(this, next)
            updateHapticButton()
            if (next) DicePrefs.vibrateToss(this)
        }

        switchPinNotif.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchEvent) return@setOnCheckedChangeListener
            if (isChecked) {
                requestPinWithPermissionCheck()
            } else {
                DiceNotificationService.stopPinned(this)
                updatePinUi(false)
                Toast.makeText(this, "已取消通知栏固定", Toast.LENGTH_SHORT).show()
            }
        }

        val rollClick = View.OnClickListener { rollInApp() }
        feltTray.setOnClickListener(rollClick)
        btnRollBig.setOnClickListener(rollClick)

        tabModeNumber.setOnClickListener {
            selectMode(DiceMode.NUMBER)
        }
        tabModeContent.setOnClickListener {
            selectMode(DiceMode.CONTENT)
        }

        btnFillSample.setOnClickListener {
            DicePrefs.setAllSlots(this, DicePrefs.SAMPLE_SLOTS)
            loadSlotInputs()
            DiceNotificationService.syncIfPinned(this)
            updateTrayReadout()
            Toast.makeText(this, "已填入示例并同步到通知栏", Toast.LENGTH_SHORT).show()
        }

        btnClearSlots.setOnClickListener {
            DicePrefs.setAllSlots(this, List(6) { "" })
            loadSlotInputs()
            DiceNotificationService.syncIfPinned(this)
            updateTrayReadout()
            Toast.makeText(this, "已清空 6 个栏位", Toast.LENGTH_SHORT).show()
        }

        slotInputs.forEachIndexed { index, editText ->
            val face = index + 1
            editText.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (suppressSlotWatchers) return
                    DicePrefs.setSlotText(this@MainActivity, face, s?.toString().orEmpty())
                    handler.removeCallbacks(pendingSyncRunnable)
                    handler.postDelayed(pendingSyncRunnable, 220L)
                }
            })
        }
    }

    private fun syncUiFromPrefs() {
        updateHapticButton()

        val pinned = DicePrefs.isPinned(this) && hasNotificationPermission()
        suppressSwitchEvent = true
        switchPinNotif.isChecked = pinned
        suppressSwitchEvent = false
        updatePinUi(pinned)

        updateModeUi(DicePrefs.getMode(this))
        loadSlotInputs()

        if (!dice3dView.isRolling) {
            dice3dView.diceValue = DicePrefs.getLastDice(this)
        }
        updateTrayReadout()
    }

    private fun requestPinWithPermissionCheck() {
        if (hasNotificationPermission()) {
            enablePinnedNotification()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun enablePinnedNotification() {
        DiceNotificationService.startPinned(this)
        suppressSwitchEvent = true
        switchPinNotif.isChecked = true
        suppressSwitchEvent = false
        updatePinUi(true)
        DicePrefs.vibrateToss(this)
        Toast.makeText(this, "已固定到通知栏！下拉点击骰子即可投掷", Toast.LENGTH_SHORT).show()
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun selectMode(mode: DiceMode) {
        if (DicePrefs.getMode(this) == mode) return
        DicePrefs.setMode(this, mode)
        DicePrefs.vibrateToss(this)
        updateModeUi(mode)
        updateTrayReadout()
        DiceNotificationService.syncIfPinned(this)
    }

    private fun updateModeUi(mode: DiceMode) {
        val primaryColor = ContextCompat.getColor(this, R.color.text_primary)
        val secondaryColor = ContextCompat.getColor(this, R.color.text_secondary)

        if (mode == DiceMode.NUMBER) {
            tabModeNumber.setBackgroundResource(R.drawable.bg_mode_tab_selected)
            tabModeNumber.setTextColor(primaryColor)
            tabModeContent.background = null
            tabModeContent.setTextColor(secondaryColor)
            slotsCard.visibility = View.GONE
        } else {
            tabModeContent.setBackgroundResource(R.drawable.bg_mode_tab_selected)
            tabModeContent.setTextColor(primaryColor)
            tabModeNumber.background = null
            tabModeNumber.setTextColor(secondaryColor)
            slotsCard.visibility = View.VISIBLE
        }
    }

    private fun loadSlotInputs() {
        suppressSlotWatchers = true
        val values = DicePrefs.getAllSlots(this)
        slotInputs.forEachIndexed { idx, editText ->
            val target = values[idx]
            if (editText.text?.toString() != target) {
                editText.setText(target)
                editText.setSelection(target.length)
            }
        }
        suppressSlotWatchers = false
    }

    private fun updatePinUi(pinned: Boolean) {
        viewLedStatus.setBackgroundResource(if (pinned) R.drawable.bg_led_on else R.drawable.bg_led_off)
        tvPinStatusDesc.text = getString(if (pinned) R.string.pin_desc_on else R.string.pin_desc_off)
    }

    private fun updateHapticButton() {
        val enabled = DicePrefs.isHapticEnabled(this)
        btnHapticToggle.text = if (enabled) "震动：开" else "震动：关"
    }

    private fun updateTrayReadout() {
        val face = DicePrefs.getLastDice(this)
        val mode = DicePrefs.getMode(this)
        if (mode == DiceMode.NUMBER) {
            tvTrayResult.text = "$face 点"
            tvTraySub.text = "纯数字模式 · 通知栏同步显示"
        } else {
            val content = DicePrefs.getSlotText(this, face).trim()
            if (content.isNotEmpty()) {
                tvTrayResult.text = "$face 点 · $content"
                tvTraySub.text = "数字 + 内容模式 · 通知栏同步显示"
            } else {
                tvTrayResult.text = "$face 点"
                tvTraySub.text = "可在下方第 $face 栏填写对应内容"
            }
        }
    }

    private fun rollInApp() {
        if (dice3dView.isRolling) return
        val result = DicePrefs.nextDiceFair()
        DicePrefs.vibrateToss(this)

        tvTrayResult.text = "骰子翻滚中…"
        tvTraySub.text = "正在空中旋转落定"

        dice3dView.rollTo(
            targetValue = result,
            onBounce = { strength ->
                DicePrefs.vibrateBounce(this, strength)
            },
            onLand = {
                DicePrefs.setLastDice(this, result)
                DicePrefs.vibrateLand(this)
                updateTrayReadout()
                DiceNotificationService.syncIfPinned(this)
            }
        )
    }
}
