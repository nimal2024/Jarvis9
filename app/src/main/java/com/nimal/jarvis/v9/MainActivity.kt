package com.nimal.jarvis.v9

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val prefsName = "jarvis_v9_prefs"
    private val keyGithubUrl = "github_update_url"
    private val keyApiKey = "gemini_api_key"
    private val keyTtsEnabled = "tts_enabled"

    private lateinit var faceView: HolographicFaceView
    private lateinit var statusText: TextView
    private lateinit var listeningBadge: TextView
    private lateinit var inputBox: EditText

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    @Volatile private var isTtsSpeaking = false
    private var ttsStartTimeMs = 0L

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var isActivityActive = false
    private var highRmsStreak = 0
    private var currentApiJob: Job? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val restartListenRunnable = Runnable { startSilentListening() }

    private lateinit var audioManager: AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null

    // Background-cached map: normalized app label -> package name
    private val installedAppsCache = HashMap<String, String>()

    // Sinhala/Singlish common app aliases
    private val appAliases = mapOf(
        "වට්ස්ඇප්" to "whatsapp",
        "යූටියුබ්" to "youtube",
        "ෆේස්බුක්" to "facebook",
        "කැමරා" to "camera",
        "කැමරාව" to "camera",
        "සෙටින්ග්ස්" to "settings",
        "සැකසුම්" to "settings",
        "කැල්කියුලේටර්" to "calculator",
        "ගැලරි" to "gallery",
        "ෆොටෝස්" to "photos",
        "මැප්" to "maps",
        "මැප්ස්" to "maps",
        "ක්‍රෝම්" to "chrome",
        "ටික්ටොක්" to "tiktok",
        "ඉන්ස්ටග්‍රෑම්" to "instagram",
        "ටෙලිග්‍රෑම්" to "telegram",
        "වයිබර්" to "viber",
        "ජීමේල්" to "gmail"
    )

    private val requestMicPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startSilentListening()
        } else {
            updateBadge("MIC PERMISSION REQUIRED", 0xFFFF8A80.toInt())
            Toast.makeText(this, "හඬින් කතා කිරීමට Microphone අවසරය අවශ්‍යයි.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        tts = TextToSpeech(this, this)

        buildModernUi()
        cacheInstalledAppsAsync()
        initSpeechRecognizer()
    }

    private fun buildModernUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 48, 40, 32)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF040D1A.toInt(), 0xFF07192E.toInt(), 0xFF040D1A.toInt())
            )
        }

        // Top Header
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
            textSize = 28f
            setTextColor(0xFFFFFFFF.toInt())
            paint.isFakeBoldText = true
        }
        val subtitle = TextView(this).apply {
            text = "PRO v9.2 • AUTO-ADAPTIVE AI"
            textSize = 11f
            letterSpacing = 0.1f
            setTextColor(0xFF00E5FF.toInt())
        }
        titleCol.addView(title)
        titleCol.addView(subtitle)

        val clearBtn = createGlassIconButton("↺") {
            currentApiJob?.cancel()
            GeminiClient.clearHistory()
            stopSpeaking()
            statusText.text = "සංවාද මතකය පිරිසිදු කළා.\nඅලුතින් අහන්න!"
        }
        val settingsBtn = createGlassIconButton("⚙") {
            showSettingsDialog()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = 18
        }

        header.addView(titleCol)
        header.addView(clearBtn)
        header.addView(settingsBtn)
        root.addView(header)

        // Subtle Always-Listening Status Pill
        listeningBadge = TextView(this).apply {
            text = "🎙 ALWAYS LISTENING • HANDS-FREE ACTIVE"
            textSize = 11f
            letterSpacing = 0.06f
            gravity = Gravity.CENTER
            setTextColor(0xFF80DEEA.toInt())
            setPadding(28, 12, 28, 12)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 40f
                setColor(0x3300E5FF)
                setStroke(2, 0x6600E5FF.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setMargins(0, 20, 0, 8)
            }
        }
        root.addView(listeningBadge)

        // Holographic Face View
        faceView = HolographicFaceView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.15f
            ).apply {
                setMargins(0, 8, 0, 8)
            }
        }
        root.addView(faceView)

        // Modern Glass Response Card
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.85f
            ).apply {
                setMargins(0, 12, 0, 18)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 42f
                setColor(0xCC0A1E33.toInt())
                setStroke(2, 0x5500E5FF.toInt())
            }
        }

        statusText = TextView(this).apply {
            text = "මම සැමවිටම සවන් දෙමින්...\nකෙලින්ම කතා කරන්න හෝ පහළින් ටයිප් කරන්න"
            textSize = 16f
            lineHeight = (24 * resources.displayMetrics.scaledDensity).toInt()
            gravity = Gravity.CENTER
            setPadding(36, 40, 36, 40)
            setTextColor(0xFFE0F7FA.toInt())
        }
        scroll.addView(statusText)
        root.addView(scroll)

        // Compact Modern Bottom Input Bar
        val inputContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18, 12, 18, 12)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 60f
                setColor(0xCC0A1E33.toInt())
                setStroke(2, 0x4400E5FF.toInt())
            }
        }

        val micBtn = createGlassIconButton("🎙", 104) {
            stopSpeaking()
            checkMicAndListen()
        }

        inputBox = EditText(this).apply {
            hint = "ටයිප් කරන්න..."
            setHintTextColor(0xFF80CBC4.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            background = null
            isSingleLine = true
            setPadding(24, 16, 16, 16)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val sendBtn = createGlassIconButton("➤", 104) {
            val query = inputBox.text.toString().trim()
            if (query.isNotEmpty()) {
                stopSpeaking()
                processUserInput(query)
            }
        }

        val stopBtn = createGlassIconButton("■", 104) {
            currentApiJob?.cancel()
            stopSpeaking()
            updateBadge("🎙 ALWAYS LISTENING • HANDS-FREE ACTIVE", 0xFF80DEEA.toInt())
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = 12
        }

        inputContainer.addView(micBtn)
        inputContainer.addView(inputBox)
        inputContainer.addView(sendBtn)
        inputContainer.addView(stopBtn)
        root.addView(inputContainer)

        setContentView(root)
    }

    private fun createGlassIconButton(label: String, sizePx: Int = 116, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(0xFFE0F7FA.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x660D2B45)
                setStroke(2, 0x8800E5FF.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
            setOnClickListener { onClick() }
        }
    }

    private fun updateBadge(text: String, color: Int) {
        mainHandler.post {
            listeningBadge.text = text
            listeningBadge.setTextColor(color)
        }
    }

    private fun initSpeechRecognizer() {
        mainHandler.post {
            try {
                if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                    updateBadge("SPEECH RECOGNITION UNAVAILABLE", 0xFFFF8A80.toInt())
                    return@post
                }
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            isListening = true
                            highRmsStreak = 0
                            if (!isTtsSpeaking) {
                                updateBadge("🎙 ALWAYS LISTENING • HANDS-FREE ACTIVE", 0xFF00E5FF.toInt())
                            }
                        }

                        override fun onBeginningOfSpeech() {
                            // Potential Barge-In trigger if user starts speaking
                            if (isTtsSpeaking && System.currentTimeMillis() - ttsStartTimeMs > 750L) {
                                stopSpeaking()
                                currentApiJob?.cancel()
                                updateBadge("👂 LISTENING TO YOU...", 0xFF69F0AE.toInt())
                            }
                        }

                        override fun onRmsChanged(rmsdB: Float) {
                            // Debounced Barge-In using RMS volume threshold
                            if (isTtsSpeaking && System.currentTimeMillis() - ttsStartTimeMs > 800L) {
                                if (rmsdB > 7.5f) {
                                    highRmsStreak++
                                    if (highRmsStreak >= 3) {
                                        stopSpeaking()
                                        currentApiJob?.cancel()
                                        highRmsStreak = 0
                                        updateBadge("👂 LISTENING TO YOU...", 0xFF69F0AE.toInt())
                                    }
                                } else {
                                    highRmsStreak = 0
                                }
                            }
                        }

                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            isListening = false
                        }

                        override fun onError(error: Int) {
                            
