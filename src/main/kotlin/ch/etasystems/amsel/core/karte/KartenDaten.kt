package ch.etasystems.amsel.core.karte

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.export.GpxImporter
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Was die Karte zeigt: Erkennungen mit Position (PIROL-Spalten `Lat`/`Lon`) und der Weg jeder
 * Aufnahme (`track.gpx` im Ordner der Aufnahme, wie in einer PIROL-Session).
 */
object KartenDaten {
    private val logger = LoggerFactory.getLogger(KartenDaten::class.java)
    const val TRACK_DATEI = "track.gpx"

    /**
     * Punkte aller Annotationen mit gueltiger Position.
     * @param aktiveDateiId Datei fuer Annotationen ohne Datei-ID (aeltere Projekte mit einer Datei)
     */
    fun punkte(annotationen: List<Annotation>, aktiveDateiId: String): List<KartenPunkt> =
        annotationen.mapNotNull { a ->
            val lat = koordinate(a.zusatz["Lat"]) ?: return@mapNotNull null
            val lon = koordinate(a.zusatz["Lon"]) ?: return@mapNotNull null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
            KartenPunkt(
                annotationId = a.id,
                audioFileId = a.audioFileId.ifEmpty { aktiveDateiId },
                geo = Geo(lat, lon),
                label = a.label,
                status = when {
                    a.verified -> PunktStatus.BESTAETIGT
                    a.rejected -> PunktStatus.ABGELEHNT
                    a.hasUncertain -> PunktStatus.UNKLAR
                    else -> PunktStatus.OFFEN
                },
                // "2026-11-24T06:00:55+01:00" -> "06:00:55"
                uhrzeit = a.zusatz["Begin Date Time"]?.substringAfter('T', "")?.take(8).orEmpty()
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
                GpxImporter.lesePunkte(track)
                    .sortedBy { it.zeitpunkt }   // ohne Zeit (Wegpunkte) zuerst, Reihenfolge sonst wie in der Datei
                    .map { Geo(it.lat, it.lon) }
            } catch (e: Exception) {
                logger.warn("Track nicht lesbar: {}: {}", track, e.message)
                return@mapNotNull null
            }
            if (punkte.isEmpty()) null
            else KartenTrack(id, audio.absoluteFile.parentFile?.name ?: audio.name, punkte)
        }
    }
}
