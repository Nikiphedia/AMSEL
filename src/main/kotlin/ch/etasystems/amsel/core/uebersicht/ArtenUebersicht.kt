package ch.etasystems.amsel.core.uebersicht

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import ch.etasystems.amsel.core.classifier.ModellVergleich
import ch.etasystems.amsel.core.karte.Geo
import ch.etasystems.amsel.data.AmselProject
import ch.etasystems.amsel.data.AudioReference
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Status einer Art an einer Stelle (der Kandidat dieser Art in der Annotation). */
enum class ArtStatus { OFFEN, BESTAETIGT, VERWORFEN, UNKLAR }

/**
 * Eine Erkennung einer Art in einem Projekt.
 * @param kandidat `species` des Kandidaten, der die Art traegt (Schluessel zum Setzen des Status)
 */
data class ArtErkennung(
    val projekt: File,
    val annotationId: String,
    val audioFileId: String,
    val dateiName: String,
    val artSchluessel: String,
    val artName: String,
    val wissName: String,
    val kandidat: String,
    val geraet: String,
    val tag: LocalDate?,
    val uhrzeit: LocalTime?,
    val startSec: Float,
    val endSec: Float,
    val konfidenz: Float,
    val status: ArtStatus,
    val ort: Geo?,
    val ortName: String
)

/** Alle Erkennungen einer Art an einem Tag auf einem Geraet. */
data class ArtGruppe(val tag: LocalDate?, val geraet: String, val erkennungen: List<ArtErkennung>) {
    val anzahl: Int get() = erkennungen.size
    fun zahl(s: ArtStatus): Int = erkennungen.count { it.status == s }
    val offen: Int get() = zahl(ArtStatus.OFFEN)
    /** Beste Erkennung zum Anhoeren: hoechste Konfidenz, bestaetigte zuerst */
    val beste: ArtErkennung get() = erkennungen.maxWith(compareBy<ArtErkennung>({ it.status == ArtStatus.BESTAETIGT }, { it.konfidenz }))
    val besteKonfidenz: Float get() = erkennungen.maxOf { it.konfidenz }
    /** Standort des Geraets an diesem Tag: haeufigste bekannte Position */
    val ort: Geo? get() = erkennungen.mapNotNull { it.ort }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    val ortName: String get() = erkennungen.map { it.ortName }.firstOrNull { it.isNotBlank() }.orEmpty()
    val erste: LocalTime? get() = erkennungen.mapNotNull { it.uhrzeit }.minOrNull()
    val letzte: LocalTime? get() = erkennungen.mapNotNull { it.uhrzeit }.maxOrNull()
    /** Gesamtstatus: bestaetigt, sobald eine bestaetigt ist; verworfen, wenn alle verworfen */
    val gesamt: ArtStatus get() = when {
        erkennungen.any { it.status == ArtStatus.BESTAETIGT } -> ArtStatus.BESTAETIGT
        erkennungen.all { it.status == ArtStatus.VERWORFEN } -> ArtStatus.VERWORFEN
        erkennungen.any { it.status == ArtStatus.UNKLAR } && offen == 0 -> ArtStatus.UNKLAR
        else -> ArtStatus.OFFEN
    }
}

/** Eine Art mit ihren Gruppen je Tag und Geraet. */
data class ArtZeile(val schluessel: String, val name: String, val wissName: String, val gruppen: List<ArtGruppe>) {
    val erkennungen: List<ArtErkennung> get() = gruppen.flatMap { it.erkennungen }
    val anzahl: Int get() = gruppen.sumOf { it.anzahl }
    fun zahl(s: ArtStatus): Int = gruppen.sumOf { it.zahl(s) }
    val tage: Int get() = gruppen.mapNotNull { it.tag }.distinct().size
    val geraete: List<String> get() = gruppen.map { it.geraet }.distinct().sorted()
    val besteKonfidenz: Float get() = gruppen.maxOf { it.besteKonfidenz }
    val gesamt: ArtStatus get() = when {
        gruppen.any { it.gesamt == ArtStatus.BESTAETIGT } -> ArtStatus.BESTAETIGT
        gruppen.all { it.gesamt == ArtStatus.VERWORFEN } -> ArtStatus.VERWORFEN
        else -> ArtStatus.OFFEN
    }
}

/**
 * Artenuebersicht ueber viele Projekte (z.B. das Ergebnis eines Stapels): welche Art an welchem
 * Tag wo von welchem Geraet festgestellt wurde. Bestaetigen und Verwerfen wirkt auf den Kandidaten
 * der Art in jeder Annotation, nicht auf die ganze Annotation.
 */
object ArtenUebersicht {

    /** Sitta-Name `<JJJJMMTT>T<hhmmss>Z-<Geraet>.wav` */
    private val SITTA = Regex("""^(\d{8}T\d{6})Z-([A-Za-z0-9]+)""")
    private val SITTA_ZEIT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    /** Alle Projektdateien unter [wurzel] (ohne Sicherungen). */
    fun projekteSuchen(wurzel: File): List<File> =
        wurzel.walkTopDown()
            .onEnter { !it.name.startsWith(".") && !it.name.equals("\$RECYCLE.BIN", ignoreCase = true) && it.name != "System Volume Information" }
            .filter { it.isFile && it.name.endsWith(".amsel.json", ignoreCase = true) }
            .sortedBy { it.path.lowercase() }
            .toList()

    /** Geraet einer Aufnahme: Projektangabe, sonst Sitta-Seriennummer im Namen, sonst PIROL. */
    fun geraet(projekt: AmselProject, ref: AudioReference): String =
        projekt.metadata.device.trim().ifEmpty {
            SITTA.find(ref.originalFileName)?.groupValues?.get(2)
                ?: if (ref.recordingMeta?.isPirolFile == true) "PIROL" else ""
        }

    /** Aufnahmebeginn in Ortszeit: Aufnahme-Metadaten, sonst Sitta-Name (UTC). */
    fun beginn(ref: AudioReference, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime? {
        val m = ref.recordingMeta
        if (m != null && m.date.isNotBlank()) {
            try {
                val tag = LocalDate.parse(m.date.trim())
                val zeit = m.time.trim().takeIf { it.isNotEmpty() }
                    ?.let { LocalTime.parse(if (it.length == 5) "$it:00" else it.take(8)) } ?: LocalTime.MIDNIGHT
                return tag.atTime(zeit)
            } catch (_: Exception) { /* weiter mit dem Namen */ }
        }
        val s = SITTA.find(ref.originalFileName) ?: return null
        return try {
            LocalDateTime.parse(s.groupValues[1], SITTA_ZEIT).atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDateTime()
        } catch (_: Exception) { null }
    }

    /** Kandidat, der die Art der Annotation traegt: der bestaetigte, sonst der Hauptkandidat. */
    internal fun artKandidat(a: Annotation): SpeciesCandidate? =
        a.candidates.firstOrNull { it.verified } ?: ModellVergleich.hauptKandidat(a)
            ?: a.candidates.firstOrNull()

    private fun status(c: SpeciesCandidate): ArtStatus = when {
        c.verified -> ArtStatus.BESTAETIGT
        c.rejected -> ArtStatus.VERWORFEN
        c.uncertain -> ArtStatus.UNKLAR
        else -> ArtStatus.OFFEN
    }

    /** Erkennungen eines Projekts; [locale] wie in den Einstellungen ("de", "en", "scientific"). */
    fun lese(datei: File, projekt: AmselProject, locale: String, zone: ZoneId = ZoneId.systemDefault()): List<ArtErkennung> {
        val refs = projekt.audioFiles.associateBy { it.id }
        val einzige = projekt.audioFiles.singleOrNull()
        return projekt.annotations.mapNotNull { a ->
            val c = artKandidat(a) ?: return@mapNotNull null
            val ref = refs[a.audioFileId] ?: einzige
            val beginn = ref?.let { beginn(it, zone) }
            val zeitpunkt = beginn?.plusNanos((a.startTimeSec.toDouble() * 1e9).toLong())
            val m = ref?.recordingMeta
            val ort = m?.takeIf { it.latitude != 0.0 && it.longitude != 0.0 }?.let { Geo(it.latitude, it.longitude) }
                ?: projekt.metadata.takeIf { it.latitude != 0f && it.longitude != 0f }?.let { Geo(it.latitude.toDouble(), it.longitude.toDouble()) }
            // Mit dem Kandidaten als Hauptkandidat: Name in der eingestellten Sprache
            val nurArt = a.copy(label = c.species, candidates = listOf(c))
            ArtErkennung(
                projekt = datei,
                annotationId = a.id,
                audioFileId = a.audioFileId,
                dateiName = ref?.originalFileName.orEmpty(),
                artSchluessel = ModellVergleich.artSchluessel(nurArt),
                artName = ModellVergleich.artName(nurArt, locale),
                wissName = c.scientificName.trim(),
                kandidat = c.species,
                geraet = ref?.let { geraet(projekt, it) } ?: projekt.metadata.device,
                tag = zeitpunkt?.toLocalDate(),
                uhrzeit = zeitpunkt?.toLocalTime()?.withNano(0),
                startSec = a.startTimeSec,
                endSec = a.endTimeSec,
                konfidenz = c.confidence,
                status = status(c),
                ort = ort,
                ortName = projekt.metadata.location
            )
        }
    }

    /** Arten alphabetisch, Gruppen nach Tag und Geraet. */
    fun gruppiere(erkennungen: List<ArtErkennung>): List<ArtZeile> =
        erkennungen.groupBy { it.artSchluessel }.map { (schluessel, liste) ->
            val gruppen = liste.groupBy { it.tag to it.geraet }
                .map { (k, l) -> ArtGruppe(k.first, k.second, l.sortedBy { it.uhrzeit ?: LocalTime.MIN }) }
                .sortedWith(compareBy<ArtGruppe>({ it.tag ?: LocalDate.MAX }, { it.geraet }))
            val name = liste.groupingBy { it.artName }.eachCount().maxByOrNull { it.value }!!.key
            ArtZeile(schluessel, name, liste.map { it.wissName }.firstOrNull { it.isNotBlank() }.orEmpty(), gruppen)
        }.sortedBy { it.name.lowercase(Locale.ROOT) }

    /**
     * Setzt den Status des Art-Kandidaten in den genannten Annotationen.
     * @param ziele Annotation-ID -> `species` des Kandidaten
     */
    fun setzeStatus(
        projekt: AmselProject, ziele: Map<String, String>, neu: ArtStatus, wer: String, wann: Long = System.currentTimeMillis()
    ): AmselProject = projekt.copy(annotations = projekt.annotations.map { a ->
        val art = ziele[a.id] ?: return@map a
        a.copy(candidates = a.candidates.map { c ->
            if (c.species != art) c
            else when (neu) {
                ArtStatus.BESTAETIGT -> c.copy(verified = true, rejected = false, uncertain = false, verifiedBy = wer, verifiedAt = wann)
                ArtStatus.VERWORFEN -> c.copy(verified = false, rejected = true, uncertain = false, verifiedBy = wer, verifiedAt = wann)
                ArtStatus.UNKLAR -> c.copy(verified = false, rejected = false, uncertain = true, verifiedBy = wer, verifiedAt = wann)
                ArtStatus.OFFEN -> c.copy(verified = false, rejected = false, uncertain = false, verifiedBy = "", verifiedAt = 0L)
            }
        })
    })

    private val DATUM = DateTimeFormatter.ISO_LOCAL_DATE

    private fun statusText(s: ArtStatus) = when (s) {
        ArtStatus.OFFEN -> "offen"
        ArtStatus.BESTAETIGT -> "bestaetigt"
        ArtStatus.VERWORFEN -> "verworfen"
        ArtStatus.UNKLAR -> "unklar"
    }

    /**
     * CSV (Semikolon, UTF-8 mit BOM, Zahlen mit Punkt): eine Zeile je Art, Tag und Geraet.
     * [nurBestaetigt]: nur Gruppen mit mindestens einer bestaetigten Erkennung.
     */
    fun schreibeCsv(datei: File, arten: List<ArtZeile>, nurBestaetigt: Boolean) {
        fun f(x: Double) = String.format(Locale.US, "%.6f", x)
        val kopf = listOf(
            "Art", "Wissenschaftlicher Name", "Datum", "Geraet", "Ort", "Breite", "Laenge",
            "Erste Uhrzeit", "Letzte Uhrzeit", "Erkennungen", "Bestaetigt", "Verworfen", "Unklar", "Offen",
            "Beste Konfidenz", "Status"
        )
        val zeilen = arten.flatMap { art ->
            art.gruppen.filter { !nurBestaetigt || it.gesamt == ArtStatus.BESTAETIGT }.map { g ->
                listOf(
                    art.name, art.wissName, g.tag?.format(DATUM).orEmpty(), g.geraet, g.ortName,
                    g.ort?.let { f(it.lat) }.orEmpty(), g.ort?.let { f(it.lon) }.orEmpty(),
                    g.erste?.toString().orEmpty(), g.letzte?.toString().orEmpty(),
                    g.anzahl.toString(), g.zahl(ArtStatus.BESTAETIGT).toString(), g.zahl(ArtStatus.VERWORFEN).toString(),
                    g.zahl(ArtStatus.UNKLAR).toString(), g.offen.toString(),
                    String.format(Locale.US, "%.4f", g.besteKonfidenz), statusText(g.gesamt)
                ).joinToString(";") { it.replace(";", ",") }
            }
        }
        datei.writeText("﻿" + (listOf(kopf.joinToString(";")) + zeilen).joinToString("\r\n") + "\r\n", Charsets.UTF_8)
    }
}
