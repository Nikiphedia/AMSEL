package ch.etasystems.amsel.core.karte

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.classifier.ModellVergleich
import ch.etasystems.amsel.core.export.GpxImporter
import org.slf4j.LoggerFactory
import java.io.File
import java.time.Instant
import kotlin.math.abs

/**
 * Was die Karte zeigt: Erkennungen mit Position und der Weg jeder Aufnahme (`track.gpx` im
 * Ordner der Aufnahme, wie in einer PIROL-Session).
 *
 * Position einer Erkennung: die eigene (PIROL-Spalten `Lat`/`Lon`); sonst der Punkt des Wegs zur
 * Uhrzeit der Erkennung (Anfang der Aufnahme + Zeit in der Datei); sonst die Position der Aufnahme.
 * So erscheinen auch Erkennungen eines AMSEL-Scans, die keine eigene Position haben.
 */
object KartenDaten {
    private val logger = LoggerFactory.getLogger(KartenDaten::class.java)
    const val TRACK_DATEI = "track.gpx"

    /** Ein Weg-Punkt gilt nur, wenn er hoechstens so weit von der Erkennung entfernt ist. */
    const val MAX_ZEITABSTAND_SEK = 600L

    /** Punkt des Wegs, der zeitlich am naechsten liegt (hoechstens [MAX_ZEITABSTAND_SEK]). */
    fun ortAufWeg(track: KartenTrack, zeit: Instant): Geo? {
        var bester: Geo? = null
        var abstand = Long.MAX_VALUE
        for (i in track.punkte.indices) {
            val t = track.zeiten.getOrNull(i) ?: continue
            val d = abs(t.epochSecond - zeit.epochSecond)
            if (d < abstand) { abstand = d; bester = track.punkte[i] }
        }
        return bester?.takeIf { abstand <= MAX_ZEITABSTAND_SEK }
    }

    /**
     * Punkte aller Annotationen mit Position.
     * @param aktiveDateiId Datei fuer Annotationen ohne Datei-ID (aeltere Projekte mit einer Datei)
     * @param tracks Wege je Datei (fuer Erkennungen ohne eigene Position)
     * @param dateiOrte Anfang und Position je Datei
     */
    fun punkte(
        annotationen: List<Annotation>,
        aktiveDateiId: String,
        tracks: List<KartenTrack> = emptyList(),
        dateiOrte: Map<String, DateiOrt> = emptyMap(),
        dateien: Map<String, File> = emptyMap()
    ): List<KartenPunkt> = annotationen.mapNotNull { a ->
        val datei = a.audioFileId.ifEmpty { aktiveDateiId }
        val eigeneLat = koordinate(a.zusatz["Lat"])
        val eigeneLon = koordinate(a.zusatz["Lon"])
        val eigene = if (eigeneLat != null && eigeneLon != null && eigeneLat in -90.0..90.0 && eigeneLon in -180.0..180.0)
            Geo(eigeneLat, eigeneLon) else null
        val geo = eigene ?: run {
            // Ersatz nur fuer Erkennungen, nicht fuer Handmarkierungen
            if (!a.isBirdNetDetection) return@mapNotNull null
            val ort = dateiOrte[datei]
            val zeit = ort?.start?.plusMillis((a.startTimeSec * 1000).toLong())
            // Weg dieser Datei, sonst der Weg im selben Session-Ordner (dort nur einmal gefuehrt)
            val ordner = dateien[datei]?.absoluteFile?.parentFile?.path
            val weg = tracks.firstOrNull { it.audioFileId == datei }
                ?: tracks.firstOrNull { ordner != null && it.ordner == ordner }
            (if (zeit != null && weg != null) ortAufWeg(weg, zeit) else null) ?: ort?.geo
        } ?: return@mapNotNull null
        KartenPunkt(
            annotationId = a.id,
            audioFileId = datei,
            geo = geo,
            label = a.label,
            status = when {
                a.verified -> PunktStatus.BESTAETIGT
                a.rejected -> PunktStatus.ABGELEHNT
                a.hasUncertain -> PunktStatus.UNKLAR
                else -> PunktStatus.OFFEN
            },
            // "2026-11-24T06:00:55+01:00" -> "06:00:55"
            uhrzeit = a.zusatz["Begin Date Time"]?.substringAfter('T', "")?.take(8).orEmpty(),
            quelle = if (a.isBirdNetDetection) ModellVergleich.quelle(a) else "",
            geschaetzt = eigene == null
        )
    }

    /**
     * Wege der geladenen Aufnahmen. Mehrere Segmente einer Session liegen im selben Ordner:
     * deren Track kommt nur einmal (an der ersten Datei).
     * @param dateien Audiodatei je Datei-ID
     */
    fun tracks(dateien: Map<String, File>): List<KartenTrack> {
        val gesehen = HashSet<File>()
        return dateien.entries.sortedBy { it.value.name }.mapNotNull { (id, audio) ->
            val track = File(audio.absoluteFile.parentFile ?: return@mapNotNull null, TRACK_DATEI)
            if (!track.isFile || !gesehen.add(track.absoluteFile)) return@mapNotNull null
            val punkte = try {
                GpxImporter.lesePunkte(track).sortedBy { it.zeitpunkt }   // ohne Zeit (Wegpunkte) zuerst
            } catch (e: Exception) {
                logger.warn("Track nicht lesbar: {}: {}", track, e.message)
                return@mapNotNull null
            }
            if (punkte.isEmpty()) null
            else KartenTrack(
                id, audio.absoluteFile.parentFile?.name ?: audio.name,
                punkte.map { Geo(it.lat, it.lon) }, punkte.map { it.zeitpunkt },
                ordner = audio.absoluteFile.parentFile?.path.orEmpty()
            )
        }
    }
}
