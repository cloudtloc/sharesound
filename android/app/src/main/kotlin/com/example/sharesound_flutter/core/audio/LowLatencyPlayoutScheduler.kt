package com.example.sharesound_flutter.core.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

class LowLatencyPlayoutScheduler(
    private val peerId: String,
    private val sampleRate: Int,
    private val frameSamples: Int,
    private val frameDurationNs: Long,
    private val playStartNs: Long,
    private val getOffsetNanos: () -> Long,
    private val playoutDelayNs: Long,
    private val onUnderflow: (Long) -> Unit = {},
    private val onDrop: (Long) -> Unit = {},
) {
    private val tag = "LowLatencyPlayout"

    private val framesBySeq = ConcurrentHashMap<Long, ByteArray>()
    private val pcmBytesPerFrame = frameSamples * 2
    private val silenceBytes: ByteArray = ByteArray(pcmBytesPerFrame)

    @Volatile
    private var running: Boolean = false

    private var nextSeq: Long = 0L
    private var audioTrack: AudioTrack? = null
    private var thread: Thread? = null
    private var playedCount: Long = 0L
    private var underflowCount: Long = 0L
    private var dropCount: Long = 0L

    private fun createAudioTrack(): AudioTrack {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )

        val bufferSize = max(minBuffer, pcmBytesPerFrame * 2)

        return AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferSize)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
    }

    fun start() {
        if (running) return
        running = true
        audioTrack = createAudioTrack()
        audioTrack?.play()
        thread = Thread {
            Log.d(tag, "Playout started peerId=$peerId sampleRate=$sampleRate frameSamples=$frameSamples")

            while (running) {
                val offset = getOffsetNanos()
                val expectedTsNs = playStartNs + nextSeq * frameDurationNs
                val targetLocalTimeNs = expectedTsNs - offset + playoutDelayNs

                val nowNs = System.nanoTime()
                val delta = targetLocalTimeNs - nowNs

                if (delta <= 0) {
                    val frameBytes = framesBySeq.remove(nextSeq) ?: silenceBytes
                    if (frameBytes === silenceBytes) {
                        underflowCount++
                        if (underflowCount % 50L == 0L) {
                            onUnderflow(underflowCount)
                        }
                    }
                    writeFrame(frameBytes)
                    nextSeq++
                    playedCount++
                } else {
                    val sleepMs = min(5L, (delta / 1_000_000L).coerceAtLeast(0L))
                    if (sleepMs > 0) Thread.sleep(sleepMs)
                }
            }
        }
        thread?.start()
    }

    private fun writeFrame(bytes: ByteArray) {
        val track = audioTrack ?: return
        try {
            track.write(bytes, 0, bytes.size, AudioTrack.WRITE_BLOCKING)
        } catch (t: Throwable) {
            Log.e(tag, "writeFrame failed", t)
        }
    }

    fun putFrame(seq: Long, pcmBytes: ByteArray) {
        if (!running) return
        if (pcmBytes.size != pcmBytesPerFrame) return
        framesBySeq[seq] = pcmBytes
        // Jitter buffer quá lớn có thể tăng trễ; MVP giới hạn đơn giản bằng cách xóa bớt.
        if (framesBySeq.size > 200) {
            val toDrop = framesBySeq.size - 200
            framesBySeq.entries
                .sortedBy { it.key }
                .take(toDrop)
                .forEach {
                    if (framesBySeq.remove(it.key) != null) {
                        dropCount++
                        if (dropCount % 200L == 0L) {
                            onDrop(dropCount)
                        }
                    }
                }
        }
    }

    fun stop() {
        running = false
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Throwable) {
        } finally {
            audioTrack = null
        }
        thread?.interrupt()
        thread = null
        framesBySeq.clear()
        underflowCount = 0L
        dropCount = 0L
        playedCount = 0L
    }
}

