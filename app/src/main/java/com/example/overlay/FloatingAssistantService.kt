package com.example.overlay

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
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.AstraApplication
import com.example.MainActivity
import com.example.R
import com.example.domain.model.AssistantStage
import com.example.domain.model.AssistantUiState
import com.example.domain.model.SelectionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingAssistantController {
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _isExpanded = MutableStateFlow(false)
    val isExpanded: StateFlow<Boolean> = _isExpanded.asStateFlow()

    fun setRunning(running: Boolean) {
        _isRunning.value = running
    }

    fun setExpanded(expanded: Boolean) {
        _isExpanded.value = expanded
    }

    fun startOverlay(context: Context): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        val intent = Intent(context, FloatingAssistantService::class.java).apply {
            action = FloatingAssistantService.ACTION_SHOW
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
        runCatching {
            context.stopService(Intent(context, FloatingAssistantService::class.java))
        }
    }
}

/**
 * WindowManager TYPE_APPLICATION_OVERLAY draggable floating bubble and expandable assistant panel.
 * Reflects all assistant states (Ready, Locked, Scanning, Processing, Answer Found,
 * Awaiting Confirmation, Selecting, Completed, Error) with immediate dismiss controls.
 */
class FloatingAssistantService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private var rootView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isExpanded = false

    private lateinit var bubbleBadge: TextView
    private lateinit var panelContainer: LinearLayout
    private lateinit var statusLabel: TextView
    private lateinit var answerTitle: TextView
    private lateinit var answerDetail: TextView
    private lateinit var scanButton: Button
    private lateinit var selectButton: Button
    private lateinit var modeToggleButton: Button
    private lateinit var pauseButton: Button

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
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
                removeOverlayView()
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
                if (rootView == null) {
                    attachOverlayView()
                    observeAssistantState()
                }
                app?.container?.floatingAssistantController?.setRunning(true)
            }

            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun attachOverlayView() {
        val app = application as? AstraApplication
        val controller = app?.container?.assistantController

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        // Draggable compact bubble header
        bubbleBadge = TextView(this).apply {
            text = "✦ ASTRA"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#2563EB"), Color.parseColor("#7C3AED"))
            ).apply {
                cornerRadius = dp(24).toFloat()
            }
            elevation = dp(6).toFloat()
        }

        // Expandable compact panel
        panelContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE151C2E"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#3B82F6"))
            }
            val lp = LinearLayout.LayoutParams(dp(272), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
            layoutParams = lp
        }

        statusLabel = TextView(this).apply {
            text = "ASTRA ready"
            setTextColor(Color.parseColor("#93C5FD"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }

        answerTitle = TextView(this).apply {
            text = "Tap Scan to analyze current screen"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(6), 0, dp(4))
        }

        answerDetail = TextView(this).apply {
            text = "Manual mode active"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 4
            setPadding(0, 0, 0, dp(10))
        }

        val primaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        scanButton = buildOverlayButton("Scan", "#2563EB") {
            controller?.scanActiveScreen()
        }
        selectButton = buildOverlayButton("Select", "#7C3AED") {
            controller?.triggerSelectionFromOverlay()
        }

        primaryRow.addView(scanButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(6)
        })
        primaryRow.addView(selectButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val secondaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }

        modeToggleButton = buildOverlayButton("Manual", "#1E293B") {
            controller?.toggleSelectionMode()
        }
        pauseButton = buildOverlayButton("Pause", "#1E293B") {
            controller?.togglePauseCapture()
        }
        val closeButton = buildOverlayButton("Close", "#7F1D1D") {
            app?.container?.floatingAssistantController?.stopOverlay(this)
        }

        secondaryRow.addView(modeToggleButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(4)
        })
        secondaryRow.addView(pauseButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(4)
        })
        secondaryRow.addView(closeButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f))

        panelContainer.addView(statusLabel)
        panelContainer.addView(answerTitle)
        panelContainer.addView(answerDetail)
        panelContainer.addView(primaryRow)
        panelContainer.addView(secondaryRow)

        root.addView(bubbleBadge)
        root.addView(panelContainer)

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 220
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        bubbleBadge.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = startX + dx
                    params.y = startY + dy
                    runCatching { windowManager.updateViewLayout(root, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        isExpanded = !isExpanded
                        panelContainer.visibility = if (isExpanded) View.VISIBLE else View.GONE
                        app?.container?.floatingAssistantController?.setExpanded(isExpanded)
                    } else {
                        serviceScope.launch {
                            app?.container?.preferencesRepository?.setOverlayPosition(params.x, params.y)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        layoutParams = params
        rootView = root
        runCatching { windowManager.addView(root, params) }
    }

    private fun observeAssistantState() {
        val app = application as? AstraApplication ?: return
        serviceScope.launch {
            app.container.assistantController.uiState.collectLatest { state ->
                renderState(state)
            }
        }
    }

    private fun renderState(state: AssistantUiState) {
        if (rootView == null) return
        val statusPrefix = if (!state.isAiUnlocked) "🔒 AI Locked" else state.stage.overlayMessage
        statusLabel.text = "$statusPrefix • ${state.selectionMode.displayName}"
        modeToggleButton.text = if (state.selectionMode == SelectionMode.AUTO) "Assist" else "Manual"
        pauseButton.text = if (state.isCapturePaused) "Resume" else "Pause"

        when {
            !state.isAiUnlocked -> {
                answerTitle.text = "API Key Required"
                answerDetail.text = "Open Astra Settings and add your API key to unlock AI solving."
                selectButton.isEnabled = false
            }
            state.stage == AssistantStage.ERROR -> {
                answerTitle.text = "Attention Needed"
                answerDetail.text = state.errorMessage ?: "Scan or AI step failed. Tap Scan to retry."
                selectButton.isEnabled = false
            }
            state.verifiedAnswer != null -> {
                val ans = state.verifiedAnswer
                val pct = (ans.confidence * 100).toInt()
                answerTitle.text = "${ans.answerText} ($pct%)"
                answerDetail.text = state.selectionOutcome ?: ans.explanation
                selectButton.isEnabled = ans.selectedChoiceIds.isNotEmpty()
                selectButton.text = if (state.selectionMode == SelectionMode.AUTO && ans.autoSelectionAllowed) {
                    "Copy Answer"
                } else {
                    "Manual Confirm"
                }
            }
            else -> {
                answerTitle.text = state.detectedQuestion?.questionText?.take(80)
                    ?: "Tap Scan to read visible question"
                answerDetail.text = state.ocrStatus
                selectButton.isEnabled = false
            }
        }
    }

    private fun buildOverlayButton(label: String, bgHex: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            minHeight = dp(40)
            minimumHeight = dp(40)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener { onClick() }
        }

    private fun removeOverlayView() {
        rootView?.let { runCatching { windowManager.removeView(it) } }
        rootView = null
        layoutParams = null
    }

    override fun onDestroy() {
        serviceScope.cancel()
        removeOverlayView()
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

    companion object {
        private const val CHANNEL_ID = "astra_overlay_channel"
        private const val NOTIFICATION_ID = 4102
        const val ACTION_SHOW = "com.example.overlay.ACTION_SHOW"
        const val ACTION_HIDE = "com.example.overlay.ACTION_HIDE"
    }
}
