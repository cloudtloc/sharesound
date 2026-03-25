package com.example.sharesound_flutter.core.network

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

class TcpSignalingServer(
    private val port: Int,
    private val onOfferReceived: (OfferMessage, (AnswerMessage) -> Unit) -> Unit,
) {
    private val tag = "TcpSignalingServer"

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    var boundPort: Int? = null
        private set

    private val executor = Executors.newCachedThreadPool()
    private var acceptThread: Thread? = null

    fun start() {
        if (serverSocket != null) return

        serverSocket = ServerSocket(port)
        boundPort = serverSocket?.localPort
        Log.d(tag, "Signaling server listening on port=$boundPort")

        acceptThread = Thread {
            while (!Thread.currentThread().isInterrupted) {
                try {
                    val socket = serverSocket?.accept() ?: break
                    executor.execute { handleClient(socket) }
                } catch (t: Throwable) {
                    if (serverSocket == null) break
                    Log.e(tag, "Accept failed", t)
                }
            }
        }.also { it.start() }
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            val writer = PrintWriter(s.getOutputStream(), true)

            try {
                val line = reader.readLine() ?: return
                val offer = SignalingJson.parseOffer(line)

                onOfferReceived(offer) { answer ->
                    val json = SignalingJson.encodeAnswer(answer)
                    writer.println(json)
                    writer.flush()
                }
            } catch (t: Throwable) {
                Log.e(tag, "handleClient failed", t)
            }
        }
    }

    fun stop() {
        try {
            serverSocket?.close()
        } catch (t: Throwable) {
            Log.e(tag, "stop failed", t)
        } finally {
            serverSocket = null
            boundPort = null
            acceptThread?.interrupt()
            acceptThread = null
        }
    }
}

