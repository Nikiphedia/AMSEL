package ch.etasystems.amsel.ui.compare

import ch.etasystems.amsel.core.model.VolumePoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Abspiel-Lautstaerke (0..+40 dB) und Export-Kurve (-60..0 dB) sind getrennt. */
class VolumeManagerTest {

    @Test
    fun `Abspiel-Lautstaerke bis 40 dB, Kurve nur absenkend`() {
        var geaendert = 0
        val m = VolumeManager(onEnvelopeModified = { geaendert++ })
        m.setPlaybackGain(55f)
        assertEquals(40f, m.state.value.playbackGainDb)
        m.setPlaybackGain(-3f)
        assertEquals(0f, m.state.value.playbackGainDb)
        m.setPlaybackGain(12.4f)
        assertEquals(12f, m.state.value.playbackGainDb)
        assertEquals(0, geaendert)                 // kein Neuberechnen des Sonogramms

        m.addVolumePoint(1f, 6f)        // ueber 0 dB gibt es nicht mehr
        m.addVolumePoint(2f, -80f)
        assertEquals(listOf(0f, -60f), m.state.value.volumeEnvelope.map { it.gainDb })

        // Letzten Punkt loeschen schaltet den Modus nicht aus
        m.removeVolumePoint(0); m.removeVolumePoint(0)
        assertTrue(m.state.value.volumeEnvelopeActive)
        assertEquals(12f, m.state.value.playbackGainDb)

        // Kurve loeschen und neue Aufnahme lassen die Abspiel-Lautstaerke stehen
        m.clearVolumeEnvelope(); m.reset()
        assertEquals(12f, m.state.value.playbackGainDb)
    }

    @Test
    fun `altes Projekt mit Punkt ueber 0 dB wird begrenzt`() {
        val m = VolumeManager()
        m.restoreFromProject(listOf(VolumePoint(0f, 6f), VolumePoint(5f, -20f)), active = true)
        assertEquals(listOf(0f, -20f), m.state.value.volumeEnvelope.map { it.gainDb })
        assertEquals(0f, m.state.value.playbackGainDb)
    }
}
