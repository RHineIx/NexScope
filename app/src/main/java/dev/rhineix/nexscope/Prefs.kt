package dev.rhineix.nexscope

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.DarkStyle
import io.github.suqi8.coui.kmp.theme.ThemeColorSpec
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.theme.ThemePaletteStyle

/** Persisted customization, applied live to the app and the overlay. */
class Prefs private constructor(ctx: Context) {
    private val sp = ctx.getSharedPreferences("nexscope", Context.MODE_PRIVATE)

    var themeMode by mutableIntStateOf(sp.getInt("themeMode", 2)) // 0 system 1 light 2 dark
        private set
    var accent by mutableIntStateOf(sp.getInt("accent", 0).coerceIn(0, accentSeeds.lastIndex)) // 0 = COUI blue, 1..15 Monet seeds
        private set
    // v2.0.2: a low stored opacity made the panel unreadable over wallpaper;
    // reset anything under 0.9 to the 0.97 default once.
    var panelOpacity by mutableFloatStateOf(
        sp.getFloat("panelOpacity", 0.97f).let { stored ->
            if (!sp.getBoolean("panelOpacityV2", false)) {
                val v = if (stored < 0.9f) 0.97f else stored
                sp.edit().putFloat("panelOpacity", v).putBoolean("panelOpacityV2", true).apply()
                v
            } else stored
        }
    )
        private set
    var panelWidth by mutableIntStateOf(sp.getInt("panelWidth", 360))
        private set
    var bubbleSize by mutableIntStateOf(sp.getInt("bubbleSize", 56))
        private set
    var bubbleOpacity by mutableFloatStateOf(sp.getFloat("bubbleOpacity", 0.95f))
        private set
    var cornerRadius by mutableIntStateOf(sp.getInt("cornerRadius", 24))
        private set
    var refreshMs by mutableIntStateOf(sp.getInt("refreshMs", 2000))
        private set
    var defaultType by mutableStateOf(sp.getString("defaultType", "i32") ?: "i32")
        private set
    // v2.1: "game" region (anon+heap+data segments) is the right default for
    // games; migrate a stored "anon" default once.
    var defaultRegion by mutableStateOf(
        (sp.getString("defaultRegion", "game") ?: "game").let { stored ->
            if (!sp.getBoolean("defaultRegionV21", false)) {
                val v = if (stored == "anon") "game" else stored
                sp.edit().putString("defaultRegion", v)
                    .putBoolean("defaultRegionV21", true).apply()
                v
            } else stored
        }
    )
        private set
    var haptics by mutableStateOf(sp.getBoolean("haptics", true))
        private set
    var freezeMs by mutableIntStateOf(sp.getInt("freezeMs", 80))
        private set
    var align by mutableIntStateOf(sp.getInt("align", 0)) // 0 = type size
        private set
    var cap by mutableIntStateOf(sp.getInt("cap", 4000000))
        private set
    var hexInput by mutableStateOf(sp.getBoolean("hexInput", false))
        private set
    var fuzzyMode by mutableIntStateOf(sp.getInt("fuzzyMode", 0)) // 0 abs 0.5, 1 = 1%, 2 custom
        private set
    var paletteStyle by mutableIntStateOf(sp.getInt("paletteStyle", 0))
        private set
    var colorSpec by mutableIntStateOf(sp.getInt("colorSpec", 0)) // 0 Spec2021 1 Spec2025
        private set
    var darkStyle by mutableIntStateOf(sp.getInt("darkStyle", 0)) // 0 Enhanced 1 Medium 2 Gentle
        private set
    var panelHeightPct by mutableIntStateOf(sp.getInt("panelHeightPct", 94))
        private set
    var showDragHandle by mutableStateOf(sp.getBoolean("showDragHandle", true))
        private set
    var panelBorder by mutableStateOf(sp.getBoolean("panelBorder", true))
        private set
    var bubbleShape by mutableIntStateOf(sp.getInt("bubbleShape", 0)) // 0 circle 1 squircle 2 rounded
        private set
    var bubbleBadge by mutableStateOf(sp.getBoolean("bubbleBadge", true))
        private set
    var bubbleSnap by mutableStateOf(sp.getBoolean("bubbleSnap", false))
        private set
    var startTab by mutableIntStateOf(sp.getInt("startTab", 0)) // Search/Saved/Script/Quick
        private set
    var rememberTab by mutableStateOf(sp.getBoolean("rememberTab", true))
        private set
    var lastTab by mutableIntStateOf(sp.getInt("lastTab", 0))
        private set
    var closeOnAttach by mutableStateOf(sp.getBoolean("closeOnAttach", false))
        private set
    var panelX by mutableIntStateOf(sp.getInt("panelX", -1))
        private set
    var panelY by mutableIntStateOf(sp.getInt("panelY", -1))
        private set
    var autoReattach by mutableStateOf(sp.getBoolean("autoReattach", true))
        private set
    var bubbleX by mutableIntStateOf(sp.getInt("bubbleX", 24))
        private set
    var bubbleY by mutableIntStateOf(sp.getInt("bubbleY", 300))
        private set
    var timeScale by mutableFloatStateOf(clampTimeScale(sp.getFloat("timeScale", DEFAULT_TIME_SCALE)))
        private set
    var pageScale by mutableFloatStateOf(sp.getFloat("pageScale", 1.0f).coerceIn(0.70f, 1.15f))
        private set
    var panelScale by mutableFloatStateOf(sp.getFloat("panelScale", 1.0f).coerceIn(0.70f, 1.15f))
        private set

    fun updateThemeMode(v: Int) { themeMode = v; sp.edit().putInt("themeMode", v).apply() }
    fun updateAccent(v: Int) { val c = v.coerceIn(0, accentSeeds.lastIndex); accent = c; sp.edit().putInt("accent", c).apply() }
    fun updatePanelOpacity(v: Float) {
        panelOpacity = v.coerceIn(0.6f, 1f)
        sp.edit().putFloat("panelOpacity", panelOpacity).apply()
    }
    fun updatePanelWidth(v: Int) { panelWidth = v; sp.edit().putInt("panelWidth", v).apply() }
    fun updateBubbleSize(v: Int) { bubbleSize = v; sp.edit().putInt("bubbleSize", v).apply() }
    fun updateBubbleOpacity(v: Float) { bubbleOpacity = v; sp.edit().putFloat("bubbleOpacity", v).apply() }
    fun updateCornerRadius(v: Int) { cornerRadius = v; sp.edit().putInt("cornerRadius", v).apply() }
    fun updateRefreshMs(v: Int) { refreshMs = v; sp.edit().putInt("refreshMs", v).apply() }
    fun updateDefaultType(v: String) { defaultType = v; sp.edit().putString("defaultType", v).apply() }
    fun updateDefaultRegion(v: String) { defaultRegion = v; sp.edit().putString("defaultRegion", v).apply() }
    fun updateHaptics(v: Boolean) { haptics = v; sp.edit().putBoolean("haptics", v).apply() }
    fun updateFreezeMs(v: Int) { freezeMs = v; sp.edit().putInt("freezeMs", v).apply() }
    fun updateAlign(v: Int) { align = v; sp.edit().putInt("align", v).apply() }
    fun updateCap(v: Int) { cap = v; sp.edit().putInt("cap", v).apply() }
    fun updateHexInput(v: Boolean) { hexInput = v; sp.edit().putBoolean("hexInput", v).apply() }
    fun updateFuzzyMode(v: Int) { fuzzyMode = v; sp.edit().putInt("fuzzyMode", v).apply() }
    fun updatePaletteStyle(v: Int) { paletteStyle = v; sp.edit().putInt("paletteStyle", v).apply() }
    fun updateColorSpec(v: Int) { colorSpec = v; sp.edit().putInt("colorSpec", v).apply() }
    fun updateDarkStyle(v: Int) { darkStyle = v; sp.edit().putInt("darkStyle", v).apply() }
    fun updatePanelHeightPct(v: Int) { panelHeightPct = v; sp.edit().putInt("panelHeightPct", v).apply() }
    fun updateShowDragHandle(v: Boolean) { showDragHandle = v; sp.edit().putBoolean("showDragHandle", v).apply() }
    fun updatePanelBorder(v: Boolean) { panelBorder = v; sp.edit().putBoolean("panelBorder", v).apply() }
    fun updateBubbleShape(v: Int) { bubbleShape = v; sp.edit().putInt("bubbleShape", v).apply() }
    fun updateBubbleBadge(v: Boolean) { bubbleBadge = v; sp.edit().putBoolean("bubbleBadge", v).apply() }
    fun updateBubbleSnap(v: Boolean) { bubbleSnap = v; sp.edit().putBoolean("bubbleSnap", v).apply() }
    fun updateStartTab(v: Int) { startTab = v; sp.edit().putInt("startTab", v).apply() }
    fun updateRememberTab(v: Boolean) { rememberTab = v; sp.edit().putBoolean("rememberTab", v).apply() }
    fun updateLastTab(v: Int) { lastTab = v; sp.edit().putInt("lastTab", v).apply() }
    fun updateCloseOnAttach(v: Boolean) { closeOnAttach = v; sp.edit().putBoolean("closeOnAttach", v).apply() }
    fun updatePageScale(v: Float) { pageScale = v.coerceIn(0.70f, 1.15f); sp.edit().putFloat("pageScale", pageScale).apply() }
    fun updatePanelScale(v: Float) { panelScale = v.coerceIn(0.70f, 1.15f); sp.edit().putFloat("panelScale", panelScale).apply() }

    /** Panel/bubble appearance back to defaults (theme + search prefs kept). */
    fun resetPanelCustomization() {
        updatePanelOpacity(0.97f); updatePanelWidth(360); updatePanelHeightPct(94)
        updateCornerRadius(24); updateShowDragHandle(true); updatePanelBorder(true)
        updateBubbleSize(56); updateBubbleOpacity(0.95f); updateBubbleShape(0)
        updateBubbleBadge(true); updateBubbleSnap(false); updatePanelScale(1.0f)
    }

    fun updatePanelPos(x: Int, y: Int) {
        panelX = x; panelY = y
        sp.edit().putInt("panelX", x).putInt("panelY", y).apply()
    }

    fun updateBubblePos(x: Int, y: Int) {
        bubbleX = x; bubbleY = y
        sp.edit().putInt("bubbleX", x).putInt("bubbleY", y).apply()
    }

    fun updateTimeScale(v: Float) {
        val clamped = clampTimeScale(v)
        timeScale = clamped
        sp.edit().putFloat("timeScale", clamped).apply()
    }

    fun updateAutoReattach(v: Boolean) { autoReattach = v; sp.edit().putBoolean("autoReattach", v).apply() }

    /** Per-game search session: pkg -> "type|region". */
    fun gameSession(pkg: String): Pair<String, String>? {
        val raw = sp.getString("gameSession:$pkg", null) ?: return null
        val p = raw.split("|")
        return if (p.size >= 2) p[0] to p[1] else null
    }
    fun storeGameSession(pkg: String, type: String, region: String) {
        if (pkg.isNotEmpty()) sp.edit().putString("gameSession:$pkg", "$type|$region").apply()
    }

    /** Named scripts: name -> body, stored as one JSON object string. */
    fun scriptsRaw(): String = sp.getString("scripts", "{}") ?: "{}"
    fun storeScriptsRaw(s: String) { sp.edit().putString("scripts", s).apply() }

    /** Whole-settings export/import (all prefs incl. saved + scripts). */
    fun exportAll(): Map<String, Any?> = sp.all

    fun exportJson(): String = org.json.JSONObject(exportAll()).toString(2)

    /**
     * Import a settings JSON. Numbers are coerced to the type already
     * stored under each key: JSON parses 0.97 as Double and 360 as Int,
     * and storing a Long where getInt() later reads would crash.
     * Returns false when the text is not a JSON object.
     */
    fun importJson(text: String): Boolean {
        val obj = try { org.json.JSONObject(text) } catch (_: Exception) { return false }
        val values = HashMap<String, Any?>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            values[k] = obj.opt(k)
        }
        importAll(values)
        reload()
        return true
    }

    fun importAll(values: Map<String, Any?>) {
        val existing = sp.all
        val e = sp.edit()
        for ((k, v) in values) {
            when (existing[k]) {
                is Int -> if (v is Number) e.putInt(k, v.toInt())
                is Long -> if (v is Number) e.putLong(k, v.toLong())
                is Float -> if (v is Number) e.putFloat(k, v.toFloat())
                is Boolean -> if (v is Boolean) e.putBoolean(k, v)
                is String -> if (v is String) e.putString(k, v)
                else -> when (v) {
                    is Boolean -> e.putBoolean(k, v)
                    is Int -> e.putInt(k, v)
                    is Long -> e.putLong(k, v)
                    is Float -> e.putFloat(k, v)
                    is Double -> e.putFloat(k, v.toFloat())
                    is String -> e.putString(k, v)
                }
            }
        }
        e.apply()
    }

    /** Re-read every field from storage (after a settings import). */
    fun reload() {
        themeMode = sp.getInt("themeMode", 2)
        accent = sp.getInt("accent", 0).coerceIn(0, accentSeeds.lastIndex)
        panelOpacity = sp.getFloat("panelOpacity", 0.97f)
        panelWidth = sp.getInt("panelWidth", 360)
        bubbleSize = sp.getInt("bubbleSize", 56)
        bubbleOpacity = sp.getFloat("bubbleOpacity", 0.95f)
        cornerRadius = sp.getInt("cornerRadius", 24)
        refreshMs = sp.getInt("refreshMs", 2000)
        defaultType = sp.getString("defaultType", "i32") ?: "i32"
        defaultRegion = sp.getString("defaultRegion", "game") ?: "game"
        haptics = sp.getBoolean("haptics", true)
        freezeMs = sp.getInt("freezeMs", 80)
        align = sp.getInt("align", 0)
        cap = sp.getInt("cap", 4000000)
        hexInput = sp.getBoolean("hexInput", false)
        fuzzyMode = sp.getInt("fuzzyMode", 0)
        paletteStyle = sp.getInt("paletteStyle", 0)
        pageScale = sp.getFloat("pageScale", 1.0f).coerceIn(0.70f, 1.15f)
        panelScale = sp.getFloat("panelScale", 1.0f).coerceIn(0.70f, 1.15f)
        colorSpec = sp.getInt("colorSpec", 0)
        darkStyle = sp.getInt("darkStyle", 0)
        panelHeightPct = sp.getInt("panelHeightPct", 94)
        showDragHandle = sp.getBoolean("showDragHandle", true)
        panelBorder = sp.getBoolean("panelBorder", true)
        bubbleShape = sp.getInt("bubbleShape", 0)
        bubbleBadge = sp.getBoolean("bubbleBadge", true)
        bubbleSnap = sp.getBoolean("bubbleSnap", false)
        startTab = sp.getInt("startTab", 0)
        rememberTab = sp.getBoolean("rememberTab", true)
        lastTab = sp.getInt("lastTab", 0)
        closeOnAttach = sp.getBoolean("closeOnAttach", false)
        panelX = sp.getInt("panelX", -1)
        panelY = sp.getInt("panelY", -1)
        autoReattach = sp.getBoolean("autoReattach", true)
        bubbleX = sp.getInt("bubbleX", 24)
        bubbleY = sp.getInt("bubbleY", 300)
        timeScale = clampTimeScale(sp.getFloat("timeScale", DEFAULT_TIME_SCALE))
    }

    fun savedRaw(): String = sp.getString("saved", "") ?: ""
    fun storeSavedRaw(s: String) { sp.edit().putString("saved", s).apply() }

    companion object {
        @Volatile private var instance: Prefs? = null
        fun get(ctx: Context): Prefs = instance ?: synchronized(this) {
            instance ?: Prefs(ctx.applicationContext).also { instance = it }
        }

        val accentNames = listOf(
            "COUI Blue", "Blue", "Green", "Purple", "Amber", "Orange", "Pink", "Teal",
            "Cyan", "Indigo", "Violet", "Red", "Lime", "Mint", "Brown", "Slate",
        )
        val accentSeeds: List<Color?> = listOf(
            null,
            Color(0xFF3482FF), Color(0xFF36D167), Color(0xFF7C4DFF), Color(0xFFFFB21D),
            Color(0xFFFF5722), Color(0xFFE91E63), Color(0xFF00BCD4),
            Color(0xFF00B0FF), Color(0xFF3D5AFE), Color(0xFFAA00FF), Color(0xFFFF1744),
            Color(0xFFAEEA00), Color(0xFF00E5A0), Color(0xFF8D6E63), Color(0xFF607D8B),
        )
        val paletteNames = listOf(
            "Tonal Spot", "Neutral", "Vibrant", "Expressive", "Rainbow",
            "Fruit Salad", "Monochrome", "Fidelity", "Content",
        )
        val darkStyleNames = listOf("Enhanced", "Medium", "Gentle")
        val bubbleShapeNames = listOf("Circle", "Squircle", "Rounded square")
        val startTabNames = listOf("Search", "Saved", "Script", "Quick")
        const val MIN_TIME_SCALE = 0.1f
        const val MAX_TIME_SCALE = 10.0f
        const val DEFAULT_TIME_SCALE = 2.0f
        const val TIME_SCALE_STEP = 0.5f
        val timeScalePresets = listOf(0.5f, 1.0f, 2.0f, 3.0f, 5.0f, 10.0f)

        fun clampTimeScale(v: Float): Float {
            if (!v.isFinite()) return DEFAULT_TIME_SCALE
            val clamped = v.coerceIn(MIN_TIME_SCALE, MAX_TIME_SCALE)
            return kotlin.math.round(clamped * 10f) / 10f
        }

        fun formatTimeScale(v: Float): String =
            String.format(java.util.Locale.US, "%.1f", clampTimeScale(v))
    }
}

/** Builds the COUI theme controller for the current customization. */
fun Prefs.themeController(): ThemeController {
    val seed = Prefs.accentSeeds.getOrNull(accent)
    val mode = when (themeMode) {
        1 -> if (seed == null) ColorSchemeMode.Light else ColorSchemeMode.MonetLight
        2 -> if (seed == null) ColorSchemeMode.Dark else ColorSchemeMode.MonetDark
        else -> if (seed == null) ColorSchemeMode.System else ColorSchemeMode.MonetSystem
    }
    return ThemeController(
        mode,
        keyColor = seed,
        colorSpec = ThemeColorSpec.Spec2025,
        paletteStyle = ThemePaletteStyle.entries.getOrElse(paletteStyle) { ThemePaletteStyle.TonalSpot },
        darkStyle = DarkStyle.Enhanced,
    )
}
