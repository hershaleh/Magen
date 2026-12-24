package app.magen.lock.core

/** Pure rules for the in-app update check (no Android dependencies, unit tested). */
object UpdateCheck {
    /** Release tags look like `build-123`; the number is the app's versionCode. */
    fun codeFromTag(tag: String?): Int? =
        tag?.trim()?.let { Regex("^build-(\\d{1,9})$").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }

    fun isNewer(remoteCode: Int?, currentCode: Int): Boolean = remoteCode != null && remoteCode > currentCode

    /** The only place an update APK is ever fetched from: this project's own release downloads. */
    const val TRUSTED_PREFIX = "https://github.com/hershaleh/Magen/releases/download/"

    fun isTrustedApkUrl(url: String?): Boolean {
        if (url == null) return false
        val u = url.trim()
        if (!u.startsWith(TRUSTED_PREFIX) || !u.endsWith(".apk")) return false
        val rest = u.removePrefix(TRUSTED_PREFIX)
        return rest.length > 4 && !rest.contains("..") && rest.none { it == '?' || it == '#' || it == '@' || it == '\\' || it.isWhitespace() }
    }

    /**
     * The downloaded APK may replace Magen only when both signing-certificate sets are known and the installed
     * app's certificates are all among the new APK's (equal, or the new APK's rotation lineage includes ours). An
     * unknown set on either side is a refusal, never a pass.
     */
    fun sameSigner(installed: Set<String>, downloaded: Set<String>): Boolean =
        installed.isNotEmpty() && downloaded.isNotEmpty() && downloaded.containsAll(installed)
}
