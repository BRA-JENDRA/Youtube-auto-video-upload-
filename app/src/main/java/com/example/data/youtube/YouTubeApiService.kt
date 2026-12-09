package com.example.data.youtube

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import com.example.data.model.VideoProject
import com.example.data.model.YouTubePrivacy
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

private const val TAG = "YouTubeApiService"
private const val SCOPE_YOUTUBE_UPLOAD = "https://www.googleapis.com/auth/youtube.upload"
private const val SCOPE_YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"

data class YouTubeChannelInfo(
    val channelId: String,
    val title: String,
    val handle: String,
    val avatarUrl: String?,
    val subscriberCount: String
)

sealed interface YouTubeAuthResult {
    data class Authorized(val accessToken: String) : YouTubeAuthResult
    data class NeedsResolution(val pendingIntent: PendingIntent) : YouTubeAuthResult
}

data class YouTubeUploadOutcome(
    val videoId: String,
    val videoUrl: String,
    val thumbnailApplied: Boolean,
    val thumbnailWarning: String? = null
)

class YouTubeApiService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun requestYouTubeAuthorization(activity: Activity): YouTubeAuthResult {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(
                    Scope(SCOPE_YOUTUBE_UPLOAD),
                    Scope(SCOPE_YOUTUBE_READONLY)
                )
            )
            .build()

        val result = Identity.getAuthorizationClient(activity).authorize(request).await()
        return if (result.hasResolution()) {
            val pi = result.pendingIntent
                ?: throw IllegalStateException("YouTube authorization requires user consent, but no PendingIntent was returned.")
            YouTubeAuthResult.NeedsResolution(pi)
        } else {
            val token = result.accessToken
                ?: throw IllegalStateException("Google AuthorizationClient returned an empty access token.")
            YouTubeAuthResult.Authorized(token)
        }
    }

    fun extractTokenFromResolutionIntent(activity: Activity, data: Intent?): String? {
        if (data == null) return null
        val result = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
        return result.accessToken
    }

    suspend fun fetchMyChannel(accessToken: String): YouTubeChannelInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://www.googleapis.com/youtube/v3/channels?part=snippet,statistics&mine=true")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("YouTube Channel API failed (${response.code}): ${extractApiError(bodyStr)}")
            }
            val json = JSONObject(bodyStr)
            val items = json.optJSONArray("items")
            if (items == null || items.length() == 0) {
                throw IllegalStateException("No YouTube channel found on this Google account. Create a channel on YouTube first.")
            }
            val ch = items.getJSONObject(0)
            val snippet = ch.getJSONObject("snippet")
            val stats = ch.optJSONObject("statistics")
            val thumbs = snippet.optJSONObject("thumbnails")
            val avatar = thumbs?.optJSONObject("medium")?.optString("url")
                ?: thumbs?.optJSONObject("default")?.optString("url")
            YouTubeChannelInfo(
                channelId = ch.getString("id"),
                title = snippet.optString("title", "YouTube Channel"),
                handle = snippet.optString("customUrl", ""),
                avatarUrl = avatar,
                subscriberCount = stats?.optString("subscriberCount", "0") ?: "0"
            )
        }
    }

    suspend fun uploadVideoWithThumbnail(
        accessToken: String,
        project: VideoProject,
        videoFile: File,
        thumbnailFile: File?,
        privacy: YouTubePrivacy,
        onProgress: (Float, String) -> Unit
    ): YouTubeUploadOutcome = withContext(Dispatchers.IO) {
        require(videoFile.exists() && videoFile.length() > 0) {
            "Rendered video file is missing. Please render the MP4 first."
        }

        onProgress(0.05f, "Creating YouTube upload session...")
        val hashtagsLine = project.viralHashtags.joinToString(" ")
        val fullDescription = buildString {
            append(project.description.trim())
            if (hashtagsLine.isNotBlank() && !project.description.contains(project.viralHashtags.firstOrNull().orEmpty())) {
                append("\n\n")
                append(hashtagsLine)
            }
        }.take(4950)

        val snippet = JSONObject().apply {
            put("title", project.viralTitle.take(100))
            put("description", fullDescription)
            put("tags", JSONArray(project.tags.take(25)))
            put("categoryId", "22") // People & Blogs / General Creator
        }
        val status = JSONObject().apply {
            put("privacyStatus", privacy.value)
            put("selfDeclaredMadeForKids", false)
        }
        val metadata = JSONObject().apply {
            put("snippet", snippet)
            put("status", status)
        }

        val initReq = Request.Builder()
            .url("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status")
            .header("Authorization", "Bearer $accessToken")
            .header("X-Upload-Content-Length", videoFile.length().toString())
            .header("X-Upload-Content-Type", "video/mp4")
            .post(metadata.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val uploadLocation = client.newCall(initReq).execute().use { resp ->
            val errBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("YouTube upload init failed (${resp.code}): ${extractApiError(errBody)}")
            }
            resp.header("Location")
                ?: throw IllegalStateException("YouTube upload session did not return a Location header.")
        }

        onProgress(0.15f, "Uploading MP4 to YouTube...")
        val totalBytes = videoFile.length().coerceAtLeast(1L)
        val streamingBody = object : RequestBody() {
            override fun contentType() = "video/mp4".toMediaType()
            override fun contentLength() = videoFile.length()
            override fun writeTo(sink: BufferedSink) {
                val buf = ByteArray(64 * 1024)
                var uploaded = 0L
                videoFile.inputStream().use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        sink.write(buf, 0, read)
                        uploaded += read
                        val frac = (uploaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                        onProgress(0.15f + frac * 0.70f, "Uploading video ${(frac * 100).toInt()}%...")
                    }
                }
            }
        }

        val putReq = Request.Builder()
            .url(uploadLocation)
            .put(streamingBody)
            .build()

        val videoId = client.newCall(putReq).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("YouTube video upload failed (${resp.code}): ${extractApiError(bodyStr)}")
            }
            val json = JSONObject(bodyStr)
            json.getString("id")
        }

        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        var thumbApplied = false
        var thumbWarning: String? = null

        if (thumbnailFile != null && thumbnailFile.exists() && thumbnailFile.length() > 0) {
            onProgress(0.90f, "Uploading custom viral thumbnail...")
            val thumbReq = Request.Builder()
                .url("https://www.googleapis.com/upload/youtube/v3/thumbnails/set?videoId=$videoId&uploadType=media")
                .header("Authorization", "Bearer $accessToken")
                .post(thumbnailFile.asRequestBody("image/jpeg".toMediaType()))
                .build()

            client.newCall(thumbReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    thumbApplied = true
                } else {
                    Log.w(TAG, "Thumbnail upload returned ${resp.code}: $bodyStr")
                    thumbWarning = "Video uploaded! Note: Custom thumbnails require phone-verified YouTube channels (${resp.code})."
                }
            }
        }

        onProgress(1.0f, "Published to YouTube!")
        YouTubeUploadOutcome(
            videoId = videoId,
            videoUrl = watchUrl,
            thumbnailApplied = thumbApplied,
            thumbnailWarning = thumbWarning
        )
    }

    private fun extractApiError(bodyStr: String): String {
        return try {
            val json = JSONObject(bodyStr)
            val err = json.optJSONObject("error")
            err?.optString("message") ?: bodyStr.take(200)
        } catch (_: Exception) {
            bodyStr.take(200).ifBlank { "Unknown YouTube API error" }
        }
    }
}
