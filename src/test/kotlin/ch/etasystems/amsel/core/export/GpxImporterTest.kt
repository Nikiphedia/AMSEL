package ch.etasystems.amsel.core.export

import java.nio.file.Files
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * GPX-Zeiten sind UTC, die Aufnahmezeit in AMSEL ist Ortszeit (PIROL-Tabelle, Merlin,
 * Handeingabe). Synthetischer Track, keine echten Koordinaten.
 */
class GpxImporterTest {

    private val track = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="test" xmlns="http://www.topografix.com/GPX/1/1">
          <trk><trkseg>
            <trkpt lat="10.0" lon="20.0"><ele>400</ele><time>2026-11-28T14:46:43.232Z</time></trkpt>
            <trkpt lat="10.1" lon="20.1"><ele>410</ele><time>2026-11-28T15:05:00Z</time></trkpt>
            <trkpt lat="10.2" lon="20.2"><ele>420</ele><time>2026-11-28T15:24:31Z</time></trkpt>
          </trkseg></trk>
        </gpx>
    """.trimIndent()

    private fun punkte() = GpxImporter.lesePunkte(
        Files.createTempFile("track", ".gpx").toFile().apply { deleteOnExit(); writeText(track) }
    )

    @Test
    fun `Ortszeit im Winter - eine Stunde vor UTC`() {
        val p = punkte()
        assertEquals(3, p.size)
        // 15:46:43 in Zuerich = 14:46:43 UTC = erster Punkt, nicht der letzte
        val z = assertNotNull(GpxImporter.findeNaechstenPunkt(p, "2026-11-28", "15:46:43", ZoneId.of("Europe/Zurich")))
        assertEquals(10.0, z.lat)
        assertEquals(400.0, z.alt)
        assertEquals(0L, z.abstandSek)
    }

    @Test
    fun `Zeit ohne Sekunden und UTC als Zone`() {
        val z = assertNotNull(GpxImporter.findeNaechstenPunkt(punkte(), "2026-11-28", "15:05", ZoneId.of("UTC")))
        assertEquals(10.1, z.lat)
    }
}
