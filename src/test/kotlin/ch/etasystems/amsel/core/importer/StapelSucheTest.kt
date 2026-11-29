package ch.etasystems.amsel.core.importer

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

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
    }
}
