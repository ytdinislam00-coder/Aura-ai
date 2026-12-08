package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.VoiceEngineManager
import com.example.data.ai.AuraAiRepository
import com.example.data.cloud.ChatCloudRepository
import com.example.data.cloud.CloudChatMessage
import com.example.data.cloud.CloudChatSession
import com.example.data.settings.AiPersona
import com.example.data.settings.AppLanguage
import com.example.data.settings.SettingsRepository
import com.example.data.settings.UserSettings
import com.example.data.settings.VoiceLanguage
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "AuraViewModel"

enum class VoiceTypingMode {
    INSTANT_DICTATION,
    ULTRA_NOISE_SHIELD
}

data class AuraUiState(
    val activeSessionId: String? = null,
    val composerText: String = "",
    val attachedBitmap: Bitmap? = null,
    val localImagePaths: Map<String, String> = emptyMap(),
    val isGenerating: Boolean = false,
    val streamingText: String = "",
    val speakingMessageId: String? = null,
    val errorBanner: String? = null,
    // Power Voice Typing state
    val isVoiceTypingOpen: Boolean = false,
    val voiceTypingMode: VoiceTypingMode = VoiceTypingMode.INSTANT_DICTATION,
    val isTranscribingAudio: Boolean = false,
    val voiceTypingPartial: String = "",
    // Live Studio state
    val isLiveStudioActive: Boolean = false,
    val isLiveVoicePaused: Boolean = false,
    val isBackCamera: Boolean = true,
    val isFlashOn: Boolean = false,
    val hasFlashUnit: Boolean = false,
    val liveUserTranscript: String = "",
    val liveAiTranscript: String = "",
    val liveStatusNotice: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class AuraViewModel(
    private val appContext: Context,
    private val cloudRepository: ChatCloudRepository,
    private val currentUserId: String
) : ViewModel() {

    private val settingsRepository = SettingsRepository(appContext)
    private val aiRepository = AuraAiRepository()
    val voiceEngine = VoiceEngineManager(appContext)

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        UserSettings()
    )

    private val _uiState = MutableStateFlow(AuraUiState())
    val uiState: StateFlow<AuraUiState> = _uiState.asStateFlow()

    val sessions: StateFlow<List<CloudChatSession>> = cloudRepository
        .observeSessions(currentUserId)
        .catch { e ->
            Log.e(TAG, "Failed to stream cloud sessions", e)
            _uiState.value = _uiState.value.copy(
                errorBanner = e.localizedMessage ?: "Unable to sync cloud chat history."
            )
            emit(emptyList())
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyList()
        )

    val activeMessages: StateFlow<List<CloudChatMessage>> = _uiState
        .flatMapLatest { state ->
            val id = state.activeSessionId
            if (id == null) {
                flowOf(emptyList())
            } else {
                cloudRepository.observeMessages(currentUserId, id)
                    .catch { e ->
                        Log.e(TAG, "Failed to stream cloud messages", e)
                        emit(emptyList())
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isSpeaking: StateFlow<Boolean> = voiceEngine.isSpeaking
    val isListening: StateFlow<Boolean> = voiceEngine.isListening
    val micLevel: StateFlow<Float> = voiceEngine.micLevel
    val hardwareNoiseShieldActive: StateFlow<Boolean> = voiceEngine.hardwareNoiseShieldActive

    private var generationJob: Job? = null
    private var dictationBaseText: String = ""
    private var latestCameraFrame: Bitmap? = null
    private var userExplicitlyStopped = false
    private var initializedDefaults = false
    private var lastAutoSelectAttempted = false

    init {
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { s ->
                val preferredMode = if (s.ultraNoiseFocusMic) {
                    VoiceTypingMode.ULTRA_NOISE_SHIELD
                } else {
                    VoiceTypingMode.INSTANT_DICTATION
                }
                if (!initializedDefaults) {
                    initializedDefaults = true
                    _uiState.value = _uiState.value.copy(
                        voiceTypingMode = preferredMode,
                        isBackCamera = s.defaultBackCamera
                    )
                } else if (!_uiState.value.isVoiceTypingOpen) {
                    // Only sync default voice mode when user is not actively recording;
                    // never override active camera lens state mid-session.
                    _uiState.value = _uiState.value.copy(voiceTypingMode = preferredMode)
                }
            }
        }

        // On first restore (e.g. after reinstall), surface the latest synced session automatically
        // if user has not manually started a chat yet.
        viewModelScope.launch {
            sessions.collect { list ->
                if (!lastAutoSelectAttempted && list.isNotEmpty() && _uiState.value.activeSessionId == null) {
                    lastAutoSelectAttempted = true
                    _uiState.value = _uiState.value.copy(activeSessionId = list.first().id)
                }
            }
        }
    }

    // --- Session & Composer Management ---

    fun selectSession(sessionId: String) {
        lastAutoSelectAttempted = true
        _uiState.value = _uiState.value.copy(
            activeSessionId = sessionId,
            errorBanner = null
        )
    }

    fun startNewChat() {
        lastAutoSelectAttempted = true
        stopVoiceAi()
        _uiState.value = _uiState.value.copy(
            activeSessionId = null,
            composerText = "",
            attachedBitmap = null,
            errorBanner = null
        )
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            cloudRepository.deleteSession(currentUserId, sessionId).onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    errorBanner = e.localizedMessage ?: "Failed to delete chat session."
                )
            }
            if (_uiState.value.activeSessionId == sessionId) {
                _uiState.value = _uiState.value.copy(activeSessionId = null)
            }
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            stopVoiceAi()
            cloudRepository.deleteAllSessions(currentUserId).onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    errorBanner = e.localizedMessage ?: "Failed to clear cloud chat history."
                )
            }
            _uiState.value = _uiState.value.copy(
                activeSessionId = null,
                localImagePaths = emptyMap(),
                errorBanner = null
            )
        }
    }

    fun updateComposerText(text: String) {
        _uiState.value = _uiState.value.copy(composerText = text)
    }

    fun attachImageFromUri(uri: Uri) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to decode selected image", e)
                    null
                }
            }
            if (bitmap != null) {
                _uiState.value = _uiState.value.copy(attachedBitmap = bitmap, errorBanner = null)
            } else {
                _uiState.value = _uiState.value.copy(errorBanner = "Unable to load selected image.")
            }
        }
    }

    fun clearAttachedImage() {
        _uiState.value = _uiState.value.copy(attachedBitmap = null)
    }

    fun dismissError() {
        _uiState.value = _uiState.value.copy(errorBanner = null)
    }

    // --- Stop / Interrupt Voice AI ---

    fun stopVoiceAi() {
        userExplicitlyStopped = true
        voiceEngine.stopSpeaking()
        val wasGenerating = _uiState.value.isGenerating
        val partial = _uiState.value.streamingText.trim()
        val sessionId = _uiState.value.activeSessionId

        generationJob?.cancel()
        generationJob = null

        _uiState.value = _uiState.value.copy(
            isGenerating = false,
            streamingText = "",
            speakingMessageId = null
        )

        if (wasGenerating && partial.isNotEmpty() && sessionId != null) {
            viewModelScope.launch {
                cloudRepository.addMessage(
                    userId = currentUserId,
                    sessionId = sessionId,
                    role = "model",
                    rawContent = partial,
                    interrupted = true
                )
            }
        }
    }

    // --- Chat Send & Streaming ---

    fun sendChatMessage(
        overridePrompt: String? = null,
        fromVoiceInput: Boolean = false
    ) {
        val prompt = (overridePrompt ?: _uiState.value.composerText).trim()
        val image = _uiState.value.attachedBitmap
        if (prompt.isEmpty() && image == null) return

        if (_uiState.value.isVoiceTypingOpen) {
            cancelPowerVoiceTyping()
        }
        voiceEngine.stopSpeaking()
        userExplicitlyStopped = false
        lastAutoSelectAttempted = true

        val currentSettings = settings.value
        val displayPrompt = prompt.ifEmpty {
            if (currentSettings.appLanguage == AppLanguage.BENGALI) {
                "এই ছবিটি বিশ্লেষণ করে বলো।"
            } else {
                "Please analyze this image."
            }
        }

        _uiState.value = _uiState.value.copy(
            composerText = if (overridePrompt == null) "" else _uiState.value.composerText,
            attachedBitmap = null,
            errorBanner = null,
            isGenerating = true,
            streamingText = ""
        )

        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            var sessionId = _uiState.value.activeSessionId
            try {
                if (sessionId == null) {
                    val createdId = cloudRepository.createSession(
                        userId = currentUserId,
                        rawTitle = displayPrompt.take(48)
                    ).getOrThrow()
                    sessionId = createdId
                    _uiState.value = _uiState.value.copy(activeSessionId = createdId)
                }

                val existingHistory = cloudRepository.getMessagesOnce(currentUserId, sessionId)
                val savedImagePath = if (image != null) saveBitmapLocally(image) else null

                val userMsgId = cloudRepository.addMessage(
                    userId = currentUserId,
                    sessionId = sessionId,
                    role = "user",
                    rawContent = displayPrompt,
                    sourceMode = if (fromVoiceInput) "VOICE" else "TEXT",
                    hasImage = image != null
                ).getOrThrow()

                if (savedImagePath != null) {
                    _uiState.value = _uiState.value.copy(
                        localImagePaths = _uiState.value.localImagePaths + (userMsgId to savedImagePath)
                    )
                }
                cloudRepository.touchSession(currentUserId, sessionId)

                val finalBuffer = StringBuilder()
                aiRepository.streamChatReply(
                    historyMessages = existingHistory,
                    userPrompt = displayPrompt,
                    attachedImage = image,
                    persona = currentSettings.aiPersona,
                    appLanguage = currentSettings.appLanguage,
                    fastOnly = currentSettings.fastModelOnly,
                    isVoiceMode = false
                ).collect { accumulated ->
                    finalBuffer.clear()
                    finalBuffer.append(accumulated)
                    _uiState.value = _uiState.value.copy(streamingText = accumulated)
                }

                val reply = finalBuffer.toString().trim()
                if (reply.isNotEmpty()) {
                    val msgId = cloudRepository.addMessage(
                        userId = currentUserId,
                        sessionId = sessionId,
                        role = "model",
                        rawContent = reply
                    ).getOrThrow()
                    cloudRepository.touchSession(currentUserId, sessionId)
                    _uiState.value = _uiState.value.copy(
                        isGenerating = false,
                        streamingText = ""
                    )

                    if (fromVoiceInput && currentSettings.autoSpeakReplies && !userExplicitlyStopped) {
                        speakMessage(msgId, reply)
                    }
                } else {
                    _uiState.value = _uiState.value.copy(
                        isGenerating = false,
                        streamingText = "",
                        errorBanner = "Model returned an empty response."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Chat generation timed out", e)
                handleGenerationError(sessionId, "Request timed out. Please try again.")
            } catch (e: CancellationException) {
                if (!userExplicitlyStopped) {
                    throw e
                }
            } catch (e: Exception) {
                Log.e(TAG, "Chat generation failed", e)
                handleGenerationError(sessionId, formatUserFriendlyAiError(e))
            }
        }
    }

    private fun formatUserFriendlyAiError(e: Exception): String {
        val raw = e.localizedMessage.orEmpty()
        val lower = raw.lowercase()
        val isBengali = settings.value.appLanguage == AppLanguage.BENGALI
        return if ("free tier is not available" in lower || "project-unavailable" in lower) {
            if (isBengali) {
                "এই Firebase প্রজেক্টের জন্য Gemini API ফ্রি টিয়ার বর্তমানে অনুমোদিত নয়। অনুগ্রহ করে আপনার Google অ্যাকাউন্টের বয়স যাচাই (Age Verification) ও অঞ্চল/বিলিং স্ট্যাটাস (https://aistudio.google.com/billing) পরীক্ষা করুন।\n\nবিস্তারিত: $raw"
            } else {
                "Gemini API free tier is unavailable for this Firebase project. Please verify your Google Account age/region eligibility or check billing at https://aistudio.google.com/billing.\n\nDetails: $raw"
            }
        } else {
            raw.ifBlank { "AI generation failed." }
        }
    }

    fun regenerateLastResponse() {
        val messages = activeMessages.value
        val lastUserMsg = messages.lastOrNull { it.role == "user" } ?: return
        sendChatMessage(overridePrompt = lastUserMsg.content)
    }

    private suspend fun handleGenerationError(sessionId: String?, message: String) {
        _uiState.value = _uiState.value.copy(
            isGenerating = false,
            streamingText = "",
            errorBanner = message
        )
        if (sessionId != null) {
            cloudRepository.addMessage(
                userId = currentUserId,
                sessionId = sessionId,
                role = "model",
                rawContent = message,
                errorFlag = true
            )
        }
    }

    fun speakMessage(messageId: String, text: String) {
        if (_uiState.value.speakingMessageId == messageId && voiceEngine.isSpeaking.value) {
            voiceEngine.stopSpeaking()
            _uiState.value = _uiState.value.copy(speakingMessageId = null)
            return
        }
        val s = settings.value
        _uiState.value = _uiState.value.copy(speakingMessageId = messageId)
        voiceEngine.speak(
            text = text,
            rate = s.ttsSpeechRate,
            pitch = s.ttsPitch
        ) {
            _uiState.value = _uiState.value.copy(speakingMessageId = null)
        }
    }

    // --- Power Voice Typing (Interrupts Voice AI & Filters Heavy Noise) ---

    fun startPowerVoiceTyping(forceMode: VoiceTypingMode? = null) {
        stopVoiceAi()

        val s = settings.value
        val chosenMode = forceMode ?: _uiState.value.voiceTypingMode
        val effectiveMode = if (
            chosenMode == VoiceTypingMode.INSTANT_DICTATION &&
            !voiceEngine.isSpeechRecognizerAvailable()
        ) {
            VoiceTypingMode.ULTRA_NOISE_SHIELD
        } else {
            chosenMode
        }

        dictationBaseText = _uiState.value.composerText.trim()

        _uiState.value = _uiState.value.copy(
            isVoiceTypingOpen = true,
            voiceTypingMode = effectiveMode,
            voiceTypingPartial = "",
            errorBanner = null
        )

        if (effectiveMode == VoiceTypingMode.INSTANT_DICTATION) {
            voiceEngine.startLiveDictation(
                voiceLanguage = s.voiceLanguage,
                noiseShieldEnabled = s.noiseShieldEnabled,
                noiseSensitivity = s.noiseSensitivity,
                continuous = true,
                onPartial = { partial ->
                    val combined = if (dictationBaseText.isEmpty()) partial else "$dictationBaseText $partial"
                    _uiState.value = _uiState.value.copy(
                        voiceTypingPartial = partial,
                        composerText = combined
                    )
                },
                onFinal = { finalChunk ->
                    dictationBaseText = if (dictationBaseText.isEmpty()) {
                        finalChunk
                    } else {
                        "$dictationBaseText $finalChunk"
                    }
                    _uiState.value = _uiState.value.copy(
                        voiceTypingPartial = "",
                        composerText = dictationBaseText
                    )
                },
                onError = { msg, canFallback ->
                    if (canFallback && _uiState.value.isVoiceTypingOpen) {
                        switchVoiceTypingMode(VoiceTypingMode.ULTRA_NOISE_SHIELD)
                    } else {
                        _uiState.value = _uiState.value.copy(errorBanner = msg)
                    }
                }
            )
        } else {
            voiceEngine.startFocusAudioCapture(
                noiseShieldEnabled = s.noiseShieldEnabled,
                noiseSensitivity = s.noiseSensitivity
            ) { err ->
                _uiState.value = _uiState.value.copy(
                    isVoiceTypingOpen = false,
                    errorBanner = err
                )
            }
        }
    }

    fun switchVoiceTypingMode(mode: VoiceTypingMode) {
        if (!_uiState.value.isVoiceTypingOpen) return
        startPowerVoiceTyping(forceMode = mode)
    }

    fun finishPowerVoiceTyping(autoSend: Boolean = false) {
        val mode = _uiState.value.voiceTypingMode
        if (mode == VoiceTypingMode.INSTANT_DICTATION) {
            voiceEngine.stopAllListening()
            _uiState.value = _uiState.value.copy(
                isVoiceTypingOpen = false,
                voiceTypingPartial = ""
            )
            if (autoSend && _uiState.value.composerText.isNotBlank()) {
                sendChatMessage(fromVoiceInput = true)
            }
        } else {
            val wavBytes = voiceEngine.finishFocusAudioCapture()
            _uiState.value = _uiState.value.copy(
                isVoiceTypingOpen = false,
                voiceTypingPartial = ""
            )
            if (wavBytes == null) {
                return
            }
            val voiceLang = settings.value.voiceLanguage
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isTranscribingAudio = true)
                try {
                    val transcribed = aiRepository.transcribeNoisyAudio(wavBytes, voiceLang)
                    if (transcribed.isNotBlank()) {
                        val merged = if (dictationBaseText.isEmpty()) {
                            transcribed
                        } else {
                            "$dictationBaseText $transcribed"
                        }
                        _uiState.value = _uiState.value.copy(
                            composerText = merged,
                            isTranscribingAudio = false
                        )
                        if (autoSend) {
                            sendChatMessage(fromVoiceInput = true)
                        }
                    } else {
                        _uiState.value = _uiState.value.copy(isTranscribingAudio = false)
                    }
                } catch (e: TimeoutCancellationException) {
                    Log.e(TAG, "Audio transcription timed out", e)
                    _uiState.value = _uiState.value.copy(
                        isTranscribingAudio = false,
                        errorBanner = "Voice transcription timed out. Please try again."
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Audio transcription failed", e)
                    _uiState.value = _uiState.value.copy(
                        isTranscribingAudio = false,
                        errorBanner = formatUserFriendlyAiError(e)
                    )
                }
            }
        }
    }

    fun cancelPowerVoiceTyping() {
        voiceEngine.stopAllListening()
        _uiState.value = _uiState.value.copy(
            isVoiceTypingOpen = false,
            voiceTypingPartial = ""
        )
    }

    // --- Live Camera & Live Voice Studio ---

    fun enterLiveStudio() {
        stopVoiceAi()
        cancelPowerVoiceTyping()
        _uiState.value = _uiState.value.copy(
            isLiveStudioActive = true,
            isLiveVoicePaused = false,
            isBackCamera = settings.value.defaultBackCamera,
            liveUserTranscript = "",
            liveAiTranscript = "",
            liveStatusNotice = null
        )
    }

    fun exitLiveStudio() {
        voiceEngine.stopAllListening()
        stopVoiceAi()
        _uiState.value = _uiState.value.copy(
            isLiveStudioActive = false,
            isFlashOn = false
        )
    }

    fun updateCameraFrame(bitmap: Bitmap) {
        latestCameraFrame = bitmap
    }

    fun updateCameraFlashSupport(hasFlash: Boolean) {
        _uiState.value = _uiState.value.copy(
            hasFlashUnit = hasFlash,
            isFlashOn = if (hasFlash) _uiState.value.isFlashOn else false
        )
    }

    fun toggleCameraFlash() {
        if (!_uiState.value.hasFlashUnit) return
        _uiState.value = _uiState.value.copy(isFlashOn = !_uiState.value.isFlashOn)
    }

    fun flipCameraLens() {
        _uiState.value = _uiState.value.copy(
            isBackCamera = !_uiState.value.isBackCamera,
            isFlashOn = false
        )
    }

    fun toggleLiveVoicePause() {
        val nextPaused = !_uiState.value.isLiveVoicePaused
        if (nextPaused) {
            voiceEngine.stopAllListening()
            stopVoiceAi()
        }
        _uiState.value = _uiState.value.copy(isLiveVoicePaused = nextPaused)
    }

    fun stopLiveVoiceAiOnly() {
        stopVoiceAi()
        _uiState.value = _uiState.value.copy(
            isLiveVoicePaused = true,
            liveStatusNotice = getAuraStrings(settings.value.appLanguage).aiPausedStatus
        )
    }

    fun startLiveVoiceTurn() {
        stopVoiceAi()
        _uiState.value = _uiState.value.copy(
            isLiveVoicePaused = false,
            liveUserTranscript = "",
            liveStatusNotice = null
        )
        val s = settings.value
        val useFocus = s.ultraNoiseFocusMic || !voiceEngine.isSpeechRecognizerAvailable()
        if (useFocus) {
            voiceEngine.startFocusAudioCapture(
                noiseShieldEnabled = s.noiseShieldEnabled,
                noiseSensitivity = s.noiseSensitivity
            ) { err ->
                _uiState.value = _uiState.value.copy(liveStatusNotice = err)
            }
        } else {
            voiceEngine.startLiveDictation(
                voiceLanguage = s.voiceLanguage,
                noiseShieldEnabled = s.noiseShieldEnabled,
                noiseSensitivity = s.noiseSensitivity,
                continuous = false,
                onPartial = { partial ->
                    _uiState.value = _uiState.value.copy(liveUserTranscript = partial)
                },
                onFinal = { spoken ->
                    _uiState.value = _uiState.value.copy(liveUserTranscript = spoken)
                    askLiveVisionAndVoice(spoken)
                },
                onError = { msg, canFallback ->
                    if (canFallback && _uiState.value.isLiveStudioActive) {
                        voiceEngine.startFocusAudioCapture(
                            noiseShieldEnabled = s.noiseShieldEnabled,
                            noiseSensitivity = s.noiseSensitivity
                        ) { err ->
                            _uiState.value = _uiState.value.copy(liveStatusNotice = err)
                        }
                    } else {
                        _uiState.value = _uiState.value.copy(liveStatusNotice = msg)
                    }
                }
            )
        }
    }

    /**
     * Unified handler when tapping 'Done' on Live Speak button:
     * supports both Focus AudioRecord WAV capture and Instant SpeechRecognizer dictation.
     */
    fun finishLiveVoiceTurn() {
        val wavBytes = voiceEngine.finishFocusAudioCapture()
        if (wavBytes == null) {
            val captured = _uiState.value.liveUserTranscript.trim()
            if (captured.isNotBlank()) {
                askLiveVisionAndVoice(captured)
            }
            return
        }
        val voiceLang = settings.value.voiceLanguage
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isTranscribingAudio = true)
            try {
                val spoken = aiRepository.transcribeNoisyAudio(wavBytes, voiceLang)
                _uiState.value = _uiState.value.copy(isTranscribingAudio = false)
                if (spoken.isNotBlank()) {
                    _uiState.value = _uiState.value.copy(liveUserTranscript = spoken)
                    askLiveVisionAndVoice(spoken)
                }
            } catch (e: TimeoutCancellationException) {
                _uiState.value = _uiState.value.copy(
                    isTranscribingAudio = false,
                    liveStatusNotice = "Voice transcription timed out."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Live audio transcription error", e)
                _uiState.value = _uiState.value.copy(
                    isTranscribingAudio = false,
                    liveStatusNotice = formatUserFriendlyAiError(e)
                )
            }
        }
    }

    fun askLiveVisionAndVoice(question: String? = null) {
        val s = settings.value
        val prompt = question?.trim().takeIf { !it.isNullOrBlank() } ?: if (s.appLanguage == AppLanguage.BENGALI) {
            "এই মুহূর্তে ক্যামেরায় কী দেখা যাচ্ছে তা সংক্ষেপে ও স্পষ্টভাবে বলো।"
        } else {
            "Briefly and clearly describe what you see in the camera view right now."
        }

        val frame = if (s.liveAutoAttachCamera) latestCameraFrame else null
        userExplicitlyStopped = false
        lastAutoSelectAttempted = true
        voiceEngine.stopSpeaking()

        _uiState.value = _uiState.value.copy(
            liveUserTranscript = prompt,
            liveAiTranscript = "",
            isGenerating = true,
            liveStatusNotice = null
        )

        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            var sessionId = _uiState.value.activeSessionId
            try {
                if (sessionId == null) {
                    val createdId = cloudRepository.createSession(
                        userId = currentUserId,
                        rawTitle = prompt.take(48)
                    ).getOrThrow()
                    sessionId = createdId
                    _uiState.value = _uiState.value.copy(activeSessionId = createdId)
                }

                val savedPath = if (frame != null) saveBitmapLocally(frame) else null
                val history = cloudRepository.getMessagesOnce(currentUserId, sessionId)

                val userMsgId = cloudRepository.addMessage(
                    userId = currentUserId,
                    sessionId = sessionId,
                    role = "user",
                    rawContent = prompt,
                    sourceMode = "LIVE_VISION",
                    hasImage = frame != null
                ).getOrThrow()

                if (savedPath != null) {
                    _uiState.value = _uiState.value.copy(
                        localImagePaths = _uiState.value.localImagePaths + (userMsgId to savedPath)
                    )
                }

                val buffer = StringBuilder()
                aiRepository.streamChatReply(
                    historyMessages = history,
                    userPrompt = prompt,
                    attachedImage = frame,
                    persona = s.aiPersona,
                    appLanguage = s.appLanguage,
                    fastOnly = s.fastModelOnly,
                    isVoiceMode = true
                ).collect { partial ->
                    buffer.clear()
                    buffer.append(partial)
                    _uiState.value = _uiState.value.copy(liveAiTranscript = partial)
                }

                val answer = buffer.toString().trim()
                if (answer.isNotEmpty()) {
                    cloudRepository.addMessage(
                        userId = currentUserId,
                        sessionId = sessionId,
                        role = "model",
                        rawContent = answer,
                        sourceMode = "LIVE_VISION"
                    ).getOrThrow()
                    cloudRepository.touchSession(currentUserId, sessionId)
                    _uiState.value = _uiState.value.copy(
                        isGenerating = false,
                        liveAiTranscript = answer
                    )

                    if (s.autoSpeakReplies && !userExplicitlyStopped && !_uiState.value.isLiveVoicePaused) {
                        voiceEngine.speak(
                            text = answer,
                            rate = s.ttsSpeechRate,
                            pitch = s.ttsPitch
                        )
                    }
                } else {
                    _uiState.value = _uiState.value.copy(
                        isGenerating = false,
                        liveStatusNotice = "Empty AI response."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                _uiState.value = _uiState.value.copy(
                    isGenerating = false,
                    liveStatusNotice = "Live AI timed out. Please try again."
                )
            } catch (e: CancellationException) {
                if (!userExplicitlyStopped) throw e
            } catch (e: Exception) {
                Log.e(TAG, "Live vision AI failed", e)
                _uiState.value = _uiState.value.copy(
                    isGenerating = false,
                    liveStatusNotice = formatUserFriendlyAiError(e)
                )
            }
        }
    }

    fun snapCameraFrameToChat() {
        val frame = latestCameraFrame ?: return
        _uiState.value = _uiState.value.copy(
            attachedBitmap = frame,
            isLiveStudioActive = false,
            isFlashOn = false
        )
    }

    fun stopAllVoiceAndAudio() {
        voiceEngine.stopAllListening()
        stopVoiceAi()
    }

    // --- Settings Updates ---

    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch {
        settingsRepository.updateThemeMode(mode)
    }

    fun setAppLanguage(lang: AppLanguage) = viewModelScope.launch {
        settingsRepository.updateAppLanguage(lang)
    }

    fun setVoiceLanguage(lang: VoiceLanguage) = viewModelScope.launch {
        settingsRepository.updateVoiceLanguage(lang)
    }

    fun setNoiseShield(enabled: Boolean) = viewModelScope.launch {
        settingsRepository.updateNoiseShield(enabled)
    }

    fun setUltraNoiseFocusMic(enabled: Boolean) = viewModelScope.launch {
        settingsRepository.updateUltraNoiseFocusMic(enabled)
    }

    fun setNoiseSensitivity(value: Float) = viewModelScope.launch {
        settingsRepository.updateNoiseSensitivity(value)
    }

    fun setAutoSpeakReplies(enabled: Boolean) = viewModelScope.launch {
        settingsRepository.updateAutoSpeakReplies(enabled)
    }

    fun setTtsRate(rate: Float) = viewModelScope.launch {
        settingsRepository.updateTtsRate(rate)
    }

    fun setTtsPitch(pitch: Float) = viewModelScope.launch {
        settingsRepository.updateTtsPitch(pitch)
    }

    fun setAiPersona(persona: AiPersona) = viewModelScope.launch {
        settingsRepository.updateAiPersona(persona)
    }

    fun setFastModelOnly(enabled: Boolean) = viewModelScope.launch {
        settingsRepository.updateFastModelOnly(enabled)
    }

    fun setLiveAutoAttachCamera(enabled: Boolean) = viewModelScope.launch {
        settingsRepository.updateLiveAutoAttachCamera(enabled)
    }

    fun setDefaultBackCamera(isBack: Boolean) = viewModelScope.launch {
        settingsRepository.updateDefaultBackCamera(isBack)
    }

    private suspend fun saveBitmapLocally(bitmap: Bitmap): String? = withContext(Dispatchers.IO) {
        try {
            val dir = File(appContext.filesDir, "chat_images").apply { mkdirs() }
            val file = File(dir, "img_${UUID.randomUUID()}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            file.absolutePath
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save chat image locally", e)
            null
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceEngine.release()
    }
}
