package com.example.ui.viewmodel

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiDirectorService
import com.example.data.firebase.ProjectRepository
import com.example.data.model.CaptionStyle
import com.example.data.model.ProjectStatus
import com.example.data.model.SceneMotion
import com.example.data.model.SceneTransition
import com.example.data.model.UiState
import com.example.data.model.VideoAspectRatio
import com.example.data.model.VideoLanguage
import com.example.data.model.VideoLengthPreset
import com.example.data.model.VideoProject
import com.example.data.model.VideoScene
import com.example.data.model.YouTubePrivacy
import com.example.data.youtube.YouTubeApiService
import com.example.data.youtube.YouTubeAuthResult
import com.example.data.youtube.YouTubeChannelInfo
import com.example.media.TtsAudioSynthesizer
import com.example.media.VideoRenderer
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "StudioViewModel"

enum class PipelineStep(val title: String) {
    IDLE("Ready"),
    SCRIPTING("AI Director writing script & viral hashtags..."),
    ARTWORK("Generating AI scenes & viral thumbnail..."),
    VOICEOVER("Synthesizing AI voiceover audio..."),
    RENDERING("Rendering MP4 video with captions & motion..."),
    UPLOADING("Uploading video & thumbnail to YouTube..."),
    DONE("Automation complete!")
}

data class PipelineStatus(
    val step: PipelineStep = PipelineStep.IDLE,
    val progress: Float = 0f,
    val detail: String = "",
    val isRunning: Boolean = false,
    val error: String? = null
)

data class YouTubeState(
    val isConnecting: Boolean = false,
    val accessToken: String? = null,
    val channel: YouTubeChannelInfo? = null,
    val pendingResolution: PendingIntent? = null,
    val isUploading: Boolean = false,
    val uploadProgress: Float = 0f,
    val uploadMessage: String = "",
    val lastUploadWarning: String? = null,
    val error: String? = null
)

class StudioViewModel(
    private val repository: ProjectRepository,
    private val aiDirector: AiDirectorService,
    private val ttsSynthesizer: TtsAudioSynthesizer,
    private val videoRenderer: VideoRenderer,
    private val youTubeService: YouTubeApiService,
    private val currentUserId: String
) : ViewModel() {

    val projectsState: StateFlow<UiState<List<VideoProject>>> = repository.observeProjects(currentUserId)
        .map<List<VideoProject>, UiState<List<VideoProject>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing projects", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load saved projects."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = UiState.Loading
        )

    private val _activeProject = MutableStateFlow<VideoProject?>(null)
    val activeProject: StateFlow<VideoProject?> = _activeProject.asStateFlow()

    private val _pipeline = MutableStateFlow(PipelineStatus())
    val pipeline: StateFlow<PipelineStatus> = _pipeline.asStateFlow()

    private val _youtube = MutableStateFlow(YouTubeState())
    val youtube: StateFlow<YouTubeState> = _youtube.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private var pendingAutoUploadAfterConsent = false
    private var pendingPrivacyForAutoUpload = YouTubePrivacy.PRIVATE

    fun selectProject(project: VideoProject) {
        _activeProject.value = project
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun showBanner(message: String) {
        _bannerMessage.value = message
    }

    fun clearPipelineError() {
        _pipeline.value = _pipeline.value.copy(error = null)
    }

    fun clearYouTubeResolution() {
        _youtube.value = _youtube.value.copy(pendingResolution = null)
    }

    fun clearYouTubeError() {
        _youtube.value = _youtube.value.copy(error = null, lastUploadWarning = null)
    }

    fun createAndAutomateVideo(
        topic: String,
        language: VideoLanguage,
        aspectRatio: VideoAspectRatio,
        lengthPreset: VideoLengthPreset,
        autoRender: Boolean,
        autoUpload: Boolean,
        privacy: YouTubePrivacy,
        activity: Activity?,
        onNavigateToEditor: () -> Unit
    ) {
        if (topic.isBlank()) {
            _pipeline.value = PipelineStatus(error = "Please speak or type a video topic first.")
            return
        }
        if (_pipeline.value.isRunning) return

        viewModelScope.launch {
            try {
                _pipeline.value = PipelineStatus(
                    step = PipelineStep.SCRIPTING,
                    progress = 0.08f,
                    detail = "Crafting ${if (lengthPreset.isLongForm) "multi-chapter long script" else "viral short script"} & hashtags...",
                    isRunning = true
                )
                val blueprint = aiDirector.generateProjectBlueprint(
                    topic = topic.trim(),
                    language = language,
                    aspectRatio = aspectRatio,
                    lengthPreset = lengthPreset,
                    userId = currentUserId
                ).copy(youtubePrivacy = privacy.value)

                _activeProject.value = blueprint
                repository.createProject(blueprint).onFailure { err ->
                    Log.w(TAG, "Cloud save warning on create", err)
                    _bannerMessage.value = "Working locally: ${err.localizedMessage ?: "cloud sync failed"}"
                }

                // Step 2: Generate thumbnail artwork + scene images
                _pipeline.value = PipelineStatus(
                    step = PipelineStep.ARTWORK,
                    progress = 0.22f,
                    detail = "Generating viral YouTube thumbnail...",
                    isRunning = true
                )

                val thumbRawPath = aiDirector.generateAndSaveArtwork(
                    projectId = blueprint.id,
                    fileName = "thumb_raw",
                    visualPrompt = blueprint.thumbnailPrompt,
                    aspectRatio = VideoAspectRatio.VIDEO_16_9
                )
                val finalThumbFile = videoRenderer.composeThumbnailFile(
                    projectId = blueprint.id,
                    baseImagePath = thumbRawPath,
                    headline = blueprint.thumbnailHeadline,
                    topic = blueprint.viralTitle
                )

                val updatedScenes = mutableListOf<VideoScene>()
                val totalScenes = blueprint.scenes.size.coerceAtLeast(1)
                for ((idx, scene) in blueprint.scenes.withIndex()) {
                    val sceneProgress = 0.30f + ((idx.toFloat() / totalScenes) * 0.30f)
                    _pipeline.value = PipelineStatus(
                        step = PipelineStep.ARTWORK,
                        progress = sceneProgress,
                        detail = "Generating visual ${idx + 1} of $totalScenes...",
                        isRunning = true
                    )
                    val sceneImgPath = aiDirector.generateAndSaveArtwork(
                        projectId = blueprint.id,
                        fileName = scene.sceneId,
                        visualPrompt = scene.visualPrompt,
                        aspectRatio = aspectRatio
                    )
                    updatedScenes.add(scene.copy(localImagePath = sceneImgPath))
                }

                var currentProject = blueprint.copy(
                    scenes = updatedScenes,
                    thumbnailLocalPath = finalThumbFile.absolutePath
                )
                _activeProject.value = currentProject
                repository.updateProject(currentProject)

                if (!autoRender) {
                    _pipeline.value = PipelineStatus(
                        step = PipelineStep.DONE,
                        progress = 1f,
                        detail = "Blueprint & AI visuals ready! Edit your timeline and render MP4.",
                        isRunning = false
                    )
                    onNavigateToEditor()
                    return@launch
                }

                // Step 3: Synthesize TTS voiceover + render MP4
                currentProject = renderProjectInternal(currentProject)

                // Step 4: Auto-upload to YouTube if requested
                if (autoUpload && activity != null) {
                    val token = _youtube.value.accessToken
                    if (token.isNullOrBlank()) {
                        pendingAutoUploadAfterConsent = true
                        pendingPrivacyForAutoUpload = privacy
                        _pipeline.value = PipelineStatus(
                            step = PipelineStep.UPLOADING,
                            progress = 0.88f,
                            detail = "Requesting YouTube channel authorization...",
                            isRunning = false
                        )
                        connectYouTubeChannel(activity)
                        onNavigateToEditor()
                        return@launch
                    } else {
                        uploadProjectInternal(currentProject, token, privacy)
                    }
                }

                _pipeline.value = PipelineStatus(
                    step = PipelineStep.DONE,
                    progress = 1f,
                    detail = if (autoUpload) "Video created, edited & uploaded to YouTube!" else "Video created & rendered! Ready to preview or upload.",
                    isRunning = false
                )
                onNavigateToEditor()
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out", e)
                _pipeline.value = PipelineStatus(
                    step = PipelineStep.IDLE,
                    isRunning = false,
                    error = "AI generation timed out. Please check your connection and try again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Automation pipeline failed", e)
                _pipeline.value = PipelineStatus(
                    step = PipelineStep.IDLE,
                    isRunning = false,
                    error = e.localizedMessage ?: "Automation pipeline failed."
                )
            }
        }
    }

    private suspend fun renderProjectInternal(project: VideoProject): VideoProject {
        _pipeline.value = PipelineStatus(
            step = PipelineStep.VOICEOVER,
            progress = 0.65f,
            detail = "Synthesizing AI voiceover (${project.languageEnum.label})...",
            isRunning = true
        )
        val sceneAudios = ttsSynthesizer.synthesizeScenes(
            projectId = project.id,
            scenes = project.scenes,
            language = project.languageEnum,
            speechRate = project.voiceRate.toFloat()
        )

        _pipeline.value = PipelineStatus(
            step = PipelineStep.RENDERING,
            progress = 0.72f,
            detail = "Encoding MP4 video...",
            isRunning = true
        )
        val mp4File = videoRenderer.renderProjectToMp4(
            project = project,
            sceneAudios = sceneAudios
        ) { frac, msg ->
            _pipeline.value = PipelineStatus(
                step = PipelineStep.RENDERING,
                progress = 0.72f + frac * 0.22f,
                detail = msg,
                isRunning = true
            )
        }

        val renderedProject = project.copy(
            renderedVideoPath = mp4File.absolutePath,
            status = ProjectStatus.RENDERED.name,
            totalDurationSec = project.scenes.sumOf { it.durationSec }
        )
        _activeProject.value = renderedProject
        repository.updateProject(renderedProject)
        return renderedProject
    }

    fun renderActiveProject() {
        val current = _activeProject.value ?: return
        if (_pipeline.value.isRunning || current.statusEnum == ProjectStatus.UPLOADED) return
        viewModelScope.launch {
            try {
                renderProjectInternal(current)
                _pipeline.value = PipelineStatus(
                    step = PipelineStep.DONE,
                    progress = 1f,
                    detail = "MP4 rendered cleanly! Ready to preview or upload.",
                    isRunning = false
                )
                _bannerMessage.value = "MP4 video rendered successfully."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Render failed", e)
                _pipeline.value = PipelineStatus(
                    step = PipelineStep.IDLE,
                    isRunning = false,
                    error = e.localizedMessage ?: "Failed to render MP4 video."
                )
            }
        }
    }

    fun updateActiveProjectLocal(transform: (VideoProject) -> VideoProject) {
        val current = _activeProject.value ?: return
        if (current.statusEnum == ProjectStatus.UPLOADED) return
        val updated = transform(current).let { proj ->
            proj.copy(
                sceneCount = proj.scenes.size.toLong(),
                totalDurationSec = proj.scenes.sumOf { it.durationSec }
            )
        }
        _activeProject.value = updated
    }

    fun saveActiveProjectEdits() {
        val current = _activeProject.value ?: return
        if (current.statusEnum == ProjectStatus.UPLOADED) return
        viewModelScope.launch {
            val res = repository.updateProject(current)
            if (res.isSuccess) {
                _bannerMessage.value = "Timeline & viral tags saved."
            } else {
                _bannerMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to save edits."
            }
        }
    }

    fun updateScene(
        index: Int,
        narration: String? = null,
        caption: String? = null,
        durationSec: Long? = null,
        motion: SceneMotion? = null,
        transition: SceneTransition? = null
    ) {
        updateActiveProjectLocal { proj ->
            val list = proj.scenes.toMutableList()
            if (index !in list.indices) return@updateActiveProjectLocal proj
            val s = list[index]
            list[index] = s.copy(
                narration = narration ?: s.narration,
                caption = caption ?: s.caption,
                durationSec = durationSec?.coerceIn(3L, 45L) ?: s.durationSec,
                motion = motion?.name ?: s.motion,
                transition = transition?.name ?: s.transition
            )
            proj.copy(scenes = list, status = ProjectStatus.DRAFT.name)
        }
    }

    fun moveScene(index: Int, delta: Int) {
        updateActiveProjectLocal { proj ->
            val list = proj.scenes.toMutableList()
            val target = index + delta
            if (index !in list.indices || target !in list.indices) return@updateActiveProjectLocal proj
            val item = list.removeAt(index)
            list.add(target, item)
            proj.copy(scenes = list, status = ProjectStatus.DRAFT.name)
        }
    }

    fun removeScene(index: Int) {
        updateActiveProjectLocal { proj ->
            if (proj.scenes.size <= 1 || index !in proj.scenes.indices) return@updateActiveProjectLocal proj
            val list = proj.scenes.toMutableList().apply { removeAt(index) }
            proj.copy(scenes = list, status = ProjectStatus.DRAFT.name)
        }
    }

    fun addScene() {
        updateActiveProjectLocal { proj ->
            if (proj.scenes.size >= 15) {
                _bannerMessage.value = "Maximum 15 scenes/chapters supported."
                return@updateActiveProjectLocal proj
            }
            val nextIdx = proj.scenes.size + 1
            val defaultDur = if (proj.aspectRatioEnum == VideoAspectRatio.VIDEO_16_9) 18L else 6L
            val newScene = VideoScene(
                sceneId = "scene_${nextIdx}_${System.currentTimeMillis() % 10000}",
                narration = "Chapter $nextIdx: Key insight on ${proj.topic.ifBlank { "this topic" }}.",
                caption = "Chapter $nextIdx",
                visualPrompt = "Cinematic visual for chapter $nextIdx about ${proj.topic.ifBlank { "story" }}",
                durationSec = defaultDur,
                motion = SceneMotion.ZOOM_IN.name,
                transition = SceneTransition.FADE.name,
                localImagePath = proj.scenes.lastOrNull()?.localImagePath
            )
            proj.copy(scenes = proj.scenes + newScene, status = ProjectStatus.DRAFT.name)
        }
    }

    fun addHashtag(tag: String) {
        val clean = tag.trim().let { if (it.startsWith("#")) it else "#$it" }
        if (clean.length <= 1) return
        updateActiveProjectLocal { proj ->
            if (proj.viralHashtags.size >= 20 || proj.viralHashtags.contains(clean)) proj
            else proj.copy(viralHashtags = proj.viralHashtags + clean)
        }
    }

    fun removeHashtag(tag: String) {
        updateActiveProjectLocal { proj ->
            proj.copy(viralHashtags = proj.viralHashtags - tag)
        }
    }

    fun recomposeThumbnailHeadline(newHeadline: String) {
        val current = _activeProject.value ?: return
        if (current.statusEnum == ProjectStatus.UPLOADED) return
        viewModelScope.launch {
            val rawFile = java.io.File(
                current.thumbnailLocalPath?.substringBeforeLast("/") ?: "",
                "thumb_raw.jpg"
            )
            val basePath = if (rawFile.exists()) rawFile.absolutePath else current.thumbnailLocalPath
            val composed = videoRenderer.composeThumbnailFile(
                projectId = current.id,
                baseImagePath = basePath,
                headline = newHeadline,
                topic = current.viralTitle
            )
            val updated = current.copy(
                thumbnailHeadline = newHeadline.take(60),
                thumbnailLocalPath = composed.absolutePath
            )
            _activeProject.value = updated
            repository.updateProject(updated)
            _bannerMessage.value = "Thumbnail headline updated."
        }
    }

    fun regenerateThumbnailWithAi() {
        val current = _activeProject.value ?: return
        if (_pipeline.value.isRunning || current.statusEnum == ProjectStatus.UPLOADED) return
        viewModelScope.launch {
            try {
                _pipeline.value = PipelineStatus(
                    step = PipelineStep.ARTWORK,
                    progress = 0.4f,
                    detail = "Regenerating custom YouTube thumbnail...",
                    isRunning = true
                )
                val rawPath = aiDirector.generateAndSaveArtwork(
                    projectId = current.id,
                    fileName = "thumb_raw",
                    visualPrompt = current.thumbnailPrompt.ifBlank { current.viralTitle },
                    aspectRatio = VideoAspectRatio.VIDEO_16_9
                )
                val finalThumb = videoRenderer.composeThumbnailFile(
                    projectId = current.id,
                    baseImagePath = rawPath,
                    headline = current.thumbnailHeadline,
                    topic = current.viralTitle
                )
                val updated = current.copy(thumbnailLocalPath = finalThumb.absolutePath)
                _activeProject.value = updated
                repository.updateProject(updated)
                _pipeline.value = PipelineStatus(step = PipelineStep.DONE, progress = 1f, isRunning = false)
                _bannerMessage.value = "New viral thumbnail generated!"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Thumbnail regen failed", e)
                _pipeline.value = PipelineStatus(isRunning = false, error = e.localizedMessage ?: "Thumbnail generation failed.")
            }
        }
    }

    fun regenerateSceneArtwork(index: Int) {
        val current = _activeProject.value ?: return
        if (_pipeline.value.isRunning || index !in current.scenes.indices || current.statusEnum == ProjectStatus.UPLOADED) return
        viewModelScope.launch {
            try {
                val scene = current.scenes[index]
                _pipeline.value = PipelineStatus(
                    step = PipelineStep.ARTWORK,
                    progress = 0.5f,
                    detail = "Regenerating artwork for Scene ${index + 1}...",
                    isRunning = true
                )
                val path = aiDirector.generateAndSaveArtwork(
                    projectId = current.id,
                    fileName = "${scene.sceneId}_${System.currentTimeMillis() % 10000}",
                    visualPrompt = scene.visualPrompt,
                    aspectRatio = current.aspectRatioEnum
                )
                val updatedList = current.scenes.toMutableList()
                updatedList[index] = scene.copy(localImagePath = path)
                val updated = current.copy(scenes = updatedList, status = ProjectStatus.DRAFT.name)
                _activeProject.value = updated
                repository.updateProject(updated)
                _pipeline.value = PipelineStatus(step = PipelineStep.DONE, progress = 1f, isRunning = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Scene image regen failed", e)
                _pipeline.value = PipelineStatus(isRunning = false, error = e.localizedMessage ?: "Scene visual generation failed.")
            }
        }
    }

    fun regenerateViralMetadata() {
        val current = _activeProject.value ?: return
        if (_pipeline.value.isRunning || current.statusEnum == ProjectStatus.UPLOADED) return
        viewModelScope.launch {
            try {
                _pipeline.value = PipelineStatus(
                    step = PipelineStep.SCRIPTING,
                    progress = 0.5f,
                    detail = "Generating fresh viral title & trending hashtags...",
                    isRunning = true
                )
                val bundle = aiDirector.regenerateViralMetadata(current.topic, current.languageEnum)
                val updated = current.copy(
                    viralTitle = bundle.viralTitle,
                    description = bundle.description,
                    viralHashtags = bundle.viralHashtags,
                    tags = bundle.tags,
                    thumbnailHeadline = bundle.thumbnailHeadline
                )
                _activeProject.value = updated
                repository.updateProject(updated)
                _pipeline.value = PipelineStatus(step = PipelineStep.DONE, progress = 1f, isRunning = false)
                _bannerMessage.value = "Viral title & hashtags refreshed!"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Metadata regen failed", e)
                _pipeline.value = PipelineStatus(isRunning = false, error = e.localizedMessage ?: "Failed to refresh viral tags.")
            }
        }
    }

    fun duplicateUploadedProject(source: VideoProject, onReady: () -> Unit) {
        viewModelScope.launch {
            val copy = source.copy(
                id = "",
                status = ProjectStatus.DRAFT.name,
                renderedVideoPath = null,
                youtubeVideoId = null,
                youtubeVideoUrl = null,
                youtubeChannelTitle = null,
                createdAt = null,
                updatedAt = null
            )
            val result = repository.createProject(copy)
            result.onSuccess { created ->
                _activeProject.value = created
                _bannerMessage.value = "Duplicated project as editable draft."
                onReady()
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to duplicate project."
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            val res = repository.deleteProject(projectId)
            if (res.isSuccess) {
                if (_activeProject.value?.id == projectId) {
                    _activeProject.value = null
                }
                _bannerMessage.value = "Project deleted."
            } else {
                _bannerMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Delete failed."
            }
        }
    }

    fun connectYouTubeChannel(activity: Activity) {
        viewModelScope.launch {
            _youtube.value = _youtube.value.copy(isConnecting = true, error = null)
            try {
                when (val auth = youTubeService.requestYouTubeAuthorization(activity)) {
                    is YouTubeAuthResult.Authorized -> {
                        val channel = youTubeService.fetchMyChannel(auth.accessToken)
                        _youtube.value = _youtube.value.copy(
                            isConnecting = false,
                            accessToken = auth.accessToken,
                            channel = channel,
                            pendingResolution = null
                        )
                        if (pendingAutoUploadAfterConsent) {
                            pendingAutoUploadAfterConsent = false
                            _activeProject.value?.let { proj ->
                                uploadProjectInternal(proj, auth.accessToken, pendingPrivacyForAutoUpload)
                            }
                        }
                    }
                    is YouTubeAuthResult.NeedsResolution -> {
                        _youtube.value = _youtube.value.copy(
                            isConnecting = false,
                            pendingResolution = auth.pendingIntent
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "YouTube authorization failed", e)
                pendingAutoUploadAfterConsent = false
                _youtube.value = _youtube.value.copy(
                    isConnecting = false,
                    error = e.localizedMessage ?: "Failed to connect YouTube channel."
                )
            }
        }
    }

    fun handleYouTubeResolutionResult(activity: Activity, data: Intent?) {
        viewModelScope.launch {
            _youtube.value = _youtube.value.copy(isConnecting = true, pendingResolution = null, error = null)
            try {
                val token = youTubeService.extractTokenFromResolutionIntent(activity, data)
                if (token.isNullOrBlank()) {
                    pendingAutoUploadAfterConsent = false
                    _youtube.value = _youtube.value.copy(
                        isConnecting = false,
                        error = "YouTube permission was cancelled or denied."
                    )
                    return@launch
                }
                val channel = youTubeService.fetchMyChannel(token)
                _youtube.value = _youtube.value.copy(
                    isConnecting = false,
                    accessToken = token,
                    channel = channel
                )
                if (pendingAutoUploadAfterConsent) {
                    pendingAutoUploadAfterConsent = false
                    _activeProject.value?.let { proj ->
                        uploadProjectInternal(proj, token, pendingPrivacyForAutoUpload)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "YouTube resolution handling failed", e)
                pendingAutoUploadAfterConsent = false
                _youtube.value = _youtube.value.copy(
                    isConnecting = false,
                    error = e.localizedMessage ?: "Failed to verify YouTube channel."
                )
            }
        }
    }

    fun uploadActiveProjectToYouTube(privacy: YouTubePrivacy) {
        val project = _activeProject.value ?: return
        val token = _youtube.value.accessToken
        if (token.isNullOrBlank()) {
            _youtube.value = _youtube.value.copy(error = "Please connect your YouTube channel first.")
            return
        }
        viewModelScope.launch {
            uploadProjectInternal(project, token, privacy)
        }
    }

    private suspend fun uploadProjectInternal(
        project: VideoProject,
        accessToken: String,
        privacy: YouTubePrivacy
    ) {
        try {
            val readyProject = if (project.renderedVideoPath.isNullOrBlank() || !java.io.File(project.renderedVideoPath).exists()) {
                renderProjectInternal(project)
            } else {
                project
            }

            val videoFile = java.io.File(readyProject.renderedVideoPath!!)
            val thumbFile = readyProject.thumbnailLocalPath?.let { java.io.File(it) }

            _youtube.value = _youtube.value.copy(
                isUploading = true,
                uploadProgress = 0.05f,
                uploadMessage = "Preparing YouTube upload...",
                error = null,
                lastUploadWarning = null
            )

            val outcome = youTubeService.uploadVideoWithThumbnail(
                accessToken = accessToken,
                project = readyProject,
                videoFile = videoFile,
                thumbnailFile = thumbFile,
                privacy = privacy
            ) { frac, msg ->
                _youtube.value = _youtube.value.copy(
                    uploadProgress = frac,
                    uploadMessage = msg
                )
            }

            val channelName = _youtube.value.channel?.title ?: "YouTube Channel"
            repository.markUploaded(
                projectId = readyProject.id,
                privacy = privacy,
                videoId = outcome.videoId,
                videoUrl = outcome.videoUrl,
                channelTitle = channelName
            ).onFailure { err ->
                Log.w(TAG, "Failed to update uploaded status in Firestore", err)
                _bannerMessage.value = "Uploaded to YouTube, but cloud status update failed: ${err.localizedMessage}"
            }

            val uploadedProject = readyProject.copy(
                status = ProjectStatus.UPLOADED.name,
                youtubePrivacy = privacy.value,
                youtubeVideoId = outcome.videoId,
                youtubeVideoUrl = outcome.videoUrl,
                youtubeChannelTitle = channelName
            )
            _activeProject.value = uploadedProject
            _youtube.value = _youtube.value.copy(
                isUploading = false,
                uploadProgress = 1f,
                uploadMessage = "Uploaded!",
                lastUploadWarning = outcome.thumbnailWarning
            )
            _bannerMessage.value = "Video published to YouTube!"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "YouTube upload failed", e)
            _youtube.value = _youtube.value.copy(
                isUploading = false,
                error = e.localizedMessage ?: "YouTube upload failed."
            )
        }
    }
}
