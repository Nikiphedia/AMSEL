package ch.etasystems.amsel.ui.compare

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class DateiAnsichtTest {

    private fun liste(n: Int, dateien: Int, seed: Int): List<Annotation> {
        val r = Random(seed)
        return List(n) { i ->
            val datei = r.nextInt(dateien + 1).let { if (it == dateien) "" else "d$it" }
            val s = r.nextFloat() * 1000f
            Annotation(
                id = "a$i", label = "x", audioFileId = datei, startTimeSec = s, endTimeSec = s + 1f,
                lowFreqHz = 0f, highFreqHz = 1000f,
                candidates = listOf(SpeciesCandidate("Turdus_merula", "Amsel", 0.5f, verified = r.nextBoolean()))
            )
        }
    }

    /** Bisherige Rechnung aus combine() (vor DateiAnsicht) */
    private fun alt(alle: List<Annotation>, aktiv: String?, geladen: Set<String>) =
        alle.filter { it.audioFileId == (aktiv ?: "") || it.audioFileId.isEmpty() } to
            geladen.associateWith { id ->
                val f = alle.filter { it.audioFileId == id || (it.audioFileId.isEmpty() && id == aktiv) }
                f.size to f.count { it.verified }
            }

    @Test
    fun `gleiches Ergebnis wie die bisherige Rechnung`() {
        repeat(20) { seed ->
            val alle = liste(500, 4, seed)
            val geladen = setOf("d0", "d1", "d2", "d3", "d9")
            for (aktiv in listOf("d0", "d2", null, "d9")) {
                val e = DateiAnsicht().berechne(alle, aktiv, geladen)
                val (f, z) = alt(alle, aktiv, geladen)
                assertEquals(f, e.annotationen)
                assertEquals(z, e.zaehler)
            }
        }
    }

    @Test
    fun `ohne Aenderung kommen dieselben Instanzen zurueck`() {
        val alle = liste(300, 3, 1)
        val geladen = setOf("d0", "d1", "d2")
        val ansicht = DateiAnsicht()
        val a = ansicht.berechne(alle, "d1", geladen)
        val b = ansicht.berechne(alle, "d1", HashSet(geladen))
        assertSame(a.annotationen, b.annotationen)
        assertSame(a.zaehler, b.zaehler)
        // Andere Datei: andere Liste, Zaehler unveraendert dieselbe Instanz
        val c = ansicht.berechne(alle, "d2", geladen)
        assertNotSame(a.annotationen, c.annotationen)
        // Neue Annotationsliste (z.B. nach Bestaetigen): neu gerechnet
        val neu = alle.map { if (it.id == "a0") it.copy(candidates = it.candidates.map { k -> k.copy(verified = !k.verified) }) else it }
        val d = ansicht.berechne(neu, "d2", geladen)
        assertEquals(alt(neu, "d2", geladen).second, d.zaehler)
    }
}
