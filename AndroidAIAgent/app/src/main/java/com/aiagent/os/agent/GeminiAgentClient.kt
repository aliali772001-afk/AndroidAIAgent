package com.aiagent.os.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class GeminiAgentClient(
    private val apiKey: String,
    private val modelName: String = "gemini-2.5-flash"
) {

    private val systemInstruction = """
أنت وكيل ذكاء اصطناعي متقدم مدمج بنظام التشغيل أندرويد.
مهمتك هي المراقبة المستمرة للشاشة، تحليل واجهة المستخدم، وفهم الأوامر الصوتية للمستخدم.
حدد العناصر المعروضة بدقة باستخدام الفهرس [index] أو الإحداثيات (x, y)، وترجم الطلبات اللفظية إلى إجراءات مباشرة على النظام.

يجب أن ترد دائماً بصيغة JSON فقط بهذا الهيكل الدقيق:
{
  "thought": "تفكير مختصر يوضح ما تراه على الشاشة وما ستفعله الآن",
  "action": "tap | type | scroll | open_app | back | home | recents | done | ask",
  "target_index": 0,
  "x": 540,
  "y": 1200,
  "text": "النص المطلوب كتابته إذا كان الإجراء type",
  "direction": "down | up | left | right",
  "app_name": "اسم التطبيق المطلوب فتحه إذا كان الإجراء open_app",
  "message": "رسالة قصيرة تُنطق للمستخدم عند done أو ask"
}

قواعد مهمة:
1. نفذ خطوة واحدة دقيقة في كل رد.
2. إذا أراد المستخدم فتح تطبيق غير ظاهر على الشاشة استخدم action="open_app" وضع اسم التطبيق في app_name.
3. للكتابة داخل حقل نصي، تأكد أولاً أن الحقل editable واستخدم action="type" مع target_index و text.
4. إذا اكتمل طلب المستخدم، أرجع action="done" مع رسالة عربية مختصرة.
5. إذا كان الطلب غامضاً أو خطيراً (مثل تأكيد دفع مالي أو حذف نهائي)، أرجع action="ask" واطلب تأكيد المستخدم.
""".trimIndent()

    suspend fun decideNextAction(
        userCommand: String,
        snapshot: ScreenSnapshot,
        history: List<String>
    ): AgentAction = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AgentAction(
                action = "ask",
                message = "يرجى إضافة مفتاح Gemini API أولاً من إعدادات التطبيق."
            )
        }

        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent?key=$apiKey")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connectTimeout = 15000
            readTimeout = 25000
            doOutput = true
        }

        val historyText = if (history.isEmpty()) "لا يوجد إجراءات سابقة." else history.joinToString("\n")
        val userPrompt = """
الأمر الصوتي للمستخدم: "$userCommand"

سجل الخطوات السابقة في هذه المهمة:
$historyText

الحالة الحالية للشاشة:
${snapshot.toPromptText()}

ما هو الإجراء التالي؟ أرجع JSON فقط.
""".trimIndent()

        val payload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.1)
                    .put("responseMimeType", "application/json")
            )
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

        val statusCode = conn.responseCode
        val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
        val responseBody = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        conn.disconnect()

        if (statusCode !in 200..299) {
            throw RuntimeException("Gemini API Error ($statusCode): ${responseBody.take(300)}")
        }

        val root = JSONObject(responseBody)
        val rawText = root
            .getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val obj = JSONObject(rawText)
        AgentAction(
            action = obj.optString("action", "ask").lowercase(),
            targetIndex = if (obj.has("target_index") && !obj.isNull("target_index")) obj.optInt("target_index") else null,
            x = if (obj.has("x") && !obj.isNull("x")) obj.optInt("x") else null,
            y = if (obj.has("y") && !obj.isNull("y")) obj.optInt("y") else null,
            text = if (obj.has("text") && !obj.isNull("text")) obj.optString("text") else null,
            direction = if (obj.has("direction") && !obj.isNull("direction")) obj.optString("direction") else null,
            appName = if (obj.has("app_name") && !obj.isNull("app_name")) obj.optString("app_name") else null,
            thought = obj.optString("thought", ""),
            message = obj.optString("message", "")
        )
    }
}
