package ch.etasystems.amsel.core.classifier

import java.util.Locale

/**
 * Stand eines laufenden Scans fuer die Anzeige: wie viel der Aufnahme gerechnet ist, wie viele
 * Treffer, und eine Schaetzung der Restzeit aus dem bisherigen Tempo.
 *
 * @param gesamtSek Audio, das der Scan rechnet (Sekunden)
 * @param erledigtSek davon schon gerechnet
 * @param abschnitt Nummer des laufenden Abschnitts (1-basiert), [abschnitte] Anzahl
 * @param startNano Beginn des Scans (System.nanoTime)
 * @param jetztNano Zeitpunkt dieses Stands
 * @param dateiNr beim Scan aller geladenen Dateien: Nummer der laufenden Datei (1-basiert), [dateien] Anzahl; 0 = einzelne Datei
 */
data class ScanFortschritt(
    val datei: String,
    val gesamtSek: Float,
    val erledigtSek: Float,
    val abschnitt: Int,
    val abschnitte: Int,
    val treffer: Int,
    val startNano: Long,
    val jetztNano: Long = startNano,
    val nachbearbeitung: Boolean = false,
    val dateiNr: Int = 0,
    val dateien: Int = 0
) {
    /** 0..1 */
    val anteil: Float get() = if (gesamtSek <= 0f) 0f else (erledigtSek / gesamtSek).coerceIn(0f, 1f)

    /** Restzeit in Sekunden aus dem bisherigen Tempo; null solange zu wenig gerechnet ist (unter 2 %). */
    val restSek: Double? get() {
        if (anteil < 0.02f || anteil >= 1f) return null
        val bisher = (jetztNano - startNano) / 1e9
        if (bisher <= 0.0) return null
        return bisher * (1.0 - anteil) / anteil
    }

    /** Erste Zeile: "37 %  ·  noch etwa 4 min" (waehrend der Nachbearbeitung: was gerade geschieht) */
    fun kopf(): String = if (nachbearbeitung) "Ergebnisse übernehmen..." else buildString {
        append(String.format(Locale.US, "%d %%", (anteil * 100).toInt()))
        restSek?.let { append("  ·  noch etwa ${dauerText(it)}") }
    }

    /** Zweite Zeile: "Datei 2/5  ·  Abschnitt 12/30  ·  1234 Treffer" (Datei nur beim Scan aller Dateien) */
    fun details(): String = (if (dateien > 1) "Datei $dateiNr/$dateien  ·  " else "") +
        (if (abschnitte > 1 && !nachbearbeitung) "Abschnitt $abschnitt/$abschnitte  ·  " else "") + "$treffer Treffer"

    /** Alles in einer Zeile: "37 %  ·  noch etwa 4 min  ·  Abschnitt 12/30  ·  1234 Treffer" */
    fun text(): String = "${kopf()}  ·  ${details()}"

    companion object {
        /** "45 s", "4 min", "1 h 20 min" */
        fun dauerText(sek: Double): String = when {
            sek < 60 -> "${maxOf(1, sek.toInt())} s"
            sek < 3600 -> "${Math.round(sek / 60.0).coerceAtLeast(1)} min"
            else -> {
                val min = Math.round(sek / 60.0)
                val h = min / 60
                val rest = min % 60
                if (rest == 0L) "$h h" else "$h h $rest min"
            }
        }
    }
}
