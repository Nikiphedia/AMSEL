package ch.etasystems.amsel.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Eine eigene Artenliste im gemeinsamen Format v4 (PIROL tools/SPECIES_LIST_FORMAT.md).
 * [id] = `[a-z0-9_]+` = Dateiname ohne .json. [arten] im Format "Gattung_art". [saison] je Art
 * (Schluessel = Eintrag aus [arten]); fehlt eine Art = ganzjaehrig. [roh] = die gelesene Datei:
 * unbekannte Felder (author, taxonomy, common_name ...) bleiben beim Schreiben erhalten.
 */
data class EigeneListe(
    val id: String,
    val name: String,
    val beschreibung: String = "",
    val arten: List<String> = emptyList(),
    val saison: Map<String, List<Zeitraum>> = emptyMap(),
    val roh: JsonObject? = null
) {
    /** ID in den Artensets (Einstellung activeRegionSet), wie in PIROL mit Praefix. */
    val setId: String get() = EigeneArtenlisten.PRAEFIX + id
    val hatSaison: Boolean get() = saison.values.any { it.isNotEmpty() }
}

/** Ergebnis beim Lesen einer Datei: Listen und nicht fatale Hinweise. */
data class ListenLesen(val listen: List<EigeneListe>, val hinweise: List<String>, val fehler: String? = null)

/**
 * Eigene Artenlisten als einzelne Dateien in `species/listen/<id>.json` (v4, Einzel-Set-Form).
 * Dieselben Dateien liest PIROL aus seinem Ordner `lists/`: zum Austausch einfach kopieren.
 */
object EigeneArtenlisten {
    private val logger = LoggerFactory.getLogger(EigeneArtenlisten::class.java)

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json { prettyPrint = true; prettyPrintIndent = "  " }

    /** Praefix der Set-ID (wie PIROL "list:"), damit eigene nie mit mitgelieferten kollidieren. */
    const val PRAEFIX = "list:"
    const val ORDNER = "listen"
    const val GENERATOR = "AMSEL"

    private val ID_MUSTER = Regex("^[a-z0-9_]+$")

    /** Alle Listen im Ordner; unlesbare Dateien werden mit Hinweis uebersprungen. */
    fun laden(ordner: File): ListenLesen {
        val dateien = ordner.listFiles { f -> f.isFile && f.name.endsWith(".json", ignoreCase = true) }?.sortedBy { it.name }.orEmpty()
        val listen = mutableListOf<EigeneListe>()
        val hinweise = mutableListOf<String>()
        for (d in dateien) {
            val r = try { lesen(d.readText(Charsets.UTF_8), d.name) } catch (e: Exception) { ListenLesen(emptyList(), emptyList(), e.message) }
            if (r.fehler != null) hinweise += "${d.name}: ${r.fehler}"
            hinweise += r.hinweise
            // Im Ordner gilt der Dateiname als ID (eine Liste je Datei)
            r.listen.firstOrNull()?.let { listen += it.copy(id = d.nameWithoutExtension.lowercase()) }
            if (r.listen.size > 1) hinweise += "${d.name}: mehrere Listen, nur die erste gelesen (zum Aufteilen importieren)"
        }
        if (hinweise.isNotEmpty()) logger.warn("Eigene Artenlisten: {}", hinweise.joinToString("; "))
        return ListenLesen(listen.distinctBy { it.id }, hinweise)
    }

    /**
     * Liest v3/v4: ein Set als Wurzel oder `{"sets": [...]}`. Arten: getrimmt, Leerzeichen zu
     * Unterstrich, Unterarten auf die Art abgebildet. Leere `species` = Set uebersprungen.
     */
    fun lesen(text: String, dateiname: String): ListenLesen {
        val wurzel = try { Json.parseToJsonElement(text) } catch (e: Exception) { return ListenLesen(emptyList(), emptyList(), "kein gültiges JSON") }
        if (wurzel !is JsonObject) return ListenLesen(emptyList(), emptyList(), "JSON-Objekt erwartet")
        val hinweise = mutableListOf<String>()
        val version = wurzel["version"].text()?.toIntOrNull() ?: 3
        if (version > 4) hinweise += "$dateiname: neuere Formatversion $version"
        val sets = if (wurzel.containsKey("sets")) (wurzel["sets"] as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?: return ListenLesen(emptyList(), emptyList(), "\"sets\" ist keine Liste")
        else listOf(wurzel)
        val basis = dateiname.substringBeforeLast('.')
        val listen = mutableListOf<EigeneListe>()
        var fehler: String? = null
        for ((i, obj) in sets.withIndex()) {
            val roh = (obj["species"] as? JsonArray)?.mapNotNull { it.text()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            if (roh == null) { if (fehler == null) fehler = "Feld \"species\" fehlt"; continue }
            val arten = bereinigen(roh)
            if (arten.isEmpty()) { if (fehler == null) fehler = "Artenliste leer"; continue }
            val id = idAus(obj["id"].text() ?: if (sets.size == 1) basis else "$basis-${i + 1}")
            val name = obj["name_de"].text()?.takeIf { it.isNotBlank() } ?: id
            val saison = mutableMapOf<String, List<Zeitraum>>()
            (obj["species_info"] as? JsonObject)?.forEach { (artRoh, info) ->
                val art = normalisieren(artRoh)
                if (art !in arten) { hinweise += "$dateiname: species_info für $artRoh, die Art fehlt in species"; return@forEach }
                val zr = ((info as? JsonObject)?.get("season") as? JsonArray)?.mapNotNull { p ->
                    val po = p as? JsonObject
                    Zeitraum(po?.get("from").text().orEmpty(), po?.get("to").text().orEmpty())
                        .takeIf { ListenSaison.gueltig(it) }
                        .also { if (it == null) hinweise += "$dateiname: ungültige Saison bei $artRoh" }
                }.orEmpty()
                if (zr.isNotEmpty() && art !in saison) saison[art] = zr
            }
            // Kopfdaten der Datei in die Liste uebernehmen (Einzel-Set: sind schon drin)
            val mitKopf = if (wurzel.containsKey("sets")) JsonObject(wurzel.filterKeys { it != "sets" } + obj) else obj
            listen += EigeneListe(id, name, obj["description_de"].text().orEmpty(), arten, saison, mitKopf)
        }
        return ListenLesen(listen, hinweise, if (listen.isEmpty()) fehler ?: "keine Liste" else null)
    }

    /**
     * Schreibt eine Liste als v4-Einzel-Set (kanonisch: 2 Leerzeichen, LF, sortierte Arten,
     * Zeilenende am Schluss). Unbekannte Felder aus [EigeneListe.roh] bleiben erhalten.
     */
    fun alsText(l: EigeneListe, jetzt: OffsetDateTime = OffsetDateTime.now()): String {
        val alt = l.roh ?: JsonObject(emptyMap())
        val arten = bereinigen(l.arten)
        val altInfo = alt["species_info"] as? JsonObject ?: JsonObject(emptyMap())
        val info = buildJsonObject {
            for (art in arten) {
                val bisher = (altInfo[art] as? JsonObject)?.filterKeys { it != "season" }.orEmpty()
                val zr = l.saison[art].orEmpty().filter { ListenSaison.gueltig(it) }
                val eintrag = if (zr.isEmpty()) bisher else bisher + ("season" to JsonArray(zr.map {
                    JsonObject(mapOf("from" to JsonPrimitive(it.von), "to" to JsonPrimitive(it.bis)))
                }))
                if (eintrag.isNotEmpty()) put(art, JsonObject(eintrag))
            }
        }
        val felder = LinkedHashMap<String, JsonElement>()
        felder["version"] = JsonPrimitive(4)
        felder["generator"] = JsonPrimitive(GENERATOR)
        alt["author"]?.let { felder["author"] = it }
        felder["created"] = alt["created"] ?: JsonPrimitive(jetzt.toLocalDate().toString())
        felder["updated"] = JsonPrimitive(jetzt.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
        for ((k, v) in alt) if (k !in felder && k !in EIGENE_FELDER) felder[k] = v
        felder["id"] = JsonPrimitive(l.id)
        felder["name_de"] = JsonPrimitive(l.name)
        felder["name_en"] = alt["name_en"] ?: JsonPrimitive(l.name)
        if (l.beschreibung.isNotBlank()) felder["description_de"] = JsonPrimitive(l.beschreibung)
        felder["taxon_group"] = alt["taxon_group"] ?: JsonPrimitive("aves")
        felder["species"] = JsonArray(arten.map { JsonPrimitive(it) })
        if (info.isNotEmpty()) felder["species_info"] = info
        return json.encodeToString(JsonObject.serializer(), JsonObject(felder)).replace("\r\n", "\n") + "\n"
    }

    /** Felder, die [alsText] selbst setzt (aus [EigeneListe.roh] nicht blind uebernehmen). */
    private val EIGENE_FELDER = setOf("version", "generator", "author", "created", "updated", "id", "name_de", "name_en",
        "description_de", "taxon_group", "species", "species_info", "sets")

    /** Schreibt atomar nach `<ordner>/<id>.json`. */
    fun speichern(ordner: File, l: EigeneListe) {
        require(ID_MUSTER.matches(l.id)) { "Ungültige Listen-ID: ${l.id}" }
        require(l.arten.isNotEmpty()) { "Eine Liste braucht mindestens eine Art" }
        ordner.mkdirs()
        val ziel = File(ordner, "${l.id}.json")
        val tmp = File(ordner, "${l.id}.json.tmp")
        tmp.writeText(alsText(l), Charsets.UTF_8)
        Files.move(tmp.toPath(), ziel.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    /** Entfernt die Datei einer Liste. */
    fun loeschen(ordner: File, id: String): Boolean = File(ordner, "$id.json").delete()

    /** Trimmen, Leerzeichen zu Unterstrich, Unterart (Trinomen) auf die Art; ohne Doppelte, sortiert. */
    fun bereinigen(arten: Collection<String>): List<String> =
        arten.map { normalisieren(it) }.filter { it.isNotEmpty() }.distinct().sorted()

    fun normalisieren(roh: String): String {
        val teile = roh.trim().replace(' ', '_').split('_').filter { it.isNotEmpty() }
        return (if (teile.size > 2) teile.take(2) else teile).joinToString("_")
    }

    /** Text zu einer gueltigen ID `[a-z0-9_]+`. */
    fun idAus(text: String): String = text.lowercase()
        .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        .replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "liste" }

    /** Neue, noch nicht vergebene ID aus dem Namen. */
    fun neueId(name: String, vergeben: Collection<String>): String {
        val stamm = idAus(name)
        if (stamm !in vergeben) return stamm
        var n = 2
        while ("${stamm}_$n" in vergeben) n++
        return "${stamm}_$n"
    }

    private fun JsonElement?.text(): String? =
        (this as? JsonPrimitive)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
}
