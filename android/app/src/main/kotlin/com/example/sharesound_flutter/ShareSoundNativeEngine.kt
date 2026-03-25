package com.example.sharesound_flutter

import android.content.Context
import android.util.Log
import org.json.JSONObject
import org.webrtc.DataChannel
import io.flutter.plugin.common.EventChannel
import com.example.sharesound_flutter.core.network.NsdRoomAdvertiser
import com.example.sharesound_flutter.core.network.NsdRoomDiscoverer
import com.example.sharesound_flutter.core.network.NsdDiscoveredPeer
import com.example.sharesound_flutter.core.network.OfferMessage
import com.example.sharesound_flutter.core.network.AnswerMessage
import com.example.sharesound_flutter.core.network.TcpSignalingClient
import com.example.sharesound_flutter.core.network.TcpSignalingServer
import com.example.sharesound_flutter.core.webrtc.ShareSoundWebRtcManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import com.example.sharesound_flutter.core.audio.WavPcmMonoReader
import com.example.sharesound_flutter.core.audio.LowLatencyPlayoutScheduler

class ShareSoundNativeEngine(
    private val context: Context,
) {
    private val tag = "ShareSoundNativeEngine"

    @Volatile
    private var eventSink: EventChannel.EventSink? = null

    private var signalingPort: Int = 0
    private val advertiser: NsdRoomAdvertiser = NsdRoomAdvertiser(context)
    private val discoverer: NsdRoomDiscoverer = NsdRoomDiscoverer(context)

    private val discoveredPeers: MutableMap<String, NsdDiscoveredPeer> = mutableMapOf()
    private val signalingClient: TcpSignalingClient = TcpSignalingClient()
    private var signalingServer: TcpSignalingServer? = null

    private val webrtcManager: ShareSoundWebRtcManager = ShareSoundWebRtcManager(context)
    private val webrtcStartedPeers: MutableSet<String> = mutableSetOf()

    @Volatile
    private var running: Boolean = false

    private val dataChannelByPeerId: MutableMap<String, DataChannel> = ConcurrentHashMap()
    private val pendingSyncT1ByPeerId: MutableMap<String, ConcurrentHashMap<Long, Long>> = ConcurrentHashMap()
    private val offsetNanosByPeerId: MutableMap<String, Long> = ConcurrentHashMap()
    private val rttNanosByPeerId: MutableMap<String, Long> = ConcurrentHashMap()

    private var sourceAssetNameForSender: String = ""
    private var audioThreadStarted: Boolean = false
    private var audioSenderThread: Thread? = null

    private val playoutSchedulerByPeerId: MutableMap<String, LowLatencyPlayoutScheduler> = ConcurrentHashMap()
    private val frameSamplesByPeerId: MutableMap<String, Int> = ConcurrentHashMap()
    private val frameDurationNsByPeerId: MutableMap<String, Long> = ConcurrentHashMap()
    private val playStartNsByPeerId: MutableMap<String, Long> = ConcurrentHashMap()
    private val sampleRateByPeerId: MutableMap<String, Int> = ConcurrentHashMap()
    private val audioFrameRxCountByPeerId: MutableMap<String, Long> = ConcurrentHashMap()

    fun setEventSink(sink: EventChannel.EventSink?) {
        eventSink = sink
    }

    fun emit(message: String) {
        Log.d(tag, message)
        val sink = eventSink
        sink?.success(message)
    }

    fun startSender(roomId: String, deviceId: String, sourceAssetName: String) {
        running = true
        sourceAssetNameForSender = sourceAssetName
        audioThreadStarted = false
        audioSenderThread = null
        emit("Khởi động Máy A (stub): roomId=$roomId deviceId=$deviceId source=$sourceAssetName")

        // Tránh lỗi EADDRINUSE: thay vì dùng port cố định, dùng port=0 để OS tự chọn port khả dụng
        // rồi quảng bá đúng port đó qua NSD.
        try {
            signalingServer?.stop()
        } catch (t: Throwable) {
            Log.e(tag, "stop previous signaling server failed", t)
            emit("Lỗi dừng signaling server cũ: ${t.message}")
        } finally {
            signalingServer = null
        }

        try {
            signalingServer = TcpSignalingServer(
                port = 0,
                onOfferReceived = { offer, respond ->
                    emit("Nhận offer từ deviceId=${offer.fromDeviceId}, tạo answer WebRTC...")
                    val answerSdp = webrtcManager.createSenderAnswer(
                        peerId = offer.fromDeviceId,
                        offerSdp = offer.sdp,
                        onDataChannelOpen = { dc ->
                            dataChannelByPeerId[offer.fromDeviceId] = dc
                            emit("DataChannel đã mở tại Máy A cho peerId=${offer.fromDeviceId}")
                            if (!audioThreadStarted) {
                                startAudioSender()
                            }
                        },
                        onDataChannelMessage = { buffer ->
                            handleSenderDataChannelMessage(peerId = offer.fromDeviceId, buffer = buffer)
                        },
                    )
                    val answer = AnswerMessage(
                        roomId = offer.roomId,
                        toDeviceId = offer.fromDeviceId,
                        sdp = answerSdp,
                    )
                    respond(answer)
                },
            )
            signalingServer?.start()

            val actualPort = signalingServer?.boundPort
                ?: throw IllegalStateException("Không thể lấy port signaling server sau khi bind.")
            signalingPort = actualPort

            emit("Signaling server đã chạy trên port=$signalingPort.")
            emit("Đang quảng bá NSD: serviceType=_sharesound._tcp signalingPort=$signalingPort")
            advertiser.start(roomId = roomId, deviceId = deviceId, signalingPort = signalingPort)
        } catch (t: Throwable) {
            Log.e(tag, "startSender signaling failed", t)
            emit("Lỗi signaling server: ${t.message}")

            // Dọn dẹp nếu start signaling server thất bại một phần.
            try {
                signalingServer?.stop()
            } catch (t2: Throwable) {
                Log.e(tag, "cleanup signaling server failed", t2)
                emit("Lỗi cleanup signaling server: ${t2.message}")
            } finally {
                signalingServer = null
            }
        }
    }

    fun startReceiver(roomId: String, deviceId: String) {
        running = true
        emit("Khởi động Máy B (stub): roomId=$roomId deviceId=$deviceId")
        emit("Đang quét NSD: roomId=$roomId")
        discoveredPeers.clear()
        webrtcStartedPeers.clear()
        try {
            discoverer.start(expectedRoomId = roomId) { peer ->
                // Với MVP: chỉ log và thông báo rằng đã tìm thấy Máy A.
                discoveredPeers[peer.deviceId] = peer
                emit("Đã tìm thấy Máy A: host=${peer.host} port=${peer.signalingPort} deviceId=${peer.deviceId} roomId=${peer.roomId}")

                if (webrtcStartedPeers.contains(peer.deviceId)) return@start
                webrtcStartedPeers.add(peer.deviceId)

                Thread {
                    try {
                        emit("Tạo PeerConnection/DataChannel tới peerId=${peer.deviceId}...")
                        val offerSdp = webrtcManager.createReceiverOffer(
                            peerId = peer.deviceId,
                            onDataChannelOpen = { dc ->
                                emit("DataChannel đã mở tại Máy B cho peerId=${peer.deviceId}")
                                dataChannelByPeerId[peer.deviceId] = dc
                                startClockSyncForPeer(
                                    peerId = peer.deviceId,
                                )
                            },
                            onDataChannelMessage = { buffer ->
                                handleReceiverDataChannelMessage(
                                    peerId = peer.deviceId,
                                    buffer = buffer,
                                )
                            },
                        )

                        sendOfferToPeer(
                            peer = peer,
                            roomId = roomId,
                            fromDeviceId = deviceId,
                            offerSdp = offerSdp,
                            onAnswer = { answerSdp ->
                                emit("Nhận answer WebRTC từ peerId=${peer.deviceId}...")
                                try {
                                    webrtcManager.setRemoteAnswer(
                                        peerId = peer.deviceId,
                                        answerSdp = answerSdp,
                                    )
                                    emit("Thiết lập remote answer xong peerId=${peer.deviceId}")
                                } catch (t: Throwable) {
                                    Log.e(tag, "setRemoteAnswer failed", t)
                                    emit("Lỗi setRemoteAnswer: ${t.message}")
                                }
                            },
                            onError = { t ->
                                Log.e(tag, "exchangeOffer failed", t)
                                emit("Lỗi exchangeOffer: ${t.message}")
                            },
                        )
                    } catch (t: Throwable) {
                        Log.e(tag, "createReceiverOffer failed", t)
                        emit("Lỗi createReceiverOffer: ${t.message}")
                    }
                }.start()
            }
        } catch (t: Throwable) {
            Log.e(tag, "startReceiver NSD failed", t)
            emit("Lỗi NSD quét: ${t.message}")
        }
    }

    fun stopAll() {
        emit("Dừng tất cả (stub).")
        running = false
        webrtcStartedPeers.clear()
        audioThreadStarted = false
        audioSenderThread?.interrupt()
        audioSenderThread = null
        try {
            advertiser.stop()
        } catch (t: Throwable) {
            Log.e(tag, "stop advertiser failed", t)
            emit("Lỗi dừng advertiser: ${t.message}")
        }
        try {
            discoverer.stop()
        } catch (t: Throwable) {
            Log.e(tag, "stop discoverer failed", t)
            emit("Lỗi dừng discoverer: ${t.message}")
        }
        try {
            signalingServer?.stop()
            signalingServer = null
        } catch (t: Throwable) {
            Log.e(tag, "stop signaling server failed", t)
            emit("Lỗi dừng signaling server: ${t.message}")
        }
        discoveredPeers.clear()
        dataChannelByPeerId.clear()
        pendingSyncT1ByPeerId.clear()
        offsetNanosByPeerId.clear()
        rttNanosByPeerId.clear()
        frameSamplesByPeerId.clear()
        frameDurationNsByPeerId.clear()
        playStartNsByPeerId.clear()
        sampleRateByPeerId.clear()
        playoutSchedulerByPeerId.values.forEach { it.stop() }
        playoutSchedulerByPeerId.clear()
        // TODO: dispose WebRTC + dừng audio player.
    }

    private fun sendText(dc: DataChannel, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val buf = DataChannel.Buffer(ByteBuffer.wrap(bytes), false)
        dc.send(buf)
    }

    private fun bufferToText(buffer: DataChannel.Buffer): String {
        val bb = buffer.data
        val bytes = ByteArray(bb.remaining())
        bb.get(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun bufferToBytes(buffer: DataChannel.Buffer): ByteArray {
        val bb = buffer.data
        val bytes = ByteArray(bb.remaining())
        bb.get(bytes)
        return bytes
    }

    private fun handleSenderDataChannelMessage(peerId: String, buffer: DataChannel.Buffer) {
        val dc = dataChannelByPeerId[peerId] ?: return

        try {
            if (buffer.binary) return
            val text = bufferToText(buffer)
            val obj = JSONObject(text)
            val type = obj.optString("type", "")
            if (type != "sync_req") return

            val seq = obj.getLong("seq")
            val t1 = obj.getLong("t1")
            emit("sync_req rx peerId=$peerId seq=$seq t1=$t1")
            val t2 = System.nanoTime()
            val t3 = System.nanoTime()

            val resp = JSONObject().apply {
                put("type", "sync_resp")
                put("seq", seq)
                put("t1", t1)
                put("t2", t2)
                put("t3", t3)
            }.toString()

            sendText(dc, resp)
        } catch (t: Throwable) {
            Log.e(tag, "handleSenderDataChannelMessage failed", t)
            emit("Lỗi xử lý sync_req: ${t.message}")
        }
    }

    private fun handleReceiverDataChannelMessage(peerId: String, buffer: DataChannel.Buffer) {
        val pending = pendingSyncT1ByPeerId[peerId]
        try {
            if (buffer.binary) {
                val frameSamples = frameSamplesByPeerId[peerId] ?: return
                val expectedSize = 16 + frameSamples * 2
                val bytes = bufferToBytes(buffer)
                if (bytes.size != expectedSize) return

                val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val seq = bb.long
                val tsNs = bb.long
                val pcmBytes = ByteArray(frameSamples * 2)
                bb.get(pcmBytes)

                playoutSchedulerByPeerId[peerId]?.putFrame(seq = seq, pcmBytes = pcmBytes)

                val rxCount = (audioFrameRxCountByPeerId[peerId] ?: 0L) + 1L
                audioFrameRxCountByPeerId[peerId] = rxCount
                if (rxCount % 50L == 0L) {
                    emit("audio_frame rx peerId=$peerId seq=$seq tsNs=$tsNs rxCount=$rxCount")
                }
                return
            }

            val text = bufferToText(buffer)
            val obj = JSONObject(text)
            val type = obj.optString("type", "")

            when (type) {
                "sync_resp" -> {
                    val seq = obj.getLong("seq")
                    val t2 = obj.getLong("t2")
                    val t3 = obj.getLong("t3")
                    val t4 = System.nanoTime()

                    val t1 = pending?.remove(seq) ?: return
                    val offset = ((t2 - t1) + (t3 - t4)) / 2
                    val rtt = t4 - t1

                    offsetNanosByPeerId[peerId] = offset
                    rttNanosByPeerId[peerId] = rtt

                    val offsetMs = offset / 1_000_000.0
                    val rttMs = rtt / 1_000_000.0
                    emit("ClockSync peerId=$peerId seq=$seq offsetMs=$offsetMs rttMs=$rttMs")
                }

                "audio_start" -> {
                    val playStartNs = obj.getLong("playStartNs")
                    val sr = obj.getInt("sampleRate")
                    val frameSamples = obj.getInt("frameSamples")
                    val frameDurationNs = obj.getLong("frameDurationNs")

                    playStartNsByPeerId[peerId] = playStartNs
                    sampleRateByPeerId[peerId] = sr
                    frameSamplesByPeerId[peerId] = frameSamples
                    frameDurationNsByPeerId[peerId] = frameDurationNs

                    if (!playoutSchedulerByPeerId.containsKey(peerId)) {
                        val rtt = rttNanosByPeerId[peerId] ?: 0L
                        val playoutDelayNs = ((rtt / 4).coerceIn(20_000_000L, 80_000_000L))

                        val scheduler = LowLatencyPlayoutScheduler(
                            peerId = peerId,
                            sampleRate = sr,
                            frameSamples = frameSamples,
                            frameDurationNs = frameDurationNs,
                            playStartNs = playStartNs,
                            getOffsetNanos = { offsetNanosByPeerId[peerId] ?: 0L },
                            playoutDelayNs = playoutDelayNs,
                            onUnderflow = { cnt ->
                                emit("Underflow peerId=$peerId underflowCount=$cnt")
                            },
                            onDrop = { cnt ->
                                emit("Drop(peerId=$peerId) dropCount=$cnt")
                            },
                        )
                        playoutSchedulerByPeerId[peerId] = scheduler
                        scheduler.start()
                        emit("AudioStart peerId=$peerId playStartNs=$playStartNs sr=$sr frameSamples=$frameSamples frameDurationNs=$frameDurationNs playoutDelayNs=$playoutDelayNs")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e(tag, "handleReceiverDataChannelMessage failed", t)
            emit("Lỗi xử lý sync_resp: ${t.message}")
        }
    }

    private fun startClockSyncForPeer(peerId: String) {
        val dc = dataChannelByPeerId[peerId] ?: return

        val pending = pendingSyncT1ByPeerId.getOrPut(peerId) { ConcurrentHashMap<Long, Long>() }
        val thread = Thread {
            var seq = 0L
            val intervalMs = 1000L

            while (running && dc.state() == DataChannel.State.OPEN) {
                try {
                    seq++
                    val t1 = System.nanoTime()
                    pending[seq] = t1
                    emit("sync_req tx peerId=$peerId seq=$seq t1=$t1")

                    val req = JSONObject().apply {
                        put("type", "sync_req")
                        put("seq", seq)
                        put("t1", t1)
                    }.toString()
                    sendText(dc, req)
                } catch (t: Throwable) {
                    Log.e(tag, "clock sync send failed peerId=$peerId", t)
                    emit("Lỗi gửi sync_req: ${t.message}")
                }

                Thread.sleep(intervalMs)
            }
        }
        thread.start()
    }

    private fun startAudioSender() {
        audioThreadStarted = true
        val assetName = sourceAssetNameForSender

        val thread = Thread {
            try {
                emit("Đọc WAV từ assets: $assetName ...")
                val wav = WavPcmMonoReader.readMono16FromAsset(context, assetName)
                val sampleRate = wav.sampleRate
                val frameDurationNs = 20_000_000L
                val frameDurationMs = 20L
                val frameSamples = sampleRate / 50
                if (frameSamples <= 0) throw IllegalArgumentException("sampleRate không phù hợp: $sampleRate")

                val totalFrames = wav.samples.size / frameSamples
                emit("Audio WAV OK: sampleRate=$sampleRate frameSamples=$frameSamples totalFrames=$totalFrames")

                val playStartNs = System.nanoTime() + 500_000_000L
                emit("Gửi audio_start playStartNs=$playStartNs")

                // Gửi audio_start cho các peer đang có DataChannel mở.
                val startJson = JSONObject().apply {
                    put("type", "audio_start")
                    put("playStartNs", playStartNs)
                    put("sampleRate", sampleRate)
                    put("frameSamples", frameSamples)
                    put("frameDurationNs", frameDurationNs)
                }.toString()

                dataChannelByPeerId.values.forEach { dc ->
                    sendText(dc, startJson)
                }

                for (seq in 0 until totalFrames) {
                    if (!running) break
                    val tsNs = playStartNs + seq * frameDurationNs
                    val pcmOffset = seq * frameSamples

                    // Payload: [seq(8)][tsNs(8)][pcm16le(frameSamples)]
                    val payloadSize = 16 + frameSamples * 2
                    val bb = ByteBuffer.allocate(payloadSize).order(ByteOrder.LITTLE_ENDIAN)
                    bb.putLong(seq.toLong())
                    bb.putLong(tsNs)
                    for (i in 0 until frameSamples) {
                        bb.putShort(wav.samples[pcmOffset + i])
                    }

                    val frameBuffer = DataChannel.Buffer(bb, true)
                    val snapshotChannels = dataChannelByPeerId.values.toList()
                    snapshotChannels.forEach { dc ->
                        try {
                            dc.send(frameBuffer)
                        } catch (t: Throwable) {
                            Log.e(tag, "send audio frame failed peerId? seq=$seq", t)
                        }
                    }

                    if (seq % 50 == 0) {
                        emit("audio_frame tx seq=$seq tsNs=$tsNs sentToPeers=${snapshotChannels.size} totalFrames=$totalFrames")
                    }
                    Thread.sleep(frameDurationMs)
                }

                emit("Hoàn tất gửi audio frames.")
            } catch (t: Throwable) {
                Log.e(tag, "startAudioSender failed", t)
                emit("Lỗi startAudioSender: ${t.message}")
            }
        }

        audioSenderThread = thread
        thread.start()
    }

    /**
     * Dùng cho to-do webrtc-datachannel: gửi offer (SDP) tới Máy A và đợi nhận answer.
     * MVP hiện tại trả answer rỗng từ server, nên chưa gọi trong UI.
     */
    fun sendOfferToPeer(
        peer: NsdDiscoveredPeer,
        roomId: String,
        fromDeviceId: String,
        offerSdp: String,
        onAnswer: (String) -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        val offer = OfferMessage(
            roomId = roomId,
            fromDeviceId = fromDeviceId,
            sdp = offerSdp,
        )

        signalingClient.sendOfferAndWaitAnswer(
            host = peer.host,
            port = peer.signalingPort,
            offer = offer,
            onAnswer = { answer -> onAnswer(answer.sdp) },
            onError = onError,
        )
    }
}

