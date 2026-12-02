package app.magen.lock.core

/** Pure rules for the in-app update check (no Android dependencies, unit tested). */
object UpdateCheck {
    /** Release tags look like `build-123`; the number is the app's versionCode. */
    fun codeFromTag(tag: String?): Int? =
        tag?.trim()?.let { Regex("^build-(\\d{1,9})$").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }

    fun isNewer(remoteCode: Int?, currentCode: Int): Boolean = remoteCode != null && remoteCode > currentCode

    /** Only an https APK from github.com release downloads is ever fetched. */
    fun isTrustedApkUrl(url: String?): Boolean {
        if (url == null) return false
        val u = url.trim()
        return u.startsWith("https://github.com/") && u.contains("/releases/download/") && u.endsWith(".apk")
    }
}
