package ch.etasystems.amsel.core.importer

import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Synthetische Ordner, keine echten Aufnahmen. */
class StapelSucheTest {

    private fun File.datei(name: String, text: String = ""): File = File(this, name).apply { parentFile.mkdirs(); writeText(text) }

    private fun zip(ziel: File) = ZipOutputStream(ziel.outputStream()).use { z ->
        z.putNextEntry(ZipEntry("session.json")); z.write("{}".toByteArray()); z.closeEntry()
    }

    @Test
    fun `Sessions, Sitta und Aufnahmen, mit und ohne Unterordner`() {
        val w = Files.createTempDirectory("amsel-stapel").toFile().apply { deleteOnExit() }
        w.datei("a.wav")
        w.datei("s1/session.json", "{}"); w.datei("s1/recording.wav"); w.datei("s1/memos/m.wav")
        zip(File(w, "s2.zip"))                                   // nicht entpackt -> zaehlt
        zip(File(w, "s1.zip"))                                   // schon als s1 entpackt -> zaehlt nicht
        w.datei("nacht/20261024T003000Z-401005.wav")
        w.datei("nacht/20261024T003000Z-401005-ortung.Table.1.selections.txt", "Selection\tBegin File\tFile Offset (s)\n")
        w.datei("nacht/notiz.txt", "Text")
        w.datei("nacht/tief/b.flac")

        val oben = StapelSuche.suche(w, unterordner = false)
        assertEquals(listOf("a.wav" to StapelArt.AUFNAHME, "s2.zip" to StapelArt.PIROL_SESSION), oben.map { it.pfad.name to it.art })

        val alle = StapelSuche.suche(w, unterordner = true).associateBy { it.pfad.name }
        assertEquals(setOf("a.wav", "s2.zip", "s1", "20261024T003000Z-401005.wav", "b.flac"), alle.keys)
        assertEquals(StapelArt.PIROL_SESSION, alle.getValue("s1").art)
        val sitta = alle.getValue("20261024T003000Z-401005.wav")
        assertEquals(StapelArt.SITTA_AUFNAHME, sitta.art)
        assertEquals(listOf("20261024T003000Z-401005-ortung.Table.1.selections.txt"), sitta.sittaTabellen.map { it.name })
        // Ohne startedAt bzw. bei normalen Aufnahmen: Dateidatum
        assertEquals(true, alle.getValue("a.wav").zeitAusDateidatum)
        assertEquals(true, alle.getValue("s1").zeitAusDateidatum)
        assertEquals(false, sitta.zeitAusDateidatum)
    }

    @Test
    fun `alte Ortung ohne Zusatz faellt weg, wenn die neue daneben liegt`() {
        val t = listOf(
            File("20261019T060632Z-401005.Table.1.selections.txt"),
            File("20261019T060632Z-401005-ortung.Table.1.selections.txt"),
            File("20261019T060632Z-401005-klassifizierung.Table.1.selections.txt"),
            File("20261019T070000Z-401005.Table.1.selections.txt")              // ohne neue Ortung: bleibt
        )
        assertEquals(
            listOf("20261019T060632Z-401005-ortung", "20261019T060632Z-401005-klassifizierung", "20261019T070000Z-401005"),
            StapelSuche.ohneAlteOrtung(t).map { it.name.substringBefore(".Table.") }
        )
    }

    @Test
    fun `doppelte Stunde der Zeitumstellung zeigt den UTC-Versatz`() {
        val zone = ZoneId.of("Europe/Zurich")
        // 25.10.2026: 00:30Z = 02:30 MESZ, 01:30Z = 02:30 MEZ
        fun eintrag(name: String) = StapelSuche.sittaZeit(name, zone)!!.let {
            StapelEintrag(File(name), StapelArt.SITTA_AUFNAHME, zeitpunkt = it.toLocalDateTime(), zeitVersatz = it.offset)
        }
        assertEquals("25.10.2026 02:30 (UTC+2)", StapelSuche.zeitText(eintrag("20261025T003000Z-401005.wav"), zone))
        assertEquals("25.10.2026 02:30 (UTC+1)", StapelSuche.zeitText(eintrag("20261025T013000Z-401005.wav"), zone))
        // ausserhalb der doppelten Stunde ohne Zusatz
        assertEquals("25.10.2026 04:00", StapelSuche.zeitText(eintrag("20261025T030000Z-401005.wav"), zone))
        assertEquals("", StapelSuche.zeitText(StapelEintrag(File("x.wav"), StapelArt.AUFNAHME), zone))
    }

    @Test
    fun `Beginn aus session json und Sitta-Name`() {
        // startedAt traegt die Ortszeit mit Offset: diese Uhrzeit gilt
        assertEquals(
            LocalDateTime.of(2026, 5, 12, 5, 41, 7),
            StapelSuche.sessionBeginn("""{"sessionId":"x","startedAt":"2026-05-12T05:41:07.250+02:00"}""")?.withNano(0)
        )
        assertNull(StapelSuche.sessionBeginn("{}"))
        // Sitta: UTC im Namen, Zuerich im Oktober = UTC+2
        assertEquals(
            LocalDateTime.of(2026, 10, 24, 2, 30, 0),
            StapelSuche.sittaBeginn("20261024T003000Z-401005.wav", ZoneId.of("Europe/Zurich"))
        )
    }
}
