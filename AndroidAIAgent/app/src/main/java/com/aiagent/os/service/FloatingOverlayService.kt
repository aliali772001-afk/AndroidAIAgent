package com.aiagent.os.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.aiagent.os.R
import com.aiagent.os.agent.AgentLogBus
import com.aiagent.os.agent.AgentOrchestrator
import com.aiagent.os.agent.GeminiAgentClient
import com.aiagent.os.data.AgentPreferences
import com.aiagent.os.voice.VoiceCommandManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var btnBubble: TextView
    private lateinit var tvStatus: TextView
    private lateinit var prefs: AgentPreferences
    private lateinit var voiceManager: VoiceCommandManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var activeOrchestrator: AgentOrchestrator? = null
    private var isListening = false

    companion object {
        const val ACTION_RUN_TEXT_COMMAND = "com.aiagent.os.ACTION_RUN_TEXT_COMMAND"
        const val EXTRA_COMMAND_TEXT = "extra_command_text"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = AgentPreferences(this)
        startForeground(101, createNotification())

        voiceManager = VoiceCommandManager(
            context = this,
            onResult = { command ->
                isListening = false
                setBubbleState(BubbleState.WORKING, "جاري التنفيذ...")
                runAgentTask(command)
            },
            onError = { err ->
                isListening = false
                setBubbleState(BubbleState.IDLE, err)
                AgentLogBus.log(err)
            }
        )

        setupOverlayWindow()
        AgentLogBus.log("تم تشغيل الفقاعة العائمة للوكيل.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RUN_TEXT_COMMAND) {
            val text = intent.getStringExtra(EXTRA_COMMAND_TEXT).orEmpty()
            if (text.isNotBlank()) {
                runAgentTask(text)
            }
        }
        return START_STICKY
    }

    private fun setupOverlayWindow() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_bubble, null)
        btnBubble = overlayView.findViewById(R.id.btnBubble)
        tvStatus = overlayView.findViewById(R.id.tvOverlayStatus)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 320
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var isClick = false

        btnBubble.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    isClick = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) isClick = false
                    params.x = initialX + dx
                    params.y = initialY + dy
                    windowManager.updateViewLayout(overlayView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isClick) {
                        handleBubbleClick()
                    }
                    true
                }
                else -> false
            }
        }

        btnBubble.setOnLongClickListener {
            activeOrchestrator?.cancel()
            voiceManager.stopListening()
            isListening = false
            setBubbleState(BubbleState.IDLE, "تم الإيقاف")
            true
        }

        windowManager.addView(overlayView, params)
    }

    private fun handleBubbleClick() {
        if (isListening) {
            voiceManager.stopListening()
            isListening = false
            setBubbleState(BubbleState.IDLE, "")
        } else {
            isListening = true
            setBubbleState(BubbleState.LISTENING, "أسمعك...")
            voiceManager.startListening(prefs.speechLanguage)
        }
    }

    private fun runAgentTask(command: String) {
        activeOrchestrator?.cancel()
        val client = GeminiAgentClient(prefs.apiKey, prefs.modelName)
        val orchestrator = AgentOrchestrator(
            geminiClient = client,
            onStatusUpdate = { status ->
                scope.launch {
                    setBubbleState(
                        if (status.contains("تحليل") || status.contains("جاري")) BubbleState.WORKING else BubbleState.IDLE,
                        status
                    )
                }
            },
            onSpeak = { text ->
                voiceManager.speak(text)
            }
        )
        activeOrchestrator = orchestrator

        scope.launch {
            orchestrator.executeCommand(command)
        }
    }

    private enum class BubbleState { IDLE, LISTENING, WORKING }

    private fun setBubbleState(state: BubbleState, statusText: String) {
        val bgRes = when (state) {
            BubbleState.IDLE -> R.drawable.bg_bubble_idle
            BubbleState.LISTENING -> R.drawable.bg_bubble_listening
            BubbleState.WORKING -> R.drawable.bg_bubble_working
        }
        btnBubble.setBackgroundResource(bgRes)
        if (statusText.isBlank()) {
            tvStatus.visibility = View.GONE
        } else {
            tvStatus.visibility = View.VISIBLE
            tvStatus.text = statusText
        }
    }

    private fun createNotification(): Notification {
        val channelId = "ai_agent_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "وكيل أندرويد الذكي",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("وكيل أندرويد الذكي نشط")
            .setContentText("اضغط على الفقاعة العائمة لإصدار أمر صوتي.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        activeOrchestrator?.cancel()
        voiceManager.release()
        scope.cancel()
        if (::overlayView.isInitialized) {
            windowManager.removeView(overlayView)
        }
        AgentLogBus.log("تم إيقاف الفقاعة العائمة.")
    }
}
