package dev.rhineix.nexscope

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Copy
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.Lock
import io.github.suqi8.coui.kmp.icon.extended.Pin
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Scan
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.icon.extended.Unlock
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
    content: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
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
) {
    TextButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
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
fun NexChip(selected: Boolean, label: String, onClick: () -> Unit) {
    Chip(
        selected = selected,
        onClick = onClick,
        label = label,
        minWidth = 44.dp,
        minHeight = 30.dp,
        insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
    )
}

/** Wrapping chip row: every chip fully visible, no clipped horizontal scroll. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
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
    Text(
        text,
        style = COUITheme.textStyles.bodyS,
        color = COUITheme.colorScheme.labelSecondary,
        modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
    )
}

private val searchModes = listOf(
    "exact" to "Exact", "unknown" to "Unknown", "range" to "Range",
    "fuzzy" to "Fuzzy", "xor" to "XOR key", "xorauto" to "XOR auto",
    "group" to "Group", "aob" to "AoB", "text" to "Text",
)

/**
 * The full search surface shared by the main app and the floating panel.
 * v2.1 layout: controls collapse into one summary row, value/Search/refine
 * stay sticky, and the results list takes ALL remaining space. Tapping
 * anywhere outside the text field dismisses the keyboard.
 */
@Composable
fun SearchPanel(actions: Actions, prefs: Prefs, compact: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val haptic = rememberCouiHaptic()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var mode by remember { mutableStateOf("exact") }
    var value by remember { mutableStateOf("") }
    var extra by remember { mutableStateOf("") }
    var editValue by remember { mutableStateOf("") }
    var controlsOpen by remember { mutableStateOf(false) }
    var freezeWarnAddr by remember { mutableStateOf<String?>(null) }
    // Optional saved-item name, prefilled with the existing label or the game.
    var saveName by remember(Session.selected?.addr) {
        mutableStateOf(
            Session.saved.firstOrNull { it.addr == Session.selected?.addr }?.label
                ?.ifBlank { null } ?: Session.procName
        )
    }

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

    Column(
        modifier.clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
        ) { dismissKeyboard() }
    ) {
        // Collapsed controls summary: "i32 · game · Exact" — tap to expand.
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(COUITheme.colorScheme.container12)
                .clickable { controlsOpen = !controlsOpen; buzz() }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                COUIIcons.Search, contentDescription = null,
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
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.primary,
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
                    NexChip(selected = mode == id, label = label) { mode = id; buzz() }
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
        if (mode == "exact") {
            Spacer(Modifier.height(8.dp))
            ChipFlow {
                if (addressInput != null) {
                    NexChip(selected = true,
                        label = "Address mode — Go to 0x$addressInput") { doSearch() }
                } else {
                    NexChip(selected = false, label = "Go to address (0x…)") {
                        value = "0x"
                        Session.status = "Paste or type the address after 0x, then tap Go to address"
                    }
                }
            }
        }
        // Type guidance: small counts (Moves, coins) are almost never i64/f64.
        val smallInt = value.trim().toLongOrNull()?.let { kotlin.math.abs(it) < 1_000_000L } == true
        if ((Session.type == "i64" || Session.type == "f64") && smallInt &&
            mode in listOf("exact", "fuzzy", "xor", "xorauto", "range")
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexButton(
                onClick = { doSearch() },
                primary = true,
                modifier = Modifier.weight(1f),
                text = if (addressInput != null) "Go to address" else "Search",
                icon = COUIIcons.Search,
            )
            NexTextButton(
                text = "Unknown",
                onClick = { buzz(); dismissKeyboard(); actions.search("unknown", "") },
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            Session.status,
            style = COUITheme.textStyles.bodyS,
            color = COUITheme.colorScheme.labelSecondary,
            modifier = Modifier.padding(vertical = 6.dp),
        )
        // Guided next step (GG-simple) while many candidates remain.
        if (Session.count > 5 && Session.matchValue != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NexButton(
                    onClick = {
                        buzz(); dismissKeyboard()
                        actions.refine("decreased",
                            normalizeValue(value, Session.scanType, prefs.hexInput))
                    },
                    primary = true, small = true, modifier = Modifier.weight(1f),
                    text = "I changed it ↓ Decreased",
                )
                NexButton(
                    onClick = {
                        buzz(); dismissKeyboard()
                        actions.refine("exact",
                            normalizeValue(value, Session.scanType, prefs.hexInput))
                    },
                    small = true, modifier = Modifier.weight(1f),
                    text = "Refine = ${value.ifBlank { Session.matchValue ?: "value" }}",
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        // Refine row: direction chips + one prominent exact refine.
        ChipFlow {
            listOf(
                "changed" to "Changed", "unchanged" to "Unchanged",
                "increased" to "Increased", "decreased" to "Decreased",
            ).forEach { (id, label) ->
                NexChip(selected = false, label = label) {
                    buzz(); dismissKeyboard()
                    actions.refine(id, normalizeValue(value, Session.scanType, prefs.hexInput))
                }
            }
            NexButton(
                onClick = {
                    buzz(); dismissKeyboard()
                    actions.refine("exact", normalizeValue(value, Session.scanType, prefs.hexInput))
                },
                primary = true, small = true, text = "Refine = value",
            )
        }
        Spacer(Modifier.height(8.dp))
        ResultsList(actions, prefs, compact, Modifier.weight(1f))
        Session.selected?.let { sel ->
            Spacer(Modifier.height(8.dp))
            Text(
                "Write to 0x${sel.addr} (current ${sel.value})" +
                    if (sel.key != "0") " · XOR key 0x${sel.key}" else "",
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelSecondary,
            )
            if (Session.count > 1) {
                Text(
                    "${Session.count} candidates — test with a small change first: " +
                        "Test +5, watch the game, Restore if it is the wrong address. " +
                        "Freezing a wrong address can crash the game.",
                    style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelSecondary,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    NexButton(onClick = { buzz(); dismissKeyboard(); actions.testWrite(sel) },
                        small = true, text = "Test +5")
                    if (Session.testAddr == sel.addr && Session.testOriginal != null) {
                        NexTextButton(text = "Restore ${Session.testOriginal}", small = true,
                            onClick = { buzz(); dismissKeyboard(); actions.restoreTest(sel) })
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NexField(
                    value = editValue,
                    onValueChange = { editValue = it },
                    label = "New value",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
                NexButton(onClick = {
                    buzz(); dismissKeyboard()
                    actions.write(sel.addr, Session.scanType,
                        normalizeValue(editValue, Session.scanType, prefs.hexInput), sel.key)
                }, text = "Write")
                val frozen = sel.addr in Session.frozen
                val verified = Session.count <= 1 || Session.testAddr == sel.addr
                NexTextButton(
                    text = when {
                        frozen -> "Frozen"
                        !verified && freezeWarnAddr == sel.addr -> "Freeze anyway?"
                        else -> "Freeze"
                    },
                    onClick = {
                        buzz(); dismissKeyboard()
                        when {
                            frozen -> actions.unfreeze(sel.addr)
                            !verified && freezeWarnAddr != sel.addr -> {
                                freezeWarnAddr = sel.addr
                                Session.status = "Not test-verified — freezing a wrong " +
                                    "address can crash the game. Test +5 first, or tap Freeze anyway."
                            }
                            else -> {
                                freezeWarnAddr = null
                                actions.write(sel.addr, Session.scanType,
                                    normalizeValue(editValue, Session.scanType, prefs.hexInput),
                                    sel.key, freeze = true)
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NexField(
                    value = saveName,
                    onValueChange = { saveName = it },
                    label = "Saved name (optional)",
                    modifier = Modifier.weight(1f),
                )
                NexButton(text = "Save", small = true, onClick = {
                    val entry = SavedEntry(
                        sel.addr, Session.scanType, sel.value,
                        Session.procName, sel.key, saveName.trim(),
                    )
                    val idx = Session.saved.indexOfFirst {
                        it.addr == sel.addr && it.type == Session.scanType
                    }
                    if (idx >= 0) Session.saved[idx] = entry else Session.saved.add(entry)
                    Session.storeSaved(prefs)
                    toast(ctx, "Saved ${saveName.trim().ifBlank { "0x${sel.addr}" }}")
                })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                NexTextButton(text = "Copy address", small = true, onClick = { copyText(ctx, "addr", "0x${sel.addr}") })
                NexTextButton(text = "Copy value", small = true, onClick = { copyText(ctx, "value", sel.value) })
            }
        }
    }
}

@Composable
fun ResultsList(actions: Actions, prefs: Prefs, compact: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var pointerText by remember { mutableStateOf<String?>(null) }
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
            Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(Session.results, key = { it.addr }) { row ->
                val isSel = Session.selected?.addr == row.addr
                val frozen = row.addr in Session.frozen
                val matching = Session.matchValue != null && row.value == Session.matchValue
                Box(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            when {
                                isSel -> COUITheme.colorScheme.primary.copy(alpha = 0.28f)
                                matching -> COUITheme.colorScheme.primary.copy(alpha = 0.14f)
                                else -> COUITheme.colorScheme.container12
                            }
                        )
                        .clickable(enabled = row.value != "unreadable") { Session.selected = row }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (frozen) {
                            Icon(
                                COUIIcons.Lock, contentDescription = "Frozen",
                                tint = COUITheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            "0x${row.addr}  =  ${row.value}",
                            style = COUITheme.textStyles.bodyS.copy(fontFamily = FontFamily.Monospace),
                            color = when {
                                matching -> COUITheme.colorScheme.primary
                                row.value == "unreadable" -> COUITheme.colorScheme.labelSecondary
                                else -> COUITheme.colorScheme.labelPrimary
                            },
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            row.region.substringAfterLast('/') +
                                if (row.key != "0") " · XOR" else "",
                            style = COUITheme.textStyles.bodyXS,
                            color = COUITheme.colorScheme.labelSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        if (Session.selected != null) {
            NexTextButton(text = "Pointer scan selected", small = true, onClick = {
                actions.pointerScan(Session.selected!!.addr) { lines ->
                    pointerText = lines.take(60).joinToString("\n").ifEmpty { "No pointer candidates" }
                }
            })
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
    var editingKey by remember { mutableStateOf<String?>(null) }
    var editName by remember { mutableStateOf("") }
    // Live values for entries belonging to the attached process.
    val live = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    LaunchedEffect(Session.pid, Session.saved.size, prefs.refreshMs) {
        while (true) {
            if (Session.pid >= 0) {
                Session.saved.toList()
                    .filter { it.proc == Session.procName }
                    .forEach { e ->
                        actions.read(e.addr, e.type) { v ->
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
            Box(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(COUITheme.colorScheme.container12)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            COUIIcons.Favorites, contentDescription = null,
                            tint = COUITheme.colorScheme.primary, modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            e.label.ifBlank { "0x${e.addr}" },
                            style = COUITheme.textStyles.bodyM,
                            color = COUITheme.colorScheme.labelPrimary,
                            maxLines = 1,
                            modifier = Modifier.weight(1f).clickable {
                                editingKey = key; editName = e.label
                            },
                        )
                        if (e.addr in Session.frozen) {
                            Icon(
                                COUIIcons.Lock, contentDescription = "Frozen",
                                tint = COUITheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Text(
                        "0x${e.addr} · ${e.type} = ${liveValue ?: e.value}" +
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
                            else actions.write(e.addr, e.type, e.value, e.key)
                        })
                        val frozen = e.addr in Session.frozen
                        NexTextButton(text = if (frozen) "Unfreeze" else "Freeze", small = true, onClick = {
                            if (Session.pid < 0) toast(ctx, "Select a process first")
                            else if (frozen) actions.unfreeze(e.addr)
                            else actions.write(e.addr, e.type, e.value, e.key, freeze = true)
                        })
                        NexTextButton(text = "Rename", small = true, onClick = {
                            editingKey = key; editName = e.label
                        })
                        NexTextButton(text = "Copy", small = true,
                            onClick = { copyText(ctx, "addr", "0x${e.addr}") })
                        NexTextButton(text = "Delete", small = true, onClick = {
                            Session.saved.remove(e)
                            Session.storeSaved(prefs)
                        })
                    }
                }
            }
        }
        if (Session.saved.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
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
            .append("\", \"xorKey\": \"0x").append(e.key).append("\"}")
    }
    sb.append("\n  ]\n}\n")
    return sb.toString()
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

/** Small labeled icon row used in headers/cards. */
@Composable
fun IconLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, tint: Color = COUITheme.colorScheme.primary) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelPrimary)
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
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        singleLine = singleLine,
        minLines = minLines,
        backgroundMode = TextFieldMode.Rectangle,
        minHeight = if (singleLine) 46.dp else 0.dp,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier,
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
            Icon(COUIIcons.Scan, contentDescription = null, modifier = Modifier.size(size * 0.57f))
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
                Icon(COUIIcons.Refresh, contentDescription = "Refresh",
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
                        horizontal = 12.dp, vertical = 8.dp,
                    ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(pi.pkg, if (compact) 34.dp else 38.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                pi.label + pi.suffix,
                                style = COUITheme.textStyles.bodyM,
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
                            Text("Attached", style = COUITheme.textStyles.bodyS,
                                color = COUITheme.colorScheme.primary)
                            Spacer(Modifier.width(6.dp))
                        }
                        Icon(COUIIcons.ChevronForward, contentDescription = null,
                            tint = COUITheme.colorScheme.labelSecondary,
                            modifier = Modifier.size(16.dp))
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}


val PinIcon get() = COUIIcons.Pin
val UnlockIcon get() = COUIIcons.Unlock
val CopyIcon get() = COUIIcons.Copy
val DeleteIcon get() = COUIIcons.Delete
