package ch.etasystems.amsel.core.importer

import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** Synthetische Dateien, keine echten Aufnahmen. */
class VorauslesenTest {

    @Test
    fun `Dateien eines Eintrags und vollstaendiges Lesen`() {
        val w = Files.createTempDirectory("amsel-voraus").toFile().apply { deleteOnExit() }
        val aufnahme = File(w, "20261019T060632Z-401005.wav").apply { writeBytes(ByteArray(10_000_123)) }
        val tabelle = File(w, "20261019T060632Z-401005-ortung.Table.1.selections.txt").apply { writeText("x") }
        val session = File(w, "s1").apply { mkdirs() }
        File(session, "session.json").writeText("{}")
        File(session, "memos").mkdirs(); File(session, "memos/m.wav").writeBytes(ByteArray(5))

        val sitta = StapelEintrag(aufnahme, StapelArt.SITTA_AUFNAHME, listOf(tabelle))
        assertEquals(listOf(aufnahme, tabelle), Vorauslesen.dateien(sitta))
        assertEquals(10_000_124L, runBlocking { Vorauslesen.lese(Vorauslesen.dateien(sitta)) })

        val pirol = StapelEintrag(session, StapelArt.PIROL_SESSION)
        assertEquals(listOf("m.wav", "session.json"), Vorauslesen.dateien(pirol).map { it.name })
        // Fehlende Datei: wird ausgelassen, kein Fehler
        assertEquals(0L, runBlocking { Vorauslesen.lese(listOf(File(w, "fehlt.wav"))) })
    }
}
