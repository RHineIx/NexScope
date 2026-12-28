package dev.rhineix.nexscope

// Host test for the process-picker predicate (ProcFilter.kt).
// Compile together with ProcFilter.kt and run dev.rhineix.nexscope.FilterTestKt.
// Rows mirror Rhine's v2.0.1 screenshots: system/vendor processes that leaked
// into the user-apps list because they carry app-range uids.
private var fails = 0
private var total = 0

private fun check(name: String, actual: Boolean, expected: Boolean) {
    total++
    val ok = actual == expected
    if (!ok) fails++
    println((if (ok) "PASS " else "FAIL ") + name + " -> " + actual)
}

fun main() {
    // name, uid, pkg, installed, system, updatedSystem, expected user app
    check("game uid>=10000 installed", isUserApp(10234, "com.king.royalmatch", true, false, false), true)
    check("nexquest", isUserApp(10301, "dev.rhineix.nexquest", true, false, false), true)
    check("subprocess main pkg", isUserApp(10234, "com.king.royalmatch", true, false, false), true)
    check("updated system app counts as user", isUserApp(10123, "com.android.chrome", true, true, true), true)
    check(".qms daemon app-range uid", isUserApp(10087, ".qms", false, false, false), false)
    check(".qtidataservices daemon", isUserApp(10088, ".qtidataservices", false, false, false), false)
    check("chrome_zygote_native not installed", isUserApp(10123, "com.android.chrome_zygote_native", false, false, false), false)
    check("com.qti.phone system app", isUserApp(10091, "com.qti.phone", true, true, false), false)
    check("EmergencyLocServices system app", isUserApp(10092, "com.qualcomm.location", true, true, false), false)
    check("QCC system app", isUserApp(10093, "com.qti.qcc", true, true, false), false)
    check("low uid daemon", isUserApp(1000, "system_server", false, false, false), false)
    check("root process", isUserApp(0, "/data/adb/ksu/bin/busybox", false, false, false), false)
    check("uid -1 unknown", isUserApp(-1, "com.example.game", true, false, false), false)
    check("packageLike plain name", isPackageLike("busybox"), false)
    check("packageLike leading dot", isPackageLike(".qms"), false)
    check("packageLike empty segment", isPackageLike("com..game"), false)
    check("packageLike normal", isPackageLike("com.example.game_2"), true)
    println("filter test: " + (total - fails) + "/" + total + " PASS")
    if (fails > 0) kotlin.system.exitProcess(1)
}
