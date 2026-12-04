package ch.etasystems.amsel.core.hilfe

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Markdown-Leser der Hilfe: Bausteine, Text-Auszeichnung, Suche, Neuerungen je Version. */
class AnleitungTest {

    @Test
    fun `Bausteine werden erkannt`() {
        val md = """
            # Titel

            ## 1. Erstes

            Ein **fetter** Absatz mit `Code` und [Link](https://x.y)
            ueber zwei Zeilen.

            ### Unterkapitel
            - Punkt eins
              Fortsetzung
              - eingerueckt
            1. Nummer

            | Taste | Funktion |
            |-------|----------|
            | J | bestaetigen |

            ```
            code zeile
            ```
            ---
            ## 2. Zweites
            Text
        """.trimIndent()
        val k = Anleitung.kapitel(md)
        assertEquals(listOf("1. Erstes", "2. Zweites"), k.map { it.titel })
        val b = k[0].bloecke
        val absatz = b[0] as Block.Absatz
        assertEquals("Ein fetter Absatz mit Code und Link ueber zwei Zeilen.", absatz.teile.joinToString("") { it.text })
        assertTrue(absatz.teile.any { it.fett && it.text == "fetter" })
        assertTrue(absatz.teile.any { it.code && it.text == "Code" })
        assertEquals(Block.Ueberschrift(3, "Unterkapitel"), b[1])
        val p1 = b[2] as Block.Punkt
        assertEquals("•", p1.marke); assertEquals(0, p1.tiefe)
        assertEquals("Punkt eins Fortsetzung", p1.teile.joinToString("") { it.text })
        assertEquals(1, (b[3] as Block.Punkt).tiefe)
        assertEquals("1.", (b[4] as Block.Punkt).marke)
        val t = b[5] as Block.Tabelle
        assertEquals(listOf("Taste", "Funktion"), t.kopf.map { z -> z.joinToString("") { it.text } })
        assertEquals(1, t.zeilen.size)
        assertEquals(Block.Code("code zeile"), b[6])
        assertEquals(Block.Trenner, b[7])
    }

    @Test
    fun `Suche und Neuerungen`() {
        val k = Anleitung.kapitel("## A\nAmsel singt\n## B\nKauz ruft\n")
        assertEquals(listOf("B"), Anleitung.suchen(k, "KAUZ").map { it.titel })
        assertEquals(2, Anleitung.suchen(k, " ").size)
        val log = "# Changelog\n\n## [0.0.13] — x\n- neu 13\n\n## [0.0.12] — y\n- neu 12\n"
        assertEquals("## [0.0.12] — y\n- neu 12", Anleitung.aenderungenZu(log, "0.0.12"))
        assertTrue("neu 13" in Anleitung.aenderungenZu(log, "dev"))   // unbekannt: neueste
    }

    @Test
    fun `echte Bedienungsanleitung und Changelog lassen sich lesen`() {
        val md = File("Bedienungsanleitung.md").readText()
        val k = Anleitung.kapitel(md)
        assertTrue(k.size >= 20, "nur ${k.size} Kapitel")
        val tasten = assertNotNull(k.firstOrNull { "tastatur" in it.titel.lowercase() })
        val tabelle = tasten.bloecke.filterIsInstance<Block.Tabelle>().single()
        assertTrue(tabelle.zeilen.any { z -> z.first().joinToString("") { it.text } == "J" })
        // nichts von der Auszeichnung bleibt im Text stehen
        val alles = k.joinToString("\n") { it.suchtext }
        assertTrue("**" !in alles, "fett nicht aufgeloest")
        assertTrue("](" !in alles, "Link nicht aufgeloest")
        val neu = Anleitung.kapitel(Anleitung.aenderungenZu(File("CHANGELOG.md").readText(), "0.0.13"))
        assertTrue(neu.first().titel.startsWith("[0.0.13]"))
    }
}
