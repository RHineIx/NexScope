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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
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
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronBackward
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.theme.COUITheme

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
                        onPanelToggle = { open -> setPanelFocus(open) },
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

    /** Bubble must not steal game input; the open panel needs focus for the keyboard. */
    private fun setPanelFocus(open: Boolean) {
        if (panelOpen == open) return
        panelOpen = open
        val prefs = Prefs.get(this)
        if (open) {
            // Remember where the bubble was; restore the panel where it was
            // last left (default: centered near the top), clamped on-screen.
            bubbleX = params.x; bubbleY = params.y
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
            params.x = bubbleX; params.y = bubbleY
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
        if (!panelOpen) {
            bubbleX = params.x; bubbleY = params.y
            Prefs.get(this).updateBubblePos(params.x, params.y)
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
        val sizePx = (prefs.bubbleSize * dm.density).toInt()
        val margin = (10 * dm.density).toInt()
        params.x = if (params.x + sizePx / 2 < dm.widthPixels / 2) margin
            else (dm.widthPixels - sizePx - margin).coerceAtLeast(margin)
        bubbleX = params.x; bubbleY = params.y
        prefs.updateBubblePos(params.x, params.y)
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
        composeView?.let { runCatching { wm.removeView(it) } }
        composeView = null
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
        Session.overlayRunning = false
        super.onDestroy()
    }
}

@Composable
private fun OverlayRoot(
    actions: Actions, prefs: Prefs,
    onPanelToggle: (Boolean) -> Unit,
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
    val density = LocalDensity.current

    if (!open) {
        val primary = COUITheme.colorScheme.primary
        val bubbleShape = when (prefs.bubbleShape) {
            1 -> RoundedCornerShape(percent = 38)
            2 -> RoundedCornerShape(percent = 24)
            else -> CircleShape
        }
        Box(
            Modifier
                .size(prefs.bubbleSize.dp)
                .shadow(10.dp, bubbleShape)
                .clip(bubbleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF0A3D91).copy(alpha = prefs.bubbleOpacity),
                            Color(0xFF0B84FF).copy(alpha = prefs.bubbleOpacity),
                        )
                    )
                )
                .border(1.5.dp, Color.White.copy(alpha = 0.35f), bubbleShape)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = { onDragEnd() },
                    ) { change, drag ->
                        change.consume()
                        onDrag(drag.x, drag.y)
                    }
                }
                .clickable {
                    open = true
                    onPanelToggle(true)
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painterResource(R.drawable.ic_nexscope_mark),
                contentDescription = "Open NexScope",
                modifier = Modifier.size((prefs.bubbleSize * 0.58f).dp),
            )
            // Attached / frozen indicator dot.
            if (prefs.bubbleBadge && Session.pid >= 0) {
                Box(
                    Modifier.align(Alignment.TopEnd)
                        .padding(top = 3.dp, end = 3.dp)
                        .size(if (Session.frozen.isNotEmpty()) 13.dp else 10.dp)
                        .clip(CircleShape)
                        .background(
                            if (Session.frozen.isNotEmpty())
                                COUITheme.colorScheme.orange
                            else COUITheme.colorScheme.green
                        )
                        .border(1.5.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (Session.frozen.isNotEmpty()) {
                        Text(
                            "${Session.frozen.size}",
                            style = COUITheme.textStyles.bodyXS.copy(
                                fontWeight = FontWeight.Bold, fontSize = 8.sp
                            ),
                            color = Color.White,
                        )
                    }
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
                .shadow(18.dp, RoundedCornerShape(prefs.cornerRadius.dp))
                .clip(RoundedCornerShape(prefs.cornerRadius.dp))
                // Map the opacity pref so even the Glass preset stays readable
                // over a bright game: 60% -> 82% effective, 100% -> 100%.
                .background(
                    COUITheme.colorScheme.backgroundWithCard
                        .copy(alpha = 0.55f + 0.45f * prefs.panelOpacity)
                )
                .then(
                    if (prefs.panelBorder) Modifier.border(
                        1.dp,
                        COUITheme.colorScheme.primary.copy(alpha = 0.18f),
                        RoundedCornerShape(prefs.cornerRadius.dp),
                    ) else Modifier
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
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
                        Icon(COUIIcons.ChevronBackward, contentDescription = "Back",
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
                    Icon(COUIIcons.Close, contentDescription = "Collapse",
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
            TabRow(
                tabs = listOf("Search", "Saved", "Script", "Quick"),
                selectedTabIndex = tab,
                onTabSelected = { tab = it; prefs.updateLastTab(it) },
                modifier = Modifier.fillMaxWidth(),
            )
            when (tab) {
                0 -> SearchPanel(
                    actions, prefs, compact = true,
                    modifier = if (expanded) Modifier.weight(1f).fillMaxWidth()
                        else Modifier.fillMaxWidth(),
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

@Composable
private fun QuickSettings(actions: Actions, prefs: Prefs, onClose: () -> Unit) {
    Column {
        SectionTitle("Theme")
        ChipRow(listOf("System", "Light", "Dark"), listOf("System", "Light", "Dark")[prefs.themeMode]) {
            prefs.updateThemeMode(listOf("System", "Light", "Dark").indexOf(it))
        }
        SectionTitle("Accent")
        ChipRow(Prefs.accentNames, Prefs.accentNames[prefs.accent]) {
            prefs.updateAccent(Prefs.accentNames.indexOf(it))
        }
        SectionTitle("Monet palette")
        ChipRow(Prefs.paletteNames, Prefs.paletteNames[prefs.paletteStyle]) {
            prefs.updatePaletteStyle(Prefs.paletteNames.indexOf(it))
        }
        SectionTitle("Dark style")
        ChipRow(Prefs.darkStyleNames, Prefs.darkStyleNames[prefs.darkStyle]) {
            prefs.updateDarkStyle(Prefs.darkStyleNames.indexOf(it))
        }
        SectionTitle("Panel opacity ${(prefs.panelOpacity * 100).toInt()}%")
        Slider(
            value = prefs.panelOpacity,
            onValueChange = { prefs.updatePanelOpacity(it) },
            valueRange = 0.6f..1f,
        )
        SectionTitle("Panel height ${prefs.panelHeightPct}%")
        Slider(
            value = prefs.panelHeightPct.toFloat(),
            onValueChange = { prefs.updatePanelHeightPct(it.toInt()) },
            valueRange = 55f..100f,
        )
        SectionTitle("Panel width ${prefs.panelWidth} dp")
        Slider(
            value = prefs.panelWidth.toFloat(),
            onValueChange = { prefs.updatePanelWidth(it.toInt()) },
            valueRange = 300f..440f,
        )
        SectionTitle("Bubble size ${prefs.bubbleSize} dp")
        Slider(
            value = prefs.bubbleSize.toFloat(),
            onValueChange = { prefs.updateBubbleSize(it.toInt()) },
            valueRange = 40f..80f,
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
