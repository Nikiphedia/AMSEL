package ch.etasystems.amsel.core

import ch.etasystems.amsel.core.audio.SliceManager
import ch.etasystems.amsel.core.export.ReportExporter
import ch.etasystems.amsel.ui.compare.VolumeManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Kleinere Befunde aus der Code-Pruefung: PDF-Zeichen, Rest-Slices, Lautstaerke-Punkte. */
class KleineKorrekturenTest {

    @Test
    fun `PDF - Zeichen ausserhalb WinAnsi werden ersetzt statt den Export abzubrechen`() {
        assertEquals("Gänsesäger — Mergus merganser", ReportExporter.winAnsi("Gänsesäger — Mergus merganser"))
        // Polnisch und Tschechisch: Grundbuchstabe; ohne Grundbuchstaben: Fragezeichen
        assertEquals("?ódz Ceská", ReportExporter.winAnsi("Łódź Česká"))
        assertEquals("a ? b", ReportExporter.winAnsi("a ≥ b"))
    }

    @Test
    fun `Slices - kein Splitter am Dateiende, auch ohne Ueberlappung`() {
        // 600 s Slices ohne Ueberlappung, Datei 0.01 s laenger als zwei Slices
        val ohne = SliceManager(1200.01f, 600f, 0f)
        assertEquals(2, ohne.sliceCount)
        assertEquals(1200.01f, ohne.slices.last().endSec)

        // Mit 5 s Ueberlappung: Rest von 10 s (5 s neu) wird angehaengt
        val mit = SliceManager(1200f, 600f, 5f)
        assertTrue(mit.slices.all { it.endSec - it.startSec >= 20f })
        assertEquals(1200f, mit.slices.last().endSec)

        // Ueberlappung so lang wie der Slice: keine Endlosschleife
        val falsch = SliceManager(100f, 30f, 30f)
        assertTrue(falsch.sliceCount in 1..4)
        assertEquals(100f, falsch.slices.last().endSec)
    }

    @Test
    fun `Lautstaerke - gezogener Punkt bleibt zwischen seinen Nachbarn`() {
        val m = VolumeManager()
        m.addVolumePoint(1f, -10f)
        m.addVolumePoint(2f, -20f)
        m.addVolumePoint(3f, -30f)
        // Punkt 0 weit ueber Punkt 1 hinaus ziehen: er bleibt Punkt 0
        m.moveVolumePoint(0, 5f, -12f)
        val punkte = m.state.value.volumeEnvelope
        assertEquals(listOf(-12f, -20f, -30f), punkte.map { it.gainDb })
        assertTrue(punkte[0].timeSec < punkte[1].timeSec)

        // Loeschen hebt die Auswahl auf
        m.selectVolumePoint(1)
        m.removeVolumePoint(1)
        assertEquals(-1, m.state.value.selectedVolumeIndex)
    }
}
