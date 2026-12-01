package ch.etasystems.amsel.ui.annotation

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.classifier.ModellVergleich

/** Status-Auswahl im Listenfilter. */
enum class StatusFilter(val text: String) {
    ALLE("Alle"), OFFEN("Offen"), BESTAETIGT("Bestätigt"), VERWORFEN("Verworfen")
}

/** Reihenfolge der Arten in der Liste. */
enum class ArtSortierung(val text: String) {
    KONFIDENZ("Konfidenz"), HAEUFIGKEIT("Häufigkeit"), NAME("Name")
}

/**
 * Filter der Erkennungsliste: Konfidenz, Status und Haeufigkeit der Art (Anzahl Erkennungen).
 * Gilt fuer die Liste und fuer das Springen zur naechsten Erkennung (Tasten J/N, Strg+Pfeil).
 */
data class ListenFilter(
    /** Untere Grenze der Konfidenz (0..1), einschliesslich */
    val minKonfidenz: Float = 0f,
    /** Obere Grenze der Konfidenz (0..1), ausschliesslich ausser bei 1 */
    val maxKonfidenz: Float = 1f,
    val status: StatusFilter = StatusFilter.ALLE,
    /** Art erscheint nur mit mindestens so vielen Erkennungen */
    val minAnzahl: Int = 1,
    /** Art erscheint nur mit hoechstens so vielen Erkennungen; [OHNE_GRENZE] = keine Grenze */
    val maxAnzahl: Int = OHNE_GRENZE,
    val sortierung: ArtSortierung = ArtSortierung.KONFIDENZ
) {
    val konfidenzAktiv: Boolean get() = minKonfidenz > 0f || maxKonfidenz < 1f
    val anzahlAktiv: Boolean get() = minAnzahl > 1 || maxAnzahl != OHNE_GRENZE

    /** true, wenn der Filter Erkennungen ausblendet (die Sortierung blendet nichts aus). */
    val aktiv: Boolean get() = konfidenzAktiv || anzahlAktiv || status != StatusFilter.ALLE

    /**
     * Erkennungen, die den Filter passieren. Die Haeufigkeit zaehlt alle Erkennungen der Art in
     * [annotationen], unabhaengig von Konfidenz und Status: "Einzelfund" heisst, die Art kommt
     * in der Aufnahme nur so oft vor.
     */
    fun anwenden(annotationen: List<Annotation>): List<Annotation> {
        if (!aktiv) return annotationen
        val anzahlJeArt = if (anzahlAktiv) annotationen.groupingBy { artSchluessel(it) }.eachCount() else emptyMap()
        return annotationen.filter { a ->
            passtStatus(a) && passtKonfidenz(a) &&
                (!anzahlAktiv || (anzahlJeArt[artSchluessel(a)] ?: 0).let { it >= minAnzahl && it <= maxAnzahl })
        }
    }

    private fun passtStatus(a: Annotation) = when (status) {
        StatusFilter.ALLE -> true
        StatusFilter.OFFEN -> a.isPending
        StatusFilter.BESTAETIGT -> a.verified
        StatusFilter.VERWORFEN -> a.rejected
    }

    /** Ohne Konfidenz (manuell, PIROL-Episode ohne Wert) nur, solange kein Konfidenzfilter gilt. */
    private fun passtKonfidenz(a: Annotation): Boolean {
        if (!konfidenzAktiv) return true
        val k = konfidenz(a) ?: return false
        return k >= minKonfidenz && (k < maxKonfidenz || maxKonfidenz >= 1f)
    }

    companion object {
        const val OHNE_GRENZE = Int.MAX_VALUE

        /** Feste Vorlagen (Name, Filter). Die erste ist "kein Filter". */
        val VORLAGEN: List<Pair<String, ListenFilter>> = listOf(
            "Alle" to ListenFilter(),
            "Offene" to ListenFilter(status = StatusFilter.OFFEN),
            "Sicher (ab 70 %)" to ListenFilter(minKonfidenz = 0.7f),
            "Mittel (40 bis 70 %)" to ListenFilter(minKonfidenz = 0.4f, maxKonfidenz = 0.7f),
            "Unsicher (unter 40 %)" to ListenFilter(maxKonfidenz = 0.4f),
            "Offen und unsicher (unter 50 %)" to ListenFilter(status = StatusFilter.OFFEN, maxKonfidenz = 0.5f),
            "Häufige Arten (ab 5)" to ListenFilter(minAnzahl = 5, sortierung = ArtSortierung.HAEUFIGKEIT),
            "Einzelfunde (1 bis 2)" to ListenFilter(maxAnzahl = 2),
            "Bestätigte" to ListenFilter(status = StatusFilter.BESTAETIGT),
            "Verworfene" to ListenFilter(status = StatusFilter.VERWORFEN)
        )

        /** Gruppenschluessel der Liste: Art ohne Prozent, manuelle Markierungen zusammen. */
        fun artSchluessel(a: Annotation): String =
            if (a.isBirdNetDetection) extractSpeciesKey(a.label) else "Manuelle Markierungen"

        /** Konfidenz der Erkennung (Hauptkandidat, sonst Prozent im Label); null = keine. */
        fun konfidenz(a: Annotation): Float? =
            ModellVergleich.hauptKandidat(a)?.confidence?.takeIf { it > 0f }
                ?: extractConfidence(a.label).takeIf { it > 0f }
    }
}

/** Sprungziel der Schnellkontrolle nach Bestaetigen oder Verwerfen. */
object ListenSprung {
    /**
     * Die naechste Erkennung nach [aktivId]: in der Reihenfolge von [vorher] die erste folgende,
     * die in [danach] (Filter nach der Aenderung) noch vorkommt; am Ende zyklisch von vorne.
     * null, wenn ausser der aktiven keine mehr uebrig ist.
     */
    fun naechste(vorher: List<Annotation>, danach: List<Annotation>, aktivId: String): Annotation? {
        val uebrig = danach.associateBy { it.id }
        val idx = vorher.indexOfFirst { it.id == aktivId }
        if (idx >= 0) {
            vorher.drop(idx + 1).firstOrNull { it.id in uebrig }?.let { return uebrig.getValue(it.id) }
        }
        return danach.firstOrNull { it.id != aktivId }
    }
}
