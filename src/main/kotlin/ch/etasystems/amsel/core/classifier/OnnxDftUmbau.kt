package ch.etasystems.amsel.core.classifier

import org.slf4j.LoggerFactory
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * GPU-Fassung eines Modells: der DFT-Knoten (Spektrogramm im Modell) hat in ONNX Runtime keinen
 * CUDA-Kern und laeuft auf der CPU. Hier wird er durch eine Matrix-Multiplikation mit der DFT-Basis
 * ersetzt (MatMul + Reshape, beides laeuft auf der GPU). Mathematisch dieselbe DFT.
 *
 * Gemessen (2026-11-29, BirdNET V3, RTX 5060 Ti): 4.3 s statt 5.6 s je 30 min, schon mit 4 parallelen
 * Laeufen (weniger CPU-Last); gegen das Original auf der CPU gleiche beste Art, Abweichung max. 0.0009.
 * Auf der CPU waere die Matrix langsamer als die FFT: nur fuer die GPU verwenden.
 *
 * Umgebaut wird nur das bekannte Muster (sonst bleibt das Original):
 * `X[B, F, N]` -> Unsqueeze(letzte Achse) -> DFT(axis = 2, onesided = 1, inverse = 0, ein Eingang),
 * wobei X = Mul(..., Fenster[N]) mit einem Fenster als Initializer der Laenge N.
 * Das Original bleibt unveraendert; die Fassung liegt im Cache und wird bei geaenderter Datei neu erzeugt.
 *
 * Kein onnx-Paket: das Protobuf-Format wird hier direkt gelesen und geschrieben.
 */
object OnnxDftUmbau {

    private val logger = LoggerFactory.getLogger(OnnxDftUmbau::class.java)

    /** Fassung des Umbaus im Dateinamen: aendert sich der Umbau, entsteht die Datei neu. */
    private const val UMBAU_VERSION = 1

    /** Groesser wird nicht umgebaut: das Modell liegt dafuer ganz im Speicher. */
    private const val MAX_BYTES = 1_200_000_000L

    /** Standard-Cache fuer umgebaute Modelle. */
    fun standardOrdner(): File = File(System.getProperty("user.home"), "Documents/AMSEL/cache/modelle")

    /**
     * Pfad der GPU-Fassung von [modell] (erzeugt sie bei Bedarf).
     * @return null, wenn das Modell das Muster nicht hat oder der Umbau scheitert (dann Original nehmen)
     */
    @Synchronized
    fun gpuFassung(modell: File, ordner: File = standardOrdner()): File? {
        val ziel = zielDatei(modell, ordner)
        if (ziel.isFile && ziel.length() > 0) return ziel
        if (modell.length() > MAX_BYTES) {
            logger.info("{}: zu gross fuer den Umbau ({} MB), GPU-Fassung entfaellt", modell.name, modell.length() / 1_000_000)
            return null
        }
        return try {
            val bytes = modell.readBytes()
            val umbau = plane(bytes) ?: return null.also { logger.info("{}: kein passender DFT-Knoten, GPU-Fassung entfaellt", modell.name) }
            ordner.mkdirs()
            // Aeltere Fassungen desselben Modells entfernen
            ordner.listFiles { f -> f.name.startsWith("${modell.nameWithoutExtension}_gpu-dft_") }?.forEach { it.delete() }
            val tmp = File(ordner, ziel.name + ".tmp")
            BufferedOutputStream(tmp.outputStream(), 1 shl 20).use { schreibe(bytes, umbau, it) }
            if (!tmp.renameTo(ziel)) { tmp.delete(); return null }
            logger.info("{}: GPU-Fassung mit DFT als Matrix geschrieben ({} MB)", modell.name, ziel.length() / 1_000_000)
            ziel
        } catch (e: Exception) {
            logger.warn("GPU-Fassung von {} nicht moeglich: {}", modell.name, e.message)
            null
        } catch (e: OutOfMemoryError) {
            // Zu wenig Speicher fuer Modell und Umbau: dann das Original, der Scan geht weiter
            logger.warn("GPU-Fassung von {} nicht moeglich: zu wenig Speicher", modell.name)
            null
        }
    }

    private fun zielDatei(modell: File, ordner: File) =
        File(ordner, "${modell.nameWithoutExtension}_gpu-dft_v${UMBAU_VERSION}_${modell.length()}_${modell.lastModified()}.onnx")

    /** Verwirft die GPU-Fassung von [modell] (sie liess sich laden, rechnete aber nicht). */
    @Synchronized
    fun verwerfen(modell: File, ordner: File = standardOrdner()) {
        val ziel = zielDatei(modell, ordner)
        if (ziel.isFile && !ziel.delete()) logger.warn("GPU-Fassung nicht loeschbar: {}", ziel)
    }

    // ---- Protobuf ----

    private class Leser(val b: ByteArray) {
        fun varint(pos: IntArray): Long {
            var v = 0L; var s = 0
            while (true) {
                val c = b[pos[0]++].toInt() and 0xFF
                v = v or ((c and 0x7F).toLong() shl s); s += 7
                if (c < 0x80) return v
            }
        }
    }

    /** Ein Feld: Nummer, Typ, Bereich des ganzen Felds (mit Kopf) und des Inhalts bzw. Wert. */
    private class Feld(val nr: Int, val typ: Int, val von: Int, val bis: Int, val inhaltVon: Int, val wert: Long)

    private fun felder(b: ByteArray, von: Int, bis: Int): List<Feld> {
        val l = Leser(b)
        val pos = intArrayOf(von)
        val out = ArrayList<Feld>()
        while (pos[0] < bis) {
            val start = pos[0]
            val kopf = l.varint(pos)
            val nr = (kopf ushr 3).toInt(); val typ = (kopf and 7).toInt()
            when (typ) {
                0 -> { val v = l.varint(pos); out += Feld(nr, typ, start, pos[0], pos[0], v) }
                1 -> { pos[0] += 8; out += Feld(nr, typ, start, pos[0], pos[0] - 8, 0) }
                5 -> { pos[0] += 4; out += Feld(nr, typ, start, pos[0], pos[0] - 4, 0) }
                2 -> {
                    val n = l.varint(pos)
                    // Kaputte Laenge (negativ oder ueber das Ende): abbrechen statt rueckwaerts zu laufen
                    if (n < 0 || pos[0] + n > bis) throw IllegalArgumentException("Protobuf-Laenge ausserhalb des Bereichs")
                    val inhalt = pos[0]; pos[0] += n.toInt(); out += Feld(nr, typ, start, pos[0], inhalt, n)
                }
                else -> throw IllegalArgumentException("Protobuf-Typ $typ nicht unterstuetzt")
            }
        }
        return out
    }

    private fun text(b: ByteArray, f: Feld) = String(b, f.inhaltVon, f.bis - f.inhaltVon, Charsets.UTF_8)

    private class Knoten(val feld: Feld, val op: String, val ein: List<String>, val aus: List<String>, val attr: Map<String, Long>)

    private fun knoten(b: ByteArray, f: Feld): Knoten {
        var op = ""
        val ein = ArrayList<String>(); val aus = ArrayList<String>()
        val attr = HashMap<String, Long>()
        for (x in felder(b, f.inhaltVon, f.bis)) when (x.nr) {
            1 -> ein += text(b, x)
            2 -> aus += text(b, x)
            4 -> op = text(b, x)
            5 -> {
                var name = ""; var i: Long? = null
                for (a in felder(b, x.inhaltVon, x.bis)) {
                    if (a.nr == 1) name = text(b, a)
                    if (a.nr == 3 && a.typ == 0) i = a.wert
                }
                if (i != null) attr[name] = i
            }
        }
        return Knoten(f, op, ein, aus, attr)
    }

    /** Initializer: Name -> (Dims, int64-Werte bei kleinen INT64-Tensoren). */
    private class Init(val dims: List<Long>, val ints: List<Long>)

    private fun initializer(b: ByteArray, f: Feld): Pair<String, Init> {
        var name = ""; val dims = ArrayList<Long>(); var typ = 0L; var roh: Feld? = null
        val ints = ArrayList<Long>()
        for (x in felder(b, f.inhaltVon, f.bis)) when (x.nr) {
            1 -> if (x.typ == 0) dims += x.wert else { val p = intArrayOf(x.inhaltVon); val l = Leser(b); while (p[0] < x.bis) dims += l.varint(p) }
            2 -> typ = x.wert
            7 -> if (x.typ == 0) ints += x.wert else { val p = intArrayOf(x.inhaltVon); val l = Leser(b); while (p[0] < x.bis) ints += l.varint(p) }
            8 -> name = text(b, x)
            9 -> roh = x
        }
        val r = roh
        if (typ == 7L && r != null && r.bis - r.inhaltVon <= 64) {
            val bb = ByteBuffer.wrap(b, r.inhaltVon, r.bis - r.inhaltVon).order(ByteOrder.LITTLE_ENDIAN)
            while (bb.remaining() >= 8) ints += bb.long
        }
        return name to Init(dims, ints)
    }

    /** Was ersetzt wird: Graph-Feld, DFT-Knoten, Eingang X, Ausgang, N. */
    private class Plan(val graph: Feld, val dft: Feld, val x: String, val aus: String, val n: Int)

    private fun plane(b: ByteArray): Plan? {
        val graph = felder(b, 0, b.size).singleOrNull { it.nr == 7 && it.typ == 2 } ?: return null
        val gf = felder(b, graph.inhaltVon, graph.bis)
        val knoten = gf.filter { it.nr == 1 && it.typ == 2 }.map { knoten(b, it) }
        val inits = gf.filter { it.nr == 5 && it.typ == 2 }.associate { initializer(b, it) }
        val dfts = knoten.filter { it.op == "DFT" }
        if (dfts.size != 1) return null
        val dft = dfts[0]
        if (dft.ein.size != 1 || dft.aus.size != 1) return null
        if ((dft.attr["inverse"] ?: 0L) != 0L || (dft.attr["onesided"] ?: 0L) != 1L) return null
        val achse = dft.attr["axis"] ?: return null
        val uns = knoten.singleOrNull { dft.ein[0] in it.aus && it.op == "Unsqueeze" } ?: return null
        val achsen = uns.ein.getOrNull(1)?.let { inits[it]?.ints } ?: return null
        val mul = knoten.singleOrNull { uns.ein[0] in it.aus && it.op == "Mul" } ?: return null
        val fenster = mul.ein.mapNotNull { inits[it] }.singleOrNull { it.dims.size == 1 } ?: return null
        val n = fenster.dims[0].toInt()
        // Bekannte Form: X hat Rang 3 [B, F, N]; Unsqueeze haengt eine letzte Achse an ([B, F, N, 1]),
        // DFT laeuft ueber N (Achse 2 bzw. -2). Das Reshape [0, 0, K, 2] im Umbau setzt genau das voraus.
        val neueAchse = achsen.singleOrNull() ?: return null
        if (neueAchse != -1L && neueAchse != 3L) return null
        if (achse != 2L && achse != -2L) return null
        if (n < 2 || n > 16384) return null
        return Plan(graph, dft.feld, uns.ein[0], dft.aus[0], n)
    }

    private fun varint(v: Long): ByteArray {
        val o = ByteArrayOutputStream(); var x = v
        while (true) {
            val c = (x and 0x7F).toInt(); x = x ushr 7
            if (x != 0L) o.write(c or 0x80) else { o.write(c); return o.toByteArray() }
        }
    }
    private fun feldBytes(nr: Int, inhalt: ByteArray) = varint((nr.toLong() shl 3) or 2) + varint(inhalt.size.toLong()) + inhalt
    private fun feldInt(nr: Int, v: Long) = varint(nr.toLong() shl 3) + varint(v)
    private fun s(t: String) = t.toByteArray(Charsets.UTF_8)

    private fun node(op: String, ein: List<String>, aus: List<String>, name: String): ByteArray =
        ein.fold(ByteArray(0)) { a, x -> a + feldBytes(1, s(x)) } + aus.fold(ByteArray(0)) { a, x -> a + feldBytes(2, s(x)) } +
            feldBytes(3, s(name)) + feldBytes(4, s(op))

    /** Kopf eines TensorProto ohne raw_data (das wird gestreamt). */
    private fun tensorKopf(name: String, dims: List<Long>, typ: Int): ByteArray =
        dims.fold(ByteArray(0)) { a, d -> a + feldInt(1, d) } + feldInt(2, typ.toLong()) + feldBytes(8, s(name))

    private fun schreibe(b: ByteArray, p: Plan, aus: java.io.OutputStream) {
        val k = p.n / 2 + 1
        val basisName = "amsel_dft_basis"; val formName = "amsel_dft_form"
        val neueKnoten = feldBytes(1, node("MatMul", listOf(p.x, basisName), listOf("amsel_dft_mm"), "amsel_dft_matmul")) +
            feldBytes(1, node("Reshape", listOf("amsel_dft_mm", formName), listOf(p.aus), "amsel_dft_reshape"))
        // Basis [N, 2K]: Spalte 2k = cos, 2k+1 = -sin (Real- und Imaginaerteil verschraenkt wie bei DFT)
        val basisBytes = p.n.toLong() * 2 * k * 4
        val basisKopf = tensorKopf(basisName, listOf(p.n.toLong(), 2L * k), 1)
        val basisInhaltLaenge = basisKopf.size + varint((9L shl 3) or 2).size + varint(basisBytes).size + basisBytes
        val basisFeldKopf = varint((5L shl 3) or 2) + varint(basisInhaltLaenge)
        val form = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN).putLong(0).putLong(0).putLong(k.toLong()).putLong(2).array()
        val formFeld = feldBytes(5, tensorKopf(formName, listOf(4L), 7) + feldBytes(9, form))

        val dftLaenge = p.dft.bis - p.dft.von
        val neuerGraphLaenge = (p.graph.bis - p.graph.inhaltVon).toLong() - dftLaenge + neueKnoten.size +
            basisFeldKopf.size + basisInhaltLaenge + formFeld.size

        // Modell: Felder vor dem Graph, neuer Graph-Kopf, Graph mit ersetztem Knoten, neue Initializer, Rest
        aus.write(b, 0, p.graph.von)
        aus.write(varint((7L shl 3) or 2)); aus.write(varint(neuerGraphLaenge))
        aus.write(b, p.graph.inhaltVon, p.dft.von - p.graph.inhaltVon)
        aus.write(neueKnoten)
        aus.write(b, p.dft.bis, p.graph.bis - p.dft.bis)
        aus.write(basisFeldKopf); aus.write(basisKopf)
        aus.write(varint((9L shl 3) or 2)); aus.write(varint(basisBytes))
        val zeile = ByteBuffer.allocate(2 * k * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (n in 0 until p.n) {
            zeile.clear()
            for (kk in 0 until k) {
                val w = 2.0 * PI * ((kk.toLong() * n) % p.n) / p.n
                zeile.putFloat(cos(w).toFloat()); zeile.putFloat((-sin(w)).toFloat())
            }
            aus.write(zeile.array())
        }
        aus.write(formFeld)
        aus.write(b, p.graph.bis, b.size - p.graph.bis)
    }
}
