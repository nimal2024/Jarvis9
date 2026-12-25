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
                setStroke(2, 0x6600E5FF)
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
                setStroke(2, 0x5500E5FF)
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
                setStroke(2, 0x4400E5FF)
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
                setStroke(2, 0x8800E5FF)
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
                            isListening = false
                            val delayMs = when (error) {
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1200L
                                SpeechRecognizer.ERROR_AUDIO -> 1000L
                                SpeechRecognizer.ERROR_NO_MATCH,
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 400L
                                else -> 800L
                            }
                            scheduleRestartListening(delayMs)
                        }

                        override fun onResults(results: Bundle?) {
                            isListening = false
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val spokenText = matches?.firstOrNull()?.trim() ?: ""

                            if (spokenText.length >= 2) {
                                stopSpeaking()
                                processUserInput(spokenText)
                            }
                            scheduleRestartListening(500L)
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                            if (!partial.isNullOrBlank() && !isTtsSpeaking) {
                                statusText.text = "\"$partial...\""
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
            } catch (_: Exception) {
                updateBadge("MIC INITIALIZATION FAILED", 0xFFFF8A80.toInt())
            }
        }
    }

    private fun isPhoneInCall(): Boolean {
        val mode = audioManager.mode
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
    }

    private fun scheduleRestartListening(delayMs: Long) {
        mainHandler.removeCallbacks(restartListenRunnable)
        if (isActivityActive && !isPhoneInCall()) {
            mainHandler.postDelayed(restartListenRunnable, delayMs)
        }
    }

    private fun startSilentListening() {
        mainHandler.post {
            if (!isActivityActive || isListening || isPhoneInCall()) return@post
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return@post
            }

            try {
                if (speechRecognizer == null) initSpeechRecognizer()
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "si-LK")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "si-LK")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                }
                speechRecognizer?.startListening(intent)
            } catch (_: Exception) {
                isListening = false
                scheduleRestartListening(1000L)
            }
        }
    }

    private fun stopSilentListening() {
        mainHandler.removeCallbacks(restartListenRunnable)
        mainHandler.post {
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {}
            isListening = false
        }
    }

    private fun checkMicAndListen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startSilentListening()
        } else {
            requestMicPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // --- App Launcher ---
    private fun cacheInstalledAppsAsync() {
        lifecycleScope.launch(Dispatchers.IO) {
            val pm = packageManager
            val apps = try {
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
            } catch (_: Exception) {
                emptyList()
            }
            val tempMap = HashMap<String, String>()
            for (app in apps) {
                val launchIntent = pm.getLaunchIntentForPackage(app.packageName) ?: continue
                val label = pm.getApplicationLabel(app).toString()
                    .replace("\u200D", "")
                    .trim()
                    .lowercase(Locale.ROOT)
                if (label.isNotEmpty() && launchIntent.component != null) {
                    tempMap[label] = app.packageName
                }
            }
            synchronized(installedAppsCache) {
                installedAppsCache.clear()
                installedAppsCache.putAll(tempMap)
            }
        }
    }

    private fun tryLaunchAppFromVoice(rawQuery: String): Boolean {
        val cleaned = rawQuery.replace("\u200D", "").lowercase(Locale.ROOT).trim()
        val actionKeywords = listOf("open", "launch", "start", "අරින්න", "විවෘත", "දාන්න", "ඕපන්")
        if (actionKeywords.none { cleaned.contains(it) }) return false

        var targetName = cleaned
        for (kw in actionKeywords + listOf("jarvis", "ජාවිස්", "ඇප් එක", "යෙදවුම", "එක", "app")) {
            targetName = targetName.replace(kw, " ")
        }
        targetName = targetName.replace(Regex("\\s+"), " ").trim()
        if (targetName.length < 2) return false

        val normalizedAlias = appAliases[targetName] ?: targetName
        val packageToOpen = synchronized(installedAppsCache) {
            installedAppsCache[normalizedAlias]
                ?: installedAppsCache.entries.firstOrNull {
                    it.key.contains(normalizedAlias) || normalizedAlias.contains(it.key)
                }?.value
        }

        if (packageToOpen != null) {
            val intent = packageManager.getLaunchIntentForPackage(packageToOpen)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    val msg = "$targetName විවෘත කරනවා..."
                    statusText.text = msg
                    speakText(msg)
                    startActivity(intent)
                    return true
                } catch (_: Exception) {}
            }
        }
        return false
    }

    // --- Core Query Handling ---
    private fun processUserInput(query: String) {
        inputBox.text.clear()
        if (tryLaunchAppFromVoice(query)) return
        sendQuery(query)
    }

    private fun sendQuery(query: String) {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val apiKey = prefs.getString(keyApiKey, "") ?: ""
        val detectedMode = detectAutoMode(query)

        currentApiJob?.cancel()
        statusText.text = "සිතමින් පවතී..."

        currentApiJob = lifecycleScope.launch {
            try {
                val answer = withContext(Dispatchers.IO) {
                    GeminiClient.askGemini(apiKey, query, detectedMode)
                }
                statusText.text = answer
                speakText(answer)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Cancelled cleanly by Barge-In
            } catch (_: Exception) {
                val errMsg = "සමාවෙන්න, ජාල සම්බන්ධතාවයේ ගැටලුවක් ඇති වුණා. නැවත උත්සාහ කරන්න."
                statusText.text = errMsg
                speakText(errMsg)
            }
        }
    }

    private fun detectAutoMode(query: String): String {
        val q = query.lowercase(Locale.ROOT)
        return when {
            listOf("ව්‍යාපාර", "මුදල්", "ලාභ", "විකුණුම්", "business", "price", "budget").any { q.contains(it) } -> "ව්‍යාපාර (Business)"
            listOf("පාඩම", "විභාග", "ප්‍රශ්න පත්‍ර", "ශ්‍රේණිය", "lesson", "exam", "history", "geography").any { q.contains(it) } -> "ගුරු (Teacher)"
            else -> "සහායක (Assistant)"
        }
    }

    // --- TextToSpeech & Audio Focus ---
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
                    isTtsSpeaking = true
                    ttsStartTimeMs = System.currentTimeMillis()
                    runOnUiThread {
                        faceView.setSpeaking(true)
                        updateBadge("🔊 SPEAKING • SPEAK TO INTERRUPT", 0xFF00E5FF.toInt())
                    }
                }

                override fun onDone(utteranceId: String?) {
                    isTtsSpeaking = false
                    abandonAudioFocus()
                    runOnUiThread {
                        faceView.setSpeaking(false)
                        updateBadge("🎙 ALWAYS LISTENING • HANDS-FREE ACTIVE", 0xFF80DEEA.toInt())
                    }
                }

                override fun onError(utteranceId: String?) {
                    isTtsSpeaking = false
                    abandonAudioFocus()
                    runOnUiThread {
                        faceView.setSpeaking(false)
                        updateBadge("🎙 ALWAYS LISTENING • HANDS-FREE ACTIVE", 0xFF80DEEA.toInt())
                    }
                }
            })
        }
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .build()
            audioFocusRequest = req
            audioManager.requestAudioFocus(req)
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        }
    }

    private fun stopSpeaking() {
        isTtsSpeaking = false
        tts?.stop()
        abandonAudioFocus()
        faceView.setSpeaking(false)
    }

    private fun cleanTextForTts(raw: String): String {
        return raw
            .replace(Regex("[*#_`~]"), "")
            .replace(Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun speakText(text: String) {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(keyTtsEnabled, true) || !isTtsReady) return
        val clean = cleanTextForTts(text)
        if (clean.isEmpty()) return

        requestAudioFocus()
        ttsStartTimeMs = System.currentTimeMillis()
        isTtsSpeaking = true
        faceView.setSpeaking(true)
        tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "jarvis_tts")
    }

    // --- Settings Dialog (Preserves Existing SelfUpdateEngine) ---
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
            .setTitle("Jarvis v9.2 Settings")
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

    // --- Safe Lifecycle Management ---
    override fun onResume() {
        super.onResume()
        isActivityActive = true
        checkMicAndListen()
    }

    override fun onPause() {
        isActivityActive = false
        stopSilentListening()
        super.onPause()
    }

    override fun onDestroy() {
        isActivityActive = false
        currentApiJob?.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        speechRecognizer?.destroy()
        speechRecognizer = null
        stopSpeaking()
        tts?.shutdown()
        super.onDestroy()
    }
}
