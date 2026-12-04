package ch.etasystems.amsel.core.importer

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Wann AMSEL beim Laden die Stapelverarbeitung vorschlaegt. */
class StapelVorschlagTest {

    private val o = File("D:/x/aufnahmen").absoluteFile
    private fun dateien(n: Int, ordner: File = o) = (1..n).map { File(ordner, "a$it.wav") }

    @Test
    fun `eine oder wenige kurze Dateien laden still`() {
        assertNull(StapelVorschlag.pruefe(dateien(1)) { 99_999.0 })
        assertNull(StapelVorschlag.pruefe(dateien(3)) { 600.0 })          // 30 min
        assertNull(StapelVorschlag.pruefe(dateien(5)) { null })           // Dauer unbekannt, wenige
    }

    @Test
    fun `viele Dateien oder lange Gesamtdauer schlagen den Stapel vor`() {
        val viele = assertNotNull(StapelVorschlag.pruefe(dateien(StapelVorschlag.AB_DATEIEN)) { null })
        assertNull(viele.stunden)
        assertEquals(o, viele.ordner)
        // 50 h in vier Dateien (Fall des Betatesters)
        val lang = assertNotNull(StapelVorschlag.pruefe(dateien(4)) { 12.5 * 3600 })
        assertEquals(50.0, lang.stunden!!, 1e-9)
        assertEquals("4 Aufnahmen, zusammen etwa 50 h", StapelVorschlag.umfang(lang))
    }

    @Test
    fun `gemeinsamer Ordner und Projekt zaehlt nicht`() {
        val a = File(o, "tag1/x.wav"); val b = File(o, "tag2/y.wav")
        assertEquals(o, StapelVorschlag.gemeinsamerOrdner(listOf(a, b)))
        // "aufnahmen2" liegt nicht unter "aufnahmen"
        val c = File(o.parentFile, "aufnahmen2/z.wav")
        assertEquals(o.parentFile, StapelVorschlag.gemeinsamerOrdner(listOf(a, c)))
        val projekt = ImportPlan("p", "p", listOf(ImportSchritt.ProjektOeffnen(File(o, "p.amsel.json")), ImportSchritt.AudioLaden(a)))
        assertTrue(StapelVorschlag.aufnahmenIn(projekt).isEmpty())
        val ordner = ImportPlan("o", "o", dateien(7).map { ImportSchritt.AudioLaden(it) })
        assertEquals(7, StapelVorschlag.aufnahmenIn(ordner).size)
    }

    @Test
    fun `Stapel bekommt genau die gewaehlten Aufnahmen, eine Session als ein Eintrag`() {
        val wurzel = java.nio.file.Files.createTempDirectory("amsel_stapelwahl").toFile().apply { deleteOnExit() }
        val a = File(wurzel, "tag1").apply { mkdirs() }
        val b = File(wurzel, "tag2").apply { mkdirs() }
        val a1 = File(a, "x1.wav").apply { writeBytes(ByteArray(4)) }
        File(a, "x2.wav").writeBytes(ByteArray(4))          // nicht gewaehlt
        val b1 = File(b, "y1.wav").apply { writeBytes(ByteArray(4)) }
        val session = File(wurzel, "session_1").apply { mkdirs() }
        File(session, "session.json").writeText("{}")
        val s1 = File(session, "recording.wav").apply { writeBytes(ByteArray(4)) }
        val eintraege = StapelVorschlag.eintraegeFuer(listOf(a1, b1, s1))
        assertEquals(setOf(a1.absoluteFile, b1.absoluteFile, session.absoluteFile), eintraege.map { it.pfad.absoluteFile }.toSet())
        assertEquals(StapelArt.PIROL_SESSION, eintraege.single { it.pfad.absoluteFile == session.absoluteFile }.art)
    }

    @Test
    fun `ZIP zaehlt nicht fuer den Vorschlag`() {
        val zip = File(o, "s.zip")
        val plan = ImportPlan("z", "z", listOf(ImportSchritt.Entpacken(zip, File(o, "s"))) + dateien(8, File(o, "s")).map { ImportSchritt.AudioLaden(it) })
        assertTrue(StapelVorschlag.aufnahmenIn(plan).isEmpty())
    }
}
