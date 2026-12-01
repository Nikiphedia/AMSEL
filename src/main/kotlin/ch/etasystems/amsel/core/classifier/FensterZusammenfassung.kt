package ch.etasystems.amsel.core.classifier

/**
 * Ueberlappende Scan-Fenster (Schritt kuerzer als das Fenster): ein Ruf liegt in mehreren Fenstern.
 * Treffer derselben Art und desselben Modells, deren Fenster sich ueberlappen, werden zu einem
 * Treffer ueber die ganze Spanne zusammengefasst, mit der hoechsten Konfidenz. Fenster, die nur
 * aneinanderstossen (Schritt = Fensterlaenge), bleiben getrennt wie bisher.
 */
object FensterZusammenfassung {

    fun fasseZusammen(treffer: List<ClassifierResult>): List<ClassifierResult> {
        val ergebnis = mutableListOf<ClassifierResult>()
        for ((_, gruppe) in treffer.groupBy { Triple(it.species, it.scientificName, it.modell) }) {
            var aktuell: ClassifierResult? = null
            for (t in gruppe.sortedBy { it.startTime }) {
                val a = aktuell
                aktuell = if (a != null && t.startTime < a.endTime) {
                    a.copy(endTime = maxOf(a.endTime, t.endTime), confidence = maxOf(a.confidence, t.confidence))
                } else {
                    a?.let { ergebnis += it }
                    t
                }
            }
            aktuell?.let { ergebnis += it }
        }
        return ergebnis.sortedByDescending { it.confidence }
    }
}
