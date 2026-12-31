package dev.rhineix.nexscope

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class HitRow(
    val addr: String, val value: String, val region: String, val key: String,
    /** Stable "<path>+0x<file offset>" for file-backed hits, "" otherwise. */
    val moduleRef: String = "",
)

/**
 * Address-like input for go-to-address: 0x-prefixed hex (≥6 digits), or a
 * bare long hex string (≥9 digits containing a–f, so plain decimal values
 * are never mistaken for addresses). Returns normalized hex without 0x.
 */
fun parseAddressInput(raw: String): String? {
    val v = raw.trim()
    val hex = when {
        v.startsWith("0x") || v.startsWith("0X") -> v.drop(2).takeIf { it.length >= 6 }
        v.length >= 9 && v.any { it in 'a'..'f' || it in 'A'..'F' } -> v
        else -> null
    } ?: return null
    if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return hex.lowercase().trimStart('0').ifEmpty { "0" }
}
/**
 * Persisted pipe format appends fields over time; old entries load with
 * defaults. module/moduleOffset ("<path>" + file offset hex) let an entry
 * re-resolve its address after the game restarts (ASLR), instead of the
 * raw address going stale. pkg keys the entry to the game package, not
 * its display label.
 */
data class SavedEntry(
    val addr: String, val type: String, val value: String, val proc: String,
    val key: String = "0", val label: String = "",
    val pkg: String = "", val module: String = "", val moduleOffset: String = "",
    /** Pointer-chain offsets (hex, comma-separated) from module base. */
    val chain: String = "",
) {
    /** True when this entry belongs to the currently attached process. */
    fun matchesCurrent(): Boolean =
        if (pkg.isNotEmpty()) pkg == Session.procPkg else proc == Session.procName
}

/** One reversible write, for the Undo button. */
data class UndoEntry(
    val addr: String, val type: String, val original: String, val key: String,
)

/** One ARM64 hardware watchpoint hit (instruction that wrote to the target address). */
data class WatchEntry(
    val pc: String, val insn: String, val modRef: String,
    val x0: String, val x1: String, val x8: String, val count: Int,
)
data class ProcInfo(
    val pid: Int, val uid: Int, val oom: Int, val cmd: String,
    val pkg: String, val suffix: String, val label: String, val isUserApp: Boolean,
)

/** Shared session state for the main UI and the floating overlay. */
object Session {
    var connected by mutableStateOf(false)
    /** uid reported by the root helper on ping (-1 until connected). */
    var rootUid by mutableStateOf(-1)
    /** SELinux mode read by the helper as root ("Enforcing"/"Permissive"), null until sysinfo. */
    var sysSelinux by mutableStateOf<String?>(null)
    /** Root manager from helper filesystem evidence, null until sysinfo / not found. */
    var sysRootManager by mutableStateOf<String?>(null)
    var pid by mutableStateOf(-1)
    var procName by mutableStateOf("")
    var procPkg by mutableStateOf("")
    var type by mutableStateOf("i32")
    var region by mutableStateOf("game")
    /** Active search mode persisted across overlay minimize/reopen. */
    var searchMode by mutableStateOf("exact")
    /** Type the current result set was scanned with (write/refine must use it). */
    var scanType by mutableStateOf("i32")
    var count by mutableLongStateOf(-1L)
    /** Value results should still equal; matching rows sort first. */
    var matchValue by mutableStateOf<String?>(null)
    var matchingCount by mutableLongStateOf(-1L)
    var unreadableCount by mutableLongStateOf(0L)
    var status by mutableStateOf("Not connected")
    var busy by mutableStateOf(false)
    val results = mutableStateListOf<HitRow>()
    var selected by mutableStateOf<HitRow?>(null)
    /** Go-to-address row shown instead of scan hits; refresh re-reads it. */
    var addressMode by mutableStateOf(false)
    val frozen = mutableStateListOf<String>()
    /** Hex PC addresses currently patched with ARM64 NOP / custom bytes. */
    val patchedCode = mutableStateListOf<String>()
    /** Latest ARM64 hardware watchpoint results (persists across overlay minimize/reopen). */
    val watchRows = mutableStateListOf<WatchEntry>()
    /** Last test write (addr to original value) for one-tap Restore. */
    var testAddr by mutableStateOf<String?>(null)
    var testOriginal by mutableStateOf<String?>(null)
    val saved = mutableStateListOf<SavedEntry>()
    var overlayRunning by mutableStateOf(false)
    var timeScaleEnabled by mutableStateOf(false)
    var timeScale by mutableFloatStateOf(Prefs.DEFAULT_TIME_SCALE)
    var timeScaleHooks by mutableStateOf(0)
    var timeScaleNote by mutableStateOf("")
    const val timeScaleBackendReady = true
    /** Stack of reversible writes (most recent last), capped at 20. */
    val undoStack = mutableStateListOf<UndoEntry>()
    var scriptOutput by mutableStateOf("")
    var scriptRunning by mutableStateOf(false)

    val types = listOf("i32", "f32", "i64", "f64", "i16", "i8")
    // "game" = anon + heap + writable data segments + ashmem (where game
    // values live); the rest are the raw region classes.
    val regions = listOf("game", "native", "anon", "heap", "all", "libs", "stack", "code")

    fun initDefaults(prefs: Prefs) {
        if (pid < 0) {
            type = prefs.defaultType
            region = prefs.defaultRegion
            scanType = type
        }
        timeScale = Prefs.clampTimeScale(prefs.timeScale)
    }

    fun loadSaved(prefs: Prefs) {
        saved.clear()
        prefs.savedRaw().split("\n").forEach { line ->
            val p = line.split("|")
            if (p.size >= 4) saved.add(
                SavedEntry(
                    p[0], p[1], p[2], p[3], p.getOrElse(4) { "0" },
                    p.getOrElse(5) { "" }, p.getOrElse(6) { "" },
                    p.getOrElse(7) { "" }, p.getOrElse(8) { "" },
                    p.getOrElse(9) { "" },
                )
            )
        }
    }

    fun storeSaved(prefs: Prefs) {
        fun clean(s: String) = s.replace("|", " ").replace("\n", " ").trim()
        prefs.storeSavedRaw(saved.joinToString("\n") {
            listOf(it.addr, it.type, it.value, it.proc, it.key, clean(it.label),
                clean(it.pkg), clean(it.module), clean(it.moduleOffset),
                clean(it.chain)).joinToString("|")
        })
    }
}

/** Thin wrapper over the Java Engine with Compose-state updates. */
class Actions(private val ctx: Context) {
    private val engine: Engine = Engine.get(ctx)
    private val prefs: Prefs = Prefs.get(ctx)

    private fun run(
        cmd: String, working: String,
        onError: () -> Unit = {},
        onOk: (List<String>) -> Unit = {},
    ) {
        Session.busy = true
        Session.status = working
        engine.async(cmd) { r, e ->
            Session.busy = false
            if (Engine.isOk(r)) {
                Session.connected = true
                onOk(r)
            } else {
                Session.connected = engine.connected
                Session.status = Engine.errOf(r, e)
                onError()
            }
        }
    }

    /** Stop a running scan/refine; partial results stay usable. */
    fun cancel() {
        engine.cancel()
        Session.status = "Cancelling…"
    }

    fun connect() = run("ping", "Connecting to root helper…") { r ->
        Session.rootUid = r.firstOrNull()
            ?.substringAfter("uid=", "")?.trim()?.toIntOrNull() ?: -1
        Session.status = "Root helper connected"
        engine.async("freezeinterval ${prefs.freezeMs}") { _, _ -> }
        // App uid cannot read selinuxfs or /data/adb; the helper (root) can.
        engine.async("sysinfo") { r, _ ->
            if (Engine.isOk(r)) {
                val kv = r.drop(1).mapNotNull {
                    val i = it.indexOf('=')
                    if (i > 0) it.substring(0, i) to it.substring(i + 1).trim() else null
                }.toMap()
                Session.sysSelinux = when (kv["selinux"]) {
                    "enforcing" -> "Enforcing"
                    "permissive" -> "Permissive"
                    else -> null
                }
                Session.sysRootManager = kv["rootmanager"]?.takeIf { it != "unknown" }
                kv["uid"]?.toIntOrNull()?.let { Session.rootUid = it }
            }
        }
    }

    /**
     * [quiet] is for the auto-reattach poll: no busy flag or status
     * churn every few seconds while waiting for the game to return.
     * [onError] always fires on failure so callers never wedge.
     */
    fun loadProcesses(
        quiet: Boolean = false,
        onError: () -> Unit = {},
        cb: (List<ProcInfo>) -> Unit,
    ) {
        val parse: (List<String>) -> Unit = { r ->
            val pm = ctx.packageManager
            val out = ArrayList<ProcInfo>()
            for (i in 1 until r.size) {
                val p = r[i].split("\t", limit = 4)
                if (p.size < 4) continue
                val pid = p[0].toIntOrNull() ?: continue
                val uid = p[1].toIntOrNull() ?: -1
                val oom = p[2].toIntOrNull() ?: 1000
                val cmd = p[3].trim()
                val base = cmd.substringBefore(' ')
                val pkg = base.substringBefore(':')
                val suffix = if (base.contains(':')) ":" + base.substringAfter(':') else ""
                var label = base.substringAfterLast('/')
                var installed = false
                var systemApp = false
                var updatedSystemApp = false
                if (isPackageLike(pkg)) {
                    try {
                        val ai = pm.getApplicationInfo(pkg, 0)
                        installed = true
                        systemApp = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0
                        updatedSystemApp = ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
                        label = pm.getApplicationLabel(ai).toString()
                    } catch (_: Exception) {
                    }
                }
                val isUser = isUserApp(uid, pkg, installed, systemApp, updatedSystemApp)
                if (pkg == ctx.packageName) continue
                out.add(ProcInfo(pid, uid, oom, cmd, pkg, suffix, label, isUser))
            }
            out.sortWith(compareBy({ !it.isUserApp }, { it.oom }, { it.label.lowercase() }, { it.suffix }))
            if (!quiet) Session.status =
                if (Session.pid >= 0) "Attached to ${Session.procName}" else "Root helper connected"
            cb(out)
        }
        if (quiet) {
            engine.async("list") { r, _ ->
                if (Engine.isOk(r)) parse(r) else onError()
            }
        } else {
            run("list", "Loading processes…", onError = onError) { r -> parse(r) }
        }
    }

    fun attach(pi: ProcInfo) = run("attach ${pi.pid}", "Attaching to ${pi.label}…") {
        Session.pid = pi.pid
        Session.procName = pi.label + pi.suffix
        Session.procPkg = pi.pkg
        Session.count = -1
        Session.matchValue = null
        Session.matchingCount = -1
        Session.unreadableCount = 0
        Session.results.clear()
        Session.selected = null
        Session.addressMode = false
        Session.frozen.clear()
        Session.patchedCode.clear()
        Session.watchRows.clear()
        Session.timeScaleEnabled = false
        Session.timeScaleHooks = 0
        Session.timeScaleNote = ""
        Session.testAddr = null
        Session.testOriginal = null
        Session.status = "Attached to ${Session.procName} (pid ${pi.pid})"
        // Per-game session: restore this game's type/region.
        prefs.gameSession(pi.pkg)?.let { (t, r) ->
            if (t in Session.types) Session.type = t
            if (r in Session.regions) Session.region = r
            Session.scanType = Session.type
        }
        syncFrozen()
        startReattachMonitor()
    }

    /**
     * Re-read the helper's freeze list for the attached pid. Freezes live
     * in the helper and survive re-attach; without this the UI lost track
     * of them and could not unfreeze.
     */
    fun syncFrozen() {
        engine.async("freezelist") { r, _ ->
            if (!Engine.isOk(r)) return@async
            Session.frozen.clear()
            for (i in 1 until r.size) {
                val p = r[i].split("\t")
                if (p.size >= 2 && p[1].toIntOrNull() == Session.pid)
                    Session.frozen.add(p[0])
            }
        }
    }

    private fun scanOptions(): String {
        val sb = StringBuilder()
        if (prefs.align > 0) sb.append(" align=").append(prefs.align)
        if (prefs.cap > 0) sb.append(" cap=").append(prefs.cap)
        return sb.toString()
    }

    /** mode: exact unknown group aob text range fuzzy xor xorauto; extra = second value/key/tol. */
    fun search(mode: String, value: String, extra: String = "") {
        if (Session.pid < 0) { Session.status = "Select a process first"; return }
        prefs.storeGameSession(Session.procPkg, Session.type, Session.region)
        val v = value.trim()
        val cmd = when (mode) {
            "unknown" -> "scan ${Session.type} ${Session.region} unknown"
            "group" -> "scan ${Session.type} ${Session.region} group ${v.replace(" ", "")}"
            "aob" -> "aob ${Session.region} ${v.replace(" ", "")}"
            "text" -> "text ${Session.region} utf8 $v"
            "range" -> "scan ${Session.type} ${Session.region} range $v ${extra.trim()}"
            "fuzzy" -> "scan ${Session.type} ${Session.region} fuzzy $v ${extra.trim()}"
            "xor" -> "scan ${Session.type} ${Session.region} xor $v ${extra.trim()}"
            "xorauto" -> "scan ${Session.type} ${Session.region} xorauto $v"
            "encrypted" -> "scan ${Session.type} ${Session.region} encrypted $v"
            else -> "scan ${Session.type} ${Session.region} exact $v"
        } + scanOptions()
        Session.scanType = Session.type
        Session.addressMode = false
        Session.watchRows.clear()
        Session.matchValue = when (mode) {
            "exact", "fuzzy", "xor", "xorauto", "encrypted" -> v
            else -> null
        }
        run(cmd, "Searching ${Session.type}/${Session.region}…") { r ->
            Session.count = parseCount(r)
            Session.selected = null
            val hdr = r.firstOrNull().orEmpty()
            val isSnapshot = hdr.contains("snapshot")
            val truncated = hdr.contains("truncated")
            val cancelled = hdr.contains("cancelled")
            Session.status = when {
                cancelled -> "Search cancelled — ${Session.count} partial results"
                Session.count == 0L -> "0 results — check the type (health/HP is usually f32) and region"
                mode == "encrypted" -> "${Session.count} RAM slots snapshotted — change value in game, then Refine = new value (XOR / +offset / ×mult)"
                isSnapshot && mode == "unknown" -> "${Session.count} RAM slots snapshotted (full RAM) — change value in game, then tap ≠ Chg / ↓ Dec / ↑ Inc"
                isSnapshot && mode == "xorauto" -> "${Session.count} RAM slots snapshotted — change value in game, then Refine = new value (XOR)"
                mode == "xorauto" -> "${Session.count} encrypted candidates — change the value in game, then Refine = new value"
                mode == "exact" && Session.count > 20 ->
                    "${Session.count} found — change the value in game (one move), then tap Decreased or Refine = new value. " +
                        "If it never isolates, try Encrypted."
                else -> "${Session.count} results — change the value in game, then refine"
            } + if (truncated) " (scan hit the results cap — refine or raise Max results)" else ""
            if (isSnapshot) {
                Session.results.clear()
                Session.matchingCount = -1
                Session.unreadableCount = 0
            } else {
                loadResults()
            }
        }
    }

    fun refine(mode: String, value: String = "", extra: String = "") {
        if (Session.pid < 0) { Session.status = "Select a process first"; return }
        Session.addressMode = false
        val cmd = when (mode) {
            "exact", "greater", "less" -> "refine $mode ${value.trim()}"
            "fuzzy" -> "refine fuzzy ${value.trim()} ${extra.trim()}"
            "range" -> "refine range ${value.trim()} ${extra.trim()}"
            else -> "refine $mode"
        }
        // Keep matching-first pointed at the value the target should have
        // now, on EVERY refine path. Clearing it for changed/unchanged was
        // the v2.1.0 screenshot bug: results fell back to address order and
        // the "still = value" header vanished. The entered field holds the
        // current in-game value if the user updated it, else the previous
        // match steps by one for Decreased/Increased.
        val v = value.trim()
        val prev = Session.matchValue
        Session.matchValue = when (mode) {
            "exact", "fuzzy" -> v.ifBlank { prev }
            "decreased" -> if (v.isNotBlank() && v != prev) v else stepValue(prev ?: v, -1)
            "increased" -> if (v.isNotBlank() && v != prev) v else stepValue(prev ?: v, +1)
            // Changed with the field still at the old value: the new value
            // is unknown, so no match rather than a stale one in the header.
            "changed" -> if (v.isNotBlank() && v != prev) v else null
            "unchanged" -> prev ?: v.ifBlank { null }
            else -> prev
        }
        val before = Session.count
        run(cmd, "Refining…") { r ->
            Session.count = parseCount(r)
            val arrow = if (before > 0 && Session.count >= 0) "$before → ${Session.count}" else "${Session.count}"
            Session.status = when {
                r.firstOrNull()?.contains("cancelled") == true ->
                    "Refine cancelled — previous ${Session.count} candidates kept"
                Session.count == 0L -> "0 results left — the value may be obscured or in another region; search again or try XOR auto"
                Session.count <= 5 -> "$arrow results left — tap the highlighted one, write the new value, freeze it"
                else -> "$arrow results left — change the value in game and refine again"
            }
            loadResults()
        }
    }

    private fun stepValue(v: String?, delta: Long): String? {
        if (Session.scanType.startsWith("f")) return v
        return v?.toLongOrNull()?.plus(delta)?.toString() ?: v
    }

    /**
     * Go to a raw address: read it with [type], show it as the single
     * selected result row so Write/Freeze/Test+5/Save/Copy/Pointer all work.
     */
    fun goToAddress(rawAddr: String, type: String = Session.type, onDone: () -> Unit = {}) {
        if (Session.pid < 0) { Session.status = "Select a process first"; return }
        val addr = parseAddressInput(rawAddr)
            ?: rawAddr.trim().removePrefix("0x").removePrefix("0X").lowercase()
        if (addr.isEmpty() || !addr.all { it in '0'..'9' || it in 'a'..'f' }) {
            Session.status = "Enter an address like 0x7454fc84d0"; return
        }
        Session.status = "Address mode — reading 0x$addr as $type…"
        read(addr, type) { v ->
            if (v == null) {
                Session.status = "Address 0x$addr is unreadable as $type in ${Session.procName}"
                return@read
            }
            Session.scanType = type
            Session.addressMode = true
            Session.count = 1
            Session.matchValue = null
            Session.matchingCount = -1
            Session.unreadableCount = 0
            val row = HitRow(addr, v, "", "0")
            Session.results.clear()
            Session.results.add(row)
            Session.selected = row
            Session.status = "Address mode — 0x$addr = $v ($type). Write, Freeze, Test +5, Save or Pointer scan below."
            // Stable module+offset reference for saving, best effort.
            engine.async("modref 0x$addr") { r, _ ->
                if (!Engine.isOk(r)) return@async
                val ref = r[0].removePrefix("OK ").trim().takeIf { it != "-" } ?: return@async
                val idx = Session.results.indexOfFirst { it.addr == addr }
                if (idx >= 0) Session.results[idx] = Session.results[idx].copy(moduleRef = ref)
                if (Session.selected?.addr == addr)
                    Session.selected = Session.selected?.copy(moduleRef = ref)
            }
            // Resolve the region label from maps, best effort.
            engine.async("maps") { r, _ ->
                if (!Engine.isOk(r)) return@async
                val target = addr.toLongOrNull(16) ?: return@async
                for (i in 1 until r.size) {
                    val p = r[i].split("\t")
                    val range = p.getOrNull(0)?.split("-") ?: continue
                    val start = range.getOrNull(0)?.toLongOrNull(16) ?: continue
                    val end = range.getOrNull(1)?.toLongOrNull(16) ?: continue
                    if (target in start until end) {
                        val label = p.getOrElse(2) { "" }.ifBlank { "[anon]" }
                        val updated = row.copy(region = label)
                        val idx = Session.results.indexOfFirst { it.addr == addr }
                        if (idx >= 0) Session.results[idx] = updated
                        if (Session.selected?.addr == addr) Session.selected = updated
                        break
                    }
                }
            }
            onDone()
        }
    }

    fun loadResults(limit: Int = 2000, silent: Boolean = false) {
        if (Session.pid < 0) return
        if (Session.addressMode) {
            // Refresh the single go-to row live instead of scan hits.
            val cur = Session.results.firstOrNull() ?: return
            read(cur.addr, Session.scanType) { v ->
                val updated = cur.copy(value = v ?: "unreadable")
                if (Session.results.firstOrNull()?.addr == cur.addr) {
                    Session.results[0] = updated
                    if (Session.selected?.addr == cur.addr)
                        Session.selected = if (v == null) null else updated
                }
            }
            return
        }
        val match = Session.matchValue
        // Silent refresh reuses the helper's cached ordering (fast=1) and
        // re-reads only the displayed window.
        // Parentheses matter: without them the else branch swallows the
        // fast=1 part, so silent refreshes with a match value (the common
        // case) never used the helper's cached ordering.
        val cmd = "results 0 $limit" +
            (if (match != null) " match=$match" else "") +
            (if (silent) " fast=1" else "")
        engine.async(cmd) { r, e ->
            if (!Engine.isOk(r)) {
                if (!silent) Session.status = Engine.errOf(r, e)
                return@async
            }
            Session.count = parseCount(r)
            val hdr = r.firstOrNull()?.removePrefix("OK")?.trim()?.split(" ")
            Session.matchingCount = hdr?.getOrNull(1)?.toLongOrNull() ?: -1L
            Session.unreadableCount = hdr?.getOrNull(2)?.toLongOrNull() ?: 0L
            val rows = ArrayList<HitRow>()
            for (i in 1 until r.size) {
                val p = r[i].split("\t")
                if (p.size >= 2) rows.add(HitRow(p[0], p[1].ifBlank { "unreadable" },
                    p.getOrElse(2) { "" }, p.getOrElse(3) { "0" },
                    p.getOrElse(4) { "" }))
            }
            if (rows.isNotEmpty() && rows.all { it.value == "unreadable" }) {
                // Every candidate unreadable: target died (or unmapped all).
                if (Session.frozen.isNotEmpty()) {
                    Session.frozen.clear()
                    Session.status = "Target process died — frozen values cleared"
                }
                Session.selected = null
            }
            Session.results.clear()
            Session.results.addAll(rows)
            // Never keep a stale selection: if the address left the result
            // set, became unreadable, or reads wild against a small match
            // value, clear the write row instead of showing garbage.
            Session.selected?.let { sel ->
                val cur = rows.firstOrNull { it.addr == sel.addr }
                Session.selected = when {
                    cur == null || cur.value == "unreadable" -> null
                    isWildValue(cur.value) -> null
                    else -> cur
                }
            }
        }
    }

    private fun isWildValue(value: String): Boolean {
        val match = Session.matchValue?.toLongOrNull() ?: return false
        if (kotlin.math.abs(match) >= 1_000_000L) return false
        val v = value.toLongOrNull() ?: return false
        return kotlin.math.abs(v) > 1_000_000_000_000L
    }

    fun write(
        addr: String, type: String, value: String, key: String = "0",
        freeze: Boolean = false, undoOriginal: String? = null,
    ) {
        if (undoOriginal != null && undoOriginal != value.trim()) {
            Session.undoStack.add(UndoEntry(addr, type, undoOriginal, key))
            while (Session.undoStack.size > 20) Session.undoStack.removeAt(0)
        }
        val keyPart = if (key != "0" && key.isNotEmpty()) " 0x$key" else ""
        val cmd = (if (freeze) "freeze" else "write") + " 0x$addr $type ${value.trim()}$keyPart"
        run(cmd, if (freeze) "Freezing…" else "Writing…") {
            if (freeze && addr !in Session.frozen) Session.frozen.add(addr)
            // Read back so the user sees what actually landed.
            read(addr, type) { back ->
                val shown = if (back == null) "unreadable" else back
                Session.status = (if (freeze) "Frozen" else "Wrote") +
                    " 0x$addr = ${value.trim()} · read back = $shown"
            }
            loadResults(silent = true)
        }
    }

    /** Small reversible test write (+5) before committing to a candidate. */
    fun testWrite(row: HitRow) {
        val orig = row.value
        val bumped = if (Session.scanType.startsWith("f"))
            orig.toDoubleOrNull()?.plus(5.0)?.toString()
        else orig.toLongOrNull()?.plus(5)?.toString()
        if (bumped == null) { Session.status = "Cannot test-write a non-numeric value"; return }
        Session.testAddr = row.addr
        Session.testOriginal = orig
        write(row.addr, Session.scanType, bumped, row.key)
        Session.status = "Test write 0x${row.addr}: $orig → $bumped — check the game, Restore if wrong"
    }

    fun restoreTest(row: HitRow) {
        val orig = Session.testOriginal ?: return
        write(row.addr, Session.scanType, orig, row.key)
        Session.testAddr = null
        Session.testOriginal = null
    }

    /** Undo the most recent write, restoring its original value. */
    fun undoWrite() {
        val e = Session.undoStack.lastOrNull() ?: return
        Session.undoStack.removeAt(Session.undoStack.lastIndex)
        if (e.addr in Session.frozen) unfreeze(e.addr)
        write(e.addr, e.type, e.original, e.key)
        Session.status = "Undone — 0x${e.addr} restored to ${e.original}"
    }

    /** Hex dump around an address for the hex view (addr-64, 256 bytes). */
    fun dump(addr: String, cb: (String?) -> Unit) {
        val start = (addr.toLongOrNull(16)?.minus(64))?.coerceAtLeast(0) ?: 0L
        engine.async("dump 0x${start.toString(16)} 256") { r, _ ->
            if (!Engine.isOk(r)) { cb(null); return@async }
            val bytes = r.drop(1).joinToString("").chunked(2)
                .mapNotNull { it.toIntOrNull(16) }
            val sb = StringBuilder()
            bytes.chunked(16).forEachIndexed { row, chunk ->
                val rowAddr = start + row * 16
                sb.append("0x").append(rowAddr.toString(16).padStart(12, '0')).append("  ")
                sb.append(chunk.joinToString(" ") { "%02x".format(it) }.padEnd(47))
                sb.append("  ")
                sb.append(chunk.joinToString("") {
                    if (it in 32..126) it.toChar().toString() else "."
                })
                if (rowAddr <= (addr.toLongOrNull(16) ?: 0) &&
                    (addr.toLongOrNull(16) ?: 0) < rowAddr + 16) sb.append("  ←")
                sb.append("\n")
            }
            cb(sb.toString().trimEnd())
        }
    }

    /** Re-resolve a saved module+offset entry to a live address. */
    fun resolveModule(entry: SavedEntry, cb: (String?) -> Unit) {
        if (entry.module.isEmpty() || entry.moduleOffset.isEmpty()) { cb(null); return }
        engine.async("resolve 0x${entry.moduleOffset} ${entry.module}") { r, _ ->
            cb(if (Engine.isOk(r)) r[0].removePrefix("OK ").trim() else null)
        }
    }

    fun unfreeze(addr: String) = run("unfreeze 0x$addr", "Unfreezing…") {
        Session.frozen.remove(addr)
        Session.status = "Unfrozen 0x$addr"
        loadResults(silent = true)
    }

    fun read(addr: String, type: String, cb: (String?) -> Unit) {
        engine.async("read 0x$addr $type") { r, _ ->
            cb(if (Engine.isOk(r)) r[0].removePrefix("OK ").trim() else null)
        }
    }

    fun pointerScan(addr: String, cb: (List<String>) -> Unit) {
        run("pointer 0x$addr ${Session.region}", "Pointer scan…") { r ->
            Session.status = "Pointer scan: ${parseCount(r)} candidates"
            cb(r.drop(1))
        }
    }

    /** Batch write/freeze every current result hit. */
    fun batchWrite(value: String, freeze: Boolean) {
        if (Session.pid < 0 || Session.count <= 0) {
            Session.status = "No results to batch-write"; return
        }
        val cmd = (if (freeze) "freezeall" else "writeall") +
            " ${Session.scanType} ${value.trim()}"
        run(cmd, if (freeze) "Freezing all…" else "Writing all…") { r ->
            val n = parseCount(r)
            Session.status = (if (freeze) "Froze " else "Wrote ") +
                "$n results = ${value.trim()}"
            if (freeze) syncFrozen()
            loadResults(silent = true)
        }
    }

    /** Multi-level pointer chain scan; rows: addr, offs, region, moduleRef. */
    fun ptrChainScan(addr: String, depth: Int, cb: (List<List<String>>) -> Unit) {
        run("ptrchain 0x$addr ${Session.region} $depth", "Pointer chain scan (depth $depth)…") { r ->
            Session.status = "Pointer chains: ${parseCount(r)} (module-backed first)"
            cb(r.drop(1).map { it.split("\t") })
        }
    }

    /** Walk a saved pointer chain to its live address. */
    fun resolveChain(entry: SavedEntry, cb: (String?) -> Unit) {
        if (entry.chain.isEmpty()) { resolveModule(entry, cb); return }
        val offs = entry.chain.split(",").mapNotNull { it.toLongOrNull(16) }
        if (offs.isEmpty()) { cb(null); return }
        resolveModule(entry) { base ->
            val baseAddr = base?.toLongOrNull(16)
            if (baseAddr == null) { cb(null); return@resolveModule }
            fun step(addr: Long, i: Int) {
                if (i >= offs.lastIndex) {
                    cb((addr + offs[i]).toString(16)); return
                }
                read((addr + offs[i]).toString(16), "i64") { v ->
                    val next = v?.toLongOrNull()
                    if (next == null || next == 0L) cb(null) else step(next, i + 1)
                }
            }
            step(baseAddr, 0)
        }
    }

    private var monitorRunning = false
    private var reattaching = false
    /** Saved entries frozen in the current process, snapshotted while it
     *  lives so their freezes can be restored after a restart. Raw frozen
     *  addresses cannot be restored — ASLR moves them — so only entries
     *  that re-resolve via module/chain are kept. */
    private var frozenSavedSnapshot: List<SavedEntry> = emptyList()
    private var waitingAnnounced = false

    private fun snapshotFrozenSaved() {
        if (Session.frozen.isEmpty()) { frozenSavedSnapshot = emptyList(); return }
        val mine = Session.saved.toList().filter {
            it.matchesCurrent() && (it.module.isNotEmpty() || it.chain.isNotEmpty())
        }
        if (mine.isEmpty()) { frozenSavedSnapshot = emptyList(); return }
        val found = ArrayList<SavedEntry>()
        var pending = mine.size
        mine.forEach { e ->
            resolveChain(e) { addr ->
                if (addr != null && addr in Session.frozen) found.add(e)
                if (--pending == 0) frozenSavedSnapshot = found
            }
        }
    }

    private fun restoreFrozenSaved() {
        val restore = frozenSavedSnapshot
        if (restore.isEmpty()) return
        restore.forEach { e ->
            resolveChain(e) { addr ->
                if (addr != null) write(addr, e.type, e.value, e.key, freeze = true)
            }
        }
        Session.status = "Reattached — restoring ${restore.size} frozen saved " +
            if (restore.size == 1) "entry" else "entries"
    }

    /**
     * Auto-reattach: while attached, poll the helper every 4s; if the
     * target died and the same package reappears, attach to it again and
     * restore freezes of saved entries that re-resolve. Toggle in
     * Settings > Engine.
     */
    fun startReattachMonitor() {
        if (monitorRunning) return
        monitorRunning = true
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        fun tick() {
            handler.postDelayed({ tick() }, 4000)
            if (!prefs.autoReattach || Session.pid < 0 || reattaching ||
                Session.busy || !Session.connected) return
            engine.async("alive") { r, _ ->
                if (!Engine.isOk(r)) return@async
                if (r[0].contains(" 1")) {
                    waitingAnnounced = false
                    snapshotFrozenSaved()
                    return@async
                }
                val pkg = Session.procPkg
                if (pkg.isEmpty()) return@async
                reattaching = true
                if (!waitingAnnounced) {
                    waitingAnnounced = true
                    Session.status = "${Session.procName} closed — waiting for it to return…"
                }
                loadProcesses(quiet = true, onError = { reattaching = false }) { procs ->
                    reattaching = false
                    val back = procs.firstOrNull { it.pkg == pkg && it.suffix.isEmpty() }
                        ?: procs.firstOrNull { it.pkg == pkg }
                    if (back != null && back.pid != Session.pid) {
                        waitingAnnounced = false
                        attach(back)
                        // attach() is async; restore once it lands. The
                        // helper rejects writes until the new pid is set,
                        // so poll briefly instead of racing it.
                        var tries = 0
                        fun awaitAttach() {
                            if (Session.pid == back.pid && !Session.busy) {
                                restoreFrozenSaved()
                            } else if (++tries <= 20) {
                                handler.postDelayed({ awaitAttach() }, 250)
                            }
                        }
                        handler.postDelayed({ awaitAttach() }, 250)
                    }
                }
            }
        }
        tick()
    }

    fun applyFreezeInterval() {
        if (Session.connected) engine.async("freezeinterval ${prefs.freezeMs}") { _, _ -> }
    }

    private var timeScaleInFlight = false
    private var pendingTimeScale: Pair<Boolean, Float>? = null

    /**
     * Toggle or update the in-process ARM64 time scale multiplier.
     * Coalesces rapid slider drags so only the latest target scale is dispatched.
     */
    fun setTimeScale(enabled: Boolean, scale: Float = Session.timeScale) {
        val clamped = Prefs.clampTimeScale(scale)
        Session.timeScale = clamped
        prefs.updateTimeScale(clamped)

        if (enabled && Session.pid < 0) {
            Session.timeScaleEnabled = false
            Session.timeScaleNote = "Select a process first"
            Session.status = "Select a process before enabling time scale"
            return
        }

        Session.timeScaleEnabled = enabled
        if (Session.pid < 0) {
            Session.timeScaleHooks = 0
            Session.timeScaleNote = ""
            return
        }

        if (timeScaleInFlight) {
            pendingTimeScale = enabled to clamped
            return
        }
        dispatchTimeScale(enabled, clamped)
    }

    private fun dispatchTimeScale(enabled: Boolean, scale: Float) {
        timeScaleInFlight = true
        val effective = if (enabled) Prefs.formatTimeScale(scale) else "1.0"
        engine.async("timescale $effective") { r, e ->
            timeScaleInFlight = false
            if (Engine.isOk(r)) {
                Session.connected = true
                val hdr = r.firstOrNull().orEmpty()
                val hooks = hdr.substringAfter("hooks=", "").trim().toIntOrNull() ?: Session.timeScaleHooks
                Session.timeScaleHooks = hooks
                Session.timeScaleNote = if (enabled) {
                    if (hooks > 0) "Active · $hooks hooks" else "Active · injected"
                } else ""
                Session.status = if (enabled) {
                    "Time scale ${Prefs.formatTimeScale(scale)}× ($hooks hooks)"
                } else {
                    "Time scale off (1.0×)"
                }
            } else {
                val msg = Engine.errOf(r, e)
                if (enabled) Session.timeScaleEnabled = false
                Session.timeScaleNote = msg
                Session.status = "Time scale error: $msg"
            }
            val next = pendingTimeScale
            pendingTimeScale = null
            if (next != null) {
                dispatchTimeScale(next.first, next.second)
            }
        }
    }

    /**
     * Small script console: one command per line, run sequentially against
     * the helper. Lines: read/write/freeze/unfreeze 0xADDR type [value] [key],
     * search type region mode [value] [extra], refine mode [value] [extra],
     * count, results [n], sleep ms, print text, # comment.
     */
    fun runScript(script: String) {
        if (Session.scriptRunning) return
        val lines = script.lines().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        if (lines.isEmpty()) { Session.scriptOutput = "Nothing to run"; return }
        Session.scriptRunning = true
        Session.scriptOutput = ""
        fun out(s: String) {
            Session.scriptOutput =
                (Session.scriptOutput + s + "\n").takeLast(8000)
        }
        fun step(i: Int) {
            if (i >= lines.size) {
                Session.scriptRunning = false
                out("— done —")
                loadResults(silent = true)
                return
            }
            val line = lines[i]
            val tok = line.split(Regex("\\s+"))
            when (tok[0]) {
                "print" -> { out(line.removePrefix("print").trim()); step(i + 1) }
                "sleep" -> {
                    val ms = tok.getOrNull(1)?.toLongOrNull()?.coerceIn(0, 10000) ?: 0
                    android.os.Handler(android.os.Looper.getMainLooper())
                        .postDelayed({ step(i + 1) }, ms)
                }
                "read", "write", "freeze", "unfreeze", "count", "results",
                "search", "refine", "timescale", "timescalestatus",
                "watch", "codepatch", "coderestore", "codelist" -> {
                    val cmd = when (tok[0]) {
                        "search" -> {
                            // search type region mode [value] [extra]
                            if (tok.size < 4) null
                            else if (tok[3] in listOf("aob", "text"))
                                "${tok[3]} ${tok[2]} " + tok.drop(4).joinToString(" ")
                            else "scan ${tok[1]} ${tok[2]} ${tok[3]} " +
                                tok.drop(4).joinToString(" ")
                        }
                        "results" -> "results 0 ${tok.getOrNull(1) ?: "20"}"
                        else -> line
                    }
                    if (cmd == null) {
                        out("✗ $line — usage: search type region mode [value] [extra]")
                        step(i + 1)
                    } else {
                        out("> $line")
                        engine.async(cmd.trim()) { r, e ->
                            if (Engine.isOk(r)) r.take(25).forEach { out(it) }
                            else out("✗ " + Engine.errOf(r, e))
                            if (tok[0] == "search" || tok[0] == "refine")
                                Session.count = parseCount(r ?: emptyList())
                            step(i + 1)
                        }
                    }
                }
                else -> {
                    out("✗ unknown command: ${tok[0]}")
                    step(i + 1)
                }
            }
        }
        step(0)
    }

    /** ARM64 hardware watchpoint: capture instructions that write to [addr]. */
    fun watchWrites(addr: String, sec: Int = 6, cb: (List<WatchEntry>) -> Unit) {
        if (Session.pid < 0) { Session.status = "Select a process first"; return }
        run("watch 0x$addr $sec", "Watching writes to 0x$addr (${sec}s) — trigger the change in game…") { r ->
            val out = ArrayList<WatchEntry>()
            for (i in 1 until r.size) {
                val tok = r[i].trim().split(Regex("\\s+"))
                if (tok.size < 7) continue
                val pc = tok[0].removePrefix("0x").lowercase()
                val insn = tok[1]
                val count = tok.last().toIntOrNull() ?: 1
                val x8 = tok[tok.size - 2]
                val x1 = tok[tok.size - 3]
                val x0 = tok[tok.size - 4]
                val modRef = tok.subList(2, tok.size - 4).joinToString(" ")
                out.add(WatchEntry(pc, insn, modRef, x0, x1, x8, count))
            }
            Session.watchRows.clear()
            Session.watchRows.addAll(out)
            Session.status = if (out.isEmpty()) {
                "No writes captured in ${sec}s — trigger the action in game while watching"
            } else {
                "Captured ${out.size} writer(s) — tap NOP to disable or Restore to undo"
            }
            cb(out)
        }
    }

    /** Patch an ARM64 instruction at [pcAddr] with NOP (1f2003d5). */
    fun codePatchNop(pcAddr: String, onDone: () -> Unit = {}) {
        if (Session.pid < 0) return
        val pc = pcAddr.removePrefix("0x").lowercase()
        run("codepatch 0x$pc 1f2003d5", "Patching 0x$pc → NOP…") {
            if (pc !in Session.patchedCode) Session.patchedCode.add(pc)
            Session.status = "Patched 0x$pc → ARM64 NOP (1f2003d5)"
            onDone()
        }
    }

    /** Restore original ARM64 instruction bytes at [pcAddr]. */
    fun codeRestore(pcAddr: String, onDone: () -> Unit = {}) {
        if (Session.pid < 0) return
        val pc = pcAddr.removePrefix("0x").lowercase()
        run("coderestore 0x$pc", "Restoring 0x$pc…") {
            Session.patchedCode.remove(pc)
            Session.status = "Restored original instruction at 0x$pc"
            onDone()
        }
    }

    private fun parseCount(r: List<String>): Long =
        r.firstOrNull()?.removePrefix("OK")?.trim()?.split(" ")?.firstOrNull()?.toLongOrNull() ?: -1L
}
