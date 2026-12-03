package ch.etasystems.amsel.core.uebersicht

import java.util.Locale

/** Reihenfolge der Arten in der Artenuebersicht. */
enum class UebersichtSortierung(val text: String) {
    NAME("Name"), HAEUFIGKEIT("Häufigkeit"), KONFIDENZ("Konfidenz")
}

/**
 * Filter der Artenuebersicht nach Konfidenz der einzelnen Erkennung und Haeufigkeit der Art.
 *
 * Die Haeufigkeit zaehlt alle eingelesenen Erkennungen der Art (ueber alle Projekte, Tage und
 * Geraete), unabhaengig von Konfidenz und Status: "Einzelfund" heisst, die Art kommt im ganzen
 * Ordner nur so oft vor. Die Konfidenz blendet einzelne Erkennungen aus; Tage und Geraete ohne
 * verbleibende Erkennung fallen weg, Zaehler und "Beste" gelten dann fuer das Sichtbare.
 */
data class UebersichtFilter(
    /** Untere Grenze der Konfidenz (0..1), einschliesslich */
    val minKonfidenz: Float = 0f,
    /** Obere Grenze der Konfidenz (0..1), ausschliesslich ausser bei 1 */
    val maxKonfidenz: Float = 1f,
    /** Art erscheint nur mit mindestens so vielen Erkennungen */
    val minAnzahl: Int = 1,
    /** Art erscheint nur mit hoechstens so vielen Erkennungen; [OHNE_GRENZE] = keine Grenze */
    val maxAnzahl: Int = OHNE_GRENZE,
    val sortierung: UebersichtSortierung = UebersichtSortierung.NAME
) {
    val konfidenzAktiv: Boolean get() = minKonfidenz > 0f || maxKonfidenz < 1f
    val anzahlAktiv: Boolean get() = minAnzahl > 1 || maxAnzahl != OHNE_GRENZE

    /** true, wenn der Filter etwas ausblendet (die Sortierung blendet nichts aus). */
    val aktiv: Boolean get() = konfidenzAktiv || anzahlAktiv

    /** Ohne Konfidenz (z.B. PIROL-Episode ohne Wert) nur, solange kein Konfidenzfilter gilt. */
    fun passtKonfidenz(k: Float): Boolean {
        if (!konfidenzAktiv) return true
        if (k <= 0f) return false
        return k >= minKonfidenz && (k < maxKonfidenz || maxKonfidenz >= 1f)
    }

    /** Arten, die den Filter passieren, in der gewaehlten Reihenfolge. */
    fun anwenden(arten: List<ArtZeile>): List<ArtZeile> {
        val gefiltert = if (!aktiv) arten else arten.mapNotNull { art ->
            if (anzahlAktiv && (art.anzahl < minAnzahl || art.anzahl > maxAnzahl)) return@mapNotNull null
            if (!konfidenzAktiv) return@mapNotNull art
            val gruppen = art.gruppen.mapNotNull { g ->
                val rest = g.erkennungen.filter { passtKonfidenz(it.konfidenz) }
                if (rest.isEmpty()) null else g.copy(erkennungen = rest)
            }
            if (gruppen.isEmpty()) null else art.copy(gruppen = gruppen)
        }
        return when (sortierung) {
            UebersichtSortierung.NAME -> gefiltert.sortedBy { it.name.lowercase(Locale.ROOT) }
            UebersichtSortierung.HAEUFIGKEIT -> gefiltert.sortedWith(compareByDescending<ArtZeile> { it.anzahl }.thenBy { it.name.lowercase(Locale.ROOT) })
            UebersichtSortierung.KONFIDENZ -> gefiltert.sortedWith(compareByDescending<ArtZeile> { it.besteKonfidenz }.thenBy { it.name.lowercase(Locale.ROOT) })
        }
    }

    companion object {
        const val OHNE_GRENZE = Int.MAX_VALUE
    }
}
