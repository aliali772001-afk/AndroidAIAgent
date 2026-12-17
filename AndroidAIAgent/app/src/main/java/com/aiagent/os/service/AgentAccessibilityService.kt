package com.aiagent.os.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.aiagent.os.agent.AgentLogBus
import com.aiagent.os.agent.ScreenSnapshot
import com.aiagent.os.agent.UiElement

class AgentAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AgentAccessibilityService? = null
            private set

        @Volatile
        var lastPackageName: String = ""
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        AgentLogBus.log("تم ربط خدمة إمكانية الوصول (AccessibilityService).")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (!pkg.isNullOrBlank() && pkg != packageName) {
            lastPackageName = pkg
        }
    }

    override fun onInterrupt() {
        AgentLogBus.log("تمت مقاطعة خدمة إمكانية الوصول.")
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        AgentLogBus.log("تم إيقاف خدمة إمكانية الوصول.")
    }

    fun captureScreenSnapshot(): ScreenSnapshot {
        val root = rootInActiveWindow
        val elements = mutableListOf<UiElement>()
        val nodeMap = mutableListOf<AccessibilityNodeInfo>()

        if (root != null) {
            collectNodes(root, elements, nodeMap)
        }

        val currentPkg = root?.packageName?.toString() ?: lastPackageName
        return ScreenSnapshot(
            packageName = currentPkg,
            elements = elements.take(120)
        )
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<UiElement>,
        nodeMap: MutableList<AccessibilityNodeInfo>
    ) {
        if (node == null || out.size >= 120) return

        val rect = Rect()
        node.getBoundsInScreen(rect)

        val text = node.text?.toString()?.trim() ?: ""
        val desc = node.contentDescription?.toString()?.trim() ?: ""
        val viewId = node.viewIdResourceName ?: ""
        val className = node.className?.toString()?.substringAfterLast('.') ?: "View"

        val isUseful = node.isVisibleToUser &&
            rect.width() > 4 && rect.height() > 4 &&
            (text.isNotBlank() || desc.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable)

        if (isUseful) {
            val index = out.size
            out.add(
                UiElement(
                    index = index,
                    className = className,
                    text = text,
                    contentDescription = desc,
                    resourceId = viewId,
                    isClickable = node.isClickable,
                    isEditable = node.isEditable,
                    isScrollable = node.isScrollable,
                    bounds = rect
                )
            )
            nodeMap.add(node)
        }

        for (i in 0 until node.childCount) {
            collectNodes(node.getChild(i), out, nodeMap)
        }
    }

    fun findNodeByIndex(targetIndex: Int): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val elements = mutableListOf<UiElement>()
        val nodeMap = mutableListOf<AccessibilityNodeInfo>()
        collectNodes(root, elements, nodeMap)
        return nodeMap.getOrNull(targetIndex)
    }

    fun clickAt(x: Float, y: Float, durationMs: Long = 80L): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun clickElement(index: Int): Boolean {
        val node = findNodeByIndex(index) ?: return false
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return clickAt(rect.centerX().toFloat(), rect.centerY().toFloat())
    }

    fun typeText(index: Int, text: String): Boolean {
        val node = findNodeByIndex(index) ?: return false
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scroll(direction: String): Boolean {
        val metrics = resources.displayMetrics
        val cx = metrics.widthPixels / 2f
        val cy = metrics.heightPixels / 2f
        val dx = metrics.widthPixels * 0.35f
        val dy = metrics.heightPixels * 0.30f

        val path = Path().apply {
            when (direction.lowercase()) {
                "down" -> {
                    moveTo(cx, cy + dy)
                    lineTo(cx, cy - dy)
                }
                "up" -> {
                    moveTo(cx, cy - dy)
                    lineTo(cx, cy + dy)
                }
                "left" -> {
                    moveTo(cx - dx, cy)
                    lineTo(cx + dx, cy)
                }
                "right" -> {
                    moveTo(cx + dx, cy)
                    lineTo(cx - dx, cy)
                }
                else -> {
                    moveTo(cx, cy + dy)
                    lineTo(cx, cy - dy)
                }
            }
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 320))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun openAppByName(appName: String): Boolean {
        val pm = packageManager
        val target = appName.trim().lowercase()
        val apps = pm.getInstalledApplications(0)

        val matched = apps.firstOrNull { appInfo ->
            val label = pm.getApplicationLabel(appInfo).toString().lowercase()
            val pkg = appInfo.packageName.lowercase()
            label == target || label.contains(target) || pkg.contains(target)
        } ?: return false

        val intent = pm.getLaunchIntentForPackage(matched.packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return true
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
}
