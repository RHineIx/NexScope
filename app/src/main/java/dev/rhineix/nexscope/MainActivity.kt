package dev.rhineix.nexscope

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.system.Os
import android.system.OsConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarDefaults
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarScrim
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Backup
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Lock
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.Theme
import io.github.suqi8.coui.kmp.icon.extended.Timer
import io.github.suqi8.coui.kmp.icon.extended.Tune
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SliderPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay
import java.io.File

/**
 * Main app = launcher + status only: Home (root, overlay, phone info) and
 * Settings. All searching/editing lives in the floating panel over the game.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs.get(this)
        Session.initDefaults(prefs)
        Session.loadSaved(prefs)
        val actions = Actions(this)
        setContent {
            val controller = remember(prefs.themeMode, prefs.accent) { prefs.themeController() }
            COUITheme(controller = controller) {
                App(actions, prefs, ::startOverlay, ::stopOverlay)
            }
        }
        actions.connect()
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            toast(this, "Allow “Display over other apps” for NexScope, then tap Start overlay again")
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        val i = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        Session.overlayRunning = true
        toast(this, "Overlay started — open your game")
    }

    private fun stopOverlay() {
        stopService(Intent(this, OverlayService::class.java))
        Session.overlayRunning = false
    }
}

private val tabs = listOf(
    "Home" to COUIIcons.Home,
    "Settings" to COUIIcons.Settings,
)

@Composable
private fun App(actions: Actions, prefs: Prefs, startOverlay: () -> Unit, stopOverlay: () -> Unit) {
    var tab by remember { mutableStateOf(0) }
    Scaffold(
        topBar = {
            TopAppBar(title = "NexScope", subtitle = "")
        },
        bottomBar = {
            Box {
                FloatingNavigationBarScrim()
                FloatingNavigationBar {
                    tabs.forEachIndexed { i, (label, icon) ->
                        FloatingNavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = icon,
                            label = label,
                            colors = FloatingNavigationBarDefaults.itemColors(
                                selectedColor = COUITheme.colorScheme.primary,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (tab == 0) {
                HomeScreen(actions, startOverlay, stopOverlay) { tab = 1 }
            } else {
                SettingsScreen(actions, prefs)
            }
        }
    }
}

@Composable
private fun HomeScreen(
    actions: Actions,
    startOverlay: () -> Unit, stopOverlay: () -> Unit,
    openSettings: () -> Unit,
) {
    val ctx = LocalContext.current
    // Permission + RAM change outside the app; refresh while Home is visible.
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { delay(2000); tick++ }
    }
    val canOverlay = remember(tick) { Settings.canDrawOverlays(ctx) }
    val mem = remember(tick) {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        // Header: mark + name + version.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).clip(CircleShape)
                    .background(COUITheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painterResource(R.drawable.ic_nexscope_mark),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "NexScope",
                    style = COUITheme.textStyles.bodyL,
                    color = COUITheme.colorScheme.labelPrimary,
                )
                Text(
                    "Version ${appVersion(ctx)} · rooted memory editor",
                    style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary,
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        // Root status.
        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(14.dp)) {
            IconLabel(COUIIcons.Lock, "Root")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(8.dp).clip(CircleShape).background(
                        if (Session.connected) COUITheme.colorScheme.primary
                        else COUITheme.colorScheme.labelSecondary
                    )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (Session.connected) "Root helper connected"
                    else "Root helper not connected — grant root if asked",
                    style = COUITheme.textStyles.bodyM,
                    color = COUITheme.colorScheme.labelPrimary,
                    modifier = Modifier.weight(1f),
                )
                NexTextButton(text = "Reconnect", small = true,
                    onClick = { actions.connect() })
            }
            InfoRow("Helper uid", if (Session.rootUid >= 0) "${Session.rootUid}" else "—")
            InfoRow("SELinux", Session.sysSelinux ?: selinuxMode())
            InfoRow("Root manager", Session.sysRootManager ?: rootManager(ctx) ?: "Not detected")
        }
        Spacer(Modifier.height(10.dp))

        // Overlay launch.
        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(14.dp)) {
            IconLabel(COUIIcons.Layers, "Floating overlay")
            Text(
                "Bubble + search panel over your game. Select the process, search, " +
                    "refine, write and freeze from inside the panel.",
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.height(8.dp))
            InfoRow(
                "Display over other apps",
                if (canOverlay) "Allowed" else "Not allowed yet",
            )
            InfoRow(
                "Target",
                if (Session.pid >= 0) "${Session.procName} · pid ${Session.pid}"
                else "None — pick it in the panel",
            )
            Spacer(Modifier.height(10.dp))
            if (Session.overlayRunning) {
                NexButton(
                    onClick = stopOverlay, modifier = Modifier.fillMaxWidth(),
                    text = "Stop overlay", icon = COUIIcons.Close,
                )
            } else {
                NexButton(
                    onClick = startOverlay,
                    primary = true,
                    modifier = Modifier.fillMaxWidth(),
                    text = if (canOverlay) "Start overlay" else "Allow overlay permission",
                    icon = COUIIcons.Layers,
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        // Phone info — detected values only.
        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(14.dp)) {
            IconLabel(COUIIcons.Tune, "Phone")
            Spacer(Modifier.height(8.dp))
            InfoRow("Model", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            InfoRow("Android", "${Build.VERSION.RELEASE} · SDK ${Build.VERSION.SDK_INT}")
            InfoRow("Kernel", System.getProperty("os.version") ?: "—")
            InfoRow("ABI", Build.SUPPORTED_ABIS.firstOrNull() ?: "—")
            InfoRow("Page size", pageSize())
            InfoRow(
                "RAM",
                "${formatBytes(mem.availMem)} free of ${formatBytes(mem.totalMem)}",
            )
        }
        Spacer(Modifier.height(10.dp))

        NexButton(
            onClick = openSettings,
            modifier = Modifier.fillMaxWidth(),
            text = "Settings", icon = COUIIcons.Settings,
        )
        Spacer(Modifier.height(110.dp))
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = COUITheme.textStyles.bodyS,
            color = COUITheme.colorScheme.labelSecondary,
            modifier = Modifier.width(150.dp),
        )
        Text(
            value,
            style = COUITheme.textStyles.bodyS,
            color = COUITheme.colorScheme.labelPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

fun appVersion(ctx: Context): String = try {
    val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
    val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode
    else @Suppress("DEPRECATION") pi.versionCode.toLong()
    "${pi.versionName} ($code)"
} catch (_: Exception) {
    "—"
}

private fun selinuxMode(): String = try {
    when (File("/sys/fs/selinux/enforce").readText().trim()) {
        "1" -> "Enforcing"
        "0" -> "Permissive"
        else -> "Unknown"
    }
} catch (_: Exception) {
    "Unknown"
}

/** Detected by manager app presence only — never guessed. */
private fun rootManager(ctx: Context): String? {
    val managers = listOf(
        "me.weishu.kernelsu" to "KernelSU",
        "me.weishu.kernelsu.next" to "KernelSU Next",
        "com.topjohnwu.magisk" to "Magisk",
        "me.bmax.apatch" to "APatch",
    )
    return managers.firstOrNull { (pkg, _) ->
        try {
            ctx.packageManager.getPackageInfo(pkg, 0); true
        } catch (_: Exception) {
            false
        }
    }?.second
}

private fun pageSize(): String = try {
    val bytes = Os.sysconf(OsConstants._SC_PAGESIZE)
    if (bytes >= 1024) "${bytes / 1024} KB" else "$bytes B"
} catch (_: Exception) {
    "—"
}

private fun formatBytes(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1) "%.1f GB".format(gb) else "${bytes / (1024 * 1024)} MB"
}

@Composable
private fun SettingsScreen(actions: Actions, prefs: Prefs) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        PreferenceCategory(title = "Appearance")
        Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            CardListGroup {
                item {
                    OverlayDropdownPreference(
                        items = listOf("System", "Light", "Dark"),
                        selectedIndex = prefs.themeMode,
                        title = "Theme",
                        summary = "Applies to the app and the floating panel",
                        startAction = { Icon(COUIIcons.Theme, contentDescription = null) },
                        onSelectedIndexChange = { prefs.updateThemeMode(it) },
                    )
                }
                item {
                    OverlayDropdownPreference(
                        items = Prefs.accentNames,
                        selectedIndex = prefs.accent,
                        title = "Accent color",
                        summary = "COUI Blue or a Monet seed color",
                        startAction = { Icon(COUIIcons.Tune, contentDescription = null) },
                        onSelectedIndexChange = { prefs.updateAccent(it) },
                    )
                }
                item {
                    SliderPreference(
                        value = prefs.cornerRadius.toFloat(),
                        onValueChange = { prefs.updateCornerRadius(it.toInt()) },
                        title = "Panel corner radius",
                        valueText = "${prefs.cornerRadius} dp",
                        valueRange = 8f..40f, steps = 31,
                    )
                }
            }
        }
        PreferenceCategory(title = "Floating panel")
        Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            CardListGroup {
                item {
                    SliderPreference(
                        value = prefs.panelOpacity,
                        onValueChange = { prefs.updatePanelOpacity(it) },
                        title = "Panel opacity",
                        valueText = "${(prefs.panelOpacity * 100).toInt()}%",
                        valueRange = 0.8f..1f, steps = 19,
                    )
                }
                item {
                    SliderPreference(
                        value = prefs.panelWidth.toFloat(),
                        onValueChange = { prefs.updatePanelWidth(it.toInt()) },
                        title = "Panel width",
                        valueText = "${prefs.panelWidth} dp",
                        valueRange = 300f..440f, steps = 27,
                    )
                }
                item {
                    SliderPreference(
                        value = prefs.bubbleSize.toFloat(),
                        onValueChange = { prefs.updateBubbleSize(it.toInt()) },
                        title = "Bubble size",
                        valueText = "${prefs.bubbleSize} dp",
                        valueRange = 40f..80f, steps = 39,
                    )
                }
                item {
                    SliderPreference(
                        value = prefs.bubbleOpacity,
                        onValueChange = { prefs.updateBubbleOpacity(it) },
                        title = "Bubble opacity",
                        valueText = "${(prefs.bubbleOpacity * 100).toInt()}%",
                        valueRange = 0.4f..1f, steps = 59,
                    )
                }
            }
        }
        PreferenceCategory(title = "Search defaults")
        Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            CardListGroup {
                item {
                    OverlayDropdownPreference(
                        items = Session.types,
                        selectedIndex = Session.types.indexOf(prefs.defaultType).coerceAtLeast(0),
                        title = "Default type",
                        summary = "f32 for health/HP in most games",
                        onSelectedIndexChange = { prefs.updateDefaultType(Session.types[it]) },
                    )
                }
                item {
                    OverlayDropdownPreference(
                        items = Session.regions,
                        selectedIndex = Session.regions.indexOf(prefs.defaultRegion).coerceAtLeast(0),
                        title = "Default region",
                        summary = "game = where game values live, all = every writable region",
                        onSelectedIndexChange = { prefs.updateDefaultRegion(Session.regions[it]) },
                    )
                }
                item {
                    OverlayDropdownPreference(
                        items = listOf("Type size", "1 byte", "2 bytes", "4 bytes", "8 bytes"),
                        selectedIndex = listOf(0, 1, 2, 4, 8).indexOf(prefs.align).coerceAtLeast(0),
                        title = "Search alignment",
                        summary = "Smaller alignment finds unaligned values, slower",
                        onSelectedIndexChange = { prefs.updateAlign(listOf(0, 1, 2, 4, 8)[it]) },
                    )
                }
                item {
                    OverlayDropdownPreference(
                        items = listOf("100,000", "500,000", "1,000,000", "4,000,000"),
                        selectedIndex = listOf(100000, 500000, 1000000, 4000000)
                            .indexOf(prefs.cap).coerceAtLeast(0),
                        title = "Max results",
                        summary = "Unknown/XOR-auto scans stop at this many candidates",
                        onSelectedIndexChange = {
                            prefs.updateCap(listOf(100000, 500000, 1000000, 4000000)[it])
                        },
                    )
                }
                item {
                    OverlayDropdownPreference(
                        items = listOf("±0.5", "±1%", "Custom"),
                        selectedIndex = prefs.fuzzyMode,
                        title = "Fuzzy tolerance",
                        summary = "Used by Fuzzy search",
                        onSelectedIndexChange = { prefs.updateFuzzyMode(it) },
                    )
                }
                item {
                    SwitchPreference(
                        checked = prefs.hexInput,
                        onCheckedChange = { prefs.updateHexInput(it) },
                        title = "Hex input",
                        summary = "Type integer values in hexadecimal",
                    )
                }
            }
        }
        PreferenceCategory(title = "Engine")
        Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            CardListGroup {
                item {
                    SliderPreference(
                        value = prefs.freezeMs.toFloat(),
                        onValueChange = { prefs.updateFreezeMs(it.toInt()) },
                        title = "Freeze interval",
                        summary = "How often frozen values are rewritten",
                        valueText = "${prefs.freezeMs} ms",
                        valueRange = 20f..500f, steps = 47,
                        startAction = { Icon(COUIIcons.Timer, contentDescription = null) },
                    )
                }
                item {
                    SliderPreference(
                        value = prefs.refreshMs.toFloat(),
                        onValueChange = { prefs.updateRefreshMs(it.toInt()) },
                        title = "Result refresh",
                        summary = "Live value refresh in results",
                        valueText = "${prefs.refreshMs} ms",
                        valueRange = 500f..5000f, steps = 44,
                        startAction = { Icon(COUIIcons.Refresh, contentDescription = null) },
                    )
                }
                item {
                    SwitchPreference(
                        checked = prefs.haptics,
                        onCheckedChange = { prefs.updateHaptics(it) },
                        title = "Haptic feedback",
                        summary = "Vibrate on search and refine taps",
                    )
                }
                item {
                    ArrowPreference(
                        title = "Apply freeze interval now",
                        summary = "Sent to the root helper immediately",
                        startAction = { Icon(COUIIcons.Backup, contentDescription = null) },
                        onClick = { actions.applyFreezeInterval() },
                    )
                }
            }
        }
        Text(
            "NexScope ${appVersion(LocalContext.current)} · COUI 2.3.0 (ColorOS 17 design) · original clean-room engine",
            style = COUITheme.textStyles.bodyXS,
            color = COUITheme.colorScheme.labelSecondary,
            modifier = Modifier.padding(bottom = 110.dp),
        )
    }
}
