package ch.etasystems.amsel.core.importer

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import ch.etasystems.amsel.data.SpeciesRegistry
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.Locale

/**
 * Zusatzangaben aus `detections.jsonl` einer PIROL-Session (oder `detections.rescan-<id>.jsonl`
 * einer Rescan-Variante), die in der Raven-Tabelle fehlen: weitere Kandidaten des Modells und die
 * Genauigkeit der Position. Bei Tabellen bis PIROL 0.1.4 ausserdem Stueckzahl, Atlascode, Notiz
 * und Sprach-Memo der Detektion.
 *
 * Verifikation, Korrektur und Position kommen weiter aus der Raven-Tabelle: dort hat PIROL sie
 * angewandt, in `detections.jsonl` stehen sie nicht zuverlaessig (Antwort PIROL 2026-11-28b, Befund 1).
 * Aus `verifications.jsonl` nur die Art, die das Modell erkannt hatte, bevor der Nutzer eine
 * Alternative gewaehlt hat (Antwort PIROL 2026-12-02).
 * Die Zuordnung laeuft ueber die Spalte `Cluster` der Tabelle (= `id` der Detektion).
 */
object PirolDetektionen {

    /** Spaltenname, unter dem die Genauigkeit der Position in [Annotation.zusatz] steht. */
    const val GENAUIGKEIT = "GPS Accuracy (m)"

    /** Spaltenname fuer die Art des Modells, wenn im Feld eine Alternative gewaehlt wurde. */
    const val MODELLART = "Model Species"

    /** Aktion in `verifications.jsonl`: Nutzer hat eine Alternative gewaehlt, `newValue` = Art davor. */
    private const val ALTERNATIVE_GEWAEHLT = "ALTERNATIVE_CONFIRMED"

    /** Weiterer Kandidat des Modells fuer dasselbe Fenster. */
    data class Alternative(val wissenschaftlich: String, val landesname: String, val konfidenz: Float)

    /** Die Felder einer Detektion, die AMSEL zusaetzlich zur Tabelle uebernimmt. */
    data class Detektion(
        val id: String,
        val wissenschaftlich: String,
        val alternativen: List<Alternative> = emptyList(),
        val genauigkeitM: Float? = null,
        val anzahl: Int? = null,
        val atlasCode: String? = null,
        val notiz: String? = null,
        val memo: String? = null,
        /** Art des Modells, wenn der Nutzer eine Alternative gewaehlt hat; null = keine Wahl */
        val modellArt: String? = null,
        /** `timestampMs`: Wanduhrzeit des Fensterbeginns (Epoch-ms); stimmt auch bei PIROL vor 0.2.1 */
        val zeitMs: Long? = null,
        /** `chunkStartSec`: Fensterbeginn auf der Achse der ganzen Session (ueber alle Segmente) */
        val fensterSec: Double? = null
    )

    /** Ergebnis von [ergaenze]: die Annotationen und wie viele davon etwas dazubekommen haben. */
    data class Ergaenzung(val annotationen: List<Annotation>, val ergaenzt: Int, val mitAlternativen: Int)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * Detektionsdatei zu einer PIROL-Tabelle im selben Ordner: `recording.selections.txt` ->
     * `detections.jsonl`, `recording.rescan-<id>.selections.txt` -> `detections.rescan-<id>.jsonl`.
     * null = anderer Dateiname (die Tabelle wurde umbenannt) oder die Datei fehlt.
     */
    fun dateiZurTabelle(tabelle: File): File? {
        val name = tabelle.name
        val detektionen = when {
            name == "recording.selections.txt" -> "detections.jsonl"
            name.startsWith("recording.rescan-") && name.endsWith(".selections.txt") ->
                "detections.rescan-" + name.removePrefix("recording.rescan-").removeSuffix(".selections.txt") + ".jsonl"
            else -> return null
        }
        return File(tabelle.absoluteFile.parentFile, detektionen).takeIf { it.isFile }
    }

    /**
     * Liest eine Detektionsdatei samt ihrer Zusatzdatei mit Updates (`detections.updates.jsonl`,
     * bei Varianten `detections.updates.rescan-<id>.jsonl`), die PIROL bei einem Abbruch der
     * Aufnahme oder des Rescans noch nicht zusammengefuehrt hat. Je Id gilt die letzte Zeile.
     * Unlesbare Zeilen werden uebersprungen.
     */
    fun lese(datei: File): Map<String, Detektion> {
        val ergebnis = LinkedHashMap<String, Detektion>()
        val zusatz = zusatzDatei(datei)
        for (quelle in listOfNotNull(datei, zusatz?.takeIf { it.isFile })) {
            quelle.bufferedReader(Charsets.UTF_8).useLines { zeilen ->
                zeilen.filter { it.isNotBlank() }.forEach { zeile -> parseZeile(zeile)?.let { ergebnis[it.id] = it } }
            }
        }
        val verifikationen = verifikationsDatei(datei)?.takeIf { it.isFile } ?: return ergebnis
        val modellArten = try {
            modellArten(verifikationen.readText(Charsets.UTF_8))
        } catch (_: Exception) { emptyMap() }
        for ((id, art) in modellArten) ergebnis[id]?.let { ergebnis[id] = it.copy(modellArt = art) }
        return ergebnis
    }

    /**
     * Verifikationsdatei zu einer Detektionsdatei: `detections.jsonl` -> `verifications.jsonl`,
     * `detections.rescan-<id>.jsonl` -> `verifications.rescan-<id>.jsonl`; null = anderer Name.
     */
    internal fun verifikationsDatei(datei: File): File? {
        val name = datei.name
        val v = when {
            name == "detections.jsonl" -> "verifications.jsonl"
            name.startsWith("detections.rescan-") && name.endsWith(".jsonl") ->
                "verifications.rescan-" + name.removePrefix("detections.rescan-")
            else -> return null
        }
        return File(datei.absoluteFile.parentFile, v)
    }

    /**
     * Art des Modells je Detektion aus dem Text von `verifications.jsonl`: `newValue` des ersten
     * Ereignisses ALTERNATIVE_CONFIRMED einer Detektion (bei mehrfacher Wahl die Modell-Art).
     * Ein rueckgaengig gemachtes Ereignis steht nicht mehr in der Datei. Unlesbare Zeilen fallen weg.
     */
    internal fun modellArten(text: String): Map<String, String> {
        val ergebnis = LinkedHashMap<String, String>()
        for (zeile in text.lineSequence()) {
            if (zeile.isBlank()) continue
            val obj = try { json.parseToJsonElement(zeile).jsonObject } catch (_: Exception) { continue }
            if (obj.text("actionType") != ALTERNATIVE_GEWAEHLT) continue
            val id = obj.text("detectionId") ?: continue
            val art = obj.text("newValue")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            ergebnis.putIfAbsent(id, art.replace('_', ' '))
        }
        return ergebnis
    }

    /** Zusatzdatei mit Updates zu einer Detektionsdatei; null = kein Detektionsdateiname. */
    internal fun zusatzDatei(datei: File): File? {
        val name = datei.name
        val zusatz = when {
            name == "detections.jsonl" -> "detections.updates.jsonl"
            name.startsWith("detections.rescan-") && name.endsWith(".jsonl") ->
                "detections.updates.rescan-" + name.removePrefix("detections.rescan-")
            else -> return null
        }
        return File(datei.absoluteFile.parentFile, zusatz)
    }

    /** Eine Zeile von `detections.jsonl`; null = unlesbar oder ohne Id. */
    internal fun parseZeile(zeile: String): Detektion? {
        val obj = try { json.parseToJsonElement(zeile).jsonObject } catch (_: Exception) { return null }
        val id = obj.text("id") ?: return null
        val alternativen = try {
            obj["candidates"]?.takeIf { it !is JsonNull }?.jsonArray?.mapNotNull { e ->
                val k = e as? JsonObject ?: return@mapNotNull null
                val name = k.text("scientificName") ?: return@mapNotNull null
                val konfidenz = k.zahl("confidence")?.toFloat() ?: return@mapNotNull null
                Alternative(name, k.text("commonName").orEmpty(), konfidenz)
            }.orEmpty()
        } catch (_: Exception) { emptyList() }
        return Detektion(
            id = id,
            wissenschaftlich = obj.text("scientificName").orEmpty(),
            alternativen = alternativen,
            genauigkeitM = obj.zahl("locationAccuracyM")?.toFloat()?.takeIf { it >= 0f },
            anzahl = obj.zahl("count")?.toInt(),
            atlasCode = obj.text("atlasCode")?.takeIf { it.isNotBlank() },
            notiz = obj.text("note")?.takeIf { it.isNotBlank() },
            memo = obj.text("voiceMemoFile")?.takeIf { it.isNotBlank() },
            zeitMs = obj.zahl("timestampMs")?.toLong()?.takeIf { it > 0L },
            fensterSec = obj.zahl("chunkStartSec")?.takeIf { it >= 0.0 }
        )
    }

    /** Groesster plausibler Versatz: Preroll bis 30 s plus Startdauer (Info PIROL 2026-12-07). */
    private const val MAX_VERSATZ_SEC = 60.0

    /** Kleinerer Versatz gilt als Messrauschen (gemessen: `timestampMs` schwankt um rund 0.04 s). */
    private const val MIN_VERSATZ_SEC = 0.1

    /**
     * Um wie viele Sekunden "Begin Date Time" der Tabelle zu spaet liegt. Bis PIROL 0.2.1 war
     * `startedAt` der Startdruck statt des ersten Samples; die Tabelle rechnet ab `startedAt`,
     * `timestampMs` in `detections.jsonl` war schon immer richtig (Info PIROL 2026-12-07).
     *
     * Je Zeile: (Wanduhrzeit - Zeit in der Datei) - (`timestampMs` - `chunkStartSec`). Die Tabelle
     * zaehlt je Segmentdatei, `chunkStartSec` ueber die ganze Session: ab dem zweiten Segment kommt
     * der Anfang des Segments dazu. Deshalb je Datei der Median, davon der kleinste (erstes Segment).
     * Nur Zeilen auf voller Sekunde (bis 0.1.4 rundete die Tabelle die Wanduhrzeit ab), keine
     * manuellen Eintraege und keine Zeilen ohne Detektion.
     *
     * @return Versatz in Sekunden, null = keiner (PIROL ab 0.2.1) oder nicht bestimmbar
     */
    fun startVersatz(annotationen: List<Annotation>, detektionen: Map<String, Detektion>): Double? {
        if (detektionen.isEmpty()) return null
        val jeDatei = HashMap<String, MutableList<Double>>()
        for (a in annotationen) {
            if (a.endTimeSec <= a.startTimeSec || a.zusatz["Manual"]?.trim() == "1") continue
            if (a.startTimeSec != a.startTimeSec.toLong().toFloat()) continue
            val d = a.zusatz["Cluster"]?.let { detektionen[it] } ?: continue
            val zeitMs = d.zeitMs ?: continue
            val fenster = d.fensterSec ?: continue
            val wanduhr = try {
                java.time.OffsetDateTime.parse(a.zusatz["Begin Date Time"]?.trim() ?: continue).toInstant()
            } catch (_: Exception) { continue }
            val tabelle = wanduhr.epochSecond + wanduhr.nano / 1e9 - a.startTimeSec
            val detektion = zeitMs / 1000.0 - fenster
            jeDatei.getOrPut(a.audioFileId) { ArrayList() } += tabelle - detektion
        }
        // Auf Millisekunden (timestampMs ist ganzzahlig): keine Rechenreste in der korrigierten Uhrzeit
        val versatz = jeDatei.values.minOfOrNull { median(it) }?.let { Math.round(it * 1000) / 1000.0 } ?: return null
        return versatz.takeIf { it >= MIN_VERSATZ_SEC && it <= MAX_VERSATZ_SEC }
    }

    private fun median(werte: List<Double>): Double {
        val s = werte.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /**
     * Ergaenzt importierte Annotationen einer PIROL-Tabelle um die Angaben aus [detektionen]:
     *
     * - weitere Kandidaten (ohne Arten, die die Annotation schon fuehrt, nur unterhalb der
     *   Konfidenz der Erkennung); bei einer abgelehnten Erkennung gelten sie ebenfalls als
     *   abgelehnt (PIROL: "abgelehnt" = nichts gefunden), sonst sind sie offen
     * - Genauigkeit der Position unter [GENAUIGKEIT]
     * - Stueckzahl, Atlascode, Notiz und Memo nur, wenn die Tabelle die Spalte nicht hat (bis 0.1.4);
     *   eine leere Zelle einer vorhandenen Spalte bleibt leer
     *
     * Annotationen ohne `Cluster` oder ohne passende Detektion bleiben unveraendert.
     *
     * @param spalten Spaltennamen der Tabelle ([ch.etasystems.amsel.core.export.RavenImportResult.spalten])
     */
    fun ergaenze(annotationen: List<Annotation>, detektionen: Map<String, Detektion>, spalten: Collection<String>): Ergaenzung {
        if (detektionen.isEmpty()) return Ergaenzung(annotationen, 0, 0)
        var ergaenzt = 0
        var mitAlternativen = 0
        val neu = annotationen.map { a ->
            val d = a.zusatz["Cluster"]?.let { detektionen[it] } ?: return@map a
            val zusatz = LinkedHashMap(a.zusatz)
            d.genauigkeitM?.let { zusatz[GENAUIGKEIT] = String.format(Locale.US, "%.1f", it) }
            if ("Count" !in spalten) d.anzahl?.takeIf { it != 1 }?.let { zusatz["Count"] = it.toString() }
            if ("Atlas Code" !in spalten) d.atlasCode?.let { zusatz["Atlas Code"] = it }
            if ("Note" !in spalten) d.notiz?.let { zusatz["Note"] = it }
            if ("Memo" !in spalten) d.memo?.let { zusatz["Memo"] = it }
            // Gewaehlte Alternative: welche Art das Modell gemeldet hatte (nur wenn sie sich unterscheidet)
            val gewaehlt = a.candidates.firstOrNull { it.verified }?.scientificName
                ?: a.candidates.firstOrNull()?.scientificName.orEmpty()
            val modellArt = d.modellArt?.takeIf { schluessel(it) != schluessel(gewaehlt) }
            if (modellArt != null && MODELLART !in spalten) zusatz[MODELLART] = modellArt

            val notizen = a.notes.split("; ").filter { it.isNotBlank() }.toMutableList()
            if ("Note" !in spalten && d.notiz != null && d.notiz !in notizen) notizen += d.notiz
            val memoNotiz = d.memo?.let { "Sprach-Memo: $it" }
            if ("Memo" !in spalten && memoNotiz != null && memoNotiz !in notizen) notizen += memoNotiz
            val modellNotiz = modellArt?.let { "Alternative gewählt, Modell: $it" }
            if (modellNotiz != null && modellNotiz !in notizen) notizen += modellNotiz

            // Gefuehrte Arten samt ihren anderen Namen (Alias-Datei, z.B. Bubulcus ibis = Ardea ibis)
            val bekannt = HashSet<String>()
            for (c in a.candidates) mitAliasen(c.scientificName.ifEmpty { c.species.substringBefore('_') }, bekannt)
            val abgelehnt = a.rejected
            val modell = a.candidates.firstOrNull()?.modell.orEmpty()
            // Hauptart und Exporte nehmen den Kandidaten mit der hoechsten Konfidenz. Ein weiterer
            // Kandidat darf die Erkennung deshalb nicht uebertreffen: nur unterhalb ihrer Konfidenz,
            // und gar keiner, wenn die Zeile keine traegt (manuell, Anker-Episode eines Clusters).
            val obergrenze = a.candidates.filter { !it.isManual }.maxOfOrNull { it.confidence } ?: 0f
            val weitere = d.alternativen
                .filter { it.konfidenz < obergrenze }
                .filter { it.wissenschaftlich.isNotBlank() && schluessel(it.wissenschaftlich) !in bekannt }
                .filter { mitAliasen(it.wissenschaftlich, bekannt) }
                .sortedByDescending { it.konfidenz }
                .map { alt ->
                    val wissenschaftlich = alt.wissenschaftlich.replace('_', ' ')
                    val englisch = SpeciesRegistry.getSpecies(wissenschaftlich)?.commonNames?.get("en")
                        ?: alt.landesname.ifEmpty { wissenschaftlich }
                    SpeciesCandidate(
                        species = "${wissenschaftlich}_$englisch",
                        scientificName = wissenschaftlich,
                        confidence = alt.konfidenz.coerceIn(0f, 1f),
                        rejected = abgelehnt,
                        modell = modell
                    )
                }
            val geaendert = zusatz != a.zusatz || weitere.isNotEmpty() || notizen.joinToString("; ") != a.notes
            if (!geaendert) return@map a
            ergaenzt++
            if (weitere.isNotEmpty()) mitAlternativen++
            a.copy(candidates = a.candidates + weitere, zusatz = zusatz, notes = notizen.joinToString("; "))
        }
        return Ergaenzung(neu, ergaenzt, mitAlternativen)
    }

    /** Traegt [name] und seine Aliase in [menge] ein. @return true, wenn [name] neu war */
    private fun mitAliasen(name: String, menge: MutableSet<String>): Boolean {
        val neu = menge.add(schluessel(name))
        for (anderer in ch.etasystems.amsel.data.SpeciesAliases.andereNamen(name)) menge.add(schluessel(anderer))
        return neu
    }

    /** Vergleich von Artnamen: Leerzeichen und `_` gleich, ohne Gross/Klein. */
    private fun schluessel(name: String) = name.trim().replace('_', ' ').lowercase()

    private fun JsonObject.text(feld: String): String? =
        (this[feld] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonObject.zahl(feld: String): Double? =
        (this[feld] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toDoubleOrNull()
}

/**
 * Eine Raven-Tabelle einer PIROL-Session, die sich laden laesst: das Original (vom Nutzer im Feld
 * verifiziert) oder eine Rescan-Variante (`recording.rescan-<id>.selections.txt`).
 *
 * @property id Kennung der Variante (`yyyyMMdd-HHmmss`), null = Original
 * @property titel Zeile fuer die Auswahl, z.B. "Rescan 28.11.2026 17:00 - BirdNET V3.0"
 * @property angaben weitere Angaben (Schwelle, Detektionen), leer = keine
 * @property abgebrochen Rescan nicht fertig geworden (Status ABORTED, oder RUNNING in einer exportierten Session)
 */
data class TabellenVariante(
    val tabelle: File,
    val id: String?,
    val titel: String,
    val angaben: String = "",
    val abgebrochen: Boolean = false
)

/** Liest die Rescan-Varianten einer PIROL-Session aus `rescan-<id>.json`. */
object PirolRescan {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val TABELLE = Regex("""recording\.rescan-(\d{8}-\d{6}(?:-\d+)?)\.selections\.txt""")

    /** Kennungen der Varianten mit Tabelle unter [dateien] (Namen direkt im Session-Ordner). */
    fun kennungen(dateien: Collection<String>): List<String> =
        dateien.mapNotNull { TABELLE.matchEntire(it)?.groupValues?.get(1) }

    /**
     * Original und Varianten, wie sie zur Auswahl stehen: Original zuerst, dann die Varianten,
     * juengste zuerst (Antwort PIROL 2026-11-28, Rueckfrage 3).
     *
     * @param ordner Session-Ordner (beim ZIP: der Ordner, in den entpackt wird)
     * @param dateien Namen der Dateien direkt im Session-Ordner
     * @param lies Text einer Datei im Session-Ordner, null = fehlt
     */
    fun varianten(ordner: File, dateien: Collection<String>, lies: (String) -> String?): List<TabellenVariante> {
        val original = TabellenVariante(File(ordner, "recording.selections.txt"), null, "Original (im Feld verifiziert)")
        val varianten = kennungen(dateien).sortedDescending().map { id ->
            variante(File(ordner, "recording.rescan-$id.selections.txt"), id, lies("rescan-$id.json"))
        }
        return (if ("recording.selections.txt" in dateien) listOf(original) else emptyList()) + varianten
    }

    /** Eine Variante aus dem Text von `rescan-<id>.json` (null oder unlesbar: nur die Kennung). */
    internal fun variante(tabelle: File, id: String, metaText: String?): TabellenVariante {
        val meta = try { metaText?.let { json.parseToJsonElement(it).jsonObject } } catch (_: Exception) { null }
        val wann = zeitAusKennung(id)
        val modell = meta?.text("modelName") ?: meta?.text("modelId")
        val status = meta?.text("status")?.uppercase() ?: "DONE"
        val abgebrochen = status == "ABORTED" || status == "RUNNING"
        val angaben = buildList {
            meta?.zahl("confidenceThreshold")?.let { add("Schwelle " + String.format(Locale.US, "%.2f", it)) }
            meta?.zahl("overlapPercent")?.let { add("Überlappung ${it.toInt()} %") }
            meta?.zahl("detectionCount")?.let { add("${it.toInt()} Detektionen") }
            if (abgebrochen) {
                val gescannt = meta?.zahl("scannedSec")
                val gesamt = meta?.zahl("totalSec")
                add(
                    "abgebrochen, unvollständig" +
                        if (gescannt != null && gesamt != null && gesamt > 0) " (${(100 * gescannt / gesamt).toInt()} % gescannt)" else ""
                )
            }
        }.joinToString(", ")
        return TabellenVariante(
            tabelle = tabelle,
            id = id,
            titel = "Rescan $wann" + if (modell != null) " - $modell" else "",
            angaben = angaben,
            abgebrochen = abgebrochen
        )
    }

    /** "20261128-170512" -> "28.11.2026 17:05"; anderes Format bleibt stehen. */
    internal fun zeitAusKennung(id: String): String {
        val m = Regex("""(\d{4})(\d{2})(\d{2})-(\d{2})(\d{2})\d{2}.*""").matchEntire(id) ?: return id
        val (j, mo, t, h, mi) = m.destructured
        return "$t.$mo.$j $h:$mi"
    }

    private fun JsonObject.text(feld: String): String? =
        (this[feld] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }

    private fun JsonObject.zahl(feld: String): Double? =
        (this[feld] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toDoubleOrNull()
}
