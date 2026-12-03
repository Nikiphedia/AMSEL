package ch.etasystems.amsel.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Verwaltet Artensets (Regionfilter) fuer Download und Klassifikation.
 * Laedt Sets aus dem User-Verzeichnis (~/Documents/AMSEL/species/region_sets.json).
 * Falls dort nicht vorhanden oder veraltet, wird die Default-Datei aus den JAR-Ressourcen kopiert.
 */
data class RegionSet(
    val id: String,
    val nameDe: String,
    val nameEn: String,
    val descriptionDe: String,
    val species: Set<String>,  // leer = alle Arten
    /** true = eigene Liste aus species/listen/ oder dem PIROL-Ordner (bearbeitbar), false = mitgeliefert */
    val eigen: Boolean = false,
    /** Saison je Art (Schluessel wie in [species]); fehlt eine Art = ganzjaehrig */
    val saison: Map<String, List<Zeitraum>> = emptyMap()
)

object RegionSetRegistry {
    private val logger = LoggerFactory.getLogger(this::class.java)
    private val json = Json { ignoreUnknownKeys = true }
    private var sets: List<RegionSet> = emptyList()
    /** Mitgelieferte Sets (region_sets.json) ohne die eigenen Listen */
    private var mitgeliefert: List<RegionSet> = emptyList()
    /** Ordner der eigenen Listen (species/listen/); null bis [initialize] */
    private var eigenerOrdner: File? = null
    private var eigene: List<EigeneListe> = emptyList()
    /** Hinweise beim Lesen der eigenen Listen (unlesbare Dateien, ungueltige Saison) */
    var eigeneHinweise: List<String> = emptyList()
        private set
    /** Ordner mit Artenlisten von PIROL (Einstellung pirolListenOrdner); null = keiner */
    private var pirolOrdner: File? = null
    private var pirol: List<EigeneListe> = emptyList()
    /** Hinweise beim Lesen des PIROL-Ordners */
    var pirolHinweise: List<String> = emptyList()
        private set

    /**
     * Initialisiert das Registry.
     * Kopiert region_sets.json aus JAR-Ressource falls User-Kopie nicht existiert
     * oder eine aeltere Version hat.
     *
     * @param amselDataDir Das AMSEL-Datenverzeichnis (z.B. ~/Documents/AMSEL)
     */
    fun initialize(amselDataDir: File) {
        val speciesDir = File(amselDataDir, "species")
        val userFile = File(speciesDir, "region_sets.json")

        // JAR-Version pruefen und bei Bedarf aktualisieren
        val jarVersion = getJarVersion()
        val needsCopy = if (!userFile.exists()) {
            true
        } else {
            val userVersion = getUserFileVersion(userFile)
            jarVersion > userVersion
        }

        if (needsCopy) {
            try {
                speciesDir.mkdirs()
                val stream = this::class.java.getResourceAsStream("/species/region_sets.json")
                if (stream != null) {
                    stream.use { input ->
                        userFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    logger.info("region_sets.json v{} aus JAR nach {} kopiert", jarVersion, userFile.absolutePath)
                } else {
                    logger.warn("region_sets.json nicht in JAR-Ressourcen gefunden")
                }
            } catch (e: Exception) {
                logger.warn("Fehler beim Kopieren von region_sets.json: {}", e.message)
            }
        }

        // Laden
        loadFromFile(userFile)
        mitgeliefert = sets
        eigenerOrdner = File(speciesDir, EigeneArtenlisten.ORDNER)
        eigeneNeuLaden()
    }

    /** Ordner der eigenen Listen (zum Austausch mit PIROL); null vor [initialize]. */
    fun eigenerOrdner(): File? = eigenerOrdner

    @Synchronized
    fun eigeneNeuLaden() {
        val ordner = eigenerOrdner ?: return
        val r = EigeneArtenlisten.laden(ordner)
        eigene = r.listen
        eigeneHinweise = r.hinweise
        zusammensetzen()
    }

    fun loadSets(): List<RegionSet> = sets

    /** PIROL-Ordner setzen (auch Listen-Repo mit Unterordnern) und einlesen; null = keiner. */
    @Synchronized
    fun pirolOrdnerSetzen(ordner: File?) {
        pirolOrdner = ordner?.takeIf { it.isDirectory }
        pirolNeuLaden()
    }

    fun pirolOrdner(): File? = pirolOrdner

    @Synchronized
    fun pirolNeuLaden() {
        val o = pirolOrdner
        if (o == null) { pirol = emptyList(); pirolHinweise = emptyList() } else {
            val r = EigeneArtenlisten.laden(o, unterordner = true)
            pirol = r.listen
            pirolHinweise = r.hinweise
        }
        zusammensetzen()
    }

    /** Listen im PIROL-Ordner (bearbeitbar, mit ihrer Datei). */
    fun pirolListen(): List<EigeneListe> = pirol

    /** true, wenn die Liste aus dem PIROL-Ordner stammt (gespeichert wird dann dort). */
    fun imPirolOrdner(l: EigeneListe): Boolean {
        val o = pirolOrdner?.absoluteFile ?: return false
        var d = l.datei?.absoluteFile?.parentFile
        while (d != null) { if (d == o) return true; d = d.parentFile }
        return false
    }

    /** Speichert eine Liste aus dem PIROL-Ordner an ihrem Ort (`<id>.json` im Ordner ihrer Datei). */
    @Synchronized
    fun pirolSpeichern(liste: EigeneListe) {
        val ordner = liste.datei?.absoluteFile?.parentFile ?: pirolOrdner ?: throw IllegalStateException("Kein PIROL-Ordner gewählt")
        EigeneArtenlisten.speichern(ordner, liste)
        pirolNeuLaden()
    }

    /** Loescht eine Liste im PIROL-Ordner. */
    @Synchronized
    fun pirolLoeschen(liste: EigeneListe): Boolean {
        val ordner = liste.datei?.absoluteFile?.parentFile ?: return false
        val ok = EigeneArtenlisten.loeschen(liste, ordner)
        pirolNeuLaden()
        return ok
    }

    /** Eigene Listen (bearbeitbar), nach Dateiname. */
    fun eigeneListen(): List<EigeneListe> = eigene

    /**
     * Speichert eine eigene Liste (v4-Datei) und nimmt sie sofort in die Sets auf (Artfilter, Downloads).
     * @throws IllegalStateException vor [initialize]
     */
    @Synchronized
    fun eigeneSpeichern(liste: EigeneListe) {
        val ordner = eigenerOrdner ?: throw IllegalStateException("RegionSetRegistry nicht initialisiert")
        EigeneArtenlisten.speichern(ordner, liste)
        eigeneNeuLaden()
    }

    /** Loescht die Datei einer eigenen Liste. */
    @Synchronized
    fun eigeneLoeschen(id: String): Boolean {
        val ordner = eigenerOrdner ?: return false
        val liste = eigene.firstOrNull { it.id == id } ?: return false
        val ok = EigeneArtenlisten.loeschen(liste, ordner)
        eigeneNeuLaden()
        return ok
    }

    /**
     * Importiert eine Listendatei (v3/v4, auch mit mehreren Sets, z.B. aus PIROL oder dem
     * Listen-Editor): jede Liste wird eine eigene Datei; vergebene IDs bekommen eine Nummer.
     * @return importierte Listen und Hinweise
     */
    @Synchronized
    fun eigeneImportieren(datei: File): ListenLesen {
        val ordner = eigenerOrdner ?: throw IllegalStateException("RegionSetRegistry nicht initialisiert")
        val r = EigeneArtenlisten.lesen(datei.readText(Charsets.UTF_8), datei.name)
        val vergeben = eigene.map { it.id }.toMutableSet()
        val neu = r.listen.map { l ->
            val id = EigeneArtenlisten.neueId(l.id, vergeben).also { vergeben += it }
            l.copy(id = id).also { EigeneArtenlisten.speichern(ordner, it) }
        }
        eigeneNeuLaden()
        return ListenLesen(neu, r.hinweise, r.fehler)
    }

    /** Mitgelieferte Sets, danach die eigenen Listen, dann die des PIROL-Ordners (gleiche ID: die eigene gilt). */
    private fun zusammensetzen() {
        val eigeneIds = eigene.map { it.id }.toSet()
        sets = mitgeliefert + (eigene + pirol.filter { it.id !in eigeneIds }).map {
            RegionSet(id = it.setId, nameDe = it.name, nameEn = it.nameEn.ifBlank { it.name }, descriptionDe = it.beschreibung,
                species = it.arten.toSet(), eigen = true, saison = it.saison)
        }
    }

    fun getSet(id: String): RegionSet? = sets.find { it.id == id }

    /**
     * Prueft ob eine Art im angegebenen Set enthalten ist.
     * Wenn setId == "all" oder das Set eine leere species-Liste hat → immer true.
     * Der species-Parameter kann mit Leerzeichen ("Parus major") oder
     * Unterstrich ("Parus_major") kommen — beides wird unterstuetzt.
     */
    fun isSpeciesInSet(setId: String, species: String): Boolean {
        val set = getSet(setId) ?: return true  // Set nicht gefunden → kein Filter
        if (set.species.isEmpty()) return true   // Leeres Set = alle Arten
        val normalized = species.replace(' ', '_')
        return normalized in set.species
    }

    /**
     * Wie [isSpeciesInSet], dazu die Saison der Liste: [monatTag] = Kalenderdatum der Erkennung
     * (null = unbekannt, Saison nicht auswerten). Arten ohne Saison sind ganzjaehrig plausibel.
     */
    fun isSpeciesPlausible(setId: String, species: String, monatTag: Pair<Int, Int>?): Boolean {
        if (!isSpeciesInSet(setId, species)) return false
        val set = getSet(setId) ?: return true
        return ListenSaison.inSaison(set.saison[species.replace(' ', '_')], monatTag)
    }

    /**
     * Gibt die Artenliste fuer ein Set zurueck.
     * Leere Liste = alle Arten (keine Einschraenkung).
     */
    fun getSpeciesForSet(setId: String): Set<String> {
        val set = getSet(setId) ?: return emptySet()
        return set.species
    }

    /**
     * Liest die Version aus der JAR-Ressource.
     */
    private fun getJarVersion(): Int {
        return try {
            val stream = this::class.java.getResourceAsStream("/species/region_sets.json")
            if (stream == null) return 0
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val data = json.decodeFromString<RegionSetsFile>(text)
            data.version
        } catch (e: Exception) {
            logger.debug("Konnte JAR-Version nicht lesen: {}", e.message)
            0
        }
    }

    /**
     * Liest die Version aus der User-Datei.
     */
    private fun getUserFileVersion(file: File): Int {
        return try {
            val text = file.readText(Charsets.UTF_8)
            val data = json.decodeFromString<RegionSetsFile>(text)
            data.version
        } catch (e: Exception) {
            logger.debug("Konnte User-File-Version nicht lesen: {}", e.message)
            0
        }
    }

    /**
     * Laedt die Region-Sets aus einer JSON-Datei.
     */
    private fun loadFromFile(file: File) {
        sets = try {
            if (!file.exists()) {
                logger.warn("region_sets.json nicht gefunden: {} — Fallback auf JAR-Ressource", file.absolutePath)
                loadFromResource()
            } else {
                val text = file.readText(Charsets.UTF_8)
                parseSetsJson(text)
            }
        } catch (e: Exception) {
            logger.warn("Fehler beim Laden von region_sets.json: {} — Fallback auf JAR-Ressource", e.message)
            loadFromResource()
        }
        logger.debug("RegionSetRegistry geladen: {} Sets", sets.size)
    }

    /**
     * Fallback: Laedt direkt aus der JAR-Ressource.
     */
    private fun loadFromResource(): List<RegionSet> {
        return try {
            val stream = this::class.java.getResourceAsStream("/species/region_sets.json")
            if (stream == null) {
                logger.warn("region_sets.json nicht in JAR-Ressourcen gefunden — Fallback auf 'all'")
                listOf(fallbackAllSet())
            } else {
                val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parseSetsJson(text)
            }
        } catch (e: Exception) {
            logger.warn("Fehler beim Laden aus JAR-Ressource: {}", e.message)
            listOf(fallbackAllSet())
        }
    }

    /**
     * Parst den JSON-Text und baut die Sets-Liste auf.
     */
    private fun parseSetsJson(text: String): List<RegionSet> {
        val data = json.decodeFromString<RegionSetsFile>(text)
        return data.sets.map { entry ->
            RegionSet(
                id = entry.id,
                nameDe = entry.nameDe,
                nameEn = entry.nameEn,
                descriptionDe = entry.descriptionDe,
                species = entry.species.toSet()
            )
        }
    }

    private fun fallbackAllSet() = RegionSet(
        id = "all",
        nameDe = "Alle Arten",
        nameEn = "All Species",
        descriptionDe = "Alle vom Modell unterstützten Arten",
        species = emptySet()
    )
}

// JSON-Struktur fuer region_sets.json
@Serializable
private data class RegionSetsFile(
    val version: Int = 1,
    val sets: List<RegionSetEntry> = emptyList()
)

@Serializable
private data class RegionSetEntry(
    val id: String,
    @SerialName("name_de") val nameDe: String,
    @SerialName("name_en") val nameEn: String,
    @SerialName("description_de") val descriptionDe: String,
    val species: List<String> = emptyList()
)
