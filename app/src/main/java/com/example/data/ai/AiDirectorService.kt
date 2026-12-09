package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.SceneMotion
import com.example.data.model.SceneTransition
import com.example.data.model.VideoAspectRatio
import com.example.data.model.VideoLanguage
import com.example.data.model.VideoLengthPreset
import com.example.data.model.VideoProject
import com.example.data.model.VideoScene
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "AiDirectorService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

data class ViralMetadataBundle(
    val viralTitle: String,
    val description: String,
    val viralHashtags: List<String>,
    val tags: List<String>,
    val thumbnailHeadline: String
)

class AiDirectorService(private val appContext: Context) {

    private val blueprintSchema = Schema.obj(
        properties = mapOf(
            "viralTitle" to Schema.string("Catchy high-CTR YouTube title under 85 characters"),
            "description" to Schema.string("Engaging YouTube video description with hook, summary, and hashtags"),
            "viralHashtags" to Schema.array(
                items = Schema.string(),
                description = "8 to 12 trending YouTube hashtags starting with #"
            ),
            "tags" to Schema.array(
                items = Schema.string(),
                description = "10 to 15 YouTube SEO keyword tags without #"
            ),
            "thumbnailHeadline" to Schema.string("Bold 2 to 4 word uppercase overlay hook for thumbnail"),
            "thumbnailPrompt" to Schema.string("Vivid visual scene prompt for a high-CTR YouTube thumbnail with no embedded text"),
            "scenes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "narration" to Schema.string("Spoken voiceover line for this scene"),
                        "caption" to Schema.string("Short punchy 4-8 word subtitle displayed on screen"),
                        "visualPrompt" to Schema.string("Detailed cinematic image generation prompt for this scene with no text"),
                        "durationSec" to Schema.integer("Scene duration in seconds (4-10s for Shorts, 15-35s for Long videos)"),
                        "motion" to Schema.enumeration(
                            listOf("ZOOM_IN", "ZOOM_OUT", "PAN_LEFT", "PAN_RIGHT", "STATIC"),
                            description = "Camera motion effect"
                        ),
                        "transition" to Schema.enumeration(
                            listOf("FADE", "SLIDE", "FLASH"),
                            description = "Transition to next scene"
                        )
                    )
                ),
                description = "4 to 12 sequential scenes or chapters forming a complete engaging video"
            )
        )
    )

    private val metadataSchema = Schema.obj(
        properties = mapOf(
            "viralTitle" to Schema.string("Catchy high-CTR YouTube title under 85 characters"),
            "description" to Schema.string("Engaging YouTube description with hook, summary, and hashtags"),
            "viralHashtags" to Schema.array(items = Schema.string(), description = "8 to 12 hashtags starting with #"),
            "tags" to Schema.array(items = Schema.string(), description = "10 to 15 SEO keyword tags"),
            "thumbnailHeadline" to Schema.string("Bold 2 to 4 word uppercase thumbnail hook")
        )
    )

    private val systemDirectorInstruction = content {
        text(
            "You are an elite YouTube & Shorts viral video director and growth strategist. " +
                "Given any topic, write an attention-grabbing hook in Scene 1, clear high-retention storytelling across all requested scenes or chapters, " +
                "and a crisp CTA in the final scene. Keep image prompts vivid, cinematic, and explicitly free of baked-in text."
        )
    }

    private fun blueprintConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = blueprintSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun metadataConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = metadataSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryBlueprintModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = blueprintConfig(ThinkingLevel.LOW),
            systemInstruction = systemDirectorInstruction
        )
    }

    private val fallbackBlueprintModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = blueprintConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemDirectorInstruction
        )
    }

    private val primaryMetadataModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = metadataConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackMetadataModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = metadataConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val imageModel16x9 by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.LANDSCAPE_16x9)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private val imageModel9x16 by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.PORTRAIT_9x16)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun generateProjectBlueprint(
        topic: String,
        language: VideoLanguage,
        aspectRatio: VideoAspectRatio,
        lengthPreset: VideoLengthPreset,
        userId: String
    ): VideoProject {
        val langInstructions = when (language) {
            VideoLanguage.HINDI -> "Write narration, captions, viralTitle, and description in natural conversational Hindi (Devanagari script). Keep visualPrompt and thumbnailPrompt in English."
            VideoLanguage.HINGLISH -> "Write narration and captions in natural spoken Hinglish (Roman Hindi mixed with English, easy for TTS and Indian youth). Keep visualPrompt and thumbnailPrompt in English."
            VideoLanguage.ENGLISH -> "Write narration, captions, viralTitle, and description in punchy modern English."
        }
        val formatHint = when (lengthPreset) {
            VideoLengthPreset.SHORT_30S ->
                "Short-form video (${aspectRatio.value}, ~25-35 seconds total). Create 4-5 rapid-fire scenes (5-7 seconds each). Include #shorts in hashtags."
            VideoLengthPreset.SHORT_60S ->
                "Full 60-second Short (${aspectRatio.value}, ~50-60 seconds total). Create 6 engaging scenes (8-10 seconds each) with hook, story, twist, and CTA. Include #shorts in hashtags."
            VideoLengthPreset.LONG_2M ->
                "Long-form YouTube video (${aspectRatio.value}, ~2-3 minutes total). Create 8 structured chapters/scenes (15-22 seconds each). Each scene MUST have rich 40-65 word spoken narration and a clear chapter caption. Also include 00:00 chapter timestamps in the description."
            VideoLengthPreset.LONG_5M ->
                "Deep-dive long-form YouTube video (${aspectRatio.value}, ~4-6 minutes total). Create 12 comprehensive chapters/scenes (22-30 seconds each). Each scene MUST have detailed 65-95 word spoken narration with examples, storytelling, and insights, plus chapter timestamps in the description."
        }

        val prompt = """
            Topic: "$topic"
            Format & Length: $formatHint
            Language Rule: $langInstructions
            
            Create a complete production blueprint with viral YouTube SEO title, description, trending hashtags, keyword tags, thumbnail headline, thumbnail visual prompt, and sequential storyboard scenes/chapters.
        """.trimIndent()

        val rawJson = runWithFallback(primaryBlueprintModel, fallbackBlueprintModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("AI Director returned an empty blueprint.")
        }

        val obj = JSONObject(rawJson)
        val projectId = "proj_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        val hashtagsArr = obj.optJSONArray("viralHashtags")
        val hashtags = buildList {
            if (hashtagsArr != null) {
                for (i in 0 until minOf(hashtagsArr.length(), 15)) {
                    val tag = hashtagsArr.optString(i).trim()
                    if (tag.isNotBlank()) add(if (tag.startsWith("#")) tag else "#$tag")
                }
            }
        }.ifEmpty { listOf("#shorts", "#viral", "#trending", "#youtube") }

        val tagsArr = obj.optJSONArray("tags")
        val seoTags = buildList {
            if (tagsArr != null) {
                for (i in 0 until minOf(tagsArr.length(), 20)) {
                    val tag = tagsArr.optString(i).trim().removePrefix("#")
                    if (tag.isNotBlank()) add(tag)
                }
            }
        }

        val scenesArr = obj.optJSONArray("scenes")
        val maxDur = if (lengthPreset.isLongForm) 45L else 15L
        val defaultDur = if (lengthPreset.isLongForm) 18L else 6L
        val scenes = buildList {
            if (scenesArr != null) {
                for (i in 0 until minOf(scenesArr.length(), 15)) {
                    val s = scenesArr.optJSONObject(i) ?: continue
                    add(
                        VideoScene(
                            sceneId = "scene_${i + 1}",
                            narration = s.optString("narration").trim().ifBlank { topic },
                            caption = s.optString("caption").trim().ifBlank { topic.take(40) },
                            visualPrompt = s.optString("visualPrompt").trim().ifBlank { "Cinematic visual of $topic" },
                            durationSec = s.optLong("durationSec", defaultDur).coerceIn(3L, maxDur),
                            motion = SceneMotion.fromRaw(s.optString("motion")).name,
                            transition = SceneTransition.fromRaw(s.optString("transition")).name
                        )
                    )
                }
            }
        }.ifEmpty {
            listOf(
                VideoScene(
                    sceneId = "scene_1",
                    narration = topic,
                    caption = topic.take(40),
                    visualPrompt = "Cinematic neon studio visual of $topic",
                    durationSec = 5L
                )
            )
        }

        val totalSec = scenes.sumOf { it.durationSec }
        return VideoProject(
            id = projectId,
            userId = userId,
            topic = topic.trim(),
            language = language.code,
            aspectRatio = aspectRatio.value,
            viralTitle = obj.optString("viralTitle", topic).trim().ifBlank { topic.trim() }.ifBlank { "Untitled Video" }.take(120),
            description = obj.optString("description", topic).trim().take(5000),
            viralHashtags = hashtags,
            tags = seoTags,
            thumbnailHeadline = obj.optString("thumbnailHeadline", "MUST WATCH").trim().ifBlank { "MUST WATCH" }.take(60),
            thumbnailPrompt = obj.optString("thumbnailPrompt", "Dramatic high-contrast YouTube thumbnail for $topic").trim().ifBlank { "Dramatic high-contrast YouTube thumbnail for $topic" }.take(1000),
            sceneCount = scenes.size.toLong(),
            totalDurationSec = totalSec,
            scenes = scenes
        )
    }

    suspend fun regenerateViralMetadata(
        topic: String,
        language: VideoLanguage
    ): ViralMetadataBundle {
        val prompt = """
            Generate fresh high-CTR YouTube viral metadata for topic: "$topic" in language "${language.label}".
            Provide a punchy title, SEO description with hashtags, 10 viral hashtags, 12 keyword tags, and a 2-4 word thumbnail hook.
        """.trimIndent()

        val rawJson = runWithFallback(primaryMetadataModel, fallbackMetadataModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }
        if (rawJson.isBlank()) throw IllegalStateException("AI returned empty metadata.")
        val obj = JSONObject(rawJson)
        val hashtagsArr = obj.optJSONArray("viralHashtags")
        val hashtags = buildList {
            if (hashtagsArr != null) {
                for (i in 0 until minOf(hashtagsArr.length(), 15)) {
                    val h = hashtagsArr.optString(i).trim()
                    if (h.isNotBlank()) add(if (h.startsWith("#")) h else "#$h")
                }
            }
        }
        val tagsArr = obj.optJSONArray("tags")
        val tags = buildList {
            if (tagsArr != null) {
                for (i in 0 until minOf(tagsArr.length(), 20)) {
                    val t = tagsArr.optString(i).trim().removePrefix("#")
                    if (t.isNotBlank()) add(t)
                }
            }
        }
        return ViralMetadataBundle(
            viralTitle = obj.optString("viralTitle", topic).take(120),
            description = obj.optString("description", topic).take(5000),
            viralHashtags = hashtags,
            tags = tags,
            thumbnailHeadline = obj.optString("thumbnailHeadline", "WATCH THIS").take(60)
        )
    }

    suspend fun generateAndSaveArtwork(
        projectId: String,
        fileName: String,
        visualPrompt: String,
        aspectRatio: VideoAspectRatio
    ): String {
        val model = if (aspectRatio == VideoAspectRatio.VIDEO_16_9) imageModel16x9 else imageModel9x16
        val styledPrompt = "$visualPrompt, ultra crisp, high contrast, cinematic lighting, vibrant colors, no text, no watermarks"
        val bitmap: Bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
            val response = model.generateContent(styledPrompt)
            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            imagePart?.image ?: throw IllegalStateException("No image was returned by Gemini image model.")
        }

        return withContext(Dispatchers.IO) {
            val dir = File(appContext.filesDir, "studio/$projectId").apply { mkdirs() }
            val outFile = File(dir, "$fileName.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
            outFile.absolutePath
        }
    }
}
