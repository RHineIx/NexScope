package dev.rhineix.nexscope

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController

/** Persisted customization, applied live to the app and the overlay. */
class Prefs private constructor(ctx: Context) {
    private val sp = ctx.getSharedPreferences("nexscope", Context.MODE_PRIVATE)

    var themeMode by mutableIntStateOf(sp.getInt("themeMode", 2)) // 0 system 1 light 2 dark
        private set
    var accent by mutableIntStateOf(sp.getInt("accent", 0)) // 0 = COUI blue, 1..7 Monet seeds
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

    fun updateThemeMode(v: Int) { themeMode = v; sp.edit().putInt("themeMode", v).apply() }
    fun updateAccent(v: Int) { accent = v; sp.edit().putInt("accent", v).apply() }
    fun updatePanelOpacity(v: Float) {
        panelOpacity = v.coerceIn(0.8f, 1f)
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

    fun savedRaw(): String = sp.getString("saved", "") ?: ""
    fun storeSavedRaw(s: String) { sp.edit().putString("saved", s).apply() }

    companion object {
        @Volatile private var instance: Prefs? = null
        fun get(ctx: Context): Prefs = instance ?: synchronized(this) {
            instance ?: Prefs(ctx.applicationContext).also { instance = it }
        }

        val accentNames = listOf("COUI Blue", "Blue", "Green", "Purple", "Amber", "Orange", "Pink", "Teal")
        val accentSeeds: List<Color?> = listOf(
            null,
            Color(0xFF3482FF), Color(0xFF36D167), Color(0xFF7C4DFF), Color(0xFFFFB21D),
            Color(0xFFFF5722), Color(0xFFE91E63), Color(0xFF00BCD4),
        )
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
    return ThemeController(mode, keyColor = seed)
}
