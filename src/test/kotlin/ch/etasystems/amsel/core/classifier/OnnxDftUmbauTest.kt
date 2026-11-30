package ch.etasystems.amsel.core.classifier

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Kleines ONNX-Modell von Hand: Mul(X, Fenster[N]) -> Unsqueeze(-1) -> DFT(axis 2, onesided).
 * Die umgebaute Fassung (MatMul) muss dasselbe liefern wie die DFT von ONNX Runtime.
 */
class OnnxDftUmbauTest {

    private fun varint(v: Long): ByteArray {
        val o = ByteArrayOutputStream(); var x = v
        while (true) { val c = (x and 0x7F).toInt(); x = x ushr 7; if (x != 0L) o.write(c or 0x80) else { o.write(c); return o.toByteArray() } }
    }
    private fun f(nr: Int, inhalt: ByteArray) = varint((nr.toLong() shl 3) or 2) + varint(inhalt.size.toLong()) + inhalt
    private fun i(nr: Int, v: Long) = varint(nr.toLong() shl 3) + varint(v)
    private fun s(t: String) = t.toByteArray()

    private fun attrInt(name: String, v: Long) = f(1, s(name)) + i(3, v) + i(20, 2)  // type INT = 2
    private fun node(op: String, ein: List<String>, aus: String, vararg attr: ByteArray) =
        ein.fold(ByteArray(0)) { a, x -> a + f(1, s(x)) } + f(2, s(aus)) + f(3, s("n_$aus")) + f(4, s(op)) +
            attr.fold(ByteArray(0)) { a, x -> a + f(5, x) }
    private fun tensor(name: String, dims: List<Long>, typ: Int, roh: ByteArray) =
        dims.fold(ByteArray(0)) { a, d -> a + i(1, d) } + i(2, typ.toLong()) + f(8, s(name)) + f(9, roh)
    private fun wertInfo(name: String, dims: List<Long>) =
        f(1, s(name)) + f(2, f(1, i(1, 1) + f(2, dims.fold(ByteArray(0)) { a, d -> a + f(1, i(1, d)) })))

    private fun modell(n: Int, frames: Int, inverse: Long = 0, dftAchse: Long = 2): ByteArray {
        val fenster = ByteBuffer.allocate(4 * n).order(ByteOrder.LITTLE_ENDIAN)
        for (k in 0 until n) fenster.putFloat((0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * k / n)).toFloat())
        val achse = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(-1).array()
        val graph = f(1, node("Mul", listOf("x", "fenster"), "m")) +
            f(1, node("Unsqueeze", listOf("m", "achse"), "u")) +
            f(1, node("DFT", listOf("u"), "y", attrInt("axis", dftAchse), attrInt("onesided", 1), attrInt("inverse", inverse))) +
            f(2, s("test")) +
            f(5, tensor("fenster", listOf(n.toLong()), 1, fenster.array())) +
            f(5, tensor("achse", listOf(1L), 7, achse)) +
            f(11, wertInfo("x", listOf(1L, frames.toLong(), n.toLong()))) +
            f(12, wertInfo("y", listOf(1L, frames.toLong(), (n / 2 + 1).toLong(), 2L)))
        return i(1, 8) + f(8, f(1, s("")) + i(2, 18)) + f(7, graph)
    }

    private fun rechne(datei: File, x: FloatArray, frames: Int, n: Int): FloatArray {
        val env = OrtEnvironment.getEnvironment()
        env.createSession(datei.absolutePath, OrtSession.SessionOptions()).use { s ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(x), longArrayOf(1, frames.toLong(), n.toLong())).use { t ->
                s.run(mapOf("x" to t)).use { r ->
                    @Suppress("UNCHECKED_CAST")
                    val y = r[0].value as Array<Array<Array<FloatArray>>>
                    return y[0].flatMap { fr -> fr.flatMap { it.toList() } }.toFloatArray()
                }
            }
        }
    }

    @Test
    fun `MatMul-Fassung rechnet wie die DFT von ONNX Runtime`() {
        val dir = Files.createTempDirectory("amsel-dft").toFile().apply { deleteOnExit() }
        val n = 64; val frames = 5
        val original = File(dir, "klein.onnx").apply { writeBytes(modell(n, frames)) }
        val gpu = assertNotNull(OnnxDftUmbau.gpuFassung(original, File(dir, "cache")))
        val rnd = java.util.Random(3)
        val x = FloatArray(frames * n) { rnd.nextGaussian().toFloat() }
        val soll = rechne(original, x, frames, n)
        val ist = rechne(gpu, x, frames, n)
        assertEquals(soll.size, ist.size)
        val groesste = soll.indices.maxOf { abs(soll[it] - ist[it]) }
        assertTrue(groesste < 1e-4f, "Abweichung $groesste")
        // Zweiter Aufruf nimmt die vorhandene Fassung
        assertEquals(gpu, OnnxDftUmbau.gpuFassung(original, File(dir, "cache")))
    }

    @Test
    fun `fremdes Muster bleibt unveraendert`() {
        val dir = Files.createTempDirectory("amsel-dft2").toFile().apply { deleteOnExit() }
        val invers = File(dir, "invers.onnx").apply { writeBytes(modell(32, 2, inverse = 1)) }
        assertNull(OnnxDftUmbau.gpuFassung(invers, File(dir, "cache")))
    }

    @Test
    fun `DFT ueber eine andere Achse wird nicht umgebaut`() {
        val dir = Files.createTempDirectory("amsel-dft3").toFile().apply { deleteOnExit() }
        // Achse 1 waere die Achse der Frames: der Umbau rechnete sonst eine DFT ueber N, ohne Fehler
        val falsch = File(dir, "achse1.onnx").apply { writeBytes(modell(32, 4, dftAchse = 1)) }
        assertNull(OnnxDftUmbau.gpuFassung(falsch, File(dir, "cache")))
        // -2 ist dieselbe Achse wie 2
        val negativ = File(dir, "achse-2.onnx").apply { writeBytes(modell(32, 4, dftAchse = -2)) }
        assertNotNull(OnnxDftUmbau.gpuFassung(negativ, File(dir, "cache")))
    }

    @Test
    fun `kaputte Datei - kein Umbau, keine Endlosschleife`() {
        val dir = Files.createTempDirectory("amsel-dft4").toFile().apply { deleteOnExit() }
        val gut = modell(32, 2)
        // Laenge eines Felds auf einen riesigen Wert setzen (Graph-Feld 7: Kopf 0x3A, dann Laenge)
        val i = gut.indexOfFirst { it == 0x3A.toByte() }
        val kaputt = gut.copyOfRange(0, i + 1) + byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x0F) + gut.copyOfRange(i + 2, gut.size)
        val datei = File(dir, "kaputt.onnx").apply { writeBytes(kaputt) }
        assertNull(OnnxDftUmbau.gpuFassung(datei, File(dir, "cache")))
        assertNull(OnnxDftUmbau.gpuFassung(File(dir, "leer.onnx").apply { writeBytes(ByteArray(0)) }, File(dir, "cache")))
    }

    @Test
    fun `verwerfen loescht die Fassung, danach entsteht sie neu`() {
        val dir = Files.createTempDirectory("amsel-dft5").toFile().apply { deleteOnExit() }
        val original = File(dir, "m.onnx").apply { writeBytes(modell(32, 2)) }
        val cache = File(dir, "cache")
        val gpu = assertNotNull(OnnxDftUmbau.gpuFassung(original, cache))
        OnnxDftUmbau.verwerfen(original, cache)
        assertTrue(!gpu.exists())
        assertNotNull(OnnxDftUmbau.gpuFassung(original, cache))
    }
}
