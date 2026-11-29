package ch.etasystems.amsel.core.classifier

import kotlin.test.Test
import kotlin.test.assertEquals

class KanalZusammenfuehrungTest {

    private fun t(art: String, konf: Float, von: Float = 0f) = ClassifierResult(art, konf, von, von + 3f, art.substringBefore('_'))

    private val kanaele = listOf(
        listOf(t("Erithacus rubecula_Robin", 0.8f), t("Turdus merula_Blackbird", 0.6f), t("Certhia americana_Brown Creeper", 0.1f)),
        listOf(t("Erithacus rubecula_Robin", 0.7f), t("Turdus merula_Blackbird", 0.2f), t("Parus major_Great Tit", 0.1f)),
        listOf(t("Erithacus rubecula_Robin", 0.4f), t("Certhia americana_Brown Creeper", 0.55f), t("Parus major_Great Tit", 0.05f))
    )

    @Test
    fun `ab 2 Kanaelen gilt der zweithoechste Wert`() {
        val r = KanalZusammenfuehrung.fuehreZusammen(kanaele, mindestens = 2, minConfidence = 0.5f)
        // Rotkehlchen: 0.8/0.7/0.4 -> 0.7 (erkannt); Amsel 0.6/0.2/0 -> 0.2; Baumlaeufer 0.1/0/0.55 -> 0.1
        // Nur eine Art ueber der Schwelle: auf 3 Kandidaten auffuellen, absteigend
        assertEquals(listOf("Erithacus rubecula_Robin" to 0.7f, "Turdus merula_Blackbird" to 0.2f, "Certhia americana_Brown Creeper" to 0.1f),
            r.map { it.species to it.confidence })
        assertEquals(0f, r[0].startTime); assertEquals(3f, r[0].endTime)
    }

    @Test
    fun `ab 1 Kanal ist die Vereinigung, ueber alle Kanaele mehr als Kanalzahl`() {
        val r = KanalZusammenfuehrung.fuehreZusammen(kanaele, mindestens = 1, minConfidence = 0.5f)
        assertEquals(listOf("Erithacus rubecula_Robin" to 0.8f, "Turdus merula_Blackbird" to 0.6f, "Certhia americana_Brown Creeper" to 0.55f),
            r.map { it.species to it.confidence })
        // mindestens groesser als Kanalzahl: alle Kanaele muessen es haben
        val alle = KanalZusammenfuehrung.fuehreZusammen(kanaele, mindestens = 9, minConfidence = 0.3f)
        assertEquals("Erithacus rubecula_Robin" to 0.4f, alle[0].species to alle[0].confidence)
    }

    @Test
    fun `Fenster bleiben getrennt, ein Kanal unveraendert`() {
        val zwei = listOf(listOf(t("A_a", 0.9f, 0f), t("A_a", 0.9f, 3f)), listOf(t("A_a", 0.8f, 3f)))
        val r = KanalZusammenfuehrung.fuehreZusammen(zwei, mindestens = 2, minConfidence = 0.5f)
        assertEquals(listOf(0f to 0f, 3f to 0.8f), r.map { it.startTime to it.confidence })
        assertEquals(kanaele[0], KanalZusammenfuehrung.fuehreZusammen(listOf(kanaele[0]), 2, 0.5f))
    }
}
