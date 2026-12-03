package ch.etasystems.amsel.core.classifier

import ch.etasystems.amsel.core.annotation.Annotation

/**
 * Welches Modell eine Erkennung erzeugt hat und was ein neuer Scan ersetzen darf.
 *
 * Ein Scan ersetzt nur Erkennungen desselben Modells in derselben Datei, die noch offen sind
 * (weder bestaetigt noch abgelehnt noch unklar). Erkennungen anderer Modelle, anderer Dateien
 * und aus einer importierten Tabelle (PIROL, Sitta) bleiben; so lassen sich Modelle vergleichen.
 */
object ScanHerkunft {

    /** Modellart der Erkennung ("birdnet-v3", "perch-v2", ...); leer = nicht vermerkt. */
    fun modellArt(a: Annotation): String =
        a.candidates.firstOrNull { !it.isManual && it.modell.isNotEmpty() }?.modell.orEmpty()

    /** Aus einer Tabelle eingelesen (PIROL, Sitta), nicht von AMSEL gescannt. */
    fun importiert(a: Annotation): Boolean = a.zusatz.isNotEmpty() || a.ortung != null

    /** Aelterer AMSEL-Scan ohne Modellangabe (vor der Kennzeichnung der Kandidaten). */
    fun aelterScan(a: Annotation): Boolean = a.isBirdNetDetection && modellArt(a).isEmpty() && !importiert(a)

    /** Modellart zum Dateinamen aus der Modellauswahl. */
    fun artFuerDatei(dateiname: String): String =
        if (dateiname == "_python_bridge") ModellAdapterTabelle.ART_BIRDNET_PYTHON
        else ModellAdapterTabelle.fuerDatei(dateiname, OnnxBirdNetV3.modellOrdner()).art

    private fun gehoertZu(a: Annotation, dateiId: String, aktiveDateiId: String) =
        a.audioFileId.ifEmpty { aktiveDateiId } == dateiId

    /**
     * Darf ein Scan mit Modell [art] in Datei [dateiId] diese Erkennung ersetzen?
     * @param auchOhneModell aeltere AMSEL-Scans ohne Modellangabe ebenfalls ersetzen
     */
    fun ersetzbar(a: Annotation, dateiId: String, aktiveDateiId: String, art: String, auchOhneModell: Boolean): Boolean {
        if (!a.isBirdNetDetection || !gehoertZu(a, dateiId, aktiveDateiId)) return false
        if (a.verified || a.rejected || a.hasUncertain) return false
        val eigene = modellArt(a)
        return eigene == art || (auchOhneModell && aelterScan(a))
    }

    private fun art(label: String) = label.replace(Regex("\\s*\\(\\d+%\\)\\s*$"), "").trim()

    /**
     * Neue Erkennungen ohne die, die an derselben Stelle schon als bearbeitete Erkennung
     * (bestaetigt, abgelehnt, unklar) desselben Modells und derselben Art vorhanden sind.
     */
    fun ohneDoppelte(neu: List<Annotation>, behalten: List<Annotation>, dateiId: String, aktiveDateiId: String, art: String): List<Annotation> {
        val bearbeitet = behalten.filter {
            it.isBirdNetDetection && gehoertZu(it, dateiId, aktiveDateiId) && modellArt(it) == art &&
                (it.verified || it.rejected || it.hasUncertain)
        }
        if (bearbeitet.isEmpty()) return neu
        return neu.filter { n ->
            bearbeitet.none { b -> art(b.label) == art(n.label) && b.startTimeSec < n.endTimeSec && n.startTimeSec < b.endTimeSec }
        }
    }

    /** Ein vorhandener Scan einer Datei, fuer die Nachfrage vor dem naechsten Scan. */
    data class Vorhanden(
        /** Modellart; leer bei aelteren Scans und Importen */
        val art: String,
        val bezeichnung: String,
        val anzahl: Int,
        val bestaetigt: Int,
        val abgelehnt: Int,
        val aelterScan: Boolean
    )

    /** Vorhandene Erkennungen einer Datei, nach Herkunft. */
    fun vorhanden(annotationen: List<Annotation>, dateiId: String, aktiveDateiId: String): List<Vorhanden> =
        annotationen
            .filter { it.isBirdNetDetection && gehoertZu(it, dateiId, aktiveDateiId) }
            .groupBy {
                when {
                    importiert(it) -> "import:" + modellArt(it)
                    aelterScan(it) -> "aelter"
                    else -> "scan:" + modellArt(it)
                }
            }
            .map { (schluessel, liste) ->
                val art = modellArt(liste.first())
                Vorhanden(
                    art = if (schluessel.startsWith("scan:")) art else "",
                    bezeichnung = when {
                        schluessel.startsWith("import:") ->
                            "Import aus Tabelle" + (ModellAdapterTabelle.anzeigeName(art).takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "")
                        schluessel == "aelter" -> "Älterer Scan (Modell nicht vermerkt)"
                        else -> ModellAdapterTabelle.anzeigeName(art)
                    },
                    anzahl = liste.size,
                    bestaetigt = liste.count { it.verified },
                    abgelehnt = liste.count { it.rejected },
                    aelterScan = schluessel == "aelter"
                )
            }
            .sortedBy { it.bezeichnung }
}
