package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.NoiseControlOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.settings.AiPersona
import com.example.data.settings.AppLanguage
import com.example.data.settings.UserSettings
import com.example.data.settings.VoiceLanguage
import com.example.ui.AuraStrings
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.BioluminescentEmerald
import com.example.ui.theme.ElectricCyan
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    strings: AuraStrings,
    userDisplayName: String?,
    userEmail: String?,
    userPhotoUrl: String?,
    onBack: () -> Unit,
    onThemeChange: (AppThemeMode) -> Unit,
    onAppLanguageChange: (AppLanguage) -> Unit,
    onVoiceLanguageChange: (VoiceLanguage) -> Unit,
    onNoiseShieldChange: (Boolean) -> Unit,
    onUltraFocusMicChange: (Boolean) -> Unit,
    onNoiseSensitivityChange: (Float) -> Unit,
    onAutoSpeakChange: (Boolean) -> Unit,
    onTtsRateChange: (Float) -> Unit,
    onTtsPitchChange: (Float) -> Unit,
    onAiPersonaChange: (AiPersona) -> Unit,
    onFastModelChange: (Boolean) -> Unit,
    onLiveAutoCameraChange: (Boolean) -> Unit,
    onDefaultBackCameraChange: (Boolean) -> Unit,
    onClearAllHistory: () -> Unit,
    onSignOut: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var showClearDialog by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = strings.settingsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                // Google Account & Cloud Sync Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!userPhotoUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = userPhotoUrl,
                                    contentDescription = userDisplayName ?: "Google account avatar",
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.AccountCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = userDisplayName?.takeIf { it.isNotBlank() } ?: strings.accountSectionTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!userEmail.isNullOrBlank()) {
                                    Text(
                                        text = userEmail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = BioluminescentEmerald.copy(alpha = 0.16f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CloudDone,
                                            contentDescription = null,
                                            tint = BioluminescentEmerald,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = strings.cloudSyncBadge,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BioluminescentEmerald
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { showSignOutDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sign_out_button"),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(strings.signOut)
                        }
                    }
                }
            }

            item {
                // Free Zero-API-Key Status Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                    ),
                    border = BorderStroke(1.dp, BioluminescentEmerald.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = strings.freeZeroKeyTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = strings.freeZeroKeyDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Section 1: Power Voice & Noise Shield
            item {
                SettingsSectionCard(
                    title = strings.sectionVoiceNoise,
                    icon = Icons.Rounded.NoiseControlOff
                ) {
                    SwitchSettingRow(
                        title = strings.settingNoiseShield,
                        subtitle = strings.settingNoiseShieldSub,
                        checked = settings.noiseShieldEnabled,
                        onCheckedChange = onNoiseShieldChange,
                        testTag = "setting_noise_shield_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchSettingRow(
                        title = strings.settingUltraFocusMic,
                        subtitle = strings.settingUltraFocusMicSub,
                        checked = settings.ultraNoiseFocusMic,
                        onCheckedChange = onUltraFocusMicChange,
                        testTag = "setting_ultra_focus_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = strings.settingNoiseSensitivity,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "${(settings.noiseSensitivity * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = settings.noiseSensitivity,
                            onValueChange = onNoiseSensitivityChange,
                            valueRange = 0.2f..1.0f
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(modifier = Modifier.padding(top = 8.dp)) {
                        Text(
                            text = strings.settingVoiceLanguage,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = settings.voiceLanguage == VoiceLanguage.BENGALI,
                                onClick = { onVoiceLanguageChange(VoiceLanguage.BENGALI) },
                                label = { Text("বাংলা (bn-BD)") }
                            )
                            FilterChip(
                                selected = settings.voiceLanguage == VoiceLanguage.ENGLISH,
                                onClick = { onVoiceLanguageChange(VoiceLanguage.ENGLISH) },
                                label = { Text("English (en-US)") }
                            )
                        }
                    }
                }
            }

            // Section 2: TTS Voice Output
            item {
                SettingsSectionCard(
                    title = strings.sectionTtsOutput,
                    icon = Icons.Rounded.RecordVoiceOver
                ) {
                    SwitchSettingRow(
                        title = strings.settingAutoSpeak,
                        subtitle = strings.settingAutoSpeakSub,
                        checked = settings.autoSpeakReplies,
                        onCheckedChange = onAutoSpeakChange,
                        testTag = "setting_auto_speak_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(strings.settingSpeechRate, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${String.format(Locale.US, "%.2f", settings.ttsSpeechRate)}x",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = settings.ttsSpeechRate,
                            onValueChange = onTtsRateChange,
                            valueRange = 0.7f..1.5f
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(strings.settingSpeechPitch, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${String.format(Locale.US, "%.2f", settings.ttsPitch)}x",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = settings.ttsPitch,
                            onValueChange = onTtsPitchChange,
                            valueRange = 0.75f..1.35f
                        )
                    }
                }
            }

            // Section 3: AI Engine & Persona
            item {
                SettingsSectionCard(
                    title = strings.sectionAiEngine,
                    icon = Icons.Rounded.AutoAwesome
                ) {
                    Text(
                        text = strings.settingPersona,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(8.dp))
                    val personas = listOf(
                        AiPersona.BALANCED to if (settings.appLanguage == AppLanguage.BENGALI) "ভারসাম্যপূর্ণ" else "Balanced",
                        AiPersona.CREATIVE to if (settings.appLanguage == AppLanguage.BENGALI) "সৃজনশীল" else "Creative",
                        AiPersona.TECHNICAL to if (settings.appLanguage == AppLanguage.BENGALI) "টেকনিক্যাল" else "Technical",
                        AiPersona.CONCISE to if (settings.appLanguage == AppLanguage.BENGALI) "সংক্ষিপ্ত" else "Concise"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        personas.take(2).forEach { (persona, label) ->
                            FilterChip(
                                selected = settings.aiPersona == persona,
                                onClick = { onAiPersonaChange(persona) },
                                label = { Text(label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        personas.drop(2).forEach { (persona, label) ->
                            FilterChip(
                                selected = settings.aiPersona == persona,
                                onClick = { onAiPersonaChange(persona) },
                                label = { Text(label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    SwitchSettingRow(
                        title = strings.settingFastModel,
                        subtitle = strings.settingFastModelSub,
                        checked = settings.fastModelOnly,
                        onCheckedChange = onFastModelChange,
                        testTag = "setting_fast_model_switch"
                    )
                }
            }

            // Section 4: Live Camera Defaults
            item {
                SettingsSectionCard(
                    title = strings.sectionCamera,
                    icon = Icons.Rounded.CameraAlt
                ) {
                    SwitchSettingRow(
                        title = strings.settingLiveAutoCamera,
                        subtitle = strings.settingLiveAutoCameraSub,
                        checked = settings.liveAutoAttachCamera,
                        onCheckedChange = onLiveAutoCameraChange,
                        testTag = "setting_live_camera_attach_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(modifier = Modifier.padding(top = 8.dp)) {
                        Text(strings.settingDefaultCamera, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = settings.defaultBackCamera,
                                onClick = { onDefaultBackCameraChange(true) },
                                label = { Text(strings.backCamera) }
                            )
                            FilterChip(
                                selected = !settings.defaultBackCamera,
                                onClick = { onDefaultBackCameraChange(false) },
                                label = { Text(strings.frontCamera) }
                            )
                        }
                    }
                }
            }

            // Section 5: Appearance & Language
            item {
                SettingsSectionCard(
                    title = strings.sectionAppearance,
                    icon = Icons.Rounded.Palette
                ) {
                    Text(strings.settingAppLanguage, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settings.appLanguage == AppLanguage.BENGALI,
                            onClick = { onAppLanguageChange(AppLanguage.BENGALI) },
                            label = { Text("বাংলা") }
                        )
                        FilterChip(
                            selected = settings.appLanguage == AppLanguage.ENGLISH,
                            onClick = { onAppLanguageChange(AppLanguage.ENGLISH) },
                            label = { Text("English") }
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    Text(strings.settingTheme, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settings.themeMode == AppThemeMode.DARK,
                            onClick = { onThemeChange(AppThemeMode.DARK) },
                            label = { Text("Obsidian Dark") }
                        )
                        FilterChip(
                            selected = settings.themeMode == AppThemeMode.LIGHT,
                            onClick = { onThemeChange(AppThemeMode.LIGHT) },
                            label = { Text("Aurora Light") }
                        )
                        FilterChip(
                            selected = settings.themeMode == AppThemeMode.SYSTEM,
                            onClick = { onThemeChange(AppThemeMode.SYSTEM) },
                            label = { Text("Auto") }
                        )
                    }
                }
            }

            // Section 6: Clear Chat History
            item {
                OutlinedButton(
                    onClick = { showClearDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .testTag("clear_history_button"),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.clearAllHistory)
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(strings.clearHistoryConfirmTitle) },
            text = { Text(strings.clearHistoryConfirmDesc) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllHistory()
                        showClearDialog = false
                        Toast.makeText(context, strings.historyClearedToast, Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text(strings.confirmDelete, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(strings.cancel)
                }
            }
        )
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text(strings.signOutConfirmTitle) },
            text = { Text(strings.signOutConfirmDesc) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        onSignOut()
                    }
                ) {
                    Text(strings.signOut, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text(strings.cancel)
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
