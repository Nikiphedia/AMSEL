package ch.etasystems.amsel.core.classifier

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ein Scan ersetzt nur offene Erkennungen desselben Modells in derselben Datei. */
class ScanHerkunftTest {

    private fun erkennung(
        id: String, datei: String, modell: String, start: Float = 0f,
        verified: Boolean = false, rejected: Boolean = false, zusatz: Map<String, String> = emptyMap(),
        art: String = "Parus major"
    ) = Annotation(
        id = id, audioFileId = datei, label = "$art (80%)", isBirdNetDetection = true,
        startTimeSec = start, endTimeSec = start + 3f, lowFreqHz = 0f, highFreqHz = 1f,
        candidates = listOf(SpeciesCandidate(art, art, 0.8f, verified = verified, rejected = rejected, modell = modell)),
        zusatz = zusatz
    )

    @Test
    fun `ersetzt nur gleiches Modell, gleiche Datei, offen`() {
        val v3 = "birdnet-v3"
        assertTrue(ScanHerkunft.ersetzbar(erkennung("1", "a", v3), "a", "a", v3, auchOhneModell = false))
        assertFalse(ScanHerkunft.ersetzbar(erkennung("2", "b", v3), "a", "a", v3, false))              // andere Datei
        assertFalse(ScanHerkunft.ersetzbar(erkennung("3", "a", "perch-v2"), "a", "a", v3, false))      // anderes Modell
        assertFalse(ScanHerkunft.ersetzbar(erkennung("4", "a", v3, verified = true), "a", "a", v3, false))
        assertFalse(ScanHerkunft.ersetzbar(erkennung("5", "a", v3, rejected = true), "a", "a", v3, false))
        // PIROL-Import ohne Modellangabe bleibt, auch mit "aeltere ersetzen"
        assertFalse(ScanHerkunft.ersetzbar(erkennung("6", "a", "", zusatz = mapOf("Lat" to "1")), "a", "a", v3, true))
        // Aelterer AMSEL-Scan ohne Modellangabe: nur auf Wunsch
        assertFalse(ScanHerkunft.ersetzbar(erkennung("7", "a", ""), "a", "a", v3, false))
        assertTrue(ScanHerkunft.ersetzbar(erkennung("7", "a", ""), "a", "a", v3, true))
        // Datei-ID leer (aelteres Projekt mit einer Datei) gilt als aktive Datei
        assertTrue(ScanHerkunft.ersetzbar(erkennung("8", "", v3), "a", "a", v3, false))
    }

    @Test
    fun `kein Doppel an einer schon bestaetigten Stelle`() {
        val v3 = "birdnet-v3"
        val behalten = listOf(erkennung("alt", "a", v3, start = 10f, verified = true))
        val neu = listOf(
            erkennung("n1", "a", v3, start = 11f),                       // gleiche Art, ueberlappt -> weg
            erkennung("n2", "a", v3, start = 11f, art = "Turdus merula"), // andere Art -> bleibt
            erkennung("n3", "a", v3, start = 20f)                         // andere Stelle -> bleibt
        )
        assertEquals(listOf("n2", "n3"), ScanHerkunft.ohneDoppelte(neu, behalten, "a", "a", v3).map { it.id })
    }

    @Test
    fun `vorhandene Scans nach Herkunft`() {
        val liste = listOf(
            erkennung("1", "a", "birdnet-v3", verified = true),
            erkennung("2", "a", "birdnet-v3"),
            erkennung("3", "a", "perch-v2", rejected = true),
            erkennung("4", "a", "", zusatz = mapOf("Lat" to "1")),
            erkennung("5", "a", ""),
            erkennung("6", "b", "birdnet-v3")                              // andere Datei
        )
        val v = ScanHerkunft.vorhanden(liste, "a", "a").associateBy { it.bezeichnung }
        assertEquals(setOf("BirdNET V3.0", "Perch 2.0", "Import aus Tabelle", "Aelterer Scan (Modell nicht vermerkt)"), v.keys)
        assertEquals(2, v.getValue("BirdNET V3.0").anzahl)
        assertEquals(1, v.getValue("BirdNET V3.0").bestaetigt)
        assertEquals(1, v.getValue("Perch 2.0").abgelehnt)
        assertTrue(v.getValue("Aelterer Scan (Modell nicht vermerkt)").aelterScan)
        assertEquals("perch-v2", ScanHerkunft.artFuerDatei("perch_v2.onnx"))
    }
}
