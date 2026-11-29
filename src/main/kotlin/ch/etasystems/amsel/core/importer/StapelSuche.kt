package ch.etasystems.amsel.core.importer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipFile

/** Was der Stapel in einem Ordner gefunden hat. */
enum class StapelArt { PIROL_SESSION, SITTA_AUFNAHME, AUFNAHME }

/**
 * Ein Arbeitsschritt des Stapels.
 * @param sittaTabellen bei Sitta: Raven-Tabellen von Sitta im selben Ordner (Ortung, BirdNET)
 * @param zeitpunkt Aufnahmebeginn in Ortszeit: PIROL aus `startedAt`, Sitta aus dem Dateinamen (UTC),
 *   sonst das Aenderungsdatum der Datei
 * @param zeitAusDateidatum true, wenn [zeitpunkt] nur das Aenderungsdatum ist
 */
data class StapelEintrag(
    val pfad: File,
    val art: StapelArt,
    val sittaTabellen: List<File> = emptyList(),
    val zeitpunkt: LocalDateTime? = null,
    val zeitAusDateidatum: Boolean = false
)

/**
 * Sucht in einem Ordner (auf Wunsch mit Unterordnern), was der Stapel verarbeiten kann:
 * PIROL-Sessions (Ordner mit `session.json` oder Session-ZIP), Sitta-Aufnahmen
 * (`<JJJJMMTT>T<hhmmss>Z-<Geraet>.wav`) und uebrige Aufnahmen.
 *
 * In einen Session-Ordner steigt die Suche nicht ab (Segmente und Memos gehoeren zur Session).
 * Ein ZIP, das schon daneben entpackt ist, zaehlt nicht doppelt.
 */
object StapelSuche {

    private val SITTA_NAME = Regex("""^\d{8}T\d{6}Z-.+\.wav$""", RegexOption.IGNORE_CASE)

    fun istSittaAufnahme(datei: File): Boolean = SITTA_NAME.matches(datei.name)

    private fun istPirolZip(datei: File): Boolean = datei.extension.equals("zip", ignoreCase = true) && try {
        ZipFile(datei).use { it.getEntry("session.json") != null }
    } catch (_: Exception) { false }

    /** Sitta-Tabelle: Raven-Tabelle mit `Begin File` und `File Offset (s)` (siehe RavenSelectionImporter). */
    private fun istSittaTabelle(datei: File): Boolean {
        if (!datei.isFile || !datei.name.endsWith(".txt", ignoreCase = true)) return false
        val kopf = try { datei.bufferedReader().use { it.readLine() }.orEmpty() } catch (_: Exception) { return false }
        val spalten = kopf.split('\t').map { it.trim() }
        return "Begin File" in spalten && "File Offset (s)" in spalten
    }

    /**
     * Aeltere Sitta-Ortung ohne Zusatz (`<chunk>.Table.1.selections.txt`) auslassen, wenn daneben
     * die neue `<chunk>-ortung.Table.1.selections.txt` liegt: sonst kaeme jede Ortung fast doppelt.
     */
    internal fun ohneAlteOrtung(tabellen: List<File>): List<File> {
        fun stamm(f: File) = f.name.substringBefore(".Table.", f.nameWithoutExtension).lowercase()
        val staemme = tabellen.map { stamm(it) }.toSet()
        return tabellen.filter { "${stamm(it)}-ortung" !in staemme }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val SITTA_ZEIT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    /** `startedAt` aus session.json (ISO 8601 mit Offset, Ortszeit der Aufnahme). */
    internal fun sessionBeginn(sessionText: String): LocalDateTime? = try {
        json.parseToJsonElement(sessionText).jsonObject["startedAt"]?.jsonPrimitive?.content
            ?.let { OffsetDateTime.parse(it).toLocalDateTime() }
    } catch (_: Exception) { null }

    /** Sitta-Name `<JJJJMMTT>T<hhmmss>Z-...`: UTC, umgerechnet in [zone]. */
    internal fun sittaBeginn(name: String, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime? = try {
        LocalDateTime.parse(name.take(15), SITTA_ZEIT).atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDateTime()
    } catch (_: Exception) { null }

    private fun zipSessionBeginn(zip: File): LocalDateTime? = try {
        ZipFile(zip).use { z -> z.getEntry("session.json")?.let { e -> sessionBeginn(z.getInputStream(e).bufferedReader().use { it.readText() }) } }
    } catch (_: Exception) { null }

    private fun dateidatum(f: File): LocalDateTime? =
        f.lastModified().takeIf { it > 0 }?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()) }

    fun suche(wurzel: File, unterordner: Boolean): List<StapelEintrag> {
        val ergebnis = ArrayList<StapelEintrag>()
        fun ordner(o: File) {
            val session = File(o, "session.json")
            if (session.isFile) {
                val beginn = try { sessionBeginn(session.readText()) } catch (_: Exception) { null }
                ergebnis += StapelEintrag(o, StapelArt.PIROL_SESSION, zeitpunkt = beginn ?: dateidatum(session), zeitAusDateidatum = beginn == null)
                return
            }
            val inhalt = o.listFiles()?.sortedBy { it.name.lowercase() }.orEmpty()
            val sittaTabellen by lazy { ohneAlteOrtung(inhalt.filter { istSittaTabelle(it) }) }
            for (f in inhalt.filter { it.isFile }) {
                when {
                    f.extension.lowercase() in AUDIO_ENDUNGEN ->
                        ergebnis += if (istSittaAufnahme(f)) {
                            val beginn = sittaBeginn(f.name)
                            StapelEintrag(f, StapelArt.SITTA_AUFNAHME, sittaTabellen, beginn ?: dateidatum(f), beginn == null)
                        } else StapelEintrag(f, StapelArt.AUFNAHME, zeitpunkt = dateidatum(f), zeitAusDateidatum = true)
                    istPirolZip(f) && !File(File(o, f.nameWithoutExtension), "session.json").isFile -> {
                        val beginn = zipSessionBeginn(f)
                        ergebnis += StapelEintrag(f, StapelArt.PIROL_SESSION, zeitpunkt = beginn ?: dateidatum(f), zeitAusDateidatum = beginn == null)
                    }
                }
            }
            if (unterordner) inhalt.filter { it.isDirectory }.forEach { ordner(it) }
        }
        if (wurzel.isDirectory) ordner(wurzel)
        return ergebnis
    }
}
