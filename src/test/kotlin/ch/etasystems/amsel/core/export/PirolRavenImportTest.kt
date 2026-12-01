package ch.etasystems.amsel.core.export

import ch.etasystems.amsel.data.SpeciesAliases
import ch.etasystems.amsel.data.SpeciesRegistry
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Raven-Tabellen aus PIROL (Android): Position unter "Lat"/"Lon", Zeit je Zeile ab Anfang der
 * Datei aus "Begin File", Verifikationsstatus, korrigierte Art, Sprach-Memos, Zusatzspalten.
 *
 * Testdaten: nach dem Kopf und den Zeilenformen von PIROLs RavenExporter (v0.1.4) aufgebaut,
 * keine echte Session.
 */
class PirolRavenImportTest {

    private val kopf = listOf(
        "Selection", "View", "Channel", "Begin File", "Begin Time (s)", "End Time (s)",
        "Low Freq (Hz)", "High Freq (Hz)", "Begin Date Time", "Species", "Common Name", "Confidence",
        "Lat", "Lon", "Status", "Corrected Species", "Cluster", "Windows", "Memo",
        "Count", "Atlas Code", "Note", "Manual", "Session-Bemerkung"
    )

    /** Eine Zeile; nicht genannte Spalten bleiben leer. */
    private fun zeile(vararg werte: Pair<String, String>): String {
        val m = mapOf("View" to "Spectrogram 1", "Channel" to "1", "Low Freq (Hz)" to "150", "High Freq (Hz)" to "12000") + werte
        return kopf.joinToString("\t") { m[it] ?: "" }
    }

    private fun tabelle(vararg zeilen: String): File =
        File.createTempFile("pirol", ".txt").apply {
            deleteOnExit()
            writeText((listOf(kopf.joinToString("\t")) + zeilen).joinToString("\n"))
        }

    private fun erkennung(
        datei: String, begin: String, end: String, art: String, status: String,
        zeit: String = "2026-11-24T06:00:10+01:00", korrektur: String = "", memo: String = ""
    ) = zeile(
        "Begin File" to datei, "Begin Time (s)" to begin, "End Time (s)" to end,
        "Begin Date Time" to zeit, "Species" to art, "Common Name" to "x", "Confidence" to "0.800",
        "Lat" to "47.123456", "Lon" to "8.654321", "Status" to status, "Corrected Species" to korrektur,
        "Cluster" to "id-$begin", "Windows" to "2", "Memo" to memo, "Session-Bemerkung" to "Waldrand"
    )

    private fun nah(erwartet: Float, ist: Float) = assertTrue(abs(erwartet - ist) < 1e-3f, "erwartet $erwartet, ist $ist")

    @BeforeTest
    fun artenliste() {
        SpeciesRegistry.initialize(Files.createTempDirectory("amsel-test").toFile())
    }

    @Test
    fun `Position aus Lat und Lon`() {
        val e = RavenSelectionImporter.importiere(
            tabelle(erkennung("recording.wav", "10.000", "13.000", "Turdus merula", "UNVERIFIED")), "id"
        )
        assertTrue(e.istPirol)
        assertEquals(47.123456, e.gpsMetadata!!.latitude, 1e-9)
        assertEquals(8.654321, e.gpsMetadata!!.longitude, 1e-9)
    }

    @Test
    fun `Zeilen gehen an die Datei aus Begin File, Zeit gilt in dieser Datei`() {
        val t = tabelle(
            erkennung("recording.wav", "55.000", "64.000", "Turdus merula", "UNVERIFIED", zeit = "2026-11-24T06:00:55+01:00"),
            erkennung("recording-002.wav", "40.000", "43.000", "Parus major", "UNVERIFIED", zeit = "2026-11-24T06:01:40+01:00"),
            erkennung("recording-003.wav", "5.000", "8.000", "Parus major", "UNVERIFIED")
        )
        val e = RavenSelectionImporter.importiere(
            t, "aktiv",
            audioDateien = mapOf("recording.wav" to "a", "recording-002.wav" to "b"),
            dauerSec = mapOf("a" to 60f, "b" to 60f)
        )
        assertEquals(listOf("a", "b"), e.annotationen.map { it.audioFileId })
        assertEquals(1, e.andereDatei)                    // recording-003.wav ist nicht geladen
        nah(55f, e.annotationen[0].startTimeSec)
        nah(60f, e.annotationen[0].endTimeSec)            // Episode ueber die Segmentgrenze: gekuerzt
        nah(40f, e.annotationen[1].startTimeSec)          // nicht 100 (Session) und nicht verschoben
        nah(43f, e.annotationen[1].endTimeSec)
    }

    @Test
    fun `Datum und Uhrzeit des Dateianfangs je Datei`() {
        val t = tabelle(
            erkennung("recording.wav", "55.000", "58.000", "Turdus merula", "UNVERIFIED", zeit = "2026-11-24T06:00:55+01:00"),
            erkennung("recording-002.wav", "40.000", "43.000", "Parus major", "UNVERIFIED", zeit = "2026-11-24T06:01:40+01:00")
        )
        val e = RavenSelectionImporter.importiere(t, "aktiv", mapOf("recording.wav" to "a", "recording-002.wav" to "b"))
        val a = assertNotNull(e.metaJeDatei["a"])
        val b = assertNotNull(e.metaJeDatei["b"])
        assertEquals("2026-11-24", a.date)
        assertEquals("06:00:00", a.time)
        assertEquals("06:01:00", b.time)                  // Anfang des zweiten Segments

        // Bis PIROL 0.1.4 schneidet die Tabelle die Nachkommastellen der Sekunde ab (Session-Start
        // 15:46:43.276, Zeile bei 31.5 s -> 15:47:14.276), ab 0.1.5 nicht mehr (-> 15:47:14.776).
        // Eine Zeile auf voller Sekunde (87.0 s) stimmt in beiden Formen und entscheidet.
        val alt = RavenSelectionImporter.importiere(
            tabelle(
                erkennung("recording.wav", "31.500", "36.000", "Turdus merula", "UNVERIFIED", zeit = "2026-11-28T15:47:14.276148+01:00"),
                erkennung("recording.wav", "87.000", "91.500", "Turdus merula", "UNVERIFIED", zeit = "2026-11-28T15:48:10.276148+01:00")
            ), "id"
        )
        assertEquals("15:46:43", alt.metaJeDatei.getValue("id").time)
        val neu = RavenSelectionImporter.importiere(
            tabelle(erkennung("recording.wav", "31.500", "36.000", "Turdus merula", "UNVERIFIED", zeit = "2026-11-28T15:47:14.776148+01:00")), "id"
        )
        assertEquals("15:46:43", neu.metaJeDatei.getValue("id").time)
        assertTrue(a.isPirolFile && b.isPirolFile)
        assertEquals(47.123456, b.latitude, 1e-9)
    }

    @Test
    fun `eine einzige, nicht geladene Datei - Zeilen gehen an die aktive Datei`() {
        // Aufnahme umbenannt: bisheriges Verhalten bleibt
        val e = RavenSelectionImporter.importiere(
            tabelle(erkennung("recording.wav", "10.000", "13.000", "Turdus merula", "UNVERIFIED")),
            "aktiv", mapOf("meine_aufnahme.wav" to "aktiv")
        )
        assertEquals(listOf("aktiv"), e.annotationen.map { it.audioFileId })
        assertEquals(0, e.andereDatei)
    }

    @Test
    fun `Verifikationsstatus wird uebernommen`() {
        val t = tabelle(
            erkennung("recording.wav", "1.000", "4.000", "Turdus merula", "CONFIRMED"),
            erkennung("recording.wav", "11.000", "14.000", "Turdus merula", "UNCERTAIN"),
            erkennung("recording.wav", "21.000", "24.000", "Turdus merula", "REJECTED"),
            erkennung("recording.wav", "31.000", "34.000", "Turdus merula", "REPLACED"),
            erkennung("recording.wav", "41.000", "44.000", "Turdus merula", "UNVERIFIED")
        )
        val a = RavenSelectionImporter.importiere(t, "id").annotationen
        assertEquals(5, a.size)                            // abgelehnte bleiben erhalten, markiert
        assertTrue(a[0].verified)
        assertEquals("PIROL", a[0].candidates.single().verifiedBy)
        assertTrue(a[1].hasUncertain && !a[1].verified && !a[1].rejected)
        assertTrue(a[2].rejected)
        assertTrue(a[3].rejected)
        assertTrue(a[4].isPending && !a[4].hasUncertain)
        assertEquals("Turdus merula_Common Blackbird (80%)", a[0].label)
        assertEquals("REPLACED", a[3].zusatz["Status"])    // Unterschied zu REJECTED geht nicht verloren
    }

    @Test
    fun `korrigierte Art - Landesname, wissenschaftlicher Name, Freitext`() {
        val t = tabelle(
            erkennung("recording.wav", "1.000", "4.000", "Turdus philomelos", "CORRECTED", korrektur = "Amsel"),
            erkennung("recording.wav", "11.000", "14.000", "Turdus philomelos", "CORRECTED", korrektur = "Turdus_merula"),
            erkennung("recording.wav", "21.000", "24.000", "Turdus philomelos", "CORRECTED", korrektur = "grosser brauner Vogel"),
            erkennung("recording.wav", "31.000", "34.000", "Turdus philomelos", "CORRECTED")
        )
        val a = RavenSelectionImporter.importiere(t, "id").annotationen
        for (i in 0..1) {
            assertEquals("Turdus merula_Common Blackbird", a[i].label)
            assertTrue(a[i].verified)
            assertEquals(2, a[i].candidates.size)
            assertTrue(a[i].candidates[0].rejected)        // die erkannte Art
            assertEquals("Turdus merula", a[i].candidates[1].scientificName)
            assertTrue(a[i].candidates[1].isManual)
        }
        assertEquals("grosser brauner Vogel", a[2].label)
        assertTrue(a[2].verified)
        // ohne Angabe der Art: erkannte Art bleibt, unklar
        assertTrue(a[3].hasUncertain && !a[3].rejected && !a[3].verified)
    }

    @Test
    fun `Memos - Session-Memo als Notiz ohne Art, Art-Memo an der Erkennung`() {
        val memoZeile = zeile(
            "Begin File" to "recording.wav", "Begin Time (s)" to "20.000", "End Time (s)" to "27.000",
            "Begin Date Time" to "2026-11-24T06:00:20+01:00", "Species" to "Memo", "Common Name" to "Memo",
            "Lat" to "47.200000", "Lon" to "8.700000", "Memo" to "memos/session_20261124-060020.wav"
        )
        val a = RavenSelectionImporter.importiere(
            tabelle(memoZeile, erkennung("recording.wav", "30.000", "33.000", "Turdus merula", "CONFIRMED", memo = "memos/abc.wav")),
            "id"
        ).annotationen
        assertEquals("Memo", a[0].label)
        assertTrue(a[0].candidates.isEmpty())
        assertFalse(a[0].isBirdNetDetection)
        assertEquals("Sprach-Memo: memos/session_20261124-060020.wav", a[0].notes)
        assertEquals("47.200000", a[0].zusatz["Lat"])
        assertEquals("Sprach-Memo: memos/abc.wav", a[1].notes)
    }

    @Test
    fun `manueller Eintrag - kein Modellwert, Stueckzahl, Atlascode und Notiz`() {
        // Erste Zeile: Form einer echten Session (v0.1.4, ohne Spalte Manual): Beginn = Ende, Konfidenz 1.000
        val alt = zeile(
            "Begin File" to "recording.wav", "Begin Time (s)" to "0.000", "End Time (s)" to "0.000",
            "Begin Date Time" to "2026-11-28T15:46:43+01:00", "Species" to "Cinclus cinclus", "Common Name" to "Wasseramsel",
            "Confidence" to "1.000", "Status" to "CONFIRMED", "Cluster" to "m1", "Windows" to "1"
        )
        val neu = zeile(
            "Begin File" to "recording.wav", "Begin Time (s)" to "50.000", "End Time (s)" to "53.000",
            "Species" to "Parus major", "Common Name" to "Kohlmeise", "Confidence" to "1.000", "Status" to "CONFIRMED",
            "Cluster" to "m2", "Windows" to "1", "Count" to "3", "Atlas Code" to "A2", "Note" to "am Futterhaus", "Manual" to "1"
        )
        val a = RavenSelectionImporter.importiere(tabelle(alt, neu), "id").annotationen
        for (x in a) {
            assertFalse(x.isBirdNetDetection)
            assertTrue(x.verified)
            assertEquals(0f, x.candidates.single().confidence)   // der Platzhalter 1.000 ist kein Modellwert
            assertTrue(x.candidates.single().isManual)
            assertFalse(x.label.contains("%"))
        }
        assertEquals("Manueller Eintrag in PIROL, ohne Stelle in der Aufnahme", a[0].notes)
        assertEquals("am Futterhaus; Manueller Eintrag in PIROL", a[1].notes)
        assertEquals("3", a[1].zusatz["Count"])
        assertTrue(a[1].zusatzZeile().contains("Anzahl 3  Atlascode A2"))
    }

    @Test
    fun `Zusatzspalten bleiben erhalten und kommen im Export wieder heraus`() {
        val a = RavenSelectionImporter.importiere(
            tabelle(erkennung("recording.wav", "10.000", "13.000", "Turdus merula", "CONFIRMED")), "id"
        ).annotationen
        val z = a.single().zusatz
        assertEquals("2026-11-24T06:00:10+01:00", z["Begin Date Time"])
        assertEquals("id-10.000", z["Cluster"])
        assertEquals("2", z["Windows"])
        assertEquals("Waldrand", z["Session-Bemerkung"])
        assertEquals("06:00:10  47.123456 / 8.654321  2 Fenster", a.single().zusatzZeile())

        val aus = File.createTempFile("raven", ".txt").apply { deleteOnExit() }
        RavenSelectionExporter.export(
            aus,
            ReportExporter.ReportConfig(
                audioFiles = listOf(ReportExporter.AudioFileInfo("id", "recording.wav", 60f)),
                annotations = a
            ),
            emptyMap()
        )
        val zeilen = aus.readLines().map { it.split("\t") }
        val k = zeilen[0]
        assertEquals(1, k.count { it == "Status" })        // nicht doppelt
        assertEquals("id-10.000", zeilen[1][k.indexOf("Cluster")])
        assertEquals("47.123456", zeilen[1][k.indexOf("Lat")])

        // Hin und zurueck: Status und Zusatz ueberleben
        val wieder = RavenSelectionImporter.importiere(aus, "id").annotationen.single()
        assertTrue(wieder.verified)
        assertEquals("Waldrand", wieder.zusatz["Session-Bemerkung"])
    }

    @Test
    fun `Tabelle ohne PIROL-Spalten bleibt wie bisher`() {
        val text = "Begin Time (s)\tEnd Time (s)\tLow Freq (Hz)\tHigh Freq (Hz)\tSpecies\tLatitude\tLongitude\n" +
            "1.0\t2.0\t1000\t5000\tMarkierung\t47.5\t8.5"
        val e = RavenSelectionImporter.importiere(File.createTempFile("raven", ".txt").apply { deleteOnExit(); writeText(text) }, "id")
        assertFalse(e.istPirol)
        val a = e.annotationen.single()
        assertEquals("Markierung", a.label)
        assertTrue(a.candidates.isEmpty() && a.zusatz.isEmpty() && a.notes.isEmpty())
        assertEquals(47.5, e.gpsMetadata!!.latitude, 1e-9)
        assertFalse(e.metaJeDatei.getValue("id").isPirolFile)
    }

    /**
     * Synthetische Tabelle im Format ab PIROL 0.1.5 (T312-T314), alle Spalten in der Reihenfolge
     * von PIROL_Schnittstelle.md Abschnitt 4. Erfundene Zeiten und Positionen.
     */
    @Test
    fun `PIROL 0_1_5 - Millisekunden, manuelle Eintraege, Episode ohne Konfidenz, Stueckzahl und Atlascode`() {
        val kopf015 = listOf(
            "Selection", "View", "Channel", "Begin File", "Begin Time (s)", "End Time (s)", "Low Freq (Hz)", "High Freq (Hz)",
            "Begin Date Time", "Species", "Common Name", "Confidence", "Lat", "Lon", "Simultan", "Moeglich", "Gleich",
            "Second Model", "Second Status", "Second Score", "Second Top Species", "Second Top Score", "Second Rank",
            "Status", "Corrected Species", "Cluster", "Windows", "Memo", "Count", "Atlas Code", "Note", "Manual"
        )
        fun z(vararg w: Pair<String, String>): String {
            val m = mapOf("View" to "Spectrogram 1", "Channel" to "1", "Low Freq (Hz)" to "150", "High Freq (Hz)" to "12000") + w
            return kopf015.joinToString("\t") { m[it] ?: "" }
        }
        // Session-Start 10:00:00.250; Segment 2 ab 3600.500 s (Anfang 11:00:00.750)
        val t = File.createTempFile("pirol015", ".txt").apply {
            deleteOnExit()
            writeText(listOf(
                kopf015.joinToString("\t"),
                // Manuell ohne Zeitbezug (0..0), zuerst: Begin Date Time ist die Erfassungszeit, nicht der
                // Dateianfang. Als erste Zeile auf voller Sekunde wuerde sie sonst den Anfang festlegen
                z("Selection" to "4", "Begin File" to "recording.wav", "Begin Time (s)" to "0.000", "End Time (s)" to "0.000",
                    "Begin Date Time" to "2026-05-02T12:30:00.000000+02:00", "Species" to "Cinclus cinclus", "Common Name" to "Wasseramsel",
                    "Status" to "CONFIRMED", "Cluster" to "m2", "Windows" to "1", "Atlas Code" to "A2", "Manual" to "1"),
                // Erkennung mit Stueckzahl, Atlascode, Bemerkung; Zeit mit Millisekunden
                z("Selection" to "1", "Begin File" to "recording.wav", "Begin Time (s)" to "100.500", "End Time (s)" to "106.500",
                    "Begin Date Time" to "2026-05-02T10:01:40.750000+02:00", "Species" to "Turdus merula", "Common Name" to "Amsel",
                    "Confidence" to "0.912", "Lat" to "46.100000", "Lon" to "7.100000", "Status" to "CONFIRMED",
                    "Cluster" to "c1", "Windows" to "3", "Count" to "2", "Atlas Code" to "B4", "Note" to "singt am Waldrand"),
                // Erste Episode eines Clusters: Konfidenz leer, keine manuelle Beobachtung
                z("Selection" to "2", "Begin File" to "recording.wav", "Begin Time (s)" to "200.000", "End Time (s)" to "203.000",
                    "Begin Date Time" to "2026-05-02T10:03:20.250000+02:00", "Species" to "Rallus aquaticus", "Common Name" to "Wasserralle",
                    "Status" to "CONFIRMED", "Cluster" to "c2", "Windows" to "1"),
                // "+ Art" waehrend der Aufnahme: Fenster der letzten 10 s, Konfidenz leer, Manual = 1
                z("Selection" to "3", "Begin File" to "recording.wav", "Begin Time (s)" to "290.000", "End Time (s)" to "300.000",
                    "Begin Date Time" to "2026-05-02T10:04:50.250000+02:00", "Species" to "Picus viridis", "Common Name" to "Gruenspecht",
                    "Lat" to "46.100100", "Lon" to "7.100100", "Status" to "CONFIRMED", "Cluster" to "m1", "Windows" to "1",
                    "Count" to "1", "Manual" to "1"),
                // Korrektur mit Landesnamen (Umlaute) im zweiten Segment
                z("Selection" to "5", "Begin File" to "recording-002.wav", "Begin Time (s)" to "50.250", "End Time (s)" to "53.250",
                    "Begin Date Time" to "2026-05-02T11:00:51.000000+02:00", "Species" to "Grus grus", "Common Name" to "Kranich",
                    "Confidence" to "0.723", "Status" to "CORRECTED", "Corrected Species" to "Gänsesäger", "Cluster" to "c3", "Windows" to "1"),
                // Session-Memo ohne GPS
                z("Selection" to "6", "Begin File" to "recording-002.wav", "Begin Time (s)" to "70.000", "End Time (s)" to "72.500",
                    "Begin Date Time" to "2026-05-02T11:01:10.750000+02:00", "Species" to "Memo", "Common Name" to "Memo",
                    "Memo" to "memos/session_20260502-110110.wav")
            ).joinToString("\n"))
        }
        val e = RavenSelectionImporter.importiere(t, "a", mapOf("recording.wav" to "a", "recording-002.wav" to "b"))
        assertTrue(e.istPirol)
        assertTrue(e.fehler.isEmpty(), "${e.fehler}")
        // Reihenfolge der Pruefung: Erkennung, Episode, "+ Art", ohne Zeitbezug, Korrektur, Memo
        val a = e.annotationen.let { listOf(it[1], it[2], it[3], it[0], it[4], it[5]) }
        assertEquals(6, e.annotationen.size)

        // Dateianfang aus den Zeilen mit Millisekunden; die 0..0-Zeile (12:30) verschiebt ihn nicht
        assertEquals("10:00:00", e.metaJeDatei.getValue("a").time)
        assertEquals("11:00:00", e.metaJeDatei.getValue("b").time)
        assertEquals("2026-05-02", e.metaJeDatei.getValue("b").date)

        // 1: Modell-Erkennung mit Stueckzahl, Atlascode, Bemerkung
        assertTrue(a[0].isBirdNetDetection && a[0].verified)
        assertEquals("singt am Waldrand", a[0].notes)
        assertTrue(a[0].zusatzZeile().contains("Anzahl 2  Atlascode B4"), a[0].zusatzZeile())

        // 2: Episode ohne Konfidenz bleibt Modell-Erkennung (Karte, Arten-CSV, Modellvergleich)
        assertTrue(a[1].isBirdNetDetection)
        assertFalse(a[1].candidates.single().isManual)
        assertEquals(0f, a[1].candidates.single().confidence)
        assertFalse(a[1].label.contains("%"))
        assertTrue(a[1].notes.isEmpty())

        // 3: "+ Art" mit Fenster: manuell, ohne Konfidenz, Stelle in der Aufnahme bleibt
        assertFalse(a[2].isBirdNetDetection)
        assertTrue(a[2].candidates.single().isManual && a[2].verified)
        nah(290f, a[2].startTimeSec); nah(300f, a[2].endTimeSec)
        assertEquals("Manueller Eintrag in PIROL", a[2].notes)

        // 4: ohne Zeitbezug
        assertTrue(a[3].candidates.single().isManual)
        assertEquals("Manueller Eintrag in PIROL, ohne Stelle in der Aufnahme", a[3].notes)
        assertEquals("A2", a[3].zusatz["Atlas Code"])

        // 5: Landesname mit Umlauten aufgeloest
        assertEquals("b", a[4].audioFileId)
        assertTrue(a[4].verified)
        assertEquals("Mergus merganser", a[4].candidates.single { it.verified }.scientificName)
        assertTrue(a[4].candidates.single { it.scientificName == "Grus grus" }.rejected)

        // 6: Memo ohne Position
        assertEquals("Memo", a[5].label)
        assertTrue(a[5].candidates.isEmpty())
        assertNull(a[5].zusatz["Lat"])
        assertEquals("Sprach-Memo: memos/session_20260502-110110.wav", a[5].notes)
    }

    @Test
    fun `Artensuche ueber Aliase in beide Richtungen`() {
        assertTrue(SpeciesAliases.anzahl > 0)
        // Die Artenliste fuehrt den alten Namen; PIROL liefert mit BirdNET 3.0 final den neuen
        val alt = assertNotNull(SpeciesRegistry.getSpecies("Anthropoides virgo"))
        assertEquals(alt, SpeciesRegistry.getSpecies("Grus virgo"))
        assertEquals(alt, SpeciesRegistry.findeNachName("grus_virgo"))
        assertEquals(SpeciesRegistry.getDisplayName("Anthropoides virgo"), SpeciesRegistry.getDisplayName("Grus virgo"))
        assertEquals("Demoiselle Crane", SpeciesRegistry.getDisplayName("Grus virgo", "en"))
        // umgekehrt: die Liste fuehrt den neuen Namen, gefragt wird der alte
        assertEquals("Ardea_ibis", SpeciesRegistry.getSpecies("Bubulcus ibis")?.scientificName)
        assertEquals("Turdus_merula", SpeciesRegistry.findeNachName("amsel")?.scientificName)
        assertEquals("Turdus_merula", SpeciesRegistry.findeNachName("Common Blackbird")?.scientificName)
        assertNull(SpeciesRegistry.findeNachName("grosser brauner Vogel"))
        assertNull(SpeciesRegistry.findeNachName(""))
    }
}
