package com.example.sharesound_flutter

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private val methodChannelName = "sharesound/native"
    private val eventChannelName = "sharesound/events"

    private val nativeEngine by lazy { ShareSoundNativeEngine(applicationContext) }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        val methodChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, methodChannelName)
        val eventChannel = EventChannel(flutterEngine.dartExecutor.binaryMessenger, eventChannelName)

        eventChannel.setStreamHandler(object : EventChannel.StreamHandler {
            override fun onListen(arguments: Any?, events: EventChannel.EventSink) {
                nativeEngine.setEventSink(events)
                nativeEngine.emit("Đã kết nối event channel.")
            }

            override fun onCancel(arguments: Any?) {
                nativeEngine.setEventSink(null)
            }
        })

        methodChannel.setMethodCallHandler { call, result ->
            try {
                when (call.method) {
                    "startSender" -> {
                        val roomId = call.argument<String>("roomId") ?: ""
                        val deviceId = call.argument<String>("deviceId") ?: ""
                        val sourceAssetName = call.argument<String>("sourceAssetName") ?: ""

                        nativeEngine.startSender(
                            roomId = roomId,
                            deviceId = deviceId,
                            sourceAssetName = sourceAssetName,
                        )
                        result.success(null)
                    }
                    "startReceiver" -> {
                        val roomId = call.argument<String>("roomId") ?: ""
                        val deviceId = call.argument<String>("deviceId") ?: ""

                        nativeEngine.startReceiver(
                            roomId = roomId,
                            deviceId = deviceId,
                        )
                        result.success(null)
                    }
                    "stopAll" -> {
                        nativeEngine.stopAll()
                        result.success(null)
                    }
                    else -> {
                        result.notImplemented()
                    }
                }
            } catch (t: Throwable) {
                // Luôn log lỗi ra console để tiện theo dõi và fix lỗi.
                nativeEngine.emit("Lỗi xử lý method ${call.method}: ${t.message}")
                result.error("NATIVE_ERROR", t.message, null)
            }
        }
    }
}
