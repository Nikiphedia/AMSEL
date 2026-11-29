package ch.etasystems.amsel.core.export

import ch.etasystems.amsel.data.SpeciesRegistry
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Sitta-Klassifizierungstabelle (z.B. Perch): Konfidenz in Prozent. Synthetische Zeilen. */
class SittaKlassifizierungTest {

    @BeforeTest
    fun artenliste() {
        SpeciesRegistry.initialize(Files.createTempDirectory("amsel-test").toFile())
    }

    @Test
    fun `Confidence in Prozent wird zur Konfidenz`() {
        val kopf = listOf(
            "Selection", "View", "Channel", "Begin Time (s)", "End Time (s)", "Low Freq (Hz)", "High Freq (Hz)",
            "Begin File", "File Offset (s)", "Species", "Common Name", "Confidence (%)", "Classifier"
        )
        val zeile = listOf("1", "Spectrogram 1", "1", "12.0", "15.0", "500", "4000",
            "20261019T060632Z-401005.wav", "12.0", "Corvus corone", "Rabenkraehe", "62.5", "perch-v2")
        val datei = Files.createTempFile("klassifizierung", ".txt").toFile().apply { deleteOnExit() }
        datei.writeText((listOf(kopf.joinToString("\t"), zeile.joinToString("\t"))).joinToString("\n") + "\n")

        val e = RavenSelectionImporter.importiere(datei, "f1", mapOf("20261019T060632Z-401005.wav" to "f1"))
        assertEquals(1, e.annotationen.size)
        val k = e.annotationen[0].candidates.single()
        assertTrue(abs(k.confidence - 0.625f) < 1e-4f, "Konfidenz ${k.confidence}")
        assertEquals("Corvus corone", k.scientificName)
    }
}
