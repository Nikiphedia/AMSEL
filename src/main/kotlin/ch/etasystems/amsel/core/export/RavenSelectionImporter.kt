package ch.etasystems.amsel.core.export

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.OrtungsDaten
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import ch.etasystems.amsel.data.SpeciesRegistry
import ch.etasystems.amsel.data.RecordingMetadata
import java.io.File
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * Ergebnis eines Raven-Imports.
 *
 * @property annotationen Die erfolgreich geparsten Annotationen.
 * @property gpsMetadata  Erste gueltige GPS-Zeile als RecordingMetadata (null wenn keine GPS-Daten vorhanden).
 * @property fehler       Hinweise zu uebersprungenen Zeilen bzw. fehlenden Pflichtspalten.
 * @property andereDatei  Zeilen, die zu einer anderen (nicht geladenen) Audiodatei gehoeren
 *                        oder keiner Datei zugeordnet sind (Ruf vor Aufnahmebeginn). Kein Fehler.
 * @property metaJeDatei  Aufnahme-Metadaten je AudioFileId aus der Tabelle: erste gueltige
 *                        Position der Datei und, bei PIROL-Tabellen, Datum und Uhrzeit des
 *                        Dateianfangs. Nur gesetzte Felder sind gefuellt.
 * @property istPirol     Die Tabelle stammt aus PIROL (Spalten "Cluster" und "Windows").
 * @property spalten      Spaltennamen der Kopfzeile.
 */
data class RavenImportResult(
    val annotationen: List<Annotation>,
    val gpsMetadata: RecordingMetadata?,
    val fehler: List<String>,
    val andereDatei: Int = 0,
    val metaJeDatei: Map<String, RecordingMetadata> = emptyMap(),
    val istPirol: Boolean = false,
    val spalten: List<String> = emptyList()
)

/**
 * Liest eine Raven Pro Selection Table (.txt, TSV, UTF-8).
 * Gegenstueck zu [RavenSelectionExporter].
 *
 * Erwartete Pflichtspalten im Header:
 *   - Begin Time (s), End Time (s), Low Freq (Hz), High Freq (Hz)
 *
 * Optionale Spalten:
 *   - Species, Scientific Name, Confidence, Status, Corrected Species, Notes
 *   - GPS: Latitude/Longitude oder Lat/Lon, Altitude (m)
 *
 * Sitta-Tabellen (Spalten "Begin File" und "File Offset (s)"): Eine Tabelle deckt die ganze
 * Mission ab, "Begin Time (s)" zaehlt ab Missionsbeginn. Jede Zeile geht an die
 * geladene Audiodatei aus "Begin File", mit "File Offset (s)" als Startzeit. Die uebrigen Spalten
 * ([OrtungsDaten.SPALTEN]) bleiben in [Annotation.ortung] erhalten.
 *
 * Tabellen mit "Begin File", ohne "File Offset (s)" (PIROL, AMSEL-Export): "Begin Time (s)" zaehlt
 * ab Anfang der Datei aus "Begin File". Jede Zeile geht an die geladene Datei dieses Namens.
 *
 * PIROL-Tabellen (Spalten "Cluster" und "Windows"): der Verifikationsstatus wird uebernommen,
 * Sprach-Memos werden zu Notizen, die uebrigen Spalten ([PIROL_SPALTEN]) bleiben in
 * [Annotation.zusatz] erhalten.
 *
 * Float-Parsing akzeptiert sowohl "." als auch "," als Dezimaltrenner (Locale-tolerant).
 */
object RavenSelectionImporter {

    private const val SPALTE_BEGIN   = "Begin Time (s)"
    private const val SPALTE_END     = "End Time (s)"
    private const val SPALTE_LOW     = "Low Freq (Hz)"
    private const val SPALTE_HIGH    = "High Freq (Hz)"
    private const val SPALTE_SPECIES = "Species"
    private const val SPALTE_SCI     = "Scientific Name"
    private const val SPALTE_KONF    = "Confidence"
    private const val SPALTE_KONF_PROZENT = "Confidence (%)"
    private const val SPALTE_COMMON  = "Common Name"
    private const val SPALTE_ALT     = "Altitude (m)"
    private const val SPALTE_STATUS  = "Status"
    private const val SPALTE_KORREKTUR = "Corrected Species"
    private const val SPALTE_NOTIZ   = "Notes"
    private const val SPALTE_ZEIT    = "Begin Date Time"
    private const val SPALTE_MEMO    = "Memo"
    private const val SPALTE_CLUSTER = "Cluster"
    private const val SPALTE_FENSTER = "Windows"
    // PIROL ab der Version nach 0.1.4: Stueckzahl, Atlascode, Notiz, manueller Eintrag ("1")
    private const val SPALTE_ANZAHL = "Count"
    private const val SPALTE_ATLAS  = "Atlas Code"
    private const val SPALTE_PIROL_NOTIZ = "Note"
    private const val SPALTE_MANUELL = "Manual"
    internal const val SPALTE_DATEI  = "Begin File"
    internal const val SPALTE_OFFSET = "File Offset (s)"

    /** Position: AMSEL und Raven schreiben die langen Namen, PIROL die kurzen. */
    private val SPALTEN_LAT = listOf("Latitude", "Lat")
    private val SPALTEN_LON = listOf("Longitude", "Lon")

    /** Art und Landesname einer Session-Memo-Zeile in einer PIROL-Tabelle. */
    private const val MEMO_ART = "Memo"

    /**
     * Spalten einer PIROL-Tabelle, die AMSEL unveraendert durchreicht, in der Reihenfolge der
     * Tabelle. Zeit, Frequenzband, Datei, Art und Konfidenz fuehrt die Annotation selbst.
     */
    val PIROL_SPALTEN: List<String> = listOf(
        SPALTE_ZEIT, "Common Name", "Lat", "Lon", "Simultan", "Moeglich", "Gleich",
        "Second Model", "Second Status", "Second Score", "Second Top Species", "Second Top Score", "Second Rank",
        SPALTE_STATUS, SPALTE_KORREKTUR, SPALTE_CLUSTER, SPALTE_FENSTER, SPALTE_MEMO,
        SPALTE_ANZAHL, SPALTE_ATLAS, SPALTE_PIROL_NOTIZ, SPALTE_MANUELL, "Session-Bemerkung",
        // Von AMSEL aus detections.jsonl / verifications.jsonl uebernommen (PirolDetektionen), im AMSEL-Export mitgeschrieben
        ch.etasystems.amsel.core.importer.PirolDetektionen.GENAUIGKEIT,
        ch.etasystems.amsel.core.importer.PirolDetektionen.MODELLART
    )

    /** Verifikationsstatus einer Zeile, aus den Schreibweisen von PIROL und des AMSEL-Exports. */
    internal enum class ZeilenStatus { OFFEN, BESTAETIGT, UNSICHER, ABGELEHNT, KORRIGIERT }

    internal fun statusAus(text: String): ZeilenStatus {
        val t = text.trim().lowercase()
        return when {
            t == "confirmed" || t.startsWith("verifiziert") -> ZeilenStatus.BESTAETIGT
            t == "uncertain" || t == "unklar" -> ZeilenStatus.UNSICHER
            // REPLACED (alte PIROL-Sessions): durch eine Alternative ersetzt, gilt als abgelehnt
            t == "rejected" || t == "replaced" || t == "abgelehnt" -> ZeilenStatus.ABGELEHNT
            t == "corrected" -> ZeilenStatus.KORRIGIERT
            else -> ZeilenStatus.OFFEN
        }
    }

    /**
     * Parst die angegebene Datei und gibt Annotationen + optionale GPS-Daten zurueck.
     *
     * IOException beim Lesen der Datei propagiert nach oben — der Aufrufer fangt sie
     * und zeigt sie im UI. Fehler in einzelnen Zeilen fuehren zu [RavenImportResult.fehler],
     * nicht zum Abbruch.
     *
     * @param datei  Die Raven .txt Datei.
     * @param fileId AudioFileId fuer die Annotationen einer Tabelle ohne Dateiangabe.
     * @param audioDateien Geladene Audiodateien: Dateiname -> AudioFileId. Nennt die Tabelle je
     *                     Zeile eine Datei ("Begin File"), geht die Zeile an diese Datei; Zeilen
     *                     nicht geladener Dateien werden ausgelassen. Leer = alle Zeilen an [fileId].
     * @param dauerSec Laenge der geladenen Dateien: AudioFileId -> Sekunden. Eine Zeile, die ueber
     *                 das Dateiende hinausreicht (PIROL: Episode ueber eine Segmentgrenze), wird
     *                 dort gekuerzt. Leer = nicht kuerzen.
     * @param zeitVersatzSec PIROL vor 0.2.1: um so viele Sekunden liegt "Begin Date Time" zu spaet
     *                 (siehe [ch.etasystems.amsel.core.importer.PirolDetektionen.startVersatz]).
     *                 Wird von der Wanduhrzeit der Zeilen und vom Dateianfang abgezogen; manuelle
     *                 Eintraege (Erfassungszeit) bleiben. 0 = keine Korrektur.
     */
    fun importiere(
        datei: File,
        fileId: String,
        audioDateien: Map<String, String> = emptyMap(),
        dauerSec: Map<String, Float> = emptyMap(),
        zeitVersatzSec: Double = 0.0
    ): RavenImportResult {
        val versatzNanos = (zeitVersatzSec * 1e9).toLong()
        val idJeDatei = audioDateien.mapKeys { it.key.lowercase() }
        val zeilen = datei.bufferedReader(Charsets.UTF_8).readLines()
        if (zeilen.isEmpty()) {
            return RavenImportResult(emptyList(), null, listOf("Datei ist leer"))
        }

        val header = zeilen.first().split('\t')
        val idxBegin   = header.indexOf(SPALTE_BEGIN)
        val idxEnd     = header.indexOf(SPALTE_END)
        val idxLow     = header.indexOf(SPALTE_LOW)
        val idxHigh    = header.indexOf(SPALTE_HIGH)

        val fehlendePflicht = buildList {
            if (idxBegin < 0) add(SPALTE_BEGIN)
            if (idxEnd   < 0) add(SPALTE_END)
            if (idxLow   < 0) add(SPALTE_LOW)
            if (idxHigh  < 0) add(SPALTE_HIGH)
        }
        if (fehlendePflicht.isNotEmpty()) {
            return RavenImportResult(
                emptyList(),
                null,
                listOf("Fehlende Pflicht-Spalte(n): ${fehlendePflicht.joinToString(", ")}")
            )
        }

        val idxSpecies = header.indexOf(SPALTE_SPECIES)
        val idxSci     = header.indexOf(SPALTE_SCI)
        val idxKonf    = header.indexOf(SPALTE_KONF)
        // Sitta-Klassifizierung (z.B. Perch): Konfidenz in Prozent, Landesname in eigener Spalte
        val idxKonfProzent = header.indexOf(SPALTE_KONF_PROZENT)
        val idxCommon  = header.indexOf(SPALTE_COMMON)
        val idxModell  = header.indexOf(OrtungsDaten.KLASSIFIKATOR)
        val idxLat     = SPALTEN_LAT.firstNotNullOfOrNull { name -> header.indexOf(name).takeIf { it >= 0 } } ?: -1
        val idxLon     = SPALTEN_LON.firstNotNullOfOrNull { name -> header.indexOf(name).takeIf { it >= 0 } } ?: -1
        val idxAlt     = header.indexOf(SPALTE_ALT)
        val idxDatei   = header.indexOf(SPALTE_DATEI)
        val idxOffset  = header.indexOf(SPALTE_OFFSET)
        val idxStatus  = header.indexOf(SPALTE_STATUS)
        val idxKorrektur = header.indexOf(SPALTE_KORREKTUR)
        val idxNotiz   = header.indexOf(SPALTE_NOTIZ)
        val idxZeit    = header.indexOf(SPALTE_ZEIT)
        val idxMemo    = header.indexOf(SPALTE_MEMO)
        val idxCluster = header.indexOf(SPALTE_CLUSTER)
        val idxPirolNotiz = header.indexOf(SPALTE_PIROL_NOTIZ)
        val idxManuell = header.indexOf(SPALTE_MANUELL)
        // Sitta-Tabelle: Zeit je Datei vorhanden, Zusatzspalten durchreichen
        val istSitta   = idxDatei >= 0 && idxOffset >= 0
        val istPirol   = idxCluster >= 0 && header.indexOf(SPALTE_FENSTER) >= 0
        val ortungsSpalten = if (istSitta) {
            OrtungsDaten.SPALTEN.mapNotNull { name -> header.indexOf(name).takeIf { it >= 0 }?.let { name to it } }
        } else emptyList()
        val zusatzSpalten = if (istPirol) {
            PIROL_SPALTEN.mapNotNull { name -> header.indexOf(name).takeIf { it >= 0 }?.let { name to it } }
        } else emptyList()

        // Tabelle mit Dateiangabe je Zeile, Zeit ab Dateianfang (PIROL, AMSEL-Export).
        // Nennt sie nur eine Datei und ist diese nicht geladen (umbenannte Aufnahme), gehen
        // alle Zeilen wie bisher an die aktive Datei. Bei mehreren Dateien waere das falsch:
        // dann werden die Zeilen nicht geladener Dateien ausgelassen.
        val nachDatei = if (idxDatei >= 0 && !istSitta && idJeDatei.isNotEmpty()) {
            val namen = zeilen.drop(1).mapNotNullTo(HashSet()) { roh ->
                roh.split('\t').getOrNull(idxDatei)?.let { dateiname(it) }?.takeIf { it.isNotEmpty() }
            }
            namen.size > 1 || namen.any { it in idJeDatei }
        } else false

        val quelle = if (istPirol) "PIROL" else "Import"

        val annotationen = mutableListOf<Annotation>()
        val fehler       = mutableListOf<String>()
        var gpsMetadata: RecordingMetadata? = null
        val metaJeDatei  = LinkedHashMap<String, RecordingMetadata>()
        // Dateien, deren Anfangszeit aus einer Zeile auf voller Sekunde stammt
        val anfangSicher = HashSet<String>()
        var andereDatei = 0

        for (zeilenIndex in 1 until zeilen.size) {
            val roh = zeilen[zeilenIndex]
            if (roh.isBlank()) continue

            val werte = roh.split('\t')

            val feld = { idx: Int -> if (idx in werte.indices) werte[idx] else "" }

            var begin = parseFloat(feld(idxBegin))
            var end   = parseFloat(feld(idxEnd))
            val low   = parseFloat(feld(idxLow))
            val high  = parseFloat(feld(idxHigh))

            if (begin == null || end == null || low == null || high == null) {
                fehler.add("Zeile ${zeilenIndex + 1}: ungueltige Pflichtwerte")
                continue
            }

            var zielId: String? = fileId
            if (istSitta) {
                // Dateiname ohne Ordner; die Tabelle schreibt "2026/1110/<Name>.wav"
                val zeilenDatei = dateiname(feld(idxDatei))
                val offset = parseFloat(feld(idxOffset))
                zielId = if (idJeDatei.isEmpty()) fileId else idJeDatei[zeilenDatei]
                if (zeilenDatei.isEmpty() || offset == null || zielId == null) {
                    andereDatei++
                    continue
                }
                end = offset + (end - begin)
                begin = offset
            } else if (nachDatei) {
                val zeilenDatei = dateiname(feld(idxDatei))
                zielId = if (zeilenDatei.isEmpty()) fileId else idJeDatei[zeilenDatei]
                if (zielId == null) {
                    andereDatei++
                    continue
                }
                // PIROL: eine Episode ueber eine Segmentgrenze endet hinter dem Dateiende
                val dauer = dauerSec[zielId]
                if (dauer != null && dauer > 0f) {
                    if (begin >= dauer) {
                        fehler.add("Zeile ${zeilenIndex + 1}: Beginn hinter dem Ende der Datei")
                        continue
                    }
                    if (end > dauer) end = dauer
                }
            }
            val ziel = zielId ?: fileId

            val ortung = ortungsSpalten
                .mapNotNull { (name, idx) -> feld(idx).trim().takeIf { it.isNotEmpty() }?.let { name to it } }
                .takeIf { it.isNotEmpty() }
                ?.let { OrtungsDaten(it.toMap()) }
            val label = if (idxSpecies >= 0) {
                feld(idxSpecies).trim().ifEmpty { "Unbekannt" }
            } else "Unbekannt"

            // PIROL: von Hand eingetragene Beobachtung. Sie hat keine Stelle in der Aufnahme
            // (Beginn = Ende) und traegt als Konfidenz den Platzhalter 1.000, keinen Modellwert.
            // Aeltere Tabellen (bis 0.1.4) haben die Spalte "Manual" nicht: dort an der Laenge 0 erkannt.
            val manuell = istPirol && (feld(idxManuell).trim() == "1" || end <= begin)

            // PIROL vor 0.2.1: Wanduhrzeit der Zeile um den Versatz zu spaet (nicht bei manuellen Eintraegen)
            val zeilenZeit = if (istPirol && idxZeit >= 0 && versatzNanos != 0L && !manuell) {
                try {
                    OffsetDateTime.parse(feld(idxZeit).trim()).minusNanos(versatzNanos)
                } catch (_: Exception) { null }
            } else null
            val zusatz = zusatzSpalten
                .mapNotNull { (name, idx) -> feld(idx).trim().takeIf { it.isNotEmpty() }?.let { name to it } }
                .toMap()
                .let { z ->
                    if (zeilenZeit != null && SPALTE_ZEIT in z) z + (SPALTE_ZEIT to zeilenZeit.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)) else z
                }
            val konfidenz = when {
                manuell -> null
                idxKonf >= 0 -> parseFloat(feld(idxKonf))?.takeIf { it > 0f && it <= 1f }
                idxKonfProzent >= 0 -> parseFloat(feld(idxKonfProzent))?.div(100f)?.takeIf { it > 0f && it <= 1f }
                else -> null
            }
            val status = if (idxStatus >= 0) statusAus(feld(idxStatus)) else ZeilenStatus.OFFEN
            val memoPfad = if (idxMemo >= 0) feld(idxMemo).trim() else ""
            val notizen = buildList {
                if (idxNotiz >= 0) feld(idxNotiz).trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                if (istPirol && idxPirolNotiz >= 0) feld(idxPirolNotiz).trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                if (manuell) add("Manueller Eintrag in PIROL" + if (end <= begin) ", ohne Stelle in der Aufnahme" else "")
                if (memoPfad.isNotEmpty()) add("Sprach-Memo: $memoPfad")
            }

            // PIROL: Session-Memo als eigene Zeile, Art "Memo", ohne Konfidenz und Cluster.
            // Das ist keine Erkennung: als Markierung mit Notiz uebernehmen, ohne Kandidat.
            val istMemoZeile = istPirol && label == MEMO_ART && konfidenz == null && feld(idxCluster).isBlank()

            // Art mit Konfidenz (z.B. Sittas BirdNET-Tabelle, AMSEL-Export, PIROL) oder mit
            // Verifikationsstatus: als Kandidat uebernehmen, der den Status traegt.
            val kandidat = if (!istMemoZeile && label != "Unbekannt" && (konfidenz != null || manuell || status != ZeilenStatus.OFFEN)) {
                val wissenschaftlich = (if (idxSci >= 0) feld(idxSci).trim() else "").ifEmpty { label.substringBefore("_") }
                val art = if (label.contains("_")) label else {
                    // Sittas "Common Name" ist deutsch: nur, wenn das Register die Art nicht kennt
                    val englisch = SpeciesRegistry.getSpecies(label)?.commonNames?.get("en")
                        ?: (if (idxCommon >= 0) feld(idxCommon).trim() else "").ifEmpty { label }
                    "${label}_$englisch"
                }
                SpeciesCandidate(
                    species = art,
                    scientificName = wissenschaftlich,
                    confidence = konfidenz ?: 0f,
                    verified = status == ZeilenStatus.BESTAETIGT,
                    // Korrigiert: die erkannte Art gilt als abgelehnt, die Korrektur als bestaetigt
                    rejected = status == ZeilenStatus.ABGELEHNT || status == ZeilenStatus.KORRIGIERT,
                    uncertain = status == ZeilenStatus.UNSICHER,
                    verifiedBy = if (status == ZeilenStatus.BESTAETIGT) quelle else "",
                    // PIROL: eine Episode kann ohne Konfidenz sein (erste Episode eines Clusters, deren
                    // Anker-Fenster PIROL durch das beste Fenster ersetzt hat). Sie bleibt eine
                    // Modell-Erkennung; manuell ist nur, was PIROL als manuell kennzeichnet
                    isManual = if (istPirol) manuell else konfidenz == null,
                    modell = if (idxModell >= 0) feld(idxModell).trim() else ""
                )
            } else null

            // Korrigierte Art: Freitext (PIROL belegt den Landesnamen vor). Aufloesen als
            // wissenschaftlicher Name oder Landesname; nicht aufloesbar -> Text bleibt stehen.
            val korrekturText = if (status == ZeilenStatus.KORRIGIERT && idxKorrektur >= 0) feld(idxKorrektur).trim() else ""
            val korrektur = if (korrekturText.isNotEmpty()) {
                val info = SpeciesRegistry.findeNachName(korrekturText)
                val wissenschaftlich = info?.scientificName?.replace('_', ' ') ?: ""
                SpeciesCandidate(
                    species = if (info != null) "${wissenschaftlich}_${info.commonNames["en"] ?: wissenschaftlich}" else korrekturText,
                    scientificName = wissenschaftlich,
                    confidence = 0f,
                    verified = true,
                    verifiedBy = quelle,
                    isManual = true
                )
            } else null
            // Korrigiert ohne Angabe der Art: die erkannte Art bleibt, als unklar markiert
            val erkannt = if (status == ZeilenStatus.KORRIGIERT && korrektur == null) {
                kandidat?.copy(rejected = false, uncertain = true)
            } else kandidat

            annotationen.add(
                Annotation(
                    audioFileId  = ziel,
                    startTimeSec = begin,
                    endTimeSec   = end,
                    lowFreqHz    = low,
                    highFreqHz   = high,
                    label        = when {
                        korrektur != null -> korrektur.species
                        erkannt != null && konfidenz != null -> "${erkannt.species} (${(erkannt.confidence * 100).toInt()}%)"
                        erkannt != null -> erkannt.species
                        else -> label
                    },
                    isBirdNetDetection = erkannt != null && (konfidenz != null || (istPirol && !manuell)),
                    candidates   = listOfNotNull(erkannt, korrektur),
                    notes        = notizen.joinToString("; "),
                    ortung       = ortung,
                    zusatz       = zusatz
                )
            )

            // Position der Zeile (lat != 0 UND lon != 0): die erste gueltige insgesamt und je Datei
            var zeilenGps: RecordingMetadata? = null
            if (idxLat >= 0 && idxLon >= 0) {
                val lat = parseDouble(feld(idxLat))
                val lon = parseDouble(feld(idxLon))
                if (lat != null && lon != null && lat != 0.0 && lon != 0.0) {
                    val alt = if (idxAlt >= 0) parseDouble(feld(idxAlt)) ?: 0.0 else 0.0
                    zeilenGps = RecordingMetadata(latitude = lat, longitude = lon, altitude = alt)
                    if (gpsMetadata == null) gpsMetadata = zeilenGps
                }
            }
            // PIROL: Wanduhrzeit der Zeile minus Zeit in der Datei = Anfang der Datei (Lokalzeit)
            // Bis PIROL 0.1.4 rechnet die Tabelle die Wanduhrzeit mit ganzen Sekunden (31.5 s ->
            // +31 s), ab 0.1.5 genau. An der Zeile ist das nicht zu erkennen; bei einer Zeile auf
            // voller Sekunde stimmen beide Rechnungen ueberein, sie gilt deshalb als sicher.
            // Manuelle Eintraege tragen die Erfassungszeit, nicht die Zeit in der Aufnahme.
            val aufVollerSekunde = begin == begin.toLong().toFloat()
            val dateiAnfang = if (istPirol && idxZeit >= 0 && !manuell) {
                try {
                    OffsetDateTime.parse(feld(idxZeit).trim()).minusNanos((begin.toDouble() * 1e9).toLong() + versatzNanos)
                } catch (_: Exception) { null }
            } else null
            val bisher = metaJeDatei[ziel]
            val anfangErsetzen = dateiAnfang != null && aufVollerSekunde && anfangSicher.add(ziel)
            if (zeilenGps != null || dateiAnfang != null || (istPirol && bisher == null)) {
                val basis = bisher ?: RecordingMetadata(isPirolFile = istPirol)
                metaJeDatei[ziel] = basis.copy(
                    date = if (anfangErsetzen || basis.date.isEmpty()) dateiAnfang?.format(DateTimeFormatter.ISO_LOCAL_DATE) ?: basis.date else basis.date,
                    time = if (anfangErsetzen || basis.time.isEmpty()) dateiAnfang?.format(ZEIT_FORMAT) ?: basis.time else basis.time,
                    latitude  = if (basis.latitude == 0.0 && zeilenGps != null) zeilenGps.latitude else basis.latitude,
                    longitude = if (basis.longitude == 0.0 && zeilenGps != null) zeilenGps.longitude else basis.longitude,
                    altitude  = if (basis.altitude == 0.0 && zeilenGps != null) zeilenGps.altitude else basis.altitude
                )
            }
        }

        return RavenImportResult(annotationen, gpsMetadata, fehler, andereDatei, metaJeDatei, istPirol, header)
    }

    private val ZEIT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    /** Dateiname ohne Ordner, klein geschrieben (Vergleich mit den geladenen Dateien). */
    private fun dateiname(zelle: String): String =
        zelle.trim().substringAfterLast('/').substringAfterLast('\\').lowercase()

    /**
     * Laesst Annotationen weg, die es schon gibt: gleiche Datei, gleiche Zeit und Frequenz (auf 1 ms
     * bzw. 1 Hz), gleiches Label und gleiche Ortung. Verhindert Doppel beim erneuten Import derselben Tabelle.
     */
    fun ohneVorhandene(neu: List<Annotation>, vorhanden: List<Annotation>): List<Annotation> {
        fun schluessel(a: Annotation) = listOf(
            a.audioFileId, Math.round(a.startTimeSec * 1000f), Math.round(a.endTimeSec * 1000f),
            Math.round(a.lowFreqHz), Math.round(a.highFreqHz), a.label, a.ortung
        )
        val bekannt = vorhanden.mapTo(HashSet()) { schluessel(it) }
        return neu.filter { bekannt.add(schluessel(it)) }
    }

    /** Akzeptiert "." und "," als Dezimaltrenner. Leere oder ungueltige Werte -> null. */
    private fun parseFloat(wert: String): Float? =
        wert.trim().replace(',', '.').toFloatOrNull()

    /** Akzeptiert "." und "," als Dezimaltrenner. Leere oder ungueltige Werte -> null. */
    private fun parseDouble(wert: String): Double? =
        wert.trim().replace(',', '.').toDoubleOrNull()
}
