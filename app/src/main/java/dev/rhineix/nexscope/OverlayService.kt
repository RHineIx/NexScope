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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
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
            x = 24
            y = 300
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@OverlayService)
            setViewTreeSavedStateRegistryOwner(this@OverlayService)
            setViewTreeViewModelStoreOwner(this@OverlayService)
            setContent {
                val controller = remember(prefs.themeMode, prefs.accent) { prefs.themeController() }
                COUITheme(controller = controller) {
                    OverlayRoot(
                        actions, prefs,
                        onPanelToggle = { open -> setPanelFocus(open) },
                        onDrag = { dx, dy -> moveBy(dx, dy) },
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

    /** Bubble must not steal game input; the open panel needs focus for the keyboard. */
    private fun setPanelFocus(open: Boolean) {
        if (panelOpen == open) return
        panelOpen = open
        if (open) {
            // Search panel is near-full-screen: anchor it top-start, remember
            // where the bubble was so closing restores it.
            bubbleX = params.x; bubbleY = params.y
            params.x = 8; params.y = 8
        } else {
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
        params.x += dx.toInt()
        params.y += dy.toInt()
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
    onClose: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var pickerOpen by remember { mutableStateOf(false) }
    val density = LocalDensity.current

    if (!open) {
        Box(
            Modifier
                .size(prefs.bubbleSize.dp)
                .clip(CircleShape)
                .background(COUITheme.colorScheme.primary.copy(alpha = prefs.bubbleOpacity))
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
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
        }
        return
    }

    val config = androidx.compose.ui.platform.LocalConfiguration.current
    // Search tab (and the picker) take the whole screen minus margins;
    // Saved/Quick stay at the customized panel width.
    val fullSize = pickerOpen || tab == 0
    Scaffold(containerColor = Color.Transparent, contentWindowInsets = WindowInsets(0)) { _ ->
        Column(
            Modifier
                .width(if (fullSize) (config.screenWidthDp - 16).dp else prefs.panelWidth.dp)
                .then(
                    if (fullSize) Modifier.height((config.screenHeightDp * 0.94f).dp)
                    else Modifier.heightIn(max = 640.dp)
                )
                .clip(RoundedCornerShape(prefs.cornerRadius.dp))
                .background(COUITheme.colorScheme.backgroundWithCard.copy(alpha = prefs.panelOpacity))
                .padding(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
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
                        style = COUITheme.textStyles.bodyL,
                        color = COUITheme.colorScheme.labelPrimary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    if (Session.pid >= 0) {
                        AppIcon(Session.procPkg, 28.dp)
                    } else {
                        Icon(
                            COUIIcons.Search, contentDescription = null,
                            tint = COUITheme.colorScheme.primary, modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (Session.pid >= 0) Session.procName else "NexScope",
                            style = COUITheme.textStyles.bodyL,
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
                    }
                }
                return@Column
            }
            TabRow(
                tabs = listOf("Search", "Saved", "Quick"),
                selectedTabIndex = tab,
                onTabSelected = { tab = it },
                modifier = Modifier.fillMaxWidth(),
            )
            when (tab) {
                0 -> SearchPanel(
                    actions, prefs, compact = true,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                else -> Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (tab == 1) {
                        Spacer(Modifier.height(8.dp))
                        SavedList(actions, prefs)
                    } else {
                        QuickSettings(actions, prefs, onClose)
                    }
                    Spacer(Modifier.height(8.dp))
                }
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
        SectionTitle("Panel opacity ${(prefs.panelOpacity * 100).toInt()}%")
        Slider(
            value = prefs.panelOpacity,
            onValueChange = { prefs.updatePanelOpacity(it) },
            valueRange = 0.8f..1f,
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
