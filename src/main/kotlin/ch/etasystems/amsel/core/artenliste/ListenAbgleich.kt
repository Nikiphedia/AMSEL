package ch.etasystems.amsel.core.artenliste

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.classifier.ModellVergleich
import ch.etasystems.amsel.data.ListenSaison
import ch.etasystems.amsel.data.SpeciesRegistry
import ch.etasystems.amsel.data.Zeitraum

/** Eine Art im Abgleich: wie oft erkannt, mit welchem Status, und die beste Erkennung zum Anzeigen. */
data class ArtImAbgleich(
    /** Wissenschaftlicher Name "Gattung_art" */
    val art: String,
    val anzahl: Int,
    val bestaetigt: Int,
    val offen: Int,
    val verworfen: Int,
    /** Hoechste Konfidenz; null = keine Erkennung mit Wert */
    val besteKonfidenz: Float?,
    /** Beste Erkennung: bestaetigte vor offener vor verworfener, dann hoechste Konfidenz */
    val besteId: String
)

data class AbgleichErgebnis(
    /** Erkannt und auf der Liste */
    val aufListe: List<ArtImAbgleich>,
    /** Erkannt, aber nicht auf der Liste */
    val nichtAufListe: List<ArtImAbgleich>,
    /** Auf der Liste, aber nicht erkannt */
    val nichtErkannt: List<String>,
    /** Auf der Liste, aber nur ausserhalb ihrer Saison erkannt (Datum bekannt) */
    val ausserhalbSaison: List<ArtImAbgleich> = emptyList()
)

/**
 * Gleicht eine Artenliste gegen die Erkennungen einer Aufnahme oder eines Projekts ab.
 * Namen werden ueber `kanonisch` vereinheitlicht (Aliase, Leerzeichen/Unterstrich), damit
 * alter und neuer Name derselben Art zusammenfallen.
 */
object ListenAbgleich {

    /** Vorgabe: Name aus der Artenliste von AMSEL (mit Aliasen), sonst nur Unterstrich statt Leerzeichen. */
    val registerName: (String) -> String = { n ->
        SpeciesRegistry.getSpecies(n)?.scientificName ?: n.trim().replace(' ', '_')
    }

    /** Vorgabe: Art zu einem Landes- oder wissenschaftlichen Namen. */
    val nachRegister: (String) -> String? = { SpeciesRegistry.findeNachName(it)?.scientificName }

    /** Art einer Erkennung: bestaetigter Kandidat, sonst Hauptkandidat, sonst Label; null = keine Art (Markierung). */
    fun artVon(a: Annotation, nachName: (String) -> String? = nachRegister): String? {
        val k = a.candidates.firstOrNull { it.verified } ?: ModellVergleich.hauptKandidat(a)
        k?.scientificName?.takeIf { it.isNotBlank() }?.let { return it }
        if (!a.isBirdNetDetection && a.candidates.isEmpty()) return null
        val label = a.label.replace(Regex("\\s*\\(\\d+%\\)\\s*$"), "").trim()
        return nachName(label)
    }

    /**
     * @param verworfeneIgnorieren true: eine Art, deren Erkennungen alle verworfen sind, gilt als
     *   nicht erkannt (sie erscheint weder bei "erkannt" noch bei "nicht auf der Liste")
     */
    fun abgleichen(
        liste: Collection<String>,
        annotationen: List<Annotation>,
        verworfeneIgnorieren: Boolean = true,
        kanonisch: (String) -> String = registerName,
        nachName: (String) -> String? = nachRegister,
        /** Saison je Art der Liste (Schluessel wie in [liste]); leer = ganzjaehrig */
        saison: Map<String, List<Zeitraum>> = emptyMap(),
        /** Kalenderdatum (Monat, Tag) einer Erkennung; null = unbekannt (gilt als in der Saison) */
        datum: (Annotation) -> Pair<Int, Int>? = { null }
    ): AbgleichErgebnis {
        val schluessel = { n: String -> kanonisch(n).lowercase() }
        val listeJeSchluessel = liste.associateBy { schluessel(it) }

        val jeArt = LinkedHashMap<String, MutableList<Annotation>>()
        val nameJeSchluessel = HashMap<String, String>()
        for (a in annotationen) {
            val art = artVon(a, nachName) ?: continue
            val s = schluessel(art)
            jeArt.getOrPut(s) { mutableListOf() } += a
            nameJeSchluessel.putIfAbsent(s, kanonisch(art))
        }

        val erkannt = jeArt.mapNotNull { (s, anns) ->
            if (verworfeneIgnorieren && anns.all { it.rejected }) return@mapNotNull null
            val beste = anns.sortedWith(
                compareByDescending<Annotation> { it.verified }
                    .thenBy { it.rejected }
                    .thenByDescending { konfidenz(it) ?: -1f }
            ).first()
            s to ArtImAbgleich(
                art = listeJeSchluessel[s] ?: nameJeSchluessel.getValue(s),
                anzahl = anns.size,
                bestaetigt = anns.count { it.verified },
                offen = anns.count { it.isPending },
                verworfen = anns.count { it.rejected },
                besteKonfidenz = anns.mapNotNull { konfidenz(it) }.maxOrNull(),
                besteId = beste.id
            )
        }.toMap()

        // Auf der Liste mit Saison: zaehlt nur, wenn mindestens eine (nicht verworfene) Erkennung in der
        // Saison liegt oder kein Datum hat; sonst "ausserhalb der Saison"
        val saisonJeSchluessel = saison.mapKeys { schluessel(it.key) }
        val ausserhalb = erkannt.filterKeys { s ->
            val zr = saisonJeSchluessel[s] ?: return@filterKeys false
            if (s !in listeJeSchluessel || zr.isEmpty()) return@filterKeys false
            val zaehlen = jeArt.getValue(s).filter { !(verworfeneIgnorieren && it.rejected) }
            zaehlen.none { ListenSaison.inSaison(zr, datum(it)) }
        }

        val sortierung = compareByDescending<ArtImAbgleich> { it.anzahl }.thenBy { it.art }
        return AbgleichErgebnis(
            aufListe = erkannt.filterKeys { it in listeJeSchluessel && it !in ausserhalb }.values.sortedWith(sortierung),
            nichtAufListe = erkannt.filterKeys { it !in listeJeSchluessel }.values.sortedWith(sortierung),
            nichtErkannt = listeJeSchluessel.filterKeys { it !in erkannt }.values.sorted(),
            ausserhalbSaison = ausserhalb.values.sortedWith(sortierung)
        )
    }

    private fun konfidenz(a: Annotation): Float? =
        ModellVergleich.hauptKandidat(a)?.confidence?.takeIf { it > 0f }
}
