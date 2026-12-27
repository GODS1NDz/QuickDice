package com.quickdice.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var btnHapticToggle: FrameLayout
    private lateinit var ivHapticIcon: ImageView
    private lateinit var viewLedStatus: View
    private lateinit var switchPinNotif: SwitchCompat

    private lateinit var diceStage: FrameLayout
    private lateinit var dice3dView: SkeuomorphicDiceView
    private lateinit var resultReadoutArea: LinearLayout
    private lateinit var tvResultNumber: TextView
    private lateinit var tvResultUnit: TextView
    private lateinit var tvResultContent: TextView

    private lateinit var tabModeNumber: TextView
    private lateinit var tabModeContent: TextView
    private lateinit var slotsContainer: LinearLayout
    private lateinit var btnFillSample: TextView
    private lateinit var btnClearSlots: TextView
    private lateinit var slotInputs: List<EditText>

    private val handler = Handler(Looper.getMainLooper())
    private var suppressSwitchEvent = false
    private var suppressSlotWatchers = false
    private var shouldAutoRoll = true
    private var awaitingPermission = false

    private val pendingSyncRunnable = Runnable {
        DiceNotificationService.syncIfPinned(this)
        updateReadout()
    }

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            awaitingPermission = false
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
                    showRollingReadout()
                    dice3dView.rollTo(targetValue = value, onLand = {
                        updateReadout()
                    })
                }
            } else {
                dice3dView.diceValue = value
                updateReadout()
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shouldAutoRoll = true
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
        if (DicePrefs.isPinned(this) && hasNotificationPermission()) {
            DiceNotificationService.syncIfPinned(this)
        }

        // Auto-roll once every time the user enters the app
        if (shouldAutoRoll && !awaitingPermission) {
            shouldAutoRoll = false
            handler.postDelayed({
                if (!isFinishing && !isDestroyed && !dice3dView.isRolling) {
                    rollInApp()
                }
            }, 160L)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !awaitingPermission) {
            shouldAutoRoll = true
        }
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
        ivHapticIcon = findViewById(R.id.ivHapticIcon)
        viewLedStatus = findViewById(R.id.viewLedStatus)
        switchPinNotif = findViewById(R.id.switchPinNotif)

        diceStage = findViewById(R.id.diceStage)
        dice3dView = findViewById(R.id.dice3dView)
        resultReadoutArea = findViewById(R.id.resultReadoutArea)
        tvResultNumber = findViewById(R.id.tvResultNumber)
        tvResultUnit = findViewById(R.id.tvResultUnit)
        tvResultContent = findViewById(R.id.tvResultContent)

        tabModeNumber = findViewById(R.id.tabModeNumber)
        tabModeContent = findViewById(R.id.tabModeContent)
        slotsContainer = findViewById(R.id.slotsContainer)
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
            updateHapticUi()
            if (next) DicePrefs.vibrateToss(this)
        }

        switchPinNotif.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchEvent) return@setOnCheckedChangeListener
            if (isChecked) {
                requestPinWithPermissionCheck()
            } else {
                DiceNotificationService.stopPinned(this)
                updatePinUi(false)
            }
        }

        val rollClick = View.OnClickListener { rollInApp() }
        diceStage.setOnClickListener(rollClick)
        resultReadoutArea.setOnClickListener(rollClick)

        tabModeNumber.setOnClickListener { selectMode(DiceMode.NUMBER) }
        tabModeContent.setOnClickListener { selectMode(DiceMode.CONTENT) }

        btnFillSample.setOnClickListener {
            DicePrefs.setAllSlots(this, DicePrefs.SAMPLE_SLOTS)
            loadSlotInputs()
            DiceNotificationService.syncIfPinned(this)
            updateReadout()
        }

        btnClearSlots.setOnClickListener {
            DicePrefs.setAllSlots(this, List(6) { "" })
            loadSlotInputs()
            DiceNotificationService.syncIfPinned(this)
            updateReadout()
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
        updateHapticUi()

        val pinned = DicePrefs.isPinned(this) && hasNotificationPermission()
        suppressSwitchEvent = true
        switchPinNotif.isChecked = pinned
        suppressSwitchEvent = false
        updatePinUi(pinned)

        updateModeUi(DicePrefs.getMode(this))
        loadSlotInputs()

        if (!dice3dView.isRolling) {
            dice3dView.diceValue = DicePrefs.getLastDice(this)
            updateReadout()
        }
    }

    private fun requestPinWithPermissionCheck() {
        if (hasNotificationPermission()) {
            enablePinnedNotification()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            awaitingPermission = true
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
        updateReadout()
        DiceNotificationService.syncIfPinned(this)
    }

    private fun updateModeUi(mode: DiceMode) {
        val activeColor = ContextCompat.getColor(this, R.color.accent_yellow)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        if (mode == DiceMode.NUMBER) {
            tabModeNumber.setBackgroundResource(R.drawable.bg_tech_tab_active)
            tabModeNumber.setTextColor(activeColor)
            tabModeNumber.setTypeface(null, Typeface.BOLD)
            tabModeContent.background = null
            tabModeContent.setTextColor(inactiveColor)
            tabModeContent.setTypeface(null, Typeface.NORMAL)
            slotsContainer.visibility = View.GONE
        } else {
            tabModeContent.setBackgroundResource(R.drawable.bg_tech_tab_active)
            tabModeContent.setTextColor(activeColor)
            tabModeContent.setTypeface(null, Typeface.BOLD)
            tabModeNumber.background = null
            tabModeNumber.setTextColor(inactiveColor)
            tabModeNumber.setTypeface(null, Typeface.NORMAL)
            slotsContainer.visibility = View.VISIBLE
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
        viewLedStatus.setBackgroundResource(if (pinned) R.drawable.bg_led_yellow_on else R.drawable.bg_led_off)
    }

    private fun updateHapticUi() {
        val enabled = DicePrefs.isHapticEnabled(this)
        val tint = ContextCompat.getColor(
            this,
            if (enabled) R.color.accent_yellow else R.color.text_hint
        )
        ivHapticIcon.setColorFilter(tint)
    }

    private fun showRollingReadout() {
        tvResultNumber.text = "·"
        tvResultUnit.visibility = View.GONE
        tvResultContent.visibility = View.GONE
    }

    private fun updateReadout() {
        val face = DicePrefs.getLastDice(this)
        val mode = DicePrefs.getMode(this)
        tvResultNumber.text = face.toString()
        tvResultUnit.visibility = View.VISIBLE

        if (mode == DiceMode.CONTENT) {
            val content = DicePrefs.getSlotText(this, face).trim()
            if (content.isNotEmpty()) {
                tvResultContent.text = content
                tvResultContent.visibility = View.VISIBLE
            } else {
                tvResultContent.visibility = View.GONE
            }
        } else {
            tvResultContent.visibility = View.GONE
        }
    }

    private fun rollInApp() {
        if (dice3dView.isRolling) return
        val result = DicePrefs.nextDiceFair()
        DicePrefs.vibrateToss(this)
        showRollingReadout()

        dice3dView.rollTo(
            targetValue = result,
            onBounce = { strength ->
                DicePrefs.vibrateBounce(this, strength)
            },
            onLand = {
                DicePrefs.setLastDice(this, result)
                DicePrefs.vibrateLand(this)
                updateReadout()
                DiceNotificationService.syncIfPinned(this)
            }
        )
    }
}
