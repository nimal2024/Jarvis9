package com.nimal.jarvis.v9

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val prefsName = "jarvis_v9_prefs"
    private val keyGithubUrl = "github_update_url"
    private val keyApiKey = "gemini_api_key"
    private val keyTtsEnabled = "tts_enabled"

    private lateinit var faceView: HolographicFaceView
    private lateinit var statusText: TextView
    private lateinit var inputBox: EditText
    private var tts: TextToSpeech? = null
    private var isTtsReady = false

    private val requestMicPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceInput()
        else Toast.makeText(this, "හඬින් කතා කිරීමට Microphone අවසරය අවශ්‍යයි.", Toast.LENGTH_SHORT).show()
    }

    private val voiceInputLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spokenText = matches?.firstOrNull()
            if (!spokenText.isNullOrBlank()) {
                inputBox.setText(spokenText)
                sendQuery(spokenText)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 40, 36, 32)
            setBackgroundColor(0xFF061325.toInt())
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(this).apply {
            text = "Jarvis"
            textSize = 26f
            setTextColor(0xFFFFFFFF.toInt())
            paint.isFakeBoldText = true
        }
        val subtitle = TextView(this).apply {
            text = "PRO v9.1 • AUTO-ADAPTIVE AI"
            textSize = 11f
            setTextColor(0xFF00E5FF.toInt())
        }
        titleCol.addView(title)
        titleCol.addView(subtitle)

        val clearBtn = Button(this).apply {
            text = "↺"
            layoutParams = LinearLayout.LayoutParams(120, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener {
                GeminiClient.clearHistory()
                stopSpeaking()
                statusText.text = "සංවාද මතකය පිරිසිදු කළා.\nඅලුතින් අහන්න!"
            }
        }
        val settingsBtn = Button(this).apply {
            text = "⚙"
            layoutParams = LinearLayout.LayoutParams(120, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener { showSettingsDialog() }
        }
        header.addView(titleCol)
        header.addView(clearBtn)
        header.addView(settingsBtn)
        root.addView(header)

        val autoPill = TextView(this).apply {
            text = "✨ ස්වයංක්‍රීය ප්‍රකාරය • Auto-Mode Active"
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(24, 10, 24, 10)
            setTextColor(0xFF80D8FF.toInt())
        }
        root.addView(autoPill)

        faceView = HolographicFaceView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 480
            ).apply {
                setMargins(0, 8, 0, 8)
            }
        }
        root.addView(faceView)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply {
                setMargins(0, 12, 0, 16)
            }
            setBackgroundColor(0xFF0D213A.toInt())
        }

        statusText = TextView(this).apply {
            text = "මම අහගෙන ඉන්නේ...\nකෙලින්ම කතා කරන්න හෝ පහළින් ටයිප් කරන්න\n\n(gemini-flash-lite-latest • Auto-Adaptive)"
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 36)
            setTextColor(0xFFE0F7FA.toInt())
        }
        scroll.addView(statusText)
        root.addView(scroll)

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnParams = LinearLayout.LayoutParams(120, LinearLayout.LayoutParams.WRAP_CONTENT)

        val micBtn = Button(this).apply {
            text = "🎤"
            layoutParams = btnParams
            setOnClickListener {
                stopSpeaking()
                checkMicAndListen()
            }
        }

        inputBox = EditText(this).apply {
            hint = "ටයිප් කරන්න..."
            setHintTextColor(0xFF90CAF9.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val sendBtn = Button(this).apply {
            text = "➤"
            layoutParams = btnParams
            setOnClickListener {
                val query = inputBox.text.toString().trim()
                if (query.isNotEmpty()) {
                    stopSpeaking()
                    sendQuery(query)
                }
            }
        }

        val stopBtn = Button(this).apply {
            text = "■"
            layoutParams = btnParams
            setOnClickListener { stopSpeaking() }
        }

        inputRow.addView(micBtn)
        inputRow.addView(inputBox)
        inputRow.addView(sendBtn)
        inputRow.addView(stopBtn)
        root.addView(inputRow)

        setContentView(root)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val siResult = tts?.setLanguage(Locale("si", "LK"))
            isTtsReady = siResult != TextToSpeech.LANG_MISSING_DATA && siResult != TextToSpeech.LANG_NOT_SUPPORTED
            if (!isTtsReady) {
                tts?.setLanguage(Locale.US)
                isTtsReady = true
            }
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    runOnUiThread { faceView.setSpeaking(true) }
                }
                override fun onDone(utteranceId: String?) {
                    runOnUiThread { faceView.setSpeaking(false) }
                }
                override fun onError(utteranceId: String?) {
                    runOnUiThread { faceView.setSpeaking(false) }
                }
            })
        }
    }

    private fun stopSpeaking() {
        tts?.stop()
        faceView.setSpeaking(false)
    }

    private fun speakText(text: String) {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(keyTtsEnabled, true) || !isTtsReady) return
        faceView.setSpeaking(true)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_tts")
    }

    private fun checkMicAndListen() {
        when {
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> {
                startVoiceInput()
            }
            else -> {
                requestMicPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    private fun startVoiceInput() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "si-LK")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "මම අහගෙන ඉන්නේ...")
            }
            voiceInputLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Voice Input ආරම්භ කළ නොහැක: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sendQuery(query: String) {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val apiKey = prefs.getString(keyApiKey, "") ?: ""
        val detectedMode = detectAutoMode(query)

        inputBox.text.clear()
        statusText.text = "සිතමින් පවතී...\n[$detectedMode]"

        lifecycleScope.launch {
            val answer = GeminiClient.askGemini(apiKey, query, detectedMode)
            statusText.text = answer
            speakText(answer)
        }
    }

    private fun detectAutoMode(query: String): String {
        val q = query.lowercase()
        return when {
            listOf("ව්‍යාපාර", "මුදල්", "ලාභ", "විකුණුම්", "business", "price", "budget").any { q.contains(it) } -> "ව්‍යාපාර (Business)"
            listOf("පාඩම", "විභාග", "ප්‍රශ්න පත්‍ර", "ශ්‍රේණිය", "lesson", "exam", "history", "geography").any { q.contains(it) } -> "ගුරු (Teacher)"
            else -> "සහායක (Assistant)"
        }
    }

    private fun showSettingsDialog() {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }

        val urlLabel = TextView(this).apply { text = "GitHub Repo හෝ Direct APK URL:" }
        val urlInput = EditText(this).apply {
            hint = "https://github.com/user/repo"
            setText(prefs.getString(keyGithubUrl, ""))
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }

        val apiLabel = TextView(this).apply {
            text = "Gemini API Key:"
            setPadding(0, 20, 0, 0)
        }
        val apiInput = EditText(this).apply {
            hint = "AIza..."
            setText(prefs.getString(keyApiKey, ""))
        }

        val ttsSwitch = CheckBox(this).apply {
            text = "පිළිතුරු හඬින් කියවන්න (TTS Voice)"
            isChecked = prefs.getBoolean(keyTtsEnabled, true)
            setPadding(0, 16, 0, 16)
        }

        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            setPadding(0, 12, 0, 8)
        }

        val updateStatus = TextView(this).apply {
            text = ""
            setPadding(0, 8, 0, 0)
        }

        val updateBtn = Button(this).apply {
            text = "යාවත්කාලීන කරන්න (Update Now)"
            setOnClickListener {
                val url = urlInput.text.toString().trim()
                if (url.isNotEmpty()) {
                    prefs.edit().putString(keyGithubUrl, url).apply()
                    progressBar.visibility = View.VISIBLE
                    lifecycleScope.launch {
                        SelfUpdateEngine.downloadAndInstallApk(
                            context = this@MainActivity,
                            rawUrl = url,
                            onProgress = { pct, isIndet ->
                                progressBar.isIndeterminate = isIndet
                                if (!isIndet) progressBar.progress = pct
                            },
                            onStatusUpdate = { msg -> updateStatus.text = msg }
                        )
                    }
                } else {
                    updateStatus.text = "කරුණාකර GitHub Repo URL එක ඇතුළත් කරන්න."
                }
            }
        }

        layout.addView(urlLabel)
        layout.addView(urlInput)
        layout.addView(apiLabel)
        layout.addView(apiInput)
        layout.addView(ttsSwitch)
        layout.addView(updateBtn)
        layout.addView(progressBar)
        layout.addView(updateStatus)

        AlertDialog.Builder(this)
            .setTitle("Jarvis v9.1 Settings")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString(keyGithubUrl, urlInput.text.toString().trim())
                    .putString(keyApiKey, apiInput.text.toString().trim())
                    .putBoolean(keyTtsEnabled, ttsSwitch.isChecked)
                    .apply()
                Toast.makeText(this, "සැකසුම් සුරැකිණි!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
