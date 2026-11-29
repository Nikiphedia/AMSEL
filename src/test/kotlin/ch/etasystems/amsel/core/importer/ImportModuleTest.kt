package ch.etasystems.amsel.core.importer

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Das Import-Register erkennt, was ein Pfad ist (Datei, Ordner, PIROL-Session, ZIP), und
 * liefert die Schritte in der richtigen Reihenfolge. Die Dateien hier sind leer oder tragen
 * nur Kopfdaten: die Module lesen keine Audiodaten.
 */
class ImportModuleTest {

    private val ravenKopf = "Selection\tBegin Time (s)\tEnd Time (s)\tLow Freq (Hz)\tHigh Freq (Hz)\n"

    private fun ordner(): File = Files.createTempDirectory("amsel-import").toFile().apply { deleteOnExit() }
    private fun File.datei(name: String, text: String = ""): File = File(this, name).apply { parentFile.mkdirs(); writeText(text) }

    private fun schritte(plan: ImportPlan) = plan.schritte.map { it::class.simpleName + ":" + it.datei.name }

    @Test
    fun `einzelne Dateien nach Art`() {
        val o = ordner()
        assertEquals("Audiodatei", ImportRegister.plane(o.datei("a.WAV"))?.modul)
        assertEquals("Sonogramm-Bild", ImportRegister.plane(o.datei("bild.png"))?.modul)
        assertEquals("GPX-Tracklog", ImportRegister.plane(o.datei("track.gpx"))?.modul)
        assertEquals("AMSEL-Projekt", ImportRegister.plane(o.datei("x.amsel.json", "{}"))?.modul)
        assertEquals("Raven-Tabelle", ImportRegister.plane(o.datei("t.txt", ravenKopf))?.modul)
        assertNull(ImportRegister.plane(o.datei("notiz.txt", "nur Text")))   // keine Raven-Tabelle
        assertNull(ImportRegister.plane(o.datei("daten.xyz")))
        assertNull(ImportRegister.plane(File(o, "gibt_es_nicht.wav")))
    }

    @Test
    fun `Ordner - Aufnahmen zuerst, dann Tabellen`() {
        val o = ordner()
        o.datei("b.wav"); o.datei("a.flac"); o.datei("ortung.txt", ravenKopf); o.datei("liesmich.txt", "Text")
        val plan = assertNotNull(ImportRegister.plane(o))
        assertEquals("Ordner", plan.modul)
        assertEquals(listOf("AudioLaden:a.flac", "AudioLaden:b.wav", "RavenTabelle:ortung.txt"), schritte(plan))
        assertNull(ImportRegister.plane(ordner()))                            // leerer Ordner
    }

    @Test
    fun `Ordner mit genau einem Projekt oeffnet das Projekt`() {
        val o = ordner()
        o.datei("a.wav"); o.datei("a.amsel.json", "{}")
        assertEquals(listOf("ProjektOeffnen:a.amsel.json"), schritte(assertNotNull(ImportRegister.plane(o))))
    }

    @Test
    fun `PIROL-Session - Segmente in Aufnahmereihenfolge, dann die Tabelle`() {
        val o = ordner()
        // Reihenfolge aus session.json, nicht nach Name
        o.datei(
            "session.json",
            """{"sessionId":"s","recordingSegments":[{"fileName":"recording.wav","startSec":0.0},{"fileName":"recording-002.wav","startSec":600.0}],"neuesFeld":1}"""
        )
        o.datei("recording-002.wav"); o.datei("recording.wav"); o.datei("recording.selections.txt", ravenKopf)
        o.datei("recording.rescan-20261128-170000.selections.txt", ravenKopf); o.datei("detections.jsonl"); o.datei("memos/abc.wav")
        for (pfad in listOf(o, File(o, "session.json"))) {
            val plan = assertNotNull(ImportRegister.plane(pfad))
            assertEquals("PIROL-Session", plan.modul)
            assertEquals(
                listOf("AudioLaden:recording.wav", "AudioLaden:recording-002.wav", "RavenTabelle:recording.selections.txt"),
                schritte(plan)
            )
            assertTrue(plan.hinweise.any { "Rescan" in it })
            assertTrue(plan.hinweise.any { "Memos" in it })
        }
    }

    @Test
    fun `PIROL-Session mit einem Segment - session json ohne recordingSegments`() {
        val o = ordner()
        o.datei("session.json", """{"sessionId":"s","sampleRate":48000}""")
        o.datei("recording.wav"); o.datei("recording.selections.txt", ravenKopf)
        assertEquals(
            listOf("AudioLaden:recording.wav", "RavenTabelle:recording.selections.txt"),
            schritte(assertNotNull(ImportRegister.plane(o)))
        )
        // Mit Track: der kommt nach der Tabelle (braucht Datum und Startzeit)
        o.datei("track.gpx", "<gpx/>")
        assertEquals(
            listOf("AudioLaden:recording.wav", "RavenTabelle:recording.selections.txt", "GpxTrack:track.gpx"),
            schritte(assertNotNull(ImportRegister.plane(o)))
        )
        assertEquals(
            listOf("recording.wav", "recording-002.wav", "recording-010.wav"),
            PirolSessionModul.segmentNamen("{}", listOf("recording-010.wav", "recording-002.wav", "recording.wav", "track.gpx"))
        )
    }

    private fun zip(ziel: File, vararg eintraege: Pair<String, String>): File {
        ZipOutputStream(ziel.outputStream()).use { z ->
            for ((name, text) in eintraege) {
                z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry()
            }
        }
        return ziel
    }

    @Test
    fun `PIROL-ZIP - entpacken, laden, ein zweites Mal ohne Entpacken`() {
        val o = ordner()
        val archiv = zip(
            File(o, "Beispiel.zip"),
            "session.json" to "{}", "recording.wav" to "RIFF", "recording.selections.txt" to ravenKopf, "memos/abc.wav" to "RIFF",
            "track.gpx" to "<gpx/>"
        )
        val plan = assertNotNull(ImportRegister.plane(archiv))
        assertEquals(
            listOf("Entpacken:Beispiel.zip", "AudioLaden:recording.wav", "RavenTabelle:recording.selections.txt", "GpxTrack:track.gpx"),
            schritte(plan)
        )
        val entpacken = assertIs<ImportSchritt.Entpacken>(plan.schritte[0])
        assertEquals(File(o, "Beispiel"), entpacken.ziel)
        assertEquals(File(o, "Beispiel/recording.wav"), plan.schritte[1].datei)

        assertEquals(5, ZipEntpacker.entpacke(archiv, entpacken.ziel))
        assertEquals("RIFF", File(o, "Beispiel/memos/abc.wav").readText())
        assertEquals(0, ZipEntpacker.entpacke(archiv, entpacken.ziel))        // nichts ueberschrieben

        val nochmal = assertNotNull(ImportRegister.plane(archiv))
        assertEquals(
            listOf("AudioLaden:recording.wav", "RavenTabelle:recording.selections.txt", "GpxTrack:track.gpx"),
            schritte(nochmal)
        )

        assertNull(ImportRegister.plane(zip(File(o, "anderes.zip"), "irgendwas.txt" to "x")))   // kein PIROL-Archiv
    }

    @Test
    fun `ZIP mit Eintrag ausserhalb des Zielordners wird abgelehnt`() {
        val o = ordner()
        val archiv = zip(File(o, "boese.zip"), "../ausserhalb.txt" to "x")
        assertFailsWith<java.io.IOException> { ZipEntpacker.entpacke(archiv, File(o, "ziel")) }
        assertTrue(!File(o, "ausserhalb.txt").exists())
    }

    @Test
    fun `Pfad aus Eingabe - wie in der Adresszeile`() {
        assertNull(ImportRegister.pfadAusEingabe("   "))
        assertEquals(File("D:\\Aufnahmen\\a b.wav"), ImportRegister.pfadAusEingabe("  \"D:\\Aufnahmen\\a b.wav\"  "))
        assertEquals(File(System.getProperty("user.home"), "x"), ImportRegister.pfadAusEingabe("~/x"))
        val o = ordner()
        assertEquals(o.canonicalFile, ImportRegister.pfadAusEingabe(o.toURI().toString())?.canonicalFile)
        val pfadVar = System.getenv("PATH")
        if (pfadVar != null) assertEquals(File(pfadVar + "\\x"), ImportRegister.pfadAusEingabe("%PATH%\\x"))
    }
}
