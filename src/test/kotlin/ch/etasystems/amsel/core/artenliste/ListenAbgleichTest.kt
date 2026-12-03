package ch.etasystems.amsel.core.artenliste

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import ch.etasystems.amsel.data.EigeneArtenlisten
import ch.etasystems.amsel.data.EigeneListe
import ch.etasystems.amsel.data.ListenSaison
import ch.etasystems.amsel.data.RecordingMetadata
import ch.etasystems.amsel.data.RegionSetRegistry
import ch.etasystems.amsel.data.Zeitraum
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Listeneditor: eigene Listen (Format v4) speichern, Saison, Abgleich gegen Erkennungen. */
class ListenAbgleichTest {

    private val ordner: File = Files.createTempDirectory("amsel-listen").toFile()

    @AfterTest
    fun aufraeumen() { ordner.deleteRecursively() }

    // Synthetische Namensaufloesung statt der Artenliste von AMSEL: ein Alias, Landesnamen
    private val alias = mapOf("Dendrocopos_minor" to "Dryobates_minor")
    private val kanonisch = { n: String -> n.trim().replace(' ', '_').let { alias[it] ?: it } }
    private val landesnamen = mapOf("Amsel" to "Turdus_merula", "Zilpzalp" to "Phylloscopus_collybita")
    private val nachName = { n: String -> landesnamen[n] }

    private var nr = 0
    private fun erk(
        art: String, konf: Float = 0.8f, verified: Boolean = false, rejected: Boolean = false,
        label: String = "$art (${(konf * 100).toInt()}%)", kandidat: Boolean = true, datei: String = ""
    ) = Annotation(
        id = "x${nr++}", audioFileId = datei, label = label, isBirdNetDetection = true,
        startTimeSec = nr * 3f, endTimeSec = nr * 3f + 3f, lowFreqHz = 1000f, highFreqHz = 8000f,
        candidates = if (kandidat) listOf(SpeciesCandidate(species = art, scientificName = art.replace('_', ' '),
            confidence = konf, verified = verified, rejected = rejected)) else emptyList()
    )

    private fun abgleich(liste: List<String>, anns: List<Annotation>, verworfeneIgnorieren: Boolean = true) =
        ListenAbgleich.abgleichen(liste, anns, verworfeneIgnorieren, kanonisch, nachName)

    @Test
    fun `drei Gruppen mit Anzahl, Status und bester Erkennung`() {
        val beste = erk("Turdus_merula", 0.6f, verified = true)
        val anns = listOf(
            erk("Turdus_merula", 0.9f), beste, erk("Turdus_merula", 0.95f, rejected = true),
            erk("Parus_major", 0.4f), erk("Parus_major", 0.7f),
            erk("Sitta_europaea", 0.5f)
        )
        val e = abgleich(listOf("Turdus_merula", "Parus_major", "Erithacus_rubecula"), anns)

        assertEquals(listOf("Turdus_merula", "Parus_major"), e.aufListe.map { it.art })
        val amsel = e.aufListe.first()
        assertEquals(3, amsel.anzahl); assertEquals(1, amsel.bestaetigt); assertEquals(1, amsel.offen); assertEquals(1, amsel.verworfen)
        assertEquals(0.95f, amsel.besteKonfidenz)
        // bestaetigte vor hoeherer Konfidenz
        assertEquals(beste.id, amsel.besteId)
        assertEquals(listOf("Sitta_europaea"), e.nichtAufListe.map { it.art })
        assertEquals(listOf("Erithacus_rubecula"), e.nichtErkannt)
    }

    @Test
    fun `nur verworfene Erkennungen zaehlen wahlweise nicht`() {
        val anns = listOf(erk("Sitta_europaea", rejected = true), erk("Parus_major", rejected = true))
        val ohne = abgleich(listOf("Parus_major"), anns)
        assertTrue(ohne.nichtAufListe.isEmpty())
        assertEquals(listOf("Parus_major"), ohne.nichtErkannt)
        val mit = abgleich(listOf("Parus_major"), anns, verworfeneIgnorieren = false)
        assertEquals(listOf("Sitta_europaea"), mit.nichtAufListe.map { it.art })
        assertEquals(listOf("Parus_major"), mit.aufListe.map { it.art })
    }

    @Test
    fun `alter und neuer Name, Leerzeichen und Landesname fallen zusammen`() {
        val anns = listOf(
            erk("Dryobates_minor"),
            // PIROL-Episode ohne Kandidat: Art aus dem Label (Landesname)
            erk("x", label = "Amsel", kandidat = false),
            // Manuelle Markierung ohne Art: zaehlt nicht
            Annotation(label = "Markierung_1", startTimeSec = 0f, endTimeSec = 1f, lowFreqHz = 0f, highFreqHz = 1f)
        )
        val e = abgleich(listOf("Dendrocopos minor", "Turdus_merula"), anns)
        // Name wie in der Liste gefuehrt
        assertEquals(listOf("Dendrocopos minor", "Turdus_merula"), e.aufListe.map { it.art }.sorted())
        assertTrue(e.nichtAufListe.isEmpty())
        assertTrue(e.nichtErkannt.isEmpty())
    }

    @Test
    fun `bestaetigter Kandidat bestimmt die Art`() {
        val a = Annotation(
            label = "Parus major (80%)", isBirdNetDetection = true,
            startTimeSec = 0f, endTimeSec = 3f, lowFreqHz = 0f, highFreqHz = 1f,
            candidates = listOf(
                SpeciesCandidate("Parus_major", "Parus major", 0.8f),
                SpeciesCandidate("Periparus_ater", "Periparus ater", 0.3f, verified = true)
            )
        )
        assertEquals("Periparus ater", ListenAbgleich.artVon(a, nachName))
    }

    @Test
    fun `Saison - Grenzen, Jahreswechsel, Monate und Text`() {
        val pirol = Zeitraum("04-20", "08-31")
        assertTrue(ListenSaison.inSaison(listOf(pirol), 4 to 20))
        assertTrue(ListenSaison.inSaison(listOf(pirol), 8 to 31))
        assertTrue(!ListenSaison.inSaison(listOf(pirol), 4 to 19))
        // "11" bis "02": 1. Nov bis Ende Februar (inkl. 29.)
        val winter = Zeitraum("11", "02")
        assertTrue(ListenSaison.inSaison(listOf(winter), 1 to 15))
        assertTrue(ListenSaison.inSaison(listOf(winter), 2 to 29))
        assertTrue(!ListenSaison.inSaison(listOf(winter), 3 to 1))
        // ohne Saison oder ohne Datum: plausibel; ungueltige Zeitraeume zaehlen nicht
        assertTrue(ListenSaison.inSaison(emptyList(), 6 to 1))
        assertTrue(ListenSaison.inSaison(listOf(pirol), null))
        assertTrue(ListenSaison.inSaison(listOf(Zeitraum("13", "02")), 6 to 1))
        assertTrue(!ListenSaison.gueltig(Zeitraum("04-31", "05")))

        assertEquals(listOf(Zeitraum("04", "06"), Zeitraum("11", "02")), ListenSaison.ausMonaten(setOf(4, 5, 6, 11, 12, 1, 2)))
        assertEquals(emptyList(), ListenSaison.ausMonaten((1..12).toSet()))
        assertEquals(setOf(4, 5, 6, 7, 8), ListenSaison.monate(listOf(pirol)))
        val (gelesen, fehler) = ListenSaison.lesen("04-20..08-31, 11..02; 05")
        assertNull(fehler)
        assertEquals(listOf(pirol, winter, Zeitraum("05", "05")), gelesen)
        assertEquals("04-31", ListenSaison.lesen("04-31..05").second?.substringBefore(".."))
        assertEquals("04-20..08-31, 11..02", ListenSaison.schreiben(listOf(pirol, winter)))
    }

    @Test
    fun `Datum der Erkennung aus den Aufnahme-Metadaten`() {
        val b = ListenSaison.beginn(RecordingMetadata(date = "2026-04-30", time = "23:59:00"))!!
        assertEquals(4 to 30, ListenSaison.monatTag(b, 30.0))
        // ueber Mitternacht: eigener Tag je Erkennung
        assertEquals(5 to 1, ListenSaison.monatTag(b, 90.0))
        assertNull(ListenSaison.beginn(RecordingMetadata()))
        assertEquals(java.time.LocalTime.of(5, 30), ListenSaison.beginn(RecordingMetadata(date = "2026-05-01", time = "05:30"))!!.toLocalTime())
    }

    @Test
    fun `Abgleich - auf der Liste, aber ausserhalb der Saison`() {
        val im = erk("Oriolus_oriolus", datei = "mai")
        val ausser = erk("Turdus_merula", datei = "maerz")
        val teils = listOf(erk("Parus_major", datei = "maerz"), erk("Parus_major", datei = "mai"))
        val datum = { a: Annotation -> when (a.audioFileId) { "mai" -> 5 to 10; "maerz" -> 3 to 10; else -> null } }
        val saison = mapOf(
            "Oriolus_oriolus" to listOf(Zeitraum("04-20", "08-31")),
            "Turdus_merula" to listOf(Zeitraum("04", "07")),
            "Parus_major" to listOf(Zeitraum("05", "05"))
        )
        val e = ListenAbgleich.abgleichen(listOf("Oriolus_oriolus", "Turdus_merula", "Parus_major"), listOf(im, ausser) + teils,
            kanonisch = kanonisch, nachName = nachName, saison = saison, datum = datum)
        assertEquals(listOf("Turdus_merula"), e.ausserhalbSaison.map { it.art })
        // eine Erkennung in der Saison genuegt
        assertEquals(listOf("Parus_major", "Oriolus_oriolus"), e.aufListe.map { it.art })
        // ohne Datum: gilt als in der Saison
        val ohneDatum = ListenAbgleich.abgleichen(listOf("Turdus_merula"), listOf(ausser), kanonisch = kanonisch,
            nachName = nachName, saison = saison)
        assertTrue(ohneDatum.ausserhalbSaison.isEmpty())
    }

    // Beispiel aus PIROL (CustomSpeciesLists.EXAMPLE_CONTENT), um ein unbekanntes Feld ergaenzt
    private val pirolBeispiel = """{
  "version": 4,
  "generator": "PIROL",
  "author": "N. N.",
  "description": "Beispielliste",
  "display_language": "de",
  "taxonomy": { "aves": { "reference": "IOC", "version": "15.1" } },
  "kuenftiges_feld": 42,
  "id": "beispiel",
  "name_de": "Beispielliste",
  "name_en": "Example list",
  "taxon_group": "aves",
  "species": ["Chorthippus_biguttulus", "Erithacus rubecula", "Oriolus_oriolus", "Parus_major_major", "Turdus_merula"],
  "species_info": {
    "Chorthippus_biguttulus": { "common_name": "Nachtigall-Grashüpfer", "taxon_group": "orthoptera", "season": [{ "from": "07", "to": "10" }] },
    "Oriolus_oriolus": { "common_name": "Pirol", "season": [{ "from": "04-20", "to": "08-31" }, { "from": "13", "to": "02" }] }
  }
}"""

    @Test
    fun `v4 lesen und schreiben ohne Datenverlust`() {
        val r = EigeneArtenlisten.lesen(pirolBeispiel, "beispiel.json")
        assertNull(r.fehler)
        val l = r.listen.single()
        assertEquals("beispiel", l.id)
        assertEquals(listOf("Chorthippus_biguttulus", "Erithacus_rubecula", "Oriolus_oriolus", "Parus_major", "Turdus_merula"), l.arten)
        assertEquals(listOf(Zeitraum("04-20", "08-31")), l.saison["Oriolus_oriolus"])
        assertTrue(r.hinweise.any { "ungültige Saison" in it })

        // Bearbeiten und schreiben: Saison der Amsel neu, Grashuepfer entfernt
        val neu = l.copy(arten = l.arten - "Chorthippus_biguttulus", saison = l.saison - "Chorthippus_biguttulus" + ("Turdus_merula" to listOf(Zeitraum("03", "07"))))
        val text = EigeneArtenlisten.alsText(neu, OffsetDateTime.of(2026, 12, 1, 15, 0, 0, 0, ZoneOffset.ofHours(1)))
        assertTrue(text.endsWith("}\n") && "\r" !in text)
        assertTrue(text.contains("\n  \"version\": 4"))
        val obj = Json.parseToJsonElement(text).jsonObject
        assertEquals("42", obj["kuenftiges_feld"]!!.jsonPrimitive.content)
        assertEquals("N. N.", obj["author"]!!.jsonPrimitive.content)
        assertEquals("2026-12-01T15:00:00+01:00", obj["updated"]!!.jsonPrimitive.content)
        assertEquals("Example list", obj["name_en"]!!.jsonPrimitive.content)
        val info = obj["species_info"]!!.jsonObject
        assertEquals("Pirol", (info["Oriolus_oriolus"] as JsonObject)["common_name"]!!.jsonPrimitive.content)
        assertTrue("Chorthippus_biguttulus" !in info)
        // Erneut gelesen: gleicher Inhalt
        val zurueck = EigeneArtenlisten.lesen(text, "beispiel.json").listen.single()
        assertEquals(neu.arten, zurueck.arten)
        assertEquals(listOf(Zeitraum("03", "07")), zurueck.saison["Turdus_merula"])
        assertEquals(listOf(Zeitraum("04-20", "08-31")), zurueck.saison["Oriolus_oriolus"])
    }

    @Test
    fun `IDs und Fehler beim Lesen`() {
        assertEquals("wald_ost", EigeneArtenlisten.neueId("Wald Ost", emptyList()))
        assertEquals("wald_ost_2", EigeneArtenlisten.neueId("Wald Ost", listOf("wald_ost")))
        assertEquals("gaerten", EigeneArtenlisten.neueId("Gärten!", emptyList()))
        assertEquals("liste", EigeneArtenlisten.neueId("???", emptyList()))
        assertEquals("kein gültiges JSON", EigeneArtenlisten.lesen("{ kaputt", "x.json").fehler)
        assertEquals("Artenliste leer", EigeneArtenlisten.lesen("""{"species": []}""", "x.json").fehler)
        // Sammeldatei v3 ohne IDs: Dateiname mit Nummer
        val zwei = EigeneArtenlisten.lesen("""{"sets":[{"species":["Parus_major"]},{"name_de":"B","species":["Sitta_europaea"]}]}""", "paar.json")
        assertEquals(listOf("paar-1", "paar-2"), zwei.listen.map { it.id })   // wie PIROL: <datei>-<n>, nicht umgeschrieben
        assertEquals("B", zwei.listen[1].name)
    }

    @Test
    fun `eigene Listen im Ordner, Import, Artfilter mit Saison`() {
        RegionSetRegistry.initialize(ordner)
        val mitgeliefert = RegionSetRegistry.loadSets().size
        RegionSetRegistry.eigeneSpeichern(EigeneListe("test", "Test", arten = listOf("Parus_major", "Oriolus_oriolus"),
            saison = mapOf("Oriolus_oriolus" to listOf(Zeitraum("04-20", "08-31")))))
        assertTrue(File(ordner, "species/listen/test.json").isFile)
        val set = RegionSetRegistry.getSet("list:test")!!
        assertTrue(set.eigen)
        assertEquals(mitgeliefert + 1, RegionSetRegistry.loadSets().size)
        assertTrue(RegionSetRegistry.isSpeciesPlausible("list:test", "Parus major", 1 to 1))
        assertTrue(RegionSetRegistry.isSpeciesPlausible("list:test", "Oriolus oriolus", 6 to 1))
        assertTrue(!RegionSetRegistry.isSpeciesPlausible("list:test", "Oriolus oriolus", 1 to 15))
        assertTrue(RegionSetRegistry.isSpeciesPlausible("list:test", "Oriolus oriolus", null))
        assertTrue(!RegionSetRegistry.isSpeciesPlausible("list:test", "Turdus merula", 6 to 1))

        // Import einer PIROL-Datei mit derselben ID: bekommt eine Nummer
        val quelle = File(ordner, "test.json").apply { writeText(pirolBeispiel.replace("\"beispiel\"", "\"test\"")) }
        val r = RegionSetRegistry.eigeneImportieren(quelle)
        assertEquals(listOf("test_2"), r.listen.map { it.id })
        assertEquals(2, RegionSetRegistry.eigeneListen().size)

        // region_sets.json wird bei neuerer Version ersetzt; die eigenen Listen liegen getrennt
        File(ordner, "species/region_sets.json").writeText("""{"version": 0, "sets": []}""")
        RegionSetRegistry.initialize(ordner)
        assertEquals("Test", RegionSetRegistry.getSet("list:test")?.nameDe)

        assertTrue(RegionSetRegistry.eigeneLoeschen("test_2"))
        assertNull(RegionSetRegistry.getSet("list:test_2"))
    }
}
