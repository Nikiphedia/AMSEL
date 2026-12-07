package ch.etasystems.amsel.core.classifier

import ch.etasystems.amsel.data.ModelRegistry
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Eigene Modelle im Profil-Format pirol-model/1 (wie Nighthawk aus PIROL): ein kleines ONNX-Modell
 * von Hand mit demselben Aufbau wie das umgewandelte Nighthawk (Eingang [N] ohne Stapel, mehrere
 * Ausgaenge, Sigmoid, Label-CSV mit Kopfzeile). Keine echten Modelle oder Aufnahmen.
 */
class ModellProfilTest {

    private val rate = 8000
    private val fensterSek = 0.5f
    private val n = (rate * fensterSek).toInt()

    // --- ONNX von Hand (Protobuf), wie OnnxDftUmbauTest ---
    private fun varint(v: Long): ByteArray {
        val o = ByteArrayOutputStream(); var x = v
        while (true) { val c = (x and 0x7F).toInt(); x = x ushr 7; if (x != 0L) o.write(c or 0x80) else { o.write(c); return o.toByteArray() } }
    }
    private fun f(nr: Int, inhalt: ByteArray) = varint((nr.toLong() shl 3) or 2) + varint(inhalt.size.toLong()) + inhalt
    private fun i(nr: Int, v: Long) = varint(nr.toLong() shl 3) + varint(v)
    private fun s(t: String) = t.toByteArray()
    private fun attrInts(name: String, werte: List<Long>) = f(1, s(name)) + werte.fold(ByteArray(0)) { a, w -> a + i(8, w) } + i(20, 7)
    private fun attrInt(name: String, v: Long) = f(1, s(name)) + i(3, v) + i(20, 2)
    private fun node(op: String, ein: List<String>, aus: String, vararg attr: ByteArray) =
        ein.fold(ByteArray(0)) { a, x -> a + f(1, s(x)) } + f(2, s(aus)) + f(3, s("n_$aus")) + f(4, s(op)) +
            attr.fold(ByteArray(0)) { a, x -> a + f(5, x) }
    private fun tensor(name: String, dims: List<Long>, typ: Int, roh: ByteArray) =
        dims.fold(ByteArray(0)) { a, d -> a + i(1, d) } + i(2, typ.toLong()) + f(8, s(name)) + f(9, roh)
    private fun floats(vararg w: Float) = ByteBuffer.allocate(4 * w.size).order(ByteOrder.LITTLE_ENDIAN).apply { w.forEach { putFloat(it) } }.array()
    private fun longs(vararg w: Long) = ByteBuffer.allocate(8 * w.size).order(ByteOrder.LITTLE_ENDIAN).apply { w.forEach { putLong(it) } }.array()
    private fun wertInfo(name: String, dims: List<Long>) =
        f(1, s(name)) + f(2, f(1, i(1, 1) + f(2, dims.fold(ByteArray(0)) { a, d -> a + f(1, i(1, d)) })))

    /**
     * Eingang `inputs` [N]; Spitze m = max(x); `aux` = m * [9, 9, 9, -9] (kommt zuerst, gleich gross
     * wie die Labels: nur der Name im Profil waehlt richtig), `scores` = m * [-5, 0, 10, 2].
     */
    private fun modell(): ByteArray {
        val graph = f(1, node("Reshape", listOf("inputs", "form"), "x2")) +
            f(1, node("ReduceMax", listOf("x2"), "m", attrInts("axes", listOf(1L)), attrInt("keepdims", 1))) +
            f(1, node("Mul", listOf("m", "w_aux"), "aux")) +
            f(1, node("Mul", listOf("m", "w"), "scores")) +
            f(2, s("profiltest")) +
            f(5, tensor("form", listOf(2L), 7, longs(1, -1))) +
            f(5, tensor("w_aux", listOf(1L, 4L), 1, floats(9f, 9f, 9f, -9f))) +
            f(5, tensor("w", listOf(1L, 4L), 1, floats(-5f, 0f, 10f, 2f))) +
            f(11, wertInfo("inputs", listOf(n.toLong()))) +
            f(12, wertInfo("aux", listOf(1L, 4L))) +
            f(12, wertInfo("scores", listOf(1L, 4L)))
        return i(1, 8) + f(8, f(1, s("")) + i(2, 13)) + f(7, graph)
    }

    private fun profil(modellSha: String, labelSha: String?, extra: String = "", scoresExtra: String = "") = """
        {
          "schema": "pirol-model/1", "id": "test_modell", "name": "Testmodell 1", "family": "test",
          "runtime": "onnx", "modelFile": "test_modell.onnx", "modelSha256": "$modellSha", "license": "CC BY-NC 4.0",
          "input": { "name": "inputs", "sampleRate": $rate, "windowSec": $fensterSek, "layout": "waveform" $extra },
          "outputs": [
            { "name": "aux", "role": "aux", "transform": "sigmoid", "labels": "aux" },
            { "name": "scores", "role": "scores", "transform": "sigmoid", "labels": "species", "ignoreLabels": ["Background"] $scoresExtra }
          ],
          "labels": {
            "species": { "file": "test_modell_species.csv", ${if (labelSha != null) "\"sha256\": \"$labelSha\"," else ""}
                         "delimiter": ",", "header": true, "scientificColumn": "scientific_name", "commonColumn": "common_name" },
            "aux": { "file": "test_modell_aux.csv", "delimiter": ",", "header": true, "scientificColumn": "name" }
          },
          "unbekanntesFeld": 1
        }
    """.trimIndent()

    /** Modellordner mit ONNX, Labels und Profil; [extra] kommt in den input-Block. */
    private fun ordner(extra: String = "", falscheSumme: Boolean = false, scoresExtra: String = ""): File {
        val dir = Files.createTempDirectory("amsel_profil").toFile().apply { deleteOnExit() }
        val onnx = File(dir, "test_modell.onnx").apply { writeBytes(modell()) }
        val labels = File(dir, "test_modell_species.csv").apply {
            writeText("scientific_name,common_name\nTurdus merula,\"Amsel, schwarz\"\nParus major,Kohlmeise\nStrix aluco,Waldkauz\nBackground,\n")
        }
        val summe = if (falscheSumme) "0".repeat(64) else ModellProfil.sha256(onnx)
        File(dir, "test_modell.pirol.json").writeText(profil(summe, ModellProfil.sha256(labels), extra, scoresExtra))
        return dir
    }

    private fun sinus(sek: Float, r: Int = rate) = FloatArray((r * sek).toInt()) { (0.5 * sin(2 * PI * 1000 * it / r)).toFloat() }

    @Test
    fun `Profil wird erkannt, geprueft und rechnet mit dem genannten Ausgang`() {
        val dir = ordner()
        val adapter = ModellAdapterTabelle.fuerDatei("test_modell.onnx", dir)
        val p = assertNotNull(adapter.profil)
        assertEquals("test_modell", adapter.art)
        assertEquals(rate, adapter.sampleRate)
        assertTrue(adapter.fensterFest)
        assertEquals("Testmodell 1", ModellAdapterTabelle.anzeigeName("test_modell"))
        assertEquals("scores", p.ausgang)

        assertNull(OnnxBirdNetV3.pruefeAuswahl("test_modell.onnx", dir))
        val k = OnnxBirdNetV3.fuerAuswahl("test_modell.onnx", dir)
        try {
            assertEquals("test_modell", k.adapter.art)
            val treffer = runBlocking { k.classify(sinus(1.0f), rate, chunkDurationSec = 3f, minConfidence = 0.001f, topN = 0) }
            assertEquals(3, k.speciesCount)   // nach dem Laden; Background zaehlt nicht
            // Zwei Fenster zu 0.5 s (Laenge vom Profil, nicht vom Aufrufer), je 3 Kandidaten ueber 0.001
            assertEquals(setOf(0f, 0.5f), treffer.map { it.startTime }.toSet())
            val erstes = treffer.filter { it.startTime == 0f }.sortedByDescending { it.confidence }
            assertEquals(listOf("Strix aluco", "Parus major", "Turdus merula"), erstes.map { it.scientificName })
            assertTrue(erstes[0].confidence > 0.99f)
            assertEquals(0.5f, erstes[1].confidence, 1e-4f)   // Sigmoid(0)
            assertEquals("Strix aluco_Waldkauz", erstes[0].species)
            assertEquals("Turdus merula_Amsel, schwarz", erstes[2].species)
            assertTrue(treffer.all { it.modell == "test_modell" && it.endTime - it.startTime == 0.5f })
        } finally { k.close() }

        // Modellliste zeigt den Namen aus dem Profil und die Zahl der Labels
        val eintrag = ModelRegistry(dir).scanModels().first { it.filename == "test_modell.onnx" }
        assertEquals("Testmodell 1", eintrag.name)
        assertEquals("test_modell_species.csv", eintrag.labelsFilename)
        assertEquals(4, eintrag.speciesCount)
    }

    @Test
    fun `Mindestschwelle des Profils fuellt nicht mit schwachen Kandidaten auf`() {
        val k = OnnxBirdNetV3.fuerAuswahl("test_modell.onnx", ordner(scoresExtra = ", \"minConfidence\": 0.9"))
        try {
            val treffer = runBlocking { k.classify(sinus(1.0f), rate, minConfidence = 0.1f, topN = 0) }
            // je Fenster nur Strix (Sigmoid >= 0.99); Parus (0.5) und Turdus nicht, obwohl ueber der globalen 0.1
            assertEquals(listOf("Strix aluco", "Strix aluco"), treffer.map { it.scientificName })
        } finally { k.close() }
    }

    @Test
    fun `Profil ohne eigene Schwelle fuellt nicht unter die eingestellte Schwelle auf`() {
        val k = OnnxBirdNetV3.fuerAuswahl("test_modell.onnx", ordner())
        try {
            val treffer = runBlocking { k.classify(sinus(1.0f), rate, minConfidence = 0.6f, topN = 0) }
            // je Fenster nur Strix (0.99); Parus (0.5) und Turdus nicht, anders als bei BirdNET ohne Profil
            assertEquals(listOf("Strix aluco", "Strix aluco"), treffer.map { it.scientificName })
        } finally { k.close() }
    }

    @Test
    fun `fehlerhaftes Profil wird beim Aktivieren mit Grund gemeldet`() {
        val dir = ordner()
        File(dir, "test_modell.pirol.json").writeText("""{"schema": "pirol-model/1", "id": "test_modell"}""")
        val grund = assertNotNull(OnnxBirdNetV3.pruefeAuswahl("test_modell.onnx", dir))
        assertTrue("Modellprofil fehlerhaft" in grund && "runtime" in grund, grund)
    }

    @Test
    fun `falsche Pruefsumme wird beim Aktivieren gemeldet`() {
        val dir = ordner(falscheSumme = true)
        val grund = assertNotNull(OnnxBirdNetV3.pruefeAuswahl("test_modell.onnx", dir))
        assertTrue("Prüfsumme" in grund, grund)
    }

    @Test
    fun `Ultraschall-Modell rechnet keine Quelle mit kleinerer Rate hoch`() {
        val dir = ordner(extra = ", \"minSourceRate\": 250000")
        val k = OnnxBirdNetV3.fuerAuswahl("test_modell.onnx", dir)
        try {
            val e = assertFailsWith<IllegalStateException> { runBlocking { k.classify(sinus(1f, 48_000), 48_000) } }
            assertTrue("250000" in e.message.orEmpty(), e.message)
        } finally { k.close() }
    }

    @Test
    fun `Formatfehler werden mit Grund abgewiesen`() {
        val gut = profil("ab", null)
        assertEquals("test_modell", ModellProfil.lesen(gut).id)
        assertEquals(setOf("background"), ModellProfil.lesen(gut).ignorieren)
        val zweiScores = gut.replace("\"role\": \"aux\"", "\"role\": \"scores\"")
        assertTrue("genau ein Ausgang" in assertFailsWith<IllegalArgumentException> { ModellProfil.lesen(zweiScores) }.message.orEmpty())
        assertFailsWith<IllegalArgumentException> { ModellProfil.lesen(gut.replace("pirol-model/1", "pirol-model/2")) }
        assertFailsWith<IllegalArgumentException> { ModellProfil.lesen(gut.replace("\"waveform\"", "\"spectrogram\"")) }
        assertFailsWith<IllegalArgumentException> { ModellProfil.lesen(gut.replace("\"test_modell\", \"name\"", "\"Test-Modell\", \"name\"")) }
        // Ohne Profil: alte Zuordnung nach Dateiname
        val leer = Files.createTempDirectory("amsel_profil").toFile().apply { deleteOnExit() }
        assertEquals(ModellAdapterTabelle.BIRDNET_V3, ModellAdapterTabelle.fuerDatei("test_modell.onnx", leer))
    }

    @Test
    fun `Modell hinzufuegen nimmt Profil und Labels mit, auch bei Wahl des Profils`() {
        val quelle = ordner()
        File(quelle, "test_modell_aux.csv").writeText("name\nx\n")
        // Gewaehlt wird das Profil: daraus die ONNX-Datei daneben
        val onnx = ModellProfil.onnxZuAuswahl(File(quelle, "test_modell.pirol.json"))
        assertEquals("test_modell.onnx", onnx.name)
        assertEquals(listOf("test_modell_species.csv", "test_modell_aux.csv"),
            ModellProfil.labelDateien(File(quelle, "test_modell.pirol.json").readText()))

        val ziel = Files.createTempDirectory("amsel_modelle").toFile().apply { deleteOnExit() }
        val eintrag = ModelRegistry(ziel).addModel(onnx, null)
        for (name in listOf("test_modell.onnx", "test_modell.pirol.json", "test_modell_species.csv", "test_modell_aux.csv")) {
            assertTrue(File(ziel, name).isFile, "$name fehlt im Modellordner")
        }
        assertEquals("Testmodell 1", eintrag.name)
        assertEquals("test_modell_species.csv", eintrag.labelsFilename)
        // Liegt das Modell schon im Modellordner, bleibt es erhalten (copyTo auf sich selbst loeschte es)
        ModelRegistry(ziel).addModel(File(ziel, "test_modell.onnx"), null)
        assertTrue(File(ziel, "test_modell.onnx").length() > 0)
        // Entfernen nimmt Profil und alle seine Label-Dateien mit
        ModelRegistry(ziel).removeModel("test_modell.onnx")
        assertEquals(listOf("models.json"), ziel.list()!!.sorted())
    }

    @Test
    fun `Profil ohne ONNX daneben wird mit Grund abgewiesen, Ordner im Labelnamen fallen weg`() {
        val quelle = ordner()
        File(quelle, "test_modell.onnx").delete()
        val e = assertFailsWith<IllegalArgumentException> { ModellProfil.onnxZuAuswahl(File(quelle, "test_modell.pirol.json")) }
        assertTrue(e.message!!.contains("test_modell.onnx"))
        assertEquals(listOf("x.csv"), ModellProfil.labelDateien("""{"labels": {"a": {"file": "../../x.csv"}}}"""))
    }

    @Test
    fun `CSV-Felder mit Anfuehrungszeichen`() {
        assertEquals(listOf("a", "b, c", "d\"e", ""), ModellProfil.felder("a,\"b, c\",\"d\"\"e\",", ','))
        assertEquals(listOf("x", "y"), ModellProfil.felder("x\ty", '\t'))
    }
}
