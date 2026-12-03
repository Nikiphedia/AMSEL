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
    val roh: JsonObject? = null,
    /** `name_en`; leer = wie [name] */
    val nameEn: String = "",
    /** `author` (Kopfdaten); leer = Feld entfaellt */
    val autor: String = "",
    /** `taxon_group` des Sets (Vokabular [EigeneArtenlisten.TIERGRUPPEN], andere Werte erlaubt) */
    val gruppe: String = "aves",
    /** `source` (Atlas, Rote Liste, eigene Beobachtung ...) */
    val quelle: String = "",
    /** `species_info` ausser der Saison: Name, Bemerkung, abweichende Tiergruppe je Art */
    val angaben: Map<String, ArtAngaben> = emptyMap(),
    /** Datei, aus der die Liste gelesen wurde (z.B. im PIROL-Ordner); null = neu */
    val datei: File? = null,
    /** Aus einer Sammeldatei (`sets`): Speichern schreibt eine eigene Datei, die Sammeldatei bleibt unberuehrt */
    val sammeldatei: Boolean = false
) {
    /** ID in den Artensets (Einstellung activeRegionSet), wie in PIROL mit Praefix. */
    val setId: String get() = EigeneArtenlisten.PRAEFIX + id
    val hatSaison: Boolean get() = saison.values.any { it.isNotEmpty() }

    /** Arten aendern: Saison und Angaben entfallen fuer Arten, die nicht mehr drin sind. */
    fun mitArten(neu: Collection<String>): EigeneListe {
        val a = EigeneArtenlisten.bereinigen(neu)
        return copy(arten = a, saison = saison.filterKeys { it in a }, angaben = angaben.filterKeys { it in a })
    }
}

/** Angaben zu einer Art in `species_info` (v4, Abschnitt 3.3) ausser der Saison. */
data class ArtAngaben(
    /** `common_name` in der Sprache der Datei (Rueckfall fuer Arten ohne Namen in den Apps) */
    val name: String = "",
    /** `note` */
    val bemerkung: String = "",
    /** `taxon_group`, wenn abweichend von der Liste */
    val gruppe: String = ""
) {
    val leer: Boolean get() = name.isBlank() && bemerkung.isBlank() && gruppe.isBlank()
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

    /** Tiergruppen-Vokabular (v4, Abschnitt 3.4) mit Anzeigenamen. */
    val TIERGRUPPEN: List<Pair<String, String>> = listOf(
        "aves" to "Vögel", "orthoptera" to "Heuschrecken", "chiroptera" to "Fledermäuse", "anura" to "Froschlurche",
        "mammalia" to "übrige Säuger", "insecta" to "übrige Insekten", "other" to "Sonstiges"
    )

    /** Schreibweise eines Artnamens wie der PIROL-Editor sie erwartet (Abschnitt 5). */
    private val ART_MUSTER = Regex("^[A-Z][a-z]+_[a-z]+(-[a-z]+)?$")

    /**
     * Pruefung wie im Listen-Editor von PIROL (Abschnitt 5): Schreibweise, unbekannte Arten
     * ([bekannt] = AMSEL kennt die Art, z.B. ueber das Artenregister mit Aliasen), unbekannte
     * Tiergruppe, Saison und Angaben zu Arten ausserhalb der Liste. Nur Hinweise, nichts blockiert
     * ausser einer leeren Liste.
     */
    fun pruefen(l: EigeneListe, bekannt: (String) -> Boolean): List<String> {
        val h = mutableListOf<String>()
        if (l.arten.isEmpty()) h += "Die Liste ist leer (PIROL liest sie so nicht)"
        if (!ID_MUSTER.matches(l.id)) h += "ID \"${l.id}\" ist nicht [a-z0-9_]+"
        val gruppen = TIERGRUPPEN.map { it.first }.toSet()
        if (l.gruppe.isNotBlank() && l.gruppe !in gruppen) h += "Tiergruppe \"${l.gruppe}\" ist nicht im Vokabular"
        for (art in l.arten) {
            if (!ART_MUSTER.matches(art)) h += "${art.replace('_', ' ')}: Schreibweise nicht Gattung_art"
            else if (!bekannt(art)) h += "${art.replace('_', ' ')}: AMSEL kennt die Art nicht (kein Modell erkennt sie)"
            val g = l.angaben[art]?.gruppe.orEmpty()
            if (g.isNotBlank() && g !in gruppen) h += "${art.replace('_', ' ')}: Tiergruppe \"$g\" ist nicht im Vokabular"
        }
        return h
    }

    /**
     * Alle Listen im Ordner; unlesbare Dateien werden mit Hinweis uebersprungen.
     * [unterordner]: auch Unterordner (Listen-Repo `lists/ch/...`), versteckte Ordner nicht.
     * Jede Liste merkt sich ihre Datei ([EigeneListe.datei]).
     */
    fun laden(ordner: File, unterordner: Boolean = false): ListenLesen {
        val alle = (if (unterordner) {
            ordner.walkTopDown().maxDepth(4).onEnter { it == ordner || !it.name.startsWith(".") }
                .filter { it.isFile && it.name.endsWith(".json", ignoreCase = true) }.take(MAX_DATEIEN + 1).toList()
        } else {
            ordner.listFiles { f -> f.isFile && f.name.endsWith(".json", ignoreCase = true) }?.toList().orEmpty()
        }).sortedBy { it.path.lowercase() }
        val listen = mutableListOf<EigeneListe>()
        val herkunft = mutableMapOf<String, String>()
        val hinweise = mutableListOf<String>()
        if (alle.size > MAX_DATEIEN) hinweise += "${ordner.name}: mehr als $MAX_DATEIEN JSON-Dateien, nur die ersten gelesen (Ordner lists/ wählen)"
        // Erst gelesen, dann Einzeldateien vor Sammeldateien: gespeicherte <id>.json gewinnt gegen die Sammeldatei
        val gelesen = alle.take(MAX_DATEIEN).mapNotNull { d ->
            if (d.length() > MAX_BYTES) { hinweise += "${d.name}: grösser als ${MAX_BYTES / 1_000_000} MB, nicht gelesen"; return@mapNotNull null }
            val text = try { d.readText(Charsets.UTF_8) } catch (e: Exception) { hinweise += "${d.name}: ${e.message}"; return@mapNotNull null }
            // Fremde JSON-Dateien (keine Artenliste) still uebergehen
            if (!text.contains("\"species\"") && !text.contains("\"sets\"")) return@mapNotNull null
            d to lesen(text, d.name)
        }.sortedBy { (_, r) -> r.listen.firstOrNull()?.sammeldatei == true }
        for ((d, r) in gelesen) {
            if (r.fehler != null) hinweise += "${d.name}: ${r.fehler}"
            hinweise += r.hinweise
            if (r.listen.size > 1) hinweise += "${d.name}: mehrere Listen, nur die erste gelesen (zum Aufteilen importieren)"
            // Massgebend ist das Feld "id", der Dateiname nur ohne "id" (wie PIROL, Format v4 Abschnitt 3)
            val l = r.listen.firstOrNull() ?: continue
            if (!l.sammeldatei && l.id != d.nameWithoutExtension) {
                hinweise += "${d.name}: Dateiname weicht von der ID \"${l.id}\" ab (massgebend ist die ID)"
            }
            val schon = herkunft[l.id]
            if (schon != null) { hinweise += "${d.name}: ID \"${l.id}\" schon in $schon, nicht gelesen"; continue }
            herkunft[l.id] = d.name
            listen += l.copy(datei = d)
        }
        if (hinweise.isNotEmpty()) logger.warn("Eigene Artenlisten: {}", hinweise.joinToString("; "))
        return ListenLesen(listen, hinweise)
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
            // ID unveraendert wie PIROL (CustomSpeciesLists.parse): Feld "id", sonst Dateiname bzw. <datei>-<n>.
            // Nicht umschreiben, sonst findet PIROL eine gewaehlte Liste nicht mehr (Format v4, 3.2).
            val id = obj["id"].text()?.trim()?.takeIf { it.isNotEmpty() } ?: if (sets.size == 1) basis else "$basis-${i + 1}"
            val name = obj["name_de"].text()?.takeIf { it.isNotBlank() } ?: id
            val saison = mutableMapOf<String, List<Zeitraum>>()
            val angaben = mutableMapOf<String, ArtAngaben>()
            (obj["species_info"] as? JsonObject)?.forEach { (artRoh, info) ->
                val art = normalisieren(artRoh)
                if (art !in arten) { hinweise += "$dateiname: species_info für $artRoh, die Art fehlt in species"; return@forEach }
                val io = info as? JsonObject
                val ang = ArtAngaben(io?.get("common_name").text().orEmpty(), io?.get("note").text().orEmpty(), io?.get("taxon_group").text().orEmpty())
                // Doppelte Eintraege derselben Art: der erste gilt (Abschnitt 5)
                if (!ang.leer && art !in angaben) angaben[art] = ang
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
            listen += EigeneListe(
                id, name, obj["description_de"].text().orEmpty(), arten, saison, mitKopf,
                nameEn = obj["name_en"].text().orEmpty(),
                autor = mitKopf["author"].text().orEmpty(),
                gruppe = obj["taxon_group"].text()?.takeIf { it.isNotBlank() } ?: "aves",
                quelle = obj["source"].text().orEmpty(),
                angaben = angaben,
                sammeldatei = wurzel.containsKey("sets")
            )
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
                // Felder, die AMSEL bearbeitet, kommen aus der Liste; alle anderen bleiben wie gelesen
                val bisher = (altInfo[art] as? JsonObject)?.filterKeys { it !in ART_FELDER }.orEmpty()
                val ang = l.angaben[art] ?: ArtAngaben()
                val zr = l.saison[art].orEmpty().filter { ListenSaison.gueltig(it) }
                val eintrag = LinkedHashMap<String, JsonElement>()
                if (ang.name.isNotBlank()) eintrag["common_name"] = JsonPrimitive(ang.name.trim())
                if (ang.gruppe.isNotBlank() && ang.gruppe.trim() != l.gruppe.trim()) eintrag["taxon_group"] = JsonPrimitive(ang.gruppe.trim())
                if (zr.isNotEmpty()) eintrag["season"] = JsonArray(zr.map {
                    JsonObject(mapOf("from" to JsonPrimitive(it.von), "to" to JsonPrimitive(it.bis)))
                })
                if (ang.bemerkung.isNotBlank()) eintrag["note"] = JsonPrimitive(ang.bemerkung.trim())
                eintrag.putAll(bisher)
                if (eintrag.isNotEmpty()) put(art, JsonObject(eintrag))
            }
        }
        val felder = LinkedHashMap<String, JsonElement>()
        felder["version"] = JsonPrimitive(4)
        felder["generator"] = JsonPrimitive(GENERATOR)
        if (l.autor.isNotBlank()) felder["author"] = JsonPrimitive(l.autor.trim())
        felder["created"] = alt["created"] ?: JsonPrimitive(jetzt.toLocalDate().toString())
        felder["updated"] = JsonPrimitive(jetzt.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
        for ((k, v) in alt) if (k !in felder && k !in EIGENE_FELDER) felder[k] = v
        felder["id"] = JsonPrimitive(l.id)
        felder["name_de"] = JsonPrimitive(l.name)
        felder["name_en"] = JsonPrimitive(l.nameEn.trim().ifEmpty { l.name })
        if (l.beschreibung.isNotBlank()) felder["description_de"] = JsonPrimitive(l.beschreibung)
        felder["taxon_group"] = JsonPrimitive(l.gruppe.trim().ifEmpty { "aves" })
        if (l.quelle.isNotBlank()) felder["source"] = JsonPrimitive(l.quelle.trim())
        felder["species"] = JsonArray(arten.map { JsonPrimitive(it) })
        if (info.isNotEmpty()) felder["species_info"] = info
        return json.encodeToString(JsonObject.serializer(), JsonObject(felder)).replace("\r\n", "\n") + "\n"
    }

    /** Felder, die [alsText] selbst setzt (aus [EigeneListe.roh] nicht blind uebernehmen). */
    private val EIGENE_FELDER = setOf("version", "generator", "author", "created", "updated", "id", "name_de", "name_en",
        "description_de", "taxon_group", "source", "species", "species_info", "sets")

    /** Felder eines Art-Eintrags, die AMSEL bearbeitet (Abschnitt 3.3). */
    private val ART_FELDER = setOf("common_name", "taxon_group", "season", "note")

    /**
     * Schreibt atomar nach [ordner]. Dateiname `<id>.json` (Abschnitt 7); ist die ID kein gueltiger
     * Dateiname-Teil (`[a-z0-9_]+`, z.B. aus PIROL "Brutvoegel-Bern"), bleibt eine Einzeldatei unter ihrem
     * Namen, eine neue Datei bekommt einen bereinigten Namen. Das Feld `id` wird nie umgeschrieben.
     * Lag die Liste in einer anderen Einzeldatei, wird diese als `.ersetzt` beiseite gelegt (nicht geloescht);
     * Sammeldateien und andere Dateien bleiben unberuehrt.
     * @return die geschriebene Datei
     */
    fun speichern(ordner: File, l: EigeneListe): File {
        require(l.id.isNotBlank()) { "Die Liste hat keine ID" }
        require(l.arten.isNotEmpty()) { "Eine Liste braucht mindestens eine Art" }
        ordner.mkdirs()
        val quelle = l.datei?.takeIf { !l.sammeldatei && it.isFile && it.absoluteFile.parentFile == ordner.absoluteFile }
        val name = when {
            ID_MUSTER.matches(l.id) -> "${l.id}.json"
            quelle != null -> quelle.name
            else -> "${idAus(l.id)}.json"
        }
        val ziel = File(ordner, name)
        val tmp = File(ordner, "$name.tmp")
        tmp.writeText(alsText(l), Charsets.UTF_8)
        Files.move(tmp.toPath(), ziel.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        if (quelle != null && !quelle.name.equals(name, ignoreCase = true)) {
            val alt = File(ordner, quelle.name + ERSETZT)
            if (alt.exists()) alt.delete()
            if (!quelle.renameTo(alt)) logger.warn("Alte Listendatei nicht umbenannt: {}", quelle)
        }
        return ziel
    }

    /** Export: schreibt die Liste kanonisch in eine beliebige Datei (z.B. fuer PIROL oder das Listen-Repo). */
    fun exportieren(ziel: File, l: EigeneListe) {
        require(l.arten.isNotEmpty()) { "Eine Liste braucht mindestens eine Art" }
        ziel.absoluteFile.parentFile?.mkdirs()
        val tmp = File(ziel.absoluteFile.parentFile, ziel.name + ".tmp")
        tmp.writeText(alsText(l), Charsets.UTF_8)
        Files.move(tmp.toPath(), ziel.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    /** Endung fuer beiseite gelegte Dateien (werden nicht mehr gelesen). */
    const val ERSETZT = ".ersetzt"

    /** Hoechstens so viele JSON-Dateien liest [laden] (falscher Ordner, z.B. ganzes Laufwerk). */
    const val MAX_DATEIEN = 2000
    /** Groessere Dateien sind keine Artenliste. */
    const val MAX_BYTES = 5_000_000L

    /**
     * Entfernt genau die Datei der Liste ([EigeneListe.datei], sonst `<ordner>/<id>.json`).
     * Eine Sammeldatei wird nie geloescht (sie enthaelt weitere Listen).
     * @return false, wenn nichts geloescht wurde
     */
    fun loeschen(l: EigeneListe, ordner: File): Boolean {
        if (l.sammeldatei) return false
        val d = l.datei ?: File(ordner, "${l.id}.json")
        return d.isFile && d.delete()
    }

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
