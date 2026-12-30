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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarDefaults
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarState
import androidx.compose.ui.graphics.lerp
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.toArgb
import io.github.suqi8.coui.kmp.basic.ExpandableGroupArrow
import io.github.suqi8.coui.kmp.basic.ExpandableGroupContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import io.github.suqi8.coui.kmp.anim.COUIEaseEasing
import io.github.suqi8.coui.kmp.anim.folmeSpring
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SliderPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.blur.ViewBlurStyle
import io.github.suqi8.coui.kmp.blur.couiViewBlur
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.MaterialBackdropProvider
import io.github.suqi8.coui.kmp.effect.MaterialBackdropSpec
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
            val baseDensity = androidx.compose.ui.platform.LocalDensity.current
            val scaledDensity = remember(baseDensity, prefs.pageScale) {
                androidx.compose.ui.unit.Density(
                    density = baseDensity.density * prefs.pageScale,
                    fontScale = baseDensity.fontScale * prefs.pageScale,
                )
            }
            val controller = remember(prefs.themeMode, prefs.accent, prefs.paletteStyle, prefs.colorSpec, prefs.darkStyle) { prefs.themeController() }
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides scaledDensity
            ) {
                COUITheme(controller = controller) {
                    App(actions, prefs, ::startOverlay, ::stopOverlay)
                }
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
    "Home" to TablerIcons.Home,
    "Settings" to TablerIcons.Settings,
)

/**
 * Bridges the coui-blur page backdrop to COUI's material backdrop, so the
 * floating navigation bar blurs the content behind it (COUI 17 glass)
 * instead of sitting on an opaque/black band.
 */
@Composable
private fun rememberGlassBackdropProvider(backdrop: LayerBackdrop?): MaterialBackdropProvider? {
    val active = backdrop != null && isRuntimeShaderSupported()
    return remember(backdrop, active) {
        if (active && backdrop != null) {
            object : MaterialBackdropProvider {
                override fun materialBackdrop(spec: MaterialBackdropSpec, shape: androidx.compose.ui.graphics.Shape): Modifier =
                    Modifier.couiViewBlur(backdrop = backdrop, style = spec.toViewBlurStyle(), shape = shape)

                override fun animatedMaterialBackdrop(
                    spec: () -> MaterialBackdropSpec,
                    shape: androidx.compose.ui.graphics.Shape,
                ): Modifier =
                    Modifier.couiViewBlur(backdrop = backdrop, style = { spec().toViewBlurStyle() }, shape = shape)
            }
        } else {
            null
        }
    }
}

private fun MaterialBackdropSpec.toViewBlurStyle(): ViewBlurStyle = ViewBlurStyle(
    blurRadiusPx = blurRadiusPx,
    layer1 = layer1,
    mode1 = mode1,
    layer2 = layer2,
    mode2 = mode2,
)

@Composable
private fun App(actions: Actions, prefs: Prefs, startOverlay: () -> Unit, stopOverlay: () -> Unit) {
    var tab by remember { mutableStateOf(0) }
    // COUI 17 glass: the page is recorded into a LayerBackdrop; the top bar
    // is transparent and its glow blurs content scrolling under it, and the
    // floating navigation bar blurs content behind it. No black bands.
    val colors = COUITheme.colorScheme
    val backdrop = if (isRuntimeShaderSupported()) {
        rememberLayerBackdrop(backgroundColor = colors.backgroundWithCard)
    } else {
        null
    }
    val glassProvider = rememberGlassBackdropProvider(backdrop)
    val topBarState = rememberTopAppBarState()
    val scrollBehavior = COUIScrollBehavior(topBarState)
    Scaffold(
        containerColor = colors.backgroundWithCard,
        topBar = {
            TopAppBar(
                title = if (tab == 0) "NexScope" else "Settings",
                subtitle = if (tab == 0) {
                    if (Session.connected) "Root helper connected"
                    else "Root helper not connected"
                } else "Appearance · Panel · Engine",
                color = if (backdrop != null) Color.Transparent else colors.backgroundWithCard,
                scrollBehavior = scrollBehavior,
                glow = if (backdrop != null) {
                    {
                        TopAppBarGlow(
                            backdrop = backdrop,
                            scrollOffsetPx = { scrollBehavior.state.glowScrollOffsetPx },
                            isDark = colors.isDark,
                            baseColor = colors.backgroundWithCard,
                            enabled = true,
                        )
                    }
                } else {
                    null
                },

            )
        },
        bottomBar = {
            // Floating glass navigation bar — no scrim/black band behind it.
            CompositionLocalProvider(LocalMaterialBackdrop provides glassProvider) {
                FloatingNavigationBar {
                    tabs.forEachIndexed { i, (label, icon) ->
                        FloatingNavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = icon,
                            label = label,
                            colors = FloatingNavigationBarDefaults.itemColors(
                                selectedColor = colors.primary,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier.fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
        ) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (fadeIn() + slideInHorizontally { it / 8 * dir }) togetherWith
                        (fadeOut() + slideOutHorizontally { -it / 8 * dir })
                },
                label = "tab",
            ) { current ->
                // Content scrolls under the glass bars; the scaffold padding
                // becomes scroll content padding so nothing starts clipped.
                val topPad = padding.calculateTopPadding() + 12.dp
                if (current == 0) {
                    HomeScreen(actions, startOverlay, stopOverlay, topPad) { tab = 1 }
                } else {
                    SettingsScreen(actions, prefs, topPad)
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    actions: Actions,
    startOverlay: () -> Unit, stopOverlay: () -> Unit,
    topPad: androidx.compose.ui.unit.Dp,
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
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(topPad))
        // Hero: Re-architected COUI 17 fluid-mesh status card with HSV analogous
        // Monet palette, dual-period ambient light orbs, glass rim highlight,
        // live pulsing status pill, and spring-animated Reconnect action.
        val heroColors = COUITheme.colorScheme
        val heroHaptic = rememberCouiHaptic()
        val heroShape = SquircleShape(28.dp)
        val opaquePrimary = heroColors.primary.copy(alpha = 1f)
        val baseAccent = if (Session.connected) opaquePrimary else lerp(opaquePrimary, heroColors.orange, 0.42f)
        val analogAccent = remember(baseAccent) {
            val hsv = FloatArray(3)
            AndroidColor.colorToHSV(baseAccent.toArgb(), hsv)
            hsv[0] = (hsv[0] + 34f) % 360f
            hsv[1] = (hsv[1] * 0.92f).coerceIn(0.35f, 0.95f)
            hsv[2] = (hsv[2] * 1.05f).coerceIn(0.45f, 0.96f)
            Color(AndroidColor.HSVToColor(hsv))
        }
        val deepBase by animateColorAsState(
            targetValue = lerp(Color(0xFF0A0D16), baseAccent, 0.30f),
            animationSpec = tween(460, easing = COUIEaseEasing),
            label = "heroDeepBase",
        )
        val midBase by animateColorAsState(
            targetValue = lerp(Color(0xFF101628), baseAccent, 0.64f),
            animationSpec = tween(460, easing = COUIEaseEasing),
            label = "heroMidBase",
        )
        val orbPrimary by animateColorAsState(
            targetValue = lerp(baseAccent, Color.White, 0.22f),
            animationSpec = tween(460, easing = COUIEaseEasing),
            label = "heroOrbPrimary",
        )
        val orbAnalog by animateColorAsState(
            targetValue = lerp(analogAccent, Color.White, 0.14f),
            animationSpec = tween(460, easing = COUIEaseEasing),
            label = "heroOrbAnalog",
        )
        val infinite = rememberInfiniteTransition(label = "heroFluid")
        val waveA by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(7500, easing = COUIEaseEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "waveA",
        )
        val waveB by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(10500, easing = COUIEaseEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "waveB",
        )
        val pulse by infinite.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1800, easing = COUIEaseEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "statusPulse",
        )
        var refreshSpins by remember { mutableStateOf(0) }
        val refreshAngle by animateFloatAsState(
            targetValue = refreshSpins * 360f,
            animationSpec = folmeSpring(damping = 0.82f, response = 0.52f),
            label = "refreshSpin",
        )
        Box(
            Modifier.fillMaxWidth()
                .clip(heroShape)
                .drawBehind {
                    // Layer 1: deep diagonal Monet foundation
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(deepBase, midBase, lerp(deepBase, orbAnalog, 0.45f)),
                            start = Offset(0f, 0f),
                            end = Offset(size.width, size.height),
                        )
                    )
                    // Layer 2: primary luminous fluid orb (top-right drift)
                    val c1 = Offset(
                        x = size.width * (0.76f + 0.14f * waveA),
                        y = size.height * (0.14f + 0.22f * waveB),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(orbPrimary.copy(alpha = 0.52f), orbPrimary.copy(alpha = 0.14f), Color.Transparent),
                            center = c1,
                            radius = size.width * 0.68f,
                        ),
                        radius = size.width * 0.68f,
                        center = c1,
                    )
                    // Layer 3: analogous hue-shifted mesh orb (bottom-left drift)
                    val c2 = Offset(
                        x = size.width * (0.14f + 0.18f * (1f - waveA)),
                        y = size.height * (0.92f - 0.20f * waveB),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(orbAnalog.copy(alpha = 0.42f), Color.Transparent),
                            center = c2,
                            radius = size.width * 0.58f,
                        ),
                        radius = size.width * 0.58f,
                        center = c2,
                    )
                    // Layer 4: subtle top-left specular glass sheen
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.16f),
                                Color.White.copy(alpha = 0.03f),
                                Color.Transparent,
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(size.width * 0.65f, size.height * 0.55f),
                        )
                    )
                }
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.34f),
                            Color.White.copy(alpha = 0.10f),
                            Color.White.copy(alpha = 0.20f),
                        )
                    ),
                    shape = heroShape,
                )
                .padding(18.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp)
                            .clip(SquircleShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.26f))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), SquircleShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painterResource(R.drawable.ic_nexscope_mark),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "NexScope",
                            style = COUITheme.textStyles.headlineS.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        Text(
                            "Rooted memory editor",
                            style = COUITheme.textStyles.bodyS,
                            color = Color.White.copy(alpha = 0.82f),
                        )
                    }
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            "v${appVersion(ctx)}",
                            style = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White.copy(alpha = 0.92f),
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.14f))
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = if (Session.connected) heroColors.green else heroColors.orange
                    Row(
                        Modifier.clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.24f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(12.dp)
                                    .scale(0.75f + 0.35f * pulse)
                                    .clip(CircleShape)
                                    .background(dotColor.copy(alpha = 0.38f * (1.25f - pulse)))
                            )
                            Box(
                                Modifier.size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (Session.connected) "Root connected" else "Root not connected",
                            style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier.clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.16f))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                            .clickable {
                                refreshSpins += 1
                                heroHaptic(CouiHapticEffect.Switch)
                                actions.connect()
                                toast(ctx, "Refreshing root helper…")
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            TablerIcons.Refresh,
                            contentDescription = "Reconnect root helper",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp).rotate(refreshAngle),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Reconnect",
                            style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // Root details.
        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
            IconLabel(TablerIcons.Lock, "Root")
            Spacer(Modifier.height(10.dp))
            InfoRow("Helper uid", if (Session.rootUid >= 0) "${Session.rootUid}" else "—")
            InfoRow("SELinux", Session.sysSelinux ?: selinuxMode())
            InfoRow("Root manager", Session.sysRootManager ?: rootManager(ctx) ?: "Not detected")
            if (!Session.connected) {
                Text(
                    "Grant root when asked, then tap Reconnect.",
                    style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        // Overlay launch.
        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
            IconLabel(TablerIcons.Layers, "Floating overlay")
            Text(
                "Bubble + search panel over your game. Select the process, search, " +
                    "refine, write and freeze from inside the panel.",
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelSecondary,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(10.dp))
            InfoRow(
                "Display over other apps",
                if (canOverlay) "Allowed" else "Not allowed yet",
            )
            InfoRow(
                "Target",
                if (Session.pid >= 0) "${Session.procName} · pid ${Session.pid}"
                else "None — pick it in the panel",
            )
            InfoRow("Saved entries", "${Session.saved.size}")
            InfoRow("Frozen values", "${Session.frozen.size}")
            Spacer(Modifier.height(12.dp))
            if (Session.overlayRunning) {
                NexButton(
                    onClick = stopOverlay, modifier = Modifier.fillMaxWidth(),
                    text = "Stop overlay", icon = TablerIcons.X,
                )
            } else {
                NexButton(
                    onClick = startOverlay,
                    primary = true,
                    modifier = Modifier.fillMaxWidth(),
                    text = if (canOverlay) "Start overlay" else "Allow overlay permission",
                    icon = TablerIcons.Layers,
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        // Phone info — detected values only, as tiles.
        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
            IconLabel(TablerIcons.DeviceMobile, "Phone")
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoTile("Model", "${Build.MANUFACTURER} ${Build.MODEL}", Modifier.weight(1f))
                InfoTile("Android", "${Build.VERSION.RELEASE} · SDK ${Build.VERSION.SDK_INT}", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoTile("ABI", Build.SUPPORTED_ABIS.firstOrNull() ?: "—", Modifier.weight(1f))
                InfoTile("Page size", pageSize(), Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoTile(
                    "RAM free",
                    "${formatBytes(mem.availMem)} of ${formatBytes(mem.totalMem)}",
                    Modifier.weight(1f),
                )
                InfoTile("Device", Build.DEVICE, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            InfoTile("Kernel", System.getProperty("os.version") ?: "—", Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(12.dp))

        NexButton(
            onClick = openSettings,
            modifier = Modifier.fillMaxWidth(),
            text = "Settings", icon = TablerIcons.Settings,
        )
        Spacer(Modifier.height(110.dp))
    }
}

@Composable
private fun InfoTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp))
            .background(COUITheme.colorScheme.container12)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            label,
            style = COUITheme.textStyles.bodyXS,
            color = COUITheme.colorScheme.labelSecondary,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold),
            color = COUITheme.colorScheme.labelPrimary,
            maxLines = 1,
        )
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

/** Consistent tinted icon container for preference rows. */
@Composable
private fun PrefIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
            .background(COUITheme.colorScheme.primary.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = null,
            tint = COUITheme.colorScheme.primary, modifier = Modifier.size(18.dp),
        )
    }
}

/** Collapsible Monet seed picker using COUI ExpandableGroupArrow/Content with full 16-color FlowRow. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentSwatches(prefs: Prefs) {
    var expanded by remember { mutableStateOf(false) }
    val haptic = rememberCouiHaptic()
    val colors = COUITheme.colorScheme
    val activeColor = Prefs.accentSeeds.getOrNull(prefs.accent) ?: Color(0xFF0080FF)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable {
                    expanded = !expanded
                    haptic(CouiHapticEffect.Switch)
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrefIcon(TablerIcons.ColorSwatch)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Monet seed color",
                    style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.labelPrimary,
                )
                Text(
                    if (prefs.accent == 0) "COUI Blue · Monet off"
                    else "${Prefs.accentNames.getOrElse(prefs.accent) { "Blue" }} · Monet active",
                    style = COUITheme.textStyles.bodyS,
                    color = colors.labelSecondary,
                )
            }
            Box(
                Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(activeColor)
                    .border(1.5.dp, colors.outline.copy(alpha = 0.45f), CircleShape),
            )
            Spacer(Modifier.width(10.dp))
            ExpandableGroupArrow(expanded = expanded)
        }
        ExpandableGroupContent(expanded = expanded) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Prefs.accentSeeds.forEachIndexed { i, seed ->
                    val color = seed ?: Color(0xFF0080FF)
                    val selected = prefs.accent == i
                    val swatchScale by animateFloatAsState(
                        targetValue = if (selected) 1.06f else 1f,
                        animationSpec = folmeSpring(damping = 0.75f, response = 0.28f),
                        label = "swatchScale$i",
                    )
                    val checkTint = if (color.luminance() > 0.52f) Color(0xFF101318) else Color.White
                    Box(
                        Modifier
                            .size(38.dp)
                            .scale(swatchScale)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(color, lerp(color, Color.Black, 0.16f))
                                )
                            )
                            .then(
                                if (selected) Modifier.border(2.5.dp, colors.labelPrimary, CircleShape)
                                else Modifier.border(1.dp, colors.divider, CircleShape)
                            )
                            .clickable {
                                if (prefs.accent != i) {
                                    haptic(CouiHapticEffect.Switch)
                                    prefs.updateAccent(i)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                TablerIcons.Check,
                                contentDescription = Prefs.accentNames.getOrElse(i) { "Color" },
                                tint = checkTint,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One-tap panel/bubble appearance presets. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PanelPresets(prefs: Prefs) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            "Presets",
            style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold),
            color = COUITheme.colorScheme.labelPrimary,
        )
        Text(
            "Apply a panel and bubble look in one tap",
            style = COUITheme.textStyles.bodyS,
            color = COUITheme.colorScheme.labelSecondary,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NexChip(selected = false, label = "Balanced") { prefs.resetPanelCustomization() }
            NexChip(selected = false, label = "Compact") {
                prefs.updatePanelWidth(320); prefs.updatePanelHeightPct(78)
                prefs.updateCornerRadius(20); prefs.updateBubbleSize(46)
                prefs.updatePanelOpacity(0.97f)
            }
            NexChip(selected = false, label = "Large") {
                prefs.updatePanelWidth(420); prefs.updatePanelHeightPct(100)
                prefs.updateCornerRadius(28); prefs.updateBubbleSize(64)
                prefs.updatePanelOpacity(1f)
            }
            NexChip(selected = false, label = "Glass") {
                prefs.updatePanelOpacity(0.78f); prefs.updateBubbleOpacity(0.8f)
                prefs.updateCornerRadius(32); prefs.updatePanelBorder(true)
            }
            NexChip(selected = false, label = "Minimal") {
                prefs.updateShowDragHandle(false); prefs.updatePanelBorder(false)
                prefs.updateBubbleBadge(false); prefs.updateBubbleShape(1)
                prefs.updateCornerRadius(16)
            }
        }
    }
}

@Composable
private fun SettingsScreen(actions: Actions, prefs: Prefs, topPad: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(topPad))
        PreferenceCategory(title = "Appearance")
        Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            CardListGroup {
                item {
                    OverlayDropdownPreference(
                        items = listOf("System", "Light", "Dark"),
                        selectedIndex = prefs.themeMode,
                        title = "Theme",
                        summary = "App and floating panel",
                        startAction = { PrefIcon(TablerIcons.Palette) },
                        onSelectedIndexChange = { prefs.updateThemeMode(it) },
                    )
                }
                item { AccentSwatches(prefs) }
                item {
                    val monetActive = prefs.accent != 0
                    OverlayDropdownPreference(
                        items = Prefs.paletteNames,
                        selectedIndex = prefs.paletteStyle.coerceIn(0, Prefs.paletteNames.lastIndex),
                        title = "Monet palette style",
                        summary = if (monetActive) {
                            "How the seed expands into a scheme"
                        } else {
                            "Applies when a Monet seed color is picked"
                        },
                        startAction = { PrefIcon(TablerIcons.Layers) },
                        onSelectedIndexChange = { prefs.updatePaletteStyle(it) },
                    )
                }
                item {
                    SliderPreference(
                        value = prefs.pageScale,
                        onValueChange = {
                            val snapped = (kotlin.math.round(it * 20f) / 20f).coerceIn(0.70f, 1.15f)
                            prefs.updatePageScale(snapped)
                        },
                        title = "Page scale",
                        summary = "Adjust the app display scale",
                        valueText = "${(prefs.pageScale * 100).toInt()}%",
                        valueRange = 0.70f..1.15f, steps = 8,
                        startAction = { PrefIcon(TablerIcons.ZoomScan) },
                    )
                }
            }
        }
        PreferenceCategory(title = "Floating panel")
        Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            CardListGroup {
                item { PanelPresets(prefs) }
                item {
                    SliderPreference(
                        value = prefs.panelScale,
                        onValueChange = {
                            val snapped = (kotlin.math.round(it * 20f) / 20f).coerceIn(0.70f, 1.15f)
                            prefs.updatePanelScale(snapped)
                        },
                        title = "Panel scale",
                        summary = "Adjust the floating panel display scale",
                        valueText = "${(prefs.panelScale * 100).toInt()}%",
                        valueRange = 0.70f..1.15f, steps = 8,
                        startAction = { PrefIcon(TablerIcons.ZoomScan) },
                    )
                }
                item {
                    SliderPreference(
                        value = prefs.panelOpacity,
                        onValueChange = { prefs.updatePanelOpacity(it) },
                        title = "Panel opacity",
                        valueText = "${(prefs.panelOpacity * 100).toInt()}%",
                        valueRange = 0.6f..1f, steps = 39,
                    )
                }
                item {
                    SliderPreference(
                        value = prefs.panelWidth.toFloat(),
                        onValueChange = { prefs.updatePanelWidth(it.toInt()) },
                        title = "Panel width",
                        summary = "All tabs; drag the panel anywhere",
                        valueText = "${prefs.panelWidth} dp",
                        valueRange = 300f..440f, steps = 27,
                    )
                }
                item {
                    SliderPreference(
                        value = prefs.panelHeightPct.toFloat(),
                        onValueChange = { prefs.updatePanelHeightPct(it.toInt()) },
                        title = "Panel height",
                        summary = "Max height when results are shown",
                        valueText = "${prefs.panelHeightPct}%",
                        valueRange = 55f..100f, steps = 44,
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
                item {
                    SwitchPreference(
                        checked = prefs.panelBorder,
                        onCheckedChange = { prefs.updatePanelBorder(it) },
                        title = "Accent border",
                        summary = "Thin accent outline around the panel",
                    )
                }
                item {
                    SwitchPreference(
                        checked = prefs.showDragHandle,
                        onCheckedChange = { prefs.updateShowDragHandle(it) },
                        title = "Drag handle",
                        summary = "Pill at the top of the panel",
                    )
                }
            }
        }
        PreferenceCategory(title = "Bubble")
        Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            CardListGroup {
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
                item {
                    OverlayDropdownPreference(
                        items = Prefs.bubbleShapeNames,
                        selectedIndex = prefs.bubbleShape,
                        title = "Bubble shape",
                        startAction = { PrefIcon(TablerIcons.LayoutGrid) },
                        onSelectedIndexChange = { prefs.updateBubbleShape(it) },
                    )
                }
                item {
                    SwitchPreference(
                        checked = prefs.bubbleBadge,
                        onCheckedChange = { prefs.updateBubbleBadge(it) },
                        title = "Status badge",
                        summary = "Dot on the bubble: attached, frozen count",
                    )
                }
                item {
                    SwitchPreference(
                        checked = prefs.bubbleSnap,
                        onCheckedChange = { prefs.updateBubbleSnap(it) },
                        title = "Snap to edge",
                        summary = "Bubble sticks to the nearest screen edge after dragging",
                    )
                }
            }
        }
        PreferenceCategory(title = "Panel behavior")
        Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            CardListGroup {
                item {
                    OverlayDropdownPreference(
                        items = Prefs.startTabNames,
                        selectedIndex = prefs.startTab,
                        title = "Start tab",
                        summary = "Tab shown when the panel opens",
                        startAction = { PrefIcon(TablerIcons.ListDetails) },
                        onSelectedIndexChange = { prefs.updateStartTab(it) },
                    )
                }
                item {
                    SwitchPreference(
                        checked = prefs.rememberTab,
                        onCheckedChange = { prefs.updateRememberTab(it) },
                        title = "Remember last tab",
                        summary = "Reopen on the tab you left, instead of the start tab",
                    )
                }
                item {
                    SwitchPreference(
                        checked = prefs.closeOnAttach,
                        onCheckedChange = { prefs.updateCloseOnAttach(it) },
                        title = "Close panel on attach",
                        summary = "Collapse to the bubble after picking a process",
                    )
                }
                item {
                    ArrowPreference(
                        title = "Reset panel customization",
                        summary = "Panel and bubble appearance back to defaults",
                        startAction = { PrefIcon(TablerIcons.Refresh) },
                        onClick = { prefs.resetPanelCustomization() },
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
                        startAction = { PrefIcon(TablerIcons.Edit) },
                        onSelectedIndexChange = { prefs.updateDefaultType(Session.types[it]) },
                    )
                }
                item {
                    OverlayDropdownPreference(
                        items = Session.regions,
                        selectedIndex = Session.regions.indexOf(prefs.defaultRegion).coerceAtLeast(0),
                        title = "Default region",
                        summary = "game = where game values live",
                        startAction = { PrefIcon(TablerIcons.MapPin) },
                        onSelectedIndexChange = { prefs.updateDefaultRegion(Session.regions[it]) },
                    )
                }
                item {
                    OverlayDropdownPreference(
                        items = listOf("Type size", "1 byte", "2 bytes", "4 bytes", "8 bytes"),
                        selectedIndex = listOf(0, 1, 2, 4, 8).indexOf(prefs.align).coerceAtLeast(0),
                        title = "Search alignment",
                        summary = "Smaller finds unaligned values, slower",
                        startAction = { PrefIcon(TablerIcons.ArrowsSort) },
                        onSelectedIndexChange = { prefs.updateAlign(listOf(0, 1, 2, 4, 8)[it]) },
                    )
                }
                item {
                    OverlayDropdownPreference(
                        items = listOf("100,000", "500,000", "1,000,000", "4,000,000"),
                        selectedIndex = listOf(100000, 500000, 1000000, 4000000)
                            .indexOf(prefs.cap).coerceAtLeast(0),
                        title = "Max results",
                        summary = "Candidate cap for unknown scans",
                        startAction = { PrefIcon(TablerIcons.ListDetails) },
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
                        startAction = { PrefIcon(TablerIcons.Search) },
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
                        startAction = { PrefIcon(TablerIcons.Clock) },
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
                        startAction = { PrefIcon(TablerIcons.Refresh) },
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
                    SwitchPreference(
                        checked = prefs.autoReattach,
                        onCheckedChange = { prefs.updateAutoReattach(it) },
                        title = "Auto-reattach",
                        summary = "Reattach automatically when the game returns",
                    )
                }
                item {
                    ArrowPreference(
                        title = "Apply freeze interval now",
                        summary = "Sent to the root helper immediately",
                        startAction = { PrefIcon(TablerIcons.CloudUpload) },
                        onClick = { actions.applyFreezeInterval() },
                    )
                }
            }
        }
        PreferenceCategory(title = "Backup")
        Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            CardListGroup {
                item {
                    ArrowPreference(
                        title = "Export settings",
                        summary = "Copy settings, saved entries and scripts as JSON",
                        startAction = { PrefIcon(TablerIcons.CloudUpload) },
                        onClick = {
                            copyText(ctx, "nexscope-settings", prefs.exportJson())
                            toast(ctx, "Settings JSON copied")
                        },
                    )
                }
                item {
                    ArrowPreference(
                        title = "Import settings",
                        summary = "Apply a settings JSON from the clipboard",
                        startAction = { PrefIcon(TablerIcons.CloudDownload) },
                        onClick = {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            val text = cm.primaryClip?.getItemAt(0)
                                ?.coerceToText(ctx)?.toString().orEmpty()
                            if (text.isNotBlank() && prefs.importJson(text)) {
                                Session.loadSaved(prefs)
                                toast(ctx, "Settings imported")
                            } else {
                                toast(ctx, "Clipboard does not hold a settings JSON")
                            }
                        },
                    )
                }
            }
        }
        PreferenceCategory(title = "About")
        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
            IconLabel(TablerIcons.InfoCircle, "NexScope")
            Spacer(Modifier.height(8.dp))
            InfoRow("Version", appVersion(ctx))
            InfoRow("Author", "RHineIx")
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(COUITheme.colorScheme.container12)
                        .border(1.dp, COUITheme.colorScheme.primary.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                        .clickable {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RHineIx/NexScope")))
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        TablerIcons.BrandGithub, contentDescription = "GitHub",
                        tint = COUITheme.colorScheme.primary, modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        "GitHub",
                        style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold),
                        color = COUITheme.colorScheme.labelPrimary,
                        maxLines = 1,
                    )
                }
                Row(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(COUITheme.colorScheme.container12)
                        .border(1.dp, COUITheme.colorScheme.primary.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                        .clickable {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/RHineIx")))
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        TablerIcons.BrandTelegram, contentDescription = "Telegram",
                        tint = COUITheme.colorScheme.primary, modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        "Telegram",
                        style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold),
                        color = COUITheme.colorScheme.labelPrimary,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(110.dp))
    }
}
