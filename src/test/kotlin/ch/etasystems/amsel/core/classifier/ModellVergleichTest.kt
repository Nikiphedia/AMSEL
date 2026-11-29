package ch.etasystems.amsel.core.classifier

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModellVergleichTest {

    private fun erkennung(
        id: String, art: String, modell: String, start: Float, ende: Float, konf: Float,
        verified: Boolean = false, pirol: Boolean = false
    ) = Annotation(
        id = id, label = "$art (${(konf * 100).toInt()}%)", isBirdNetDetection = true,
        startTimeSec = start, endTimeSec = ende, lowFreqHz = 0f, highFreqHz = 1f,
        candidates = listOf(SpeciesCandidate(art, art, konf, verified = verified, modell = if (pirol) "" else modell)),
        zusatz = if (pirol) mapOf("Cluster" to "1", "Windows" to "2") else emptyMap()
    )

    @Test
    fun `Zeilen je Stelle und Art, Spalten je Quelle`() {
        val e = ModellVergleich.vergleiche(
            listOf(
                erkennung("b1", "Parus major", "birdnet-v3", 10f, 13f, 0.93f),
                erkennung("p1", "Parus major", "perch-v2", 11f, 16f, 0.81f),
                erkennung("i1", "Parus major", "", 10.5f, 12f, 0.90f, verified = true, pirol = true),
                erkennung("b2", "Parus major", "birdnet-v3", 40f, 43f, 0.70f),       // andere Stelle
                erkennung("p2", "Turdus merula", "perch-v2", 20f, 25f, 0.60f),       // nur Perch
                Annotation(label = "Markierung", startTimeSec = 0f, endTimeSec = 1f, lowFreqHz = 0f, highFreqHz = 1f) // manuell, zaehlt nicht
            ),
            locale = "scientific"
        )
        assertEquals(listOf("birdnet-v3", "perch-v2", "pirol"), e.quellen)   // Importe zuletzt
        assertEquals(3, e.zeilen.size)
        val erste = e.zeilen[0]
        assertEquals(setOf("birdnet-v3", "perch-v2", "pirol"), erste.werte.keys)
        assertEquals(0.81f, erste.werte.getValue("perch-v2").konfidenz)
        assertEquals("i1", erste.haupt.annotationId)                              // bearbeiteter zuerst
        assertTrue(e.zeilen[1].einzeln)                                            // Amsel nur Perch
        assertEquals("Turdus merula", e.zeilen[1].anzeigeName)
        assertEquals(listOf("Parus major"), e.gemeinsam)
        assertEquals(listOf("Turdus merula"), e.nurIn.getValue("perch-v2"))
        assertEquals(emptyList(), e.nurIn.getValue("birdnet-v3"))

        val csv = Files.createTempFile("vergleich", ".csv").toFile().apply { deleteOnExit() }
        ModellVergleich.schreibeCsv(csv, e, "a.wav")
        val zeilen = csv.readText(Charsets.UTF_8).removePrefix("﻿").trim().lines()
        assertEquals("Datei;Beginn (s);Ende (s);Art;BirdNET V3.0 Konfidenz;Perch 2.0 Konfidenz;PIROL Konfidenz;" +
            "BirdNET V3.0 Status;Perch 2.0 Status;PIROL Status;Gefunden von", zeilen[0])
        assertEquals("a.wav;10.00;16.00;Parus major;0.9300;0.8100;0.9000;offen;offen;bestaetigt;BirdNET V3.0, Perch 2.0, PIROL", zeilen[1])
    }

    @Test
    fun `Artname nach Einstellung, nicht nach dem Label des Modells`() {
        // Artenregister wie beim App-Start, aber in einem leeren Testordner
        ch.etasystems.amsel.data.SpeciesRegistry.initialize(Files.createTempDirectory("amsel-arten").toFile().apply { deleteOnExit() })
        // BirdNET beschriftet englisch, Perch wissenschaftlich: der Vergleich zeigt beide gleich
        val birdnet = Annotation(
            id = "b", label = "Great Tit (90%)", isBirdNetDetection = true,
            startTimeSec = 0f, endTimeSec = 3f, lowFreqHz = 0f, highFreqHz = 1f,
            candidates = listOf(SpeciesCandidate("Great Tit", "Parus major", 0.9f, modell = "birdnet-v3"))
        )
        val perch = birdnet.copy(id = "p", label = "Parus major (80%)",
            candidates = listOf(SpeciesCandidate("Parus major", "Parus major", 0.8f, modell = "perch-v2")))
        assertEquals("Parus major", ModellVergleich.artName(birdnet, "scientific"))
        assertEquals("Parus major", ModellVergleich.artName(perch, "scientific"))
        assertEquals("Kohlmeise", ModellVergleich.artName(birdnet, "de"))
        assertEquals("Kohlmeise", ModellVergleich.artName(perch, "de"))
        val de = ModellVergleich.vergleiche(listOf(birdnet, perch), locale = "de")
        assertEquals(1, de.zeilen.size)
        assertEquals("Kohlmeise", de.zeilen[0].anzeigeName)
    }
}
