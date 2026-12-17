package com.aiagent.os.agent

import android.graphics.Rect

data class UiElement(
    val index: Int,
    val className: String,
    val text: String,
    val contentDescription: String,
    val resourceId: String,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val bounds: Rect
) {
    fun centerX(): Int = bounds.centerX()
    fun centerY(): Int = bounds.centerY()

    fun toPromptLine(): String {
        val flags = buildList {
            if (isClickable) add("clickable")
            if (isEditable) add("editable")
            if (isScrollable) add("scrollable")
        }.joinToString(",")

        val label = when {
            text.isNotBlank() && contentDescription.isNotBlank() && text != contentDescription -> "$text | $contentDescription"
            text.isNotBlank() -> text
            else -> contentDescription
        }.take(120)

        return "[$index] $className ($flags) text=\"$label\" center=(${centerX()},${centerY()})"
    }
}

data class ScreenSnapshot(
    val packageName: String,
    val elements: List<UiElement>
) {
    fun toPromptText(): String {
        val header = "Current App Package: $packageName\nDisplayed UI Elements (${elements.size}):"
        val body = elements.joinToString("\n") { it.toPromptLine() }
        return "$header\n$body"
    }
}

data class AgentAction(
    val action: String,
    val targetIndex: Int? = null,
    val x: Int? = null,
    val y: Int? = null,
    val text: String? = null,
    val direction: String? = null,
    val appName: String? = null,
    val thought: String = "",
    val message: String = ""
)
