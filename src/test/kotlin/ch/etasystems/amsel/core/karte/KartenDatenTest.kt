package ch.etasystems.amsel.core.karte

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Synthetische Daten, keine echten Koordinaten. */
class KartenDatenTest {

    private fun ann(id: String, datei: String, lat: String?, lon: String?, kandidat: SpeciesCandidate? = null) = Annotation(
        id = id, audioFileId = datei, label = "Art $id", startTimeSec = 0f, endTimeSec = 1f, lowFreqHz = 0f, highFreqHz = 1f,
        candidates = listOfNotNull(kandidat),
        zusatz = buildMap {
            lat?.let { put("Lat", it) }; lon?.let { put("Lon", it) }
            put("Begin Date Time", "2026-11-24T06:00:55+01:00")
        }
    )

    @Test
    fun `Web-Mercator hin und zurueck`() {
        for ((lat, lon) in listOf(10.0 to 20.0, -33.5 to -70.25, 60.0 to 179.0)) {
            val z = 12.0
            assertTrue(abs(WebMercator.lat(WebMercator.yPixel(lat, z), z) - lat) < 1e-9)
            assertTrue(abs(WebMercator.lon(WebMercator.xPixel(lon, z), z) - lon) < 1e-9)
        }
        // Zoom 0: Welt = eine Kachel, Laenge 0 / Breite 0 in der Mitte
        assertEquals(128.0, WebMercator.xPixel(0.0, 0.0), 1e-9)
        assertEquals(128.0, WebMercator.yPixel(0.0, 0.0), 1e-9)
    }

    @Test
    fun `Punkte - nur mit gueltiger Position, Status und Uhrzeit`() {
        val bestaetigt = SpeciesCandidate("A", "A a", 0.9f, verified = true)
        val abgelehnt = SpeciesCandidate("B", "B b", 0.9f, rejected = true)
        val punkte = KartenDaten.punkte(
            listOf(
                ann("1", "d1", "10.5", "20.5", bestaetigt),
                ann("2", "", "10,6", "20,6", abgelehnt),        // Komma, Datei leer -> aktive Datei
                ann("3", "d1", "0", "0"),                       // keine Position
                ann("4", "d1", null, "20"),                     // keine Breite
                ann("5", "d1", "95", "20"),                     // ungueltig
                ann("6", "d2", "10.7", "20.7")
            ),
            aktiveDateiId = "d1"
        )
        assertEquals(listOf("1", "2", "6"), punkte.map { it.annotationId })
        assertEquals(listOf(PunktStatus.BESTAETIGT, PunktStatus.ABGELEHNT, PunktStatus.OFFEN), punkte.map { it.status })
        assertEquals("d1", punkte[1].audioFileId)
        assertEquals(Geo(10.6, 20.6), punkte[1].geo)
        assertEquals("06:00:55", punkte[0].uhrzeit)
    }

    @Test
    fun `Tracks - je Session-Ordner einmal`() {
        val wurzel = Files.createTempDirectory("amsel-karte").toFile().apply { deleteOnExit() }
        val session = File(wurzel, "s1").apply { mkdirs() }
        File(session, "track.gpx").writeText(
            """<gpx xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>
              <trkpt lat="10.0" lon="20.0"><time>2026-11-28T10:00:00Z</time></trkpt>
              <trkpt lat="10.1" lon="20.1"><time>2026-11-28T10:01:00Z</time></trkpt>
            </trkseg></trk></gpx>"""
        )
        val ohneTrack = File(wurzel, "s2").apply { mkdirs() }
        val tracks = KartenDaten.tracks(
            mapOf(
                "a" to File(session, "recording.wav"),
                "b" to File(session, "recording-002.wav"),   // gleiche Session: kein zweiter Track
                "c" to File(ohneTrack, "x.wav")
            )
        )
        assertEquals(1, tracks.size)
        assertEquals("s1", tracks[0].name)
        assertEquals(listOf(Geo(10.0, 20.0), Geo(10.1, 20.1)), tracks[0].punkte)
    }
}
