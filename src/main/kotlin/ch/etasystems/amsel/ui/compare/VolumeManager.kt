package ch.etasystems.amsel.ui.compare

import ch.etasystems.amsel.core.model.GRUNDVERSTAERKUNG_MAX_DB
import ch.etasystems.amsel.core.model.VolumePoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

/**
 * Verwaltet die Lautstaerke: Grundverstaerkung (0..+40 dB, ganze Aufnahme) und die
 * Kurve aus Breakpoints, die davon absenkt (-60..0 dB).
 * Isolierter Manager ohne Abhaengigkeiten zu anderen Managern.
 */
class VolumeManager(
    private val onStateChanged: () -> Unit = {},
    private val onEnvelopeModified: () -> Unit = {}
) {

    data class State(
        val volumeEnvelope: List<VolumePoint> = emptyList(),
        val volumeEnvelopeActive: Boolean = false,
        val selectedVolumeIndex: Int = -1,
        /** Grundverstaerkung in dB (0..+40) */
        val baseGainDb: Float = 0f
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Absenkung auf 1-dB-Raster, nie ueber 0 dB (die Kurve ist subtraktiv). */
    private fun absenkung(gainDb: Float): Float = gainDb.roundToInt().toFloat().coerceIn(-60f, 0f)

    /** Grundverstaerkung setzen (1-dB-Raster, 0..+40 dB). */
    fun setBaseGain(gainDb: Float) {
        val neu = gainDb.roundToInt().toFloat().coerceIn(0f, GRUNDVERSTAERKUNG_MAX_DB)
        if (neu == _state.value.baseGainDb) return
        _state.update { it.copy(baseGainDb = neu) }
        onEnvelopeModified()
        onStateChanged()
    }

    /** Punkt hinzufuegen (automatisch nach Zeit sortiert). */
    fun addVolumePoint(timeSec: Float, gainDb: Float) {
        val snappedTime = (timeSec / 0.025f).roundToInt() * 0.025f  // 25ms Raster
        _state.update { state ->
            val points = (state.volumeEnvelope + VolumePoint(snappedTime, absenkung(gainDb)))
                .sortedBy { it.timeSec }
            state.copy(volumeEnvelope = points, volumeEnvelopeActive = true)
        }
        onEnvelopeModified()
        onStateChanged()
    }

    /** Punkt verschieben (Index-basiert). */
    fun moveVolumePoint(index: Int, timeSec: Float, gainDb: Float) {
        _state.update { state ->
            val points = state.volumeEnvelope.toMutableList()
            if (index in points.indices) {
                val snappedTime = (timeSec / 0.025f).roundToInt() * 0.025f
                points[index] = VolumePoint(snappedTime, absenkung(gainDb))
                points.sortBy { it.timeSec }
            }
            state.copy(volumeEnvelope = points)
        }
        onEnvelopeModified()
        onStateChanged()
    }

    /** Punkt loeschen. Der Modus bleibt an (die Grundverstaerkung gilt weiter). */
    fun removeVolumePoint(index: Int) {
        _state.update { state ->
            val points = state.volumeEnvelope.toMutableList()
            if (index in points.indices) points.removeAt(index)
            state.copy(volumeEnvelope = points)
        }
        // Wie beim Setzen und Verschieben: Bild und Wiedergabe muessen die neue Kurve bekommen
        onEnvelopeModified()
        onStateChanged()
    }

    /** Zuruecksetzen: alle Punkte loeschen, Grundverstaerkung auf 0 dB. Der Modus bleibt an. */
    fun clearVolumeEnvelope() {
        _state.update { it.copy(volumeEnvelope = emptyList(), selectedVolumeIndex = -1, baseGainDb = 0f) }
        onEnvelopeModified()
        onStateChanged()
    }

    /** Volume-Punkt selektieren (blau). -1 = Selektion aufheben. */
    fun selectVolumePoint(index: Int) {
        _state.update { it.copy(selectedVolumeIndex = index) }
    }

    /** Lautstaerke ein-/ausschalten (ohne Punkte oder Grundverstaerkung zu loeschen). */
    fun toggleVolumeEnvelope() {
        _state.update { it.copy(volumeEnvelopeActive = !it.volumeEnvelopeActive) }
        onEnvelopeModified()
        onStateChanged()
    }

    /**
     * State aus Projektdatei wiederherstellen. Aeltere Projekte konnten Punkte bis +6 dB
     * enthalten; sie werden auf 0 dB begrenzt.
     */
    fun restoreFromProject(envelope: List<VolumePoint>, active: Boolean, baseGainDb: Float = 0f) {
        _state.update {
            it.copy(
                volumeEnvelope = envelope.map { p -> p.copy(gainDb = p.gainDb.coerceAtMost(0f)) },
                volumeEnvelopeActive = active,
                selectedVolumeIndex = -1,
                baseGainDb = baseGainDb.coerceIn(0f, GRUNDVERSTAERKUNG_MAX_DB)
            )
        }
    }

    /** State zuruecksetzen. */
    fun reset() {
        _state.value = State()
    }
}
