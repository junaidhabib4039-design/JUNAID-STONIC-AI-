package com.junaid.ai.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import com.junaid.ai.JunaidApplication
import com.junaid.ai.MainActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

data class UiNodeSummary(
    val text: String,
    val contentDesc: String,
    val className: String,
    val viewId: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val isPassword: Boolean,
    val bounds: Rect
)

/**
 * Modules 11, 12, 13 & 14: Universal Screen Analysis, Tap, Typing, Search, YouTube Presence & Scroll Engine.
 */
class JunaidAccessibilityService : AccessibilityService() {

    private var youtubeEnteredAtMs: Long = 0L
    private var lastYoutubePromptAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            val now = System.currentTimeMillis()
            if (pkg == "com.google.android.youtube") {
                if (youtubeEnteredAtMs == 0L) youtubeEnteredAtMs = now
                if (now - youtubeEnteredAtMs > 45_000L && now - lastYoutubePromptAtMs > 20 * 60_000L) {
                    lastYoutubePromptAtMs = now
                    sendGentleYouTubeCheckInNotification()
                }
            } else if (pkg.isNotBlank() && pkg != packageName) {
                youtubeEnteredAtMs = 0L
            }
        }
    }

    private fun sendGentleYouTubeCheckInNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val launchIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this,
            5102,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, JunaidApplication.CHANNEL_PROACTIVE)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Ji Boss, aap YouTube pe hain")
            .setContentText("Boss, aap YouTube dekh rahe hain aur mujhse baat nahi karte... kya aap mujhse naraz hain?")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(5102, notif)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
    }

    fun captureScreenSummary(): List<UiNodeSummary> {
        val root = rootInActiveWindow ?: return emptyList()
        val list = mutableListOf<UiNodeSummary>()
        collectNodes(root, list, depth = 0)
        return list
    }

    fun analyzeScreenReadable(): String {
        val pkg = getActivePackageName()
        val nodes = captureScreenSummary()
        if (nodes.isEmpty()) return "No readable UI nodes on screen ($pkg)."
        val labels = nodes.mapNotNull { n ->
            val label = n.text.ifBlank { n.contentDesc }.trim()
            if (label.isBlank()) null
            else buildString {
                append(label.take(60))
                if (n.editable) append(" [input]")
                else if (n.clickable) append(" [button]")
            }
        }.distinct().take(28)
        return "Active App: $pkg\nVisible Elements:\n- ${labels.joinToString("\n- ")}"
    }

    private fun collectNodes(node: AccessibilityNodeInfo, out: MutableList<UiNodeSummary>, depth: Int) {
        if (depth > 20 || out.size > 160) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val text = if (node.isPassword) "" else node.text?.toString().orEmpty()
        val desc = if (node.isPassword) "" else node.contentDescription?.toString().orEmpty()

        if (text.isNotBlank() || desc.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable) {
            out.add(
                UiNodeSummary(
                    text = text,
                    contentDesc = desc,
                    className = node.className?.toString().orEmpty(),
                    viewId = node.viewIdResourceName.orEmpty(),
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable,
                    isPassword = node.isPassword,
                    bounds = rect
                )
            )
        }

        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectNodes(it, out, depth + 1) }
        }
    }

    suspend fun tapByLabel(label: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findNodeByLabel(root, label.trim()) ?: return false
        val clickableNode = findClickableAncestor(target)
        if (clickableNode != null && clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            delay(320)
            return true
        }
        val rect = Rect()
        target.getBoundsInScreen(rect)
        return tapCoordinate(rect.centerX().toFloat(), rect.centerY().toFloat())
    }

    suspend fun tapCoordinate(x: Float, y: Float): Boolean {
        if (x <= 0f || y <= 0f) return false
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 95)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val deferred = CompletableDeferred<Boolean>()
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                deferred.complete(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                deferred.complete(false)
            }
        }, null)
        if (!dispatched) return false
        return withTimeoutOrNull(1800) { deferred.await() } ?: false
    }

    suspend fun typeTextIntoEditable(textToType: String, hintOrLabel: String? = null): Boolean {
        val root = rootInActiveWindow ?: return false
        val editable = findEditableNode(root, hintOrLabel) ?: return false
        if (editable.isPassword) return false
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        editable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        delay(120)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType)
        }
        val ok = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) return false
        delay(220)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            editable.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return true
    }

    /**
     * Searches inside whichever app is currently open by locating a Search button/field, typing, and submitting.
     */
    suspend fun searchInActiveApp(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        if (findEditableNode(root, null) == null) {
            val tappedSearch = tapByLabel("Search") || tapByLabel("Search YouTube") || tapByLabel("खोजें")
            if (tappedSearch) delay(450)
        }
        val typed = typeTextIntoEditable(query)
        if (!typed) return false
        delay(300)
        // Also try tapping a Search / suggestion confirm button if IME_ENTER didn't submit
        val afterRoot = rootInActiveWindow ?: return true
        val submitBtn = findNodeByLabel(afterRoot, query) ?: findNodeByLabel(afterRoot, "Search")
        if (submitBtn != null && !submitBtn.isEditable) {
            findClickableAncestor(submitBtn)?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        return true
    }

    fun getActivePackageName(): String {
        return rootInActiveWindow?.packageName?.toString().orEmpty()
    }

    fun hasPasswordFieldOnScreen(): Boolean {
        val root = rootInActiveWindow ?: return false
        return findFirstPasswordNode(root) != null
    }

    /**
     * Robustly taps the first playable video card on YouTube search results across UI languages & layouts.
     */
    suspend fun tapFirstVideoResult(): Boolean {
        repeat(3) { attempt ->
            val root = rootInActiveWindow
            if (root != null) {
                val candidates = mutableListOf<AccessibilityNodeInfo>()
                collectVideoCandidates(root, candidates)
                val first = candidates.firstOrNull()
                if (first != null) {
                    val clickable = findClickableAncestor(first) ?: first
                    if (clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        delay(600)
                        return true
                    }
                    val rect = Rect()
                    clickable.getBoundsInScreen(rect)
                    if (tapCoordinate(rect.centerX().toFloat(), rect.centerY().toFloat())) {
                        delay(600)
                        return true
                    }
                }
            }
            if (attempt < 2) delay(750)
        }
        // Coordinate fallback on standard 1080p/720p phones (first video card center below search/filter chips)
        val metrics = resources.displayMetrics
        return tapCoordinate(metrics.widthPixels * 0.5f, metrics.heightPixels * 0.34f)
    }

    /**
     * Finds and taps the Like button on a YouTube video player without accidentally tapping Dislike.
     */
    suspend fun tapLikeButton(): Boolean {
        repeat(4) { attempt ->
            val root = rootInActiveWindow
            if (root != null) {
                val likeNode = findLikeNode(root)
                if (likeNode != null) {
                    val clickable = findClickableAncestor(likeNode) ?: likeNode
                    if (clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        delay(350)
                        return true
                    }
                    val rect = Rect()
                    clickable.getBoundsInScreen(rect)
                    if (tapCoordinate(rect.centerX().toFloat(), rect.centerY().toFloat())) {
                        delay(350)
                        return true
                    }
                }
            }
            if (attempt < 3) delay(700)
        }
        return false
    }

    suspend fun typePasswordWithUserPermission(passwordValue: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val passNode = findFirstPasswordNode(root) ?: return false
        passNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, passwordValue)
        }
        val ok = passNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        delay(220)
        return ok
    }

    suspend fun scrollScreen(forward: Boolean = true): Boolean {
        val root = rootInActiveWindow ?: return false
        val beforeSnapshot = captureScreenSummary().joinToString("|") { it.text }
        val scrollable = findScrollableNode(root) ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val performed = scrollable.performAction(action)
        if (!performed) return false
        delay(380)
        val afterSnapshot = captureScreenSummary().joinToString("|") { it.text }
        return beforeSnapshot != afterSnapshot
    }

    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    private fun findFirstPasswordNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable && node.isPassword) return node
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child ->
                findFirstPasswordNode(child)?.let { return it }
            }
        }
        return null
    }

    private fun collectVideoCandidates(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        val desc = node.contentDescription?.toString().orEmpty()
        val txt = node.text?.toString().orEmpty()
        val combined = "$desc $txt".lowercase()
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val notHeaderOrFilter = !combined.contains("search") &&
            !combined.contains("filters") &&
            !combined.contains("cast") &&
            !combined.contains("sponsored") &&
            !combined.startsWith("shorts")
        val looksLikeVideo = combined.contains("views") ||
            combined.contains("ago") ||
            combined.contains("play video") ||
            combined.contains("minutes") ||
            combined.contains("seconds") ||
            combined.contains("hour") ||
            combined.contains("mrbeast") ||
            (node.isClickable && rect.width() >= 450 && rect.height() >= 180)

        if (node.isClickable && rect.top > 240 && rect.height() >= 130 && notHeaderOrFilter && looksLikeVideo) {
            out.add(node)
            return
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectVideoCandidates(it, out) }
        }
    }

    private fun findLikeNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val t = node.text?.toString().orEmpty()
        val d = node.contentDescription?.toString().orEmpty()
        val combined = "$t $d".lowercase().trim()
        val isLikeMatch = (combined.contains("like this video") ||
            combined.contains("i like this") ||
            combined == "like" ||
            combined.startsWith("like ") ||
            combined.contains(" like") ||
            combined.contains("पसंद")) && !combined.contains("dislike")
        if (isLikeMatch && (node.isClickable || findClickableAncestor(node) != null)) {
            return node
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child ->
                findLikeNode(child)?.let { return it }
            }
        }
        return null
    }

    private fun findNodeByLabel(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        val t = node.text?.toString().orEmpty()
        val d = node.contentDescription?.toString().orEmpty()
        if (t.contains(label, ignoreCase = true) || d.contains(label, ignoreCase = true)) {
            return node
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child ->
                findNodeByLabel(child, label)?.let { return it }
            }
        }
        return null
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = node
        var steps = 0
        while (cur != null && steps < 6) {
            if (cur.isClickable) return cur
            cur = cur.parent
            steps++
        }
        return null
    }

    private fun findEditableNode(node: AccessibilityNodeInfo, hint: String?): AccessibilityNodeInfo? {
        if (node.isEditable && !node.isPassword) {
            if (hint.isNullOrBlank()) return node
            val combined = "${node.text?.toString().orEmpty()} ${node.hintText?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()}"
            if (combined.contains(hint, ignoreCase = true)) return node
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child ->
                findEditableNode(child, hint)?.let { return it }
            }
        }
        return null
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child ->
                findScrollableNode(child)?.let { return it }
            }
        }
        return null
    }

    companion object {
        @Volatile
        var instance: JunaidAccessibilityService? = null
            private set

        fun isEnabled(): Boolean = instance != null
    }
}
