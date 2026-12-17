package app.focusly

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import kotlin.math.min

enum class RoomStatus { OFF, CONNECTING, IN, RECONNECTING }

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

private data class RoomTarget(val url: String, val room: String, val name: String, val password: String)

/**
 * Talks to the Focusly rooms server (see /server). Protocol is identical to the web client.
 * If the connection drops after we joined, it retries with exponential backoff and re-joins the same room.
 */
object RoomClient {
    val ui = MutableStateFlow(RoomUi())

    private const val MAX_ATTEMPTS = 10
    private val http = OkHttpClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var socket: WebSocket? = null
    private var generation = 0          // bumped on every join/leave/give-up so stale callbacks are ignored
    private var target: RoomTarget? = null  // null = user is not in a room
    private var everJoined = false
    private var attempt = 0
    private var retryJob: Job? = null

    // Kept as endAt so the state replayed after a reconnect has the right remaining time.
    private var lastPhase = "idle"
    private var lastEndAt = 0L
    private var lastSubject = ""

    private val errors = mapOf(
        "bad_room" to "Room code must be 3-12 letters or digits.",
        "bad_name" to "Please enter your name.",
        "room_full" to "This room is full (max 20).",
        "bad_password" to "Wrong room password.",
    )

    @Synchronized
    fun join(url: String, room: String, name: String, password: String = "") {
        retryJob?.cancel()
        socket?.close(1000, null)
        generation++
        target = RoomTarget(url.trim(), room, name, password)
        everJoined = false
        attempt = 0
        ui.value = RoomUi(status = RoomStatus.CONNECTING)
        connect(generation)
    }

    @Synchronized
    private fun connect(gen: Int) {
        if (gen != generation) return
        val t = target ?: return
        val request = try {
            Request.Builder().url(t.url).build()
        } catch (e: IllegalArgumentException) {
            giveUp("Invalid server address.")
            return
        }
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "join").put("room", t.room).put("name", t.name).put("password", t.password).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handle(gen, webSocket, text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = dropped(gen)
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = dropped(gen)
        })
    }

    @Synchronized
    private fun dropped(gen: Int) {
        if (gen != generation) return // we closed it on purpose
        socket = null
        if (target == null) return
        if (!everJoined) return giveUp("Cannot reach the rooms server.")
        if (attempt >= MAX_ATTEMPTS) return giveUp("Connection lost. Please join again.")
        val wait = min(1000L shl attempt, 15000L)
        attempt++
        ui.update { it.copy(status = RoomStatus.RECONNECTING) }
        retryJob = scope.launch {
            delay(wait)
            connect(gen)
        }
    }

    @Synchronized
    private fun giveUp(message: String) {
        generation++
        target = null
        retryJob?.cancel()
        socket?.close(1000, null)
        socket = null
        ui.value = RoomUi(error = message)
    }

    @Synchronized
    private fun handle(gen: Int, webSocket: WebSocket, text: String) {
        if (gen != generation) return
        val m = try { JSONObject(text) } catch (e: Exception) { return }
        when (m.optString("type")) {
            "joined" -> {
                everJoined = true
                attempt = 0
                ui.update { it.copy(status = RoomStatus.IN, myId = m.getString("id"), roomCode = m.getString("room"), error = "") }
                if (lastPhase != "idle") webSocket.send(stateJson())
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
                if (code != "bad_json") giveUp(errors[code] ?: "Something went wrong.")
            }
        }
    }

    private fun stateJson(): String {
        val remaining = ((lastEndAt - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)
        return JSONObject().put("type", "state").put("phase", lastPhase).put("remainingSec", remaining).put("subject", lastSubject).toString()
    }

    /** Called by [FocusService] whenever the timer phase changes. Remembered so it is replayed after (re)joining. */
    @Synchronized
    fun sendState(phase: String, remainingSec: Int, subject: String) {
        lastPhase = phase
        lastEndAt = System.currentTimeMillis() + remainingSec * 1000L
        lastSubject = subject
        if (ui.value.status == RoomStatus.IN) socket?.send(stateJson())
    }

    @Synchronized
    fun leave() {
        generation++
        target = null
        retryJob?.cancel()
        socket?.close(1000, null)
        socket = null
        ui.value = RoomUi()
    }
}
