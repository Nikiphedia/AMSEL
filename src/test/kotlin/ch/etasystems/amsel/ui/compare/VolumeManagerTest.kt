package ch.etasystems.amsel.ui.compare

import ch.etasystems.amsel.core.model.VolumePoint
import ch.etasystems.amsel.core.model.verstaerkungDb
import ch.etasystems.amsel.core.model.verstaerkungLinear
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Grundverstaerkung (0..+40 dB) hebt an, die Kurve senkt davon ab (-60..0 dB). */
class VolumeManagerTest {

    @Test
    fun `Grundverstaerkung bis 40 dB, Kurve nur absenkend`() {
        var geaendert = 0
        val m = VolumeManager(onEnvelopeModified = { geaendert++ })
        m.setBaseGain(55f)
        assertEquals(40f, m.state.value.baseGainDb)
        m.setBaseGain(-3f)
        assertEquals(0f, m.state.value.baseGainDb)
        m.setBaseGain(12.4f)
        assertEquals(12f, m.state.value.baseGainDb)
        assertEquals(3, geaendert)

        m.addVolumePoint(1f, 6f)        // ueber 0 dB gibt es nicht mehr
        m.addVolumePoint(2f, -80f)
        assertEquals(listOf(0f, -60f), m.state.value.volumeEnvelope.map { it.gainDb })

        // Letzten Punkt loeschen schaltet den Modus nicht aus: die Grundverstaerkung gilt weiter
        m.removeVolumePoint(0); m.removeVolumePoint(0)
        assertTrue(m.state.value.volumeEnvelopeActive)
        assertEquals(12f, m.state.value.baseGainDb)

        m.clearVolumeEnvelope()
        assertEquals(0f, m.state.value.baseGainDb)
    }

    @Test
    fun `altes Projekt mit Punkt ueber 0 dB wird begrenzt`() {
        val m = VolumeManager()
        m.restoreFromProject(listOf(VolumePoint(0f, 6f), VolumePoint(5f, -20f)), active = true)
        assertEquals(listOf(0f, -20f), m.state.value.volumeEnvelope.map { it.gainDb })
        assertEquals(0f, m.state.value.baseGainDb)
    }

    @Test
    fun `Verstaerkung ist Grundverstaerkung plus Absenkung`() {
        val kurve = listOf(VolumePoint(0f, 0f), VolumePoint(10f, -20f), VolumePoint(20f, -60f))
        assertEquals(30f, kurve.verstaerkungDb(0f, 30f))
        assertEquals(20f, kurve.verstaerkungDb(5f, 30f), 0.001f)
        assertEquals(10f, kurve.verstaerkungDb(10f, 30f))
        assertEquals(10f, kurve.verstaerkungLinear(0f, 20f), 0.001f)
        assertEquals(0f, kurve.verstaerkungLinear(20f, 40f))               // ganz unten = Stille
        assertEquals(100f, emptyList<VolumePoint>().verstaerkungLinear(3f, 40f), 0.01f)
    }
}
