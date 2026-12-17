package app.focusly

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class Phase { IDLE, FOCUS, BREAK }

data class FocusUi(
    val phase: Phase = Phase.IDLE,
    val remainingSec: Int = 0,
    val totalSec: Int = 0,
    val subject: String = "",
    /** Bumped every time a session is saved so screens know to reload history. */
    val sessionsVersion: Int = 0,
)

/** In-memory view of the running timer, written by [FocusService] and read by the UI. */
object FocusState {
    val ui = MutableStateFlow(FocusUi())
    fun update(block: (FocusUi) -> FocusUi) = ui.update(block)
    fun sessionSaved() = ui.update { it.copy(sessionsVersion = it.sessionsVersion + 1) }
}
