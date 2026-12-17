package com.aiagent.os

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.aiagent.os.agent.AgentLogBus
import com.aiagent.os.data.AgentPreferences
import com.aiagent.os.service.FloatingOverlayService
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: AgentPreferences
    private val languages = listOf("العربية (العراق) - ar-IQ" to "ar-IQ", "العربية (عام) - ar-SA" to "ar-SA", "English (US) - en-US" to "en-US")

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val micGranted = result[Manifest.permission.RECORD_AUDIO] == true
        Toast.makeText(
            this,
            if (micGranted) "تم تفعيل صلاحية الميكروفون" else "تم رفض صلاحية الميكروفون",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = AgentPreferences(this)

        val etApiKey = findViewById<EditText>(R.id.etApiKey)
        val spLanguage = findViewById<Spinner>(R.id.spLanguage)
        val btnSaveSettings = findViewById<Button>(R.id.btnSaveSettings)
        val btnPermMic = findViewById<Button>(R.id.btnPermMic)
        val btnPermOverlay = findViewById<Button>(R.id.btnPermOverlay)
        val btnPermAccessibility = findViewById<Button>(R.id.btnPermAccessibility)
        val btnStartOverlay = findViewById<Button>(R.id.btnStartOverlay)
        val btnStopOverlay = findViewById<Button>(R.id.btnStopOverlay)
        val etTestCommand = findViewById<EditText>(R.id.etTestCommand)
        val btnRunTestCommand = findViewById<Button>(R.id.btnRunTestCommand)
        val tvLogs = findViewById<TextView>(R.id.tvLogs)

        etApiKey.setText(prefs.apiKey)

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, languages.map { it.first })
        spLanguage.adapter = adapter
        val savedIdx = languages.indexOfFirst { it.second == prefs.speechLanguage }.coerceAtLeast(0)
        spLanguage.setSelection(savedIdx)

        btnSaveSettings.setOnClickListener {
            prefs.apiKey = etApiKey.text.toString()
            prefs.speechLanguage = languages[spLanguage.selectedItemPosition].second
            Toast.makeText(this, "تم حفظ الإعدادات بنجاح", Toast.LENGTH_SHORT).show()
            AgentLogBus.log("تم تحديث مفتاح API ولغة الصوت (${prefs.speechLanguage}).")
        }

        btnPermMic.setOnClickListener {
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            micPermissionLauncher.launch(perms.toTypedArray())
        }

        btnPermOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "صلاحية الظهور فوق التطبيقات مفعّلة مسبقاً", Toast.LENGTH_SHORT).show()
            }
        }

        btnPermAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnStartOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "يرجى تفعيل صلاحية الظهور فوق التطبيقات أولاً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "يرجى تفعيل صلاحية الميكروفون أولاً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val intent = Intent(this, FloatingOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }

        btnStopOverlay.setOnClickListener {
            stopService(Intent(this, FloatingOverlayService::class.java))
        }

        btnRunTestCommand.setOnClickListener {
            val cmd = etTestCommand.text.toString().trim()
            if (cmd.isBlank()) return@setOnClickListener
            val intent = Intent(this, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_RUN_TEXT_COMMAND
                putExtra(FloatingOverlayService.EXTRA_COMMAND_TEXT, cmd)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }

        lifecycleScope.launch {
            AgentLogBus.logs.collect { list ->
                tvLogs.text = list.joinToString("\n")
            }
        }
    }
}
