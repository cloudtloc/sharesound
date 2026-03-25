package com.example.sharesound_flutter.core.network

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket

class TcpSignalingClient {
    private val tag = "TcpSignalingClient"

    fun sendOfferAndWaitAnswer(
        host: String,
        port: Int,
        offer: OfferMessage,
        timeoutMs: Int = 5000,
        onAnswer: (AnswerMessage) -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        Thread {
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                socket.soTimeout = timeoutMs

                socket.use { s ->
                    val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                    val writer = PrintWriter(s.getOutputStream(), true)

                    val offerJson = SignalingJson.encodeOffer(offer)
                    writer.println(offerJson)
                    writer.flush()

                    val line = reader.readLine() ?: throw IllegalStateException("Server trả về rỗng")
                    val answer = SignalingJson.parseAnswer(line)
                    onAnswer(answer)
                }
            } catch (t: Throwable) {
                Log.e(tag, "sendOfferAndWaitAnswer failed", t)
                onError(t)
            }
        }.start()
    }
}

