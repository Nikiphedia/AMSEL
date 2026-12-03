package ch.etasystems.amsel.core.classifier

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.i18n.SpeciesTranslations
import ch.etasystems.amsel.data.SpeciesRegistry
import java.io.File
import java.util.Locale

/**
 * Modellvergleich: dieselbe Stelle und Art, gefunden von mehreren Quellen (Modelle des Scans,
 * Import aus PIROL oder Sitta). Eine Zeile je Stelle und Art, je Quelle die Konfidenz.
 */
object ModellVergleich {

    /** Erkennungen gleicher Art gelten als dieselbe Stelle, wenn sie sich ueberlappen oder weniger als das auseinanderliegen. */
    const val TOLERANZ_SEK = 1.0f

    /** Herkunft einer Erkennung: Schluessel fuer die Spalte. */
    fun quelle(a: Annotation): String = when {
        a.ortung != null -> "sitta"
        ScanHerkunft.importiert(a) -> if ("Cluster" in a.zusatz || "Windows" in a.zusatz) "pirol" else "import"
        ScanHerkunft.aelterScan(a) -> "aelter"
        else -> ScanHerkunft.modellArt(a)
    }

    fun quellenName(schluessel: String): String = when (schluessel) {
        "sitta" -> "Sitta"
        "pirol" -> "PIROL"
        "import" -> "Import"
        "aelter" -> "Aelterer Scan"
        else -> ModellAdapterTabelle.anzeigeName(schluessel).ifEmpty { schluessel }
    }

    // einmal angelegt (heisser Pfad: Art-Schluessel je Erkennung bei jeder Listenaenderung)
    private val PROZENT_AM_ENDE = Regex("\\s*\\(\\d+%\\)\\s*$")
    private fun ohneProzent(label: String) = label.replace(PROZENT_AM_ENDE, "").trim()

    /** Hauptkandidat: der zum Label passende, sonst der mit der hoechsten Konfidenz. */
    internal fun hauptKandidat(a: Annotation) = ohneProzent(a.label).let { name ->
        a.candidates.firstOrNull { !it.isManual && (it.species == name || it.scientificName == name) }
            ?: a.candidates.filter { !it.isManual }.maxByOrNull { it.confidence }
    }

    /** Art-Schluessel: wissenschaftlicher Name, sonst Label ohne Prozent. */
    fun artSchluessel(a: Annotation): String =
        (hauptKandidat(a)?.scientificName?.takeIf { it.isNotBlank() } ?: ohneProzent(a.label)).lowercase().trim()

    enum class Status { BESTAETIGT, ABGELEHNT, UNKLAR, OFFEN }

    data class Treffer(val annotationId: String, val konfidenz: Float?, val status: Status)

    data class Zeile(
        val art: String,
        val anzeigeName: String,
        val startSec: Float,
        val endSec: Float,
        /** Quelle -> bester Treffer dieser Quelle an der Stelle */
        val werte: Map<String, Treffer>
    ) {
        /** Nur eine Quelle hat hier etwas gefunden. */
        val einzeln: Boolean get() = werte.size == 1
        /** Treffer zum Anklicken: bearbeiteter zuerst, sonst hoechste Konfidenz. */
        val haupt: Treffer get() = werte.values.firstOrNull { it.status != Status.OFFEN }
            ?: werte.values.maxByOrNull { it.konfidenz ?: 0f }!!
    }

    data class Ergebnis(
        /** Quellen in fester Reihenfolge (Spalten) */
        val quellen: List<String>,
        val zeilen: List<Zeile>,
        /** Arten, die alle Quellen gefunden haben */
        val gemeinsam: List<String>,
        /** Quelle -> Arten, die nur diese Quelle gefunden hat */
        val nurIn: Map<String, List<String>>
    )

    /**
     * Artname in der Sprache aus den Einstellungen ("de", "en", "scientific"), ueber den
     * wissenschaftlichen Namen, damit alle Modelle denselben Namen zeigen. Ohne Treffer: Label.
     */
    internal fun artName(a: Annotation, locale: String): String {
        val k = hauptKandidat(a)
        val sci = k?.scientificName?.trim().orEmpty()
        if (sci.contains(' ')) {
            if (locale == "scientific") return sci
            val name = try { SpeciesRegistry.getDisplayName(sci, locale) } catch (_: Exception) { null }
            if (!name.isNullOrBlank() && name != sci) return name
        }
        // Wie die Annotationsliste: Uebersetzung ueber den englischen Namen des Modells
        val englisch = k?.species?.trim().orEmpty()
        if (englisch.isNotEmpty() && englisch != sci) {
            val sprache = when (locale) {
                "en" -> SpeciesTranslations.Language.EN
                "scientific" -> SpeciesTranslations.Language.SCIENTIFIC
                else -> SpeciesTranslations.Language.DE
            }
            return try { SpeciesTranslations.translate("${sci}_$englisch", sprache) } catch (_: Exception) { englisch }
        }
        return ohneProzent(a.label)
    }

    /** Vergleich der Erkennungen (manuelle Markierungen zaehlen nicht). [locale] wie in den Einstellungen. */
    fun vergleiche(annotationen: List<Annotation>, locale: String = "de"): Ergebnis {
        val erkennungen = annotationen.filter { it.isBirdNetDetection }
        val quellen = erkennungen.map { quelle(it) }.distinct()
            .sortedWith(compareBy<String>({ it in setOf("pirol", "sitta", "import") }, { quellenName(it) }))
        val zeilen = ArrayList<Zeile>()
        for ((art, liste) in erkennungen.groupBy { artSchluessel(it) }) {
            val sortiert = liste.sortedBy { it.startTimeSec }
            var gruppe = ArrayList<Annotation>()
            var ende = Float.NEGATIVE_INFINITY
            fun abschliessen() {
                if (gruppe.isEmpty()) return
                val werte = gruppe.groupBy { quelle(it) }.mapValues { (_, l) ->
                    val a = l.maxByOrNull { hauptKandidat(it)?.confidence ?: 0f }!!
                    Treffer(
                        a.id,
                        hauptKandidat(a)?.confidence?.takeIf { it > 0f },
                        when {
                            a.verified -> Status.BESTAETIGT
                            a.rejected -> Status.ABGELEHNT
                            a.hasUncertain -> Status.UNKLAR
                            else -> Status.OFFEN
                        }
                    )
                }
                zeilen += Zeile(
                    art, artName(gruppe.first(), locale),
                    gruppe.minOf { it.startTimeSec }, gruppe.maxOf { it.endTimeSec }, werte
                )
                gruppe = ArrayList()
            }
            for (a in sortiert) {
                if (a.startTimeSec > ende + TOLERANZ_SEK) abschliessen()
                gruppe += a
                ende = maxOf(if (gruppe.size == 1) a.endTimeSec else ende, a.endTimeSec)
            }
            abschliessen()
        }
        zeilen.sortBy { it.startSec }

        // Artenuebersicht
        val namen = zeilen.associate { it.art to it.anzeigeName }
        val quellenJeArt = zeilen.groupBy { it.art }.mapValues { (_, z) -> z.flatMap { it.werte.keys }.toSet() }
        val gemeinsam = if (quellen.size < 2) emptyList()
            else quellenJeArt.filter { it.value.size == quellen.size }.keys.map { namen.getValue(it) }.sorted()
        val nurIn = if (quellen.size < 2) emptyMap() else quellen.associateWith { q ->
            quellenJeArt.filter { it.value == setOf(q) }.keys.map { namen.getValue(it) }.sorted()
        }
        return Ergebnis(quellen, zeilen, gemeinsam, nurIn)
    }

    /** CSV (Semikolon, UTF-8 mit BOM, Zahlen mit Punkt) fuer Excel/LibreOffice. */
    fun schreibeCsv(datei: File, ergebnis: Ergebnis, audioName: String) {
        fun f(x: Float) = String.format(Locale.US, "%.2f", x)
        val kopf = listOf("Datei", "Beginn (s)", "Ende (s)", "Art") +
            ergebnis.quellen.map { "${quellenName(it)} Konfidenz" } +
            ergebnis.quellen.map { "${quellenName(it)} Status" } +
            listOf("Gefunden von")
        val zeilen = ergebnis.zeilen.map { z ->
            (listOf(audioName, f(z.startSec), f(z.endSec), z.anzeigeName) +
                ergebnis.quellen.map { q -> z.werte[q]?.konfidenz?.let { String.format(Locale.US, "%.4f", it) } ?: "" } +
                ergebnis.quellen.map { q ->
                    when (z.werte[q]?.status) {
                        null -> ""
                        Status.BESTAETIGT -> "bestaetigt"
                        Status.ABGELEHNT -> "abgelehnt"
                        Status.UNKLAR -> "unklar"
                        Status.OFFEN -> "offen"
                    }
                } +
                listOf(ergebnis.quellen.filter { it in z.werte }.joinToString(", ") { quellenName(it) })
            ).joinToString(";") { it.replace(";", ",") }
        }
        datei.writeText("﻿" + (listOf(kopf.joinToString(";")) + zeilen).joinToString("\r\n") + "\r\n", Charsets.UTF_8)
    }
}
