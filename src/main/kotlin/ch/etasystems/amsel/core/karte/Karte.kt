package ch.etasystems.amsel.core.karte

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan
import kotlin.math.cos

/** Kartengrundlage: Kacheln im Web-Mercator-Raster (EPSG:3857), 256 x 256 Pixel. */
enum class Kartengrundlage(
    val anzeigeName: String,
    /** Ordnername im Kachel-Cache */
    val schluessel: String,
    val maxZoom: Int,
    /** Quellenangabe, muss auf der Karte stehen */
    val quellenangabe: String,
    private val muster: String
) {
    OSM(
        "OpenStreetMap", "osm", 19, "(c) OpenStreetMap-Mitwirkende",
        "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
    ),
    SWISSTOPO_KARTE(
        "swisstopo Landeskarte", "swisstopo-karte", 18, "(c) swisstopo",
        "https://wmts.geo.admin.ch/1.0.0/ch.swisstopo.pixelkarte-farbe/default/current/3857/{z}/{x}/{y}.jpeg"
    ),
    SWISSTOPO_LUFTBILD(
        "swisstopo Luftbild", "swisstopo-luftbild", 19, "(c) swisstopo",
        "https://wmts.geo.admin.ch/1.0.0/ch.swisstopo.swissimage/default/current/3857/{z}/{x}/{y}.jpeg"
    );

    fun url(z: Int, x: Int, y: Int): String =
        muster.replace("{z}", z.toString()).replace("{x}", x.toString()).replace("{y}", y.toString())

    val endung: String get() = muster.substringAfterLast('.')
}

/** Geografische Position (WGS84, Grad). */
data class Geo(val lat: Double, val lon: Double)

/**
 * Web-Mercator: Umrechnung zwischen Grad und "Weltpixeln" bei einer Zoomstufe
 * (Weltbreite = 256 * 2^zoom Pixel, Ursprung oben links).
 */
object WebMercator {
    const val KACHEL = 256
    private const val MAX_BREITE = 85.05112878

    fun weltGroesse(zoom: Double): Double = KACHEL * Math.pow(2.0, zoom)

    fun xPixel(lon: Double, zoom: Double): Double = (lon + 180.0) / 360.0 * weltGroesse(zoom)

    fun yPixel(lat: Double, zoom: Double): Double {
        val b = Math.toRadians(lat.coerceIn(-MAX_BREITE, MAX_BREITE))
        return (1.0 - ln(tan(b) + 1.0 / cos(b)) / PI) / 2.0 * weltGroesse(zoom)
    }

    fun lon(xPixel: Double, zoom: Double): Double = xPixel / weltGroesse(zoom) * 360.0 - 180.0

    fun lat(yPixel: Double, zoom: Double): Double {
        val n = PI * (1.0 - 2.0 * yPixel / weltGroesse(zoom))
        return Math.toDegrees(atan(sinh(n)))
    }
}

/** Status einer Erkennung fuer die Farbe auf der Karte. */
enum class PunktStatus { BESTAETIGT, ABGELEHNT, UNKLAR, OFFEN }

/** Eine Erkennung mit Position. */
data class KartenPunkt(
    val annotationId: String,
    val audioFileId: String,
    val geo: Geo,
    val label: String,
    val status: PunktStatus,
    /** Wanduhrzeit, wenn bekannt (z.B. "06:00:55") */
    val uhrzeit: String = "",
    /** Herkunft fuer den Modellvergleich (siehe ModellVergleich.quelle) */
    val quelle: String = "",
    /** Position nicht aus der Erkennung selbst, sondern vom Weg bzw. der Aufnahme */
    val geschaetzt: Boolean = false
)

/** Weg einer Aufnahme (aus track.gpx); [zeiten] gleich lang wie [punkte], null = ohne Zeitstempel. */
data class KartenTrack(
    val audioFileId: String,
    val name: String,
    val punkte: List<Geo>,
    val zeiten: List<java.time.Instant?> = emptyList(),
    /** Ordner der Aufnahme (Session-Ordner); Segmente im selben Ordner teilen den Weg */
    val ordner: String = ""
)

/** Anfang und Position einer Aufnahme laut Projekt (Aufnahme-Metadaten). */
data class DateiOrt(val start: java.time.Instant?, val geo: Geo?)

/** Kleinster Bereich, der alle Positionen enthaelt; null wenn keine. */
data class GeoBereich(val minLat: Double, val maxLat: Double, val minLon: Double, val maxLon: Double) {
    companion object {
        fun um(positionen: Collection<Geo>): GeoBereich? {
            if (positionen.isEmpty()) return null
            return GeoBereich(
                positionen.minOf { it.lat }, positionen.maxOf { it.lat },
                positionen.minOf { it.lon }, positionen.maxOf { it.lon }
            )
        }
    }
}

/** Zahl aus einer Tabellenzelle ("47.40", "47,40"); null bei leer, 0 oder ungueltig. */
internal fun koordinate(text: String?): Double? =
    text?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it != 0.0 && it.isFinite() }
