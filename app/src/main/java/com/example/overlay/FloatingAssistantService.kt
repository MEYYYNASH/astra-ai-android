package com.example.overlay

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.AstraApplication
import com.example.MainActivity
import com.example.R
import com.example.data.preferences.AstraPreferences
import com.example.domain.model.AssistantStage
import com.example.domain.model.AssistantUiState
import com.example.domain.model.ScanZone
import com.example.domain.model.SelectionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingAssistantController {
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _isExpanded = MutableStateFlow(false)
    val isExpanded: StateFlow<Boolean> = _isExpanded.asStateFlow()

    private val _isEditingScanZone = MutableStateFlow(false)
    val isEditingScanZone: StateFlow<Boolean> = _isEditingScanZone.asStateFlow()

    private val _isHiddenForCapture = MutableStateFlow(false)
    val isHiddenForCapture: StateFlow<Boolean> = _isHiddenForCapture.asStateFlow()

    fun setRunning(running: Boolean) {
        _isRunning.value = running
        if (!running) {
            _isEditingScanZone.value = false
            _isHiddenForCapture.value = false
        }
    }

    fun setExpanded(expanded: Boolean) {
        _isExpanded.value = expanded
    }

    fun setEditingScanZone(editing: Boolean) {
        _isEditingScanZone.value = editing
    }

    fun setHiddenForCapture(hidden: Boolean) {
        _isHiddenForCapture.value = hidden
    }

    fun startOverlay(context: Context, openZoneEditor: Boolean = false): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        if (openZoneEditor) _isEditingScanZone.value = true
        val intent = Intent(context, FloatingAssistantService::class.java).apply {
            action = FloatingAssistantService.ACTION_SHOW
            putExtra(FloatingAssistantService.EXTRA_OPEN_ZONE_EDITOR, openZoneEditor)
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            true
        }.getOrDefault(false)
    }

    fun stopOverlay(context: Context) {
        _isEditingScanZone.value = false
        _isHiddenForCapture.value = false
        runCatching {
            context.stopService(Intent(context, FloatingAssistantService::class.java))
        }
    }
}

/**
 * High-craft glassmorphic WindowManager overlay featuring:
 * - Android 12+ hardware backdrop blur (FLAG_BLUR_BEHIND) with layered specular glass fallback
 * - Custom Canvas AstraGlassBubbleView with animated scan pulse & magnetic edge-snap spring physics
 * - Interactive resizable ScanZoneOverlayView with corner/edge handles + touch pass-through lock mode
 * - Automatic brief hide during MediaProjection frame capture so overlay lines never contaminate OCR
 */
class FloatingAssistantService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager

    // Bubble + glass panel window
    private var rootView: LinearLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var isExpanded = false
    private var edgeSnapAnimator: ValueAnimator? = null
    private var hardwareBlurEnabled = false

    private lateinit var bubbleView: AstraGlassBubbleView
    private lateinit var panelContainer: LinearLayout
    private lateinit var statusLabel: TextView
    private lateinit var zoomBadge: TextView
    private lateinit var answerTitle: TextView
    private lateinit var answerDetail: TextView
    private lateinit var scanButton: Button
    private lateinit var selectButton: Button
    private lateinit var zoneButton: Button
    private lateinit var zoomButton: Button
    private lateinit var modeToggleButton: Button

    // Resizable Scan Zone overlay window
    private var zoneRoot: FrameLayout? = null
    private var zoneOverlayView: ScanZoneOverlayView? = null
    private var zoneToolbar: LinearLayout? = null
    private var zoneParams: WindowManager.LayoutParams? = null
    private var isZoneWindowAttached = false

    private var currentZoom: Float = 1.5f
    private var currentZone: ScanZone = ScanZone()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        hardwareBlurEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { windowManager.isCrossWindowBlurEnabled }.getOrDefault(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? AstraApplication
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent.action) {
            ACTION_HIDE -> {
                app?.container?.floatingAssistantController?.setRunning(false)
                removeAllOverlayViews()
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_SHOW -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val promoted = runCatching {
                    ensureChannel()
                    val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    } else {
                        0
                    }
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), serviceType)
                    true
                }.getOrDefault(false)
                if (!promoted) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                if (intent.getBooleanExtra(EXTRA_OPEN_ZONE_EDITOR, false)) {
                    app?.container?.floatingAssistantController?.setEditingScanZone(true)
                }

                if (rootView == null) {
                    prepareScanZoneOverlay()
                    attachBubbleAndPanelView()
                    observeCombinedState()
                }
                app?.container?.floatingAssistantController?.setRunning(true)
            }

            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun prepareScanZoneOverlay() {
        val app = application as? AstraApplication ?: return
        val prefsRepo = app.container.preferencesRepository
        val overlayController = app.container.floatingAssistantController

        val container = FrameLayout(this)
        val overlayView = ScanZoneOverlayView(this) { updatedZone ->
            currentZone = updatedZone
            serviceScope.launch {
                prefsRepo.setScanZone(updatedZone)
            }
        }
        container.addView(
            overlayView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Frosted glass editing toolbar anchored at bottom when editing scan zone
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GlassOverlayDrawables.createGlassPanelBackground(
                this@FloatingAssistantService,
                hardwareBlurActive = hardwareBlurEnabled,
                cornerRadiusDp = 22f
            )
            elevation = dp(10).toFloat()
        }

        val fullScreenBtn = buildGlassButton("Full Screen", accentHex = null) {
            serviceScope.launch {
                prefsRepo.setScanZone(currentZone.copy(enabled = false))
                overlayController.setEditingScanZone(false)
            }
        }
        val resetBtn = buildGlassButton("Reset Box", accentHex = null) {
            val defaultZone = ScanZone(enabled = true)
            currentZone = defaultZone
            serviceScope.launch {
                prefsRepo.setScanZone(defaultZone)
            }
        }
        val doneBtn = buildGlassButton("Lock Zone", accentHex = "#2563EB") {
            serviceScope.launch {
                prefsRepo.setScanZone(currentZone.copy(enabled = true))
                val prefs = prefsRepo.preferencesFlow.first()
                app.container.feedbackEngine.playZoneLocked(prefs)
                overlayController.setEditingScanZone(false)
            }
        }

        toolbar.addView(fullScreenBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)).apply {
            marginEnd = dp(6)
        })
        toolbar.addView(resetBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)).apply {
            marginEnd = dp(6)
        })
        toolbar.addView(doneBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)))

        val toolbarLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            bottomMargin = dp(48)
        }
        container.addView(toolbar, toolbarLp)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        zoneRoot = container
        zoneOverlayView = overlayView
        zoneToolbar = toolbar
        zoneParams = params
    }

    private fun attachBubbleAndPanelView() {
        val app = application as? AstraApplication
        val controller = app?.container?.assistantController
        val overlayController = app?.container?.floatingAssistantController
        val prefsRepo = app?.container?.preferencesRepository

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        bubbleView = AstraGlassBubbleView(this).apply {
            setHardwareBlurActive(hardwareBlurEnabled)
        }

        // Frosted Glass Expandable Panel
        panelContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GlassOverlayDrawables.createGlassPanelBackground(
                this@FloatingAssistantService,
                hardwareBlurActive = hardwareBlurEnabled,
                cornerRadiusDp = 24f
            )
            elevation = dp(12).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(294), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        statusLabel = TextView(this).apply {
            text = "ASTRA READY"
            setTextColor(Color.parseColor("#93C5FD"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.05f
        }

        zoomBadge = TextView(this).apply {
            text = "1.5x"
            setTextColor(Color.parseColor("#E0E7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GlassOverlayDrawables.createGlassChipBackground(
                this@FloatingAssistantService,
                selected = true
            )
        }

        headerRow.addView(statusLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(zoomBadge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        answerTitle = TextView(this).apply {
            text = "Tap Scan to read visible question"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(4))
        }

        answerDetail = TextView(this).apply {
            text = "Custom Scan Zone & Zoom ready"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f)
            maxLines = 4
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, 0, 0, dp(12))
        }

        val primaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        scanButton = buildGlassButton("Scan", accentHex = "#2563EB") {
            animateButtonTap(scanButton)
            controller?.scanActiveScreen()
        }
        selectButton = buildGlassButton("Copy Answer", accentHex = "#5B4BF0") {
            animateButtonTap(selectButton)
            controller?.triggerSelectionFromOverlay()
        }

        primaryRow.addView(scanButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) })
        primaryRow.addView(selectButton, LinearLayout.LayoutParams(0, dp(42), 1f))

        val secondaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }

        zoneButton = buildGlassButton("Zone", accentHex = null) {
            animateButtonTap(zoneButton)
            val editing = !(overlayController?.isEditingScanZone?.value ?: false)
            if (editing && !currentZone.enabled) {
                serviceScope.launch { prefsRepo?.setScanZone(currentZone.copy(enabled = true)) }
            }
            overlayController?.setEditingScanZone(editing)
            if (editing && isExpanded) {
                setPanelExpanded(false)
            }
        }

        zoomButton = buildGlassButton("1.5x", accentHex = null) {
            animateButtonTap(zoomButton)
            val nextZoom = nextZoomStep(currentZoom)
            currentZoom = nextZoom
            serviceScope.launch { prefsRepo?.setScanZoomFactor(nextZoom) }
        }

        modeToggleButton = buildGlassButton("Manual", accentHex = null) {
            animateButtonTap(modeToggleButton)
            controller?.toggleSelectionMode()
        }

        val closeButton = buildGlassButton("Hide", accentHex = "#991B1B") {
            overlayController?.stopOverlay(this)
        }

        secondaryRow.addView(zoneButton, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
        secondaryRow.addView(zoomButton, LinearLayout.LayoutParams(0, dp(38), 0.9f).apply { marginEnd = dp(5) })
        secondaryRow.addView(modeToggleButton, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
        secondaryRow.addView(closeButton, LinearLayout.LayoutParams(dp(42), dp(38)))

        panelContainer.addView(headerRow)
        panelContainer.addView(answerTitle)
        panelContainer.addView(answerDetail)
        panelContainer.addView(primaryRow)
        panelContainer.addView(secondaryRow)

        root.addView(bubbleView)
        root.addView(panelContainer)

        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        val windowFlags = if (hardwareBlurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            baseFlags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        } else {
            baseFlags
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            windowFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(14)
            y = dp(180)
            if (hardwareBlurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                blurBehindRadius = dp(24)
            }
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        bubbleView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    edgeSnapAnimator?.cancel()
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    view.animate().scaleX(0.93f).scaleY(0.93f).setDuration(90L).start()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    params.x = startX + dx
                    params.y = (startY + dy).coerceIn(dp(24), screenHeightPx() - dp(80))
                    runCatching { windowManager.updateViewLayout(root, params) }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(180L)
                        .setInterpolator(OvershootInterpolator(1.6f))
                        .start()

                    if (!moved) {
                        setPanelExpanded(!isExpanded)
                    } else {
                        snapBubbleToNearestEdge(root, params)
                    }
                    true
                }

                else -> false
            }
        }

        bubbleParams = params
        rootView = root
        runCatching { windowManager.addView(root, params) }
    }

    private fun setPanelExpanded(expand: Boolean) {
        val app = application as? AstraApplication
        isExpanded = expand
        app?.container?.floatingAssistantController?.setExpanded(expand)

        if (expand) {
            panelContainer.visibility = View.VISIBLE
            panelContainer.pivotX = dp(28).toFloat()
            panelContainer.pivotY = 0f
            panelContainer.alpha = 0f
            panelContainer.scaleX = 0.88f
            panelContainer.scaleY = 0.88f
            panelContainer.translationY = -dp(8).toFloat()
            panelContainer.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(OvershootInterpolator(0.85f))
                .start()
        } else {
            panelContainer.animate()
                .alpha(0f)
                .scaleX(0.9f)
                .scaleY(0.9f)
                .translationY(-dp(6).toFloat())
                .setDuration(150L)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .withEndAction {
                    if (!isExpanded) panelContainer.visibility = View.GONE
                }
                .start()
        }
    }

    private fun snapBubbleToNearestEdge(root: View, params: WindowManager.LayoutParams) {
        val app = application as? AstraApplication
        val screenW = screenWidthPx()
        val viewW = bubbleView.width.coerceAtLeast(dp(110))
        val margin = dp(12)
        val targetX = if (params.x + viewW / 2 < screenW / 2) {
            margin
        } else {
            (screenW - viewW - margin).coerceAtLeast(margin)
        }
        edgeSnapAnimator?.cancel()
        edgeSnapAnimator = ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 280L
            interpolator = OvershootInterpolator(0.95f)
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                runCatching { windowManager.updateViewLayout(root, params) }
            }
            start()
        }
        serviceScope.launch {
            app?.container?.preferencesRepository?.setOverlayPosition(targetX, params.y)
        }
    }

    private fun observeCombinedState() {
        val app = application as? AstraApplication ?: return
        serviceScope.launch {
            combine(
                app.container.assistantController.uiState,
                app.container.preferencesRepository.preferencesFlow,
                app.container.floatingAssistantController.isEditingScanZone,
                app.container.floatingAssistantController.isHiddenForCapture
            ) { uiState, prefs, editingZone, hiddenForCapture ->
                OverlaySnapshot(uiState, prefs, editingZone, hiddenForCapture)
            }.collectLatest { snapshot ->
                renderOverlay(snapshot)
            }
        }
    }

    private fun renderOverlay(snapshot: OverlaySnapshot) {
        val root = rootView ?: return
        val state = snapshot.uiState
        val prefs = snapshot.prefs
        currentZoom = prefs.scanZoomFactor
        currentZone = prefs.scanZone

        // Hide both windows briefly during MediaProjection frame grab so OCR sees a spotless screen
        val desiredVis = if (snapshot.hiddenForCapture) View.INVISIBLE else View.VISIBLE
        if (root.visibility != desiredVis) root.visibility = desiredVis

        // 1. Update Scan Zone Overlay window
        updateScanZoneWindow(
            zone = prefs.scanZone,
            zoom = prefs.scanZoomFactor,
            editing = snapshot.editingZone,
            scanning = state.stage == AssistantStage.SCANNING || state.stage == AssistantStage.PROCESSING,
            hiddenForCapture = snapshot.hiddenForCapture
        )

        // 2. Update Glass Bubble visual state & pulse animation
        val isBusy = state.stage == AssistantStage.SCANNING || state.stage == AssistantStage.PROCESSING
        val accentColor = when {
            !state.isAiUnlocked -> Color.parseColor("#F59E0B")
            state.stage == AssistantStage.SCANNING -> Color.parseColor("#38BDF8")
            state.stage == AssistantStage.PROCESSING -> Color.parseColor("#A855F7")
            state.stage == AssistantStage.ANSWER_FOUND || state.stage == AssistantStage.COMPLETED ->
                Color.parseColor("#10B981")
            state.stage == AssistantStage.ERROR -> Color.parseColor("#F43F5E")
            else -> Color.parseColor("#60A5FA")
        }
        val bubbleLabel = when {
            snapshot.editingZone -> "ZONE"
            state.stage == AssistantStage.SCANNING -> "SCAN"
            state.stage == AssistantStage.PROCESSING -> "THINK"
            else -> "ASTRA"
        }
        val microBadge = if (prefs.scanZone.enabled) "${"%.1f".format(prefs.scanZoomFactor)}x" else null
        bubbleView.updateVisualState(
            label = bubbleLabel,
            accentColor = accentColor,
            activePulse = isBusy,
            subBadge = microBadge
        )

        // 3. Update Glass Panel content & controls
        val statusPrefix = if (!state.isAiUnlocked) "LOCKED" else state.stage.label.uppercase()
        val zoneTag = if (prefs.scanZone.enabled) "ZONE" else "FULL"
        statusLabel.text = "$statusPrefix • $zoneTag"
        zoomBadge.text = "${"%.1f".format(prefs.scanZoomFactor)}x ZOOM"
        zoomButton.text = "${"%.1f".format(prefs.scanZoomFactor)}x"
        zoneButton.text = if (snapshot.editingZone) "Done" else if (prefs.scanZone.enabled) "Zone on" else "Zone"
        zoneButton.background = GlassOverlayDrawables.createGlassChipBackground(
            this,
            selected = snapshot.editingZone || prefs.scanZone.enabled
        )
        modeToggleButton.text = if (state.selectionMode == SelectionMode.AUTO) "Assist" else "Manual"

        when {
            !state.isAiUnlocked -> {
                answerTitle.text = "API Key Required"
                answerDetail.text = "Open Astra Settings and add your API key to unlock AI solving."
                selectButton.isEnabled = false
                selectButton.alpha = 0.5f
            }

            state.stage == AssistantStage.ERROR -> {
                answerTitle.text = "Attention Needed"
                answerDetail.text = state.errorMessage ?: "Scan failed. Adjust your scan zone or tap Scan to retry."
                selectButton.isEnabled = false
                selectButton.alpha = 0.5f
            }

            state.verifiedAnswer != null -> {
                val ans = state.verifiedAnswer
                val checksText = com.example.core.design.checksAgreementLabel(
                    ans.verificationStatus,
                    ans.autoSelectionAllowed
                )
                answerTitle.text = "${ans.answerText} — $checksText"
                answerDetail.text = state.selectionOutcome ?: ans.explanation
                selectButton.isEnabled = ans.selectedChoiceIds.isNotEmpty()
                selectButton.alpha = if (selectButton.isEnabled) 1f else 0.5f
                selectButton.text = if (state.selectionMode == SelectionMode.AUTO && ans.autoSelectionAllowed) {
                    "Copy Answer"
                } else {
                    "Confirm"
                }
            }

            else -> {
                answerTitle.text = state.detectedQuestion?.questionText?.take(84)
                    ?: "Tap Scan to read visible question"
                answerDetail.text = state.ocrStatus
                selectButton.isEnabled = false
                selectButton.alpha = 0.5f
            }
        }
    }

    private fun updateScanZoneWindow(
        zone: ScanZone,
        zoom: Float,
        editing: Boolean,
        scanning: Boolean,
        hiddenForCapture: Boolean
    ) {
        val container = zoneRoot ?: return
        val overlayView = zoneOverlayView ?: return
        val toolbar = zoneToolbar ?: return
        val params = zoneParams ?: return

        val shouldShow = editing || zone.enabled
        if (!shouldShow) {
            if (isZoneWindowAttached) {
                runCatching { windowManager.removeView(container) }
                isZoneWindowAttached = false
            }
            return
        }

        val desiredFlags = if (editing) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            // Pass 100% of touches straight through to the quiz app underneath!
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        val flagsChanged = params.flags != desiredFlags
        params.flags = desiredFlags

        overlayView.updateState(zone, zoom, editing, scanning)
        toolbar.visibility = if (editing && !hiddenForCapture) View.VISIBLE else View.GONE
        container.visibility = if (hiddenForCapture) View.INVISIBLE else View.VISIBLE

        if (!isZoneWindowAttached) {
            // Re-order bubble on top of zone window so user can still tap bubble anytime
            runCatching { windowManager.addView(container, params) }
            isZoneWindowAttached = true
            val bubble = rootView
            val bParams = bubbleParams
            if (bubble != null && bParams != null) {
                runCatching {
                    windowManager.removeView(bubble)
                    windowManager.addView(bubble, bParams)
                }
            }
        } else if (flagsChanged) {
            runCatching { windowManager.updateViewLayout(container, params) }
        }
    }

    private fun buildGlassButton(label: String, accentHex: String?, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(36)
            minimumHeight = dp(36)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GlassOverlayDrawables.createGlassChipBackground(
                this@FloatingAssistantService,
                accentHex = accentHex
            )
            setOnClickListener { onClick() }
        }

    private fun animateButtonTap(view: View) {
        view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(75L).withEndAction {
            view.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
        }.start()
    }

    private fun nextZoomStep(current: Float): Float = when {
        current < 1.25f -> 1.5f
        current < 1.75f -> 2.0f
        current < 2.25f -> 2.5f
        else -> 1.0f
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun screenWidthPx(): Int = resources.displayMetrics.widthPixels.coerceAtLeast(360)
    private fun screenHeightPx(): Int = resources.displayMetrics.heightPixels.coerceAtLeast(640)

    private fun removeAllOverlayViews() {
        edgeSnapAnimator?.cancel()
        if (isZoneWindowAttached) {
            zoneRoot?.let { runCatching { windowManager.removeView(it) } }
            isZoneWindowAttached = false
        }
        zoneRoot = null
        zoneOverlayView = null
        zoneToolbar = null
        zoneParams = null

        rootView?.let { runCatching { windowManager.removeView(it) } }
        rootView = null
        bubbleParams = null
    }

    override fun onDestroy() {
        serviceScope.cancel()
        removeAllOverlayViews()
        (application as? AstraApplication)?.container?.floatingAssistantController?.setRunning(false)
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_overlay),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 10, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val closeIntent = PendingIntent.getService(
            this, 11, Intent(this, FloatingAssistantService::class.java).apply { action = ACTION_HIDE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.notification_overlay_title))
            .setContentText(getString(R.string.notification_overlay_body))
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.action_close_overlay), closeIntent)
            .build()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private data class OverlaySnapshot(
        val uiState: AssistantUiState,
        val prefs: AstraPreferences,
        val editingZone: Boolean,
        val hiddenForCapture: Boolean
    )

    companion object {
        private const val CHANNEL_ID = "astra_overlay_channel"
        private const val NOTIFICATION_ID = 4102
        const val ACTION_SHOW = "com.example.overlay.ACTION_SHOW"
        const val ACTION_HIDE = "com.example.overlay.ACTION_HIDE"
        const val EXTRA_OPEN_ZONE_EDITOR = "extra_open_zone_editor"
    }
}
