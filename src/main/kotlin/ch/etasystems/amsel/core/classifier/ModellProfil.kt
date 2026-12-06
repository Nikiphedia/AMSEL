package ch.etasystems.amsel.core.classifier

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.exp

/** Wie die Namen in der Label-Datei eines Profils stehen. */
data class ProfilLabelSpalten(
    val datei: String,
    val sha256: String?,
    val trenner: Char,
    val kopfzeile: Boolean,
    /** Spaltenname (bei Kopfzeile) oder 0-basierter Index als Text */
    val wissenschaftlich: String,
    val trivial: String?
)

/**
 * Eigenes Modell im Profil-Format `pirol-model/1` von PIROL (`D:\S\PIROL\tools\MODEL_PROFILE_FORMAT.md`):
 * `<id>.onnx` + `<id>.pirol.json` + Label-CSV im Modellordner. Dieselben Dateien laufen in PIROL,
 * erzeugt mit dessen `tools/convert_model.py` (z.B. Nighthawk).
 *
 * @property ausgang Name des Ausgangs mit `role: "scores"`
 * @property ignorieren Klassen, die nie gemeldet werden (Vergleichsschluessel, siehe [schluessel])
 * @property minKonfidenz Mindestschwelle des Modells; wirksam ist das Maximum mit der globalen Schwelle
 * @property minQuellrate Quelle mit kleinerer Rate wird nicht hochgerechnet (Ultraschall-Modelle)
 */
data class ModellProfil(
    val id: String,
    val name: String,
    val lizenz: String,
    val modellDatei: String,
    val modellSha256: String,
    val ausgang: String,
    val transform: String,
    val labels: ProfilLabelSpalten,
    val ignorieren: Set<String> = emptySet(),
    val minKonfidenz: Float? = null,
    val minQuellrate: Int? = null,
    val sampleRate: Int,
    val fensterSek: Float
) {
    val softmax: Boolean get() = transform == "softmax"

    /** Zeile fuer die Modelltabelle: alles, was der Klassifikator fuer dieses Modell braucht. */
    fun adapter(): ModellAdapter = ModellAdapter(
        art = id, name = name, version = "",
        sampleRate = sampleRate, fensterSek = fensterSek, fensterFest = true,
        labelFormat = LabelFormat.PROFIL_CSV, spitze = null,
        wert = when (transform) {
            "sigmoid" -> { x -> (1.0 / (1.0 + exp(-x.toDouble()))).toFloat() }
            else -> { x -> x }   // "none"; "softmax" rechnet der Klassifikator ueber das ganze Fenster
        },
        profil = this
    )

    companion object {
        const val SCHEMA = "pirol-model/1"
        const val ENDUNG = ".pirol.json"

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private val ID_MUSTER = Regex("^[a-z0-9_]+$")

        /** Gelesene Profile je Profildatei (Pfad, Aenderungszeit) und Anzeigename je Modellart. */
        // auch Fehlversuche (null), damit ein kaputtes Profil nicht bei jedem Aufruf neu gelesen wird
        private val cache = ConcurrentHashMap<String, Pair<Long, ModellProfil?>>()
        private val namen = ConcurrentHashMap<String, String>()

        /** Vergleich von Artnamen wie PIROL: ohne Gross/Klein, Leerzeichen = Unterstrich. */
        fun schluessel(name: String) = name.trim().replace(' ', '_').lowercase()

        /** Profildatei zu einer ONNX-Datei: `<Name>.pirol.json` daneben. */
        fun profilDatei(onnx: File): File = File(onnx.absoluteFile.parentFile, onnx.nameWithoutExtension + ENDUNG)

        /**
         * Profil zu einer ONNX-Datei, wenn daneben eines liegt und es auf diese Datei zeigt.
         * Ein fehlerhaftes Profil gibt null (Grund ueber [lesen]).
         */
        fun fuerModell(onnx: File): ModellProfil? {
            val datei = profilDatei(onnx)
            if (!datei.isFile) return null
            val schluessel = datei.absolutePath
            val zeit = datei.lastModified()
            cache[schluessel]?.let { (z, p) -> if (z == zeit) return p }
            val p = (try { lesen(datei.readText(Charsets.UTF_8)) } catch (_: Exception) { null })
                ?.takeIf { it.modellDatei.equals(onnx.name, ignoreCase = true) }
            cache[schluessel] = zeit to p
            if (p != null) namen[p.id] = p.name
            return p
        }

        /** Alle Profile eines Modellordners einmal lesen (beim Start: Anzeigenamen der Modellarten). */
        fun ordnerLesen(ordner: File) {
            ordner.listFiles { f -> f.isFile && f.name.endsWith(ENDUNG, ignoreCase = true) }?.forEach { d ->
                fuerModell(File(ordner, d.name.dropLast(ENDUNG.length) + ".onnx"))
            }
        }

        /** Grund, warum die Profildatei neben [onnx] nicht taugt; null = taugt oder fehlt. */
        fun fehler(onnx: File): String? {
            val datei = profilDatei(onnx)
            if (!datei.isFile) return null
            return try {
                val p = lesen(datei.readText(Charsets.UTF_8))
                if (!p.modellDatei.equals(onnx.name, ignoreCase = true)) "${datei.name}: modelFile ist ${p.modellDatei}, nicht ${onnx.name}" else null
            } catch (e: Exception) { "${datei.name}: ${e.message}" }
        }

        /**
         * Dateinamen aller Label-Dateien, die ein Profil nennt (`labels.<schluessel>.file`), ohne Ordneranteil:
         * ein Profil darf nichts ausserhalb des Modellordners holen oder ablegen.
         */
        fun labelDateien(text: String): List<String> {
            val o = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
            val l = o["labels"] as? JsonObject ?: return emptyList()
            return l.values.mapNotNull { (it as? JsonObject)?.text("file") }
                .map { File(it).name }.filter { it.isNotBlank() }.distinct()
        }

        /**
         * Gewaehlte Datei beim Hinzufuegen: eine ONNX-Datei, oder ein Profil `<id>.pirol.json`,
         * dann die ONNX-Datei, die es nennt (im selben Ordner). Fehler mit Grund als [IllegalArgumentException].
         */
        fun onnxZuAuswahl(gewaehlt: File): File {
            if (!gewaehlt.name.endsWith(ENDUNG, ignoreCase = true)) return gewaehlt
            val p = lesen(gewaehlt.readText(Charsets.UTF_8))
            val onnx = File(gewaehlt.absoluteFile.parentFile, File(p.modellDatei).name)
            require(onnx.isFile) { "${gewaehlt.name} nennt ${p.modellDatei}, die Datei liegt nicht daneben" }
            // Das Profil gilt nur unter dem Namen <ONNX-Name>.pirol.json
            require(profilDatei(onnx).name.equals(gewaehlt.name, ignoreCase = true)) {
                "Profil muss ${profilDatei(onnx).name} heissen (wie die ONNX-Datei)"
            }
            return onnx
        }

        /** Anzeigename einer Modellart aus einem schon gelesenen Profil. */
        fun name(art: String): String? = namen[art]

        /** Liest ein Profil; Verstoesse gegen das Format als [IllegalArgumentException] mit Grund. */
        fun lesen(text: String): ModellProfil {
            val o = json.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException("JSON-Objekt erwartet")
            val schema = o.text("schema")
            require(schema == SCHEMA) { "schema ist \"$schema\", erwartet $SCHEMA" }
            val id = o.text("id") ?: throw IllegalArgumentException("id fehlt")
            require(ID_MUSTER.matches(id)) { "id \"$id\" ist nicht [a-z0-9_]+" }
            require(o.text("runtime") == "onnx") { "runtime muss onnx sein" }
            val modellDatei = o.text("modelFile") ?: throw IllegalArgumentException("modelFile fehlt")
            val sha = o.text("modelSha256") ?: throw IllegalArgumentException("modelSha256 fehlt")
            val lizenz = o.text("license") ?: throw IllegalArgumentException("license fehlt")

            val input = o["input"] as? JsonObject ?: throw IllegalArgumentException("input fehlt")
            require((input.text("layout") ?: "waveform") == "waveform") { "nur layout waveform wird unterstuetzt" }
            val rate = input.zahl("sampleRate")?.toInt()?.takeIf { it in 1000..2_000_000 }
                ?: throw IllegalArgumentException("input.sampleRate fehlt oder ungueltig")
            val fenster = input.zahl("windowSec")?.toFloat()?.takeIf { it > 0f && it <= 60f }
                ?: throw IllegalArgumentException("input.windowSec fehlt oder ungueltig")
            val minQuelle = input.zahl("minSourceRate")?.toInt()
            if (minQuelle != null) require(minQuelle in 1000..2_000_000) { "input.minSourceRate ausserhalb 1000..2000000" }

            val ausgaenge = (o["outputs"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?: throw IllegalArgumentException("outputs fehlt")
            val scores = ausgaenge.filter { it.text("role") == "scores" }
            require(scores.size == 1) { "genau ein Ausgang mit role scores erwartet, gefunden ${scores.size}" }
            val s = scores.single()
            val ausgang = s.text("name") ?: throw IllegalArgumentException("Name des scores-Ausgangs fehlt")
            val transform = s.text("transform") ?: "none"
            require(transform in setOf("none", "sigmoid", "softmax")) { "transform \"$transform\" unbekannt" }
            val minKonf = s.zahl("minConfidence")?.toFloat()
            if (minKonf != null) require(minKonf in 0f..1f) { "minConfidence ausserhalb 0..1" }
            val ignorieren = (s["ignoreLabels"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.let(::schluessel) }?.toSet().orEmpty()

            val labelSchluessel = s.text("labels") ?: throw IllegalArgumentException("labels des scores-Ausgangs fehlt")
            val l = (o["labels"] as? JsonObject)?.get(labelSchluessel) as? JsonObject
                ?: throw IllegalArgumentException("labels.$labelSchluessel fehlt")
            val trenner = when (val t = l.text("delimiter") ?: ",") { ",", ";" -> t[0]; "\t", "\\t" -> '\t'; else -> throw IllegalArgumentException("delimiter \"$t\" unbekannt") }
            val spalten = ProfilLabelSpalten(
                datei = l.text("file") ?: throw IllegalArgumentException("labels.$labelSchluessel.file fehlt"),
                sha256 = l.text("sha256"),
                trenner = trenner,
                kopfzeile = (l["header"] as? JsonPrimitive)?.booleanOrNull ?: true,
                wissenschaftlich = l.text("scientificColumn") ?: "0",
                trivial = l.text("commonColumn")
            )
            return ModellProfil(
                id = id, name = o.text("name") ?: id, lizenz = lizenz, modellDatei = modellDatei, modellSha256 = sha.lowercase(),
                ausgang = ausgang, transform = transform, labels = spalten, ignorieren = ignorieren,
                minKonfidenz = minKonf, minQuellrate = minQuelle, sampleRate = rate, fensterSek = fenster
            )
        }

        /** Liest die Label-CSV eines Profils: Zeile n (nach der Kopfzeile) = Klasse n. */
        fun labelsLesen(datei: File, s: ProfilLabelSpalten, ignorieren: Set<String>): ModellLabels {
            val zeilen = datei.readLines(Charsets.UTF_8).map { it.trimStart('\uFEFF') }.dropLastWhile { it.isBlank() }
            val kopf = if (s.kopfzeile) zeilen.firstOrNull()?.let { felder(it, s.trenner) }.orEmpty() else emptyList()
            fun index(spalte: String): Int = spalte.toIntOrNull()
                ?: kopf.indexOf(spalte).also { require(it >= 0) { "Spalte \"$spalte\" fehlt in ${datei.name}" } }
            val iWiss = index(s.wissenschaftlich)
            val iTrivial = s.trivial?.let { index(it) }
            val sci = ArrayList<String>()
            val com = ArrayList<String>()
            for (zeile in if (s.kopfzeile) zeilen.drop(1) else zeilen) {
                val f = felder(zeile, s.trenner)
                sci += f.getOrElse(iWiss) { "" }.trim().replace('_', ' ')
                com += iTrivial?.let { f.getOrElse(it) { "" }.trim() }.orEmpty()
            }
            return ModellLabels(sci, com, BooleanArray(sci.size) { sci[it].isNotEmpty() && schluessel(sci[it]) !in ignorieren })
        }

        /** Eine CSV-Zeile in Felder; doppelte Anfuehrungszeichen schuetzen Trenner, "" ist ein Zeichen. */
        internal fun felder(zeile: String, trenner: Char): List<String> {
            val aus = ArrayList<String>()
            val sb = StringBuilder()
            var inAnf = false
            var i = 0
            while (i < zeile.length) {
                val c = zeile[i]
                when {
                    c == '"' && inAnf && i + 1 < zeile.length && zeile[i + 1] == '"' -> { sb.append('"'); i++ }
                    c == '"' -> inAnf = !inAnf
                    c == trenner && !inAnf -> { aus += sb.toString(); sb.clear() }
                    else -> sb.append(c)
                }
                i++
            }
            aus += sb.toString()
            return aus
        }

        /** SHA-256 einer Datei, klein geschrieben. */
        fun sha256(datei: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            datei.inputStream().use { ein ->
                val puffer = ByteArray(1 shl 16)
                while (true) { val n = ein.read(puffer); if (n < 0) break; md.update(puffer, 0, n) }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        private fun JsonObject.text(feld: String): String? =
            (this[feld] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content?.takeIf { it.isNotBlank() }

        private fun JsonObject.zahl(feld: String): Double? =
            (this[feld] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.doubleOrNull ?: it.intOrNull?.toDouble() }
    }
}
