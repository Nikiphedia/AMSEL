package ch.etasystems.amsel.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory

/**
 * Alias-Tabelle fuer wissenschaftliche Artnamen: alter Name -> aktueller Name
 * (z.B. `Bubulcus_ibis` -> `Ardea_ibis`).
 *
 * Die Datei `species/species_aliases.json` ist eine unveraenderte Kopie aus dem Schwester-
 * Projekt PIROL, das sie fuehrt (Feld `version`). Modelle und Listen verwenden fuer dieselbe
 * Art teils verschiedene Namen; ueber die Tabelle findet AMSEL die Art in beiden Schreibweisen.
 * Namen stehen im Unterstrich-Format.
 */
object SpeciesAliases {

    private val logger = LoggerFactory.getLogger(this::class.java)

    /** alter Name -> aktueller Name */
    private val altZuNeu: Map<String, String> by lazy { laden() }

    /** aktueller Name -> alte Namen */
    private val neuZuAlt: Map<String, List<String>> by lazy {
        altZuNeu.entries.groupBy({ it.value }, { it.key })
    }

    private fun laden(): Map<String, String> = try {
        val text = this::class.java.getResourceAsStream("/species/species_aliases.json")
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        if (text == null) {
            logger.warn("species_aliases.json nicht in den Ressourcen gefunden")
            emptyMap()
        } else parse(text)
    } catch (e: Exception) {
        logger.warn("species_aliases.json nicht lesbar: {}", e.message)
        emptyMap()
    }

    internal fun parse(text: String): Map<String, String> {
        val aliases = Json.parseToJsonElement(text).jsonObject["aliases"]?.jsonObject ?: return emptyMap()
        return aliases.entries.associate { (alt, neu) -> alt.trim().replace(' ', '_') to neu.jsonPrimitive.content.trim().replace(' ', '_') }
    }

    val anzahl: Int get() = altZuNeu.size

    /**
     * Andere Schreibweisen derselben Art (ohne [name] selbst): der aktuelle Name zu einem alten,
     * die alten Namen zu einem aktuellen. Leerzeichen oder Unterstrich; Ergebnis mit Unterstrich.
     */
    fun andereNamen(name: String): List<String> {
        val n = name.trim().replace(' ', '_')
        return listOfNotNull(altZuNeu[n]) + neuZuAlt[n].orEmpty()
    }
}
