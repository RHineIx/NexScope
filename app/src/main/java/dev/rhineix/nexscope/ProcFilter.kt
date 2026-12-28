package dev.rhineix.nexscope

/**
 * Process-picker classification, kept pure (no Android types) so it can be
 * host-tested with sample rows.
 *
 * uid alone cannot separate user apps from system ones: preinstalled vendor
 * apps (EmergencyLocServices, QCC, com.qti.phone…) run with app-range uids
 * (>= 10000), and native daemons can have package-looking names (.qms,
 * com.android.chrome_zygote_native). A user app must therefore also be an
 * installed package and not a system app (updated system apps count as user).
 */
fun isPackageLike(pkg: String): Boolean {
    if (pkg.isEmpty() || !pkg[0].isLetter()) return false
    val segments = pkg.split('.')
    return segments.size >= 2 && segments.all { seg ->
        seg.isNotEmpty() && seg.all { it.isLetterOrDigit() || it == '_' }
    }
}

fun isUserApp(
    uid: Int,
    pkg: String,
    installed: Boolean,
    systemApp: Boolean,
    updatedSystemApp: Boolean,
): Boolean =
    uid >= 10000 && installed && isPackageLike(pkg) && (!systemApp || updatedSystemApp)
