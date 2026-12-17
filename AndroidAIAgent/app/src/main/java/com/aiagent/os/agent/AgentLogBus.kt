package com.aiagent.os.agent

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object AgentLogBus {
    private val _logs = MutableStateFlow(listOf("تم تشغيل سجل وكيل أندرويد الذكي."))
    val logs: StateFlow<List<String>> = _logs

    fun log(message: String) {
        val updated = (_logs.value + message).takeLast(30)
        _logs.value = updated
    }
}
