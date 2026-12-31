package dev.rhineix.nexscope

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic
import kotlinx.coroutines.delay

fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

fun copyText(ctx: Context, label: String, s: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, s))
    toast(ctx, "Copied $s")
}

/** Converts user input for the helper: hex toggle for integer types. */
fun normalizeValue(raw: String, type: String, hexInput: Boolean): String {
    val v = raw.trim()
    if (!hexInput || type.startsWith("f")) return v
    if (v.startsWith("0x") || v.startsWith("0X")) return v
    val neg = v.startsWith("-")
    val digits = if (neg) v.drop(1) else v
    val parsed = digits.toLongOrNull(16) ?: return v
    return (if (neg) -parsed else parsed).toString()
}

/**
 * Compact sizing scale for the whole app + overlay. COUI defaults are large
 * (Button min 132x44dp, TextButton the same), which looked oversized in the
 * floating panel; these wrappers use COUI's own small-tier metrics instead:
 * buttons 40dp high (34dp small), no forced min width, 14sp labels.
 */
@Composable
fun NexButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    small: Boolean = false,
    text: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    enabled: Boolean = true,
    content: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
) {
    Button(
        onClick = { if (enabled) onClick() },
        modifier = if (enabled) modifier
            else modifier.then(Modifier.alpha(0.45f)),
        minWidth = 0.dp,
        minHeight = if (small) 34.dp else 40.dp,
        colors = if (primary) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors(),
        insideMargin = androidx.compose.foundation.layout.PaddingValues(
            horizontal = if (small) 12.dp else 16.dp, vertical = 4.dp,
        ),
    ) {
        if (text != null) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, style = ButtonDefaults.textStyleSmall(), maxLines = 1)
        } else {
            content?.invoke(this)
        }
    }
}

@Composable
fun NexTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    enabled: Boolean = true,
) {
    TextButton(
        text = text,
        onClick = { if (enabled) onClick() },
        modifier = if (enabled) modifier else modifier.then(Modifier.alpha(0.45f)),
        minWidth = 0.dp,
        minHeight = if (small) 34.dp else 40.dp,
        insideMargin = androidx.compose.foundation.layout.PaddingValues(
            horizontal = if (small) 12.dp else 16.dp, vertical = 4.dp,
        ),
        textStyle = ButtonDefaults.textStyleSmall(),
    )
}

/** Compact chip: 30dp high, 44dp min width (COUI defaults 32/52). */
@Composable
fun NexChip(selected: Boolean, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Chip(
        selected = selected,
        onClick = { if (enabled) onClick() },
        label = label,
        minWidth = 44.dp,
        minHeight = 34.dp,
        insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
    )
}

/** Wrapping chip row: every chip fully visible, no clipped horizontal scroll. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
fun ChipRow(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    ChipFlow {
        options.forEach { opt ->
            NexChip(selected = opt == selected, label = opt) { onSelect(opt) }
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Row(
        Modifier.padding(top = 14.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 3.dp, height = 14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(COUITheme.colorScheme.primary)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text,
            style = COUITheme.textStyles.bodyS.copy(
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
            ),
            color = COUITheme.colorScheme.labelPrimary,
        )
    }
}

private val searchModes = listOf(
    "exact" to "Exact", "unknown" to "Unknown", "encrypted" to "Encrypted",
    "range" to "Range", "fuzzy" to "Fuzzy", "xor" to "XOR key",
    "xorauto" to "XOR auto", "group" to "Group", "aob" to "AoB", "text" to "Text",
)

/**
 * The full search surface shared by the main app and the floating panel.
 * v2.1 layout: controls collapse into one summary row, value/Search/refine
 * stay sticky, and the results list takes ALL remaining space. Tapping
 * anywhere outside the text field dismisses the keyboard.
 */
@Composable
fun SearchPanel(actions: Actions, prefs: Prefs, compact: Boolean, modifier: Modifier = Modifier, fillResults: Boolean = true) {
    val ctx = LocalContext.current
    val haptic = rememberCouiHaptic()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val mode = Session.searchMode
    var inspectorTab by remember { mutableStateOf(0) } // 0=Edit, 1=Watch, 2=Pointers
    var value by remember { mutableStateOf("") }
    var extra by remember { mutableStateOf("") }
    var editValue by remember { mutableStateOf("") }
    var controlsOpen by remember { mutableStateOf(false) }
    var freezeWarnAddr by remember { mutableStateOf<String?>(null) }
    var hexText by remember(Session.selected?.addr) { mutableStateOf<String?>(null) }
    // Optional saved-item name, prefilled with the existing label or the game.
    var saveName by remember(Session.selected?.addr) {
        mutableStateOf(
            Session.saved.firstOrNull { it.addr == Session.selected?.addr }?.label
                ?.ifBlank { null } ?: Session.procName
        )
    }
    var pointerText by remember { mutableStateOf<String?>(null) }
    var chainRows by remember { mutableStateOf<List<List<String>>>(emptyList()) }
    var chainDepth by remember { mutableStateOf(3) }
    val listState = rememberLazyListState()

    fun buzz() { if (prefs.haptics) haptic(CouiHapticEffect.Switch) }
    fun dismissKeyboard() { focusManager.clearFocus() }

    LaunchedEffect(Session.selected?.addr) {
        Session.selected?.let { editValue = it.value }
    }
    // Live-refresh result values while the panel is open.
    LaunchedEffect(prefs.refreshMs, Session.pid) {
        while (true) {
            delay(prefs.refreshMs.toLong().coerceAtLeast(250L))
            if (Session.pid >= 0 && Session.results.isNotEmpty()) actions.loadResults(silent = true)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
        ) { dismissKeyboard() },
        contentPadding = PaddingValues(bottom = 10.dp),
    ) {
        item(key = "search_controls") {
        Column(Modifier.fillMaxWidth()) {
        // Collapsed controls summary: "i32 · game · Exact" — tap to expand.
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(COUITheme.colorScheme.primary.copy(alpha = 0.10f))
                .border(1.dp, COUITheme.colorScheme.primary.copy(alpha = 0.16f),
                    RoundedCornerShape(16.dp))
                .clickable { controlsOpen = !controlsOpen; buzz() }
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                TablerIcons.Search, contentDescription = null,
                tint = COUITheme.colorScheme.primary, modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "${Session.type} · ${Session.region} · " +
                    (searchModes.firstOrNull { it.first == mode }?.second ?: mode),
                style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (controlsOpen) "Hide" else "Options",
                style = COUITheme.textStyles.bodyS.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                ),
                color = COUITheme.colorScheme.primary,
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                if (controlsOpen) TablerIcons.ChevronUp else TablerIcons.ChevronDown,
                contentDescription = null,
                tint = COUITheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
        }
        if (controlsOpen) {
            Spacer(Modifier.height(8.dp))
            Text("Type", style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelSecondary)
            Spacer(Modifier.height(4.dp))
            ChipRow(Session.types, Session.type) { Session.type = it; buzz() }
            Spacer(Modifier.height(8.dp))
            Text("Region", style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelSecondary)
            Spacer(Modifier.height(4.dp))
            ChipRow(Session.regions, Session.region) { Session.region = it; buzz() }
            Spacer(Modifier.height(8.dp))
            Text("Search mode", style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelSecondary)
            Spacer(Modifier.height(4.dp))
            ChipFlow {
                searchModes.forEach { (id, label) ->
                    NexChip(selected = mode == id, label = label) { Session.searchMode = id; buzz() }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        NexField(
            value = value,
            onValueChange = { v ->
                value = v
                if (v.contains('.') && !Session.type.startsWith("f") &&
                    mode !in listOf("aob", "text", "group")
                ) {
                    Session.type = "f32"
                    Session.status = "Decimal value — switched type to f32"
                }
            },
            label = when (mode) {
                "group" -> "Values, comma separated"
                "aob" -> "Hex pattern, ?? = wildcard"
                "text" -> "Text"
                "range" -> "From"
                "exact" -> "Value — or paste an address 0x…"
                else -> if (prefs.hexInput) "Value (hex)" else "Value"
            },
            keyboardType = if (mode in listOf("aob", "text", "group") ||
                value.trim().startsWith("0x") || value.trim().startsWith("0X")
            ) KeyboardType.Text else KeyboardType.Number,
            modifier = Modifier.fillMaxWidth(),
        )
        val extraLabel = when (mode) {
            "range" -> "To"
            "xor" -> "XOR key (0x… or decimal)"
            "fuzzy" -> if (prefs.fuzzyMode == 2) "Tolerance ±" else null
            else -> null
        }
        if (extraLabel != null) {
            Spacer(Modifier.height(8.dp))
            NexField(
                value = extra,
                onValueChange = { extra = it },
                label = extraLabel,
                keyboardType = KeyboardType.Number,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        // Address pasted into the value field (Exact mode only, so the hex
        // value toggle never conflicts): go to it instead of value-searching.
        val addressInput = if (mode == "exact") parseAddressInput(value) else null
        fun doSearch() {
            buzz(); dismissKeyboard()
            if (addressInput != null) {
                actions.goToAddress(addressInput, Session.type)
                return
            }
            val v = normalizeValue(value, Session.type, prefs.hexInput)
            val ex = when (mode) {
                "fuzzy" -> when (prefs.fuzzyMode) {
                    1 -> ((v.toDoubleOrNull() ?: 0.0) * 0.01).toString()
                    2 -> extra.ifBlank { "0.5" }
                    else -> "0.5"
                }
                "range" -> normalizeValue(extra, Session.type, prefs.hexInput)
                else -> extra
            }
            actions.search(mode, v, ex)
        }
        if (mode == "exact" && addressInput != null) {
            Spacer(Modifier.height(6.dp))
            ChipFlow {
                NexChip(selected = true,
                    label = "Go to 0x$addressInput") { doSearch() }
            }
        }
        // Type guidance: small counts (Moves, coins) are almost never i64/f64.
        val smallInt = value.trim().toLongOrNull()?.let { kotlin.math.abs(it) < 1_000_000L } == true
        if ((Session.type == "i64" || Session.type == "f64") && smallInt &&
            mode in listOf("exact", "fuzzy", "xor", "xorauto", "encrypted", "range")
        ) {
            Spacer(Modifier.height(8.dp))
            ChipFlow {
                NexChip(selected = false,
                    label = "Counts are usually i32 — switch to i32 & search") {
                    Session.type = "i32"; doSearch()
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NexButton(
                onClick = { doSearch() },
                primary = true,
                enabled = !Session.busy,
                modifier = Modifier.weight(1f),
                text = if (addressInput != null) "Go to address" else "Search",
                icon = TablerIcons.Search,
            )
            NexTextButton(
                text = "Unknown",
                enabled = !Session.busy,
                onClick = { buzz(); dismissKeyboard(); actions.search("unknown", "") },
                modifier = Modifier.weight(1f),
            )
            if (Session.busy) {
                NexButton(
                    onClick = { buzz(); actions.cancel() },
                    modifier = Modifier.weight(1f),
                    text = "Cancel",
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(COUITheme.colorScheme.container12)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                TablerIcons.InfoCircle, contentDescription = null,
                tint = COUITheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                Session.status,
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelPrimary,
                modifier = Modifier.weight(1f),
            )
            if (Session.busy) {
                Text(
                    "Working…",
                    style = COUITheme.textStyles.bodyXS.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                    ),
                    color = COUITheme.colorScheme.primary,
                )
            }
        }
        // Clean grouped Refine card — shown only when candidates exist.
        if (Session.count > 0) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(COUITheme.colorScheme.container12)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NexButton(
                    onClick = {
                        buzz(); dismissKeyboard()
                        actions.refine("exact", normalizeValue(value, Session.scanType, prefs.hexInput))
                    },
                    primary = true, small = true, enabled = !Session.busy,
                    modifier = Modifier.fillMaxWidth(),
                    text = "Refine = ${value.ifBlank { Session.matchValue ?: "value" }}",
                    icon = TablerIcons.Filter,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "changed" to "≠ Chg",
                        "unchanged" to "= Same",
                        "increased" to "↑ Inc",
                        "decreased" to "↓ Dec",
                    ).forEach { (id, label) ->
                        Box(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(COUITheme.colorScheme.primary.copy(alpha = 0.10f))
                                .clickable(enabled = !Session.busy) {
                                    buzz(); dismissKeyboard()
                                    actions.refine(id, normalizeValue(value, Session.scanType, prefs.hexInput))
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                style = COUITheme.textStyles.bodyXS.copy(
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                ),
                                color = COUITheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        if (Session.count > 1 && !Session.addressMode) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NexButton(
                    text = "Write all (${Session.count})",
                    icon = TablerIcons.Edit,
                    small = true, enabled = !Session.busy && value.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = { buzz(); dismissKeyboard(); actions.batchWrite(
                        normalizeValue(value, Session.scanType, prefs.hexInput), false) },
                )
                NexButton(
                    text = "Freeze all",
                    icon = TablerIcons.Lock,
                    small = true, enabled = !Session.busy && value.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = { buzz(); dismissKeyboard(); actions.batchWrite(
                        normalizeValue(value, Session.scanType, prefs.hexInput), true) },
                )
            }
        }
        }
        }
        if (Session.results.isNotEmpty() || !compact) {
            if (Session.count > 0) {
                item(key = "results_header") {
                    Column(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            buildString {
                                append("${Session.count} results")
                                if (Session.matchValue != null && Session.matchingCount >= 0)
                                    append(" · ${Session.matchingCount} still = ${Session.matchValue}")
                                if (Session.unreadableCount > 0)
                                    append(" · ${Session.unreadableCount} unreadable")
                                if (Session.count > Session.results.size)
                                    append(" · showing first ${Session.results.size}")
                            },
                            style = COUITheme.textStyles.bodyS,
                            color = COUITheme.colorScheme.labelSecondary,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                }
            } else {
                item(key = "results_spacer") { Spacer(Modifier.height(8.dp)) }
            }
            items(Session.results, key = { "res_${it.addr}" }) { row ->
                val isSel = Session.selected?.addr == row.addr
                val frozen = row.addr in Session.frozen
                val matching = Session.matchValue != null && row.value == Session.matchValue
                Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Box(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            when {
                                isSel -> COUITheme.colorScheme.primary.copy(alpha = 0.20f)
                                matching -> COUITheme.colorScheme.primary.copy(alpha = 0.10f)
                                else -> COUITheme.colorScheme.container12
                            }
                        )
                        .then(
                            if (isSel) Modifier.border(
                                1.5.dp, COUITheme.colorScheme.primary,
                                RoundedCornerShape(16.dp),
                            ) else Modifier
                        )
                        .clickable(enabled = row.value != "unreadable") { buzz(); Session.selected = if (isSel) null else row }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (frozen) {
                            Box(
                                Modifier.size(26.dp).clip(CircleShape)
                                    .background(COUITheme.colorScheme.orange.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    TablerIcons.Lock, contentDescription = "Frozen",
                                    tint = COUITheme.colorScheme.orange,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                row.value,
                                style = COUITheme.textStyles.bodyM.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                ),
                                color = when {
                                    matching -> COUITheme.colorScheme.primary
                                    row.value == "unreadable" ->
                                        COUITheme.colorScheme.labelSecondary
                                    else -> COUITheme.colorScheme.labelPrimary
                                },
                                maxLines = 1,
                            )
                            Text(
                                "0x${row.addr}",
                                style = COUITheme.textStyles.bodyXS.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = COUITheme.colorScheme.labelSecondary,
                                maxLines = 1,
                            )
                        }
                        val regionLabel = row.region.substringAfterLast('/') +
                            if (row.key != "0") " · XOR" else ""
                        if (regionLabel.isNotBlank()) {
                            Text(
                                regionLabel,
                                style = COUITheme.textStyles.bodyXS,
                                color = COUITheme.colorScheme.labelSecondary,
                                maxLines = 1,
                                modifier = Modifier.clip(CircleShape)
                                    .background(COUITheme.colorScheme.container12)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                if (isSel) {
                Column(
                    Modifier.fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(COUITheme.colorScheme.container12)
                        .border(1.dp, COUITheme.colorScheme.primary.copy(alpha = 0.20f),
                            RoundedCornerShape(20.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Inspector header: address + live value + close
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "0x${row.addr}" + if (row.key != "0") " · XOR" else "",
                                style = COUITheme.textStyles.bodyS.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                ),
                                color = COUITheme.colorScheme.labelPrimary,
                                maxLines = 1,
                            )
                            Text(
                                "Value: ${row.value} (${Session.scanType})",
                                style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace),
                                color = COUITheme.colorScheme.labelSecondary,
                                maxLines = 1,
                            )
                        }
                        Box(
                            Modifier.size(28.dp)
                                .clip(CircleShape)
                                .background(COUITheme.colorScheme.container12)
                                .clickable { buzz(); Session.selected = null },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                TablerIcons.X,
                                contentDescription = "Close",
                                tint = COUITheme.colorScheme.labelSecondary,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }

                    // 3-tab segmented action bar: Edit | Watch | Pointers
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(COUITheme.colorScheme.container12)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            Triple(0, "Edit", TablerIcons.Edit),
                            Triple(1, "Watch" + if (Session.watchRows.isNotEmpty()) " (${Session.watchRows.size})" else "", TablerIcons.Eye),
                            Triple(2, "Pointers", TablerIcons.Link),
                        ).forEach { (idx, label, ic) ->
                            val active = inspectorTab == idx
                            Row(
                                Modifier.weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(
                                        if (active) COUITheme.colorScheme.primary
                                        else Color.Transparent
                                    )
                                    .clickable { buzz(); inspectorTab = idx }
                                    .padding(vertical = 7.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    ic,
                                    contentDescription = null,
                                    tint = if (active) Color.White else COUITheme.colorScheme.labelSecondary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    label,
                                    style = COUITheme.textStyles.bodyXS.copy(
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                    ),
                                    color = if (active) Color.White else COUITheme.colorScheme.labelSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    when (inspectorTab) {
                        0 -> {
                            // TAB 0: Edit / Freeze / Save / Quick tools
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                NexField(
                                    value = editValue,
                                    onValueChange = { editValue = it },
                                    label = "New value",
                                    keyboardType = KeyboardType.Number,
                                    modifier = Modifier.weight(1f),
                                )
                                NexButton(
                                    onClick = {
                                        buzz(); dismissKeyboard()
                                        actions.write(
                                            row.addr, Session.scanType,
                                            normalizeValue(editValue, Session.scanType, prefs.hexInput),
                                            row.key, undoOriginal = row.value,
                                        )
                                    },
                                    primary = true,
                                    small = true,
                                    text = "Write",
                                )
                                val frozen = row.addr in Session.frozen
                                val verified = Session.count <= 1 || Session.testAddr == row.addr
                                NexTextButton(
                                    small = true,
                                    text = when {
                                        frozen -> "Frozen"
                                        !verified && freezeWarnAddr == row.addr -> "Confirm?"
                                        else -> "Freeze"
                                    },
                                    onClick = {
                                        buzz(); dismissKeyboard()
                                        when {
                                            frozen -> actions.unfreeze(row.addr)
                                            !verified && freezeWarnAddr != row.addr -> {
                                                freezeWarnAddr = row.addr
                                                Session.status = "Not test-verified — tap Test +5 first, or tap Confirm? to freeze anyway."
                                            }
                                            else -> {
                                                freezeWarnAddr = null
                                                actions.write(
                                                    row.addr, Session.scanType,
                                                    normalizeValue(editValue, Session.scanType, prefs.hexInput),
                                                    row.key, freeze = true, undoOriginal = row.value,
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                NexField(
                                    value = saveName,
                                    onValueChange = { saveName = it },
                                    label = "Label (optional)",
                                    modifier = Modifier.weight(1f),
                                )
                                NexButton(
                                    text = "Save",
                                    small = true,
                                    onClick = {
                                        val modParts = row.moduleRef.substringBeforeLast("+0x", "")
                                            .takeIf { it.isNotEmpty() }
                                        val entry = SavedEntry(
                                            row.addr, Session.scanType, row.value,
                                            Session.procName, row.key, saveName.trim(),
                                            pkg = Session.procPkg,
                                            module = modParts ?: "",
                                            moduleOffset = if (modParts != null)
                                                row.moduleRef.substringAfterLast("+0x") else "",
                                        )
                                        val idx = Session.saved.indexOfFirst {
                                            it.addr == row.addr && it.type == Session.scanType
                                        }
                                        if (idx >= 0) Session.saved[idx] = entry else Session.saved.add(entry)
                                        Session.storeSaved(prefs)
                                        toast(ctx, "Saved ${saveName.trim().ifBlank { "0x${row.addr}" }}")
                                    },
                                )
                            }
                            ChipFlow {
                                if (Session.count > 1) {
                                    NexChip(selected = false, label = "Test +5") {
                                        buzz(); dismissKeyboard(); actions.testWrite(row)
                                    }
                                    if (Session.testAddr == row.addr && Session.testOriginal != null) {
                                        NexChip(selected = true, label = "Restore ${Session.testOriginal}") {
                                            buzz(); dismissKeyboard(); actions.restoreTest(row)
                                        }
                                    }
                                }
                                NexChip(selected = false, label = "Copy addr") { copyText(ctx, "addr", "0x${row.addr}") }
                                NexChip(selected = false, label = "Copy val") { copyText(ctx, "value", row.value) }
                                NexChip(selected = hexText != null, label = if (hexText == null) "Hex" else "Hide hex") {
                                    if (hexText != null) hexText = null
                                    else actions.dump(row.addr) { hexText = it ?: "Unreadable" }
                                }
                                if (Session.undoStack.isNotEmpty()) {
                                    NexChip(selected = false, label = "Undo (${Session.undoStack.size})") {
                                        buzz(); actions.undoWrite()
                                    }
                                }
                            }
                            hexText?.let { hex ->
                                Text(
                                    hex,
                                    style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace),
                                    color = COUITheme.colorScheme.labelSecondary,
                                )
                            }
                        }

                        1 -> {
                            // TAB 1: ARM64 Hardware Watchpoint & 1-tap NOP / Restore
                            NexButton(
                                onClick = {
                                    buzz()
                                    actions.watchWrites(row.addr, 6) { }
                                },
                                primary = true,
                                small = true,
                                enabled = !Session.busy,
                                modifier = Modifier.fillMaxWidth(),
                                text = "Who writes to 0x${row.addr} (6s)",
                                icon = TablerIcons.Eye,
                            )
                            if (Session.watchRows.isEmpty()) {
                                Text(
                                    "Tap above, minimize the panel, and trigger the change in game within 6s.",
                                    style = COUITheme.textStyles.bodyXS,
                                    color = COUITheme.colorScheme.labelSecondary,
                                )
                            } else {
                                Session.watchRows.forEach { w ->
                                    val isPatched = w.pc in Session.patchedCode
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (isPatched) COUITheme.colorScheme.orange.copy(alpha = 0.14f)
                                                else COUITheme.colorScheme.primary.copy(alpha = 0.08f)
                                            )
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                (w.modRef.substringAfterLast('/').ifEmpty { "0x${w.pc}" }) + " · ×${w.count}",
                                                style = COUITheme.textStyles.bodyXS.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                                ),
                                                color = if (isPatched) COUITheme.colorScheme.orange else COUITheme.colorScheme.labelPrimary,
                                                maxLines = 1,
                                            )
                                            Text(
                                                "0x${w.pc} · ${w.insn}",
                                                style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace),
                                                color = COUITheme.colorScheme.labelSecondary,
                                                maxLines = 1,
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        if (isPatched) {
                                            NexTextButton(
                                                text = "Restore",
                                                small = true,
                                                enabled = !Session.busy,
                                                onClick = { buzz(); actions.codeRestore(w.pc) },
                                            )
                                        } else {
                                            NexButton(
                                                text = "NOP",
                                                icon = TablerIcons.Bolt,
                                                primary = true,
                                                small = true,
                                                enabled = !Session.busy,
                                                onClick = { buzz(); actions.codePatchNop(w.pc) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        2 -> {
                            // TAB 2: Pointer scan & Chain scan
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NexButton(
                                    text = "Pointer",
                                    small = true,
                                    modifier = Modifier.weight(1f),
                                    enabled = !Session.busy,
                                    onClick = {
                                        buzz()
                                        actions.pointerScan(row.addr) { lines ->
                                            pointerText = lines.take(60).joinToString("\n")
                                                .ifEmpty { "No pointer candidates" }
                                        }
                                    },
                                )
                                NexButton(
                                    text = "Chain (D$chainDepth)",
                                    primary = true,
                                    small = true,
                                    modifier = Modifier.weight(1f),
                                    enabled = !Session.busy,
                                    onClick = {
                                        buzz()
                                        actions.ptrChainScan(row.addr, chainDepth) { rows ->
                                            chainRows = rows
                                            pointerText = if (rows.isEmpty()) "No pointer chains found" else null
                                        }
                                    },
                                )
                            }
                            ChipFlow {
                                listOf(2, 3, 4).forEach { d ->
                                    NexChip(selected = chainDepth == d, label = "Depth $d") { buzz(); chainDepth = d }
                                }
                            }
                            chainRows.take(20).forEach { crow ->
                                val addr = crow.getOrElse(0) { "" }
                                val offs = crow.getOrElse(1) { "" }
                                val modRef = crow.getOrElse(3) { "" }
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(COUITheme.colorScheme.primary.copy(alpha = 0.08f))
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            (if (modRef.isNotEmpty()) modRef.substringAfterLast('/') else "0x$addr") +
                                                " → " + offs.split(",").joinToString(" → ") { "+0x$it" },
                                            style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace),
                                            color = COUITheme.colorScheme.labelPrimary,
                                            maxLines = 2,
                                        )
                                        Text(
                                            crow.getOrElse(2) { "" },
                                            style = COUITheme.textStyles.bodyXS,
                                            color = COUITheme.colorScheme.labelSecondary,
                                            maxLines = 1,
                                        )
                                    }
                                    if (modRef.isNotEmpty()) {
                                        NexTextButton(text = "Save", small = true, onClick = {
                                            val cut = modRef.lastIndexOf("+0x")
                                            val module = modRef.substring(0, cut)
                                            val modOff = modRef.substring(cut + 3)
                                            Session.saved.add(
                                                SavedEntry(
                                                    addr = row.addr, type = Session.scanType,
                                                    value = row.value, proc = Session.procName,
                                                    key = row.key,
                                                    label = "Chain ${module.substringAfterLast('/')}",
                                                    pkg = Session.procPkg, module = module,
                                                    moduleOffset = modOff, chain = offs,
                                                )
                                            )
                                            Session.storeSaved(prefs)
                                            Session.status = "Pointer chain saved — it re-resolves after restart"
                                        })
                                    }
                                }
                            }
                            pointerText?.let { txt ->
                                Text(
                                    txt,
                                    style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace),
                                    color = COUITheme.colorScheme.labelSecondary,
                                )
                                NexTextButton(text = "Copy results", small = true, onClick = { copyText(ctx, "pointers", txt) })
                            }
                        }
                    }
                }
                }
                }
            }
        }
    }
}

@Composable
fun ResultsList(actions: Actions, prefs: Prefs, compact: Boolean, modifier: Modifier = Modifier, fill: Boolean = true) {
    val ctx = LocalContext.current
    var pointerText by remember { mutableStateOf<String?>(null) }
    var chainRows by remember { mutableStateOf<List<List<String>>>(emptyList()) }
    var chainDepth by remember { mutableStateOf(3) }
    Column(modifier) {
        if (Session.count > 0) {
            Text(
                buildString {
                    append("${Session.count} results")
                    if (Session.matchValue != null && Session.matchingCount >= 0)
                        append(" · ${Session.matchingCount} still = ${Session.matchValue}")
                    if (Session.unreadableCount > 0)
                        append(" · ${Session.unreadableCount} unreadable")
                    if (Session.count > Session.results.size)
                        append(" · showing first ${Session.results.size}")
                },
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelSecondary,
            )
            Spacer(Modifier.height(6.dp))
        }
        LazyColumn(
            if (fill) Modifier.fillMaxWidth().weight(1f)
            else Modifier.fillMaxWidth().heightIn(max = 280.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(Session.results, key = { it.addr }) { row ->
                val isSel = Session.selected?.addr == row.addr
                val frozen = row.addr in Session.frozen
                val matching = Session.matchValue != null && row.value == Session.matchValue
                Box(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            when {
                                isSel -> COUITheme.colorScheme.primary.copy(alpha = 0.20f)
                                matching -> COUITheme.colorScheme.primary.copy(alpha = 0.10f)
                                else -> COUITheme.colorScheme.container12
                            }
                        )
                        .then(
                            if (isSel) Modifier.border(
                                1.5.dp, COUITheme.colorScheme.primary,
                                RoundedCornerShape(16.dp),
                            ) else Modifier
                        )
                        .clickable(enabled = row.value != "unreadable") { Session.selected = row }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (frozen) {
                            Box(
                                Modifier.size(26.dp).clip(CircleShape)
                                    .background(COUITheme.colorScheme.orange.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    TablerIcons.Lock, contentDescription = "Frozen",
                                    tint = COUITheme.colorScheme.orange,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                row.value,
                                style = COUITheme.textStyles.bodyM.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                ),
                                color = when {
                                    matching -> COUITheme.colorScheme.primary
                                    row.value == "unreadable" ->
                                        COUITheme.colorScheme.labelSecondary
                                    else -> COUITheme.colorScheme.labelPrimary
                                },
                                maxLines = 1,
                            )
                            Text(
                                "0x${row.addr}",
                                style = COUITheme.textStyles.bodyXS.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = COUITheme.colorScheme.labelSecondary,
                                maxLines = 1,
                            )
                        }
                        val regionLabel = row.region.substringAfterLast('/') +
                            if (row.key != "0") " · XOR" else ""
                        if (regionLabel.isNotBlank()) {
                            Text(
                                regionLabel,
                                style = COUITheme.textStyles.bodyXS,
                                color = COUITheme.colorScheme.labelSecondary,
                                maxLines = 1,
                                modifier = Modifier.clip(CircleShape)
                                    .background(COUITheme.colorScheme.container12)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
        if (Session.selected != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NexTextButton(text = "Pointer scan", small = true, onClick = {
                    actions.pointerScan(Session.selected!!.addr) { lines ->
                        pointerText = lines.take(60).joinToString("\n")
                            .ifEmpty { "No pointer candidates" }
                    }
                })
                NexTextButton(text = "Chain scan", small = true, onClick = {
                    actions.ptrChainScan(Session.selected!!.addr, chainDepth) { rows ->
                        chainRows = rows
                        pointerText = if (rows.isEmpty()) "No pointer chains found" else null
                    }
                })
                listOf(2, 3, 4).forEach { d ->
                    NexChip(selected = chainDepth == d, label = "D$d") { chainDepth = d }
                }
            }
        }
        chainRows.take(30).forEach { row ->
            val addr = row.getOrElse(0) { "" }
            val offs = row.getOrElse(1) { "" }
            val modRef = row.getOrElse(3) { "" }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(COUITheme.colorScheme.container12)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        (if (modRef.isNotEmpty()) modRef.substringAfterLast('/')
                         else "0x$addr") + " → " +
                            offs.split(",").joinToString(" → ") { "+0x$it" },
                        style = COUITheme.textStyles.bodyXS.copy(
                            fontFamily = FontFamily.Monospace),
                        color = COUITheme.colorScheme.labelPrimary, maxLines = 2,
                    )
                    Text(
                        row.getOrElse(2) { "" },
                        style = COUITheme.textStyles.bodyXS,
                        color = COUITheme.colorScheme.labelSecondary, maxLines = 1,
                    )
                }
                if (modRef.isNotEmpty()) {
                    NexTextButton(text = "Save chain", small = true, onClick = {
                        val cut = modRef.lastIndexOf("+0x")
                        val module = modRef.substring(0, cut)
                        val modOff = modRef.substring(cut + 3)
                        val sel = Session.selected
                        Session.saved.add(
                            SavedEntry(
                                addr = sel?.addr ?: addr, type = Session.scanType,
                                value = sel?.value ?: "", proc = Session.procName,
                                key = sel?.key ?: "0",
                                label = "Chain ${module.substringAfterLast('/')}",
                                pkg = Session.procPkg, module = module,
                                moduleOffset = modOff, chain = offs,
                            )
                        )
                        Session.storeSaved(prefs)
                        Session.status = "Pointer chain saved — it re-resolves after restart"
                    })
                }
            }
        }
        pointerText?.let { txt ->
            Text(
                txt,
                style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace),
                color = COUITheme.colorScheme.labelSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
            NexTextButton(text = "Copy pointer results", small = true, onClick = { copyText(ctx, "pointers", txt) })
        }
    }
}

/**
 * Saved addresses with editable labels. Adding happens from Search (Save on a
 * result, incl. a go-to-address row) — there is deliberately no second
 * add-by-address entry here.
 */
@Composable
fun SavedList(actions: Actions, prefs: Prefs) {
    val ctx = LocalContext.current
    var filter by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    var importOpen by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf<String?>(null) }
    var editName by remember { mutableStateOf("") }
    // Live values for entries belonging to the attached process. Entries
    // with a module+offset reference re-resolve to the current address
    // first, so they keep working after the game restarts.
    val live = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    val resolved = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    LaunchedEffect(Session.pid, Session.saved.size) {
        resolved.clear()
        if (Session.pid >= 0) {
            Session.saved.toList().filter { it.matchesCurrent() }.forEach { e ->
                actions.resolveChain(e) { addr ->
                    if (addr != null) resolved["${e.addr}|${e.type}"] = addr
                }
            }
        }
    }
    LaunchedEffect(Session.pid, Session.saved.size, prefs.refreshMs) {
        while (true) {
            if (Session.pid >= 0) {
                Session.saved.toList()
                    .filter { it.matchesCurrent() }
                    .forEach { e ->
                        val addr = resolved["${e.addr}|${e.type}"] ?: e.addr
                        actions.read(addr, e.type) { v ->
                            if (v != null) live["${e.addr}|${e.type}"] = v
                        }
                    }
            }
            delay(prefs.refreshMs.toLong().coerceAtLeast(500L))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (Session.saved.isNotEmpty()) {
            NexField(
                value = filter, onValueChange = { filter = it },
                label = "Filter by name, address or game",
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val shown = Session.saved.toList().filter { e ->
            filter.isBlank() || e.label.contains(filter, true) ||
                e.addr.contains(filter.removePrefix("0x"), true) ||
                e.proc.contains(filter, true)
        }
        if (Session.saved.isEmpty()) {
            Text(
                "No saved addresses yet. Find a value in Search, tap it, name it and tap Save. " +
                    "To open a known address, paste it into the Search field.",
                style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelSecondary,
            )
        } else if (shown.isEmpty()) {
            Text(
                "Nothing matches “$filter”.",
                style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelSecondary,
            )
        }
        shown.forEach { e ->
            val key = "${e.addr}|${e.type}"
            val liveValue = live[key]
            val effAddr = resolved[key] ?: e.addr
            Box(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(COUITheme.colorScheme.container12)
                    .then(
                        if (e.matchesCurrent() && Session.pid >= 0) Modifier.border(
                            1.dp, COUITheme.colorScheme.primary.copy(alpha = 0.35f),
                            RoundedCornerShape(18.dp),
                        ) else Modifier
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            TablerIcons.Bookmark, contentDescription = null,
                            tint = COUITheme.colorScheme.primary, modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            e.label.ifBlank { "0x${e.addr}" },
                            style = COUITheme.textStyles.bodyM.copy(
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                            ),
                            color = COUITheme.colorScheme.labelPrimary,
                            maxLines = 1,
                            modifier = Modifier.weight(1f).clickable {
                                editingKey = key; editName = e.label
                            },
                        )
                        if (effAddr in Session.frozen) {
                            Icon(
                                TablerIcons.Lock, contentDescription = "Frozen",
                                tint = COUITheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Text(
                        "0x$effAddr · ${e.type} = ${liveValue ?: e.value}" +
                            (if (e.module.isNotEmpty())
                                " · ${e.module.substringAfterLast('/')}+0x${e.moduleOffset}"
                             else "") +
                            (if (liveValue != null && liveValue != e.value) " · saved ${e.value}" else "") +
                            " · ${e.proc}" + if (e.key != "0") " · XOR 0x${e.key}" else "",
                        style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace),
                        color = COUITheme.colorScheme.labelSecondary,
                        maxLines = 1,
                    )
                    if (editingKey == key) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NexField(
                                value = editName, onValueChange = { editName = it },
                                label = "Name",
                                modifier = Modifier.weight(1f),
                            )
                            NexButton(text = "Rename", small = true, primary = true, onClick = {
                                val idx = Session.saved.indexOf(e)
                                if (idx >= 0) {
                                    Session.saved[idx] = e.copy(label = editName.trim())
                                    Session.storeSaved(prefs)
                                }
                                editingKey = null
                            })
                            NexTextButton(text = "Cancel", small = true,
                                onClick = { editingKey = null })
                        }
                    }
                    ChipFlow {
                        NexTextButton(text = "Write", small = true, onClick = {
                            if (Session.pid < 0) toast(ctx, "Select a process first")
                            else actions.write(effAddr, e.type, e.value, e.key,
                                undoOriginal = liveValue)
                        })
                        val frozen = effAddr in Session.frozen
                        NexTextButton(text = if (frozen) "Unfreeze" else "Freeze", small = true, onClick = {
                            if (Session.pid < 0) toast(ctx, "Select a process first")
                            else if (frozen) actions.unfreeze(effAddr)
                            else actions.write(effAddr, e.type, e.value, e.key,
                                freeze = true, undoOriginal = liveValue)
                        })
                        NexTextButton(text = "Rename", small = true, onClick = {
                            editingKey = key; editName = e.label
                        })
                        NexTextButton(text = "Copy", small = true,
                            onClick = { copyText(ctx, "addr", "0x$effAddr") })
                        NexTextButton(text = "Delete", small = true, onClick = {
                            Session.saved.remove(e)
                            Session.storeSaved(prefs)
                        })
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexTextButton(text = "Import JSON", small = true,
                onClick = { importOpen = !importOpen })
        }
        if (importOpen) {
            NexField(
                value = importText, onValueChange = { importText = it },
                label = "Paste a NexScope export JSON",
                singleLine = false, minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            NexButton(text = "Import", small = true, primary = true, onClick = {
                val added = importSavedJson(importText)
                if (added > 0) {
                    Session.storeSaved(prefs)
                    toast(ctx, "Imported $added saved entries")
                    importText = ""; importOpen = false
                } else toast(ctx, "No saved entries found in that JSON")
            })
        }
        if (Session.saved.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NexTextButton(text = "Export JSON", small = true,
                    onClick = { exportSavedJson(ctx) })
                NexTextButton(text = "Share", small = true, onClick = {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, savedExportText())
                    }
                    ctx.startActivity(
                        android.content.Intent.createChooser(send, "Share NexScope export")
                    )
                })
            }
        }
    }
}

/** Results + saved (with labels) as JSON, for export/share from Saved. */
fun savedExportText(): String {
    fun esc(v: String) = v.replace("\\", "\\\\").replace("\"", "\\\"")
    val sb = StringBuilder()
    sb.append("{\n  \"app\": \"NexScope\",\n  \"process\": \"").append(esc(Session.procName))
        .append("\",\n  \"pid\": ").append(Session.pid)
        .append(",\n  \"type\": \"").append(Session.scanType)
        .append("\",\n  \"results\": [")
    Session.results.forEachIndexed { i, r ->
        if (i > 0) sb.append(',')
        sb.append("\n    {\"address\": \"0x").append(r.addr)
            .append("\", \"value\": \"").append(esc(r.value))
            .append("\", \"region\": \"").append(esc(r.region))
            .append("\", \"xorKey\": \"0x").append(r.key).append("\"}")
    }
    sb.append("\n  ],\n  \"saved\": [")
    Session.saved.forEachIndexed { i, e ->
        if (i > 0) sb.append(',')
        sb.append("\n    {\"label\": \"").append(esc(e.label))
            .append("\", \"address\": \"0x").append(e.addr)
            .append("\", \"type\": \"").append(e.type)
            .append("\", \"value\": \"").append(esc(e.value))
            .append("\", \"process\": \"").append(esc(e.proc))
            .append("\", \"package\": \"").append(esc(e.pkg))
            .append("\", \"module\": \"").append(esc(e.module))
            .append("\", \"moduleOffset\": \"0x").append(e.moduleOffset)
            .append("\", \"chain\": \"").append(esc(e.chain))
            .append("\", \"xorKey\": \"0x").append(e.key).append("\"}")
    }
    sb.append("\n  ]\n}\n")
    return sb.toString()
}

/** Import saved entries from a NexScope export JSON. Returns count added. */
fun importSavedJson(text: String): Int {
    val arr = try {
        org.json.JSONObject(text).optJSONArray("saved")
    } catch (_: Exception) {
        null
    } ?: return 0
    var added = 0
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val addr = o.optString("address").removePrefix("0x").lowercase()
        if (addr.isEmpty() || !addr.all { it in '0'..'9' || it in 'a'..'f' }) continue
        val entry = SavedEntry(
            addr = addr,
            type = o.optString("type", "i32"),
            value = o.optString("value", "0"),
            proc = o.optString("process"),
            key = o.optString("xorKey", "0").removePrefix("0x"),
            label = o.optString("label"),
            pkg = o.optString("package"),
            module = o.optString("module"),
            moduleOffset = o.optString("moduleOffset").removePrefix("0x"),
            chain = o.optString("chain"),
        )
        val idx = Session.saved.indexOfFirst {
            it.addr == entry.addr && it.type == entry.type && it.pkg == entry.pkg
        }
        if (idx >= 0) Session.saved[idx] = entry else Session.saved.add(entry)
        added++
    }
    return added
}

/** Script console tab: small line commands against the helper. */
@Composable
fun ScriptConsole(actions: Actions, prefs: Prefs) {
    var script by remember {
        mutableStateOf(
            "# one command per line\n" +
                "# search i32 game exact 100\n" +
                "# refine decreased\n" +
                "# read 0x7454fc84d0 i32\n" +
                "# write 0x7454fc84d0 i32 9999\n" +
                "# freeze 0x7454fc84d0 i32 9999\n"
        )
    }
    var scriptName by remember { mutableStateOf("") }
    var scriptsTick by remember { mutableStateOf(0) }
    fun loadScripts(): org.json.JSONObject =
        try { org.json.JSONObject(prefs.scriptsRaw()) } catch (_: Exception) { org.json.JSONObject() }
    Column {
        Spacer(Modifier.height(8.dp))
        val names = remember(scriptsTick) {
            loadScripts().keys().asSequence().toList().sorted()
        }
        if (names.isNotEmpty()) {
            ChipFlow {
                names.forEach { name ->
                    NexChip(selected = scriptName == name, label = name) {
                        scriptName = name
                        script = loadScripts().optString(name)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        val ctx = LocalContext.current
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NexChip(selected = false, label = "Paste") {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                if (clip.isNotEmpty()) {
                    val onlyComments = script.lines().all { it.isBlank() || it.trimStart().startsWith("#") }
                    script = if (script.isBlank() || onlyComments) clip else script.trimEnd() + "\n" + clip
                } else {
                    toast(ctx, "Clipboard is empty")
                }
            }
            NexChip(selected = false, label = "Clear") { script = "" }
            NexChip(selected = false, label = "Copy") {
                if (script.isNotBlank()) copyText(ctx, "script", script)
            }
        }
        Spacer(Modifier.height(6.dp))
        NexField(
            value = script, onValueChange = { script = it },
            label = "Script",
            singleLine = false, minLines = 6,
            monospace = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexButton(
                text = if (Session.scriptRunning) "Running…" else "Run script",
                primary = true, small = true, enabled = !Session.scriptRunning,
                onClick = { actions.runScript(script) },
            )
            NexTextButton(text = "Clear output", small = true,
                onClick = { Session.scriptOutput = "" })
        }
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NexField(
                value = scriptName, onValueChange = { scriptName = it },
                label = "Script name", modifier = Modifier.weight(1f),
            )
            NexButton(text = "Save", small = true,
                enabled = scriptName.isNotBlank(), onClick = {
                    val all = loadScripts()
                    all.put(scriptName.trim(), script)
                    prefs.storeScriptsRaw(all.toString())
                    scriptsTick++
                    Session.status = "Script '${scriptName.trim()}' saved"
                })
            NexTextButton(text = "Delete", small = true,
                enabled = scriptName.isNotBlank(), onClick = {
                    val all = loadScripts()
                    all.remove(scriptName.trim())
                    prefs.storeScriptsRaw(all.toString())
                    scriptsTick++
                    Session.status = "Script deleted"
                })
        }
        if (Session.scriptOutput.isNotEmpty()) {
            androidx.compose.foundation.text.selection.SelectionContainer(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(COUITheme.colorScheme.container12)
                    .border(1.dp, COUITheme.colorScheme.labelSecondary.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                Text(
                    Session.scriptOutput.trimEnd(),
                    style = COUITheme.textStyles.bodyXS.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
                    ),
                    color = COUITheme.colorScheme.labelPrimary,
                )
            }
        }
    }
}

fun exportSavedJson(ctx: Context) {
    val name = "nexscope-export-${System.currentTimeMillis() / 1000}.json"
    try {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json")
            put(
                android.provider.MediaStore.Downloads.RELATIVE_PATH,
                android.os.Environment.DIRECTORY_DOWNLOADS,
            )
        }
        val uri = ctx.contentResolver.insert(
            android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values,
        )
        if (uri != null) {
            ctx.contentResolver.openOutputStream(uri)?.use {
                it.write(savedExportText().toByteArray())
            }
            toast(ctx, "Saved Downloads/$name")
        } else toast(ctx, "Export failed")
    } catch (e: Exception) {
        toast(ctx, "Export failed: ${e.message}")
    }
}

/** Section header: icon in a tinted rounded container + semibold label. */
@Composable
fun IconLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, tint: Color = COUITheme.colorScheme.primary) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = COUITheme.textStyles.bodyM.copy(
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
            ),
            color = COUITheme.colorScheme.labelPrimary,
        )
    }
}

/**
 * Standard NexScope input: COUI Rectangle field (bordered, filled) at normal
 * height. The COUI default Line mode is a 62dp underline box meant for
 * Settings dialogs; it looked like a huge empty area in cards/panel.
 */
@Composable
fun NexField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    monospace: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val borderColor = if (focused) COUITheme.colorScheme.primary.copy(alpha = 0.75f)
        else COUITheme.colorScheme.labelSecondary.copy(alpha = 0.30f)
    val textStyle = (if (monospace) COUITheme.textStyles.bodyS else COUITheme.textStyles.bodyM).copy(
        color = COUITheme.colorScheme.labelPrimary,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
        fontFamily = if (monospace) FontFamily.Monospace else null,
    )
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        minLines = minLines,
        textStyle = textStyle,
        cursorBrush = androidx.compose.ui.graphics.SolidColor(COUITheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier
            .then(if (singleLine) Modifier.heightIn(min = 44.dp) else Modifier)
            .clip(shape)
            .background(COUITheme.colorScheme.container12)
            .border(if (focused) 1.5.dp else 1.dp, borderColor, shape)
            .onFocusChanged { focused = it.isFocused }
            .padding(horizontal = 12.dp, vertical = if (singleLine) 10.dp else 10.dp),
        decorationBox = { innerTextField ->
            Box(
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        label,
                        style = textStyle.copy(color = COUITheme.colorScheme.labelSecondary),
                        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                    )
                }
                innerTextField()
            }
        },
    )
}

@Composable
fun AppIcon(pkg: String, size: androidx.compose.ui.unit.Dp = 42.dp) {
    val ctx = LocalContext.current
    val bmp: Bitmap? = remember(pkg) {
        try {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96)
        } catch (_: Exception) {
            null
        }
    }
    if (bmp != null) {
        Image(bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size))
    } else {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Icon(TablerIcons.Scan, contentDescription = null, modifier = Modifier.size(size * 0.57f))
        }
    }
}

/**
 * Process picker shared by the main app and the floating panel: live search,
 * user apps only by default (System toggle off), real icon/label/package·pid,
 * foreground game first (oom_score_adj order comes from Actions.loadProcesses),
 * NexScope itself excluded there too.
 */
@Composable
fun ProcessPickerList(actions: Actions, compact: Boolean, onPicked: () -> Unit) {
    var procs by remember { mutableStateOf<List<ProcInfo>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    fun reload() = actions.loadProcesses { procs = it; loaded = true }
    LaunchedEffect(Unit) { reload() }
    Column(Modifier.fillMaxSize()) {
        NexField(
            value = query, onValueChange = { query = it },
            label = "Search apps",
            modifier = Modifier.fillMaxWidth(),
        )
        val filtered = procs.filter {
            (showSystem || it.isUserApp) &&
                (query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true))
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (loaded) "${filtered.size} processes" else "Loading…",
                style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelSecondary,
                modifier = Modifier.weight(1f),
            )
            Text("System", style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelSecondary)
            Spacer(Modifier.width(6.dp))
            Switch(checked = showSystem, onCheckedChange = { showSystem = it })
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = { reload() }, minWidth = 36.dp, minHeight = 36.dp) {
                Icon(TablerIcons.Refresh, contentDescription = "Refresh",
                    modifier = Modifier.size(18.dp))
            }
        }
        if (!loaded) {
            Text(Session.status, style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelSecondary)
        } else if (filtered.isEmpty()) {
            Text(
                if (Session.connected) "No matching processes" else Session.status,
                style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelSecondary,
            )
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),

            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(filtered, key = { it.pid }) { pi ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable {
                        actions.attach(pi)
                        onPicked()
                    },
                    insideMargin = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 12.dp, vertical = 10.dp,
                    ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                                .background(COUITheme.colorScheme.container12),
                            contentAlignment = Alignment.Center,
                        ) {
                            AppIcon(pi.pkg, if (compact) 34.dp else 38.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                pi.label + pi.suffix,
                                style = COUITheme.textStyles.bodyM.copy(
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                                ),
                                color = COUITheme.colorScheme.labelPrimary,
                                maxLines = 1,
                            )
                            Text(
                                "${pi.pkg} · pid ${pi.pid}",
                                style = COUITheme.textStyles.bodyXS,
                                color = COUITheme.colorScheme.labelSecondary,
                                maxLines = 1,
                            )
                        }
                        if (pi.pid == Session.pid) {
                            Text(
                                "Attached",
                                style = COUITheme.textStyles.bodyXS.copy(
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                ),
                                color = COUITheme.colorScheme.green,
                                modifier = Modifier.clip(CircleShape)
                                    .background(COUITheme.colorScheme.green.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Icon(TablerIcons.ChevronRight, contentDescription = null,
                            tint = COUITheme.colorScheme.labelSecondary,
                            modifier = Modifier.size(16.dp))
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}


val PinIcon get() = TablerIcons.Pin
val UnlockIcon get() = TablerIcons.LockOpen
val CopyIcon get() = TablerIcons.Copy
val DeleteIcon get() = TablerIcons.Trash
