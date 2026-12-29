/*
 * Copyright (C) 2026 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.buzbuz.smartautoclicker.aiagent

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

import com.buzbuz.smartautoclicker.R
import com.buzbuz.smartautoclicker.SmartAutoClickerService
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentOverlayLauncher
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiClientResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LiveAiAgentController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutineEngine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.SnapshotToScenarioUseCase

import dagger.hilt.android.qualifiers.ApplicationContext

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import java.lang.ref.WeakReference

import javax.inject.Inject
import javax.inject.Singleton

import kotlin.math.abs

/**
 * Lightweight programmatic Android View overlay for the Phase 7 AI Agent.
 * Prefers [WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY] while [SmartAutoClickerService] is attached,
 * falling back to [WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY] when overlay permission is granted.
 */
@Singleton
class AgentOverlayManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val agentConfigStore: AgentConfigStore,
    private val agentServiceBridge: AgentServiceBridge,
    private val snapshotToScenarioUseCase: SnapshotToScenarioUseCase,
    private val liveAiAgentController: LiveAiAgentController,
    private val offlineUiRoutineEngine: OfflineUiRoutineEngine,
) : AgentOverlayLauncher {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var serviceRef: WeakReference<SmartAutoClickerService>? = null

    @Volatile
    private var isShowing: Boolean = false

    private var isExpanded: Boolean = false
    private var windowManager: WindowManager? = null
    private var rootView: FrameLayout? = null
    private var pillView: LinearLayout? = null
    private var panelView: LinearLayout? = null
    private var pillStatusView: TextView? = null
    private var panelStatusView: TextView? = null
    private var goalInput: EditText? = null
    private var routinesContainer: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var overlayScope: CoroutineScope? = null

    fun attachService(service: SmartAutoClickerService) {
        serviceRef = WeakReference(service)
    }

    fun detachService() {
        serviceRef = null
        hideOverlay()
    }

    override fun isOverlayShowing(): Boolean = isShowing

    override fun showOverlay(): Boolean {
        if (isShowing) return true
        val service = serviceRef?.get()
        val (windowContext, windowType) = when {
            service != null -> service to WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            canDrawApplicationOverlay() -> context to applicationOverlayWindowType()
            else -> return false
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            return showOverlayInternal(windowContext, windowType)
        }
        mainHandler.post { showOverlayInternal(windowContext, windowType) }
        return true
    }

    override fun hideOverlay() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            hideOverlayInternal()
        } else {
            isShowing = false
            mainHandler.post { hideOverlayInternal() }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOverlayInternal(windowContext: Context, windowType: Int): Boolean {
        if (isShowing && rootView != null) return true
        val wm = windowContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(windowContext, 16)
            y = dp(windowContext, 120)
        }

        val root = FrameLayout(windowContext).apply {
            layoutDirection = windowContext.resources.configuration.layoutDirection
        }

        val pill = buildPillView(windowContext, root, params, wm)
        val panel = buildPanelView(windowContext)
        panel.visibility = View.GONE

        root.addView(pill)
        root.addView(panel)

        return try {
            wm.addView(root, params)
            windowManager = wm
            rootView = root
            pillView = pill
            panelView = panel
            layoutParams = params
            isShowing = true
            isExpanded = false
            startObservers(windowContext)
            true
        } catch (_: Throwable) {
            clearReferences()
            false
        }
    }

    private fun hideOverlayInternal() {
        val currentScope = overlayScope
        overlayScope = null
        currentScope?.cancel()

        goalInput?.let { input ->
            hideKeyboard(input)
        }

        val view = rootView
        val wm = windowManager
        if (view != null && wm != null) {
            try {
                wm.removeViewImmediate(view)
            } catch (_: Throwable) {
                try {
                    wm.removeView(view)
                } catch (_: Throwable) {
                    // Window may already be detached during service teardown.
                }
            }
        }
        clearReferences()
    }

    private fun clearReferences() {
        windowManager = null
        rootView = null
        pillView = null
        panelView = null
        pillStatusView = null
        panelStatusView = null
        goalInput = null
        routinesContainer = null
        layoutParams = null
        isShowing = false
        isExpanded = false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildPillView(
        ctx: Context,
        root: FrameLayout,
        params: WindowManager.LayoutParams,
        wm: WindowManager,
    ): LinearLayout {
        val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop
        val pill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(COLOR_SURFACE_PILL, dp(ctx, 22).toFloat(), COLOR_STROKE, dp(ctx, 1))
            setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6))
            elevation = dp(ctx, 6).toFloat()
        }

        val statusBadge = TextView(ctx).apply {
            text = ctx.getString(R.string.ai_agent_overlay_status_idle)
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPaddingRelative(0, dp(ctx, 4), dp(ctx, 10), dp(ctx, 4))
        }
        pillStatusView = statusBadge

        val stopButton = TextView(ctx).apply {
            text = ctx.getString(R.string.ai_agent_overlay_stop)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = roundedDrawable(COLOR_STOP_RED, dp(ctx, 16).toFloat())
            setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6))
            minHeight = dp(ctx, 32)
            setOnClickListener { stopAll() }
        }

        pill.addView(statusBadge, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))
        pill.addView(stopButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        var downRawX = 0f
        var downRawY = 0f
        var initialX = 0
        var initialY = 0
        var dragged = false

        val dragTouchListener = View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    initialX = params.x
                    initialY = params.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaX = (event.rawX - downRawX).toInt()
                    val deltaY = (event.rawY - downRawY).toInt()
                    if (!dragged && (abs(deltaX) > touchSlop || abs(deltaY) > touchSlop)) {
                        dragged = true
                    }
                    if (dragged) {
                        val isRtl = root.layoutDirection == View.LAYOUT_DIRECTION_RTL
                        params.x = if (isRtl) initialX - deltaX else initialX + deltaX
                        params.y = (initialY + deltaY).coerceAtLeast(0)
                        safeUpdateViewLayout(wm, root, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        setExpanded(ctx, true)
                    }
                    true
                }
                else -> false
            }
        }
        statusBadge.setOnTouchListener(dragTouchListener)
        pill.setOnTouchListener(dragTouchListener)
        return pill
    }

    private fun buildPanelView(ctx: Context): LinearLayout {
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(COLOR_SURFACE_PANEL, dp(ctx, 18).toFloat(), COLOR_STROKE, dp(ctx, 1))
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 12))
            elevation = dp(ctx, 8).toFloat()
        }

        // Header row: title, Collapse, Close
        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(ctx).apply {
            text = ctx.getString(R.string.ai_agent_overlay_title)
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
        }
        headerRow.addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(
            actionChip(ctx, ctx.getString(R.string.ai_agent_overlay_collapse), COLOR_BUTTON_TONAL) {
                setExpanded(ctx, false)
            },
            chipParams(ctx, startMarginDp = 6),
        )
        headerRow.addView(
            actionChip(ctx, ctx.getString(R.string.ai_agent_overlay_close), COLOR_BUTTON_TONAL) {
                hideOverlay()
            },
            chipParams(ctx, startMarginDp = 6),
        )
        panel.addView(headerRow)

        val statusView = TextView(ctx).apply {
            text = ctx.getString(R.string.ai_agent_overlay_status_idle)
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(ctx, 6), 0, dp(ctx, 8))
        }
        panelStatusView = statusView
        panel.addView(statusView)

        val editText = EditText(ctx).apply {
            hint = ctx.getString(R.string.ai_agent_overlay_goal_hint)
            setTextColor(COLOR_TEXT_PRIMARY)
            setHintTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = roundedDrawable(COLOR_INPUT_BG, dp(ctx, 10).toFloat(), COLOR_STROKE, dp(ctx, 1))
            setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
            maxLines = 2
            imeOptions = EditorInfo.IME_ACTION_DONE
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        goalInput = editText
        panel.addView(editText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomMargin = dp(ctx, 8)
        })

        // Primary action row: Run Live Agent + Copy SoM Prompt
        val actionsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val runLiveBtn = actionChip(
            ctx = ctx,
            label = ctx.getString(R.string.ai_agent_overlay_run_live),
            bgColor = COLOR_PRIMARY,
        ) {
            handleRunLiveAgent(ctx)
        }
        val copyPromptBtn = actionChip(
            ctx = ctx,
            label = ctx.getString(R.string.ai_agent_overlay_copy_prompt),
            bgColor = COLOR_BUTTON_TONAL,
        ) {
            handleCopySomPrompt(ctx)
        }
        actionsRow.addView(runLiveBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(ctx, 4)
        })
        actionsRow.addView(copyPromptBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(ctx, 4)
        })
        panel.addView(actionsRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomMargin = dp(ctx, 10)
        })

        val routinesHeader = TextView(ctx).apply {
            text = ctx.getString(R.string.ai_agent_overlay_routines_header)
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(ctx, 4))
        }
        panel.addView(routinesHeader)

        val routinesList = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }
        routinesContainer = routinesList

        val maxListHeight = dp(ctx, 140)
        val scrollView = object : ScrollView(ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val cappedHeightSpec = MeasureSpec.makeMeasureSpec(maxListHeight, MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, cappedHeightSpec)
            }
        }.apply {
            isFillViewport = false
            addView(routinesList, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
        }
        panel.addView(scrollView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomMargin = dp(ctx, 10)
        })

        val emergencyStopBtn = TextView(ctx).apply {
            text = ctx.getString(R.string.ai_agent_overlay_emergency_stop)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = roundedDrawable(COLOR_STOP_RED, dp(ctx, 12).toFloat())
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            setOnClickListener { stopAll() }
        }
        panel.addView(emergencyStopBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        return panel
    }

    private fun startObservers(ctx: Context) {
        overlayScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        overlayScope = scope

        scope.launch {
            combine(
                liveAiAgentController.state,
                offlineUiRoutineEngine.state,
            ) { liveState, routineState ->
                selectDisplayState(liveState, routineState)
            }.collect { displayState ->
                updateStatusViews(ctx, displayState)
            }
        }

        scope.launch {
            agentConfigStore.config
                .map { config -> config.routines }
                .distinctUntilChanged()
                .collect { routines ->
                    renderRoutines(ctx, routines)
                }
        }
    }

    private fun selectDisplayState(
        liveState: AgentRunState,
        routineState: AgentRunState,
    ): AgentRunState = when {
        liveState is AgentRunState.RunningAgent -> liveState
        routineState is AgentRunState.RunningRoutine -> routineState
        liveState !is AgentRunState.Idle -> liveState
        else -> routineState
    }

    private fun updateStatusViews(ctx: Context, state: AgentRunState) {
        val shortText = when (state) {
            AgentRunState.Idle -> ctx.getString(R.string.ai_agent_overlay_status_idle)
            is AgentRunState.RunningAgent -> ctx.getString(
                R.string.ai_agent_overlay_status_agent_step,
                state.step,
                state.maxSteps,
            )
            is AgentRunState.RunningRoutine -> ctx.getString(
                R.string.ai_agent_overlay_status_routine_step,
                state.stepIndex,
                state.totalSteps,
            )
            is AgentRunState.Completed -> ctx.getString(R.string.ai_agent_overlay_status_completed)
            is AgentRunState.Stopped -> ctx.getString(R.string.ai_agent_overlay_status_stopped)
            is AgentRunState.Failed -> ctx.getString(R.string.ai_agent_overlay_status_failed)
        }
        val detailText = when (state) {
            AgentRunState.Idle -> shortText
            is AgentRunState.RunningAgent -> "$shortText · ${state.lastAction.ifBlank { state.goal }}"
            is AgentRunState.RunningRoutine -> "$shortText · ${state.routineName}: ${state.statusText}"
            is AgentRunState.Completed -> "$shortText · ${state.message}"
            is AgentRunState.Stopped -> "$shortText · ${state.reason}"
            is AgentRunState.Failed -> "$shortText · ${state.message}"
        }
        pillStatusView?.text = shortText
        panelStatusView?.text = detailText
    }

    private fun renderRoutines(ctx: Context, routines: List<OfflineUiRoutine>) {
        val container = routinesContainer ?: return
        container.removeAllViews()
        if (routines.isEmpty()) {
            val emptyView = TextView(ctx).apply {
                text = ctx.getString(R.string.ai_agent_overlay_no_routines)
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(ctx, 4), dp(ctx, 6), dp(ctx, 4), dp(ctx, 6))
            }
            container.addView(emptyView)
            return
        }

        routines.forEach { routine ->
            val itemView = TextView(ctx).apply {
                text = routine.name
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                background = roundedDrawable(COLOR_INPUT_BG, dp(ctx, 10).toFloat(), COLOR_STROKE, dp(ctx, 1))
                setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
                setOnClickListener {
                    if (!agentServiceBridge.isAttached.value) {
                        showToast(ctx, ctx.getString(R.string.ai_agent_overlay_status_failed))
                        return@setOnClickListener
                    }
                    offlineUiRoutineEngine.startRoutine(routine)
                    setExpanded(ctx, false)
                }
            }
            container.addView(itemView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(ctx, 6)
            })
        }
    }

    private fun handleRunLiveAgent(ctx: Context) {
        val goal = goalInput?.text?.toString()?.trim().orEmpty()
        if (goal.isEmpty()) {
            showToast(ctx, ctx.getString(R.string.ai_agent_overlay_goal_required))
            return
        }
        val started = liveAiAgentController.start(goal)
        if (started) {
            setExpanded(ctx, false)
        } else {
            showToast(ctx, ctx.getString(R.string.ai_agent_overlay_status_failed))
        }
    }

    private fun handleCopySomPrompt(ctx: Context) {
        val scope = overlayScope ?: return
        val goal = goalInput?.text?.toString()?.trim().orEmpty()
            .ifBlank { ctx.getString(R.string.ai_agent_overlay_default_goal) }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                snapshotToScenarioUseCase.captureAnnotatedSnapshot()
            }
            when (result) {
                is AiClientResult.Success -> {
                    val snapshot = result.value.first
                    val prompt = snapshotToScenarioUseCase.buildOfflineCopyPrompt(
                        goal = goal,
                        snapshot = snapshot,
                        screenWidth = snapshot.screenWidth,
                        screenHeight = snapshot.screenHeight,
                    )
                    copyTextToClipboard(ctx, prompt)
                    showToast(ctx, ctx.getString(R.string.ai_agent_overlay_prompt_copied))
                }
                is AiClientResult.Error -> {
                    showToast(ctx, result.message)
                }
            }
        }
    }

    private fun stopAll() {
        liveAiAgentController.stop("Stopped from overlay")
        offlineUiRoutineEngine.stop("Stopped from overlay")
    }

    private fun setExpanded(ctx: Context, expanded: Boolean) {
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        val root = rootView ?: return
        val pill = pillView ?: return
        val panel = panelView ?: return

        isExpanded = expanded
        pill.visibility = if (expanded) View.GONE else View.VISIBLE
        panel.visibility = if (expanded) View.VISIBLE else View.GONE

        if (expanded) {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            val maxPanelWidth = (ctx.resources.displayMetrics.widthPixels - dp(ctx, 24)).coerceAtLeast(dp(ctx, 220))
            params.width = dp(ctx, 312).coerceAtMost(maxPanelWidth)
            params.x = params.x.coerceIn(0, (ctx.resources.displayMetrics.widthPixels - params.width).coerceAtLeast(0))
            params.y = params.y.coerceAtLeast(dp(ctx, 24))
        } else {
            goalInput?.let { hideKeyboard(it) }
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
        }
        safeUpdateViewLayout(wm, root, params)
    }

    private fun safeUpdateViewLayout(
        wm: WindowManager,
        view: View,
        params: WindowManager.LayoutParams,
    ) {
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Throwable) {
            // Ignore layout races when window is being detached.
        }
    }

    private fun copyTextToClipboard(ctx: Context, text: String) {
        try {
            val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            val clip = ClipData.newPlainText("Klick'r AI SoM Prompt", text)
            clipboard.setPrimaryClip(clip)
        } catch (cancelEx: CancellationException) {
            throw cancelEx
        } catch (_: Throwable) {
            // Ignore clipboard errors on restricted OS states.
        }
    }

    private fun hideKeyboard(view: View) {
        try {
            val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(view.windowToken, 0)
        } catch (_: Throwable) {
            // Ignore IME detach races.
        }
    }

    private fun showToast(ctx: Context, message: String) {
        try {
            Toast.makeText(ctx.applicationContext, message, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
            // Ignore toast failures if system UI is unavailable.
        }
    }

    private fun canDrawApplicationOverlay(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }

    @Suppress("DEPRECATION")
    private fun applicationOverlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun actionChip(
        ctx: Context,
        label: String,
        bgColor: Int,
        onClick: () -> Unit,
    ): TextView = TextView(ctx).apply {
        text = label
        setTextColor(COLOR_TEXT_PRIMARY)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        background = roundedDrawable(bgColor, dp(ctx, 10).toFloat())
        setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
        setOnClickListener { onClick() }
    }

    private fun chipParams(ctx: Context, startMarginDp: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            marginStart = dp(ctx, startMarginDp)
        }

    private fun roundedDrawable(
        fillColor: Int,
        radiusPx: Float,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthPx: Int = 0,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(fillColor)
        if (strokeWidthPx > 0) {
            setStroke(strokeWidthPx, strokeColor)
        }
    }

    private fun dp(ctx: Context, value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            ctx.resources.displayMetrics,
        ).toInt()

    private companion object {
        val COLOR_SURFACE_PILL = Color.parseColor("#E61B1F24")
        val COLOR_SURFACE_PANEL = Color.parseColor("#F21B1F24")
        val COLOR_INPUT_BG = Color.parseColor("#FF282F3A")
        val COLOR_BUTTON_TONAL = Color.parseColor("#FF333C49")
        val COLOR_PRIMARY = Color.parseColor("#FF1E88E5")
        val COLOR_STOP_RED = Color.parseColor("#FFD32F2F")
        val COLOR_STROKE = Color.parseColor("#44FFFFFF")
        val COLOR_TEXT_PRIMARY = Color.parseColor("#FFF4F6F9")
        val COLOR_TEXT_SECONDARY = Color.parseColor("#FFB0BAC8")
    }
}
