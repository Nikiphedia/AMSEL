package ch.etasystems.amsel.ui.compare

import ch.etasystems.amsel.data.AmselProject
import ch.etasystems.amsel.data.AudioReference
import ch.etasystems.amsel.data.ProjectStore
import ch.etasystems.amsel.data.RecordingMetadata
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Aufnahme-Metadaten mit und ohne Projektdatei (Befunde B5 und B10 der Code-Pruefung). */
class AufnahmeMetaSpeicherTest {

    private val ordner: File = Files.createTempDirectory("amsel-meta").toFile()

    @AfterTest
    fun aufraeumen() { ordner.deleteRecursively() }

    private fun ref(id: String, meta: RecordingMetadata? = null) =
        AudioReference(id = id, originalFileName = "$id.wav", durationSec = 60f, sampleRate = 48000, recordingMeta = meta)

    private fun projekt(vararg refs: AudioReference): File {
        val f = File(ordner, "test.amsel.json")
        ProjectStore.save(AmselProject(audioFiles = refs.toList()), f)
        return f
    }

    private val pirol = RecordingMetadata(date = "2026-05-01", time = "05:30:00", isPirolFile = true,
        latitude = 47.1, longitude = 8.2, altitude = 450.0)

    @Test
    fun `ohne Projekt bleibt die Aenderung im Speicher und erscheint in den Referenzen`() {
        val s = AufnahmeMetaSpeicher()
        s.aendere(null, mapOf("a" to { alt: RecordingMetadata? -> AufnahmeMetaSpeicher.ausTabelle(alt, pirol) }))
        assertEquals(pirol, s.ausstehend("a"))

        // Leser ohne Projektdatei: Referenz aus der geladenen Datei, mit den Metadaten
        val refs = s.ueberlagere(emptyMap()) { id -> ref(id) }
        assertEquals(pirol, refs.getValue("a").recordingMeta)
        // Nicht geladene Datei: ausgelassen
        assertEquals(emptyMap(), s.ueberlagere(emptyMap()) { null })
    }

    @Test
    fun `mit Projekt wird die Datei geschrieben, nicht eingetragene Dateien bleiben ausstehend`() {
        val pf = projekt(ref("a"))
        val s = AufnahmeMetaSpeicher()
        s.aendere(pf, mapOf(
            "a" to { _: RecordingMetadata? -> pirol },
            "b" to { _: RecordingMetadata? -> pirol }    // noch nicht im Projekt
        ))
        assertEquals(pirol, ProjectStore.load(pf).audioFiles.single().recordingMeta)
        assertNull(s.ausstehend("a"))
        assertEquals(pirol, s.ausstehend("b"))
    }

    @Test
    fun `nach dem Speichern ist nur der geschriebene Stand erledigt`() {
        val s = AufnahmeMetaSpeicher()
        s.aendere(null, mapOf("a" to { _: RecordingMetadata? -> pirol }))
        // Inzwischen neuer Wert: das Speichern des alten darf ihn nicht entfernen
        val neuer = pirol.copy(time = "06:00:00")
        s.aendere(null, mapOf("a" to { _: RecordingMetadata? -> neuer }))
        s.gespeichert(listOf(ref("a", pirol)))
        assertEquals(neuer, s.ausstehend("a"))
        s.gespeichert(listOf(ref("a", neuer)))
        assertNull(s.ausstehend("a"))
    }

    @Test
    fun `ausstehender Wert ist neuer als die Projektdatei`() {
        val alt = RecordingMetadata(date = "2020-01-01", time = "00:00:00")
        val pf = projekt(ref("a", alt))
        val s = AufnahmeMetaSpeicher()
        // Erst ohne Projekt gesetzt (z.B. Datei war noch nicht eingetragen) ...
        s.aendere(null, mapOf("a" to { _: RecordingMetadata? -> pirol }))
        // ... dann eine GPX-Position mit Projekt: Grundlage ist der ausstehende Wert, nicht die Datei
        val gpx = RecordingMetadata(latitude = 46.0, longitude = 7.0, altitude = 1000.0)
        s.aendere(pf, mapOf("a" to { a: RecordingMetadata? -> AufnahmeMetaSpeicher.nurPosition(a, gpx) }))
        val gespeichert = ProjectStore.load(pf).audioFiles.single().recordingMeta!!
        assertEquals("2026-05-01", gespeichert.date)
        assertEquals(46.0, gespeichert.latitude)
        assertNull(s.ausstehend("a"))
    }

    @Test
    fun `Tabelle - Handeingabe von Datum und Zeit bleibt, Position wird ersetzt`() {
        val hand = RecordingMetadata(date = "2026-04-30", time = "21:00", latitude = 1.0, longitude = 2.0)
        val r = AufnahmeMetaSpeicher.ausTabelle(hand, pirol)
        assertEquals("2026-04-30", r.date)
        assertEquals("21:00", r.time)
        assertEquals(47.1, r.latitude)
        assertEquals(true, r.isPirolFile)
        // Tabelle ohne Position: vorhandene bleibt
        val ohneGps = AufnahmeMetaSpeicher.ausTabelle(hand, pirol.copy(latitude = 0.0, longitude = 0.0))
        assertEquals(1.0, ohneGps.latitude)
        // Nichts vorhanden: alles aus der Tabelle
        assertEquals(pirol, AufnahmeMetaSpeicher.ausTabelle(null, pirol))
    }

    @Test
    fun `parallele Aenderungen verschiedener Dateien gehen nicht verloren`() {
        val ids = (1..8).map { "d$it" }
        val pf = projekt(*ids.map { ref(it) }.toTypedArray())
        val s = AufnahmeMetaSpeicher()
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        for ((i, id) in ids.withIndex()) pool.execute {
            start.await()
            repeat(5) { n ->
                s.aendere(pf, mapOf(id to { _: RecordingMetadata? -> RecordingMetadata(time = "0$i:0$n:00") }))
            }
        }
        start.countDown()
        pool.shutdown()
        pool.awaitTermination(60, TimeUnit.SECONDS)
        // Ohne Sperre um Lesen-Aendern-Schreiben ueberschrieben sich die Threads gegenseitig
        val gespeichert = ProjectStore.load(pf).audioFiles.associate { it.id to it.recordingMeta?.time }
        for ((i, id) in ids.withIndex()) assertEquals("0$i:04:00", gespeichert[id], id)
    }
}
