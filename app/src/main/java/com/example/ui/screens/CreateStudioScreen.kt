package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.model.VideoAspectRatio
import com.example.data.model.VideoLanguage
import com.example.data.model.VideoLengthPreset
import com.example.data.model.YouTubePrivacy
import com.example.media.VoiceInputHelper
import com.example.ui.viewmodel.PipelineStatus
import com.example.ui.viewmodel.YouTubeState

private val QUICK_TOPICS = listOf(
    "5 AI Tools Jo Aapke 10 Ghante Bachaye",
    "Morning Routine for High Focus & Energy",
    "Space Ka Sabse Bada Rahasya Black Hole",
    "3 Smart Money Habits Under 25"
)

@Composable
fun CreateStudioScreen(
    pipeline: PipelineStatus,
    youtubeState: YouTubeState,
    onConnectYouTube: (Activity) -> Unit,
    onLaunchAutomation: (
        topic: String,
        language: VideoLanguage,
        aspectRatio: VideoAspectRatio,
        lengthPreset: VideoLengthPreset,
        autoRender: Boolean,
        autoUpload: Boolean,
        privacy: YouTubePrivacy
    ) -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val voiceHelper = remember(context) { VoiceInputHelper(context.applicationContext) }
    val voiceState by voiceHelper.state.collectAsStateWithLifecycle()

    DisposableEffect(voiceHelper) {
        onDispose { voiceHelper.stopListening() }
    }

    var topicText by rememberSaveable { mutableStateOf("") }
    var selectedLanguage by rememberSaveable { mutableStateOf(VideoLanguage.HINGLISH) }
    var selectedLengthPreset by rememberSaveable { mutableStateOf(VideoLengthPreset.SHORT_30S) }
    var selectedRatio by rememberSaveable { mutableStateOf(VideoAspectRatio.SHORTS_9_16) }
    var autoRender by rememberSaveable { mutableStateOf(true) }
    var autoUpload by rememberSaveable { mutableStateOf(false) }
    var selectedPrivacy by rememberSaveable { mutableStateOf(YouTubePrivacy.PRIVATE) }

    val startVoiceCapture = {
        voiceHelper.clearError()
        voiceHelper.startListening(selectedLanguage.speechLocale) { spoken ->
            topicText = spoken
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceCapture()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // YouTube Channel Connection Pill
            YouTubeChannelCard(
                youtubeState = youtubeState,
                onConnectClick = { activity?.let(onConnectYouTube) }
            )

            // Voice Topic Hero Card
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Speak Your Topic",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Bolkar ya likhkar topic dein — AI script, edit, thumbnail aur upload karega",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Pulsing Mic Area
                    VoiceMicTrigger(
                        isListening = voiceState.isListening,
                        rmsLevel = voiceState.rmsLevel,
                        partialText = voiceState.partialText,
                        onToggleMic = {
                            if (voiceState.isListening) {
                                voiceHelper.stopListening()
                            } else {
                                val hasPerm = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasPerm) {
                                    startVoiceCapture()
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        }
                    )

                    if (!voiceState.errorMessage.isNullOrBlank()) {
                        Text(
                            text = voiceState.errorMessage!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    OutlinedTextField(
                        value = topicText,
                        onValueChange = { topicText = it },
                        label = { Text("Video Topic / Idea") },
                        placeholder = { Text("e.g. Top 5 AI apps jo students ke liye best hain") },
                        minLines = 2,
                        maxLines = 4,
                        shape = MaterialTheme.shapes.medium,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("topic_input_field")
                    )

                    // Quick viral topic chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QUICK_TOPICS.forEach { sample ->
                            FilterChip(
                                selected = topicText == sample,
                                onClick = { topicText = sample },
                                label = { Text(sample, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                }
            }

            // Studio Production Settings
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Video Type & Duration",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val isLong = selectedLengthPreset.isLongForm
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (!isLong) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .border(
                                    width = if (!isLong) 1.5.dp else 1.dp,
                                    color = if (!isLong) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = MaterialTheme.shapes.medium
                                )
                                .clickable {
                                    selectedLengthPreset = VideoLengthPreset.SHORT_30S
                                    selectedRatio = VideoAspectRatio.SHORTS_9_16
                                }
                                .padding(12.dp)
                                .testTag("mode_short_video")
                        ) {
                            Column {
                                Text("Short Video", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "9:16 Reels / Shorts\n30s or 60s",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (isLong) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .border(
                                    width = if (isLong) 1.5.dp else 1.dp,
                                    color = if (isLong) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = MaterialTheme.shapes.medium
                                )
                                .clickable {
                                    selectedLengthPreset = VideoLengthPreset.LONG_2M
                                    selectedRatio = VideoAspectRatio.VIDEO_16_9
                                }
                                .padding(12.dp)
                                .testTag("mode_long_video")
                        ) {
                            Column {
                                Text("Long Video", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "16:9 YouTube Chapters\n2-6 Minutes",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Text("Duration Preset", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val matchingPresets = VideoLengthPreset.entries.filter {
                        it.isLongForm == selectedLengthPreset.isLongForm
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        matchingPresets.forEach { preset ->
                            FilterChip(
                                selected = selectedLengthPreset == preset,
                                onClick = { selectedLengthPreset = preset },
                                label = { Text("${preset.label} (${preset.subtitle})") },
                                modifier = Modifier.testTag("length_chip_${preset.name.lowercase()}")
                            )
                        }
                    }

                    Text("Aspect Ratio", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        VideoAspectRatio.entries.forEach { ratio ->
                            FilterChip(
                                selected = selectedRatio == ratio,
                                onClick = { selectedRatio = ratio },
                                label = { Text(ratio.label) },
                                modifier = Modifier.testTag("ratio_chip_${ratio.value}")
                            )
                        }
                    }

                    Text("Voiceover & Script Language", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        VideoLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = selectedLanguage == lang,
                                onClick = { selectedLanguage = lang },
                                label = { Text(lang.label) },
                                modifier = Modifier.testTag("lang_chip_${lang.code}")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Render MP4 Video", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Adds AI voiceover, captions & motion effects automatically",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoRender,
                            onCheckedChange = {
                                autoRender = it
                                if (!it) autoUpload = false
                            },
                            modifier = Modifier.testTag("auto_render_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Upload to YouTube", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Publishes directly with viral hashtags & thumbnail",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoUpload,
                            onCheckedChange = {
                                autoUpload = it
                                if (it) autoRender = true
                            },
                            modifier = Modifier.testTag("auto_upload_switch")
                        )
                    }

                    AnimatedVisibility(visible = autoUpload) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("YouTube Visibility", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                YouTubePrivacy.entries.forEach { privacy ->
                                    FilterChip(
                                        selected = selectedPrivacy == privacy,
                                        onClick = { selectedPrivacy = privacy },
                                        label = { Text(privacy.label) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Live Automation Pipeline Progress / Error Card
            AnimatedVisibility(visible = pipeline.isRunning || !pipeline.error.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (!pipeline.error.isNullOrBlank()) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!pipeline.error.isNullOrBlank()) {
                            Text(
                                text = "Automation Stopped",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = pipeline.error!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            OutlinedButton(onClick = onClearError) {
                                Text("Dismiss")
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = pipeline.step.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            LinearProgressIndicator(
                                progress = { pipeline.progress.coerceIn(0.05f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = MaterialTheme.colorScheme.secondary
                            )
                            if (pipeline.detail.isNotBlank()) {
                                Text(
                                    text = pipeline.detail,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Action Buttons
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        onLaunchAutomation(
                            topicText,
                            selectedLanguage,
                            selectedRatio,
                            selectedLengthPreset,
                            autoRender,
                            autoUpload,
                            selectedPrivacy
                        )
                    },
                    enabled = !pipeline.isRunning && topicText.isNotBlank(),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("launch_automation_button")
                ) {
                    Icon(
                        imageVector = if (autoUpload) Icons.Filled.CloudUpload else Icons.Filled.AutoAwesome,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            autoUpload -> "Create, Edit & Upload to YouTube"
                            autoRender -> "Auto-Create & Render Video"
                            else -> "Generate Blueprint & Visuals"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (autoRender) {
                    OutlinedButton(
                        onClick = {
                            onLaunchAutomation(
                                topicText,
                                selectedLanguage,
                                selectedRatio,
                                selectedLengthPreset,
                                false,
                                false,
                                selectedPrivacy
                            )
                        },
                        enabled = !pipeline.isRunning && topicText.isNotBlank(),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("generate_blueprint_only_button")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Generate Script & Edit Before Rendering")
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun VoiceMicTrigger(
    isListening: Boolean,
    rmsLevel: Float,
    partialText: String,
    onToggleMic: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "micPulse")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.14f + rmsLevel * 0.15f else 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            )
            .clickable(onClick = onToggleMic)
            .padding(14.dp)
            .testTag("voice_mic_button"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .scale(if (isListening) pulse else 1f)
                .clip(CircleShape)
                .background(
                    if (isListening) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                contentDescription = if (isListening) "Stop recording topic" else "Speak video topic",
                tint = if (isListening) Color.Black else Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isListening) "Listening... Speak clearly" else "Tap Mic to Speak Topic",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (isListening && partialText.isNotBlank()) {
                    "\"$partialText\""
                } else {
                    "Supports Hindi, Hinglish & English voice recognition"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (isListening) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}

@Composable
fun YouTubeChannelCard(
    youtubeState: YouTubeState,
    onConnectClick: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val ch = youtubeState.channel
            if (ch != null) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!ch.avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = ch.avatarUrl,
                            contentDescription = "YouTube channel avatar",
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.VideoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(ch.title, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = "Connected",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = "${ch.handle.ifBlank { "YouTube Connected" }} • ${ch.subscriberCount} subscribers",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.weight(1f)) {
                    Text("YouTube Channel", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = youtubeState.error ?: "Connect your channel for 1-tap auto-uploads",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (youtubeState.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onConnectClick,
                    enabled = !youtubeState.isConnecting,
                    modifier = Modifier.testTag("connect_youtube_button")
                ) {
                    if (youtubeState.isConnecting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Connect")
                    }
                }
            }
        }
    }
}
