package ch.etasystems.amsel.core.signal

import org.jtransforms.fft.DoubleFFT_1D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/** Fensterfunktionen fuer das Spektrum. Flat-Top fuer genaue Pegel, Rechteck fuer kurze Pulse. */
enum class SpektrumFenster(val anzeige: String) {
    HANN("Hann"), HAMMING("Hamming"), BLACKMAN("Blackman"), BLACKMAN_HARRIS("Blackman-Harris"),
    FLAT_TOP("Flat-Top"), RECHTECK("Rechteck");

    fun koeffizienten(n: Int): DoubleArray = DoubleArray(n) { i ->
        val x = 2.0 * PI * i / (n - 1).coerceAtLeast(1)
        when (this) {
            HANN -> 0.5 - 0.5 * cos(x)
            HAMMING -> 0.54 - 0.46 * cos(x)
            BLACKMAN -> 0.42 - 0.5 * cos(x) + 0.08 * cos(2 * x)
            BLACKMAN_HARRIS -> 0.35875 - 0.48829 * cos(x) + 0.14128 * cos(2 * x) - 0.01168 * cos(3 * x)
            FLAT_TOP -> 0.21557895 - 0.41663158 * cos(x) + 0.277263158 * cos(2 * x) - 0.083578947 * cos(3 * x) + 0.006947368 * cos(4 * x)
            RECHTECK -> 1.0
        }
    }
}

/**
 * Leistungsspektrum. [pegelDb] relativ zu Vollaussteuerung (Sinus mit Amplitude 1 = 0 dB, unabhaengig
 * von Fenster und FFT-Groesse), [frequenzHz] je Bin.
 */
class Spektrum(val frequenzHz: DoubleArray, val pegelDb: DoubleArray, val fftGroesse: Int, val mittelungen: Int) {
    val aufloesungHz: Double get() = if (frequenzHz.size > 1) frequenzHz[1] - frequenzHz[0] else 0.0
}

/** Kennwerte eines Spektrums im Bereich [vonHz]..[bisHz]. */
data class SpektrumKennwerte(
    val spitzeHz: Double,
    val spitzeDb: Double,
    /** -3 dB und -10 dB um die Spitze: untere und obere Grenze */
    val band3Db: Pair<Double, Double>,
    val band10Db: Pair<Double, Double>,
    /** Energie-Quartile: 25 %, 50 % (Mittenfrequenz), 75 % der Leistung unterhalb */
    val quartileHz: Triple<Double, Double, Double>
)

/** Ein Puls (Silbe) im Oszillogramm. Zeiten in Sekunden relativ zum Ausschnittbeginn. */
data class Puls(val startSec: Double, val endSec: Double, val spitzeSec: Double, val spitzeDb: Double) {
    val dauerSec: Double get() = endSec - startSec
}

/** Zusammenfassung der Pulse: Periode = Abstand der Pulsanfaenge. */
data class PulsStatistik(
    val anzahl: Int,
    val periodeMittelMs: Double,
    val periodeStdMs: Double,
    val rateHz: Double,
    val dauerMittelMs: Double,
    val dauerStdMs: Double,
    /** Anteil der Zeit, in der ein Puls laeuft (vom ersten Anfang bis zum letzten Ende) */
    val tastgrad: Double
)

/**
 * Zeit- und Frequenzanalyse fuer das Oszilloskop und das Spektrum (Heuschrecken, Grillen,
 * Fledermaeuse, Voegel). Alles fuer Mono-Ausschnitte, Abtastrate beliebig.
 */
object SignalAnalyse {

    /**
     * Huellkurve: gleitender Effektivwert (RMS) ueber [fensterMs], zentriert. O(n) ueber Praefixsummen.
     */
    fun huellkurve(samples: FloatArray, rate: Int, fensterMs: Double): FloatArray {
        val n = samples.size
        if (n == 0) return FloatArray(0)
        val halb = max(1, (fensterMs / 1000.0 * rate / 2).toInt())
        val summe = DoubleArray(n + 1)
        for (i in 0 until n) summe[i + 1] = summe[i] + samples[i].toDouble() * samples[i]
        return FloatArray(n) { i ->
            val a = max(0, i - halb); val b = min(n, i + halb + 1)
            sqrt((summe[b] - summe[a]) / (b - a)).toFloat()
        }
    }

    /**
     * Pulse in der Huellkurve: Beginn, wenn der Pegel [schwelleDb] unter der Spitze ueberschreitet,
     * Ende, wenn er 3 dB darunter faellt (Hysterese). Luecken kuerzer als [minPauseMs] werden
     * ueberbrueckt, Pulse kuerzer als [minDauerMs] verworfen.
     */
    fun pulse(huelle: FloatArray, rate: Int, schwelleDb: Double, minPauseMs: Double = 1.0, minDauerMs: Double = 0.5): List<Puls> {
        if (huelle.isEmpty()) return emptyList()
        val spitze = huelle.max().toDouble()
        if (spitze <= 0.0) return emptyList()
        val ein = spitze * Math.pow(10.0, -abs(schwelleDb) / 20.0)
        val aus = ein * Math.pow(10.0, -3.0 / 20.0)
        val roh = ArrayList<IntArray>()  // [start, ende) in Samples
        var start = -1
        for (i in huelle.indices) {
            val v = huelle[i]
            if (start < 0 && v >= ein) start = i
            else if (start >= 0 && v < aus) { roh += intArrayOf(start, i); start = -1 }
        }
        if (start >= 0) roh += intArrayOf(start, huelle.size)
        // Luecken schliessen
        val minPause = (minPauseMs / 1000.0 * rate).toInt()
        val zusammen = ArrayList<IntArray>()
        for (p in roh) {
            val letzter = zusammen.lastOrNull()
            if (letzter != null && p[0] - letzter[1] < minPause) letzter[1] = p[1] else zusammen += p.copyOf()
        }
        val minDauer = (minDauerMs / 1000.0 * rate).toInt()
        return zusammen.filter { it[1] - it[0] >= minDauer }.map { (a, b) ->
            var best = a
            for (i in a until b) if (huelle[i] > huelle[best]) best = i
            Puls(a.toDouble() / rate, b.toDouble() / rate, best.toDouble() / rate, 20 * log10(huelle[best] / spitze))
        }
    }

    fun pulsStatistik(pulse: List<Puls>): PulsStatistik? {
        if (pulse.isEmpty()) return null
        val perioden = pulse.zipWithNext { a, b -> (b.startSec - a.startSec) * 1000 }
        val dauern = pulse.map { it.dauerSec * 1000 }
        fun mittel(x: List<Double>) = if (x.isEmpty()) Double.NaN else x.average()
        fun std(x: List<Double>): Double {
            if (x.size < 2) return Double.NaN
            val m = x.average(); return sqrt(x.sumOf { (it - m) * (it - m) } / (x.size - 1))
        }
        val spanne = pulse.last().endSec - pulse.first().startSec
        val pm = mittel(perioden)
        return PulsStatistik(
            anzahl = pulse.size,
            periodeMittelMs = pm,
            periodeStdMs = std(perioden),
            rateHz = if (pm.isNaN() || pm <= 0) Double.NaN else 1000.0 / pm,
            dauerMittelMs = mittel(dauern),
            dauerStdMs = std(dauern),
            tastgrad = if (spanne > 0) pulse.sumOf { it.dauerSec } / spanne else Double.NaN
        )
    }

    /**
     * Bandpass ohne Phasenverschiebung: Butterworth 2. Ordnung je Flanke (Hoch- und Tiefpass),
     * vorwaerts und rueckwaerts gerechnet (effektiv 4. Ordnung, Pulse bleiben an ihrem Ort).
     * [vonHz] und [bisHz] sind die -3-dB-Punkte des Ganzen (die Eckfrequenzen der Einzelfilter sind
     * darauf umgerechnet: zweimal gerechnet waeren es sonst -6 dB).
     * [vonHz] <= 0 = kein Hochpass, [bisHz] >= Nyquist = kein Tiefpass. Die Umrechnung geschieht auf
     * der vorverzerrten Frequenzachse der bilinearen Transformation: so stimmt der -3-dB-Punkt auch
     * nahe Nyquist. [vonHz] >= [bisHz] ist kein Band: dann bleibt das Signal unveraendert.
     */
    fun bandpass(samples: FloatArray, rate: Int, vonHz: Double, bisHz: Double): FloatArray {
        val nyq = rate / 2.0
        val hoch = vonHz > 0 && vonHz < nyq
        val tief = bisHz > 0 && bisHz < nyq
        if (!hoch && !tief || (hoch && tief && vonHz >= bisHz) || samples.size < 2) return samples.copyOf()
        var x = DoubleArray(samples.size) { samples[it].toDouble() }
        if (hoch) {
            val ecke = ecke(vonHz, rate, ZWEIFACH_3DB)
            x = filtfilt(x, biquad(ecke, rate, hoch = true), randSamples(ecke, rate))
        }
        if (tief) {
            val ecke = ecke(bisHz, rate, 1 / ZWEIFACH_3DB)
            x = filtfilt(x, biquad(ecke, rate, hoch = false), randSamples(ecke, rate))
        }
        return FloatArray(x.size) { x[it].toFloat() }
    }

    /**
     * Eckfrequenz des Einzelfilters, damit das zweimal gerechnete Filter bei [ziel] -3 dB hat:
     * auf der vorverzerrten Achse (tan) um [faktor] verschoben, dann zurueck. Bleibt immer unter Nyquist.
     */
    private fun ecke(ziel: Double, rate: Int, faktor: Double): Double =
        kotlin.math.atan(tan(PI * ziel / rate) * faktor) * rate / PI

    /** Laenge der Spiegelung am Rand: etwa 4 Zeitkonstanten des Filters (mindestens 16 Samples). */
    private fun randSamples(ecke: Double, rate: Int): Int =
        kotlin.math.ceil(4.0 * rate / (2 * PI * ecke)).toInt().coerceIn(16, 1_000_000)

    /** Butterworth 2. Ordnung zweimal: |H|^4 = 1/2 bei f/fc = (sqrt 2 - 1)^(1/4) = 0.802 */
    private val ZWEIFACH_3DB = Math.pow(sqrt(2.0) - 1, 0.25)

    /** Butterworth-Biquad (Q = 1/sqrt 2), bilineare Transformation: b0 b1 b2 a1 a2. */
    private fun biquad(f: Double, rate: Int, hoch: Boolean): DoubleArray {
        val k = tan(PI * f / rate)
        val q = 1 / sqrt(2.0)
        val norm = 1 / (1 + k / q + k * k)
        return if (hoch) doubleArrayOf(norm, -2 * norm, norm, 2 * (k * k - 1) * norm, (1 - k / q + k * k) * norm)
        else { val b0 = k * k * norm; doubleArrayOf(b0, 2 * b0, b0, 2 * (k * k - 1) * norm, (1 - k / q + k * k) * norm) }
    }

    /**
     * Vorwaerts und rueckwaerts filtern. Damit der Filter nicht aus der Ruhe einschwingt (Sprung am
     * Anfang und Ende, der Spitze und Pulsschwelle verfaelscht), wird das Signal an beiden Enden um
     * [rand] Samples punktgespiegelt verlaengert und das Ergebnis danach wieder beschnitten.
     */
    private fun filtfilt(x0: DoubleArray, c: DoubleArray, rand: Int): DoubleArray {
        val n = x0.size
        val r = min(rand, n - 1)
        val x = DoubleArray(n + 2 * r)
        for (i in 0 until r) x[i] = 2 * x0[0] - x0[r - i]
        System.arraycopy(x0, 0, x, r, n)
        for (i in 0 until r) x[r + n + i] = 2 * x0[n - 1] - x0[n - 2 - i]
        fun einmal(ein: DoubleArray): DoubleArray {
            val y = DoubleArray(ein.size)
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
            for (i in ein.indices) {
                val v = c[0] * ein[i] + c[1] * x1 + c[2] * x2 - c[3] * y1 - c[4] * y2
                x2 = x1; x1 = ein[i]; y2 = y1; y1 = v; y[i] = v
            }
            return y
        }
        val vor = einmal(x)
        vor.reverse()
        val zurueck = einmal(vor)
        zurueck.reverse()
        return zurueck.copyOfRange(r, r + n)
    }

    /**
     * Gemitteltes Leistungsspektrum (Welch): Fenster der Laenge [fftGroesse], Ueberlappung [ueberlappung]
     * (0..0.9). Ist der Ausschnitt kuerzer als ein Fenster, wird er mit Nullen aufgefuellt (feinere
     * Frequenzstuetzstellen, keine echte Mehrauflosung). Kalibriert: Sinus mit Amplitude 1 = 0 dB.
     */
    fun welch(samples: FloatArray, rate: Int, fftGroesse: Int, fenster: SpektrumFenster, ueberlappung: Double = 0.5): Spektrum {
        require(fftGroesse >= 4 && fftGroesse % 2 == 0) { "FFT-Groesse muss gerade sein: $fftGroesse" }
        val n = fftGroesse
        val w = fenster.koeffizienten(min(n, max(2, samples.size)))
        val wl = w.size
        val kohaerent = w.sum()  // Amplitudenverstaerkung des Fensters
        val schritt = max(1, (wl * (1 - ueberlappung.coerceIn(0.0, 0.9))).toInt())
        val bins = n / 2 + 1
        val leistung = DoubleArray(bins)
        val fft = DoubleFFT_1D(n.toLong())
        val puffer = DoubleArray(n)
        var anzahl = 0
        var start = 0
        while (anzahl == 0 || start + wl <= samples.size) {
            java.util.Arrays.fill(puffer, 0.0)
            // Gleichanteil je Fenster entfernen: sonst ueberdeckt er die tiefen Bins
            var mittel = 0.0
            val laenge = min(wl, samples.size - start)
            for (i in 0 until laenge) mittel += samples[start + i]
            mittel /= max(1, laenge)
            for (i in 0 until laenge) puffer[i] = (samples[start + i] - mittel) * w[i]
            fft.realForward(puffer)
            leistung[0] += puffer[0] * puffer[0]
            leistung[bins - 1] += puffer[1] * puffer[1]
            for (k in 1 until bins - 1) leistung[k] += puffer[2 * k] * puffer[2 * k] + puffer[2 * k + 1] * puffer[2 * k + 1]
            anzahl++
            start += schritt
            if (samples.size < wl) break
        }
        // Amplitude A eines Sinus ergibt |X| = A * kohaerent / 2  ->  Pegel 20 log10(2|X| / kohaerent).
        // Gleichanteil (k = 0) und Nyquist (k = bins-1) haben kein Spiegelbild: dort ohne Faktor 2.
        val db = DoubleArray(bins) { k ->
            val einseitig = if (k == 0 || k == bins - 1) 1.0 else 2.0
            val amp = einseitig * sqrt(leistung[k] / anzahl) / kohaerent
            20 * log10(amp + 1e-12)
        }
        return Spektrum(DoubleArray(bins) { it.toDouble() * rate / n }, db, n, anzahl)
    }

    /** Kennwerte im Bereich [vonHz]..[bisHz] (Spitze mit parabolischer Interpolation). */
    fun kennwerte(s: Spektrum, vonHz: Double = 0.0, bisHz: Double = Double.MAX_VALUE): SpektrumKennwerte? {
        val idx = s.frequenzHz.indices.filter { s.frequenzHz[it] in vonHz..bisHz }
        if (idx.size < 3) return null
        val a = idx.first(); val b = idx.last()
        var k = a
        for (i in a..b) if (s.pegelDb[i] > s.pegelDb[k]) k = i
        // Parabel durch drei Punkte um die Spitze (in dB)
        var spitzeHz = s.frequenzHz[k]; var spitzeDb = s.pegelDb[k]
        if (k > a && k < b) {
            val y0 = s.pegelDb[k - 1]; val y1 = s.pegelDb[k]; val y2 = s.pegelDb[k + 1]
            val nenner = y0 - 2 * y1 + y2
            if (nenner < 0) {
                val d = 0.5 * (y0 - y2) / nenner
                spitzeHz += d * s.aufloesungHz
                spitzeDb = y1 - 0.25 * (y0 - y2) * d
            }
        }
        fun band(abfall: Double): Pair<Double, Double> {
            val grenze = s.pegelDb[k] - abfall
            var lo = k; while (lo > a && s.pegelDb[lo - 1] >= grenze) lo--
            var hi = k; while (hi < b && s.pegelDb[hi + 1] >= grenze) hi++
            // Linear zwischen den Bins auf die Grenze interpolieren
            fun zwischen(i: Int, j: Int): Double {
                val di = s.pegelDb[i]; val dj = s.pegelDb[j]
                if (di == dj) return s.frequenzHz[i]
                return s.frequenzHz[i] + (grenze - di) / (dj - di) * (s.frequenzHz[j] - s.frequenzHz[i])
            }
            val unten = if (lo > a) zwischen(lo, lo - 1) else s.frequenzHz[lo]
            val oben = if (hi < b) zwischen(hi, hi + 1) else s.frequenzHz[hi]
            return unten to oben
        }
        // Quartile der linearen Leistung
        val lin = DoubleArray(b - a + 1) { Math.pow(10.0, s.pegelDb[a + it] / 10) }
        val gesamt = lin.sum()
        fun quantil(q: Double): Double {
            var summe = 0.0
            for (i in lin.indices) { summe += lin[i]; if (summe >= q * gesamt) return s.frequenzHz[a + i] }
            return s.frequenzHz[b]
        }
        return SpektrumKennwerte(spitzeHz, spitzeDb, band(3.0), band(10.0), Triple(quantil(0.25), quantil(0.5), quantil(0.75)))
    }
}

/**
 * Min/Max-Pyramide fuer schnelles Zeichnen langer Ausschnitte: je Stufe Bloecke von 16, 64, 256, ...
 * Samples. Eine Pixelspalte nimmt die groebste Stufe, deren Bloecke noch in die Spalte passen.
 */
class MinMaxPyramide(val samples: FloatArray) {
    private val stufen = ArrayList<Pair<FloatArray, FloatArray>>()
    private val bloecke = ArrayList<Int>()

    init {
        var block = 16
        var quelleMin = samples; var quelleMax = samples; var quelleBlock = 1
        while (samples.size / block >= 64) {
            val faktor = block / quelleBlock
            val n = (quelleMin.size + faktor - 1) / faktor
            val mi = FloatArray(n); val ma = FloatArray(n)
            for (i in 0 until n) {
                var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
                val von = i * faktor; val bis = min(quelleMin.size, von + faktor)
                for (j in von until bis) { if (quelleMin[j] < lo) lo = quelleMin[j]; if (quelleMax[j] > hi) hi = quelleMax[j] }
                mi[i] = lo; ma[i] = hi
            }
            stufen += mi to ma; bloecke += block
            quelleMin = mi; quelleMax = ma; quelleBlock = block
            block *= 4
        }
    }

    /** Minimum und Maximum der Samples [von, bis). */
    fun minMax(von: Int, bis: Int): Pair<Float, Float> {
        val a = von.coerceIn(0, samples.size); val b = bis.coerceIn(a, samples.size)
        if (b <= a) return 0f to 0f
        var stufe = -1
        for (s in bloecke.indices) if (bloecke[s] * 4 <= b - a) stufe = s
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        if (stufe < 0) {
            for (i in a until b) { val v = samples[i]; if (v < lo) lo = v; if (v > hi) hi = v }
            return lo to hi
        }
        val bl = bloecke[stufe]; val (mi, ma) = stufen[stufe]
        val erster = (a + bl - 1) / bl; val letzter = b / bl
        for (i in a until min(b, erster * bl)) { val v = samples[i]; if (v < lo) lo = v; if (v > hi) hi = v }
        for (k in erster until letzter) { if (mi[k] < lo) lo = mi[k]; if (ma[k] > hi) hi = ma[k] }
        for (i in max(a, letzter * bl) until b) { val v = samples[i]; if (v < lo) lo = v; if (v > hi) hi = v }
        return lo to hi
    }
}
