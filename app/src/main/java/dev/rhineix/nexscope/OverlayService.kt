package dev.rhineix.nexscope

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.Slider
import io.github.suqi8.coui.kmp.basic.TabRow
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Floating bubble + COUI panel over the game. ComposeView hosted directly in a
 * WindowManager overlay; this service provides the Lifecycle / SavedState /
 * ViewModel owners Compose requires outside an Activity.
 */
class OverlayService : Service(), LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore = ViewModelStore()

    private lateinit var wm: WindowManager
    private var composeView: ComposeView? = null
    private lateinit var params: WindowManager.LayoutParams
    private var panelOpen = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        startForegroundCompat()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val prefs = Prefs.get(this)
        Session.initDefaults(prefs)
        Session.loadSaved(prefs)
        val actions = Actions(this)

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // Restore the bubble where it was left, clamped on-screen.
            val dm = resources.displayMetrics
            x = prefs.bubbleX.coerceIn(0, (dm.widthPixels - 80).coerceAtLeast(0))
            y = prefs.bubbleY.coerceIn(0, (dm.heightPixels - 80).coerceAtLeast(0))
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        bubbleX = params.x; bubbleY = params.y

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@OverlayService)
            setViewTreeSavedStateRegistryOwner(this@OverlayService)
            setViewTreeViewModelStoreOwner(this@OverlayService)
            setContent {
                val controller = remember(prefs.themeMode, prefs.accent, prefs.paletteStyle, prefs.colorSpec, prefs.darkStyle) { prefs.themeController() }
                COUITheme(controller = controller) {
                    OverlayRoot(
                        actions, prefs,
                        pillOnRight = pillOnRight,
                        pillAlignBottom = pillAlignBottom,
                        onPanelToggle = { open -> setPanelFocus(open) },
                        onTimeScaleToggle = { enabled -> updateTimeScaleLayout(enabled) },
                        onDrag = { dx, dy -> moveBy(dx, dy) },
                        onDragEnd = { snapBubble() },
                        onClose = { stopSelf() },
                    )
                }
            }
        }
        composeView?.let { runCatching { wm.removeView(it) } }
        composeView = view
        wm.addView(view, params)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        Session.overlayRunning = true
    }

    private var bubbleX = 24
    private var bubbleY = 300
    private var panelPosX = -1
    private var panelPosY = -1
    private var pillOnRight by mutableStateOf(true)
    private var pillAlignBottom by mutableStateOf(false)

    private fun pillOffsetPx(): Int {
        val dm = resources.displayMetrics
        return ((SPEED_PILL_WIDTH_DP + SPEED_PILL_GAP_DP) * dm.density).toInt()
    }

    private fun pillExtraHeightPx(prefs: Prefs): Int {
        val dm = resources.displayMetrics
        val bubbleWrapPx = ((prefs.bubbleSize + BUBBLE_RING_PAD_DP) * dm.density).toInt()
        val approxPillH = (SPEED_PILL_APPROX_HEIGHT_DP * dm.density).toInt()
        return (approxPillH - bubbleWrapPx).coerceAtLeast(0)
    }

    private fun syncBubblePosFromWindow(prefs: Prefs) {
        bubbleX = if (Session.timeScaleEnabled && !pillOnRight) params.x + pillOffsetPx() else params.x
        bubbleY = if (Session.timeScaleEnabled && pillAlignBottom) {
            params.y + pillExtraHeightPx(prefs)
        } else params.y
    }

    /** Anchor the floating speed pill beside the bubble without moving it under the finger. */
    private fun updateTimeScaleLayout(enabled: Boolean) {
        val prefs = Prefs.get(this)
        val dm = resources.displayMetrics
        val wrapPx = ((prefs.bubbleSize + BUBBLE_RING_PAD_DP) * dm.density).toInt()
        if (enabled) {
            pillOnRight = (bubbleX + wrapPx / 2) < (dm.widthPixels / 2)
            pillAlignBottom = (bubbleY + wrapPx / 2) > (dm.heightPixels / 2)
            val totalW = wrapPx + pillOffsetPx()
            val desiredX = if (pillOnRight) bubbleX else bubbleX - pillOffsetPx()
            val desiredY = if (pillAlignBottom) bubbleY - pillExtraHeightPx(prefs) else bubbleY
            params.x = desiredX.coerceIn(0, (dm.widthPixels - totalW).coerceAtLeast(0))
            params.y = desiredY.coerceIn(0, (dm.heightPixels - wrapPx).coerceAtLeast(0))
        } else {
            params.x = bubbleX.coerceIn(0, (dm.widthPixels - wrapPx).coerceAtLeast(0))
            params.y = bubbleY.coerceIn(0, (dm.heightPixels - wrapPx).coerceAtLeast(0))
        }
        if (!panelOpen) {
            composeView?.let { wm.updateViewLayout(it, params) }
        }
    }

    /** Bubble must not steal game input; the open panel needs focus for the keyboard. */
    private fun setPanelFocus(open: Boolean) {
        if (panelOpen == open) return
        panelOpen = open
        val prefs = Prefs.get(this)
        if (open) {
            // Remember where the bubble was; restore the panel where it was
            // last left (default: centered near the top), clamped on-screen.
            syncBubblePosFromWindow(prefs)
            val dm = resources.displayMetrics
            val panelW = (prefs.panelWidth * dm.density).toInt()
                .coerceAtMost(dm.widthPixels - (16 * dm.density).toInt())
            if (panelPosX < 0) {
                panelPosX = if (prefs.panelX >= 0) prefs.panelX
                    else ((dm.widthPixels - panelW) / 2).coerceAtLeast(0)
                panelPosY = if (prefs.panelY >= 0) prefs.panelY
                    else (24 * dm.density).toInt()
            }
            params.x = panelPosX.coerceIn(0, (dm.widthPixels - panelW).coerceAtLeast(0))
            params.y = panelPosY.coerceIn(0, (dm.heightPixels / 2).coerceAtLeast(0))
        } else {
            panelPosX = params.x; panelPosY = params.y
            prefs.updatePanelPos(params.x, params.y)
            if (Session.timeScaleEnabled) {
                updateTimeScaleLayout(true)
            } else {
                params.x = bubbleX; params.y = bubbleY
            }
        }
        params.flags = if (open) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        }
        composeView?.let { wm.updateViewLayout(it, params) }
    }

    private fun moveBy(dx: Float, dy: Float) {
        val dm = resources.displayMetrics
        val keep = (64 * dm.density).toInt() // always keep this much reachable
        val w = composeView?.width?.takeIf { it > 0 } ?: keep
        params.x = (params.x + dx.toInt()).coerceIn(-(w - keep), dm.widthPixels - keep)
        params.y = (params.y + dy.toInt()).coerceIn(0, dm.heightPixels - keep)
        composeView?.let { wm.updateViewLayout(it, params) }
        val prefs = Prefs.get(this)
        if (!panelOpen) {
            syncBubblePosFromWindow(prefs)
            prefs.updateBubblePos(bubbleX, bubbleY)
        } else {
            panelPosX = params.x; panelPosY = params.y
        }
    }

    /** Snap the bubble to the nearest horizontal edge (if enabled). */
    private fun snapBubble() {
        val prefs = Prefs.get(this)
        if (panelOpen) {
            prefs.updatePanelPos(params.x, params.y)
            return
        }
        if (!prefs.bubbleSnap) return
        val dm = resources.displayMetrics
        val wrapPx = ((prefs.bubbleSize + BUBBLE_RING_PAD_DP) * dm.density).toInt()
        val margin = (10 * dm.density).toInt()
        val snapLeft = bubbleX + wrapPx / 2 < dm.widthPixels / 2
        bubbleX = if (snapLeft) margin
            else (dm.widthPixels - wrapPx - margin).coerceAtLeast(margin)
        if (Session.timeScaleEnabled) {
            pillOnRight = snapLeft
            params.x = if (pillOnRight) bubbleX else (bubbleX - pillOffsetPx()).coerceAtLeast(0)
        } else {
            params.x = bubbleX
        }
        prefs.updateBubblePos(bubbleX, bubbleY)
        composeView?.let { wm.updateViewLayout(it, params) }
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel("nexscope", "NexScope overlay", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n: Notification = Notification.Builder(this, "nexscope")
            .setContentTitle("NexScope overlay")
            .setContentText("Tap the bubble over your game")
            .setSmallIcon(R.drawable.ic_nexscope_mark)
            .setContentIntent(open)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    override fun onDestroy() {
        if (Session.timeScaleEnabled && Session.pid >= 0) {
            Actions(this).setTimeScale(false, Session.timeScale)
        }
        composeView?.let { runCatching { wm.removeView(it) } }
        composeView = null
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
        Session.timeScaleEnabled = false
        Session.overlayRunning = false
        super.onDestroy()
    }
}

private const val SPEED_HOLD_MS = 600L
private const val HOLD_RING_DELAY_MS = 140L
private const val BUBBLE_RING_PAD_DP = 12
private const val SPEED_PILL_WIDTH_DP = 244
private const val SPEED_PILL_GAP_DP = 10
private const val SPEED_PILL_APPROX_HEIGHT_DP = 196

@Composable
private fun OverlayRoot(
    actions: Actions, prefs: Prefs,
    pillOnRight: Boolean,
    pillAlignBottom: Boolean,
    onPanelToggle: (Boolean) -> Unit,
    onTimeScaleToggle: (Boolean) -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onClose: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var tab by remember {
        mutableIntStateOf(
            (if (prefs.rememberTab) prefs.lastTab else prefs.startTab).coerceIn(0, 3)
        )
    }
    var pickerOpen by remember { mutableStateOf(false) }
    var holdProgress by remember { mutableFloatStateOf(0f) }
    var holding by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val scope = rememberCoroutineScope()
    val haptic = rememberCouiHaptic()
    val actionsCtx = androidx.compose.ui.platform.LocalContext.current

    if (!open) {
        val bubbleContent: @Composable () -> Unit = {
            FloatingSpeedBubble(
                prefs = prefs,
                holding = holding,
                holdProgress = holdProgress,
                timeScaleEnabled = Session.timeScaleEnabled,
                timeScale = Session.timeScale,
                dragSlopPx = maxOf(viewConfig.touchSlop, with(density) { 12.dp.toPx() }),
                onHoldStart = { holding = true; holdProgress = 0f },
                onHoldProgress = { frac -> holdProgress = frac },
                onHoldCancel = { holding = false; holdProgress = 0f },
                onHoldComplete = {
                    val next = !Session.timeScaleEnabled
                    if (prefs.haptics) haptic(CouiHapticEffect.Switch)
                    if (next && Session.pid < 0) {
                        actions.setTimeScale(true, Session.timeScale)
                        toast(actionsCtx, "Select a process first")
                    } else {
                        actions.setTimeScale(next, Session.timeScale)
                        onTimeScaleToggle(Session.timeScaleEnabled)
                    }
                    holding = false
                    holdProgress = 0f
                },
                onTap = {
                    open = true
                    onPanelToggle(true)
                },
                onDrag = onDrag,
                onDragEnd = onDragEnd,
                scope = scope,
            )
        }

        if (!Session.timeScaleEnabled) {
            bubbleContent()
        } else {
            val pillContent: @Composable () -> Unit = {
                TimeScalePill(
                    prefs = prefs,
                    speed = Session.timeScale,
                    statusNote = Session.timeScaleNote,
                    onSpeedChange = { next ->
                        if (prefs.haptics) haptic(CouiHapticEffect.Switch)
                        actions.setTimeScale(true, next)
                    },
                )
            }
            Row(
                verticalAlignment = if (pillAlignBottom) Alignment.Bottom else Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(SPEED_PILL_GAP_DP.dp),
            ) {
                if (pillOnRight) {
                    bubbleContent()
                    pillContent()
                } else {
                    pillContent()
                    bubbleContent()
                }
            }
        }
        return
    }

    val config = androidx.compose.ui.platform.LocalConfiguration.current
    // The window wraps its content: it only expands to the configured height
    // when there is something tall to show (results / picker), so the empty
    // area below a short panel never blocks touches to the game behind it.
    val expanded = pickerOpen ||
        (tab == 0 && (Session.results.isNotEmpty() || Session.selected != null))
    val maxPanelHeight = (config.screenHeightDp * prefs.panelHeightPct / 100f).dp
    Column(
            Modifier
                .width(minOf(prefs.panelWidth, config.screenWidthDp - 16).dp)
                .then(
                    if (expanded) Modifier.height(maxPanelHeight)
                    else Modifier.heightIn(max = maxPanelHeight)
                )
                .clip(RoundedCornerShape(prefs.cornerRadius.dp))
                // Map the opacity pref so even the Glass preset stays readable
                // over a bright game: 60% -> 82% effective, 100% -> 100%.
                .background(
                    COUITheme.colorScheme.backgroundWithCard
                        .copy(alpha = 0.55f + 0.45f * prefs.panelOpacity)
                )
                .border(
                    1.dp,
                    if (prefs.panelBorder) COUITheme.colorScheme.primary.copy(alpha = 0.22f)
                    else COUITheme.colorScheme.labelPrimary.copy(alpha = 0.10f),
                    RoundedCornerShape(prefs.cornerRadius.dp),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            val baseDensity = androidx.compose.ui.platform.LocalDensity.current
            val panelDensity = remember(baseDensity, prefs.panelScale) {
                androidx.compose.ui.unit.Density(
                    density = baseDensity.density * prefs.panelScale,
                    fontScale = baseDensity.fontScale * prefs.panelScale,
                )
            }
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides panelDensity
            ) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = expanded)) {
            // Drag handle.
            if (prefs.showDragHandle) Box(
                Modifier.fillMaxWidth().height(22.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = { onDragEnd() },
                        ) { change, drag ->
                            change.consume()
                            onDrag(drag.x, drag.y)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(width = 42.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(COUITheme.colorScheme.dragHandle)
                )
            }
            Row(
                Modifier.fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = { onDragEnd() },
                        ) { change, drag ->
                            change.consume()
                            onDrag(drag.x, drag.y)
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (pickerOpen) {
                    IconButton(
                        onClick = { pickerOpen = false },
                        minWidth = 36.dp, minHeight = 36.dp,
                    ) {
                        Icon(TablerIcons.ChevronLeft, contentDescription = "Back",
                            modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "Select process",
                        style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.Bold),
                        color = COUITheme.colorScheme.labelPrimary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
                            .background(COUITheme.colorScheme.primary.copy(alpha = 0.13f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (Session.pid >= 0) {
                            AppIcon(Session.procPkg, 28.dp)
                        } else {
                            Image(
                                painterResource(R.drawable.ic_nexscope_mark),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (Session.pid >= 0) Session.procName else "NexScope",
                            style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.Bold),
                            color = COUITheme.colorScheme.labelPrimary,
                            maxLines = 1,
                        )
                        Text(
                            when {
                                Session.pid >= 0 -> "pid ${Session.pid} · ${Session.type} · ${Session.region}"
                                Session.connected -> "No process selected"
                                else -> "Root helper not connected"
                            },
                            style = COUITheme.textStyles.bodyXS,
                            color = COUITheme.colorScheme.labelSecondary,
                            maxLines = 1,
                        )
                    }
                    if (!Session.connected) {
                        NexButton(
                            onClick = { actions.connect() },
                            primary = true, small = true, text = "Connect",
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    NexTextButton(
                        text = if (Session.pid >= 0) "Change" else "Select",
                        onClick = { pickerOpen = true },
                        small = true,
                    )
                }
                IconButton(
                    onClick = {
                        open = false
                        pickerOpen = false
                        onPanelToggle(false)
                    },
                    minWidth = 36.dp, minHeight = 36.dp,
                ) {
                    Icon(TablerIcons.X, contentDescription = "Collapse",
                        modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            if (pickerOpen) {
                Box(Modifier.weight(1f)) {
                    ProcessPickerList(actions, compact = true) {
                        pickerOpen = false
                        tab = 0
                        prefs.updateLastTab(0)
                        if (prefs.closeOnAttach) {
                            open = false
                            onPanelToggle(false)
                        }
                    }
                }
                return@Column
            }
            val overlayTabs = remember {
                listOf(
                    "Search" to TablerIcons.Search,
                    "Saved" to TablerIcons.Bookmark,
                    "Script" to TablerIcons.Terminal2,
                    "Quick" to TablerIcons.AdjustmentsHorizontal,
                )
            }
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(COUITheme.colorScheme.container12)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                overlayTabs.forEachIndexed { idx, (label, iconVec) ->
                    val selected = tab == idx
                    Row(
                        Modifier.weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                if (selected) COUITheme.colorScheme.primary.copy(alpha = 0.18f)
                                else Color.Transparent
                            )
                            .clickable { tab = idx; prefs.updateLastTab(idx) }
                            .padding(vertical = 7.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            iconVec, contentDescription = label,
                            tint = if (selected) COUITheme.colorScheme.primary else COUITheme.colorScheme.labelSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            label,
                            style = COUITheme.textStyles.bodyXS.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) COUITheme.colorScheme.primary else COUITheme.colorScheme.labelSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            when (tab) {
                0 -> SearchPanel(
                    actions, prefs, compact = true,
                    modifier = Modifier.weight(1f, fill = expanded).fillMaxWidth(),
                    fillResults = expanded,
                )
                else -> Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    when (tab) {
                        1 -> {
                            Spacer(Modifier.height(8.dp))
                            SavedList(actions, prefs)
                        }
                        2 -> ScriptConsole(actions, prefs)
                        else -> QuickSettings(actions, prefs, onClose)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
            }
            }
    }
}

@Composable
private fun QuickSettings(actions: Actions, prefs: Prefs, onClose: () -> Unit) {
    Column {
        SectionTitle("Panel scale ${(prefs.panelScale * 100).toInt()}%")
        Slider(
            value = prefs.panelScale,
            onValueChange = {
                val snapped = (kotlin.math.round(it * 20f) / 20f).coerceIn(0.70f, 1.15f)
                prefs.updatePanelScale(snapped)
            },
            valueRange = 0.70f..1.15f,
            steps = 8,
        )
        SectionTitle("Theme")
        ChipRow(listOf("System", "Light", "Dark"), listOf("System", "Light", "Dark")[prefs.themeMode]) {
            prefs.updateThemeMode(listOf("System", "Light", "Dark").indexOf(it))
        }
        SectionTitle("Accent")
        ChipRow(Prefs.accentNames, Prefs.accentNames.getOrElse(prefs.accent) { "COUI Blue" }) {
            prefs.updateAccent(Prefs.accentNames.indexOf(it).coerceAtLeast(0))
        }
        SectionTitle("Monet palette")
        ChipRow(Prefs.paletteNames, Prefs.paletteNames[prefs.paletteStyle]) {
            prefs.updatePaletteStyle(Prefs.paletteNames.indexOf(it))
        }
        SectionTitle("Panel opacity ${(prefs.panelOpacity * 100).toInt()}%")
        Slider(
            value = prefs.panelOpacity,
            onValueChange = {
                val snapped = (kotlin.math.round(it * 20f) / 20f).coerceIn(0.60f, 1f)
                prefs.updatePanelOpacity(snapped)
            },
            valueRange = 0.6f..1f,
            steps = 7,
        )
        SectionTitle("Panel height ${prefs.panelHeightPct}%")
        Slider(
            value = prefs.panelHeightPct.toFloat(),
            onValueChange = { prefs.updatePanelHeightPct((kotlin.math.round(it / 5f) * 5f).toInt()) },
            valueRange = 55f..100f,
            steps = 8,
        )
        SectionTitle("Panel width ${prefs.panelWidth} dp")
        Slider(
            value = prefs.panelWidth.toFloat(),
            onValueChange = { prefs.updatePanelWidth((kotlin.math.round(it / 10f) * 10f).toInt()) },
            valueRange = 300f..440f,
            steps = 13,
        )
        SectionTitle("Bubble size ${prefs.bubbleSize} dp")
        Slider(
            value = prefs.bubbleSize.toFloat(),
            onValueChange = { prefs.updateBubbleSize((kotlin.math.round(it / 5f) * 5f).toInt()) },
            valueRange = 40f..80f,
            steps = 7,
        )
        SectionTitle("Bubble shape")
        ChipRow(Prefs.bubbleShapeNames, Prefs.bubbleShapeNames[prefs.bubbleShape]) {
            prefs.updateBubbleShape(Prefs.bubbleShapeNames.indexOf(it))
        }
        SectionTitle("Bubble")
        ChipFlow {
            NexChip(selected = prefs.bubbleBadge, label = "Status badge") {
                prefs.updateBubbleBadge(!prefs.bubbleBadge)
            }
            NexChip(selected = prefs.bubbleSnap, label = "Snap to edge") {
                prefs.updateBubbleSnap(!prefs.bubbleSnap)
            }
            NexChip(selected = prefs.panelBorder, label = "Panel border") {
                prefs.updatePanelBorder(!prefs.panelBorder)
            }
            NexChip(selected = prefs.showDragHandle, label = "Drag handle") {
                prefs.updateShowDragHandle(!prefs.showDragHandle)
            }
        }
        SectionTitle("Freeze interval ${prefs.freezeMs} ms")
        Slider(
            value = prefs.freezeMs.toFloat(),
            onValueChange = {
                prefs.updateFreezeMs(it.toInt())
                actions.applyFreezeInterval()
            },
            valueRange = 20f..500f,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexTextButton(text = "Reconnect helper", small = true, onClick = { actions.connect() })
            NexTextButton(text = "Stop overlay", small = true, onClick = onClose)
        }
        Text(
            Session.status,
            style = COUITheme.textStyles.bodyS,
            color = COUITheme.colorScheme.labelSecondary,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}


@Composable
private fun FloatingSpeedBubble(
    prefs: Prefs,
    holding: Boolean,
    holdProgress: Float,
    timeScaleEnabled: Boolean,
    timeScale: Float,
    dragSlopPx: Float,
    onHoldStart: () -> Unit,
    onHoldProgress: (Float) -> Unit,
    onHoldCancel: () -> Unit,
    onHoldComplete: () -> Unit,
    onTap: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    val colors = COUITheme.colorScheme
    val accent = colors.primary
    val cutout = colors.backgroundWithCard
    val bubbleShape = when (prefs.bubbleShape) {
        1 -> RoundedCornerShape(percent = 38)
        2 -> RoundedCornerShape(percent = 24)
        else -> CircleShape
    }
    val wrapSize = (prefs.bubbleSize + BUBBLE_RING_PAD_DP).dp
    Box(
        modifier = Modifier.size(wrapSize),
        contentAlignment = Alignment.Center,
    ) {
        // Circular hold-progress ring around the bubble (only shown after HOLD_RING_DELAY_MS).
        Canvas(modifier = Modifier.size(wrapSize)) {
            if (holding && holdProgress > 0f) {
                val strokeW = 3.5.dp.toPx()
                val pad = strokeW / 2f
                val arcSize = Size(size.width - strokeW, size.height - strokeW)
                drawArc(
                    color = accent.copy(alpha = 0.22f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(pad, pad),
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = 360f * holdProgress.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = Offset(pad, pad),
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )
            }
        }
        Box(
            Modifier
                .size(prefs.bubbleSize.dp)
                .clip(bubbleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            lerp(Color(0xFF080E1C), accent, 0.48f).copy(alpha = prefs.bubbleOpacity),
                            accent.copy(alpha = prefs.bubbleOpacity),
                        )
                    )
                )
                .border(
                    width = if (timeScaleEnabled) 2.dp else 1.5.dp,
                    color = if (timeScaleEnabled) accent else Color.White.copy(alpha = 0.35f),
                    shape = bubbleShape,
                )
                .pointerInput(dragSlopPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val pointerId = down.id
                        val startPos = down.position
                        var dragging = false
                        var holdFired = false
                        var ringStarted = false

                        val holdJob: Job = scope.launch {
                            val startNs = System.nanoTime()
                            val delayNs = HOLD_RING_DELAY_MS * 1_000_000L
                            val holdNs = SPEED_HOLD_MS * 1_000_000L
                            val fillSpan = (holdNs - delayNs).coerceAtLeast(1L)
                            while (isActive) {
                                val elapsed = System.nanoTime() - startNs
                                if (elapsed >= delayNs) {
                                    if (!ringStarted) {
                                        ringStarted = true
                                        onHoldStart()
                                    }
                                    val frac = ((elapsed - delayNs).toFloat() / fillSpan).coerceIn(0f, 1f)
                                    onHoldProgress(frac)
                                }
                                if (elapsed >= holdNs) {
                                    holdFired = true
                                    onHoldComplete()
                                    break
                                }
                                withFrameNanos { }
                            }
                        }

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                if (!holdFired) {
                                    val moved = (change.position - startPos).getDistance()
                                    if (!dragging && moved > dragSlopPx) {
                                        dragging = true
                                        holdJob.cancel()
                                        if (ringStarted) onHoldCancel()
                                    }
                                }
                                if (dragging) {
                                    val delta = change.positionChange()
                                    if (delta != Offset.Zero) {
                                        change.consume()
                                        onDrag(delta.x, delta.y)
                                    }
                                }
                            }
                        } finally {
                            holdJob.cancel()
                            if (!holdFired && ringStarted) onHoldCancel()
                        }

                        if (dragging) {
                            onDragEnd()
                        } else if (!holdFired) {
                            onTap()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painterResource(R.drawable.ic_nexscope_mark),
                contentDescription = "Open NexScope",
                modifier = Modifier.size((prefs.bubbleSize * 0.58f).dp),
            )
        }
        // Attached / frozen indicator dot sitting half-inside / half-outside on the rim.
        if (prefs.bubbleBadge && Session.pid >= 0) {
            val hasFrozen = Session.frozen.isNotEmpty()
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .padding(bottom = 3.dp, end = 3.dp)
                    .size(if (hasFrozen) 16.dp else 13.dp)
                    .shadow(3.dp, CircleShape)
                    .clip(CircleShape)
                    .background(if (hasFrozen) colors.orange else accent)
                    .border(2.dp, cutout, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (hasFrozen) {
                    Text(
                        "${Session.frozen.size}",
                        style = COUITheme.textStyles.bodyXS.copy(
                            fontWeight = FontWeight.ExtraBold, fontSize = 8.sp
                        ),
                        color = Color.White,
                    )
                }
            }
        }
        // Active time-scale multiplier badge.
        if (timeScaleEnabled) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .background(accent)
                    .border(1.5.dp, cutout, CircleShape)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    "${Prefs.formatTimeScale(timeScale)}×",
                    style = COUITheme.textStyles.bodyXS.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 10.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TimeScalePill(
    prefs: Prefs,
    speed: Float,
    statusNote: String,
    onSpeedChange: (Float) -> Unit,
) {
    val colors = COUITheme.colorScheme
    val accent = colors.primary
    val pillRadius = prefs.cornerRadius.coerceIn(14, 24).dp
    val pillBg = colors.backgroundWithCard.copy(alpha = 0.55f + 0.45f * prefs.panelOpacity)
    Column(
        Modifier
            .width(SPEED_PILL_WIDTH_DP.dp)
            .clip(RoundedCornerShape(pillRadius))
            .background(pillBg)
            .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(pillRadius))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.size(8.dp).clip(CircleShape).background(accent)
            )
            Text(
                "TIME SCALE",
                style = COUITheme.textStyles.bodyXS.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp,
                    fontSize = 10.sp,
                ),
                color = accent,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val canDecrease = speed > Prefs.MIN_TIME_SCALE
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                    .alpha(if (canDecrease) 1f else 0.35f)
                    .clickable(enabled = canDecrease) {
                        onSpeedChange(speed - Prefs.TIME_SCALE_STEP)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "−",
                    style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
                    color = colors.labelPrimary,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        Prefs.formatTimeScale(speed),
                        style = COUITheme.textStyles.bodyL.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 30.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.labelPrimary,
                    )
                    Text(
                        "×",
                        style = COUITheme.textStyles.bodyM.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                        ),
                        color = accent,
                        modifier = Modifier.padding(bottom = 3.dp, start = 1.dp),
                    )
                }
                Text(
                    "game speed",
                    style = COUITheme.textStyles.bodyXS.copy(fontSize = 10.sp),
                    color = colors.labelSecondary,
                )
            }
            val canIncrease = speed < Prefs.MAX_TIME_SCALE
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                    .alpha(if (canIncrease) 1f else 0.35f)
                    .clickable(enabled = canIncrease) {
                        onSpeedChange(speed + Prefs.TIME_SCALE_STEP)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "+",
                    style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
                    color = colors.labelPrimary,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Prefs.timeScalePresets.forEach { preset ->
                val active = kotlin.math.abs(speed - preset) < 0.05f
                val label = if (preset == preset.toInt().toFloat()) {
                    "${preset.toInt()}×"
                } else {
                    "${Prefs.formatTimeScale(preset)}×"
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (active) accent else colors.container12)
                        .border(
                            1.dp,
                            if (active) accent else accent.copy(alpha = 0.22f),
                            RoundedCornerShape(9.dp),
                        )
                        .clickable { onSpeedChange(preset) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = COUITheme.textStyles.bodyXS.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (active) Color.White else colors.labelPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "0.1×",
                style = COUITheme.textStyles.bodyXS.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                color = colors.labelSecondary,
            )
            TimeScaleSlider(
                value = speed,
                accent = accent,
                trackBg = colors.labelSecondary.copy(alpha = 0.25f),
                onValueChange = { onSpeedChange(it) },
                modifier = Modifier.weight(1f),
            )
            Text(
                "10×",
                style = COUITheme.textStyles.bodyXS.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                color = colors.labelSecondary,
            )
        }
        if (statusNote.isNotEmpty()) {
            Text(
                statusNote,
                style = COUITheme.textStyles.bodyXS.copy(fontSize = 9.5.sp),
                color = accent,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun TimeScaleSlider(
    value: Float,
    accent: Color,
    trackBg: Color,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val minV = Prefs.MIN_TIME_SCALE
    val maxV = Prefs.MAX_TIME_SCALE
    val fraction = ((value - minV) / (maxV - minV)).coerceIn(0f, 1f)
    Canvas(
        modifier = modifier
            .height(28.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pointerId = down.id
                    fun emitAt(x: Float) {
                        val pad = 10.dp.toPx()
                        val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                        val frac = ((x - pad) / usable).coerceIn(0f, 1f)
                        val raw = minV + frac * (maxV - minV)
                        val snapped = Prefs.clampTimeScale(raw)
                        onValueChange(snapped)
                    }
                    down.consume()
                    emitAt(down.position.x)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!ch.pressed) {
                            ch.consume()
                            break
                        }
                        if (ch.positionChange() != Offset.Zero) {
                            ch.consume()
                            emitAt(ch.position.x)
                        }
                    }
                }
            },
    ) {
        val cy = size.height / 2f
        val thumbR = 9.dp.toPx()
        val trackH = 5.dp.toPx()
        val startX = thumbR
        val endX = (size.width - thumbR).coerceAtLeast(startX + 1f)
        val thumbX = startX + (endX - startX) * fraction

        drawLine(
            color = trackBg,
            start = Offset(startX, cy),
            end = Offset(endX, cy),
            strokeWidth = trackH,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = accent,
            start = Offset(startX, cy),
            end = Offset(thumbX, cy),
            strokeWidth = trackH,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = accent,
            radius = thumbR,
            center = Offset(thumbX, cy),
        )
        drawCircle(
            color = Color.White,
            radius = thumbR - 2.5.dp.toPx(),
            center = Offset(thumbX, cy),
        )
    }
}
