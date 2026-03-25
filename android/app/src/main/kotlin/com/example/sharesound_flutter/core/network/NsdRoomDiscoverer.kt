package com.example.sharesound_flutter.core.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log

class NsdRoomDiscoverer(
    private val context: Context,
    private val serviceType: String = "_sharesound._tcp",
) {
    private val tag = "NsdRoomDiscoverer"

    private val nsdManager: NsdManager =
        context.getSystemService(Context.NSD_SERVICE) as NsdManager

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var isDiscovering: Boolean = false

    fun start(expectedRoomId: String, onPeerFound: (NsdDiscoveredPeer) -> Unit) {
        if (isDiscovering) return

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                Log.d(tag, "onDiscoveryStarted: regType=$regType")
            }

            override fun onDiscoveryStopped(serviceTypeParam: String) {
                Log.d(tag, "onDiscoveryStopped: serviceType=$serviceTypeParam")
                isDiscovering = false
                discoveryListener = null
            }

            override fun onStartDiscoveryFailed(serviceTypeParam: String, errorCode: Int) {
                Log.e(tag, "onStartDiscoveryFailed: serviceType=$serviceTypeParam errorCode=$errorCode")
                isDiscovering = false
            }

            override fun onStopDiscoveryFailed(serviceTypeParam: String, errorCode: Int) {
                Log.e(tag, "onStopDiscoveryFailed: serviceType=$serviceTypeParam errorCode=$errorCode")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType != serviceType) return

                Log.d(tag, "onServiceFound: name=${serviceInfo.serviceName} type=${serviceInfo.serviceType}")

                nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(resolvedServiceInfo: NsdServiceInfo, errorCode: Int) {
                        Log.e(tag, "onResolveFailed: name=${resolvedServiceInfo.serviceName} errorCode=$errorCode")
                    }

                    override fun onServiceResolved(resolvedServiceInfo: NsdServiceInfo) {
                        val attrs = resolvedServiceInfo.attributes
                        fun attrString(key: String): String? {
                            val value: Any? = attrs?.get(key) ?: return null
                            return when (value) {
                                is ByteArray -> String(value, Charsets.UTF_8)
                                is String -> value
                                else -> value.toString()
                            }
                        }

                        val roomId = attrString("roomId")
                        val deviceId = attrString("deviceId")
                        val signalingPortStr = attrString("signalingPort")

                        if (roomId != expectedRoomId) return
                        val signalingPort = signalingPortStr?.toIntOrNull() ?: resolvedServiceInfo.port

                        val peer = NsdDiscoveredPeer(
                            roomId = roomId ?: expectedRoomId,
                            deviceId = deviceId ?: "unknown",
                            host = resolvedServiceInfo.host?.hostAddress ?: "",
                            signalingPort = signalingPort,
                        )

                        if (peer.host.isNotEmpty()) {
                            onPeerFound(peer)
                        } else {
                            Log.e(tag, "Resolved peer host empty for service=${resolvedServiceInfo.serviceName}")
                        }
                    }
                })
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                Log.d(tag, "onServiceLost: name=${serviceInfo.serviceName}")
            }
        }

        discoveryListener = listener
        nsdManager.discoverServices(
            serviceType,
            NsdManager.PROTOCOL_DNS_SD,
            listener,
        )
        isDiscovering = true
    }

    fun stop() {
        if (!isDiscovering) return
        val listener = discoveryListener ?: return
        try {
            nsdManager.stopServiceDiscovery(listener)
        } catch (t: Throwable) {
            Log.e(tag, "stopServiceDiscovery failed", t)
        } finally {
            isDiscovering = false
            discoveryListener = null
        }
    }
}

