package ch.etasystems.amsel.core.uebersicht

import java.io.File
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Synthetische Erkennungen, keine echten Aufnahmen oder Koordinaten. */
class UebersichtFilterTest {

    private fun e(art: String, konf: Float, tag: Int, geraet: String = "G1") = ArtErkennung(
        projekt = File("x.amsel.json"), annotationId = "$art-$konf-$tag", audioFileId = "a", dateiName = "a.wav",
        artSchluessel = art, artName = art, wissName = art, kandidat = art, geraet = geraet,
        tag = LocalDate.of(2026, 5, tag), uhrzeit = null, startSec = 0f, endSec = 3f,
        konfidenz = konf, status = ArtStatus.OFFEN, ort = null, ortName = ""
    )

    private val arten = ArtenUebersicht.gruppiere(
        listOf(
            e("Amsel", 0.9f, 1), e("Amsel", 0.3f, 2), e("Amsel", 0.5f, 2), e("Amsel", 0.8f, 3),
            e("Buchfink", 0.95f, 1),
            e("Zilpzalp", 0.2f, 1), e("Zilpzalp", 0.6f, 1),
            e("Kauz", 0f, 4)   // ohne Konfidenz
        )
    )

    @Test
    fun `ohne Filter alles nach Name`() {
        assertEquals(listOf("Amsel", "Buchfink", "Kauz", "Zilpzalp"), UebersichtFilter().anwenden(arten).map { it.name })
    }

    @Test
    fun `Konfidenz blendet Erkennungen und leere Tage aus`() {
        val r = UebersichtFilter(minKonfidenz = 0.7f).anwenden(arten)
        assertEquals(listOf("Amsel", "Buchfink"), r.map { it.name })
        val amsel = r[0]
        assertEquals(2, amsel.anzahl)
        assertEquals(listOf(1, 3), amsel.gruppen.map { it.tag!!.dayOfMonth })   // Tag 2 hat nichts ab 70 %
    }

    @Test
    fun `obere Grenze ausschliesslich, ohne Konfidenz faellt bei aktivem Filter weg`() {
        val r = UebersichtFilter(maxKonfidenz = 0.5f).anwenden(arten)
        assertEquals(listOf("Amsel", "Zilpzalp"), r.map { it.name })
        assertEquals(listOf(0.3f), r[0].erkennungen.map { it.konfidenz })   // 0.5 liegt nicht mehr darunter
    }

    @Test
    fun `Haeufigkeit zaehlt alle Erkennungen der Art, auch bei Konfidenzfilter`() {
        // Amsel hat 4 Erkennungen, sichtbar bleiben ab 70 % nur 2: sie zaehlt trotzdem als haeufig
        val r = UebersichtFilter(minKonfidenz = 0.7f, minAnzahl = 3).anwenden(arten)
        assertEquals(listOf("Amsel"), r.map { it.name })
        val einzel = UebersichtFilter(maxAnzahl = 1).anwenden(arten)
        assertEquals(listOf("Buchfink", "Kauz"), einzel.map { it.name })
    }

    @Test
    fun `Sortierung nach Haeufigkeit und Konfidenz`() {
        assertEquals(
            listOf("Amsel", "Zilpzalp", "Buchfink", "Kauz"),
            UebersichtFilter(sortierung = UebersichtSortierung.HAEUFIGKEIT).anwenden(arten).map { it.name }
        )
        assertEquals(
            listOf("Buchfink", "Amsel", "Zilpzalp", "Kauz"),
            UebersichtFilter(sortierung = UebersichtSortierung.KONFIDENZ).anwenden(arten).map { it.name }
        )
        assertTrue(!UebersichtFilter(sortierung = UebersichtSortierung.KONFIDENZ).aktiv)
    }
}
