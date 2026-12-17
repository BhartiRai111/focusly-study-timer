package app.focusly

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

enum class RoomStatus { OFF, CONNECTING, IN }

data class RoomMember(val id: String, val name: String, val phase: String, val endAt: Long, val subject: String)

data class RoomUi(
    val status: RoomStatus = RoomStatus.OFF,
    val members: List<RoomMember> = emptyList(),
    val roomCode: String = "",
    val myId: String = "",
    val error: String = "",
    /** serverNow - clientNow, so countdowns match even if the phone clock is off. */
    val offsetMs: Long = 0,
)

/** Talks to the Focusly rooms server (see /server). Protocol is identical to the web client. */
object RoomClient {
    val ui = MutableStateFlow(RoomUi())

    private val http = OkHttpClient()
    private var socket: WebSocket? = null
    private var generation = 0
    private var last = Triple("idle", 0, "")

    private val errors = mapOf(
        "bad_room" to "Room code must be 3-12 letters or digits.",
        "bad_name" to "Please enter your name.",
        "room_full" to "This room is full (max 20).",
    )

    @Synchronized
    fun join(url: String, room: String, name: String) {
        socket?.close(1000, null)
        val gen = ++generation
        val request = try {
            Request.Builder().url(url.trim()).build()
        } catch (e: IllegalArgumentException) {
            socket = null
            ui.value = RoomUi(error = "Invalid server address.")
            return
        }
        ui.value = RoomUi(status = RoomStatus.CONNECTING)

        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "join").put("room", room).put("name", name).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (gen == generation) handle(webSocket, text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen == generation) ui.value = RoomUi(error = "Cannot reach the rooms server.")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (gen == generation) ui.update { RoomUi(error = it.error) }
            }
        })
    }

    private fun handle(webSocket: WebSocket, text: String) {
        val m = try { JSONObject(text) } catch (e: Exception) { return }
        when (m.optString("type")) {
            "joined" -> {
                ui.update { it.copy(status = RoomStatus.IN, myId = m.getString("id"), roomCode = m.getString("room")) }
                if (last.first != "idle") webSocket.send(stateJson(last.first, last.second, last.third))
            }
            "room" -> {
                val arr = m.getJSONArray("members")
                val members = (0 until arr.length()).map {
                    val o = arr.getJSONObject(it)
                    RoomMember(o.getString("id"), o.getString("name"), o.getString("phase"), o.getLong("endAt"), o.optString("subject"))
                }
                val offset = m.getLong("serverNow") - System.currentTimeMillis()
                ui.update { it.copy(members = members, offsetMs = offset) }
            }
            "error" -> {
                val code = m.optString("error")
                if (code != "bad_json") {
                    webSocket.close(1000, null)
                    ui.value = RoomUi(error = errors[code] ?: "Something went wrong.")
                }
            }
        }
    }

    private fun stateJson(phase: String, remainingSec: Int, subject: String) =
        JSONObject().put("type", "state").put("phase", phase).put("remainingSec", remainingSec).put("subject", subject).toString()

    /** Called by [FocusService] whenever the timer phase changes. Remembered so it is sent right after joining. */
    @Synchronized
    fun sendState(phase: String, remainingSec: Int, subject: String) {
        last = Triple(phase, remainingSec, subject)
        if (ui.value.status == RoomStatus.IN) socket?.send(stateJson(phase, remainingSec, subject))
    }

    @Synchronized
    fun leave() {
        generation++
        socket?.close(1000, null)
        socket = null
        ui.value = RoomUi()
    }
}
