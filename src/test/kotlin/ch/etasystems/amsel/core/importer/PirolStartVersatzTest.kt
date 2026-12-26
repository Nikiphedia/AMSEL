package ch.etasystems.amsel.core.importer

import ch.etasystems.amsel.core.export.RavenSelectionImporter
import ch.etasystems.amsel.data.SpeciesRegistry
import java.io.File
import java.nio.file.Files
import java.time.OffsetDateTime
import kotlin.math.abs
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Korrektur der Uhrzeit fuer PIROL-Sessions vor 0.2.1 (Info PIROL 2026-12-07): dort war `startedAt`
 * der Startdruck, die Tabelle rechnet "Begin Date Time" ab da und liegt zu spaet; `timestampMs` in
 * `detections.jsonl` stimmt. Synthetische Werte nach dem Muster der Beispiel-Session vom 28.11.
 * (Versatz 1.928 s, Tabelle bis 0.1.4 mit abgerundeten Sekunden), keine echte Session.
 */
class PirolStartVersatzTest {

    private val kopf = listOf(
        "Selection", "View", "Channel", "Begin File", "Begin Time (s)", "End Time (s)",
        "Low Freq (Hz)", "High Freq (Hz)", "Begin Date Time", "Species", "Common Name", "Confidence",
        "Lat", "Lon", "Status", "Corrected Species", "Cluster", "Windows"
    )

    /** Startdruck (startedAt alt) und tatsaechliches erstes Sample */
    private val startdruck = OffsetDateTime.parse("2026-11-28T15:46:43.276148+01:00")
    private val erstesSample = OffsetDateTime.parse("2026-11-28T15:46:41.348148+01:00")

    @BeforeTest
    fun artenliste() {
        SpeciesRegistry.initialize(Files.createTempDirectory("amsel-test").toFile())
    }

    private fun ordner(): File = Files.createTempDirectory("amsel-pirol-zeit").toFile().apply { deleteOnExit() }

    private fun zeile(vararg werte: Pair<String, String>): String {
        val m = mapOf("View" to "Spectrogram 1", "Channel" to "1", "Begin File" to "recording.wav",
            "Low Freq (Hz)" to "150", "High Freq (Hz)" to "12000", "Species" to "Turdus merula",
            "Confidence" to "0.800", "Windows" to "1") + werte
        return kopf.joinToString("\t") { m[it] ?: "" }
    }

    private fun detektion(id: String, fensterSec: Double, beginn: OffsetDateTime): String {
        val ms = beginn.plusNanos((fensterSec * 1e9).toLong()).toInstant().toEpochMilli()
        return """{"id":"$id","scientificName":"Turdus merula","confidence":0.8,"chunkStartSec":$fensterSec,"timestampMs":$ms}"""
    }

    private fun wanduhr(beginn: OffsetDateTime, sek: Double) = beginn.plusNanos((sek * 1e9).toLong()).toString()

    /**
     * Session mit zwei Segmenten (Segment 2 beginnt bei 3600 s): Tabelle ab [tabellenBeginn],
     * Detektionen ab dem ersten Sample.
     */
    private fun session(tabellenBeginn: OffsetDateTime): File {
        val o = ordner()
        val tabelle = File(o, "recording.selections.txt")
        tabelle.writeText((listOf(kopf.joinToString("\t")) + listOf(
            // Tabelle bis 0.1.4: 31.5 s -> Wanduhr +31 s (abgerundet)
            zeile("Begin Time (s)" to "31.500", "End Time (s)" to "36.000", "Cluster" to "a",
                "Begin Date Time" to wanduhr(tabellenBeginn, 31.0)),
            zeile("Begin Time (s)" to "87.000", "End Time (s)" to "91.500", "Cluster" to "b",
                "Begin Date Time" to wanduhr(tabellenBeginn, 87.0)),
            // Segment 2: Zeit in der Datei 10 s, auf der Session-Achse 3610 s
            zeile("Begin File" to "recording-002.wav", "Begin Time (s)" to "10.000", "End Time (s)" to "13.000",
                "Cluster" to "c", "Begin Date Time" to wanduhr(tabellenBeginn, 3610.0)),
            // Manueller Eintrag: Erfassungszeit, bleibt
            zeile("Begin Time (s)" to "0", "End Time (s)" to "0", "Species" to "Cinclus cinclus", "Confidence" to "1.000",
                "Status" to "CONFIRMED", "Begin Date Time" to "2026-11-28T15:50:00+01:00")
        )).joinToString("\n"))
        File(o, "detections.jsonl").writeText(listOf(
            detektion("a", 31.5, erstesSample), detektion("b", 87.0, erstesSample), detektion("c", 3610.0, erstesSample)
        ).joinToString("\n"))
        return tabelle
    }

    private val dateien = mapOf("recording.wav" to "a", "recording-002.wav" to "b")

    @Test
    fun `alte Session - Versatz aus dem ersten Segment, Uhrzeit und Dateianfang korrigiert`() {
        val tabelle = session(startdruck)
        val roh = RavenSelectionImporter.importiere(tabelle, "a", dateien)
        assertEquals("15:46:43", roh.metaJeDatei.getValue("a").time)    // bisher: Startdruck
        val det = PirolDetektionen.lese(assertNotNull(PirolDetektionen.dateiZurTabelle(tabelle)))
        val versatz = assertNotNull(PirolDetektionen.startVersatz(roh.annotationen, det))
        assertTrue(abs(versatz - 1.928) < 0.002, "Versatz $versatz")

        val neu = RavenSelectionImporter.importiere(tabelle, "a", dateien, zeitVersatzSec = versatz)
        assertEquals("15:46:41", neu.metaJeDatei.getValue("a").time)    // erstes Sample
        assertEquals("16:46:41", neu.metaJeDatei.getValue("b").time)    // Segment 2: +3600 s
        val zeiten = neu.annotationen.map { OffsetDateTime.parse(it.zusatz.getValue("Begin Date Time")) }
        // Zeile auf voller Sekunde stimmt jetzt mit timestampMs ueberein
        val b = erstesSample.plusSeconds(87)
        assertTrue(abs(java.time.Duration.between(b, zeiten[1]).toMillis()) <= 2, "${zeiten[1]}")
        assertEquals(OffsetDateTime.parse("2026-11-28T15:50:00+01:00"), zeiten[3])   // manuell unveraendert
    }

    @Test
    fun `neue Session ab PIROL 0_2_1 - kein Versatz`() {
        val tabelle = session(erstesSample)
        val roh = RavenSelectionImporter.importiere(tabelle, "a", dateien)
        val det = PirolDetektionen.lese(assertNotNull(PirolDetektionen.dateiZurTabelle(tabelle)))
        assertNull(PirolDetektionen.startVersatz(roh.annotationen, det))
        assertEquals("15:46:41", roh.metaJeDatei.getValue("a").time)
    }

    @Test
    fun `ohne timestampMs oder ohne Detektionen - kein Versatz`() {
        val tabelle = session(startdruck)
        val roh = RavenSelectionImporter.importiere(tabelle, "a", dateien)
        assertNull(PirolDetektionen.startVersatz(roh.annotationen, emptyMap()))
        val ohneZeit = mapOf("b" to PirolDetektionen.Detektion("b", "Turdus merula", fensterSec = 87.0))
        assertNull(PirolDetektionen.startVersatz(roh.annotationen, ohneZeit))
    }
}
