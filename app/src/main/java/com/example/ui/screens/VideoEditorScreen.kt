package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.CaptionStyle
import com.example.data.model.ProjectStatus
import com.example.data.model.SceneMotion
import com.example.data.model.SceneTransition
import com.example.data.model.VideoAspectRatio
import com.example.data.model.VideoProject
import com.example.data.model.VideoScene
import com.example.ui.viewmodel.PipelineStatus
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

@Composable
fun VideoEditorScreen(
    project: VideoProject?,
    pipeline: PipelineStatus,
    onGoToStudio: () -> Unit,
    onUpdateProject: ((VideoProject) -> VideoProject) -> Unit,
    onUpdateScene: (Int, String?, String?, Long?, SceneMotion?, SceneTransition?) -> Unit,
    onMoveScene: (Int, Int) -> Unit,
    onRemoveScene: (Int) -> Unit,
    onAddScene: () -> Unit,
    onRegenSceneArt: (Int) -> Unit,
    onSaveEdits: () -> Unit,
    onRenderMp4: () -> Unit,
    onOpenPublishSheet: () -> Unit,
    onRegenThumbnail: () -> Unit,
    onApplyThumbHeadline: (String) -> Unit,
    onRefreshViralMetadata: () -> Unit,
    onAddHashtag: (String) -> Unit,
    onRemoveHashtag: (String) -> Unit,
    onDuplicateProject: (VideoProject) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (project == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_empty_projects),
                    contentDescription = "No active video project",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(MaterialTheme.shapes.large),
                    contentScale = ContentScale.Crop
                )
                Text(
                    text = "No Video Loaded in Editor",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Speak a topic in Studio or pick a project from Library to edit scenes, captions, and thumbnail.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onGoToStudio,
                    modifier = Modifier.testTag("empty_editor_go_studio_button")
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Create New Video")
                }
            }
        }
        return
    }

    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val isLocked = project.statusEnum == ProjectStatus.UPLOADED

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .align(Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Project Header Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project.viralTitle,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1
                    )
                    val mins = project.totalDurationSec / 60
                    val secs = project.totalDurationSec % 60
                    val formattedDur = if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                    val kindBadge = if (project.aspectRatioEnum == VideoAspectRatio.VIDEO_16_9) "LONG" else "SHORT"
                    Text(
                        text = "$kindBadge • ${project.aspectRatio} • ${project.sceneCount} scenes • $formattedDur",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusBadge(status = project.statusEnum)
            }

            if (isLocked) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Uploaded to YouTube. Duplicate to create a new editable version.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { onDuplicateProject(project) }) {
                            Icon(Icons.Filled.FileCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Duplicate")
                        }
                    }
                }
            }

            if (pipeline.isRunning) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(pipeline.detail.ifBlank { pipeline.step.title }, style = MaterialTheme.typography.labelLarge)
                        LinearProgressIndicator(
                            progress = { pipeline.progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Preview") },
                    modifier = Modifier.testTag("editor_tab_preview")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Timeline") },
                    modifier = Modifier.testTag("editor_tab_timeline")
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Viral & Thumb") },
                    modifier = Modifier.testTag("editor_tab_viral")
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (selectedTab) {
                    0 -> PreviewAndExportTab(
                        project = project,
                        isRunning = pipeline.isRunning,
                        isLocked = isLocked,
                        onRenderMp4 = onRenderMp4,
                        onOpenPublishSheet = onOpenPublishSheet,
                        onShareMp4 = { file ->
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                file
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share MP4 Video"))
                        }
                    )
                    1 -> TimelineEditorTab(
                        project = project,
                        isLocked = isLocked,
                        isBusy = pipeline.isRunning,
                        onUpdateProject = onUpdateProject,
                        onUpdateScene = onUpdateScene,
                        onMoveScene = onMoveScene,
                        onRemoveScene = onRemoveScene,
                        onAddScene = onAddScene,
                        onRegenSceneArt = onRegenSceneArt,
                        onSaveEdits = onSaveEdits
                    )
                    2 -> ViralAndThumbnailTab(
                        project = project,
                        isLocked = isLocked,
                        isBusy = pipeline.isRunning,
                        onUpdateProject = onUpdateProject,
                        onSaveEdits = onSaveEdits,
                        onRegenThumbnail = onRegenThumbnail,
                        onApplyThumbHeadline = onApplyThumbHeadline,
                        onRefreshViralMetadata = onRefreshViralMetadata,
                        onAddHashtag = onAddHashtag,
                        onRemoveHashtag = onRemoveHashtag,
                        onCopyHashtags = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val text = project.viralHashtags.joinToString(" ")
                            clipboard.setPrimaryClip(ClipData.newPlainText("Viral Hashtags", text))
                            onNotify("Copied ${project.viralHashtags.size} viral hashtags!")
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewAndExportTab(
    project: VideoProject,
    isRunning: Boolean,
    isLocked: Boolean,
    onRenderMp4: () -> Unit,
    onOpenPublishSheet: () -> Unit,
    onShareMp4: (File) -> Unit
) {
    val context = LocalContext.current
    val renderedFile = project.renderedVideoPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0 }
    val previewAspect = if (project.aspectRatioEnum == VideoAspectRatio.SHORTS_9_16) 9f / 16f else 16f / 9f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (project.aspectRatioEnum == VideoAspectRatio.SHORTS_9_16) 380.dp else 230.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .aspectRatio(previewAspect)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
            ) {
                if (renderedFile != null) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                val controller = MediaController(ctx)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                setVideoPath(renderedFile.absolutePath)
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    start()
                                }
                                tag = renderedFile.absolutePath
                            }
                        },
                        update = { view ->
                            if (view.tag != renderedFile.absolutePath) {
                                view.tag = renderedFile.absolutePath
                                view.setVideoPath(renderedFile.absolutePath)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    StoryboardPreviewPlayer(project = project)
                }
            }
        }

        if (renderedFile != null) {
            Text(
                text = "Rendered MP4 ready (${renderedFile.length() / 1024} KB)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        } else {
            Text(
                text = "Storyboard Preview — tap Render MP4 Video to build audio + transitions",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }

        if (!isLocked) {
            Button(
                onClick = onRenderMp4,
                enabled = !isRunning,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = Color.Black
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("render_mp4_button")
            ) {
                if (isRunning) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.Black)
                    Spacer(Modifier.width(8.dp))
                    Text("Rendering...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Filled.MovieCreation, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (renderedFile != null) "Re-Render MP4 Video" else "Render MP4 Video",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onOpenPublishSheet,
                enabled = !isRunning,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .testTag("open_publish_sheet_button")
            ) {
                Icon(
                    imageVector = if (isLocked) Icons.Filled.OpenInNew else Icons.Filled.CloudUpload,
                    contentDescription = null
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isLocked) "View Upload" else "Upload to YouTube",
                    fontWeight = FontWeight.Bold
                )
            }

            if (renderedFile != null) {
                OutlinedButton(
                    onClick = { onShareMp4(renderedFile) },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("share_mp4_button")
                ) {
                    Icon(Icons.Filled.Share, contentDescription = "Share MP4")
                }
            }
        }

        if (isLocked && !project.youtubeVideoUrl.isNullOrBlank()) {
            OutlinedButton(
                onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(project.youtubeVideoUrl)))
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open on YouTube")
            }
        }
    }
}

@Composable
private fun StoryboardPreviewPlayer(project: VideoProject) {
    val scenes = project.scenes
    var activeIndex by remember(project.id, scenes.size) { mutableIntStateOf(0) }

    LaunchedEffect(project.id, scenes) {
        if (scenes.isEmpty()) return@LaunchedEffect
        while (true) {
            val dur = (scenes.getOrNull(activeIndex)?.durationSec ?: 4L) * 1000L
            delay(dur)
            activeIndex = (activeIndex + 1) % scenes.size
        }
    }

    val scene = scenes.getOrNull(activeIndex)
    Box(modifier = Modifier.fillMaxSize()) {
        val imgFile = scene?.localImagePath?.let { File(it) }?.takeIf { it.exists() }
        if (imgFile != null) {
            AsyncImage(
                model = imgFile,
                contentDescription = "Scene preview",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                    )
                )
        )
        if (scene != null && project.captionsEnabled) {
            Surface(
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
            ) {
                Text(
                    text = scene.caption,
                    style = MaterialTheme.typography.titleMedium,
                    color = when (project.captionStyleEnum) {
                        CaptionStyle.NEON -> MaterialTheme.colorScheme.secondary
                        CaptionStyle.CLASSIC -> Color.White
                        CaptionStyle.IMPACT -> MaterialTheme.colorScheme.tertiary
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
        Surface(
            color = Color.Black.copy(alpha = 0.65f),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
        ) {
            Text(
                text = "Scene ${activeIndex + 1}/${scenes.size.coerceAtLeast(1)}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun TimelineEditorTab(
    project: VideoProject,
    isLocked: Boolean,
    isBusy: Boolean,
    onUpdateProject: ((VideoProject) -> VideoProject) -> Unit,
    onUpdateScene: (Int, String?, String?, Long?, SceneMotion?, SceneTransition?) -> Unit,
    onMoveScene: (Int, Int) -> Unit,
    onRemoveScene: (Int) -> Unit,
    onAddScene: () -> Unit,
    onRegenSceneArt: (Int) -> Unit,
    onSaveEdits: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Global Audio & Caption Controls
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Burn-In Auto Captions", style = MaterialTheme.typography.titleMedium)
                    Switch(
                        checked = project.captionsEnabled,
                        enabled = !isLocked,
                        onCheckedChange = { enabled ->
                            onUpdateProject { it.copy(captionsEnabled = enabled) }
                        }
                    )
                }

                if (project.captionsEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CaptionStyle.entries.forEach { style ->
                            FilterChip(
                                selected = project.captionStyleEnum == style,
                                enabled = !isLocked,
                                onClick = {
                                    onUpdateProject { it.copy(captionStyle = style.name) }
                                },
                                label = { Text(style.label) }
                            )
                        }
                    }
                }

                Text(
                    text = "Voiceover Speed: ${((project.voiceRate * 10).roundToInt() / 10.0)}x",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = project.voiceRate.toFloat().coerceIn(0.7f, 1.5f),
                    enabled = !isLocked,
                    onValueChange = { rate ->
                        onUpdateProject { it.copy(voiceRate = rate.toDouble()) }
                    },
                    valueRange = 0.7f..1.5f
                )
            }
        }

        project.scenes.forEachIndexed { idx, scene ->
            SceneEditorCard(
                index = idx,
                totalCount = project.scenes.size,
                scene = scene,
                isLocked = isLocked,
                isBusy = isBusy,
                onNarrationChange = { onUpdateScene(idx, it, null, null, null, null) },
                onCaptionChange = { onUpdateScene(idx, null, it, null, null, null) },
                onDurationChange = { onUpdateScene(idx, null, null, it, null, null) },
                onMotionChange = { onUpdateScene(idx, null, null, null, it, null) },
                onTransitionChange = { onUpdateScene(idx, null, null, null, null, it) },
                onMoveUp = { onMoveScene(idx, -1) },
                onMoveDown = { onMoveScene(idx, 1) },
                onRemove = { onRemoveScene(idx) },
                onRegenArt = { onRegenSceneArt(idx) }
            )
        }

        if (!isLocked && project.scenes.size < 15) {
            OutlinedButton(
                onClick = onAddScene,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("add_scene_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add Chapter / Scene (${project.scenes.size}/15)")
            }
        }

        if (!isLocked) {
            Button(
                onClick = onSaveEdits,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("save_timeline_button")
            ) {
                Icon(Icons.Filled.Save, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Save Timeline Changes")
            }
        }
    }
}

@Composable
private fun SceneEditorCard(
    index: Int,
    totalCount: Int,
    scene: VideoScene,
    isLocked: Boolean,
    isBusy: Boolean,
    onNarrationChange: (String) -> Unit,
    onCaptionChange: (String) -> Unit,
    onDurationChange: (Long) -> Unit,
    onMotionChange: (SceneMotion) -> Unit,
    onTransitionChange: (SceneTransition) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onRegenArt: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val img = scene.localImagePath?.let { File(it) }?.takeIf { it.exists() }
                    if (img != null) {
                        AsyncImage(
                            model = img,
                            contentDescription = "Scene ${index + 1} visual",
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Column {
                        Text("Scene ${index + 1}", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${scene.durationSec}s • ${SceneMotion.fromRaw(scene.motion).label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
                if (!isLocked) {
                    Row {
                        IconButton(onClick = onRegenArt, enabled = !isBusy) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Regenerate scene image")
                        }
                        IconButton(onClick = onMoveUp, enabled = index > 0) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Move scene up")
                        }
                        IconButton(onClick = onMoveDown, enabled = index < totalCount - 1) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = "Move scene down")
                        }
                        IconButton(onClick = onRemove, enabled = totalCount > 1) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove scene")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = scene.narration,
                onValueChange = onNarrationChange,
                enabled = !isLocked,
                label = { Text("Voiceover Narration") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = scene.caption,
                onValueChange = onCaptionChange,
                enabled = !isLocked,
                label = { Text("On-Screen Caption") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Duration: ${scene.durationSec}s", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = scene.durationSec.toFloat().coerceIn(3f, 45f),
                enabled = !isLocked,
                onValueChange = { onDurationChange(it.roundToInt().toLong()) },
                valueRange = 3f..45f
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SceneMotion.entries.forEach { motion ->
                    FilterChip(
                        selected = SceneMotion.fromRaw(scene.motion) == motion,
                        enabled = !isLocked,
                        onClick = { onMotionChange(motion) },
                        label = { Text(motion.label) }
                    )
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SceneTransition.entries.forEach { trans ->
                    FilterChip(
                        selected = SceneTransition.fromRaw(scene.transition) == trans,
                        enabled = !isLocked,
                        onClick = { onTransitionChange(trans) },
                        label = { Text(trans.label) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ViralAndThumbnailTab(
    project: VideoProject,
    isLocked: Boolean,
    isBusy: Boolean,
    onUpdateProject: ((VideoProject) -> VideoProject) -> Unit,
    onSaveEdits: () -> Unit,
    onRegenThumbnail: () -> Unit,
    onApplyThumbHeadline: (String) -> Unit,
    onRefreshViralMetadata: () -> Unit,
    onAddHashtag: (String) -> Unit,
    onRemoveHashtag: (String) -> Unit,
    onCopyHashtags: () -> Unit
) {
    var headlineDraft by remember(project.id, project.thumbnailHeadline) {
        mutableStateOf(project.thumbnailHeadline)
    }
    var newTagInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Viral Thumbnail Studio
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Custom YouTube Thumbnail (16:9)", style = MaterialTheme.typography.titleLarge)

                val thumbFile = project.thumbnailLocalPath?.let { File(it) }?.takeIf { it.exists() }
                if (thumbFile != null) {
                    AsyncImage(
                        model = thumbFile,
                        contentDescription = "Generated YouTube thumbnail",
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(MaterialTheme.shapes.medium),
                        contentScale = ContentScale.Crop
                    )
                }

                if (!isLocked) {
                    OutlinedTextField(
                        value = headlineDraft,
                        onValueChange = { headlineDraft = it },
                        label = { Text("Thumbnail Hook Text") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { onApplyThumbHeadline(headlineDraft) },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Apply Hook Text")
                        }
                        Button(
                            onClick = onRegenThumbnail,
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Regenerate Art")
                        }
                    }
                }
            }
        }

        // Viral Title, Description & Hashtags
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Viral SEO & Hashtags", style = MaterialTheme.typography.titleLarge)
                    if (!isLocked) {
                        OutlinedButton(
                            onClick = onRefreshViralMetadata,
                            enabled = !isBusy
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("AI Refresh")
                        }
                    }
                }

                OutlinedTextField(
                    value = project.viralTitle,
                    onValueChange = { title -> onUpdateProject { it.copy(viralTitle = title) } },
                    enabled = !isLocked,
                    label = { Text("YouTube Viral Title") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = project.description,
                    onValueChange = { desc -> onUpdateProject { it.copy(description = desc) } },
                    enabled = !isLocked,
                    label = { Text("Video Description") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Viral Hashtags (${project.viralHashtags.size})", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = onCopyHashtags) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy All")
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    project.viralHashtags.forEach { tag ->
                        InputChip(
                            selected = true,
                            onClick = { if (!isLocked) onRemoveHashtag(tag) },
                            label = { Text(tag) },
                            trailingIcon = if (!isLocked) {
                                { Icon(Icons.Filled.Close, contentDescription = "Remove $tag", modifier = Modifier.size(16.dp)) }
                            } else null
                        )
                    }
                }

                if (!isLocked) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newTagInput,
                            onValueChange = { newTagInput = it },
                            label = { Text("Add #hashtag") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                onAddHashtag(newTagInput)
                                newTagInput = ""
                            },
                            modifier = Modifier.height(52.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "Add hashtag")
                        }
                    }

                    Button(
                        onClick = onSaveEdits,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save Title & Viral Tags")
                    }
                }
            }
        }
    }
}

@Composable
fun StatusBadge(status: ProjectStatus) {
    val (bg, fg, label) = when (status) {
        ProjectStatus.DRAFT -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "DRAFT"
        )
        ProjectStatus.RENDERED -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            "MP4 READY"
        )
        ProjectStatus.UPLOADED -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            "UPLOADED"
        )
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}
