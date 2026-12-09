package com.example.media

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.model.VideoLanguage
import com.example.data.model.VideoScene
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

private const val TAG = "TtsAudioSynthesizer"

data class SynthesizedSceneAudio(
    val sceneId: String,
    val pcmSamples44kMono: ShortArray,
    val durationSecActual: Double
)

class TtsAudioSynthesizer(private val context: Context) {

    suspend fun synthesizeScenes(
        projectId: String,
        scenes: List<VideoScene>,
        language: VideoLanguage,
        speechRate: Float
    ): List<SynthesizedSceneAudio> = withContext(Dispatchers.IO) {
        val tts = initTts(language)
        val audioDir = File(context.cacheDir, "tts/$projectId").apply { mkdirs() }
        try {
            scenes.map { scene ->
                val targetSamplesCount = (scene.durationSec * 44100).toInt().coerceAtLeast(44100)
                if (tts == null || scene.narration.isBlank()) {
                    SynthesizedSceneAudio(
                        sceneId = scene.sceneId,
                        pcmSamples44kMono = ShortArray(targetSamplesCount),
                        durationSecActual = scene.durationSec.toDouble()
                    )
                } else {
                    tts.setSpeechRate(speechRate.coerceIn(0.6f, 1.8f))
                    val wavFile = File(audioDir, "${scene.sceneId}.wav")
                    val safeText = scene.narration.take(TextToSpeech.getMaxSpeechInputLength().coerceIn(500, 3800))
                    val synthesized = synthesizeToFileSuspend(tts, safeText, wavFile)
                    val parsed = if (synthesized && wavFile.exists() && wavFile.length() > 44) {
                        readWavAs44kMono(wavFile)
                    } else {
                        ShortArray(0)
                    }
                    // Pad or keep exact length so audio covers scene duration cleanly
                    val finalLength = maxOf(targetSamplesCount, parsed.size)
                    val padded = ShortArray(finalLength)
                    parsed.copyInto(padded, destinationOffset = 0)
                    SynthesizedSceneAudio(
                        sceneId = scene.sceneId,
                        pcmSamples44kMono = padded,
                        durationSecActual = finalLength / 44100.0
                    )
                }
            }
        } finally {
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun initTts(language: VideoLanguage): TextToSpeech? =
        suspendCancellableCoroutine { cont ->
            var ttsRef: TextToSpeech? = null
            ttsRef = TextToSpeech(context.applicationContext) { status ->
                if (!cont.isActive) return@TextToSpeech
                if (status == TextToSpeech.SUCCESS) {
                    val locale = when (language) {
                        VideoLanguage.HINDI -> Locale("hi", "IN")
                        VideoLanguage.HINGLISH -> Locale("hi", "IN")
                        VideoLanguage.ENGLISH -> Locale("en", "IN")
                    }
                    val res = ttsRef?.setLanguage(locale)
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        ttsRef?.setLanguage(Locale.US)
                    }
                    cont.resume(ttsRef)
                } else {
                    Log.w(TAG, "TextToSpeech init failed with status=$status")
                    cont.resume(null)
                }
            }
            cont.invokeOnCancellation {
                try {
                    ttsRef?.shutdown()
                } catch (_: Exception) {
                }
            }
        }

    private suspend fun synthesizeToFileSuspend(
        tts: TextToSpeech,
        text: String,
        outFile: File
    ): Boolean = suspendCancellableCoroutine { cont ->
        val utteranceId = UUID.randomUUID().toString()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                if (id == utteranceId && cont.isActive) cont.resume(true)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId && cont.isActive) cont.resume(false)
            }

            override fun onError(id: String?, errorCode: Int) {
                if (id == utteranceId && cont.isActive) cont.resume(false)
            }
        })
        val params = Bundle()
        val result = tts.synthesizeToFile(text, params, outFile, utteranceId)
        if (result != TextToSpeech.SUCCESS && cont.isActive) {
            cont.resume(false)
        }
    }

    private fun readWavAs44kMono(file: File): ShortArray {
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            if (fileLen <= 44L || fileLen > 50_000_000L) return ShortArray(0)
            val bytes = ByteArray(fileLen.toInt())
            raf.readFully(bytes)

            var pos = 12
            var channels = 1
            var sampleRate = 22050
            var bitsPerSample = 16
            var dataOffset = -1
            var dataSize = 0

            while (pos + 8 <= bytes.size) {
                val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
                val chunkSize = ByteBuffer.wrap(bytes, pos + 4, 4)
                    .order(ByteOrder.LITTLE_ENDIAN).int
                if (chunkSize < 0) break
                val chunkDataStart = pos + 8
                if (chunkId == "fmt " && chunkDataStart + 16 <= bytes.size) {
                    val bb = ByteBuffer.wrap(bytes, chunkDataStart, 16).order(ByteOrder.LITTLE_ENDIAN)
                    bb.short // audioFormat
                    channels = bb.short.toInt().coerceAtLeast(1)
                    sampleRate = bb.int.coerceAtLeast(8000)
                    bb.int // byteRate
                    bb.short // blockAlign
                    bitsPerSample = bb.short.toInt()
                } else if (chunkId == "data") {
                    dataOffset = chunkDataStart
                    dataSize = minOf(chunkSize, bytes.size - chunkDataStart)
                    break
                }
                val step = chunkSize + (chunkSize and 1)
                if (step <= 0) break
                pos = chunkDataStart + step
            }

            if (dataOffset < 0 || dataSize <= 0 || bitsPerSample != 16) return ShortArray(0)
            val totalSamples = dataSize / 2
            val monoFrames = totalSamples / channels
            val monoSource = ShortArray(monoFrames)
            val pcmBuffer = ByteBuffer.wrap(bytes, dataOffset, dataSize).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until monoFrames) {
                var sum = 0
                for (c in 0 until channels) {
                    sum += pcmBuffer.short.toInt()
                }
                monoSource[i] = (sum / channels).toShort()
            }

            if (sampleRate == 44100 || monoSource.isEmpty()) return monoSource
            val ratio = sampleRate.toDouble() / 44100.0
            val outLength = (monoSource.size / ratio).toInt().coerceAtLeast(1)
            return ShortArray(outLength) { i ->
                val srcPos = i * ratio
                val idx0 = srcPos.toInt().coerceIn(0, monoSource.lastIndex)
                val idx1 = (idx0 + 1).coerceIn(0, monoSource.lastIndex)
                val frac = srcPos - idx0
                val s0 = monoSource[idx0].toDouble()
                val s1 = monoSource[idx1].toDouble()
                (s0 + (s1 - s0) * frac).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
    }
}
