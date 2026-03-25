package com.example.sharesound_flutter.core.audio

import android.content.Context
import java.io.BufferedInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class WavPcmMono16(
    val sampleRate: Int,
    val samples: ShortArray,
)

object WavPcmMonoReader {
    fun readMono16FromAsset(context: Context, assetName: String): WavPcmMono16 {
        context.assets.open(assetName).use { input ->
            val raw = BufferedInputStream(input).readBytes()
            return parseWav(raw)
        }
    }

    private fun parseWav(raw: ByteArray): WavPcmMono16 {
        if (raw.size < 12) throw IllegalArgumentException("Dữ liệu WAV quá ngắn")

        val header = raw.copyOfRange(0, 12)
        if (String(header.copyOfRange(0, 4)).uppercase() != "RIFF") {
            throw IllegalArgumentException("Không phải định dạng RIFF")
        }
        if (String(header.copyOfRange(8, 12)).uppercase() != "WAVE") {
            throw IllegalArgumentException("Không phải định dạng WAVE")
        }

        var pos = 12

        var sampleRate: Int? = null
        var numChannels: Int? = null
        var bitsPerSample: Int? = null
        var pcmData: ByteArray? = null

        while (pos + 8 <= raw.size) {
            val chunkId = String(raw, pos, 4)
            val chunkSize = ByteBuffer.wrap(raw, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            pos += 8

            if (chunkId == "fmt ") {
                if (pos + chunkSize > raw.size) throw IllegalArgumentException("WAV fmt chunk tràn")
                val fmt = ByteBuffer.wrap(raw, pos, chunkSize).order(ByteOrder.LITTLE_ENDIAN)
                val audioFormat = fmt.short.toInt() and 0xFFFF
                if (audioFormat != 1) throw IllegalArgumentException("Chỉ hỗ trợ PCM 16-bit (format=1)")

                val channels = fmt.short.toInt() and 0xFFFF
                val sr = fmt.int
                // skip byteRate (int) and blockAlign (short)
                fmt.int
                fmt.short

                val bps = fmt.short.toInt() and 0xFFFF

                numChannels = channels
                sampleRate = sr
                bitsPerSample = bps
            } else if (chunkId == "data") {
                val end = pos + chunkSize
                if (end > raw.size) throw IllegalArgumentException("WAV data chunk tràn")
                pcmData = raw.copyOfRange(pos, end)
            }

            pos += chunkSize
        }

        val sr = sampleRate ?: throw IllegalArgumentException("Không tìm thấy sampleRate trong WAV")
        val channels = numChannels ?: throw IllegalArgumentException("Không tìm thấy số kênh trong WAV")
        val bps = bitsPerSample ?: throw IllegalArgumentException("Không tìm thấy bitsPerSample trong WAV")
        if (bps != 16) throw IllegalArgumentException("Chỉ hỗ trợ WAV 16-bit, bitsPerSample=$bps")
        val data = pcmData ?: throw IllegalArgumentException("Không tìm thấy chunk data")

        val pcmShorts = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val totalSamples = pcmShorts.remaining()
        val allShorts = ShortArray(totalSamples)
        pcmShorts.get(allShorts)

        if (channels == 1) {
            return WavPcmMono16(sampleRate = sr, samples = allShorts)
        }

        if (channels == 2) {
            val frames = allShorts.size / 2
            val mono = ShortArray(frames)
            for (i in 0 until frames) {
                val l = allShorts[i * 2].toInt()
                val r = allShorts[i * 2 + 1].toInt()
                val m = ((l + r) / 2).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                mono[i] = m.toShort()
            }
            return WavPcmMono16(sampleRate = sr, samples = mono)
        }

        throw IllegalArgumentException("Chỉ hỗ trợ WAV 1 hoặc 2 kênh, channels=$channels")
    }
}

