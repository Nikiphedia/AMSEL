package ch.etasystems.amsel.ui.compare

import ch.etasystems.amsel.core.annotation.Annotation

/**
 * Annotationen der aktiven Datei und Zaehler je geladener Datei fuer den UI-State.
 *
 * combine() im ViewModel laeuft bei jeder Aenderung eines Managers (Zoom, Blaettern, Wiedergabe,
 * Statuszeile). Vorher filterte es dabei jedes Mal alle Annotationen und zaehlte je geladener Datei
 * noch einmal alle durch (Dateien x Annotationen). Ausserdem war die gefilterte Liste jedes Mal eine
 * neue Instanz: der Vergleich des UI-States (StateFlow) verglich dann alle Eintraege einzeln.
 * Hier wird nur neu gerechnet, wenn sich die Annotationen (Instanz), die aktive Datei oder die
 * geladenen Dateien aendern; sonst kommen dieselben Instanzen zurueck.
 *
 * Nicht threadsicher: nur aus einer Flow-Sammlung heraus benutzen.
 */
internal class DateiAnsicht {

    data class Ergebnis(
        /** Annotationen der aktiven Datei, dazu die ohne Datei-Zuordnung */
        val annotationen: List<Annotation>,
        /** je geladener Datei: (Anzahl, davon bestaetigt) */
        val zaehler: Map<String, Pair<Int, Int>>
    )

    private var alle: List<Annotation>? = null
    private var aktiv: String? = null
    private var dateien: Set<String>? = null
    private var ergebnis = Ergebnis(emptyList(), emptyMap())

    fun berechne(alle: List<Annotation>, aktiveDateiId: String?, geladen: Set<String>): Ergebnis {
        val gleicheAnnotationen = alle === this.alle
        if (gleicheAnnotationen && aktiveDateiId == aktiv && geladen == dateien) return ergebnis

        val aktivId = aktiveDateiId ?: ""
        val gefiltert = if (gleicheAnnotationen && aktiveDateiId == aktiv) ergebnis.annotationen
            else alle.filter { it.audioFileId == aktivId || it.audioFileId.isEmpty() }

        // Ein Durchlauf: Zaehler je Datei-ID; ohne Zuordnung zaehlt zur aktiven Datei
        val anzahl = HashMap<String, IntArray>()
        for (a in alle) {
            val id = a.audioFileId.ifEmpty { aktiveDateiId ?: continue }
            val z = anzahl.getOrPut(id) { IntArray(2) }
            z[0]++
            if (a.verified) z[1]++
        }
        val zaehler = geladen.associateWith { id -> anzahl[id]?.let { it[0] to it[1] } ?: (0 to 0) }

        this.alle = alle
        aktiv = aktiveDateiId
        dateien = geladen
        // Gleiche Zaehler: alte Instanz behalten (schneller Vergleich im UI-State)
        ergebnis = Ergebnis(gefiltert, if (zaehler == ergebnis.zaehler) ergebnis.zaehler else zaehler)
        return ergebnis
    }
}
