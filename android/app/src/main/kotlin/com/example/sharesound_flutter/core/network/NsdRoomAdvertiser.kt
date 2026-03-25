package com.example.sharesound_flutter.core.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log

class NsdRoomAdvertiser(
    private val context: Context,
    private val serviceType: String = "_sharesound._tcp",
) {
    private val tag = "NsdRoomAdvertiser"
    private val nsdManager: NsdManager =
        context.getSystemService(Context.NSD_SERVICE) as NsdManager

    private var currentServiceInfo: NsdServiceInfo? = null
    private var isRegistered: Boolean = false
    private var registrationListener: NsdManager.RegistrationListener? = null

    fun start(roomId: String, deviceId: String, signalingPort: Int) {
        val serviceName = "${roomId}_${deviceId}"
        val serviceInfo = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = serviceType
            this.port = signalingPort
            setAttribute("roomId", roomId)
            setAttribute("deviceId", deviceId)
            setAttribute("signalingPort", signalingPort.toString())
        }

        currentServiceInfo = serviceInfo
        val listener = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.e(tag, "onRegistrationFailed: errorCode=$errorCode service=${serviceInfo.serviceName}")
                isRegistered = false
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.e(tag, "onUnregistrationFailed: errorCode=$errorCode service=${serviceInfo.serviceName}")
            }

            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                Log.d(tag, "onServiceRegistered: service=${serviceInfo.serviceName} port=${serviceInfo.port}")
                isRegistered = true
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                Log.d(tag, "onServiceUnregistered: service=${serviceInfo.serviceName}")
                isRegistered = false
                currentServiceInfo = null
            }
        }
        registrationListener = listener
        nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stop() {
        if (!isRegistered) return
        val info = currentServiceInfo ?: return
        val listener = registrationListener ?: return
        try {
            nsdManager.unregisterService(listener)
        } catch (t: Throwable) {
            Log.e(tag, "stop failed", t)
        }
        currentServiceInfo = null
        isRegistered = false
        registrationListener = null
    }
}

