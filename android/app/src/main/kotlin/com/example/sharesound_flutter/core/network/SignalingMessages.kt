package com.example.sharesound_flutter.core.network

import org.json.JSONObject

data class OfferMessage(
    val roomId: String,
    val fromDeviceId: String,
    val sdp: String,
)

data class AnswerMessage(
    val roomId: String,
    val toDeviceId: String,
    val sdp: String,
)

object SignalingJson {
    fun encodeOffer(msg: OfferMessage): String {
        return JSONObject().apply {
            put("type", "offer")
            put("roomId", msg.roomId)
            put("fromDeviceId", msg.fromDeviceId)
            put("sdp", msg.sdp)
        }.toString()
    }

    fun encodeAnswer(msg: AnswerMessage): String {
        return JSONObject().apply {
            put("type", "answer")
            put("roomId", msg.roomId)
            put("toDeviceId", msg.toDeviceId)
            put("sdp", msg.sdp)
        }.toString()
    }

    fun parseOffer(jsonString: String): OfferMessage {
        val obj = JSONObject(jsonString)
        return OfferMessage(
            roomId = obj.getString("roomId"),
            fromDeviceId = obj.getString("fromDeviceId"),
            sdp = obj.getString("sdp"),
        )
    }

    fun parseAnswer(jsonString: String): AnswerMessage {
        val obj = JSONObject(jsonString)
        return AnswerMessage(
            roomId = obj.getString("roomId"),
            toDeviceId = obj.getString("toDeviceId"),
            sdp = obj.getString("sdp"),
        )
    }
}

