package com.example.sharesound_flutter.core.network

data class NsdDiscoveredPeer(
    val roomId: String,
    val deviceId: String,
    val host: String,
    val signalingPort: Int,
)

