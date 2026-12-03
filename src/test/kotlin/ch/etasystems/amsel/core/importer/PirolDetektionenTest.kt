package ch.etasystems.amsel.core.importer

import ch.etasystems.amsel.core.export.RavenSelectionImporter
import ch.etasystems.amsel.data.SpeciesRegistry
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Zusatzangaben aus `detections.jsonl` (weitere Kandidaten, Genauigkeit, Felder alter Tabellen)
 * und die Wahl zwischen Original und Rescan-Varianten. Synthetische Daten nach den Feldern von
 * PIROLs DetectionResult und RescanInfo, keine echte Session.
 */
class PirolDetektionenTest {

    private val kopf = listOf(
        "Selection", "View", "Channel", "Begin File", "Begin Time (s)", "End Time (s)",
        "Low Freq (Hz)", "High Freq (Hz)", "Begin Date Time", "Species", "Common Name", "Confidence",
        "Lat", "Lon", "Status", "Corrected Species", "Cluster", "Windows"
    )

    private fun ordner(): File = Files.createTempDirectory("amsel-pirol").toFile().apply { deleteOnExit() }
    private fun File.datei(name: String, text: String = ""): File = File(this, name).apply { parentFile.mkdirs(); writeText(text) }

    private fun zeile(vararg werte: Pair<String, String>): String {
        val m = mapOf("View" to "Spectrogram 1", "Channel" to "1", "Begin File" to "recording.wav",
            "Low Freq (Hz)" to "150", "High Freq (Hz)" to "12000", "Lat" to "46.5", "Lon" to "7.5") + werte
        return kopf.joinToString("\t") { m[it] ?: "" }
    }

    @BeforeTest
    fun artenliste() {
        SpeciesRegistry.initialize(Files.createTempDirectory("amsel-test").toFile())
    }

    @Test
    fun `Detektionsdatei zur Tabelle und Zusatzdatei`() {
        val o = ordner()
        assertNull(PirolDetektionen.dateiZurTabelle(o.datei("recording.selections.txt")))   // jsonl fehlt
        val det = o.datei("detections.jsonl", "")
        assertEquals(det.absoluteFile, PirolDetektionen.dateiZurTabelle(File(o, "recording.selections.txt"))?.absoluteFile)
        val variante = o.datei("detections.rescan-20261128-170000.jsonl", "")
        assertEquals(
            variante.absoluteFile,
            PirolDetektionen.dateiZurTabelle(o.datei("recording.rescan-20261128-170000.selections.txt"))?.absoluteFile
        )
        assertNull(PirolDetektionen.dateiZurTabelle(o.datei("umbenannt.txt")))
        assertEquals("detections.updates.jsonl", PirolDetektionen.zusatzDatei(det)?.name)
        assertEquals("detections.updates.rescan-20261128-170000.jsonl", PirolDetektionen.zusatzDatei(variante)?.name)
    }

    @Test
    fun `Zeilen lesen - Kandidaten, Genauigkeit, Updates gewinnen, kaputte Zeilen fallen weg`() {
        val o = ordner()
        val det = o.datei(
            "detections.jsonl",
            """
            {"id":"a","scientificName":"Turdus merula","commonName":"Amsel","confidence":0.8,"chunkStartSec":3.0,"chunkEndSec":6.0,"locationAccuracyM":12.25,"candidates":[{"scientificName":"Turdus philomelos","commonName":"Singdrossel","confidence":0.31},{"scientificName":"Kaputt"}],"neuesFeld":{"x":1}}
            kein json
            {"id":"b","scientificName":"Parus major","confidence":0.6,"count":3,"atlasCode":"A2","note":"am Waldrand","voiceMemoFile":"memos/b.wav","latitude":null}
            {"scientificName":"ohne Id"}
            """.trimIndent()
        )
        // Update nach Abbruch: neuere Fassung von a mit anderer Genauigkeit
        o.datei("detections.updates.jsonl", """{"id":"a","scientificName":"Turdus merula","confidence":0.8,"locationAccuracyM":4.0}""" + "\n")
        val d = PirolDetektionen.lese(det)
        assertEquals(setOf("a", "b"), d.keys)
        assertEquals(4.0f, d.getValue("a").genauigkeitM)
        assertTrue(d.getValue("a").alternativen.isEmpty())               // die neuere Zeile hat keine
        val b = d.getValue("b")
        assertEquals(3, b.anzahl); assertEquals("A2", b.atlasCode); assertEquals("am Waldrand", b.notiz); assertEquals("memos/b.wav", b.memo)

        val nurHaupt = PirolDetektionen.parseZeile(det.readLines().first())!!
        assertEquals(listOf(PirolDetektionen.Alternative("Turdus philomelos", "Singdrossel", 0.31f)), nurHaupt.alternativen)
        assertEquals(12.25f, nurHaupt.genauigkeitM)
    }

    @Test
    fun `Ergaenzen - Kandidaten unter der Erkennung, abgelehnt bleibt abgelehnt, alte Tabelle bekommt Felder`() {
        val o = ordner()
        val tabelle = o.datei(
            "recording.selections.txt",
            (listOf(kopf.joinToString("\t")) + listOf(
                // offen, mit Kandidaten
                zeile("Begin Time (s)" to "3", "End Time (s)" to "6", "Species" to "Turdus merula", "Confidence" to "0.800", "Cluster" to "a", "Windows" to "1"),
                // abgelehnt
                zeile("Begin Time (s)" to "9", "End Time (s)" to "12", "Species" to "Parus major", "Confidence" to "0.600", "Status" to "REJECTED", "Cluster" to "b", "Windows" to "1"),
                // Anker-Episode eines Clusters ohne Konfidenz: keine weiteren Kandidaten
                zeile("Begin Time (s)" to "20", "End Time (s)" to "23", "Species" to "Turdus merula", "Status" to "CONFIRMED", "Cluster" to "c", "Windows" to "1"),
                // ohne passende Detektion
                zeile("Begin Time (s)" to "30", "End Time (s)" to "33", "Species" to "Turdus merula", "Confidence" to "0.700", "Cluster" to "fehlt", "Windows" to "1")
            )).joinToString("\n")
        )
        o.datei(
            "detections.jsonl",
            listOf(
                """{"id":"a","scientificName":"Turdus merula","confidence":0.8,"locationAccuracyM":8.6,"candidates":[{"scientificName":"Turdus philomelos","commonName":"Singdrossel","confidence":0.31},{"scientificName":"Turdus merula","commonName":"Amsel","confidence":0.2},{"scientificName":"Erithacus rubecula","commonName":"Rotkehlchen","confidence":0.9}]}""",
                """{"id":"b","scientificName":"Parus major","confidence":0.6,"count":2,"atlasCode":"B4","note":"zwei Rufer","voiceMemoFile":"memos/b.wav","candidates":[{"scientificName":"Cyanistes caeruleus","commonName":"Blaumeise","confidence":0.4}]}""",
                """{"id":"c","scientificName":"Turdus merula","confidence":0.5,"candidates":[{"scientificName":"Turdus viscivorus","commonName":"Misteldrossel","confidence":0.3}]}"""
            ).joinToString("\n")
        )
        val roh = RavenSelectionImporter.importiere(tabelle, "f1")
        assertTrue(roh.istPirol)
        val e = PirolDetektionen.ergaenze(roh.annotationen, PirolDetektionen.lese(assertNotNull(PirolDetektionen.dateiZurTabelle(tabelle))), roh.spalten)
        val (a, b, c, ohne) = e.annotationen
        assertEquals(2, e.ergaenzt)
        assertEquals(2, e.mitAlternativen)

        // a: Singdrossel dazu; die Amsel nicht doppelt, das Rotkehlchen (0.9 > 0.8) nicht
        assertEquals(listOf("Turdus merula", "Turdus philomelos"), a.candidates.map { it.scientificName })
        val alt = a.candidates[1]
        assertFalse(alt.verified || alt.rejected)
        assertTrue(alt.species.startsWith("Turdus philomelos_"))
        assertEquals("8.6", a.zusatz[PirolDetektionen.GENAUIGKEIT])
        assertTrue("±9 m" in a.zusatzZeile(), a.zusatzZeile())
        assertTrue(a.label.startsWith("Turdus merula"))                     // Label bleibt

        // b: abgelehnt bleibt abgelehnt, Felder der alten Tabelle aus der Detektion
        assertTrue(b.rejected)
        assertEquals(listOf(true, true), b.candidates.map { it.rejected })
        assertEquals("2", b.zusatz["Count"]); assertEquals("B4", b.zusatz["Atlas Code"]); assertEquals("memos/b.wav", b.zusatz["Memo"])
        assertTrue("zwei Rufer" in b.notes && "Sprach-Memo: memos/b.wav" in b.notes, b.notes)

        // c: ohne Konfidenz in der Tabelle -> keine weiteren Kandidaten (sie wuerden zur Hauptart)
        assertEquals(1, c.candidates.size)
        assertTrue(c.verified)
        assertEquals(roh.annotationen[3], ohne)

        // Zweimal ergaenzen fuegt nichts doppelt hinzu
        val nochmal = PirolDetektionen.ergaenze(e.annotationen, PirolDetektionen.lese(File(o, "detections.jsonl")), roh.spalten)
        assertEquals(0, nochmal.ergaenzt)
        assertEquals(e.annotationen.map { it.candidates.size }, nochmal.annotationen.map { it.candidates.size })
        assertEquals(e.annotationen.map { it.notes }, nochmal.annotationen.map { it.notes })
    }

    @Test
    fun `Gewaehlte Alternative - Modell-Art aus verifications_jsonl, erstes Ereignis zaehlt`() {
        val o = ordner()
        val tabelle = o.datei(
            "recording.selections.txt",
            (listOf(kopf.joinToString("\t")) + listOf(
                // Im Feld Singdrossel statt Amsel gewaehlt, danach noch einmal umgewaehlt
                zeile("Begin Time (s)" to "3", "End Time (s)" to "6", "Species" to "Turdus philomelos", "Confidence" to "0.400", "Status" to "CONFIRMED", "Cluster" to "x", "Windows" to "1"),
                // Ereignis nennt die Art, die jetzt auch in der Tabelle steht: nichts zu melden
                zeile("Begin Time (s)" to "9", "End Time (s)" to "12", "Species" to "Parus major", "Confidence" to "0.600", "Status" to "CONFIRMED", "Cluster" to "y", "Windows" to "1"),
                zeile("Begin Time (s)" to "20", "End Time (s)" to "23", "Species" to "Parus major", "Confidence" to "0.600", "Cluster" to "z", "Windows" to "1")
            )).joinToString("\n")
        )
        o.datei(
            "detections.jsonl",
            listOf(
                """{"id":"x","scientificName":"Turdus philomelos","confidence":0.4,"candidates":[{"scientificName":"Turdus merula","commonName":"Amsel","confidence":0.7}]}""",
                """{"id":"y","scientificName":"Parus major","confidence":0.6}""",
                """{"id":"z","scientificName":"Parus major","confidence":0.6}"""
            ).joinToString("\n")
        )
        o.datei(
            "verifications.jsonl",
            listOf(
                """{"detectionId":"x","status":"CONFIRMED","verifiedAtMs":1,"actionType":"ALTERNATIVE_CONFIRMED","newValue":"Turdus merula"}""",
                """{"detectionId":"x","status":"CONFIRMED","verifiedAtMs":2,"actionType":"ALTERNATIVE_CONFIRMED","newValue":"Turdus viscivorus"}""",
                """{"detectionId":"y","status":"CONFIRMED","verifiedAtMs":3,"actionType":"ALTERNATIVE_CONFIRMED","newValue":"Parus_major"}""",
                """{"detectionId":"z","status":"CONFIRMED","verifiedAtMs":4}""",
                "kaputt"
            ).joinToString("\n")
        )
        val roh = RavenSelectionImporter.importiere(tabelle, "f1")
        val det = assertNotNull(PirolDetektionen.dateiZurTabelle(tabelle))
        assertEquals("Turdus merula", PirolDetektionen.lese(det).getValue("x").modellArt)
        val (x, y, z) = PirolDetektionen.ergaenze(roh.annotationen, PirolDetektionen.lese(det), roh.spalten).annotationen
        assertEquals("Turdus merula", x.zusatz[PirolDetektionen.MODELLART])
        assertTrue("Alternative gewählt, Modell: Turdus merula" in x.notes, x.notes)
        assertTrue(x.label.startsWith("Turdus philomelos"))                // gewaehlte Art bleibt die Art
        assertNull(y.zusatz[PirolDetektionen.MODELLART])
        assertNull(z.zusatz[PirolDetektionen.MODELLART])
        assertTrue(PirolDetektionen.MODELLART in RavenSelectionImporter.PIROL_SPALTEN)   // Export reicht sie durch
        assertEquals(
            "verifications.rescan-20261128-170000.jsonl",
            PirolDetektionen.verifikationsDatei(File(o, "detections.rescan-20261128-170000.jsonl"))?.name
        )
    }

    @Test
    fun `Tabelle ab 0_1_5 - Felder der Tabelle bleiben, Detektion ueberschreibt nichts`() {
        val o = ordner()
        val k = kopf + listOf("Memo", "Count", "Atlas Code", "Note")
        val werte = mapOf(
            "Begin File" to "recording.wav", "Begin Time (s)" to "3", "End Time (s)" to "6", "Low Freq (Hz)" to "150",
            "High Freq (Hz)" to "12000", "Species" to "Parus major", "Confidence" to "0.600", "Cluster" to "b", "Windows" to "1",
            "Count" to "1", "Atlas Code" to "", "Note" to "aus Tabelle", "Memo" to ""
        )
        val tabelle = o.datei("recording.selections.txt", k.joinToString("\t") + "\n" + k.joinToString("\t") { werte[it] ?: "" })
        o.datei("detections.jsonl", """{"id":"b","scientificName":"Parus major","confidence":0.6,"count":5,"note":"aus jsonl","voiceMemoFile":"memos/b.wav"}""")
        val roh = RavenSelectionImporter.importiere(tabelle, "f1")
        val a = PirolDetektionen.ergaenze(roh.annotationen, PirolDetektionen.lese(File(o, "detections.jsonl")), roh.spalten).annotationen.single()
        assertEquals("1", a.zusatz["Count"])
        assertEquals("aus Tabelle", a.zusatz["Note"])
        assertNull(a.zusatz["Memo"])                                         // leer in der Tabelle = kein Memo
        assertFalse("aus jsonl" in a.notes)
    }

    @Test
    fun `Varianten - Original zuerst, juengste Variante danach, abgebrochen markiert`() {
        val o = ordner()
        val ravenKopf = "Selection\tBegin Time (s)\tEnd Time (s)\tLow Freq (Hz)\tHigh Freq (Hz)\n"
        o.datei("session.json", """{"sessionId":"s"}""")
        o.datei("recording.wav"); o.datei("recording.selections.txt", ravenKopf)
        o.datei("recording.rescan-20261128-170000.selections.txt", ravenKopf)
        o.datei("rescan-20261128-170000.json", """{"id":"20261128-170000","createdAt":"x","modelName":"Perch v2","confidenceThreshold":0.3,"overlapPercent":50,"detectionCount":41,"status":"DONE"}""")
        o.datei("recording.rescan-20261129-081500.selections.txt", ravenKopf)
        o.datei("rescan-20261129-081500.json", """{"id":"20261129-081500","createdAt":"x","modelName":"BirdNET V3.0","confidenceThreshold":0.5,"overlapPercent":0,"status":"ABORTED","scannedSec":600,"totalSec":2400}""")
        o.datei("recording.rescan-20261127-120000.selections.txt", ravenKopf)   // ohne Beschreibung

        val plan = assertNotNull(ImportRegister.plane(o))
        assertEquals(listOf(null, "20261129-081500", "20261128-170000", "20261127-120000"), plan.varianten.map { it.id })
        assertEquals("Original (im Feld verifiziert)", plan.varianten[0].titel)
        val abgebrochen = plan.varianten[1]
        assertEquals("Rescan 29.11.2026 08:15 - BirdNET V3.0", abgebrochen.titel)
        assertTrue(abgebrochen.abgebrochen)
        assertTrue("abgebrochen, unvollständig (25 % gescannt)" in abgebrochen.angaben, abgebrochen.angaben)
        assertEquals("Schwelle 0.30, Überlappung 50 %, 41 Detektionen", plan.varianten[2].angaben)
        assertEquals("Rescan 27.11.2026 12:00", plan.varianten[3].titel)
        assertTrue(plan.hinweise.any { "3 Rescan-Variante(n)" in it })

        // Vorgeschlagen ist das Original; die Wahl ersetzt nur den Tabellen-Schritt
        assertEquals(plan, plan.mitTabelle(plan.varianten[0]))
        val perch = plan.mitTabelle(plan.varianten[2])
        assertEquals(
            listOf("recording.wav", "recording.rescan-20261128-170000.selections.txt"),
            perch.schritte.map { it.datei.name }
        )
        assertTrue("Perch v2" in perch.beschreibung)
    }

    @Test
    fun `Varianten im ZIP - Beschreibung aus dem Archiv gelesen`() {
        val o = ordner()
        val archiv = File(o, "Session.zip")
        ZipOutputStream(archiv.outputStream()).use { z ->
            for ((name, text) in listOf(
                "session.json" to "{}", "recording.wav" to "RIFF",
                "recording.selections.txt" to "Selection\tBegin Time (s)\tEnd Time (s)\tLow Freq (Hz)\tHigh Freq (Hz)\n",
                "recording.rescan-20261128-170000.selections.txt" to "x",
                "rescan-20261128-170000.json" to """{"modelName":"Perch v2","status":"RUNNING"}"""
            )) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
        }
        val plan = assertNotNull(ImportRegister.plane(archiv))
        assertEquals(2, plan.varianten.size)
        val v = plan.varianten[1]
        assertEquals(File(o, "Session/recording.rescan-20261128-170000.selections.txt"), v.tabelle)
        assertTrue(v.abgebrochen)                                            // RUNNING in einer exportierten Session
        assertEquals("Rescan 28.11.2026 17:00 - Perch v2", v.titel)
    }

    @Test
    fun `Session-Memos ohne Zeitbezug werden als Hinweis genannt`() {
        val o = ordner()
        o.datei("session.json", "{}"); o.datei("recording.wav")
        o.datei("recording.selections.txt", "Selection\tBegin Time (s)\tEnd Time (s)\tLow Freq (Hz)\tHigh Freq (Hz)\n")
        o.datei("memos/session_20261129-080000.wav")
        o.datei(
            "memos.jsonl",
            listOf(
                """{"file":"memos/session_20261129-080000.wav","startedAt":"x","endedAt":"y","startSec":12.5,"endSec":15.0,"durationSec":2.5}""",
                """{"file":"memos/session_20261129-090000.wav","startedAt":"x","endedAt":"y","durationSec":4.0}""",
                """{"file":"memos/session_20261129-091000.wav","startedAt":"x","endedAt":"y","startSec":null,"durationSec":3.0}""",
                "kaputt"
            ).joinToString("\n")
        )
        val plan = assertNotNull(ImportRegister.plane(o))
        assertTrue(plan.hinweise.any { it.startsWith("2 Session-Memo(s) ohne Zeitbezug") }, plan.hinweise.toString())
        assertEquals(0, PirolSessionModul.memosOhneZeit(null))
    }

    @Test
    fun `Ohne Varianten - nichts zu waehlen`() {
        val o = ordner()
        o.datei("session.json", "{}"); o.datei("recording.wav")
        o.datei("recording.selections.txt", "Selection\tBegin Time (s)\tEnd Time (s)\tLow Freq (Hz)\tHigh Freq (Hz)\n")
        val plan = assertNotNull(ImportRegister.plane(o))
        assertEquals(1, plan.varianten.size)
        assertEquals("28.11.2026 17:05", PirolRescan.zeitAusKennung("20261128-170512-2"))
        assertEquals("komisch", PirolRescan.zeitAusKennung("komisch"))
    }

    @Test
    fun `Alias - Bubulcus ibis kommt nicht neben Ardea ibis dazu`() {
        val o = ordner()
        val tabelle = o.datei(
            "recording.selections.txt",
            kopf.joinToString("\t") + "\n" + zeile("Begin Time (s)" to "3", "End Time (s)" to "6", "Species" to "Ardea ibis",
                "Confidence" to "0.800", "Cluster" to "a", "Windows" to "1")
        )
        o.datei("detections.jsonl", """{"id":"a","scientificName":"Ardea ibis","confidence":0.8,"candidates":[{"scientificName":"Bubulcus ibis","commonName":"Kuhreiher","confidence":0.5},{"scientificName":"Egretta garzetta","commonName":"Seidenreiher","confidence":0.3}]}""")
        val roh = RavenSelectionImporter.importiere(tabelle, "f1")
        val a = PirolDetektionen.ergaenze(roh.annotationen, PirolDetektionen.lese(File(o, "detections.jsonl")), roh.spalten).annotationen.single()
        assertEquals(listOf("Ardea ibis", "Egretta garzetta"), a.candidates.map { it.scientificName })
    }

    @Test
    fun `Ohne Original - juengste fertige Variante vorgeschlagen, entpacktes ZIP liest den Ordner`() {
        val o = ordner()
        val ravenKopf = "Selection\tBegin Time (s)\tEnd Time (s)\tLow Freq (Hz)\tHigh Freq (Hz)\n"
        o.datei("session.json", "{}"); o.datei("recording.wav")
        o.datei("recording.rescan-20261129-081500.selections.txt", ravenKopf)
        o.datei("rescan-20261129-081500.json", """{"modelName":"A","status":"ABORTED"}""")
        o.datei("recording.rescan-20261128-170000.selections.txt", ravenKopf)
        o.datei("rescan-20261128-170000.json", """{"modelName":"B","status":"DONE"}""")
        val plan = assertNotNull(ImportRegister.plane(o))
        assertEquals("20261128-170000", plan.varianten.first().id)
        assertEquals("recording.rescan-20261128-170000.selections.txt", plan.schritte.last().datei.name)
        assertEquals(2, plan.varianten.size)
        assertTrue(plan.hinweise.any { "vorgeschlagen ist Rescan 28.11.2026 17:00 - B" in it }, plan.hinweise.toString())

        // ZIP, dessen Ordner schon entpackt ist und inzwischen eine Variante mehr hat: der Ordner gilt
        val eltern = ordner()
        val archiv = File(eltern, "S.zip")
        ZipOutputStream(archiv.outputStream()).use { z ->
            for ((name, text) in listOf("session.json" to "{}", "recording.wav" to "RIFF", "recording.selections.txt" to ravenKopf)) {
                z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry()
            }
        }
        val entpackt = File(eltern, "S")
        ZipEntpacker.entpacke(archiv, entpackt)
        entpackt.datei("recording.rescan-20261130-090000.selections.txt", ravenKopf)
        val zipPlan = assertNotNull(ImportRegister.plane(archiv))
        assertEquals(listOf(null, "20261130-090000"), zipPlan.varianten.map { it.id })
        assertTrue(zipPlan.hinweise.first().startsWith("Schon entpackt"))
        assertTrue(zipPlan.schritte.none { it is ImportSchritt.Entpacken })
    }
}
