package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.cloud.CloudChatMessage
import com.example.data.settings.AiPersona
import com.example.data.settings.AppLanguage
import com.example.data.settings.VoiceLanguage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

private const val TAG = "AuraAiRepository"
private const val PRIMARY_TIMEOUT_MS = 18_000L
private const val SECONDARY_TIMEOUT_MS = 18_000L
private const val FALLBACK_TIMEOUT_MS = 22_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_AUTH_REGEX = Regex("\\b(?:400|401|403)\\b")
private val RETRYABLE_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
    "free tier is not available",
    "not available for this project",
    "billing"
)

class AuraAiRepository {

    private fun buildSystemInstruction(
        persona: AiPersona,
        language: AppLanguage,
        isVoiceMode: Boolean
    ): Content {
        val personaRule = when (persona) {
            AiPersona.BALANCED -> "Be warm, intelligent, clear, and genuinely helpful."
            AiPersona.CREATIVE -> "Be imaginative, expressive, and inspiring while remaining accurate."
            AiPersona.TECHNICAL -> "Be precise, structured, and technically thorough with clean examples."
            AiPersona.CONCISE -> "Be ultra-concise, direct, and crisp. Avoid filler words."
        }
        val voiceRule = if (isVoiceMode) {
            "You are responding in Live Voice mode. Keep responses natural, conversational, and easy to listen to (2 to 4 clear sentences unless asked for details), and avoid heavy markdown tables or raw symbols."
        } else {
            "Format text cleanly with clear structure when helpful."
        }
        val langHint = if (language == AppLanguage.BENGALI) {
            "Respond in the user's language (default to natural, fluent Bengali if ambiguous, or English if the user writes/speaks in English)."
        } else {
            "Respond in the user's language (default to English if ambiguous, or Bengali if the user writes/speaks in Bengali)."
        }
        return content {
            text("You are Aura AI, an attentive, next-generation multimodal assistant. $personaRule $voiceRule $langHint")
        }
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstruction: Content? = null
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = systemInstruction
    )

    private val primaryTranscribeModel by lazy {
        createModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val secondaryTranscribeModel by lazy {
        createModel("gemini-3.8-flash", ThinkingLevel.LOW)
    }

    private val fallbackTranscribeModel by lazy {
        createModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun shouldFailoverToAlternateModel(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_AUTH_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                RETRYABLE_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runAcrossModels(
        models: List<Pair<GenerativeModel, Long>>,
        block: suspend (GenerativeModel) -> T
    ): T {
        var lastError: Exception? = null
        for ((index, pair) in models.withIndex()) {
            val (model, timeoutMs) = pair
            val isLast = index == models.lastIndex
            try {
                return withTimeout(timeoutMs) { block(model) }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                Log.w(TAG, "Model attempt #$index timed out after ${timeoutMs}ms", e)
                if (isLast) throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (isLast || !shouldFailoverToAlternateModel(e)) {
                    throw e
                }
                Log.w(TAG, "Model attempt #$index failed (${e.message}); trying next free-tier model", e)
            }
        }
        throw lastError ?: IllegalStateException("No AI models available")
    }

    fun streamChatReply(
        historyMessages: List<CloudChatMessage>,
        userPrompt: String,
        attachedImage: Bitmap?,
        persona: AiPersona,
        appLanguage: AppLanguage,
        fastOnly: Boolean,
        isVoiceMode: Boolean = false
    ): Flow<String> = flow {
        val sysInstruction = buildSystemInstruction(persona, appLanguage, isVoiceMode)
        val primary by lazy { createModel("gemini-4-hydrogen", ThinkingLevel.LOW, sysInstruction) }
        val secondary by lazy { createModel("gemini-3.8-flash", ThinkingLevel.LOW, sysInstruction) }
        val fallback by lazy { createModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, sysInstruction) }

        val formattedHistory = historyMessages
            .filter { !it.errorFlag && it.content.isNotBlank() }
            .takeLast(16)
            .map { msg ->
                val roleName = if (msg.role == "user") "user" else "model"
                content(roleName) { text(msg.content) }
            }

        val inputContent = content("user") {
            if (attachedImage != null) {
                image(scaleBitmapForUpload(attachedImage))
            }
            text(userPrompt.ifBlank { "Please analyze what you see in this image." })
        }

        val attempts: List<Pair<GenerativeModel, Long>> = if (fastOnly) {
            listOf(fallback to FALLBACK_TIMEOUT_MS)
        } else {
            listOf(
                primary to PRIMARY_TIMEOUT_MS,
                secondary to SECONDARY_TIMEOUT_MS,
                fallback to FALLBACK_TIMEOUT_MS
            )
        }

        var lastError: Exception? = null
        var succeeded = false

        for ((index, pair) in attempts.withIndex()) {
            val (model, timeoutMs) = pair
            val isLast = index == attempts.lastIndex
            val fullBuffer = StringBuilder()
            try {
                withTimeout(timeoutMs) {
                    val chat = model.startChat(history = formattedHistory)
                    chat.sendMessageStream(inputContent).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            fullBuffer.append(delta)
                            emit(fullBuffer.toString())
                        }
                    }
                }
                succeeded = true
                break
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                Log.w(TAG, "Chat stream attempt #$index timed out", e)
                if (isLast) throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (isLast || !shouldFailoverToAlternateModel(e)) {
                    throw e
                }
                Log.w(TAG, "Chat stream attempt #$index failed (${e.message}); trying next model", e)
            }
        }

        if (!succeeded && lastError != null) {
            throw lastError
        }
    }

    suspend fun transcribeNoisyAudio(
        wavBytes: ByteArray,
        voiceLanguage: VoiceLanguage
    ): String {
        val langHint = when (voiceLanguage) {
            VoiceLanguage.BENGALI -> "The primary speaker is likely speaking Bengali (বাংলা) or mixed Bengali-English."
            VoiceLanguage.ENGLISH -> "The primary speaker is speaking English (or mixed English-Bengali)."
        }
        val audioPrompt = content("user") {
            inlineData(wavBytes, "audio/wav")
            text(
                "Listen with extreme focus ONLY to the primary foreground human speaker's voice. " +
                    "Ignore all background crowd chatter, traffic, wind, TV, fan hum, and ambient noise. " +
                    "$langHint Transcribe ONLY the exact words spoken by the foreground speaker cleanly, " +
                    "with proper punctuation, and NO commentary or explanation. If only background noise or silence is heard, return an empty string."
            )
        }

        val models = listOf(
            primaryTranscribeModel to PRIMARY_TIMEOUT_MS,
            secondaryTranscribeModel to SECONDARY_TIMEOUT_MS,
            fallbackTranscribeModel to FALLBACK_TIMEOUT_MS
        )

        val response = runAcrossModels(models) { model ->
            model.generateContent(audioPrompt)
        }
        return response.text.orEmpty().trim()
    }

    private fun scaleBitmapForUpload(bitmap: Bitmap, maxDim: Int = 1024): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }
}
