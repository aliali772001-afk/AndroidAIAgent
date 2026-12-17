package com.aiagent.os.agent

import com.aiagent.os.service.AgentAccessibilityService
import kotlinx.coroutines.delay

class AgentOrchestrator(
    private val geminiClient: GeminiAgentClient,
    private val onStatusUpdate: (String) -> Unit,
    private val onSpeak: (String) -> Unit
) {
    @Volatile
    private var cancelled = false

    fun cancel() {
        cancelled = true
    }

    suspend fun executeCommand(command: String, maxSteps: Int = 6) {
        cancelled = false
        val service = AgentAccessibilityService.instance
        if (service == null) {
            val msg = "يرجى تفعيل خدمة إمكانية الوصول (Accessibility) أولاً."
            AgentLogBus.log(msg)
            onStatusUpdate(msg)
            onSpeak(msg)
            return
        }

        val history = mutableListOf<String>()
        AgentLogBus.log("أمر جديد: $command")

        for (step in 1..maxSteps) {
            if (cancelled) {
                AgentLogBus.log("تم إيقاف المهمة من قبل المستخدم.")
                onStatusUpdate("متوقف")
                return
            }

            onStatusUpdate("تحليل الشاشة ($step/$maxSteps)...")
            val snapshot = service.captureScreenSnapshot()

            val decision = try {
                geminiClient.decideNextAction(command, snapshot, history)
            } catch (e: Exception) {
                val err = "خطأ في الاتصال بالنموذج: ${e.message}"
                AgentLogBus.log(err)
                onStatusUpdate("خطأ")
                onSpeak("حدث خطأ أثناء تحليل الشاشة.")
                return
            }

            AgentLogBus.log("[$step] قرار: ${decision.action} | ${decision.thought}")

            when (decision.action) {
                "done" -> {
                    val msg = decision.message.ifBlank { "تم تنفيذ الأمر." }
                    onStatusUpdate("اكتمل")
                    onSpeak(msg)
                    AgentLogBus.log("اكتمل: $msg")
                    return
                }
                "ask" -> {
                    val msg = decision.message.ifBlank { "أحتاج تأكيدك قبل المتابعة." }
                    onStatusUpdate("بانتظار تأكيدك")
                    onSpeak(msg)
                    AgentLogBus.log("توقف للسؤال: $msg")
                    return
                }
                "tap" -> {
                    val ok = when {
                        decision.targetIndex != null -> service.clickElement(decision.targetIndex)
                        decision.x != null && decision.y != null -> service.clickAt(decision.x.toFloat(), decision.y.toFloat())
                        else -> false
                    }
                    history.add("tap target=${decision.targetIndex ?: "(${decision.x},${decision.y})"} ok=$ok")
                }
                "type" -> {
                    val ok = if (decision.targetIndex != null && !decision.text.isNullOrBlank()) {
                        service.typeText(decision.targetIndex, decision.text)
                    } else false
                    history.add("type target=${decision.targetIndex} text='${decision.text}' ok=$ok")
                }
                "scroll" -> {
                    val dir = decision.direction ?: "down"
                    val ok = service.scroll(dir)
                    history.add("scroll dir=$dir ok=$ok")
                }
                "open_app" -> {
                    val app = decision.appName ?: ""
                    val ok = service.openAppByName(app)
                    history.add("open_app '$app' ok=$ok")
                    if (!ok) {
                        val msg = "لم أجد تطبيق $app على جهازك."
                        onSpeak(msg)
                        AgentLogBus.log(msg)
                        onStatusUpdate("لم يُعثر على التطبيق")
                        return
                    }
                }
                "back" -> {
                    service.goBack()
                    history.add("back")
                }
                "home" -> {
                    service.goHome()
                    history.add("home")
                }
                "recents" -> {
                    service.openRecents()
                    history.add("recents")
                }
                else -> {
                    AgentLogBus.log("إجراء غير معروف: ${decision.action}")
                    onStatusUpdate("إجراء غير مدعوم")
                    return
                }
            }

            // انتظر قليلاً حتى تستقر الواجهة بعد التنفيذ
            delay(1300)
        }

        val doneMsg = "انتهى الحد الأقصى للخطوات لهذه المهمة."
        onStatusUpdate(doneMsg)
        onSpeak(doneMsg)
    }
}
