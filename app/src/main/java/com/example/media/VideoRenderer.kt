package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import android.view.Surface
import com.example.data.model.CaptionStyle
import com.example.data.model.SceneMotion
import com.example.data.model.SceneTransition
import com.example.data.model.VideoProject
import com.example.data.model.VideoScene
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.ceil

private const val TAG = "VideoRenderer"
private const val VIDEO_FPS = 24
private const val AUDIO_SAMPLE_RATE = 44100

class VideoRenderer(private val context: Context) {

    suspend fun renderProjectToMp4(
        project: VideoProject,
        sceneAudios: List<SynthesizedSceneAudio>,
        onProgress: (Float, String) -> Unit
    ): File = withContext(Dispatchers.Default) {
        val ratio = project.aspectRatioEnum
        val width = ratio.widthPx
        val height = ratio.heightPx

        val videoDir = File(context.cacheDir, "videos").apply { mkdirs() }
        val tempVideo = File(videoDir, "${project.id}_v.mp4")
        val tempAudio = File(videoDir, "${project.id}_a.m4a")
        val finalMp4 = File(videoDir, "${project.id}_final.mp4")

        tempVideo.delete()
        tempAudio.delete()
        finalMp4.delete()

        val estimatedTotalSec = project.scenes.mapIndexed { idx, scene ->
            val audio = sceneAudios.getOrNull(idx)
            maxOf(scene.durationSec.toDouble(), audio?.durationSecActual ?: scene.durationSec.toDouble())
        }.sum()
        val fps = if (estimatedTotalSec > 90.0) 20 else VIDEO_FPS

        // Compute exact frame counts synced to synthesized audio lengths
        val timeline = project.scenes.mapIndexed { idx, scene ->
            val audio = sceneAudios.getOrNull(idx)
            val sec = maxOf(scene.durationSec.toDouble(), audio?.durationSecActual ?: scene.durationSec.toDouble())
            val frames = ceil(sec * fps).toInt().coerceAtLeast(fps)
            SceneTimelineSlot(scene, frames, audio?.pcmSamples44kMono)
        }

        val totalFrames = timeline.sumOf { it.frameCount }.coerceAtLeast(1)

        onProgress(0.05f, "Encoding H.264 video frames...")
        encodeVideoTrack(
            outputFile = tempVideo,
            width = width,
            height = height,
            fps = fps,
            timeline = timeline,
            totalFrames = totalFrames,
            captionStyle = project.captionStyleEnum,
            captionsEnabled = project.captionsEnabled,
            onProgress = { videoFrac ->
                onProgress(0.05f + videoFrac * 0.70f, "Rendering video (${(videoFrac * 100).toInt()}%)...")
            }
        )

        onProgress(0.78f, "Encoding AAC voiceover audio...")
        val combinedPcm = mergePcmForTimeline(timeline, fps)
        val hasAudio = encodeAacAudioTrack(tempAudio, combinedPcm)

        onProgress(0.90f, "Muxing MP4 container...")
        if (hasAudio && tempAudio.exists() && tempAudio.length() > 0) {
            muxVideoAndAudio(tempVideo, tempAudio, finalMp4)
        } else {
            tempVideo.copyTo(finalMp4, overwrite = true)
        }

        tempVideo.delete()
        tempAudio.delete()

        onProgress(1.0f, "Render complete!")
        finalMp4
    }

    fun composeThumbnailFile(
        projectId: String,
        baseImagePath: String?,
        headline: String,
        topic: String
    ): File {
        val width = 1280
        val height = 720
        val outBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBitmap)

        val base = if (!baseImagePath.isNullOrBlank() && File(baseImagePath).exists()) {
            BitmapFactory.decodeFile(baseImagePath)
        } else null

        if (base != null) {
            drawBitmapCenterCrop(canvas, base, width, height, Matrix())
            base.recycle()
        } else {
            val bgPaint = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    intArrayOf(Color.parseColor("#0B0D14"), Color.parseColor("#3B0A1E"), Color.parseColor("#092A33")),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        }

        // Dramatic bottom/left vignette scrim for thumbnail readability
        val scrimPaint = Paint().apply {
            shader = LinearGradient(
                0f, height * 0.2f, 0f, height.toFloat(),
                intArrayOf(Color.TRANSPARENT, Color.argb(215, 8, 10, 18)),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

        // Accent bar + pill badge
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF3358")
        }
        canvas.drawRoundRect(RectF(64f, 52f, 290f, 112f), 18f, 18f, badgePaint)
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText("VIRAL EDITION", 84f, 92f, badgeTextPaint)

        // Headline text
        val displayTitle = headline.ifBlank { topic }.uppercase().take(48)
        val strokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 94f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = 14f
        }
        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFE14D")
            textSize = 94f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val textWidth = width - 128
        val strokeLayout = StaticLayout.Builder.obtain(displayTitle, 0, displayTitle.length, strokePaint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(3)
            .build()
        val fillLayout = StaticLayout.Builder.obtain(displayTitle, 0, displayTitle.length, fillPaint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(3)
            .build()

        val textTop = (height - fillLayout.height - 64f).coerceAtLeast(160f)
        canvas.save()
        canvas.translate(64f, textTop)
        strokeLayout.draw(canvas)
        fillLayout.draw(canvas)
        canvas.restore()

        val dir = File(context.filesDir, "studio/$projectId").apply { mkdirs() }
        val thumbFile = File(dir, "youtube_thumbnail_final.jpg")
        FileOutputStream(thumbFile).use { fos ->
            outBitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
        }
        outBitmap.recycle()
        return thumbFile
    }

    private data class SceneTimelineSlot(
        val scene: VideoScene,
        val frameCount: Int,
        val pcm: ShortArray?
    )

    private fun loadSceneBitmap(scene: VideoScene, targetW: Int, targetH: Int): Bitmap? {
        val path = scene.localImagePath ?: return null
        val file = File(path)
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return if (decoded.width > targetW * 2 || decoded.height > targetH * 2) {
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                if (it != decoded) decoded.recycle()
            }
        } else {
            decoded
        }
    }

    private fun encodeVideoTrack(
        outputFile: File,
        width: Int,
        height: Int,
        fps: Int,
        timeline: List<SceneTimelineSlot>,
        totalFrames: Int,
        captionStyle: CaptionStyle,
        captionsEnabled: Boolean,
        onProgress: (Float) -> Unit
    ) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, if (width >= 1280) 4_500_000 else 3_500_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = encoder.createInputSurface()
        val eglHelper = EglTextureHelper(inputSurface, width, height)
        encoder.start()

        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()

        val frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frameBitmap)
        var prevBitmap: Bitmap? = null
        var currentBitmap: Bitmap? = null

        try {
            var globalFrame = 0
            for ((slotIdx, slot) in timeline.withIndex()) {
                if (slotIdx == 0) {
                    currentBitmap = loadSceneBitmap(slot.scene, width, height)
                } else {
                    prevBitmap?.recycle()
                    prevBitmap = currentBitmap
                    currentBitmap = loadSceneBitmap(slot.scene, width, height)
                }
                for (localFrame in 0 until slot.frameCount) {
                    val sceneProgress = localFrame.toFloat() / slot.frameCount.coerceAtLeast(1).toFloat()
                    val globalProgress = globalFrame.toFloat() / totalFrames.toFloat()

                    drawSceneFrame(
                        canvas = canvas,
                        width = width,
                        height = height,
                        scene = slot.scene,
                        bitmap = currentBitmap,
                        prevBitmap = prevBitmap,
                        localFrame = localFrame,
                        sceneProgress = sceneProgress,
                        globalProgress = globalProgress,
                        captionStyle = captionStyle,
                        captionsEnabled = captionsEnabled
                    )

                    val ptsNs = globalFrame.toLong() * 1_000_000_000L / fps.toLong()
                    eglHelper.drawBitmapFrame(frameBitmap, ptsNs)

                    val res = drainEncoder(encoder, muxer, bufferInfo, trackIndex, muxerStarted, endOfStream = false)
                    trackIndex = res.first
                    muxerStarted = res.second

                    globalFrame++
                    if (globalFrame % 6 == 0 || globalFrame == totalFrames) {
                        onProgress(globalFrame.toFloat() / totalFrames.toFloat())
                    }
                }
            }

            encoder.signalEndOfInputStream()
            val finalRes = drainEncoder(encoder, muxer, bufferInfo, trackIndex, muxerStarted, endOfStream = true)
            muxerStarted = finalRes.second
        } finally {
            prevBitmap?.recycle()
            currentBitmap?.recycle()
            frameBitmap.recycle()
            eglHelper.release()
            inputSurface.release()
            try {
                encoder.stop()
                encoder.release()
            } catch (e: Exception) {
                Log.w(TAG, "Encoder release warning", e)
            }
            try {
                if (muxerStarted) muxer.stop()
                muxer.release()
            } catch (e: Exception) {
                Log.w(TAG, "Muxer release warning", e)
            }
        }
    }

    private fun drawSceneFrame(
        canvas: Canvas,
        width: Int,
        height: Int,
        scene: VideoScene,
        bitmap: Bitmap?,
        prevBitmap: Bitmap?,
        localFrame: Int,
        sceneProgress: Float,
        globalProgress: Float,
        captionStyle: CaptionStyle,
        captionsEnabled: Boolean
    ) {
        canvas.drawColor(Color.parseColor("#0B0D14"))

        val motionMatrix = Matrix()
        val motion = SceneMotion.fromRaw(scene.motion)
        val scale: Float
        val panX: Float
        when (motion) {
            SceneMotion.ZOOM_IN -> {
                scale = 1.0f + 0.14f * sceneProgress
                panX = 0f
            }
            SceneMotion.ZOOM_OUT -> {
                scale = 1.14f - 0.14f * sceneProgress
                panX = 0f
            }
            SceneMotion.PAN_LEFT -> {
                scale = 1.12f
                panX = -width * 0.05f * sceneProgress
            }
            SceneMotion.PAN_RIGHT -> {
                scale = 1.12f
                panX = width * 0.05f * (sceneProgress - 0.5f)
            }
            SceneMotion.STATIC -> {
                scale = 1.02f
                panX = 0f
            }
        }
        motionMatrix.postScale(scale, scale, width / 2f, height / 2f)
        motionMatrix.postTranslate(panX, 0f)

        val transitionFrames = 10
        val transition = SceneTransition.fromRaw(scene.transition)
        if (localFrame < transitionFrames && prevBitmap != null) {
            val t = localFrame.toFloat() / transitionFrames.toFloat()
            when (transition) {
                SceneTransition.FADE -> {
                    drawBitmapCenterCrop(canvas, prevBitmap, width, height, Matrix(), alpha = ((1f - t) * 255).toInt())
                    if (bitmap != null) {
                        drawBitmapCenterCrop(canvas, bitmap, width, height, motionMatrix, alpha = (t * 255).toInt())
                    }
                }
                SceneTransition.SLIDE -> {
                    drawBitmapCenterCrop(canvas, prevBitmap, width, height, Matrix())
                    if (bitmap != null) {
                        val slideMatrix = Matrix(motionMatrix).apply { postTranslate(width * (1f - t), 0f) }
                        drawBitmapCenterCrop(canvas, bitmap, width, height, slideMatrix)
                    }
                }
                SceneTransition.FLASH -> {
                    if (bitmap != null) {
                        drawBitmapCenterCrop(canvas, bitmap, width, height, motionMatrix)
                    }
                    val flashAlpha = ((1f - t) * 180).toInt()
                    canvas.drawColor(Color.argb(flashAlpha, 255, 255, 255))
                }
            }
        } else if (bitmap != null) {
            drawBitmapCenterCrop(canvas, bitmap, width, height, motionMatrix)
        } else {
            val grad = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    intArrayOf(Color.parseColor("#141824"), Color.parseColor("#2A1226")),
                    null, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), grad)
        }

        // Bottom cinema scrim
        val scrim = Paint().apply {
            shader = LinearGradient(
                0f, height * 0.52f, 0f, height.toFloat(),
                intArrayOf(Color.TRANSPARENT, Color.argb(215, 8, 10, 18)),
                null, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, height * 0.52f, width.toFloat(), height.toFloat(), scrim)

        // Kinetic captions
        if (captionsEnabled && scene.caption.isNotBlank()) {
            drawCaptions(canvas, width, height, scene.caption, captionStyle)
        }

        // Top progress bar
        val barBg = Paint().apply { color = Color.argb(90, 255, 255, 255) }
        val barFill = Paint().apply { color = Color.parseColor("#FF3358") }
        canvas.drawRect(0f, 0f, width.toFloat(), 10f, barBg)
        canvas.drawRect(0f, 0f, width * globalProgress.coerceIn(0f, 1f), 10f, barFill)
    }

    private fun drawCaptions(
        canvas: Canvas,
        width: Int,
        height: Int,
        captionText: String,
        style: CaptionStyle
    ) {
        val isPortrait = height > width
        val fontSize = if (isPortrait) 54f else 44f
        val textColor = when (style) {
            CaptionStyle.NEON -> Color.parseColor("#00E5C3")
            CaptionStyle.CLASSIC -> Color.WHITE
            CaptionStyle.IMPACT -> Color.parseColor("#FFE14D")
        }
        val boxColor = when (style) {
            CaptionStyle.NEON -> Color.argb(205, 11, 13, 20)
            CaptionStyle.CLASSIC -> Color.argb(180, 0, 0, 0)
            CaptionStyle.IMPACT -> Color.argb(220, 20, 14, 24)
        }

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = fontSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(8f, 0f, 3f, Color.BLACK)
        }
        val maxTextW = (width * 0.84f).toInt()
        val layout = StaticLayout.Builder.obtain(captionText, 0, captionText.length, textPaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(3)
            .build()

        val boxTop = height - (if (isPortrait) 260f else 155f) - layout.height
        val padH = 34f
        val padV = 22f
        val rect = RectF(
            (width - maxTextW) / 2f - padH,
            boxTop - padV,
            (width + maxTextW) / 2f + padH,
            boxTop + layout.height + padV
        )
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = boxColor }
        canvas.drawRoundRect(rect, 24f, 24f, bgPaint)

        if (style == CaptionStyle.NEON) {
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(140, 0, 229, 195)
                this.style = Paint.Style.STROKE
                strokeWidth = 3f
            }
            canvas.drawRoundRect(rect, 24f, 24f, borderPaint)
        }

        canvas.save()
        canvas.translate((width - maxTextW) / 2f, boxTop)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawBitmapCenterCrop(
        canvas: Canvas,
        bitmap: Bitmap,
        targetW: Int,
        targetH: Int,
        extraMatrix: Matrix,
        alpha: Int = 255
    ) {
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val scale = maxOf(targetW / bw, targetH / bh)
        val dx = (targetW - bw * scale) / 2f
        val dy = (targetH - bh * scale) / 2f

        val base = Matrix().apply {
            postScale(scale, scale)
            postTranslate(dx, dy)
            postConcat(extraMatrix)
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            this.alpha = alpha
        }
        canvas.drawBitmap(bitmap, base, paint)
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        currentTrackIndex: Int,
        currentMuxerStarted: Boolean,
        endOfStream: Boolean
    ): Pair<Int, Boolean> {
        var trackIndex = currentTrackIndex
        var muxerStarted = currentMuxerStarted
        var eosRetries = 0
        while (true) {
            val outIndex = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream || ++eosRetries > 300) break
            } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    trackIndex = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
            } else if (outIndex >= 0) {
                eosRetries = 0
                val encodedData = encoder.getOutputBuffer(outIndex)
                if (encodedData != null && bufferInfo.size > 0 &&
                    (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted
                ) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                }
                encoder.releaseOutputBuffer(outIndex, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
        }
        return trackIndex to muxerStarted
    }

    private fun mergePcmForTimeline(timeline: List<SceneTimelineSlot>, fps: Int): ShortArray {
        val totalSamples = timeline.sumOf { (it.frameCount.toDouble() / fps * AUDIO_SAMPLE_RATE).toInt() }
        val output = ShortArray(totalSamples.coerceAtLeast(AUDIO_SAMPLE_RATE))
        var cursor = 0
        for (slot in timeline) {
            val slotSamples = (slot.frameCount.toDouble() / fps * AUDIO_SAMPLE_RATE).toInt()
            val pcm = slot.pcm
            if (pcm != null && pcm.isNotEmpty()) {
                val toCopy = minOf(pcm.size, slotSamples, output.size - cursor)
                if (toCopy > 0) {
                    pcm.copyInto(output, destinationOffset = cursor, startIndex = 0, endIndex = toCopy)
                }
            }
            cursor += slotSamples
            if (cursor >= output.size) break
        }
        return output
    }

    private fun encodeAacAudioTrack(outputFile: File, pcm: ShortArray): Boolean {
        return try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AUDIO_SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var muxerStarted = false
            val bufferInfo = MediaCodec.BufferInfo()

            var sampleIndex = 0
            var inputDone = false
            var outputDone = false
            var idleCount = 0

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        if (sampleIndex >= pcm.size) {
                            encoder.queueInputBuffer(
                                inIdx, 0, 0,
                                (sampleIndex.toLong() * 1_000_000L) / AUDIO_SAMPLE_RATE,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            val maxSamples = inBuf.remaining() / 2
                            val count = minOf(maxSamples, pcm.size - sampleIndex, 1024)
                            inBuf.order(ByteOrder.LITTLE_ENDIAN)
                            for (i in 0 until count) {
                                inBuf.putShort(pcm[sampleIndex + i])
                            }
                            val ptsUs = (sampleIndex.toLong() * 1_000_000L) / AUDIO_SAMPLE_RATE
                            sampleIndex += count
                            encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 5_000L)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    idleCount = 0
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                } else if (outIdx >= 0) {
                    idleCount = 0
                    val outBuf = encoder.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted
                    ) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                } else if (inputDone && ++idleCount > 400) {
                    break
                }
            }

            encoder.stop()
            encoder.release()
            if (muxerStarted) muxer.stop()
            muxer.release()
            true
        } catch (e: Exception) {
            Log.e(TAG, "AAC audio encoding failed, falling back to video-only MP4", e)
            false
        }
    }

    private fun muxVideoAndAudio(videoFile: File, audioFile: File, outputFile: File) {
        val videoExtractor = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
        val audioExtractor = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        try {
            var videoTrackSrc = -1
            var videoTrackDst = -1
            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    videoTrackSrc = i
                    videoExtractor.selectTrack(i)
                    videoTrackDst = muxer.addTrack(fmt)
                    break
                }
            }

            var audioTrackSrc = -1
            var audioTrackDst = -1
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    audioTrackSrc = i
                    audioExtractor.selectTrack(i)
                    audioTrackDst = muxer.addTrack(fmt)
                    break
                }
            }

            muxer.start()
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()

            if (videoTrackSrc >= 0 && videoTrackDst >= 0) {
                while (true) {
                    info.offset = 0
                    info.size = videoExtractor.readSampleData(buffer, 0)
                    if (info.size < 0) break
                    info.presentationTimeUs = videoExtractor.sampleTime
                    info.flags = if ((videoExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                    muxer.writeSampleData(videoTrackDst, buffer, info)
                    videoExtractor.advance()
                }
            }

            if (audioTrackSrc >= 0 && audioTrackDst >= 0) {
                while (true) {
                    info.offset = 0
                    info.size = audioExtractor.readSampleData(buffer, 0)
                    if (info.size < 0) break
                    info.presentationTimeUs = audioExtractor.sampleTime
                    info.flags = if ((audioExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                    muxer.writeSampleData(audioTrackDst, buffer, info)
                    audioExtractor.advance()
                }
            }

            muxer.stop()
        } finally {
            videoExtractor.release()
            audioExtractor.release()
            muxer.release()
        }
    }
}

private class EglTextureHelper(
    surface: Surface,
    private val width: Int,
    private val height: Int
) {
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var textureId = 0

    private val vertexData: FloatBuffer = ByteBuffer.allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(
                floatArrayOf(
                    // X, Y, U, V (flipped V for Android Bitmap top-left origin)
                    -1f, -1f, 0f, 1f,
                    1f, -1f, 1f, 1f,
                    -1f, 1f, 0f, 0f,
                    1f, 1f, 1f, 0f
                )
            )
            position(0)
        }

    init {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0)
        if (numConfigs[0] == 0 || configs[0] == null) {
            val fallbackAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )
            EGL14.eglChooseConfig(eglDisplay, fallbackAttribs, 0, configs, 0, 1, numConfigs, 0)
        }
        val chosenConfig = configs[0]
            ?: throw IllegalStateException("No matching EGLConfig available for video encoder surface.")

        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, chosenConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, chosenConfig, surface, surfaceAttribs, 0)
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

        setupGl()
    }

    private fun setupGl() {
        val vsCode = """
            attribute vec4 aPos;
            attribute vec2 aTex;
            varying vec2 vTex;
            void main() {
                gl_Position = aPos;
                vTex = aTex;
            }
        """.trimIndent()
        val fsCode = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D uTex;
            void main() {
                gl_FragColor = texture2D(uTex, vTex);
            }
        """.trimIndent()

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsCode)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsCode)
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vs)
            GLES20.glAttachShader(it, fs)
            GLES20.glLinkProgram(it)
        }
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun compileShader(type: Int, src: String): Int =
        GLES20.glCreateShader(type).also { shader ->
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
        }

    fun drawBitmapFrame(bitmap: Bitmap, ptsNs: Long) {
        GLES20.glViewport(0, 0, width, height)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)

        val aPos = GLES20.glGetAttribLocation(program, "aPos")
        val aTex = GLES20.glGetAttribLocation(program, "aTex")
        vertexData.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, vertexData)
        vertexData.position(2)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, vertexData)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsNs)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    fun release() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY
    }
}
