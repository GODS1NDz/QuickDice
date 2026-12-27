package com.quickdice.app

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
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
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var mainContentRoot: LinearLayout
    private lateinit var btnHistory: FrameLayout
    private lateinit var btnHapticToggle: FrameLayout
    private lateinit var ivHapticIcon: ImageView
    private lateinit var viewLedStatus: View
    private lateinit var togglePinNotif: SkeuomorphicToggleView

    private lateinit var diceStage: FrameLayout
    private lateinit var viewHeroGlow: View
    private lateinit var dice3dView: SkeuomorphicDiceView
    private lateinit var resultReadoutArea: LinearLayout
    private lateinit var resultNumberGroup: LinearLayout
    private lateinit var tvResultNumber: TextView
    private lateinit var tvResultUnit: TextView
    private lateinit var tvResultContent: TextView

    private lateinit var modeTrough: FrameLayout
    private lateinit var modeSliderIndicator: View
    private lateinit var tabModeNumber: TextView
    private lateinit var tabModeContent: TextView
    private lateinit var slotsContainer: LinearLayout
    private lateinit var btnFillSample: TextView
    private lateinit var btnClearSlots: TextView
    private lateinit var slotRows: List<View>
    private lateinit var slotInputs: List<EditText>

    private val handler = Handler(Looper.getMainLooper())
    private var suppressSlotWatchers = false
    private var shouldAutoRoll = true
    private var awaitingPermission = false
    private var sliderInitialized = false

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private val pendingSyncRunnable = Runnable {
        DiceNotificationService.syncIfPinned(this)
        updateReadout(animate = false)
    }

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            awaitingPermission = false
            if (granted) {
                enablePinnedNotification()
            } else {
                togglePinNotif.setChecked(false, animate = true)
                DicePrefs.setPinned(this, false)
                updatePinUi(false, animate = true)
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
                    pulseHeroGlow(1.14f, 0.95f)
                    dice3dView.rollTo(targetValue = value, onLand = {
                        pulseHeroGlow(1.0f, 1.0f)
                        updateReadout(animate = true)
                    })
                }
            } else {
                dice3dView.diceValue = value
                updateReadout(animate = false)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        bindViews()
        applySystemBarInsets()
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

        if (shouldAutoRoll && !awaitingPermission) {
            shouldAutoRoll = false
            handler.postDelayed({
                if (!isFinishing && !isDestroyed && !dice3dView.isRolling) {
                    rollInApp()
                }
            }, 180L)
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
        mainContentRoot = findViewById(R.id.mainContentRoot)
        btnHistory = findViewById(R.id.btnHistory)
        btnHapticToggle = findViewById(R.id.btnHapticToggle)
        ivHapticIcon = findViewById(R.id.ivHapticIcon)
        viewLedStatus = findViewById(R.id.viewLedStatus)
        togglePinNotif = findViewById(R.id.togglePinNotif)

        diceStage = findViewById(R.id.diceStage)
        viewHeroGlow = findViewById(R.id.viewHeroGlow)
        dice3dView = findViewById(R.id.dice3dView)
        resultReadoutArea = findViewById(R.id.resultReadoutArea)
        resultNumberGroup = findViewById(R.id.resultNumberGroup)
        tvResultNumber = findViewById(R.id.tvResultNumber)
        tvResultUnit = findViewById(R.id.tvResultUnit)
        tvResultContent = findViewById(R.id.tvResultContent)

        modeTrough = findViewById(R.id.modeTrough)
        modeSliderIndicator = findViewById(R.id.modeSliderIndicator)
        tabModeNumber = findViewById(R.id.tabModeNumber)
        tabModeContent = findViewById(R.id.tabModeContent)
        slotsContainer = findViewById(R.id.slotsContainer)
        btnFillSample = findViewById(R.id.btnFillSample)
        btnClearSlots = findViewById(R.id.btnClearSlots)

        slotRows = listOf(
            findViewById(R.id.rowSlot1),
            findViewById(R.id.rowSlot2),
            findViewById(R.id.rowSlot3),
            findViewById(R.id.rowSlot4),
            findViewById(R.id.rowSlot5),
            findViewById(R.id.rowSlot6)
        )
        slotInputs = listOf(
            findViewById(R.id.etSlot1),
            findViewById(R.id.etSlot2),
            findViewById(R.id.etSlot3),
            findViewById(R.id.etSlot4),
            findViewById(R.id.etSlot5),
            findViewById(R.id.etSlot6)
        )
    }

    /**
     * Proper Android 15 edge-to-edge inset padding so header controls sit comfortably below
     * the phone's status bar / camera cutout with generous breathing room.
     */
    private fun applySystemBarInsets() {
        val density = resources.displayMetrics.density
        val sidePx = (20f * density).toInt()
        val extraTopPx = (20f * density).toInt()
        val extraBottomPx = (36f * density).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(mainContentRoot) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(sidePx, bars.top + extraTopPx, sidePx, bars.bottom + extraBottomPx)
            insets
        }
        ViewCompat.requestApplyInsets(mainContentRoot)
    }

    private fun setupListeners() {
        attachPressScale(btnHistory, 0.90f)
        attachPressScale(btnHapticToggle, 0.90f)
        attachPressScale(diceStage, 0.96f)

        btnHistory.setOnClickListener {
            DicePrefs.vibrateToss(this)
            showHistorySheet()
        }

        btnHapticToggle.setOnClickListener {
            val next = !DicePrefs.isHapticEnabled(this)
            DicePrefs.setHapticEnabled(this, next)
            updateHapticUi(animate = true)
            if (next) DicePrefs.vibrateToss(this)
        }

        togglePinNotif.setOnCheckedChangeListener { isChecked ->
            if (isChecked) {
                requestPinWithPermissionCheck()
            } else {
                DiceNotificationService.stopPinned(this)
                updatePinUi(false, animate = true)
                DicePrefs.vibrateToss(this)
            }
        }

        val rollClick = View.OnClickListener { rollInApp() }
        diceStage.setOnClickListener(rollClick)
        resultReadoutArea.setOnClickListener(rollClick)

        tabModeNumber.setOnClickListener { selectMode(DiceMode.NUMBER) }
        tabModeContent.setOnClickListener { selectMode(DiceMode.CONTENT) }

        modeTrough.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            positionModeSlider(DicePrefs.getMode(this), animate = false)
        }

        btnFillSample.setOnClickListener {
            DicePrefs.setAllSlots(this, DicePrefs.SAMPLE_SLOTS)
            loadSlotInputs()
            DiceNotificationService.syncIfPinned(this)
            updateReadout(animate = true)
            DicePrefs.vibrateToss(this)
        }

        btnClearSlots.setOnClickListener {
            DicePrefs.setAllSlots(this, List(6) { "" })
            loadSlotInputs()
            DiceNotificationService.syncIfPinned(this)
            updateReadout(animate = false)
            DicePrefs.vibrateToss(this)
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

    @SuppressLint("ClickableViewAccessibility")
    private fun attachPressScale(view: View, downScale: Float) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(downScale)
                        .scaleY(downScale)
                        .setDuration(110L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(220L)
                        .setInterpolator(OvershootInterpolator(1.6f))
                        .start()
                }
            }
            false
        }
    }

    private fun syncUiFromPrefs() {
        updateHapticUi(animate = false)

        val pinned = DicePrefs.isPinned(this) && hasNotificationPermission()
        togglePinNotif.setChecked(pinned, animate = false)
        updatePinUi(pinned, animate = false)

        val mode = DicePrefs.getMode(this)
        applyModeUi(mode, animate = false)
        loadSlotInputs()

        if (!dice3dView.isRolling) {
            dice3dView.diceValue = DicePrefs.getLastDice(this)
            updateReadout(animate = false)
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
        togglePinNotif.setChecked(true, animate = true)
        updatePinUi(true, animate = true)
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
        applyModeUi(mode, animate = true)
        updateReadout(animate = true)
        DiceNotificationService.syncIfPinned(this)
    }

    private fun applyModeUi(mode: DiceMode, animate: Boolean) {
        positionModeSlider(mode, animate)

        val activeColor = ContextCompat.getColor(this, R.color.accent_yellow)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        val numTarget = if (mode == DiceMode.NUMBER) activeColor else inactiveColor
        val cntTarget = if (mode == DiceMode.CONTENT) activeColor else inactiveColor

        tabModeNumber.setTypeface(null, if (mode == DiceMode.NUMBER) Typeface.BOLD else Typeface.NORMAL)
        tabModeContent.setTypeface(null, if (mode == DiceMode.CONTENT) Typeface.BOLD else Typeface.NORMAL)

        if (animate) {
            animateTextColor(tabModeNumber, numTarget)
            animateTextColor(tabModeContent, cntTarget)
        } else {
            tabModeNumber.setTextColor(numTarget)
            tabModeContent.setTextColor(cntTarget)
        }

        val showSlots = (mode == DiceMode.CONTENT)
        if (!animate) {
            slotsContainer.visibility = if (showSlots) View.VISIBLE else View.GONE
            slotsContainer.alpha = if (showSlots) 1f else 0f
        } else if (showSlots) {
            slotsContainer.visibility = View.VISIBLE
            slotsContainer.alpha = 0f
            slotsContainer.animate().alpha(1f).setDuration(200L).start()
            val offsetPx = 18f * resources.displayMetrics.density
            slotRows.forEachIndexed { idx, row ->
                row.alpha = 0f
                row.translationY = offsetPx
                row.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(idx * 26L)
                    .setDuration(240L)
                    .setInterpolator(DecelerateInterpolator(1.6f))
                    .start()
            }
        } else {
            slotsContainer.animate()
                .alpha(0f)
                .setDuration(150L)
                .withEndAction { slotsContainer.visibility = View.GONE }
                .start()
        }
    }

    private fun positionModeSlider(mode: DiceMode, animate: Boolean) {
        val innerWidth = modeTrough.width - modeTrough.paddingLeft - modeTrough.paddingRight
        if (innerWidth <= 0) return
        val half = innerWidth / 2
        if (modeSliderIndicator.layoutParams.width != half) {
            modeSliderIndicator.layoutParams = modeSliderIndicator.layoutParams.apply {
                width = half
            }
        }
        val targetX = if (mode == DiceMode.NUMBER) 0f else half.toFloat()
        if (animate && sliderInitialized) {
            modeSliderIndicator.animate()
                .translationX(targetX)
                .setDuration(270L)
                .setInterpolator(OvershootInterpolator(0.75f))
                .start()
        } else {
            modeSliderIndicator.translationX = targetX
        }
        sliderInitialized = true
    }

    private fun animateTextColor(tv: TextView, toColor: Int) {
        val fromColor = tv.currentTextColor
        ValueAnimator.ofObject(ArgbEvaluator(), fromColor, toColor).apply {
            duration = 220L
            addUpdateListener { tv.setTextColor(it.animatedValue as Int) }
            start()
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

    private fun updatePinUi(pinned: Boolean, animate: Boolean) {
        viewLedStatus.setBackgroundResource(if (pinned) R.drawable.bg_led_yellow_on else R.drawable.bg_led_off)
        if (animate && pinned) {
            viewLedStatus.scaleX = 0.6f
            viewLedStatus.scaleY = 0.6f
            viewLedStatus.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(260L)
                .setInterpolator(OvershootInterpolator(2.0f))
                .start()
        }
    }

    private fun updateHapticUi(animate: Boolean) {
        val enabled = DicePrefs.isHapticEnabled(this)
        val tint = ContextCompat.getColor(
            this,
            if (enabled) R.color.accent_yellow else R.color.text_hint
        )
        ivHapticIcon.setColorFilter(tint)
        if (animate) {
            ivHapticIcon.animate()
                .rotationBy(if (enabled) 12f else -12f)
                .setDuration(100L)
                .withEndAction {
                    ivHapticIcon.animate().rotation(0f).setDuration(160L).start()
                }
                .start()
        }
    }

    private fun pulseHeroGlow(scale: Float, alpha: Float) {
        viewHeroGlow.animate()
            .scaleX(scale)
            .scaleY(scale)
            .alpha(alpha)
            .setDuration(320L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun showRollingReadout() {
        tvResultNumber.text = "·"
        tvResultUnit.visibility = View.GONE
        tvResultContent.visibility = View.GONE
        resultNumberGroup.animate()
            .alpha(0.45f)
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(140L)
            .start()
    }

    private fun updateReadout(animate: Boolean) {
        val face = DicePrefs.getLastDice(this)
        val mode = DicePrefs.getMode(this)
        tvResultNumber.text = face.toString()
        tvResultUnit.visibility = View.VISIBLE

        if (animate) {
            resultNumberGroup.alpha = 0.25f
            resultNumberGroup.scaleX = 0.80f
            resultNumberGroup.scaleY = 0.80f
            resultNumberGroup.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(260L)
                .setInterpolator(OvershootInterpolator(1.6f))
                .start()
        } else {
            resultNumberGroup.alpha = 1f
            resultNumberGroup.scaleX = 1f
            resultNumberGroup.scaleY = 1f
        }

        if (mode == DiceMode.CONTENT) {
            val content = DicePrefs.getSlotText(this, face).trim()
            if (content.isNotEmpty()) {
                tvResultContent.text = content
                tvResultContent.visibility = View.VISIBLE
                if (animate) {
                    tvResultContent.alpha = 0f
                    tvResultContent.translationY = 8f * resources.displayMetrics.density
                    tvResultContent.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(240L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                } else {
                    tvResultContent.alpha = 1f
                    tvResultContent.translationY = 0f
                }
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
        pulseHeroGlow(1.16f, 0.90f)

        dice3dView.rollTo(
            targetValue = result,
            onBounce = { strength ->
                DicePrefs.vibrateBounce(this, strength)
            },
            onLand = {
                DicePrefs.setLastDice(this, result)
                DicePrefs.addHistory(this, result)
                DicePrefs.vibrateLand(this)
                pulseHeroGlow(1.0f, 1.0f)
                updateReadout(animate = true)
                DiceNotificationService.syncIfPinned(this)
            }
        )
    }

    private fun showHistorySheet() {
        val dialog = Dialog(this, R.style.Theme_QuickDice_BottomDialog)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_history, null)
        val tvCount = view.findViewById<TextView>(R.id.tvHistoryCount)
        val btnClear = view.findViewById<TextView>(R.id.btnClearHistory)
        val tvEmpty = view.findViewById<TextView>(R.id.tvHistoryEmpty)
        val listContainer = view.findViewById<LinearLayout>(R.id.historyListContainer)

        fun renderList() {
            listContainer.removeAllViews()
            val records = DicePrefs.getHistory(this)
            tvCount.text = "${records.size} / 10"
            btnClear.visibility = if (records.isEmpty()) View.GONE else View.VISIBLE
            tvEmpty.visibility = if (records.isEmpty()) View.VISIBLE else View.GONE

            val inflater = LayoutInflater.from(this)
            val risePx = 12f * resources.displayMetrics.density
            records.forEachIndexed { idx, rec ->
                val row = inflater.inflate(R.layout.item_history_row, listContainer, false)
                row.findViewById<ImageView>(R.id.ivHistoryDie).setImageResource(DicePrefs.diceSlotRes(rec.face))
                row.findViewById<TextView>(R.id.tvHistoryFace).text = "${rec.face} 点"
                val tvContent = row.findViewById<TextView>(R.id.tvHistoryContent)
                if (rec.content.isNotEmpty()) {
                    tvContent.text = rec.content
                    tvContent.visibility = View.VISIBLE
                } else {
                    tvContent.text = ""
                }
                row.findViewById<TextView>(R.id.tvHistoryTime).text =
                    if (rec.timestampMs > 0L) timeFormat.format(Date(rec.timestampMs)) else ""

                row.alpha = 0f
                row.translationY = risePx
                row.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(idx * 24L)
                    .setDuration(220L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()

                listContainer.addView(row)
            }
        }

        btnClear.setOnClickListener {
            DicePrefs.clearHistory(this)
            DicePrefs.vibrateToss(this)
            renderList()
        }

        renderList()
        dialog.setContentView(view)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply {
            decorView.setPadding(0, 0, 0, 0)
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
}
