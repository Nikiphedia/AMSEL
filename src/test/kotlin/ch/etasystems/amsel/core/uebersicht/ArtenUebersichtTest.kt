package ch.etasystems.amsel.core.uebersicht

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import ch.etasystems.amsel.data.AmselProject
import ch.etasystems.amsel.data.AudioReference
import ch.etasystems.amsel.data.RecordingMetadata
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

/** Synthetische Projekte, keine echten Aufnahmen oder Koordinaten. */
class ArtenUebersichtTest {

    private val zone = ZoneId.of("Europe/Zurich")

    private fun erkennung(id: String, datei: String, sci: String, start: Float, konf: Float, verified: Boolean = false) = Annotation(
        id = id, audioFileId = datei, label = "$sci (${(konf * 100).toInt()}%)", isBirdNetDetection = true,
        startTimeSec = start, endTimeSec = start + 3f, lowFreqHz = 0f, highFreqHz = 1f,
        candidates = listOf(SpeciesCandidate(sci, sci, konf, verified = verified, modell = "birdnet-v3"))
    )

    private fun projekt() = AmselProject(
        audioFiles = listOf(
            // Sitta: 23:30 UTC = 01:30 Ortszeit am naechsten Tag (Oktober, UTC+2)
            AudioReference(id = "s", originalFileName = "20261023T233000Z-401005.wav", durationSec = 3600f, sampleRate = 48000),
            AudioReference(
                id = "p", originalFileName = "recording.wav", durationSec = 600f, sampleRate = 48000,
                recordingMeta = RecordingMetadata(date = "2026-05-12", time = "05:40:00", isPirolFile = true, latitude = 1.5, longitude = 2.5)
            )
        ),
        annotations = listOf(
            erkennung("a1", "s", "Strix aluco", 60f, 0.9f),
            erkennung("a2", "s", "Strix aluco", 1800f, 0.6f),
            erkennung("a3", "p", "Strix aluco", 10f, 0.7f, verified = true),
            erkennung("a4", "p", "Parus major", 20f, 0.8f)
        )
    )

    @Test
    fun `Gruppen je Art, Tag und Geraet`() {
        val e = ArtenUebersicht.lese(File("x.amsel.json"), projekt(), "scientific", zone)
        val arten = ArtenUebersicht.gruppiere(e)
        assertEquals(listOf("Parus major", "Strix aluco"), arten.map { it.name })
        val kauz = arten[1]
        assertEquals(2, kauz.gruppen.size)
        val pirol = kauz.gruppen[0]
        assertEquals(LocalDate.of(2026, 5, 12), pirol.tag)
        assertEquals("PIROL", pirol.geraet)
        assertEquals(LocalTime.of(5, 40, 10), pirol.erste)
        assertEquals(ArtStatus.BESTAETIGT, pirol.gesamt)
        assertEquals(1.5, pirol.ort?.lat)
        val sitta = kauz.gruppen[1]
        assertEquals(LocalDate.of(2026, 10, 24), sitta.tag)   // Ortszeit, nicht UTC
        assertEquals("401005", sitta.geraet)
        assertEquals(LocalTime.of(1, 31, 0), sitta.erste)
        assertEquals(2, sitta.offen)
        assertEquals("a1", sitta.beste.annotationId)
        assertEquals(2, kauz.tage)
    }

    @Test
    fun `Status setzt nur den Kandidaten der Art, CSV nur bestaetigte`() {
        val p = projekt()
        val neu = ArtenUebersicht.setzeStatus(p, mapOf("a1" to "Strix aluco", "a4" to "Parus major"), ArtStatus.VERWORFEN, "Test", 1L)
        assertEquals(true, neu.annotations.first { it.id == "a1" }.candidates[0].rejected)
        assertEquals(false, neu.annotations.first { it.id == "a2" }.candidates[0].rejected)
        assertEquals("Test", neu.annotations.first { it.id == "a4" }.candidates[0].verifiedBy)

        val arten = ArtenUebersicht.gruppiere(ArtenUebersicht.lese(File("x.amsel.json"), neu, "scientific", zone))
        val csv = Files.createTempFile("arten", ".csv").toFile().apply { deleteOnExit() }
        ArtenUebersicht.schreibeCsv(csv, arten, nurBestaetigt = true)
        val zeilen = csv.readText(Charsets.UTF_8).removePrefix("﻿").trim().lines()
        assertEquals(2, zeilen.size)   // Kopf + Waldkauz PIROL
        assertEquals(
            "Strix aluco;Strix aluco;2026-05-12;PIROL;;1.500000;2.500000;05:40:10;05:40:10;1;1;0;0;0;0.7000;bestaetigt",
            zeilen[1]
        )
    }
}
