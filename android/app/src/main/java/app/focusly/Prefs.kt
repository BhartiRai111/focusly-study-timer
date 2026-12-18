package app.focusly

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class StudySession(
    val id: String = UUID.randomUUID().toString(),
    val subject: String,
    val startedAt: Long,
    val seconds: Int,
    val completed: Boolean,
)

/** Everything is stored in SharedPreferences so the accessibility service can read it from any process state. */
class Prefs(context: Context) {
    companion object {
        const val DEFAULT_ROOMS_URL = "wss://focusly-rooms.onrender.com"
    }

    private val sp = context.applicationContext.getSharedPreferences("focusly", Context.MODE_PRIVATE)

    var blocklist: Set<String>
        get() = sp.getStringSet("blocklist", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("blocklist", v).apply()

    /** Epoch millis when the running focus phase ends; 0 when no focus phase is running. */
    var focusEndAt: Long
        get() = sp.getLong("focusEndAt", 0L)
        set(v) = sp.edit().putLong("focusEndAt", v).apply()

    var focusMin: Int
        get() = sp.getInt("focusMin", 25)
        set(v) = sp.edit().putInt("focusMin", v).apply()

    var breakMin: Int
        get() = sp.getInt("breakMin", 5)
        set(v) = sp.edit().putInt("breakMin", v).apply()

    var pomodoro: Boolean
        get() = sp.getBoolean("pomodoro", true)
        set(v) = sp.edit().putBoolean("pomodoro", v).apply()

    var subjects: List<String>
        get() = (sp.getString("subjects", null) ?: "Maths|Physics|Chemistry|Other")
            .split("|").filter { it.isNotBlank() }.ifEmpty { listOf("Other") }
        set(v) = sp.edit().putString("subjects", v.joinToString("|")).apply()

    var userName: String
        get() = sp.getString("userName", "") ?: ""
        set(v) = sp.edit().putString("userName", v).apply()

    /** Defaults to the hosted rooms server. An old saved emulator address is treated as "not set". */
    var roomsUrl: String
        get() = sp.getString("roomsUrl", null)?.takeIf { it != "ws://10.0.2.2:8080" } ?: DEFAULT_ROOMS_URL
        set(v) = sp.edit().putString("roomsUrl", v).apply()

    /** false = block the apps in [blocklist]; true = block everything except [allowlist] and essential system apps. */
    var allowMode: Boolean
        get() = sp.getBoolean("allowMode", false)
        set(v) = sp.edit().putBoolean("allowMode", v).apply()

    var allowlist: Set<String>
        get() = sp.getStringSet("allowlist", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("allowlist", v).apply()

    var blockYoutubeShorts: Boolean
        get() = sp.getBoolean("ytShorts", false)
        set(v) = sp.edit().putBoolean("ytShorts", v).apply()

    var focusSound: Boolean
        get() = sp.getBoolean("focusSound", false)
        set(v) = sp.edit().putBoolean("focusSound", v).apply()

    var alerts: Boolean
        get() = sp.getBoolean("alerts", true)
        set(v) = sp.edit().putBoolean("alerts", v).apply()

    fun isFocusActive(now: Long = System.currentTimeMillis()): Boolean = focusEndAt > now

    fun sessions(): List<StudySession> {
        val raw = sp.getString("sessions", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                StudySession(
                    id = o.getString("id"),
                    subject = o.getString("subject"),
                    startedAt = o.getLong("startedAt"),
                    seconds = o.getInt("seconds"),
                    completed = o.getBoolean("completed"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun addSession(s: StudySession) {
        val arr = JSONArray()
        (listOf(s) + sessions()).take(500).forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("subject", it.subject)
                    .put("startedAt", it.startedAt)
                    .put("seconds", it.seconds)
                    .put("completed", it.completed),
            )
        }
        sp.edit().putString("sessions", arr.toString()).apply()
    }

    fun clearSessions() = sp.edit().remove("sessions").apply()
}
