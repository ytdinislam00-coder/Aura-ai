package com.example

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.data.cloud.ChatCloudRepository
import com.example.data.settings.SettingsRepository
import com.example.data.settings.UserSettings
import com.example.ui.AuraViewModel
import com.example.ui.getAuraStrings
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.LiveStudioScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AuraTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ROUTE_CHAT = "chat"
private const val ROUTE_LIVE = "live"
private const val ROUTE_SETTINGS = "settings"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            AuraAppRoot()
        }
    }
}

private fun authStateFlow(auth: FirebaseAuth): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    auth.addAuthStateListener(listener)
    trySend(auth.currentUser)
    awaitClose { auth.removeAuthStateListener(listener) }
}

@Composable
fun AuraAppRoot() {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val scope = rememberCoroutineScope()

    val settingsRepo = remember(appContext) { SettingsRepository(appContext) }
    val settingsFlow = remember(settingsRepo) { settingsRepo.settingsFlow }
    val settings by settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())

    val currentUserFlow = remember { authStateFlow(Firebase.auth) }
    val currentUser by currentUserFlow.collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    val strings = getAuraStrings(settings.appLanguage)

    AuraTheme(themeMode = settings.themeMode) {
        val user = currentUser
        if (user == null) {
            AuthScreen(
                strings = strings,
                currentLanguage = settings.appLanguage,
                onToggleLanguage = { nextLang ->
                    scope.launch { settingsRepo.updateAppLanguage(nextLang) }
                }
            )
        } else {
            val db = remember(appContext) {
                FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))
            }
            val cloudRepo = remember(db) { ChatCloudRepository(db, Firebase.auth) }

            key(user.uid) {
                val auraViewModel: AuraViewModel = viewModel(
                    key = user.uid,
                    factory = viewModelFactory {
                        initializer { AuraViewModel(appContext, cloudRepo, user.uid) }
                    }
                )
                AuthenticatedAuraContent(
                    viewModel = auraViewModel,
                    user = user
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedAuraContent(
    viewModel: AuraViewModel,
    user: FirebaseUser
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val messages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val isListening by viewModel.isListening.collectAsStateWithLifecycle()
    val micLevel by viewModel.micLevel.collectAsStateWithLifecycle()
    val hardwareNoiseShield by viewModel.hardwareNoiseShieldActive.collectAsStateWithLifecycle()

    val strings = getAuraStrings(settings.appLanguage)
    val navController = rememberNavController()

    val handleSignOut: () -> Unit = {
        scope.launch {
            viewModel.stopAllVoiceAndAudio()
            withContext(NonCancellable) {
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w("MainActivity", "Failed to clear credential state on sign-out", e)
                }
                Firebase.auth.signOut()
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = ROUTE_CHAT
    ) {
        composable(ROUTE_CHAT) {
            ChatScreen(
                uiState = uiState,
                settings = settings,
                strings = strings,
                userDisplayName = user.displayName,
                userEmail = user.email,
                userPhotoUrl = user.photoUrl?.toString(),
                sessions = sessions,
                messages = messages,
                isSpeaking = isSpeaking,
                isListening = isListening,
                micLevel = micLevel,
                hardwareNoiseShieldActive = hardwareNoiseShield,
                onSelectSession = viewModel::selectSession,
                onNewChat = viewModel::startNewChat,
                onDeleteSession = viewModel::deleteSession,
                onComposerChange = viewModel::updateComposerText,
                onSend = { viewModel.sendChatMessage() },
                onStarterClick = { starter ->
                    viewModel.sendChatMessage(overridePrompt = starter)
                },
                onStopVoiceAi = viewModel::stopVoiceAi,
                onStartPowerVoiceTyping = { viewModel.startPowerVoiceTyping() },
                onSwitchVoiceTypingMode = viewModel::switchVoiceTypingMode,
                onFinishPowerVoiceTyping = viewModel::finishPowerVoiceTyping,
                onCancelPowerVoiceTyping = viewModel::cancelPowerVoiceTyping,
                onSpeakMessage = viewModel::speakMessage,
                onRegenerateLast = viewModel::regenerateLastResponse,
                onAttachImageUri = viewModel::attachImageFromUri,
                onClearAttachedImage = viewModel::clearAttachedImage,
                onDismissError = viewModel::dismissError,
                onOpenLiveStudio = {
                    viewModel.enterLiveStudio()
                    navController.navigate(ROUTE_LIVE)
                },
                onOpenSettings = {
                    navController.navigate(ROUTE_SETTINGS)
                }
            )
        }

        composable(ROUTE_LIVE) {
            LiveStudioScreen(
                uiState = uiState,
                settings = settings,
                strings = strings,
                isSpeaking = isSpeaking,
                isListening = isListening,
                micLevel = micLevel,
                onBack = {
                    viewModel.exitLiveStudio()
                    navController.popBackStack()
                },
                onUpdateCameraFrame = viewModel::updateCameraFrame,
                onUpdateFlashSupport = viewModel::updateCameraFlashSupport,
                onToggleFlash = viewModel::toggleCameraFlash,
                onFlipCamera = viewModel::flipCameraLens,
                onToggleAutoVision = viewModel::setLiveAutoAttachCamera,
                onToggleVoicePause = viewModel::toggleLiveVoicePause,
                onStopVoiceAi = viewModel::stopLiveVoiceAiOnly,
                onStartLiveVoiceTurn = viewModel::startLiveVoiceTurn,
                onFinishLiveVoiceTurn = viewModel::finishLiveVoiceTurn,
                onAskLiveView = { viewModel.askLiveVisionAndVoice() },
                onSnapToChat = {
                    viewModel.snapCameraFrameToChat()
                    navController.popBackStack()
                }
            )
        }

        composable(ROUTE_SETTINGS) {
            SettingsScreen(
                settings = settings,
                strings = strings,
                userDisplayName = user.displayName,
                userEmail = user.email,
                userPhotoUrl = user.photoUrl?.toString(),
                onBack = { navController.popBackStack() },
                onThemeChange = viewModel::setThemeMode,
                onAppLanguageChange = viewModel::setAppLanguage,
                onVoiceLanguageChange = viewModel::setVoiceLanguage,
                onNoiseShieldChange = viewModel::setNoiseShield,
                onUltraFocusMicChange = viewModel::setUltraNoiseFocusMic,
                onNoiseSensitivityChange = viewModel::setNoiseSensitivity,
                onAutoSpeakChange = viewModel::setAutoSpeakReplies,
                onTtsRateChange = viewModel::setTtsRate,
                onTtsPitchChange = viewModel::setTtsPitch,
                onAiPersonaChange = viewModel::setAiPersona,
                onFastModelChange = viewModel::setFastModelOnly,
                onLiveAutoCameraChange = viewModel::setLiveAutoAttachCamera,
                onDefaultBackCameraChange = viewModel::setDefaultBackCamera,
                onClearAllHistory = viewModel::clearAllHistory,
                onSignOut = handleSignOut
            )
        }
    }
}
