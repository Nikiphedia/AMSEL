package ch.etasystems.amsel.ui.annotation

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import ch.etasystems.amsel.core.classifier.ClassifierResult
import ch.etasystems.amsel.core.classifier.FensterZusammenfassung
import ch.etasystems.amsel.core.filter.FestePresets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Listenfilter, Sprung der Schnellkontrolle und Zusammenfassen ueberlappender Fenster. */
class ListenFilterTest {

    private fun erkennung(
        id: String, art: String, konf: Float?, start: Float,
        verified: Boolean = false, rejected: Boolean = false
    ) = Annotation(
        id = id,
        label = if (konf != null) "$art (${(konf * 100).toInt()}%)" else art,
        isBirdNetDetection = true,
        startTimeSec = start, endTimeSec = start + 3f, lowFreqHz = 1000f, highFreqHz = 8000f,
        candidates = listOf(SpeciesCandidate(species = art, scientificName = art, confidence = konf ?: 0f,
            verified = verified, rejected = rejected))
    )

    // 5x Amsel (90..50 %), 1x Kohlmeise 30 %, 1x Episode ohne Konfidenz, 1 bestaetigt, 1 verworfen
    private val liste = listOf(
        erkennung("a1", "Turdus merula", 0.9f, 0f, verified = true),
        erkennung("a2", "Turdus merula", 0.8f, 3f),
        erkennung("a3", "Turdus merula", 0.7f, 6f),
        erkennung("a4", "Turdus merula", 0.6f, 9f, rejected = true),
        erkennung("a5", "Turdus merula", 0.5f, 12f),
        erkennung("k1", "Parus major", 0.3f, 15f),
        erkennung("e1", "Sylvia atricapilla", null, 18f)
    )

    private fun ids(f: ListenFilter) = f.anwenden(liste).map { it.id }

    @Test
    fun `ohne Filter alles`() {
        assertEquals(liste, ListenFilter().anwenden(liste))
        assertEquals("Alle", vorlagenName(ListenFilter()))
    }

    @Test
    fun `Konfidenz - Grenzen und Erkennungen ohne Wert`() {
        assertEquals(listOf("a1", "a2", "a3"), ids(ListenFilter(minKonfidenz = 0.7f)))
        // obere Grenze ausschliesslich: 70 % gehoert zu "Sicher", nicht zu "Mittel"
        assertEquals(listOf("a4", "a5"), ids(ListenFilter(minKonfidenz = 0.4f, maxKonfidenz = 0.7f)))
        // ohne Konfidenz faellt bei aktivem Konfidenzfilter weg, sonst bleibt sie
        assertTrue("e1" !in ids(ListenFilter(maxKonfidenz = 0.4f)))
        assertTrue("e1" in ids(ListenFilter(status = StatusFilter.OFFEN)))
    }

    @Test
    fun `Status`() {
        assertEquals(listOf("a1"), ids(ListenFilter(status = StatusFilter.BESTAETIGT)))
        assertEquals(listOf("a4"), ids(ListenFilter(status = StatusFilter.VERWORFEN)))
        assertEquals(listOf("a2", "a3", "a5", "k1", "e1"), ids(ListenFilter(status = StatusFilter.OFFEN)))
    }

    @Test
    fun `Haeufigkeit zaehlt alle Erkennungen der Art, auch gefilterte`() {
        assertEquals(listOf("a1", "a2", "a3", "a4", "a5"), ids(ListenFilter(minAnzahl = 5)))
        assertEquals(listOf("k1", "e1"), ids(ListenFilter(maxAnzahl = 2)))
        // Amsel hat 5, auch wenn nur 3 davon offen sind: kein Einzelfund
        assertEquals(listOf("k1", "e1"), ids(ListenFilter(status = StatusFilter.OFFEN, maxAnzahl = 2)))
    }

    @Test
    fun `Vorlagen sind eindeutig und erkennbar`() {
        val namen = ListenFilter.VORLAGEN.map { it.first }
        assertEquals(namen.size, namen.toSet().size)
        assertEquals(ListenFilter.VORLAGEN.size, ListenFilter.VORLAGEN.map { it.second }.toSet().size)
        for ((name, f) in ListenFilter.VORLAGEN) assertEquals(name, vorlagenName(f))
        assertEquals("Eigener Filter", vorlagenName(ListenFilter(minKonfidenz = 0.55f)))
    }

    @Test
    fun `Sprung nach Bestaetigen im Filter Offene`() {
        val f = ListenFilter(status = StatusFilter.OFFEN)
        val vorher = f.anwenden(liste)
        // a2 bestaetigt: faellt aus "Offene", naechste ist a3
        val danach = f.anwenden(liste.map { if (it.id == "a2") it.copy(candidates = it.candidates.map { c -> c.copy(verified = true) }) else it })
        assertEquals("a3", ListenSprung.naechste(vorher, danach, "a2")?.id)
        // letzte: zyklisch von vorne
        assertEquals("a2", ListenSprung.naechste(vorher, vorher, "e1")?.id)
        // nichts mehr uebrig
        assertNull(ListenSprung.naechste(vorher.take(1), emptyList(), "a2"))
    }

    @Test
    fun `ueberlappende Fenster derselben Art werden eine Erkennung`() {
        val amsel = { s: Float, k: Float -> ClassifierResult("Amsel", k, s, s + 3f, "Turdus merula", "birdnet-v3") }
        val treffer = listOf(amsel(0f, 0.4f), amsel(1f, 0.9f), amsel(2f, 0.5f), amsel(7f, 0.3f),
            ClassifierResult("Kohlmeise", 0.6f, 1f, 4f, "Parus major", "birdnet-v3"))
        val z = FensterZusammenfassung.fasseZusammen(treffer).sortedBy { it.species + it.startTime }
        assertEquals(3, z.size)
        val lang = z.first { it.species == "Amsel" && it.startTime == 0f }
        assertEquals(5f, lang.endTime)
        assertEquals(0.9f, lang.confidence)
        assertEquals(7f, z.first { it.species == "Amsel" && it.startTime == 7f }.startTime)
        // Fenster, die nur aneinanderstossen (Schritt = Fenster), bleiben getrennt
        assertEquals(2, FensterZusammenfassung.fasseZusammen(listOf(amsel(0f, 0.5f), amsel(3f, 0.5f))).size)
    }

    @Test
    fun `feste Filter-Presets sind aktiv und im Vogelbereich`() {
        for ((_, c) in FestePresets.ALLE) {
            assertTrue(c.isActive)
            assertTrue(c.bandpassLowHz >= 100f && c.bandpassHighHz <= 16000f && c.bandpassLowHz < c.bandpassHighHz)
        }
    }

    @Test
    fun `Ueberlappung in einem Durchlauf wie der paarweise Vergleich`() {
        val rnd = kotlin.random.Random(11)
        repeat(2000) { fall ->
            val n = rnd.nextInt(0, 12)
            val liste = List(n) { i ->
                // ganzzahlige Zeiten: viele gleiche Beginne und Beruehrungen (Ende = Beginn)
                val start = rnd.nextInt(0, 10).toFloat()
                Annotation(id = "a$i", label = "x", startTimeSec = start, endTimeSec = start + rnd.nextInt(0, 4),
                    lowFreqHz = 0f, highFreqHz = 1f)
            }
            // Referenz: das bisherige paarweise Verfahren aus AnnotationPanel
            val paarweise = HashSet<String>()
            val sorted = liste.sortedBy { it.startTimeSec }
            for (i in sorted.indices) for (j in i + 1 until sorted.size) {
                if (sorted[j].startTimeSec < sorted[i].endTimeSec) { paarweise += sorted[i].id; paarweise += sorted[j].id } else break
            }
            assertEquals(paarweise, ueberlappendeIds(liste), "Fall $fall: $liste")
        }
    }
}
