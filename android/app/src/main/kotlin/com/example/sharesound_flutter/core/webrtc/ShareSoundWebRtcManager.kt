package com.example.sharesound_flutter.core.webrtc

import android.content.Context
import android.util.Log
import org.webrtc.DataChannel
import org.webrtc.EglBase
import org.webrtc.audio.JavaAudioDeviceModule
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.PeerConnection.IceGatheringState
import org.webrtc.PeerConnectionFactory.InitializationOptions
import org.webrtc.PeerConnection.RTCConfiguration
import org.webrtc.PeerConnectionFactory.Options
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.VideoEncoderFactory
import org.webrtc.VideoDecoderFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ShareSoundWebRtcManager(
    private val context: Context,
) {
    private val tag = "ShareSoundWebRtcManager"

    private val peerConnectionFactory: PeerConnectionFactory
    private val eglBase: EglBase = EglBase.create()

    private val peerConnections = ConcurrentHashMap<String, PeerConnection>()

    init {
        PeerConnectionFactory.initialize(
            InitializationOptions.builder(context).createInitializationOptions(),
        )

        val audioDeviceModule = JavaAudioDeviceModule.builder(context).createAudioDeviceModule()
        val videoEncoderFactory = DefaultVideoEncoderFactory(
            eglBase.eglBaseContext,
            true,
            true,
        )
        val videoDecoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)

        peerConnectionFactory = PeerConnectionFactory.builder()
            .setOptions(Options())
            .setAudioDeviceModule(audioDeviceModule)
            .setVideoEncoderFactory(videoEncoderFactory as VideoEncoderFactory)
            .setVideoDecoderFactory(videoDecoderFactory as VideoDecoderFactory)
            .createPeerConnectionFactory()
    }

    fun createReceiverOffer(
        peerId: String,
        dataChannelLabel: String = "audio",
        onDataChannelOpen: (DataChannel) -> Unit,
        onDataChannelMessage: (DataChannel.Buffer) -> Unit,
        timeoutMs: Long = 5000,
    ): String {
        val rtcConfig = RTCConfiguration(emptyList())
        val iceCompleteLatch = CountDownLatch(1)

        val pcObserver = object : PeerConnection.Observer {
            override fun onSignalingChange(signalingState: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(iceConnectionState: PeerConnection.IceConnectionState) {}
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(newState: IceGatheringState) {
                if (newState == IceGatheringState.COMPLETE) {
                    iceCompleteLatch.countDown()
                }
            }

            override fun onIceCandidate(candidate: org.webrtc.IceCandidate) {}
            override fun onIceCandidatesRemoved(candidates: Array<out org.webrtc.IceCandidate>) {}
            override fun onAddStream(stream: org.webrtc.MediaStream) {}
            override fun onRemoveStream(stream: org.webrtc.MediaStream) {}
            override fun onDataChannel(dataChannel: DataChannel) {
                // Bên receiver sẽ tạo datachannel chủ động, nên hàm này thường không dùng.
                dataChannel.registerObserver(
                    object : DataChannel.Observer {
                        override fun onBufferedAmountChange(previousAmount: Long) {}
                        override fun onStateChange() {
                            if (dataChannel.state() == DataChannel.State.OPEN) {
                                onDataChannelOpen(dataChannel)
                            }
                        }

                        override fun onMessage(buffer: DataChannel.Buffer) {
                            onDataChannelMessage(buffer)
                        }
                    },
                )
            }

            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(
                receiver: org.webrtc.RtpReceiver,
                mediaStreams: Array<out org.webrtc.MediaStream>,
            ) {}
        }

        val peerConnection = peerConnectionFactory.createPeerConnection(rtcConfig, pcObserver)
            ?: throw IllegalStateException("Không tạo được PeerConnection cho peerId=$peerId")

        peerConnections[peerId] = peerConnection

        val dcInit = DataChannel.Init().apply {
            ordered = false
            // Tối ưu độ trễ: không retransmit.
            maxRetransmits = 0
        }

        val dataChannel = peerConnection.createDataChannel(dataChannelLabel, dcInit)
            ?: throw IllegalStateException("Không tạo được DataChannel cho peerId=$peerId")

        dataChannel.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}
                override fun onStateChange() {
                    Log.d(tag, "DataChannel state peerId=$peerId state=${dataChannel.state()}")
                    if (dataChannel.state() == DataChannel.State.OPEN) {
                        onDataChannelOpen(dataChannel)
                    }
                }

                override fun onMessage(buffer: DataChannel.Buffer) {
                    onDataChannelMessage(buffer)
                }
            },
        )

        val offerConstraints = MediaConstraints()
        val sdpObserver = object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription) {
                peerConnection.setLocalDescription(this, desc)
            }

            override fun onSetSuccess() {}
            override fun onCreateFailure(p0: String) {}
            override fun onSetFailure(p0: String) {}
        }

        peerConnection.createOffer(sdpObserver, offerConstraints)

        // Đợi ICE gathering hoàn tất để SDP chứa host candidates.
        iceCompleteLatch.await(timeoutMs, TimeUnit.MILLISECONDS)

        val local = peerConnection.localDescription
            ?: throw IllegalStateException("localDescription rỗng khi tạo offer cho peerId=$peerId")
        return local.description
    }

    fun createSenderAnswer(
        peerId: String,
        offerSdp: String,
        dataChannelLabel: String = "audio",
        onDataChannelOpen: (DataChannel) -> Unit,
        onDataChannelMessage: (DataChannel.Buffer) -> Unit,
        timeoutMs: Long = 5000,
    ): String {
        val rtcConfig = RTCConfiguration(emptyList())
        val iceCompleteLatch = CountDownLatch(1)

        val pcObserver = object : PeerConnection.Observer {
            override fun onSignalingChange(signalingState: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(iceConnectionState: PeerConnection.IceConnectionState) {}
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(newState: IceGatheringState) {
                if (newState == IceGatheringState.COMPLETE) {
                    iceCompleteLatch.countDown()
                }
            }

            override fun onIceCandidate(candidate: org.webrtc.IceCandidate) {}
            override fun onIceCandidatesRemoved(candidates: Array<out org.webrtc.IceCandidate>) {}
            override fun onAddStream(stream: org.webrtc.MediaStream) {}
            override fun onRemoveStream(stream: org.webrtc.MediaStream) {}

            override fun onDataChannel(dataChannel: DataChannel) {
                dataChannel.registerObserver(
                    object : DataChannel.Observer {
                        override fun onBufferedAmountChange(previousAmount: Long) {}
                        override fun onStateChange() {
                            Log.d(tag, "DataChannel state peerId=$peerId state=${dataChannel.state()}")
                            if (dataChannel.state() == DataChannel.State.OPEN) {
                                onDataChannelOpen(dataChannel)
                            }
                        }

                        override fun onMessage(buffer: DataChannel.Buffer) {
                            onDataChannelMessage(buffer)
                        }
                    },
                )
            }

            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(
                receiver: org.webrtc.RtpReceiver,
                mediaStreams: Array<out org.webrtc.MediaStream>,
            ) {}
        }

        val peerConnection = peerConnectionFactory.createPeerConnection(rtcConfig, pcObserver)
            ?: throw IllegalStateException("Không tạo được PeerConnection cho peerId=$peerId")
        peerConnections[peerId] = peerConnection

        val remoteOffer = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        val setRemoteLatch = CountDownLatch(1)
        peerConnection.setRemoteDescription(
            object : SdpObserver {
                override fun onCreateSuccess(p0: SessionDescription) {}
                override fun onSetSuccess() {
                    setRemoteLatch.countDown()
                }

                override fun onCreateFailure(p0: String) {}
                override fun onSetFailure(p0: String) {
                    setRemoteLatch.countDown()
                }
            },
            remoteOffer,
        )
        setRemoteLatch.await(timeoutMs, TimeUnit.MILLISECONDS)

        val answerObserver = object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription) {
                peerConnection.setLocalDescription(this, desc)
            }

            override fun onSetSuccess() {}
            override fun onCreateFailure(p0: String) {}
            override fun onSetFailure(p0: String) {}
        }

        peerConnection.createAnswer(answerObserver, MediaConstraints())

        iceCompleteLatch.await(timeoutMs, TimeUnit.MILLISECONDS)

        val local = peerConnection.localDescription
            ?: throw IllegalStateException("localDescription rỗng khi tạo answer cho peerId=$peerId")
        return local.description
    }

    fun setRemoteAnswer(peerId: String, answerSdp: String, timeoutMs: Long = 2000) {
        val peerConnection = peerConnections[peerId]
            ?: throw IllegalStateException("Không tìm thấy PeerConnection peerId=$peerId")

        val remote = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        val latch = CountDownLatch(1)

        peerConnection.setRemoteDescription(
            object : SdpObserver {
                override fun onCreateSuccess(p0: SessionDescription) {}
                override fun onSetSuccess() {
                    latch.countDown()
                }

                override fun onCreateFailure(p0: String) {}
                override fun onSetFailure(p0: String) {
                    latch.countDown()
                }
            },
            remote,
        )

        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    }
}

