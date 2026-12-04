package ch.etasystems.amsel.core.classifier

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Fortschritt und Restzeit des Scans. */
class ScanFortschrittTest {

    private val s = 1_000_000_000L

    @Test
    fun `Anteil und Restzeit aus dem bisherigen Tempo`() {
        // 50 h Audio, nach 10 min ein Viertel gerechnet: Rest etwa 30 min
        val f = ScanFortschritt("a.wav", 50 * 3600f, 12.5f * 3600, 76, 300, 1234, startNano = 0, jetztNano = 600 * s)
        assertEquals(0.25f, f.anteil, 1e-6f)
        assertEquals(1800.0, assertNotNull(f.restSek), 1e-6)
        assertEquals("25 %  ·  noch etwa 30 min", f.kopf())
        assertEquals("Abschnitt 76/300  ·  1234 Treffer", f.details())
        assertEquals("25 %  ·  noch etwa 30 min  ·  Abschnitt 76/300  ·  1234 Treffer", f.text())
    }

    @Test
    fun `am Anfang und am Ende keine Restzeit`() {
        assertNull(ScanFortschritt("a", 1000f, 10f, 1, 10, 0, 0, 5 * s).restSek)
        assertNull(ScanFortschritt("a", 1000f, 1000f, 10, 10, 0, 0, 5 * s).restSek)
        assertEquals(0f, ScanFortschritt("a", 0f, 0f, 1, 1, 0, 0).anteil)
        assertEquals("Ergebnisse übernehmen...  ·  7 Treffer", ScanFortschritt("a", 1f, 1f, 1, 1, 7, 0, nachbearbeitung = true).text())
    }

    @Test
    fun `beim Scan aller Dateien steht die Datei vorne`() {
        val f = ScanFortschritt("b.wav", 100f, 50f, 2, 4, 9, 0, dateiNr = 2, dateien = 5)
        assertEquals("Datei 2/5  ·  Abschnitt 2/4  ·  9 Treffer", f.details())
        // eine einzelne Datei: keine Dateinummer
        assertEquals("Abschnitt 2/4  ·  9 Treffer", f.copy(dateiNr = 1, dateien = 1).details())
    }

    @Test
    fun `Dauer in Worten`() {
        assertEquals("1 s", ScanFortschritt.dauerText(0.2))
        assertEquals("45 s", ScanFortschritt.dauerText(45.0))
        assertEquals("4 min", ScanFortschritt.dauerText(250.0))
        assertEquals("2 h", ScanFortschritt.dauerText(7200.0))
        assertEquals("1 h 20 min", ScanFortschritt.dauerText(4800.0))
    }
}
