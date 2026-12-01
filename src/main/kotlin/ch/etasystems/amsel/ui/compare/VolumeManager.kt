package ch.etasystems.amsel.ui.compare

import ch.etasystems.amsel.core.model.WIEDERGABE_MAX_DB
import ch.etasystems.amsel.core.model.VolumePoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

/**
 * Verwaltet zwei getrennte Lautstaerken:
 * - die Kurve aus Breakpoints (-60..0 dB): Lautstaerke fuer den Export, Teil des Projekts
 * - die Lautstaerke beim Abspielen (0..+40 dB): nur Wiedergabe, kein Einfluss auf Sonogramm,
 *   Export und Projektdatei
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
        /** Lautstaerke beim Abspielen in dB (0..+40) */
        val playbackGainDb: Float = 0f
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Absenkung auf 1-dB-Raster, nie ueber 0 dB (die Kurve ist subtraktiv). */
    private fun absenkung(gainDb: Float): Float = gainDb.roundToInt().toFloat().coerceIn(-60f, 0f)

    /**
     * Lautstaerke beim Abspielen setzen (1-dB-Raster, 0..+40 dB). Loest keine Neuberechnung
     * aus und macht das Projekt nicht ungespeichert: das Sonogramm bleibt, wie es ist.
     */
    fun setPlaybackGain(gainDb: Float) {
        val neu = gainDb.roundToInt().toFloat().coerceIn(0f, WIEDERGABE_MAX_DB)
        _state.update { it.copy(playbackGainDb = neu) }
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

    /**
     * Punkt verschieben (Index-basiert). Der Punkt bleibt zwischen seinen Nachbarn: wuerde er an
     * einem vorbeigezogen und neu sortiert, zeigten der Index beim Ziehen und die Auswahl danach
     * auf den Nachbarn, und der falsche Punkt wuerde verschoben oder geloescht.
     */
    fun moveVolumePoint(index: Int, timeSec: Float, gainDb: Float) {
        _state.update { state ->
            val points = state.volumeEnvelope.toMutableList()
            if (index in points.indices) {
                val raster = 0.025f
                var snappedTime = (timeSec / raster).roundToInt() * raster
                points.getOrNull(index - 1)?.let { snappedTime = maxOf(snappedTime, it.timeSec + raster) }
                points.getOrNull(index + 1)?.let { snappedTime = minOf(snappedTime, it.timeSec - raster) }
                points[index] = VolumePoint(snappedTime, absenkung(gainDb))
            }
            state.copy(volumeEnvelope = points)
        }
        onEnvelopeModified()
        onStateChanged()
    }

    /** Punkt loeschen. Der Modus bleibt an. */
    fun removeVolumePoint(index: Int) {
        _state.update { state ->
            val points = state.volumeEnvelope.toMutableList()
            if (index in points.indices) points.removeAt(index)
            // Die Auswahl zeigte sonst auf den naechsten Punkt
            state.copy(volumeEnvelope = points, selectedVolumeIndex = -1)
        }
        // Wie beim Setzen und Verschieben: Bild und Wiedergabe muessen die neue Kurve bekommen
        onEnvelopeModified()
        onStateChanged()
    }

    /** Zuruecksetzen: alle Punkte der Kurve (Fades) loeschen. Der Modus bleibt an. */
    fun clearVolumeEnvelope() {
        _state.update { it.copy(volumeEnvelope = emptyList(), selectedVolumeIndex = -1) }
        onEnvelopeModified()
        onStateChanged()
    }

    /** Volume-Punkt selektieren (blau). -1 = Selektion aufheben. */
    fun selectVolumePoint(index: Int) {
        _state.update { it.copy(selectedVolumeIndex = index) }
    }

    /** Kurve (Fades) ein-/ausschalten (ohne Punkte zu loeschen). */
    fun toggleVolumeEnvelope() {
        _state.update { it.copy(volumeEnvelopeActive = !it.volumeEnvelopeActive) }
        onEnvelopeModified()
        onStateChanged()
    }

    /**
     * State aus Projektdatei wiederherstellen. Aeltere Projekte konnten Punkte bis +6 dB
     * enthalten; sie werden auf 0 dB begrenzt.
     */
    fun restoreFromProject(envelope: List<VolumePoint>, active: Boolean) {
        _state.update {
            it.copy(
                volumeEnvelope = envelope.map { p -> p.copy(gainDb = p.gainDb.coerceAtMost(0f)) },
                volumeEnvelopeActive = active,
                selectedVolumeIndex = -1
            )
        }
    }

    /** Kurve zuruecksetzen (neue Aufnahme). Die Lautstaerke beim Abspielen bleibt. */
    fun reset() {
        _state.update { State(playbackGainDb = it.playbackGainDb) }
    }
}
