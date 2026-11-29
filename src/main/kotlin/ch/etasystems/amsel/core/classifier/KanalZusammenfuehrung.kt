package ch.etasystems.amsel.core.classifier

/**
 * Mehrkanal-Scan: Treffer der einzeln klassifizierten Kanaele je Fenster zusammenfuehren.
 *
 * Regel: Konfidenz einer Art im Fenster = [mindestens]-hoechster Wert ueber die Kanaele
 * (fehlt die Art in einem Kanal, zaehlt dort 0). Damit gilt eine Art genau dann als erkannt, wenn
 * mindestens so viele Kanaele sie ueber der Schwelle haben. [mindestens] = 1 ist die Vereinigung
 * (bester Kanal). Der Zeitversatz zwischen den Mikrofonen (Millisekunden) ist gegen das 3-s-Fenster
 * vernachlaessigbar: gleiches Fenster = gleiches Ereignis.
 *
 * Gemessen (2026-11-29, Sitta 401005, 4 Kanaele, Schwelle 0.5): lautester Kanal 389 Treffer/10 Arten,
 * Vereinigung 456/23 (viele Fehlarten), ab 2 Kanaelen 399/8.
 *
 * Danach dieselbe Kandidatenwahl wie im Klassifikator: alle ueber der Schwelle (hoechstens 10),
 * sonst auf 3 auffuellen.
 */
object KanalZusammenfuehrung {

    private const val MAX_KANDIDATEN = 10
    private const val MIN_KANDIDATEN = 3

    fun fuehreZusammen(
        jeKanal: List<List<ClassifierResult>>,
        mindestens: Int,
        minConfidence: Float
    ): List<ClassifierResult> {
        if (jeKanal.isEmpty()) return emptyList()
        if (jeKanal.size == 1) return jeKanal[0]
        val k = mindestens.coerceIn(1, jeKanal.size)

        // Fenster -> Art -> Konfidenz je Kanal (Zeiten auf Millisekunden, gegen Rundungsrauschen)
        data class Fenster(val vonMs: Long, val bisMs: Long)
        fun ms(s: Float) = Math.round(s * 1000.0)
        val werte = LinkedHashMap<Fenster, LinkedHashMap<String, FloatArray>>()
        val vorlage = HashMap<Pair<Fenster, String>, ClassifierResult>()
        jeKanal.forEachIndexed { kanal, treffer ->
            for (t in treffer) {
                val f = Fenster(ms(t.startTime), ms(t.endTime))
                val art = t.species.ifEmpty { t.scientificName }
                val proKanal = werte.getOrPut(f) { LinkedHashMap() }.getOrPut(art) { FloatArray(jeKanal.size) }
                proKanal[kanal] = maxOf(proKanal[kanal], t.confidence)
                vorlage.putIfAbsent(f to art, t)
            }
        }

        val ergebnis = ArrayList<ClassifierResult>()
        for ((f, arten) in werte) {
            val sortiert = arten.map { (art, proKanal) ->
                art to proKanal.sortedArrayDescending()[k - 1]
            }.sortedByDescending { it.second }
            val ueber = sortiert.filter { it.second >= minConfidence }
            val gewaehlt = if (ueber.size >= MIN_KANDIDATEN) ueber.take(MAX_KANDIDATEN)
                else sortiert.take(MIN_KANDIDATEN.coerceAtLeast(ueber.size).coerceAtMost(MAX_KANDIDATEN))
            for ((art, konf) in gewaehlt) ergebnis += vorlage.getValue(f to art).copy(confidence = konf)
        }
        return ergebnis
    }
}
