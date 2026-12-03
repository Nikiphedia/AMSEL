package ch.etasystems.amsel.core.artenliste

import ch.etasystems.amsel.data.EigeneArtenlisten
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Listen-ID wie PIROL (Antwort 2026-12-02): Feld "id" massgebend, Datei immer `<id>.json`. Synthetische Listen. */
class ListenIdTest {

    private fun liste(id: String?, arten: String = "\"Turdus_merula\"") =
        """{"version": 4, ${if (id != null) "\"id\": \"$id\", " else ""}"name_de": "Test", "species": [$arten]}"""

    @Test
    fun `Feld id gilt vor dem Dateinamen, Abweichung gibt Hinweis`() {
        val ordner = Files.createTempDirectory("listen").toFile()
        try {
            File(ordner, "kopie.json").writeText(liste("garten"))
            File(ordner, "wald.json").writeText(liste(null))
            val r = EigeneArtenlisten.laden(ordner)
            assertEquals(listOf("garten", "wald"), r.listen.map { it.id }.sorted())
            assertTrue(r.hinweise.any { "kopie.json" in it && "garten" in it })
            assertFalse(r.hinweise.any { "wald.json" in it })
        } finally { ordner.deleteRecursively() }
    }

    @Test
    fun `gleiche ID in zwei Dateien wird nur einmal gelesen`() {
        val ordner = Files.createTempDirectory("listen").toFile()
        try {
            File(ordner, "a.json").writeText(liste("garten"))
            File(ordner, "garten.json").writeText(liste("garten", "\"Parus_major\""))
            val r = EigeneArtenlisten.laden(ordner)
            assertEquals(1, r.listen.size)
            assertTrue(r.hinweise.any { "ID \"garten\" schon in" in it })
        } finally { ordner.deleteRecursively() }
    }

    @Test
    fun `Speichern schreibt id-json und legt die abweichende Datei beiseite, Loeschen trifft beide Namen`() {
        val ordner = Files.createTempDirectory("listen").toFile()
        try {
            File(ordner, "kopie.json").writeText(liste("garten"))
            val l = EigeneArtenlisten.laden(ordner).listen.single()
            EigeneArtenlisten.speichern(ordner, l.copy(arten = l.arten + "Parus_major"))
            assertTrue(File(ordner, "garten.json").isFile)
            assertFalse(File(ordner, "kopie.json").exists())
            assertTrue(File(ordner, "kopie.json" + EigeneArtenlisten.ERSETZT).isFile)
            val neu = EigeneArtenlisten.laden(ordner)
            assertEquals(listOf("Parus_major", "Turdus_merula"), neu.listen.single().arten)
            assertTrue(neu.hinweise.isEmpty())

            File(ordner, "noch_eine.json").writeText(liste("wiese"))
            File(ordner, "wiese_kopie.json").writeText(liste("wiese"))   // Kopie gleicher ID: bleibt (Fable 1)
            val wiese = EigeneArtenlisten.laden(ordner).listen.single { it.id == "wiese" }
            assertTrue(EigeneArtenlisten.loeschen(wiese, ordner))
            assertFalse(File(ordner, "noch_eine.json").exists())
            assertTrue(File(ordner, "wiese_kopie.json").exists())
        } finally { ordner.deleteRecursively() }
    }
}
