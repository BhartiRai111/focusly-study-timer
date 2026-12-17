package app.focusly

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager

/**
 * During a focus session:
 *  - sends the user home when an app that is not allowed comes to the front (block-list or allow-list mode);
 *  - optionally leaves the YouTube Shorts player (opt-in, checks only the YouTube screen, on device).
 * Nothing is stored or sent anywhere.
 */
class BlockerAccessibilityService : AccessibilityService() {
    private val prefs by lazy { Prefs(this) }
    private var lastBlockAt = 0L
    private var lastShortsCheck = 0L

    /** Apps that must never be blocked in allow-list mode, so the user cannot lock themselves out. */
    private val alwaysAllowed: Set<String> by lazy {
        val set = mutableSetOf(
            packageName, "android", "com.android.systemui", "com.android.settings",
            "com.google.android.gms", "com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.google.android.permissioncontroller", "com.android.permissioncontroller",
            "com.android.dialer", "com.google.android.dialer", "com.android.emergency", "com.google.android.apps.safetyhub",
        )
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        packageManager.queryIntentActivities(home, 0).forEach { set += it.activityInfo.packageName }
        getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.forEach { set += it.packageName }
        set
    }

    private fun isBlocked(pkg: String): Boolean =
        if (prefs.allowMode) pkg !in prefs.allowlist && pkg !in alwaysAllowed else pkg in prefs.blocklist

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return
        if (!prefs.isFocusActive()) return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isBlocked(pkg)) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastBlockAt < 1000) return
            lastBlockAt = now
            performGlobalAction(GLOBAL_ACTION_HOME)
            startActivity(
                Intent(this, BlockedActivity::class.java)
                    .putExtra(BlockedActivity.EXTRA_PACKAGE, pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            return
        }

        if (pkg == YOUTUBE && prefs.blockYoutubeShorts) checkShorts()
    }

    /** Best effort: YouTube can rename these view ids in an update, in which case Shorts simply stops being detected. */
    private fun checkShorts() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastShortsCheck < 500) return
        lastShortsCheck = now
        val root = rootInActiveWindow ?: return
        try {
            val inShorts = SHORTS_IDS.any { root.findAccessibilityNodeInfosByViewId("$YOUTUBE:id/$it").isNotEmpty() }
            if (inShorts) performGlobalAction(GLOBAL_ACTION_BACK)
        } finally {
            @Suppress("DEPRECATION") root.recycle()
        }
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val YOUTUBE = "com.google.android.youtube"
        private val SHORTS_IDS = listOf("reel_player_page_container", "reel_recycler", "reel_watch_player")
    }
}
