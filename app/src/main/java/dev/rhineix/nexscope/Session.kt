package dev.rhineix.nexscope

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class HitRow(val addr: String, val value: String, val region: String, val key: String)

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
/** label is appended last in the persisted format; old entries load with "". */
data class SavedEntry(
    val addr: String, val type: String, val value: String, val proc: String,
    val key: String = "0", val label: String = "",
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
    /** Last test write (addr to original value) for one-tap Restore. */
    var testAddr by mutableStateOf<String?>(null)
    var testOriginal by mutableStateOf<String?>(null)
    val saved = mutableStateListOf<SavedEntry>()
    var overlayRunning by mutableStateOf(false)

    val types = listOf("i32", "f32", "i64", "f64", "i16", "i8")
    // "game" = anon + heap + writable data segments + ashmem (where game
    // values live); the rest are the raw region classes.
    val regions = listOf("game", "anon", "heap", "all", "libs", "stack", "code")

    fun initDefaults(prefs: Prefs) {
        if (pid < 0) {
            type = prefs.defaultType
            region = prefs.defaultRegion
            scanType = type
        }
    }

    fun loadSaved(prefs: Prefs) {
        saved.clear()
        prefs.savedRaw().split("\n").forEach { line ->
            val p = line.split("|")
            if (p.size >= 4) saved.add(
                SavedEntry(p[0], p[1], p[2], p[3], p.getOrElse(4) { "0" }, p.getOrElse(5) { "" })
            )
        }
    }

    fun storeSaved(prefs: Prefs) {
        prefs.storeSavedRaw(saved.joinToString("\n") {
            listOf(it.addr, it.type, it.value, it.proc, it.key,
                it.label.replace("|", " ").replace("\n", " ").trim()).joinToString("|")
        })
    }
}

/** Thin wrapper over the Java Engine with Compose-state updates. */
class Actions(private val ctx: Context) {
    private val engine: Engine = Engine.get(ctx)
    private val prefs: Prefs = Prefs.get(ctx)

    private fun run(cmd: String, working: String, onOk: (List<String>) -> Unit = {}) {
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
            }
        }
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

    fun loadProcesses(cb: (List<ProcInfo>) -> Unit) {
        run("list", "Loading processes…") { r ->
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
            Session.status = if (Session.pid >= 0) "Attached to ${Session.procName}" else "Root helper connected"
            cb(out)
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
        Session.testAddr = null
        Session.testOriginal = null
        Session.status = "Attached to ${Session.procName} (pid ${pi.pid})"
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
            else -> "scan ${Session.type} ${Session.region} exact $v"
        } + scanOptions()
        Session.scanType = Session.type
        Session.addressMode = false
        Session.matchValue = when (mode) {
            "exact", "fuzzy", "xor", "xorauto" -> v
            else -> null
        }
        run(cmd, "Searching ${Session.type}/${Session.region}…") { r ->
            Session.count = parseCount(r)
            Session.selected = null
            val truncated = r.firstOrNull()?.contains("truncated") == true
            Session.status = when {
                Session.count == 0L -> "0 results — check the type (health/HP is usually f32) and region"
                mode == "xorauto" -> "${Session.count} encrypted candidates — change the value in game, then Refine = new value"
                mode == "exact" && Session.count > 20 ->
                    "${Session.count} found — change the value in game (one move), then tap Decreased or Refine = new value. " +
                        "If it never isolates, the value may be obscured: try XOR auto."
                else -> "${Session.count} results — change the value in game, then refine"
            } + if (truncated) " (scan hit the results cap — refine or raise Max results)" else ""
            loadResults()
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
        val cmd = "results 0 $limit" + if (match != null) " match=$match" else ""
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
                    p.getOrElse(2) { "" }, p.getOrElse(3) { "0" }))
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

    fun write(addr: String, type: String, value: String, key: String = "0", freeze: Boolean = false) {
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

    fun applyFreezeInterval() {
        if (Session.connected) engine.async("freezeinterval ${prefs.freezeMs}") { _, _ -> }
    }

    private fun parseCount(r: List<String>): Long =
        r.firstOrNull()?.removePrefix("OK")?.trim()?.split(" ")?.firstOrNull()?.toLongOrNull() ?: -1L
}
