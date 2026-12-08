package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.settings.VoiceLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sqrt

private const val TAG = "VoiceEngineManager"
private const val SAMPLE_RATE = 16000

class VoiceEngineManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    // TTS State
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private var onTtsCompleteCallback: (() -> Unit)? = null

    // Dictation / Recording State
    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _hardwareNoiseShieldActive = MutableStateFlow(false)
    val hardwareNoiseShieldActive: StateFlow<Boolean> = _hardwareNoiseShieldActive.asStateFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var continuousDictation = false
    private var currentVoiceLanguage = VoiceLanguage.BENGALI
    private var currentNoiseShield = true
    private var currentNoiseSensitivity = 0.75f

    private var onPartialTextCallback: ((String) -> Unit)? = null
    private var onFinalTextCallback: ((String) -> Unit)? = null
    private var onSpeechErrorCallback: ((String, Boolean) -> Unit)? = null

    // Focus AudioRecord State (for Ultra Noise-Shield HD Voice Typing)
    private var audioRecordJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var gainControl: AutomaticGainControl? = null
    private var pcmBufferStream: ByteArrayOutputStream? = null

    init {
        initTts()
    }

    private fun initTts() {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        val cb = onTtsCompleteCallback
                        onTtsCompleteCallback = null
                        scope.launch { cb?.invoke() }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        onTtsCompleteCallback = null
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _isSpeaking.value = false
                        onTtsCompleteCallback = null
                    }
                })
            } else {
                Log.w(TAG, "TextToSpeech initialization failed with status: $status")
            }
        }
    }

    fun speak(
        text: String,
        rate: Float = 1.0f,
        pitch: Float = 1.0f,
        onComplete: (() -> Unit)? = null
    ) {
        if (!ttsReady || text.isBlank()) {
            onComplete?.invoke()
            return
        }
        val cleanText = text
            .replace(Regex("[*#`~>_]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleanText.isBlank()) {
            onComplete?.invoke()
            return
        }

        val hasBengali = cleanText.any { it in '\u0980'..'\u09FF' }
        val locale = if (hasBengali) Locale.forLanguageTag("bn-BD") else Locale.US
        val langResult = tts?.setLanguage(locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale.getDefault())
        }

        tts?.setSpeechRate(rate)
        tts?.setPitch(pitch)
        onTtsCompleteCallback = onComplete
        _isSpeaking.value = true
        val utteranceId = UUID.randomUUID().toString()
        tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stopSpeaking() {
        onTtsCompleteCallback = null
        try {
            tts?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping TTS", e)
        }
        _isSpeaking.value = false
    }

    fun isSpeechRecognizerAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(context)
    }

    fun startLiveDictation(
        voiceLanguage: VoiceLanguage,
        noiseShieldEnabled: Boolean,
        noiseSensitivity: Float,
        continuous: Boolean,
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (message: String, canFallbackToFocusMic: Boolean) -> Unit
    ) {
        stopAllListening()

        currentVoiceLanguage = voiceLanguage
        currentNoiseShield = noiseShieldEnabled
        currentNoiseSensitivity = noiseSensitivity
        continuousDictation = continuous
        onPartialTextCallback = onPartial
        onFinalTextCallback = onFinal
        onSpeechErrorCallback = onError

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("On-device speech service unavailable. Switching to Focus Mic.", true)
            return
        }

        if (noiseShieldEnabled) {
            enableVoiceRecognitionAudioRouting(true)
        }

        _hardwareNoiseShieldActive.value = noiseShieldEnabled
        _isListening.value = true
        launchRecognizerSession()
    }

    private fun launchRecognizerSession() {
        try {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _isListening.value = true
                    }

                    override fun onBeginningOfSpeech() {}

                    override fun onRmsChanged(rmsdB: Float) {
                        // Normalize SpeechRecognizer rmsdB (-2..12) to 0..1
                        val norm = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                        val gated = if (currentNoiseShield && norm < (0.12f + currentNoiseSensitivity * 0.14f)) {
                            norm * 0.25f
                        } else {
                            norm
                        }
                        _micLevel.value = gated
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        _micLevel.value = 0.05f
                    }

                    override fun onError(error: Int) {
                        val shouldRestart = continuousDictation && (
                            error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            )
                        if (shouldRestart) {
                            scope.launch {
                                delay(180)
                                if (_isListening.value && continuousDictation) {
                                    launchRecognizerSession()
                                }
                            }
                            return
                        }

                        val fallback = error == SpeechRecognizer.ERROR_CLIENT ||
                            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                            error == SpeechRecognizer.ERROR_NETWORK ||
                            error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                            error == SpeechRecognizer.ERROR_AUDIO

                        val message = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "No clear speech detected"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out"
                            SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "Speech service network issue"
                            else -> "Speech recognizer error ($error)"
                        }
                        _isListening.value = false
                        _micLevel.value = 0f
                        onSpeechErrorCallback?.invoke(message, fallback)
                    }

                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val best = matches?.firstOrNull().orEmpty().trim()
                        if (best.isNotEmpty()) {
                            onFinalTextCallback?.invoke(best)
                        }
                        if (continuousDictation && _isListening.value) {
                            scope.launch {
                                delay(150)
                                if (_isListening.value && continuousDictation) {
                                    launchRecognizerSession()
                                }
                            }
                        } else {
                            _isListening.value = false
                            _micLevel.value = 0f
                            enableVoiceRecognitionAudioRouting(false)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val partial = matches?.firstOrNull().orEmpty().trim()
                        if (partial.isNotEmpty()) {
                            onPartialTextCallback?.invoke(partial)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentVoiceLanguage.bcp47)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                // Extended silence lengths so noisy pauses don't cut off the speaker mid-sentence.
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
            }
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start SpeechRecognizer", e)
            _isListening.value = false
            onSpeechErrorCallback?.invoke("Speech recognizer failed to start", true)
        }
    }

    /**
     * Ultra Noise-Shield Focus Mic:
     * Uses AudioRecord with VOICE_RECOGNITION source + hardware NoiseSuppressor,
     * AcousticEchoCanceler, AutomaticGainControl, and a software high-pass + adaptive noise gate
     * to isolate foreground voice in loud/crowded environments.
     */
    @SuppressLint("MissingPermission")
    fun startFocusAudioCapture(
        noiseShieldEnabled: Boolean,
        noiseSensitivity: Float,
        onError: (String) -> Unit
    ) {
        stopAllListening()
        currentNoiseShield = noiseShieldEnabled
        currentNoiseSensitivity = noiseSensitivity

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(SAMPLE_RATE / 5 * 2)

        val audioSource = if (noiseShieldEnabled) {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        } else {
            MediaRecorder.AudioSource.MIC
        }

        val recorder = try {
            AudioRecord(
                audioSource,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize AudioRecord", e)
            onError("Could not access microphone.")
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onError("Microphone initialization failed.")
            return
        }

        audioRecord = recorder
        val sessionId = recorder.audioSessionId

        var hardwareActive = false
        if (noiseShieldEnabled) {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                hardwareActive = hardwareActive || (noiseSuppressor?.enabled == true)
            }
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }
            if (AutomaticGainControl.isAvailable()) {
                gainControl = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            }
        }

        _hardwareNoiseShieldActive.value = hardwareActive || noiseShieldEnabled
        pcmBufferStream = ByteArrayOutputStream()
        _isListening.value = true

        recorder.startRecording()

        audioRecordJob = scope.launch(Dispatchers.IO) {
            val readBuffer = ShortArray(minBuf / 2)
            var prevRawSample = 0f
            var prevFilteredSample = 0f
            // High-pass filter alpha (~100Hz cutoff at 16kHz removes low rumble, traffic, fan hum)
            val hpAlpha = 0.96f
            // Adaptive noise gate threshold scaled by user sensitivity
            val gateThreshold = if (noiseShieldEnabled) {
                (180f + noiseSensitivity * 420f)
            } else {
                0f
            }

            try {
                while (isActive && _isListening.value) {
                    val readCount = recorder.read(readBuffer, 0, readBuffer.size)
                    if (readCount > 0) {
                        var sumSquares = 0.0
                        val outBytes = ByteArray(readCount * 2)

                        for (i in 0 until readCount) {
                            val raw = readBuffer[i].toFloat()
                            val sample = if (noiseShieldEnabled) {
                                // 1st-order high-pass filter to attenuate low-frequency ambient rumble
                                val hp = hpAlpha * (prevFilteredSample + raw - prevRawSample)
                                prevRawSample = raw
                                prevFilteredSample = hp
                                // Soft noise gate to suppress low-level background chatter
                                val magnitude = abs(hp)
                                if (magnitude < gateThreshold) {
                                    (hp * 0.18f).toInt().coerceIn(-32768, 32767)
                                } else {
                                    (hp * 1.15f).toInt().coerceIn(-32768, 32767)
                                }
                            } else {
                                readBuffer[i].toInt()
                            }

                            sumSquares += sample * sample
                            outBytes[i * 2] = (sample and 0xFF).toByte()
                            outBytes[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
                        }

                        pcmBufferStream?.write(outBytes)
                        val rms = sqrt(sumSquares / readCount).toFloat()
                        val normalizedLevel = (rms / 6500f).coerceIn(0.04f, 1.0f)
                        _micLevel.value = normalizedLevel
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Audio capture loop error", e)
            }
        }
    }

    fun finishFocusAudioCapture(): ByteArray? {
        val pcmBytes = pcmBufferStream?.toByteArray()
        stopAllListening()
        if (pcmBytes == null || pcmBytes.size < 3200) {
            return null
        }
        return encodePcmToWav(pcmBytes, SAMPLE_RATE, 1, 16)
    }

    fun stopAllListening() {
        continuousDictation = false
        _isListening.value = false
        _micLevel.value = 0f

        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping SpeechRecognizer", e)
        }
        speechRecognizer = null

        audioRecordJob?.cancel()
        audioRecordJob = null

        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null

        try {
            noiseSuppressor?.release()
            echoCanceler?.release()
            gainControl?.release()
        } catch (_: Exception) {
        }
        noiseSuppressor = null
        echoCanceler = null
        gainControl = null
        pcmBufferStream = null

        enableVoiceRecognitionAudioRouting(false)
    }

    private fun enableVoiceRecognitionAudioRouting(active: Boolean) {
        try {
            audioManager?.mode = if (active) {
                AudioManager.MODE_IN_COMMUNICATION
            } else {
                AudioManager.MODE_NORMAL
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to toggle AudioManager mode", e)
        }
    }

    private fun encodePcmToWav(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = pcmData.size
        val chunkSize = 36 + dataSize

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(chunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort()) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        return header + pcmData
    }

    fun release() {
        stopAllListening()
        stopSpeaking()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
    }
}
