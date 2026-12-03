package ch.etasystems.amsel.core.artenliste

import ch.etasystems.amsel.data.ArtAngaben
import ch.etasystems.amsel.data.EigeneArtenlisten
import ch.etasystems.amsel.data.RegionSetRegistry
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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** PIROL-Listen in AMSEL bearbeiten: alle v4-Felder, PIROL-Ordner (auch Repo mit Unterordnern), Pruefung. Erfundene Listen. */
class ListenPirolTest {

    private val jetzt = OffsetDateTime.of(2026, 12, 3, 10, 0, 0, 0, ZoneOffset.ofHours(1))

    /** Liste wie aus dem Listen-Editor von PIROL, mit Feldern, die AMSEL nicht kennt. */
    private val pirolListe = """
        {
          "version": 4,
          "generator": "pirol-list-editor 0.1",
          "author": "N. N.",
          "created": "2026-11-22",
          "display_language": "de",
          "taxonomy": { "aves": { "reference": "IOC", "version": "15.1" } },
          "license": "CC BY 4.0",
          "id": "ch_be_breeding_aves",
          "name_de": "Brutvoegel Bern",
          "name_en": "Breeding birds Bern",
          "name_fr": "Nicheurs Berne",
          "taxon_group": "aves",
          "source": "Brutvogelatlas",
          "species": ["Oriolus_oriolus", "Turdus_merula", "Gryllus_campestris"],
          "species_info": {
            "Oriolus_oriolus": { "common_name": "Pirol", "season": [{ "from": "04-20", "to": "08-31" }], "x_eigen": 1 },
            "Gryllus_campestris": { "common_name": "Feldgrille", "taxon_group": "orthoptera", "note": "nur Gesang" }
          }
        }
    """.trimIndent()

    private fun ordner() = Files.createTempDirectory("amsel_pirol_listen").toFile().apply { deleteOnExit() }

    @AfterTest
    fun aufraeumen() = RegionSetRegistry.pirolOrdnerSetzen(null)

    @Test
    fun `alle Felder werden gelesen und unveraendert zurueckgeschrieben`() {
        val l = EigeneArtenlisten.lesen(pirolListe, "x.json").listen.single()
        assertEquals("Breeding birds Bern", l.nameEn)
        assertEquals("N. N.", l.autor)
        assertEquals("aves", l.gruppe)
        assertEquals("Brutvoegel Bern", l.name)
        assertEquals("Brutvogelatlas", l.quelle)
        assertEquals(ArtAngaben("Feldgrille", "nur Gesang", "orthoptera"), l.angaben["Gryllus_campestris"])
        assertEquals("Pirol", l.angaben["Oriolus_oriolus"]?.name)

        val o = Json.parseToJsonElement(EigeneArtenlisten.alsText(l, jetzt)).jsonObject
        for (feld in listOf("author", "created", "display_language", "license", "name_en", "name_fr", "source", "taxon_group")) {
            assertEquals(Json.parseToJsonElement(pirolListe).jsonObject[feld], o[feld], feld)
        }
        assertEquals("AMSEL", o["generator"]?.jsonPrimitive?.content)
        val info = o["species_info"]!!.jsonObject
        val grille = info["Gryllus_campestris"]!!.jsonObject
        assertEquals("Feldgrille", grille["common_name"]?.jsonPrimitive?.content)
        assertEquals("orthoptera", grille["taxon_group"]?.jsonPrimitive?.content)
        assertEquals("nur Gesang", grille["note"]?.jsonPrimitive?.content)
        assertEquals("1", info["Oriolus_oriolus"]!!.jsonObject["x_eigen"]?.jsonPrimitive?.content)   // unbekannt, bleibt
    }

    @Test
    fun `bearbeitete Felder werden geschrieben, leere entfallen`() {
        val l = EigeneArtenlisten.lesen(pirolListe, "x.json").listen.single()
        val neu = l.copy(
            nameEn = "", autor = "", quelle = "", gruppe = "orthoptera",
            angaben = l.angaben - "Gryllus_campestris" + ("Turdus_merula" to ArtAngaben(bemerkung = "Stadt", gruppe = "orthoptera"))
        ).mitArten(l.arten - "Oriolus_oriolus")
        val o = Json.parseToJsonElement(EigeneArtenlisten.alsText(neu, jetzt)).jsonObject
        assertEquals("Brutvoegel Bern", o["name_en"]?.jsonPrimitive?.content)   // leer = wie name_de
        assertNull(o["author"]); assertNull(o["source"])
        assertEquals("orthoptera", o["taxon_group"]?.jsonPrimitive?.content)
        val info = o["species_info"]!!.jsonObject
        assertFalse("Oriolus_oriolus" in info)                       // Art entfernt: Angaben und Saison weg
        assertFalse("Gryllus_campestris" in info)                    // Angaben geleert
        val amsel = info["Turdus_merula"]!!.jsonObject
        assertEquals("Stadt", amsel["note"]?.jsonPrimitive?.content)
        assertNull(amsel["taxon_group"])                             // gleich wie die Liste: nicht doppelt
    }

    @Test
    fun `PIROL-Ordner mit Unterordnern - an Ort und Stelle speichern, als Artfilter verfuegbar`() {
        val repo = ordner()
        val ch = File(repo, "lists/ch").apply { mkdirs() }
        File(ch, "ch_be_breeding_aves.json").writeText(pirolListe)
        File(repo, ".git").mkdirs(); File(repo, ".git/kaputt.json").writeText("{")   // versteckt: nicht gelesen
        File(repo, "README.md").writeText("x")

        RegionSetRegistry.pirolOrdnerSetzen(repo)
        val l = RegionSetRegistry.pirolListen().single()
        assertTrue(RegionSetRegistry.pirolHinweise.isEmpty(), RegionSetRegistry.pirolHinweise.toString())
        assertEquals(File(ch, "ch_be_breeding_aves.json").absoluteFile, l.datei?.absoluteFile)
        assertTrue(RegionSetRegistry.imPirolOrdner(l))
        val set = RegionSetRegistry.getSet("list:ch_be_breeding_aves")
        assertEquals(setOf("Oriolus_oriolus", "Turdus_merula", "Gryllus_campestris"), set?.species)

        RegionSetRegistry.pirolSpeichern(l.mitArten(l.arten + "Parus major"))
        val text = File(ch, "ch_be_breeding_aves.json").readText()
        assertTrue("\"Parus_major\"" in text)
        assertTrue(text.endsWith("}\n") && "\r" !in text)            // kanonisch: LF
        assertEquals(4, RegionSetRegistry.pirolListen().single().arten.size)
        assertEquals(1, ch.listFiles()!!.count { it.name.endsWith(".json") })   // keine zweite Datei

        // Export an einen beliebigen Ort
        val ziel = File(ordner(), "kopie/ch_be_breeding_aves.json")
        EigeneArtenlisten.exportieren(ziel, RegionSetRegistry.pirolListen().single())
        assertEquals("ch_be_breeding_aves", EigeneArtenlisten.lesen(ziel.readText(), ziel.name).listen.single().id)

        assertTrue(RegionSetRegistry.pirolLoeschen(RegionSetRegistry.pirolListen().single()))
        assertTrue(RegionSetRegistry.pirolListen().isEmpty())
        assertNull(RegionSetRegistry.getSet("list:ch_be_breeding_aves"))
    }

    @Test
    fun `Sammeldatei bleibt beim Speichern einer ihrer Listen unberuehrt`() {
        val o = ordner()
        val sammel = File(o, "sammlung.json").apply {
            writeText("""{"version": 4, "sets": [{"id": "erste", "species": ["Turdus_merula"]}, {"id": "zweite", "species": ["Parus_major"]}]}""")
        }
        val vorher = sammel.readText()
        RegionSetRegistry.pirolOrdnerSetzen(o)
        val erste = RegionSetRegistry.pirolListen().single()
        assertEquals("erste", erste.id)
        RegionSetRegistry.pirolSpeichern(erste.mitArten(erste.arten + "Erithacus_rubecula"))
        assertEquals(vorher, sammel.readText())                       // nicht beiseite gelegt, nicht geaendert
        assertTrue(File(o, "erste.json").isFile)
        assertFalse(File(o, "sammlung.json" + EigeneArtenlisten.ERSETZT).exists())
        // Gleiche ID jetzt zweimal: die Einzeldatei gilt (alphabetisch zuerst), Hinweis zur Sammeldatei
        assertEquals(2, RegionSetRegistry.pirolListen().single().arten.size)
        assertTrue(RegionSetRegistry.pirolHinweise.any { "sammlung.json" in it })
    }

    @Test
    fun `ID wie PIROL - nicht umgeschrieben, Datei bleibt, Sammeldatei wird nicht geloescht`() {
        val o = ordner()
        File(o, "Brutvoegel-Bern.json").writeText("""{"version": 4, "species": ["Turdus_merula"]}""")
        File(o, "eins.json").writeText("""{"sets": [{"species": ["Parus_major"]}]}""")
        val r = EigeneArtenlisten.laden(o)
        assertEquals(listOf("Brutvoegel-Bern", "eins"), r.listen.map { it.id }.sorted())   // wie CustomSpeciesLists.parse
        val bern = r.listen.single { it.id == "Brutvoegel-Bern" }
        val ziel = EigeneArtenlisten.speichern(o, bern.mitArten(bern.arten + "Parus_major"))
        assertEquals("Brutvoegel-Bern.json", ziel.name)                                   // ungueltige ID: Datei bleibt
        assertEquals("Brutvoegel-Bern", Json.parseToJsonElement(ziel.readText()).jsonObject["id"]?.jsonPrimitive?.content)
        assertFalse(File(o, "brutvoegel_bern.json").exists())
        val eins = EigeneArtenlisten.laden(o).listen.single { it.id == "eins" }
        assertTrue(eins.sammeldatei)
        assertFalse(EigeneArtenlisten.loeschen(eins, o))
        assertTrue(File(o, "eins.json").exists())
    }

    @Test
    fun `Pruefung wie im PIROL-Editor`() {
        val l = EigeneArtenlisten.lesen(pirolListe, "x.json").listen.single()
        val bekannt = setOf("Oriolus_oriolus", "Turdus_merula")
        assertEquals(
            listOf("Gryllus campestris: AMSEL kennt die Art nicht (kein Modell erkennt sie)"),
            EigeneArtenlisten.pruefen(l) { it in bekannt }
        )
        val schlecht = l.copy(arten = listOf("turdus_merula", "Turdus_merula"), gruppe = "voegel",
            angaben = mapOf("Turdus_merula" to ArtAngaben(gruppe = "fische")), roh = JsonObject(emptyMap()))
        val h = EigeneArtenlisten.pruefen(schlecht) { it in bekannt }
        assertTrue(h.any { "Tiergruppe \"voegel\"" in it }, h.toString())
        assertTrue(h.any { "turdus merula: Schreibweise" in it }, h.toString())
        assertTrue(h.any { "Tiergruppe \"fische\"" in it }, h.toString())
        assertTrue(EigeneArtenlisten.pruefen(l.copy(arten = emptyList())) { true }.any { "leer" in it })
    }
}
