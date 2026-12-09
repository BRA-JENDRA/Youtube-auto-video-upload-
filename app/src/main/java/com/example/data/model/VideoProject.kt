package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ProjectStatus {
    DRAFT,
    RENDERED,
    UPLOADED;

    companion object {
        fun fromRaw(raw: String?): ProjectStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DRAFT
    }
}

enum class CaptionStyle(val label: String) {
    NEON("Neon Pop"),
    CLASSIC("Clean White"),
    IMPACT("Yellow Hook");

    companion object {
        fun fromRaw(raw: String?): CaptionStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NEON
    }
}

enum class SceneMotion(val label: String) {
    ZOOM_IN("Zoom In"),
    ZOOM_OUT("Zoom Out"),
    PAN_LEFT("Pan Left"),
    PAN_RIGHT("Pan Right"),
    STATIC("Static");

    companion object {
        fun fromRaw(raw: String?): SceneMotion =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ZOOM_IN
    }
}

enum class SceneTransition(val label: String) {
    FADE("Crossfade"),
    SLIDE("Slide"),
    FLASH("Flash Cut");

    companion object {
        fun fromRaw(raw: String?): SceneTransition =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FADE
    }
}

enum class VideoLanguage(val code: String, val label: String, val speechLocale: String) {
    ENGLISH("en", "English", "en-IN"),
    HINDI("hi", "Hindi", "hi-IN"),
    HINGLISH("hinglish", "Hinglish", "hi-IN");

    companion object {
        fun fromCode(raw: String?): VideoLanguage =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: HINGLISH
    }
}

enum class VideoAspectRatio(val value: String, val label: String, val widthPx: Int, val heightPx: Int) {
    SHORTS_9_16("9:16", "Shorts (9:16)", 720, 1280),
    VIDEO_16_9("16:9", "YouTube (16:9)", 1280, 720);

    companion object {
        fun fromValue(raw: String?): VideoAspectRatio =
            entries.firstOrNull { it.value == raw } ?: SHORTS_9_16
    }
}

enum class VideoLengthPreset(
    val label: String,
    val subtitle: String,
    val isLongForm: Boolean,
    val targetScenes: Int,
    val defaultAspectRatio: VideoAspectRatio
) {
    SHORT_30S("Short ~30s", "4-5 fast scenes", false, 4, VideoAspectRatio.SHORTS_9_16),
    SHORT_60S("Short ~60s", "6 punchy scenes", false, 6, VideoAspectRatio.SHORTS_9_16),
    LONG_2M("Long ~2-3 Min", "8 YouTube chapters", true, 8, VideoAspectRatio.VIDEO_16_9),
    LONG_5M("Deep Dive ~4-6 Min", "12 detailed chapters", true, 12, VideoAspectRatio.VIDEO_16_9)
}

enum class YouTubePrivacy(val value: String, val label: String) {
    PRIVATE("private", "Private"),
    UNLISTED("unlisted", "Unlisted"),
    PUBLIC("public", "Public");

    companion object {
        fun fromValue(raw: String?): YouTubePrivacy =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: PRIVATE
    }
}

@Keep
@IgnoreExtraProperties
data class VideoScene(
    val sceneId: String = "",
    val narration: String = "",
    val caption: String = "",
    val visualPrompt: String = "",
    val durationSec: Long = 5L,
    val motion: String = SceneMotion.ZOOM_IN.name,
    val transition: String = SceneTransition.FADE.name,
    val localImagePath: String? = null
) {
    fun toMap(): Map<String, Any> = buildMap {
        put("sceneId", sceneId)
        put("narration", narration)
        put("caption", caption)
        put("visualPrompt", visualPrompt)
        put("durationSec", durationSec.coerceIn(2L, 45L))
        put("motion", SceneMotion.fromRaw(motion).name)
        put("transition", SceneTransition.fromRaw(transition).name)
        if (!localImagePath.isNullOrBlank()) {
            put("localImagePath", localImagePath.take(500))
        }
    }
}

@Keep
@IgnoreExtraProperties
data class VideoProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val topic: String = "",
    val language: String = VideoLanguage.HINGLISH.code,
    val aspectRatio: String = VideoAspectRatio.SHORTS_9_16.value,
    val viralTitle: String = "",
    val description: String = "",
    val viralHashtags: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val thumbnailHeadline: String = "",
    val thumbnailPrompt: String = "",
    val thumbnailLocalPath: String? = null,
    val renderedVideoPath: String? = null,
    val captionStyle: String = CaptionStyle.NEON.name,
    val captionsEnabled: Boolean = true,
    val voiceRate: Double = 1.0,
    val sceneCount: Long = 1L,
    val totalDurationSec: Long = 5L,
    val scenes: List<VideoScene> = emptyList(),
    val status: String = ProjectStatus.DRAFT.name,
    val youtubePrivacy: String = YouTubePrivacy.PRIVATE.value,
    val youtubeVideoId: String? = null,
    val youtubeVideoUrl: String? = null,
    val youtubeChannelTitle: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val statusEnum: ProjectStatus get() = ProjectStatus.fromRaw(status)
    val captionStyleEnum: CaptionStyle get() = CaptionStyle.fromRaw(captionStyle)
    val languageEnum: VideoLanguage get() = VideoLanguage.fromCode(language)
    val aspectRatioEnum: VideoAspectRatio get() = VideoAspectRatio.fromValue(aspectRatio)
    val privacyEnum: YouTubePrivacy get() = YouTubePrivacy.fromValue(youtubePrivacy)

    fun toCreateMap(uid: String): Map<String, Any> {
        val safeScenes = scenes.take(15).ifEmpty {
            listOf(
                VideoScene(
                    sceneId = "scene_1",
                    narration = topic,
                    caption = topic.take(48),
                    visualPrompt = topic
                )
            )
        }
        val duration = safeScenes.sumOf { it.durationSec.coerceIn(2L, 45L) }.coerceIn(1L, 900L)
        return buildMap {
            put("userId", uid)
            put("topic", topic.trim().ifBlank { "Untitled Video" }.take(500))
            put("language", VideoLanguage.fromCode(language).code)
            put("aspectRatio", VideoAspectRatio.fromValue(aspectRatio).value)
            put("viralTitle", viralTitle.trim().ifBlank { topic.trim().ifBlank { "Untitled Video" } }.take(120))
            put("description", description.take(5000))
            put("viralHashtags", viralHashtags.map { it.trim() }.filter { it.isNotEmpty() }.take(20))
            put("tags", tags.map { it.trim() }.filter { it.isNotEmpty() }.take(30))
            put("thumbnailHeadline", thumbnailHeadline.take(60))
            put("thumbnailPrompt", thumbnailPrompt.take(1000))
            if (!thumbnailLocalPath.isNullOrBlank()) {
                put("thumbnailLocalPath", thumbnailLocalPath.take(500))
            }
            if (!renderedVideoPath.isNullOrBlank()) {
                put("renderedVideoPath", renderedVideoPath.take(500))
            }
            put("captionStyle", CaptionStyle.fromRaw(captionStyle).name)
            put("captionsEnabled", captionsEnabled)
            put("voiceRate", voiceRate.coerceIn(0.5, 2.0))
            put("sceneCount", safeScenes.size.toLong())
            put("totalDurationSec", duration)
            put("scenes", safeScenes.map { it.toMap() })
            put("status", if (renderedVideoPath.isNullOrBlank()) ProjectStatus.DRAFT.name else ProjectStatus.RENDERED.name)
            put("youtubePrivacy", YouTubePrivacy.fromValue(youtubePrivacy).value)
            put("createdAt", FieldValue.serverTimestamp())
            put("updatedAt", FieldValue.serverTimestamp())
        }
    }

    fun toEditUpdateMap(): Map<String, Any> {
        val safeScenes = scenes.take(15).ifEmpty {
            listOf(VideoScene(sceneId = "scene_1", narration = topic, caption = topic.take(48), visualPrompt = topic))
        }
        val duration = safeScenes.sumOf { it.durationSec.coerceIn(2L, 45L) }.coerceIn(1L, 900L)
        val safeStatus = if (statusEnum == ProjectStatus.RENDERED && !renderedVideoPath.isNullOrBlank()) {
            ProjectStatus.RENDERED.name
        } else {
            ProjectStatus.DRAFT.name
        }
        return buildMap {
            put("topic", topic.trim().ifBlank { "Untitled Video" }.take(500))
            put("language", VideoLanguage.fromCode(language).code)
            put("aspectRatio", VideoAspectRatio.fromValue(aspectRatio).value)
            put("viralTitle", viralTitle.trim().ifBlank { topic.trim().ifBlank { "Untitled Video" } }.take(120))
            put("description", description.take(5000))
            put("viralHashtags", viralHashtags.map { it.trim() }.filter { it.isNotEmpty() }.take(20))
            put("tags", tags.map { it.trim() }.filter { it.isNotEmpty() }.take(30))
            put("thumbnailHeadline", thumbnailHeadline.take(60))
            put("thumbnailPrompt", thumbnailPrompt.take(1000))
            if (!thumbnailLocalPath.isNullOrBlank()) {
                put("thumbnailLocalPath", thumbnailLocalPath.take(500))
            }
            if (!renderedVideoPath.isNullOrBlank()) {
                put("renderedVideoPath", renderedVideoPath.take(500))
            }
            put("captionStyle", CaptionStyle.fromRaw(captionStyle).name)
            put("captionsEnabled", captionsEnabled)
            put("voiceRate", voiceRate.coerceIn(0.5, 2.0))
            put("sceneCount", safeScenes.size.toLong())
            put("totalDurationSec", duration)
            put("scenes", safeScenes.map { it.toMap() })
            put("status", safeStatus)
            put("youtubePrivacy", YouTubePrivacy.fromValue(youtubePrivacy).value)
            put("updatedAt", FieldValue.serverTimestamp())
        }
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
